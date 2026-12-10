package com.kmnexus.quotameter.providers.common.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import java.io.IOException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

class OAuthTokenClient(
    private val httpClient: ProviderHttpClient,
    private val tokenEndpoint: String,
    private val clientId: String,
    private val clientSecret: String? = null,
    private val diagnosticsPrefix: String = "oauth",
    private val useJsonBody: Boolean = false,
    private val userAgent: String? = null,
    private val json: Json = Json { ignoreUnknownKeys = true },
) {
    suspend fun exchangeAuthorizationCode(
        code: String,
        codeVerifier: String,
        redirectUri: String,
        state: String? = null,
    ): Result =
        post(
            buildMap {
                put("grant_type", "authorization_code")
                put("client_id", clientId)
                clientSecret?.takeIf { it.isNotBlank() }?.let { put("client_secret", it) }
                put("code", code)
                // Anthropic validates `state` in the token exchange (mirrors Hermes / Claude Code).
                state?.let { put("state", it) }
                put("code_verifier", codeVerifier)
                put("redirect_uri", redirectUri)
            },
            stage = "exchange",
        )

    suspend fun refresh(refreshToken: String): Result =
        post(
            buildMap {
                put("grant_type", "refresh_token")
                put("client_id", clientId)
                clientSecret?.takeIf { it.isNotBlank() }?.let { put("client_secret", it) }
                put("refresh_token", refreshToken)
            },
            stage = "refresh",
        )

    private suspend fun post(fields: Map<String, String>, stage: String): Result {
        val sanitizedUserAgent = sanitizeHeaderValue(userAgent, allowSpaces = true)
        if (userAgent != null && sanitizedUserAgent == null) return invalidRequest(stage)
        val headers = buildMap {
            put("Accept", "application/json")
            sanitizedUserAgent?.let { put("User-Agent", it) }
        }
        return try {
            val response = if (useJsonBody) {
                val body = JsonObject(fields.mapValues { JsonPrimitive(it.value) }).toString()
                httpClient.postJson(url = tokenEndpoint, jsonBody = body, headers = headers)
            } else {
                httpClient.postForm(url = tokenEndpoint, formFields = fields, headers = headers)
            }
            mapResponse(response.statusCode, response.body, stage)
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_network"))
        } catch (_: IllegalArgumentException) {
            invalidRequest(stage)
        }
    }

    private fun mapResponse(statusCode: Int, body: String, stage: String): Result =
        when (statusCode) {
            in HTTP_SUCCESS_RANGE -> parse(body, stage)
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> mapUnauthorizedError(statusCode, body, stage)
            in HTTP_CLIENT_ERROR_RANGE -> mapClientError(statusCode, body, stage)
            else -> Result.Failure(
                QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_http_$statusCode"),
            )
        }

    private fun mapUnauthorizedError(statusCode: Int, body: String, stage: String): Result.Failure {
        val details = extractErrorDetails(body)
        val digest = if (details?.error == ERROR_INVALID_CLIENT) {
            "${diagnosticsPrefix}_${stage}_$CLIENT_CONFIG_SUFFIX"
        } else {
            "${diagnosticsPrefix}_${stage}_auth_$statusCode"
        }
        return Result.Failure(QuotaError.AuthRequired(httpStatus = statusCode, diagnosticsDigest = digest))
    }

    private fun mapClientError(statusCode: Int, body: String, stage: String): Result.Failure {
        val details = extractErrorDetails(body)
        val isClientConfig = details?.error == ERROR_INVALID_CLIENT ||
            (
                details?.error == ERROR_INVALID_REQUEST &&
                    details.description?.contains(CLIENT_SECRET_HINT, ignoreCase = true) == true
            )
        val error = when {
            isClientConfig -> QuotaError.AuthRequired(
                httpStatus = statusCode,
                diagnosticsDigest = "${diagnosticsPrefix}_${stage}_$CLIENT_CONFIG_SUFFIX",
            )
            details?.error in TERMINAL_AUTH_ERROR_CODES -> QuotaError.AuthRequired(
                httpStatus = statusCode,
                diagnosticsDigest = "${diagnosticsPrefix}_${stage}_${details?.error}",
            )
            else -> QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_http_$statusCode")
        }
        return Result.Failure(error)
    }

    private fun extractErrorDetails(body: String): ErrorDetails? =
        try {
            val root = json.parseToJsonElement(body) as? JsonObject
            val error = (root?.get("error") as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val description = (root?.get("error_description") as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            if (error == null && description == null) null else ErrorDetails(error, description)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun invalidRequest(stage: String): Result.Failure =
        Result.Failure(QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_invalid_request"))

    internal fun parse(body: String, stage: String): Result =
        try {
            val dto = json.decodeFromString<TokenResponseDto>(body)
            val accessToken = dto.accessToken?.takeIf { it.isNotBlank() }
                ?: return Result.Failure(
                    QuotaError.Network(
                        diagnosticsDigest = "${diagnosticsPrefix}_${stage}_no_access_token",
                    ),
                )
            Result.Success(
                OAuthTokens(
                    accessToken = accessToken,
                    refreshToken = dto.refreshToken?.takeIf { it.isNotBlank() },
                    expiresInSeconds = dto.expiresIn,
                    idToken = dto.idToken?.takeIf { it.isNotBlank() },
                ),
            )
        } catch (_: SerializationException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_decode_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_decode_error"))
        }

    data class OAuthTokens(
        val accessToken: String,
        val refreshToken: String?,
        val expiresInSeconds: Long?,
        val idToken: String?,
    )

    sealed interface Result {
        data class Success(val tokens: OAuthTokens) : Result
        data class Failure(val error: QuotaError) : Result
    }

    @Serializable
    private data class TokenResponseDto(
        @SerialName("access_token") val accessToken: String? = null,
        @SerialName("refresh_token") val refreshToken: String? = null,
        @SerialName("expires_in") val expiresIn: Long? = null,
        @SerialName("id_token") val idToken: String? = null,
    )

    private data class ErrorDetails(
        val error: String?,
        val description: String?,
    )

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
        const val ERROR_INVALID_CLIENT = "invalid_client"
        const val ERROR_INVALID_REQUEST = "invalid_request"
        const val CLIENT_SECRET_HINT = "client_secret"
        const val CLIENT_CONFIG_SUFFIX = "client_config"
        val HTTP_SUCCESS_RANGE = 200..299
        val HTTP_CLIENT_ERROR_RANGE = 400..499
        val TERMINAL_AUTH_ERROR_CODES = setOf(
            "invalid_grant",
            "expired_token",
            "refresh_token_reused",
            "refresh_token_invalidated",
            "refresh_token_expired",
            "refresh_token_revoked",
        )
    }
}
