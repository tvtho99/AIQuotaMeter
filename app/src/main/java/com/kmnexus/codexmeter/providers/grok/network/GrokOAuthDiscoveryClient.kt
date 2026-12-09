package com.kmnexus.codexmeter.providers.grok.network

import com.kmnexus.codexmeter.core.network.ProviderHttpClient
import com.kmnexus.codexmeter.domain.refresh.QuotaError
import com.kmnexus.codexmeter.providers.grok.auth.GrokOAuthConfig
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class GrokOAuthDiscoveryClient(
    private val httpClient: ProviderHttpClient,
    private val json: Json = defaultJson,
    private val discoveryUrl: String = GrokOAuthConfig.DISCOVERY_URL,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val allowInsecureHttpForTests: Boolean = false,
) {
    suspend fun fetchEndpoints(): Result<GrokOAuthEndpoints> {
        val endpoint = when (val validation = validatedDiscoveryUrl()) {
            is EndpointValidation.Invalid -> return Result.Failure(validation.error)
            is EndpointValidation.Valid -> validation.url
        }

        val response = try {
            httpClient.get(
                url = endpoint,
                headers = requestHeaders(),
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: IOException) {
            return Result.Failure(
                QuotaError.Network(diagnosticsDigest = "grok_discovery_network_error"),
            )
        } catch (_: IllegalArgumentException) {
            return Result.Failure(
                QuotaError.Network(diagnosticsDigest = "grok_discovery_invalid_endpoint"),
            )
        }

        return when (response.statusCode) {
            in SUCCESS_STATUS_RANGE -> decodeEndpoints(response.body)
            else -> Result.Failure(
                QuotaError.Network(diagnosticsDigest = "grok_discovery_http_${response.statusCode}"),
            )
        }
    }

    private sealed interface EndpointValidation {
        data class Valid(val url: String) : EndpointValidation
        data class Invalid(val error: QuotaError) : EndpointValidation
    }

    private fun validatedDiscoveryUrl(): EndpointValidation {
        val endpoint = discoveryUrl.toHttpUrlOrNull()
        val allowedHttp = allowInsecureHttpForTests && endpoint?.scheme == HTTP_SCHEME
        val hasUserInfo = endpoint != null && (endpoint.username.isNotEmpty() || endpoint.password.isNotEmpty())
        val hasInvalidPortOrAuth = !allowInsecureHttpForTests &&
            (endpoint?.port != HTTPS_DEFAULT_PORT || hasUserInfo)
        return when {
            endpoint == null -> invalidEndpoint("grok_discovery_invalid_endpoint")
            endpoint.scheme != HTTPS_SCHEME && !allowedHttp ->
                invalidEndpoint("grok_discovery_insecure_endpoint")
            !allowInsecureHttpForTests && endpoint.host != AUTHORITY_HOST ->
                invalidEndpoint("grok_discovery_untrusted_host")
            hasInvalidPortOrAuth -> invalidEndpoint("grok_discovery_invalid_endpoint")
            else -> EndpointValidation.Valid(endpoint.toString())
        }
    }

    private fun invalidEndpoint(digest: String): EndpointValidation.Invalid =
        EndpointValidation.Invalid(QuotaError.Network(diagnosticsDigest = digest))

    private fun requestHeaders(): Map<String, String> =
        mapOf(
            ACCEPT_HEADER to APPLICATION_JSON,
            USER_AGENT_HEADER to userAgent,
        )

    private fun decodeEndpoints(body: String): Result<GrokOAuthEndpoints> =
        try {
            val response = json.decodeFromString<GrokDiscoveryResponseDto>(body)
            val deviceAuthorizationEndpoint = response.deviceAuthorizationEndpoint?.takeIf { it.isNotBlank() }
                ?: return Result.Failure(
                    QuotaError.Network(
                        diagnosticsDigest = "grok_discovery_missing_device_authorization_endpoint",
                    ),
                )
            val tokenEndpoint = response.tokenEndpoint?.takeIf { it.isNotBlank() }
                ?: return Result.Failure(
                    QuotaError.Network(
                        diagnosticsDigest = "grok_discovery_missing_token_endpoint",
                    ),
                )
            val normalizedDeviceEndpoint = trustedEndpointUrl(deviceAuthorizationEndpoint)
            val normalizedTokenEndpoint = trustedEndpointUrl(tokenEndpoint)
            if (normalizedDeviceEndpoint == null || normalizedTokenEndpoint == null) {
                return Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "grok_discovery_untrusted_host"),
                )
            }
            if (response.issuer?.trimEnd('/') != GrokOAuthConfig.ISSUER_URL) {
                return Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "grok_discovery_untrusted_issuer"),
                )
            }

            Result.Success(
                GrokOAuthEndpoints(
                    deviceAuthorizationEndpoint = normalizedDeviceEndpoint,
                    tokenEndpoint = normalizedTokenEndpoint,
                ),
            )
        } catch (_: SerializationException) {
            discoveryDecodeFailure()
        } catch (_: IllegalArgumentException) {
            discoveryDecodeFailure()
        }

    private fun trustedEndpointUrl(candidate: String): String? =
        candidate.toHttpUrlOrNull()?.takeIf { url ->
            val validTransport = url.scheme == HTTPS_SCHEME && url.port == HTTPS_DEFAULT_PORT
            val noUserInfo = url.username.isEmpty() && url.password.isEmpty()
            validTransport && noUserInfo && url.host == AUTHORITY_HOST
        }?.toString()

    private fun discoveryDecodeFailure(): Result.Failure =
        Result.Failure(
            QuotaError.Network(diagnosticsDigest = "grok_discovery_decode_error"),
        )

    sealed interface Result<out T> {
        class Success<out T>(
            val value: T,
        ) : Result<T> {
            override fun toString(): String = "Success(value=$value)"
        }

        data class Failure(
            val error: QuotaError,
        ) : Result<Nothing>
    }

    companion object {
        val DEFAULT_USER_AGENT: String
            get() = ProviderHttpClient.defaultUserAgent()

        private const val HTTPS_DEFAULT_PORT = 443

        private const val ACCEPT_HEADER = "Accept"
        private const val USER_AGENT_HEADER = "User-Agent"
        private const val APPLICATION_JSON = "application/json"
        private const val HTTPS_SCHEME = "https"
        private const val HTTP_SCHEME = "http"
        private val SUCCESS_STATUS_RANGE = 200..299
        private val AUTHORITY_HOST = GrokOAuthConfig.ISSUER_URL.toHttpUrl().host
        private val defaultJson = Json {
            ignoreUnknownKeys = true
        }
    }
}

data class GrokOAuthEndpoints(
    val deviceAuthorizationEndpoint: String,
    val tokenEndpoint: String,
)

@Serializable
private data class GrokDiscoveryResponseDto(
    @SerialName("issuer")
    val issuer: String? = null,
    @SerialName("device_authorization_endpoint")
    val deviceAuthorizationEndpoint: String? = null,
    @SerialName("token_endpoint")
    val tokenEndpoint: String? = null,
)
