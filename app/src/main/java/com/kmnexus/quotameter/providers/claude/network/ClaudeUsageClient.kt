package com.kmnexus.quotameter.providers.claude.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.claude.dto.ClaudeUsageResponseDto
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class ClaudeUsageClient(private val httpClient: ProviderHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val url = "https://api.anthropic.com/api/oauth/usage"

    suspend fun fetchUsage(accessToken: String): Result {
        val sanitizedToken = sanitizeHeaderValue(accessToken)
        return if (sanitizedToken == null) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "claude_invalid_request"))
        } else {
            executeRequest(sanitizedToken)
        }
    }

    private suspend fun executeRequest(sanitizedToken: String): Result =
        try {
            val response = httpClient.get(
                url = url,
                headers = mapOf(
                    "Authorization" to "Bearer $sanitizedToken",
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "anthropic-beta" to "oauth-2025-04-20",
                    "User-Agent" to "claude-code/2.1.0",
                ),
            )
            when (response.statusCode) {
                in 200..299 -> decodeSuccess(response.body)
                401, 403 -> Result.Failure(
                    QuotaError.AuthRequired(
                        httpStatus = response.statusCode,
                        diagnosticsDigest = "claude_auth_required_${response.statusCode}",
                    ),
                )
                HTTP_RATE_LIMITED -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "claude_rate_limited_429"),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "claude_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "claude_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "claude_invalid_request"))
        }

    private fun decodeSuccess(body: String): Result =
        try {
            Result.Success(json.decodeFromString<ClaudeUsageResponseDto>(body))
        } catch (_: SerializationException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "claude_decode_error"),
            )
        } catch (_: IllegalArgumentException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "claude_decode_error"),
            )
        }

    sealed interface Result {
        data class Success(val dto: ClaudeUsageResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    private companion object {
        const val HTTP_RATE_LIMITED = 429
    }
}
