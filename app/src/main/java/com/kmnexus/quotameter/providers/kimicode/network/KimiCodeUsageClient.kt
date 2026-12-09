package com.kmnexus.quotameter.providers.kimicode.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.canonicalAllowedOrigin
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.kimicode.dto.KimiCodeUsageResponseDto
import com.kmnexus.quotameter.providers.kimicode.mapper.KimiCodeUsageMapper
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class KimiCodeUsageClient(
    private val httpClient: ProviderHttpClient,
    internal val allowInsecureBaseUrlForTests: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchUsage(apiKey: String, baseUrl: String = DEFAULT_BASE_URL): Result {
        val sanitizedKey = sanitizeHeaderValue(apiKey)
        val resolvedBase = if (allowInsecureBaseUrlForTests) {
            baseUrl.trim().trimEnd('/')
        } else {
            canonicalBaseUrl(baseUrl)
        }
        return when {
            sanitizedKey == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "kimi_code_invalid_request"))
            resolvedBase == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "kimi_code_invalid_base_url"))
            else -> executeRequest(sanitizedKey, usageUrl(resolvedBase))
        }
    }

    private suspend fun executeRequest(sanitizedKey: String, url: String): Result =
        try {
            val response = httpClient.get(
                url = url,
                headers = mapOf(
                    "Authorization" to "Bearer $sanitizedKey",
                    "Accept" to "application/json",
                ),
            )
            when (response.statusCode) {
                in HTTP_SUCCESS_RANGE -> decodeSuccess(response.body)
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                    QuotaError.AuthRequired(
                        httpStatus = response.statusCode,
                        diagnosticsDigest = "kimi_code_auth_required_${response.statusCode}",
                    ),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "kimi_code_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "kimi_code_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "kimi_code_invalid_request"))
        }

    private fun usageUrl(baseUrl: String): String {
        val trimmed = baseUrl.trimEnd('/')
        return if (trimmed.endsWith(CODING_PATH)) "$trimmed/usages" else "$trimmed$CODING_PATH$USAGE_PATH"
    }

    private fun decodeSuccess(body: String): Result =
        try {
            val dto = json.decodeFromString<KimiCodeUsageResponseDto>(body)
            if (KimiCodeUsageMapper.buildWindows(dto).isEmpty()) {
                Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "kimi_code_no_quota_windows"),
                )
            } else {
                Result.Success(dto)
            }
        } catch (_: SerializationException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "kimi_code_decode_error"),
            )
        } catch (_: IllegalArgumentException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "kimi_code_decode_error"),
            )
        }

    sealed interface Result {
        data class Success(val dto: KimiCodeUsageResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.kimi.com"
        internal val ALLOWED_ORIGINS = setOf("https://api.kimi.com", "https://api.kimi.ai")
        private const val CODING_PATH = "/coding/v1"
        private const val USAGE_PATH = "/usages"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private val HTTP_SUCCESS_RANGE = 200..299

        internal fun canonicalBaseUrl(rawUrl: String): String? =
            canonicalAllowedOrigin(rawUrl.trim().trimEnd('/').removeSuffix(CODING_PATH), ALLOWED_ORIGINS)
    }
}
