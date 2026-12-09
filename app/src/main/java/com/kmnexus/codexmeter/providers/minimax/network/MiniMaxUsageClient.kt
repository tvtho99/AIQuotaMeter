package com.kmnexus.codexmeter.providers.minimax.network

import com.kmnexus.codexmeter.core.network.ProviderHttpClient
import com.kmnexus.codexmeter.core.network.canonicalAllowedOrigin
import com.kmnexus.codexmeter.core.network.sanitizeHeaderValue
import com.kmnexus.codexmeter.domain.refresh.QuotaError
import com.kmnexus.codexmeter.providers.minimax.dto.MiniMaxUsageResponseDto
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class MiniMaxUsageClient(
    private val httpClient: ProviderHttpClient,
    internal val allowInsecureBaseUrlForTests: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchUsage(apiKey: String, baseUrl: String = DEFAULT_BASE_URL): Result {
        val sanitizedKey = sanitizeHeaderValue(apiKey)
        val resolvedBase = if (allowInsecureBaseUrlForTests) {
            baseUrl.trim().trimEnd('/')
        } else {
            canonicalAllowedOrigin(baseUrl, ALLOWED_ORIGINS)
        }
        return when {
            sanitizedKey == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "minimax_invalid_request"))
            resolvedBase == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "minimax_invalid_base_url"))
            else -> executeRequest(sanitizedKey, "$resolvedBase$USAGE_PATH")
        }
    }

    private suspend fun executeRequest(sanitizedKey: String, url: String): Result =
        try {
            val response = httpClient.get(
                url = url,
                headers = mapOf(
                    "Authorization" to "Bearer $sanitizedKey",
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "MM-API-Source" to "CodexMeter",
                ),
            )
            when (response.statusCode) {
                in HTTP_SUCCESS_RANGE -> decodeSuccess(response.body)
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                    QuotaError.AuthRequired(
                        httpStatus = response.statusCode,
                        diagnosticsDigest = "minimax_auth_required_${response.statusCode}",
                    ),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "minimax_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "minimax_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "minimax_invalid_request"))
        }

    private fun decodeSuccess(body: String): Result =
        try {
            val dto = json.decodeFromString<MiniMaxUsageResponseDto>(body)
            val status = dto.statusCode
            when {
                status == null || status == 0 -> Result.Success(dto)
                status == 1004 ||
                    dto.statusMessage?.contains("login", ignoreCase = true) == true ->
                    Result.Failure(
                        QuotaError.AuthRequired(
                            httpStatus = null,
                            diagnosticsDigest = "minimax_status_${status}",
                        ),
                    )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "minimax_status_${status}"),
                )
            }
        } catch (_: SerializationException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "minimax_decode_error"),
            )
        } catch (_: IllegalArgumentException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "minimax_decode_error"),
            )
        }

    sealed interface Result {
        data class Success(val dto: MiniMaxUsageResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.minimax.io"
        internal val ALLOWED_ORIGINS = setOf("https://api.minimax.io", "https://api.minimaxi.com")
        private const val USAGE_PATH = "/v1/api/openplatform/coding_plan/remains"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private val HTTP_SUCCESS_RANGE = 200..299
    }
}
