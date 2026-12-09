package com.kmnexus.quotameter.providers.zai.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.canonicalAllowedOrigin
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.zai.dto.ZaiQuotaResponseDto
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

class ZaiQuotaClient(
    private val httpClient: ProviderHttpClient,
    internal val allowInsecureBaseUrlForTests: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchQuota(apiKey: String, baseUrl: String = DEFAULT_BASE_URL): Result {
        val sanitizedKey = sanitizeHeaderValue(apiKey)
        val resolvedBase = if (allowInsecureBaseUrlForTests) {
            baseUrl.trim().trimEnd('/')
        } else {
            canonicalAllowedOrigin(baseUrl, ALLOWED_ORIGINS)
        }
        return when {
            sanitizedKey == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_invalid_request"))
            resolvedBase == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_invalid_base_url"))
            else -> executeRequest(sanitizedKey, "$resolvedBase$QUOTA_PATH")
        }
    }

    private suspend fun executeRequest(sanitizedKey: String, url: String): Result =
        try {
            val response = httpClient.get(
                url = url,
                headers = mapOf("Authorization" to "Bearer $sanitizedKey"),
            )
            when (response.statusCode) {
                in HTTP_SUCCESS_RANGE -> decodeSuccess(response.body)
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                    QuotaError.AuthRequired(
                        httpStatus = response.statusCode,
                        diagnosticsDigest = "zai_auth_required_${response.statusCode}",
                    ),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "zai_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_invalid_request"))
        }

    private fun decodeSuccess(body: String): Result {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_decode_error"))

        val code = root["code"].asInt()
        if (code in AUTH_ERROR_CODES) {
            return Result.Failure(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "zai_auth_failed_$code"),
            )
        }
        val success = root["success"].asBool()
        val msg = root["msg"].asString() ?: root["message"].asString()
        val isSuccess = success == true || (success == null && (code == HTTP_OK || code == 0))
        if (!isSuccess) {
            return Result.Failure(
                QuotaError.Network(diagnosticsDigest = "zai_api_error_$code"),
            )
        }

        val dataObj = root["data"] as? JsonObject
        val limits = (dataObj?.get("limits") as? JsonArray).orEmpty().mapNotNull { element ->
            (element as? JsonObject)?.let { item ->
                ZaiQuotaResponseDto.LimitItem(
                    type = item["type"].asString(),
                    unit = item["unit"].asInt(),
                    number = item["number"].asInt(),
                    usage = item["usage"].asInt(),
                    currentValue = item["currentValue"].asInt(),
                    remaining = item["remaining"].asInt(),
                    percentage = item["percentage"].asDouble(),
                    nextResetTime = item["nextResetTime"].asLong(),
                )
            }
        }

        return Result.Success(
            ZaiQuotaResponseDto(
                code = code,
                msg = msg,
                success = success,
                data = ZaiQuotaResponseDto.QuotaData(
                    limits = limits,
                    planName = dataObj?.get("planName").asString(),
                    level = dataObj?.get("level").asString(),
                ),
            ),
        )
    }

    sealed interface Result {
        data class Success(val dto: ZaiQuotaResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://open.bigmodel.cn"
        internal val ALLOWED_ORIGINS = setOf("https://open.bigmodel.cn", "https://api.z.ai")
        private const val QUOTA_PATH = "/api/monitor/usage/quota/limit"
        private const val HTTP_OK = 200
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private val HTTP_SUCCESS_RANGE = 200..299
        private const val AUTH_CODE_UNAUTHORIZED = 401
        private const val AUTH_CODE_INVALID_KEY = 1000
        private const val AUTH_CODE_MISSING_HEADER = 1001
        private val AUTH_ERROR_CODES = setOf(
            AUTH_CODE_UNAUTHORIZED,
            AUTH_CODE_INVALID_KEY,
            AUTH_CODE_MISSING_HEADER,
        )
    }
}

private fun JsonElement?.prim(): JsonPrimitive? = this as? JsonPrimitive

private fun JsonElement?.asString(): String? = prim()?.contentOrNull

private fun JsonElement?.asInt(): Int? =
    prim()?.let { primitive ->
        primitive.intOrNull
            ?: primitive.doubleOrNull
                ?.takeIf { it.isFinite() && it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }
                ?.toInt()
            ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }

private fun JsonElement?.asLong(): Long? =
    prim()?.let { primitive ->
        primitive.longOrNull
            ?: primitive.doubleOrNull
                ?.takeIf { it.isFinite() && it >= Long.MIN_VALUE.toDouble() && it < Long.MAX_VALUE.toDouble() }
                ?.toLong()
            ?: primitive.contentOrNull?.trim()?.toLongOrNull()
    }

private fun JsonElement?.asDouble(): Double? =
    prim()?.let { primitive ->
        (primitive.doubleOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull())
            ?.takeIf { it.isFinite() }
    }

private fun JsonElement?.asBool(): Boolean? =
    prim()?.let { it.booleanOrNull ?: it.contentOrNull?.trim()?.toBooleanStrictOrNull() }
