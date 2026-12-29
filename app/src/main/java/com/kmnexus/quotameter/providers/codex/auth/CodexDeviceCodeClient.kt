package com.kmnexus.quotameter.providers.codex.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.domain.refresh.QuotaError
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class CodexDeviceCodeClient(
    private val httpClient: ProviderHttpClient,
    private val json: Json = defaultJson,
    private val userCodeEndpointUrl: String = CodexOAuthConfig.DEVICE_USER_CODE_ENDPOINT_URL,
    private val tokenEndpointUrl: String = CodexOAuthConfig.DEVICE_TOKEN_ENDPOINT_URL,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val clock: Clock = Clock.systemUTC(),
    private val allowInsecureHttpForTests: Boolean = false,
) {
    suspend fun requestDeviceCode(): Result<DeviceCodeChallenge> {
        val endpoint = when (
            val validation = validatedEndpoint(
                endpointUrl = userCodeEndpointUrl,
                invalidDigest = "codex_device_code_invalid_endpoint",
                insecureDigest = "codex_device_code_insecure_endpoint",
            )
        ) {
            is EndpointValidation.Invalid -> return Result.Failure(validation.error)
            is EndpointValidation.Valid -> validation.url
        }

        val response = try {
            httpClient.postJson(
                url = endpoint,
                jsonBody = json.encodeToString(
                    DeviceCodeRequestDto.serializer(),
                    DeviceCodeRequestDto(
                        clientId = CodexOAuthConfig.CLIENT_ID,
                        scope = CodexOAuthConfig.SCOPE,
                        redirectUri = CodexOAuthConfig.DEVICE_REDIRECT_URI,
                    ),
                ),
                headers = requestHeaders(),
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: IOException) {
            return Result.Failure(
                QuotaError.Network(diagnosticsDigest = "codex_device_code_network_error"),
            )
        } catch (_: IllegalArgumentException) {
            return Result.Failure(
                QuotaError.Network(diagnosticsDigest = "codex_device_code_invalid_endpoint"),
            )
        }

        return when (response.statusCode) {
            in SUCCESS_STATUS_RANGE -> decodeDeviceCodeChallenge(response.body)
            else -> mapRequestDeviceCodeFailure(response.statusCode, response.headers, response.body)
        }
    }

    suspend fun pollAuthorization(challenge: DeviceCodeChallenge): Result<DeviceCodeAuthorization> {
        if (challenge.deviceAuthId.isBlank()) {
            return Result.Failure(
                QuotaError.Network(diagnosticsDigest = "codex_device_authorization_invalid_challenge"),
            )
        }
        return when (
            val validation = validatedEndpoint(
                endpointUrl = tokenEndpointUrl,
                invalidDigest = "codex_device_authorization_invalid_endpoint",
                insecureDigest = "codex_device_authorization_insecure_endpoint",
            )
        ) {
            is EndpointValidation.Invalid -> Result.Failure(validation.error)
            is EndpointValidation.Valid -> executePollRequest(validation.url, challenge)
        }
    }

    private suspend fun executePollRequest(
        endpoint: String,
        challenge: DeviceCodeChallenge,
    ): Result<DeviceCodeAuthorization> =
        try {
            val response = httpClient.postJson(
                url = endpoint,
                jsonBody = json.encodeToString(
                    DeviceAuthorizationPollRequestDto.serializer(),
                    DeviceAuthorizationPollRequestDto(
                        clientId = CodexOAuthConfig.CLIENT_ID,
                        userCode = challenge.userCode,
                        deviceAuthId = challenge.deviceAuthId,
                        redirectUri = CodexOAuthConfig.DEVICE_REDIRECT_URI,
                    ),
                ),
                headers = requestHeaders(),
            )
            mapPollResponse(response.statusCode, response.headers, response.body)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: IOException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "codex_device_authorization_network_error"),
            )
        } catch (_: IllegalArgumentException) {
            Result.Failure(
                QuotaError.Network(diagnosticsDigest = "codex_device_authorization_invalid_endpoint"),
            )
        }

    private fun mapRequestDeviceCodeFailure(
        statusCode: Int,
        headers: Map<String, String>,
        body: String,
    ): Result<DeviceCodeChallenge> =
        when {
            isCloudflareChallenge(headers, body) -> Result.Failure(
                cloudflareBlockedError(diagnosticsDigest = "codex_device_code_blocked"),
            )
            statusCode == HTTP_FORBIDDEN ||
                statusCode == HTTP_NOT_FOUND ||
                errorCodeOf(body) in DEVICE_LOGIN_DISABLED_ERROR_CODES -> Result.Failure(
                QuotaError.Network(
                    diagnosticsDigest = "codex_device_code_disabled_$statusCode",
                    safeMessageKey = DEVICE_LOGIN_DISABLED_MESSAGE_KEY,
                ),
            )
            else -> Result.Failure(
                QuotaError.Network(diagnosticsDigest = "codex_device_code_http_$statusCode"),
            )
        }

    private fun mapPollResponse(
        statusCode: Int,
        headers: Map<String, String>,
        body: String,
    ): Result<DeviceCodeAuthorization> =
        when {
            statusCode in SUCCESS_STATUS_RANGE -> decodeAuthorization(body)
            isCloudflareChallenge(headers, body) -> Result.Failure(
                cloudflareBlockedError(diagnosticsDigest = "codex_device_authorization_blocked"),
            )
            else -> mapPollErrorCode(errorCodeOf(body))
                ?: if (statusCode == HTTP_FORBIDDEN || statusCode == HTTP_NOT_FOUND) {
                    Result.Pending
                } else {
                    Result.Failure(
                        QuotaError.Network(
                            diagnosticsDigest = "codex_device_authorization_http_$statusCode",
                        ),
                    )
                }
        }

    private fun mapPollErrorCode(code: String?): Result<DeviceCodeAuthorization>? =
        when (code) {
            null -> null
            SLOW_DOWN_STATUS -> Result.SlowDown
            in PENDING_STATUSES -> Result.Pending
            in EXPIRED_ERROR_CODES -> Result.Expired
            in ACCESS_DENIED_ERROR_CODES -> Result.Failure(
                QuotaError.Network(
                    diagnosticsDigest = "codex_device_authorization_denied",
                    safeMessageKey = ACCESS_DENIED_MESSAGE_KEY,
                ),
            )
            else -> null
        }

    private sealed interface EndpointValidation {
        data class Valid(val url: String) : EndpointValidation
        data class Invalid(val error: QuotaError) : EndpointValidation
    }

    private fun validatedEndpoint(
        endpointUrl: String,
        invalidDigest: String,
        insecureDigest: String,
    ): EndpointValidation {
        val endpoint = endpointUrl.toHttpUrlOrNull()
        val allowedHttp = allowInsecureHttpForTests && endpoint?.scheme == HTTP_SCHEME
        return when {
            endpoint == null -> EndpointValidation.Invalid(QuotaError.Network(diagnosticsDigest = invalidDigest))
            endpoint.scheme != HTTPS_SCHEME && !allowedHttp ->
                EndpointValidation.Invalid(QuotaError.Network(diagnosticsDigest = insecureDigest))
            else -> EndpointValidation.Valid(endpoint.toString())
        }
    }

    private fun requestHeaders(): Map<String, String> =
        mapOf(
            ACCEPT_HEADER to APPLICATION_JSON,
            USER_AGENT_HEADER to userAgent,
        )

    private fun validatedVerificationUri(candidate: String): String? {
        val candidateUrl = candidate.toHttpUrlOrNull() ?: return null
        val expectedUrl = CodexOAuthConfig.DEVICE_VERIFICATION_URL.toHttpUrlOrNull() ?: return null
        if (candidateUrl.scheme != expectedUrl.scheme) return null
        if (candidateUrl.host != expectedUrl.host) return null
        if (candidateUrl.port != expectedUrl.port) return null
        if (candidateUrl.username.isNotEmpty() || candidateUrl.password.isNotEmpty()) return null
        if (candidateUrl.encodedPath != expectedUrl.encodedPath) return null
        if (candidateUrl.encodedQuery != null || candidateUrl.encodedFragment != null) return null
        return expectedUrl.toString()
    }

    private fun decodeDeviceCodeChallenge(body: String): Result<DeviceCodeChallenge> =
        try {
            val response = json.decodeFromString<DeviceCodeChallengeResponseDto>(body)
            val userCode = response.userCode?.takeIf { it.isNotBlank() }
                ?: return deviceCodeDecodeFailure()
            val deviceAuthId = response.deviceAuthId?.takeIf { it.isNotBlank() }
                ?: return deviceCodeDecodeFailure()
            val intervalSeconds = response.intervalSeconds.positiveIntOrNull()
                ?: return deviceCodeDecodeFailure()
            val expiresInSeconds = response.expiresInSeconds.positiveIntOrNull()
                ?: response.expiresAt?.expiresInSecondsOrNull()
                ?: return deviceCodeDecodeFailure()
            val verificationUri = response.verificationUri?.takeIf { it.isNotBlank() }
                ?.let { unsafeCandidate ->
                    validatedVerificationUri(unsafeCandidate)
                        ?: return Result.Failure(
                            QuotaError.Network(
                                diagnosticsDigest = "codex_device_code_unsafe_verification_uri",
                            ),
                        )
                }
                ?: CodexOAuthConfig.DEVICE_VERIFICATION_URL

            Result.Success(
                DeviceCodeChallenge(
                    userCode = userCode,
                    deviceAuthId = deviceAuthId,
                    verificationUri = verificationUri,
                    intervalSeconds = intervalSeconds,
                    expiresInSeconds = expiresInSeconds,
                ),
            )
        } catch (_: SerializationException) {
            deviceCodeDecodeFailure()
        } catch (_: IllegalArgumentException) {
            deviceCodeDecodeFailure()
        }

    private fun decodeAuthorization(body: String): Result<DeviceCodeAuthorization> =
        try {
            mapPollErrorCode(errorCodeOf(body))?.let { return it }
            val response = json.decodeFromString<DeviceAuthorizationResponseDto>(body)
            val authorizationCode = response.authorizationCode?.takeIf { it.isNotBlank() }
                ?: return authorizationDecodeFailure()
            val codeVerifier = response.codeVerifier?.takeIf { it.isNotBlank() }
                ?: return authorizationDecodeFailure()

            Result.Success(
                DeviceCodeAuthorization(
                    authorizationCode = authorizationCode,
                    codeVerifier = codeVerifier,
                ),
            )
        } catch (_: SerializationException) {
            authorizationDecodeFailure()
        } catch (_: IllegalArgumentException) {
            authorizationDecodeFailure()
        }

    private fun errorCodeOf(body: String): String? =
        try {
            val root = json.parseToJsonElement(body) as? JsonObject ?: return null
            root.stringValue("error")
                ?: root.nestedStringValue(parent = "error", child = "code")
                ?: root.stringValue("status")
                ?: root.stringValue("code")
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun isCloudflareChallengeBody(body: String): Boolean {
        val loweredBody = body.lowercase()
        return CLOUDFLARE_CHALLENGE_MARKERS.any { marker -> marker in loweredBody }
    }

    private fun hasCloudflareMitigatedHeader(headers: Map<String, String>): Boolean =
        headers.containsKey(CF_MITIGATED_HEADER)

    private fun isCloudflareChallenge(headers: Map<String, String>, body: String): Boolean =
        hasCloudflareMitigatedHeader(headers) || isCloudflareChallengeBody(body)

    private fun cloudflareBlockedError(diagnosticsDigest: String): QuotaError =
        QuotaError.Network(
            diagnosticsDigest = diagnosticsDigest,
            safeMessageKey = LOGIN_BLOCKED_MESSAGE_KEY,
        )

    private fun JsonObject.stringValue(name: String): String? =
        (this[name] as? JsonPrimitive)
            ?.contentOrNull
            ?.lowercase()

    private fun JsonObject.nestedStringValue(parent: String, child: String): String? =
        ((this[parent] as? JsonObject)?.get(child) as? JsonPrimitive)
            ?.contentOrNull
            ?.lowercase()

    private fun JsonElement?.positiveIntOrNull(): Int? =
        (this as? JsonPrimitive)
            ?.contentOrNull
            ?.toIntOrNull()
            ?.takeIf { it > 0 }

    private fun String.expiresInSecondsOrNull(): Int? =
        try {
            Duration.between(clock.instant(), Instant.parse(this))
                .seconds
                .takeIf { it > 0 && it <= Int.MAX_VALUE }
                ?.toInt()
        } catch (_: DateTimeException) {
            null
        } catch (_: ArithmeticException) {
            null
        }

    private fun deviceCodeDecodeFailure(): Result.Failure =
        Result.Failure(
            QuotaError.Network(diagnosticsDigest = "codex_device_code_decode_error"),
        )

    private fun authorizationDecodeFailure(): Result.Failure =
        Result.Failure(
            QuotaError.Network(diagnosticsDigest = "codex_device_authorization_decode_error"),
        )

    sealed interface Result<out T> {
        class Success<out T>(
            val value: T,
        ) : Result<T> {
            override fun toString(): String = "Success(value=[REDACTED])"
        }

        object Pending : Result<Nothing> {
            override fun toString(): String = "Pending"
        }

        object SlowDown : Result<Nothing> {
            override fun toString(): String = "SlowDown"
        }

        object Expired : Result<Nothing> {
            override fun toString(): String = "Expired"
        }

        data class Failure(
            val error: QuotaError,
        ) : Result<Nothing>
    }

    companion object {
        val DEFAULT_USER_AGENT: String
            get() = ProviderHttpClient.defaultUserAgent()

        private const val ACCEPT_HEADER = "Accept"
        private const val USER_AGENT_HEADER = "User-Agent"
        private const val APPLICATION_JSON = "application/json"
        private const val HTTPS_SCHEME = "https"
        private const val HTTP_SCHEME = "http"
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private val SUCCESS_STATUS_RANGE = 200..299
        private const val LOGIN_BLOCKED_MESSAGE_KEY = "error_login_blocked"
        private const val ACCESS_DENIED_MESSAGE_KEY = "error_codex_access_denied"
        private const val DEVICE_LOGIN_DISABLED_MESSAGE_KEY = "error_codex_device_login_disabled"
        private const val CF_MITIGATED_HEADER = "cf-mitigated"
        private const val SLOW_DOWN_STATUS = "slow_down"
        private val CLOUDFLARE_CHALLENGE_MARKERS = listOf("cf-chl", "__cf_chl", "just a moment")
        private val PENDING_STATUSES = setOf(
            "authorization_pending",
            "deviceauth_authorization_pending",
            "pending",
        )
        private val EXPIRED_ERROR_CODES = setOf(
            "expired_token",
            "device_code_expired",
        )
        private val ACCESS_DENIED_ERROR_CODES = setOf(
            "access_denied",
            "authorization_denied",
        )
        private val DEVICE_LOGIN_DISABLED_ERROR_CODES = setOf(
            "device_code_disabled",
            "device_auth_disabled",
            "deviceauth_disabled",
            "unauthorized_client",
        )
        private val defaultJson = Json {
            ignoreUnknownKeys = true
        }
    }
}

