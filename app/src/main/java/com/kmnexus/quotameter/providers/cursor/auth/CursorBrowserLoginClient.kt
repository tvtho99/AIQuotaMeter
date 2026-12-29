package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import java.io.IOException
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val CURSOR_BROWSER_POLL_URL = "https://api2.cursor.sh/auth/poll"

/**
 * Ported from token-monitor's runCursorBrowserLogin.
 * Internal Cursor endpoints without a published contract; never log poll URLs or verifiers.
 */
class CursorBrowserLoginClient(
    private val httpClient: ProviderHttpClient,
    private val pollEndpoint: String = CURSOR_BROWSER_POLL_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    sealed interface PollOutcome {
        data object Pending : PollOutcome
        data class Approved(val sessionToken: String) : PollOutcome {
            override fun toString(): String = "Approved(sessionToken=[REDACTED])"
        }
        data object Denied : PollOutcome
        data object MalformedToken : PollOutcome
        data object TransientFailure : PollOutcome
    }

    suspend fun pollOnce(uuid: String, verifier: String): PollOutcome {
        val encodedUuid = URLEncoder.encode(uuid, Charsets.UTF_8.name())
        val encodedVerifier = URLEncoder.encode(verifier, Charsets.UTF_8.name())
        val pollUrl = "$pollEndpoint?uuid=$encodedUuid&verifier=$encodedVerifier"
        return try {
            val response = httpClient.get(
                url = pollUrl,
                headers = mapOf("Accept" to "application/json"),
            )
            mapPollResponse(response.statusCode, response.body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            PollOutcome.TransientFailure
        } catch (_: IllegalArgumentException) {
            PollOutcome.Denied
        }
    }

    private fun mapPollResponse(statusCode: Int, body: String): PollOutcome =
        when {
            statusCode == HTTP_NOT_FOUND || statusCode == HTTP_ACCEPTED -> PollOutcome.Pending
            statusCode in HTTP_SUCCESS_RANGE -> parseApprovedBody(body)
            statusCode == HTTP_TOO_MANY_REQUESTS || statusCode >= HTTP_SERVER_ERROR_START ->
                PollOutcome.TransientFailure
            statusCode in HTTP_CLIENT_ERROR_RANGE -> PollOutcome.Denied
            else -> PollOutcome.TransientFailure
        }

    private fun parseApprovedBody(body: String): PollOutcome {
        val accessToken = try {
            val root = json.parseToJsonElement(body) as? JsonObject
            (root?.get("accessToken") as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        val sessionToken = accessToken?.let(::toCursorSessionToken)
        return if (sessionToken != null) {
            PollOutcome.Approved(sessionToken)
        } else {
            PollOutcome.MalformedToken
        }
    }

    companion object {
        private const val HTTP_ACCEPTED = 202
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val HTTP_SERVER_ERROR_START = 500
        private val HTTP_SUCCESS_RANGE = 200..299
        private val HTTP_CLIENT_ERROR_RANGE = 400..499
    }
}
