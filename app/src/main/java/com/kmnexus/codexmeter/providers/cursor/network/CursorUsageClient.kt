package com.kmnexus.codexmeter.providers.cursor.network

import com.kmnexus.codexmeter.core.network.ProviderHttpClient
import com.kmnexus.codexmeter.core.network.sanitizeHeaderValue
import com.kmnexus.codexmeter.domain.refresh.QuotaError
import com.kmnexus.codexmeter.providers.cursor.dto.CursorUsageResponseDto
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class CursorUsageClient(private val httpClient: ProviderHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val url = "https://www.cursor.com/api/usage-summary"

    suspend fun fetchUsage(cookieValue: String): Result {
        val sanitizedCookie = sanitizeHeaderValue(cookieValue, allowSpaces = true)
            ?: return Result.Failure(QuotaError.Network(diagnosticsDigest = "cursor_invalid_request"))
        val cookieHeader = if (COOKIE_NAME_PREFIX.containsMatchIn(sanitizedCookie)) {
            sanitizedCookie
        } else {
            "WorkosCursorSessionToken=$sanitizedCookie"
        }
        return try {
            val response = httpClient.get(
                url = url,
                headers = mapOf(
                    "Cookie" to cookieHeader,
                    "Accept" to "application/json",
                ),
            )
            mapResponse(response.statusCode, response.body)
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "cursor_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "cursor_invalid_request"))
        }
    }

    private fun mapResponse(statusCode: Int, body: String): Result =
        when (statusCode) {
            in HTTP_SUCCESS_RANGE -> decodeSuccess(body)
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                QuotaError.AuthRequired(
                    httpStatus = statusCode,
                    diagnosticsDigest = "cursor_auth_required_$statusCode",
                ),
            )
            else -> Result.Failure(
                QuotaError.Network(diagnosticsDigest = "cursor_http_$statusCode"),
            )
        }

    private fun decodeSuccess(body: String): Result =
        try {
            Result.Success(json.decodeFromString<CursorUsageResponseDto>(body))
        } catch (_: SerializationException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "cursor_decode_error"),
            )
        } catch (_: IllegalArgumentException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "cursor_decode_error"),
            )
        }

    sealed interface Result {
        data class Success(val dto: CursorUsageResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        val HTTP_SUCCESS_RANGE = 200..299
        val COOKIE_NAME_PREFIX = Regex("^[A-Za-z0-9!#\$%&'*+.^_`|~-]+=[^=]")
    }
}
