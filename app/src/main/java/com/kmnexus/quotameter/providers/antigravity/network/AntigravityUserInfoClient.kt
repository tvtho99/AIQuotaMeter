package com.kmnexus.quotameter.providers.antigravity.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

data class AntigravityGoogleIdentity(
    val email: String,
    val accountKey: String,
    val name: String? = null,
) {
    override fun toString(): String =
        "AntigravityGoogleIdentity(email=[REDACTED], accountKey=[REDACTED])"
}

class AntigravityUserInfoClient(
    private val httpClient: ProviderHttpClient,
    private val userInfoUrl: String = DEFAULT_USERINFO_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchIdentity(accessToken: String): Result {
        val sanitizedToken = sanitizeHeaderValue(accessToken)
        return if (sanitizedToken == null) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_userinfo_invalid_request"))
        } else {
            val headers = mapOf(
                "Authorization" to "Bearer $sanitizedToken",
                "Accept" to "application/json",
            )
            try {
                val response = httpClient.get(url = userInfoUrl, headers = headers)
                mapResponse(response.statusCode, response.body)
            } catch (_: IOException) {
                Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_userinfo_network"))
            } catch (_: IllegalArgumentException) {
                Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_userinfo_invalid_request"))
            }
        }
    }

    private fun mapResponse(statusCode: Int, body: String): Result =
        when (statusCode) {
            in HTTP_SUCCESS_RANGE -> parseIdentity(body)
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                QuotaError.AuthRequired(
                    httpStatus = statusCode,
                    diagnosticsDigest = "antigravity_userinfo_auth_$statusCode",
                ),
            )
            else -> Result.Failure(
                QuotaError.Network(diagnosticsDigest = "antigravity_userinfo_http_$statusCode"),
            )
        }

    private fun parseIdentity(body: String): Result {
        val dto = try {
            json.decodeFromString<GoogleUserInfoDto>(body)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        val normalizedEmail = dto?.let { normalizeAntigravityEmail(it.email) }
        return when {
            dto == null -> Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_userinfo_decode_error"))
            normalizedEmail == null ->
                Result.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_userinfo_no_email"))
            else -> Result.Success(
                AntigravityGoogleIdentity(
                    email = normalizedEmail,
                    accountKey = antigravityAccountKey(normalizedEmail),
                    name = dto.name?.trim()?.takeIf { it.isNotEmpty() },
                ),
            )
        }
    }

    @Serializable
    private data class GoogleUserInfoDto(
        val email: String? = null,
        val name: String? = null,
    )

    sealed interface Result {
        data class Success(val identity: AntigravityGoogleIdentity) : Result
        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        const val DEFAULT_USERINFO_URL = "https://www.googleapis.com/oauth2/v2/userinfo"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private val HTTP_SUCCESS_RANGE = 200..299
    }
}

internal fun normalizeAntigravityEmail(raw: String?): String? =
    raw?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }

internal fun antigravityAccountKey(normalizedEmail: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update("antigravity".toByteArray(Charsets.UTF_8))
    digest.update(0)
    digest.update(normalizedEmail.toByteArray(Charsets.UTF_8))
    digest.update(0)
    val hex = digest.digest().joinToString("") { "%02x".format(Locale.US, it) }
    return "sha256:$hex"
}