data class DeviceCodeChallenge(
    val userCode: String,
    val deviceAuthId: String,
    val verificationUri: String,
    val intervalSeconds: Int,
    val expiresInSeconds: Int,
) {
    override fun toString(): String =
        "DeviceCodeChallenge(" +
            "userCode=[REDACTED], " +
            "deviceAuthId=[REDACTED], " +
            "verificationUri=$verificationUri, " +
            "intervalSeconds=$intervalSeconds, " +
            "expiresInSeconds=$expiresInSeconds" +
            ")"
}

data class DeviceCodeAuthorization(
    val authorizationCode: String,
    val codeVerifier: String,
) {
    override fun toString(): String =
        "DeviceCodeAuthorization(authorizationCode=[REDACTED], codeVerifier=[REDACTED])"
}

@Serializable
private data class DeviceCodeRequestDto(
    @SerialName("client_id")
    val clientId: String,
    val scope: String,
    @SerialName("redirect_uri")
    val redirectUri: String,
)

@Serializable
private data class DeviceAuthorizationPollRequestDto(
    @SerialName("client_id")
    val clientId: String,
    @SerialName("user_code")
    val userCode: String,
    @SerialName("device_auth_id")
    val deviceAuthId: String,
    @SerialName("redirect_uri")
    val redirectUri: String,
)

@Serializable
private data class DeviceCodeChallengeResponseDto(
    @SerialName("user_code")
    val userCode: String? = null,
    @SerialName("device_auth_id")
    val deviceAuthId: String? = null,
    @SerialName("verification_uri")
    val verificationUri: String? = null,
    @SerialName("interval")
    val intervalSeconds: JsonElement? = null,
    @SerialName("expires_in")
    val expiresInSeconds: JsonElement? = null,
    @SerialName("expires_at")
    val expiresAt: String? = null,
)

@Serializable
private data class DeviceAuthorizationResponseDto(
    @SerialName("authorization_code")
    val authorizationCode: String? = null,
    @SerialName("code_verifier")
    val codeVerifier: String? = null,
)
