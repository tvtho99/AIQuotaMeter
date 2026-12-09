package com.kmnexus.quotameter.providers.deepseek.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.deepseek.dto.DeepSeekBalanceResponseDto
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class DeepSeekBalanceClient(private val httpClient: ProviderHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val url = "https://api.deepseek.com/user/balance"

    suspend fun fetchBalance(apiKey: String): Result {
        val sanitizedKey = sanitizeHeaderValue(apiKey)
            ?: return Result.Failure(QuotaError.Network(diagnosticsDigest = "deepseek_invalid_request"))
        return try {
            val response = httpClient.get(
                url = url,
                headers = mapOf("Authorization" to "Bearer $sanitizedKey"),
            )
            when (response.statusCode) {
                in HTTP_SUCCESS_RANGE -> decodeSuccess(response.body)
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                    QuotaError.AuthRequired(
                        httpStatus = response.statusCode,
                        diagnosticsDigest = "deepseek_auth_required_${response.statusCode}",
                    ),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "deepseek_http_${response.statusCode}"),
                )
            }
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "deepseek_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "deepseek_invalid_request"))
        }
    }

    private fun decodeSuccess(body: String): Result =
        try {
            Result.Success(json.decodeFromString<DeepSeekBalanceResponseDto>(body))
        } catch (_: SerializationException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "deepseek_decode_error"),
            )
        } catch (_: IllegalArgumentException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "deepseek_decode_error"),
            )
        }

    sealed interface Result {
        data class Success(val dto: DeepSeekBalanceResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        val HTTP_SUCCESS_RANGE = 200..299
    }
}
