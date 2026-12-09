package com.kmnexus.quotameter.providers.zaibalance.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.canonicalAllowedOrigin
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.zaibalance.dto.ZaiBalanceResponseDto
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

class ZaiBalanceClient(
    private val httpClient: ProviderHttpClient,
    internal val allowInsecureBaseUrlForTests: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchBalance(apiKey: String, baseUrl: String = DEFAULT_BASE_URL): Result {
        val sanitizedKey = sanitizeHeaderValue(apiKey)
        val resolvedBase = if (allowInsecureBaseUrlForTests) {
            baseUrl.trim().trimEnd('/')
        } else {
            canonicalAllowedOrigin(baseUrl, ALLOWED_ORIGINS)
        }
        return when {
            apiKey.isBlank() -> Result.Failure(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "zai_balance_auth_required_empty"),
            )
            sanitizedKey == null ->
                Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_balance_invalid_request"))
            resolvedBase == null ->
                Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_balance_invalid_base_url"))
            else -> executeRequest(sanitizedKey, "$resolvedBase$BALANCE_PATH")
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
                        diagnosticsDigest = "zai_balance_auth_required_${response.statusCode}",
                    ),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "zai_balance_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_balance_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_balance_invalid_request"))
        }

    private fun decodeSuccess(body: String): Result {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_balance_decode_error"))

        val code = root["code"].asInt()
        if (code in AUTH_ERROR_CODES) {
            return Result.Failure(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "zai_balance_auth_failed_$code"),
            )
        }
        val success = root["success"].asBool()
        val isSuccess = success == true || (success == null && (code == HTTP_OK || code == 0))
        if (!isSuccess) {
            return Result.Failure(QuotaError.Network(diagnosticsDigest = "zai_balance_api_error_$code"))
        }

        val dataObj = root["data"] as? JsonObject
        return Result.Success(
            ZaiBalanceResponseDto(
                code = code,
                success = success,
                availableBalance = dataObj?.get("availableBalance").asDouble(),
            ),
        )
    }

    sealed interface Result {
        data class Success(val dto: ZaiBalanceResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://open.bigmodel.cn"
        internal val ALLOWED_ORIGINS = setOf("https://open.bigmodel.cn")
        private const val BALANCE_PATH = "/api/biz/account/query-customer-account-report"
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

private fun JsonElement?.asInt(): Int? =
    prim()?.let { primitive ->
        primitive.intOrNull
            ?: primitive.doubleOrNull
                ?.takeIf { it.isFinite() && it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }
                ?.toInt()
            ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }

private fun JsonElement?.asDouble(): Double? =
    prim()?.let { primitive ->
        (primitive.doubleOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull())
            ?.takeIf { it.isFinite() }
    }

private fun JsonElement?.asBool(): Boolean? =
    prim()?.let { it.booleanOrNull ?: it.contentOrNull?.trim()?.toBooleanStrictOrNull() }
