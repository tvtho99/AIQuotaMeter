package com.kmnexus.quotameter.providers.grok.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.core.network.canonicalAllowedOrigin
import com.kmnexus.quotameter.core.network.sanitizeHeaderValue
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.grok.dto.GrokBillingPeriodDto
import com.kmnexus.quotameter.providers.grok.dto.GrokBillingResponseDto
import com.kmnexus.quotameter.providers.grok.dto.GrokProductUsageDto
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

class GrokBillingClient(
    private val httpClient: ProviderHttpClient,
    internal val allowInsecureBaseUrlForTests: Boolean = false,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchBilling(
        accessToken: String,
        baseUrl: String = DEFAULT_BASE_URL,
    ): Result {
        val sanitizedToken = sanitizeHeaderValue(accessToken)
        val resolvedBase = if (allowInsecureBaseUrlForTests) {
            baseUrl.trim().trimEnd('/')
        } else {
            canonicalAllowedOrigin(baseUrl, ALLOWED_ORIGINS)
        }
        return when {
            sanitizedToken == null ->
                Result.Failure(QuotaError.Network(diagnosticsDigest = "grok_billing_invalid_request"))
            resolvedBase == null ->
                Result.Failure(QuotaError.Network(diagnosticsDigest = "grok_billing_invalid_base_url"))
            else -> executeRequest(sanitizedToken, "$resolvedBase$BILLING_PATH")
        }
    }

    private suspend fun executeRequest(sanitizedToken: String, url: String): Result =
        try {
            val response = httpClient.get(
                url = url,
                headers = mapOf(
                    AUTHORIZATION_HEADER to "Bearer $sanitizedToken",
                    ACCEPT_HEADER to APPLICATION_JSON,
                    TOKEN_AUTH_HEADER to GROK_CLI_AUTH_HEADER,
                    CLIENT_VERSION_HEADER to CLIENT_VERSION,
                ),
            )
            when (response.statusCode) {
                in HTTP_SUCCESS_RANGE -> decodeSuccess(response.body)
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> Result.Failure(
                    QuotaError.AuthRequired(
                        httpStatus = response.statusCode,
                        diagnosticsDigest = "grok_billing_auth_required_${response.statusCode}",
                    ),
                )
                else -> Result.Failure(
                    QuotaError.Network(diagnosticsDigest = "grok_billing_http_${response.statusCode}"),
                )
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: IOException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "grok_billing_network_error"))
        } catch (_: IllegalArgumentException) {
            Result.Failure(QuotaError.Network(diagnosticsDigest = "grok_billing_invalid_request"))
        }

    private fun decodeSuccess(body: String): Result {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return Result.Failure(QuotaError.Network(diagnosticsDigest = "grok_billing_decode_error"))

        val config = (root["config"] as? JsonObject) ?: root
        return Result.Success(
            GrokBillingResponseDto(
                currentPeriod = (config["currentPeriod"] as? JsonObject)?.let { period ->
                    GrokBillingPeriodDto(
                        type = period["type"].asString(),
                        start = period["start"].asString(),
                        end = period["end"].asString(),
                    )
                },
                creditUsagePercent = config["creditUsagePercent"].asDouble(),
                productUsage = (config["productUsage"] as? JsonArray)
                    ?.mapNotNull { entry -> entry as? JsonObject }
                    ?.map { product ->
                        GrokProductUsageDto(
                            product = product["product"].asString(),
                            usagePercent = product["usagePercent"].asDouble(),
                        )
                    }
                    ?: emptyList(),
                prepaidBalance = config["prepaidBalance"].asMoneyDouble(),
                monthlyLimit = config["monthlyLimit"].asMoneyDouble(),
                used = config["used"].asMoneyDouble(),
                billingPeriodStart = config["billingPeriodStart"].asString(),
                billingPeriodEnd = config["billingPeriodEnd"].asString(),
            ),
        )
    }

    sealed interface Result {
        data class Success(val dto: GrokBillingResponseDto) : Result
        data class Failure(val error: QuotaError) : Result
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://cli-chat-proxy.grok.com"
        internal val ALLOWED_ORIGINS = setOf("https://cli-chat-proxy.grok.com")
        private const val BILLING_PATH = "/v1/billing?format=credits"
        private const val AUTHORIZATION_HEADER = "Authorization"
        private const val ACCEPT_HEADER = "Accept"
        private const val APPLICATION_JSON = "application/json"
        private const val TOKEN_AUTH_HEADER = "X-XAI-Token-Auth"
        private const val GROK_CLI_AUTH_HEADER = "xai-grok-cli"
        private const val CLIENT_VERSION_HEADER = "x-grok-client-version"
        private const val CLIENT_VERSION = "0.1.202"
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private val HTTP_SUCCESS_RANGE = 200..299
    }
}

private fun JsonElement?.prim(): JsonPrimitive? = this as? JsonPrimitive

private fun JsonElement?.asDouble(): Double? =
    prim()?.let { primitive ->
        (primitive.doubleOrNull ?: primitive.contentOrNull?.trim()?.toDoubleOrNull())
            ?.takeIf { it.isFinite() }
    }

private fun JsonElement?.asMoneyDouble(): Double? =
    ((this as? JsonObject)?.get("val") ?: this).asDouble()

private fun JsonElement?.asString(): String? =
    prim()?.contentOrNull?.takeIf { it.isNotBlank() }
