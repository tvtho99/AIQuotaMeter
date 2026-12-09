package com.kmnexus.codexmeter.providers.common.auth

import com.kmnexus.codexmeter.core.network.ProviderHttpClient
import com.kmnexus.codexmeter.core.network.sanitizeHeaderValue
import com.kmnexus.codexmeter.domain.refresh.QuotaError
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
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                QuotaError.AuthRequired(
                    httpStatus = statusCode,
                    diagnosticsDigest = "${diagnosticsPrefix}_${stage}_auth_$statusCode",
                ),
            )
            in HTTP_CLIENT_ERROR_RANGE -> {
                val errorCode = extractErrorCode(body)
                if (errorCode in TERMINAL_AUTH_ERROR_CODES) {
                    Result.Failure(
                        QuotaError.AuthRequired(
                            httpStatus = statusCode,
                            diagnosticsDigest = "${diagnosticsPrefix}_${stage}_$errorCode",
                        ),
                    )
                } else {
                    Result.Failure(
                        QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_http_$statusCode"),
                    )
                }
            }
            else -> Result.Failure(
                QuotaError.Network(diagnosticsDigest = "${diagnosticsPrefix}_${stage}_http_$statusCode"),
            )
        }

    private fun extractErrorCode(body: String): String? =
        try {
            val root = json.parseToJsonElement(body) as? JsonObject ?: return null
            val error = root["error"] as? JsonPrimitive ?: return null
            if (!error.isString) return null
            error.content.trim().takeIf { it.isNotEmpty() }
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

    private companion object {
        const val HTTP_UNAUTHORIZED = 401
        const val HTTP_FORBIDDEN = 403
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
