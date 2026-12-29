package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val CURSOR_TOKEN_URL = "https://api2.cursor.sh/oauth/token"
// Public client id shared by Cursor's own clients, not a secret.
internal const val CURSOR_PUBLIC_CLIENT_ID = "KbZUR41cY7W6zRSdpSUJ7I7mLYBKOCmB"
private const val RENEWAL_LEAD_MS = 7L * 24L * 60L * 60L * 1_000L
private const val HTTP_SUCCESS_START = 200
private const val HTTP_SUCCESS_END = 299

internal fun isCursorSessionRenewalDue(sessionToken: String, nowMs: Long): Boolean {
    val claims = cursorSessionClaims(sessionToken)
    val expiresAtMs = claims?.expiresAtMs
    return if (claims == null || expiresAtMs == null || claims.type == "web") {
        false
    } else {
        val issuedAtMs = claims.issuedAtMs
        val lifetime = if (issuedAtMs != null && expiresAtMs > issuedAtMs) {
            expiresAtMs - issuedAtMs
        } else {
            Long.MAX_VALUE
        }
        val lead = minOf(RENEWAL_LEAD_MS, lifetime / 2L)
        expiresAtMs - nowMs <= lead
    }
}

/**
 * Ported from token-monitor's renewCursorSession.
 * Always construct with ProviderHttpClient.noRetry() so rotated tokens are not replayed.
 */
class CursorSessionRenewer(
    private val httpClient: ProviderHttpClient,
    private val tokenEndpoint: String = CURSOR_TOKEN_URL,
) {
    private val json = Json { ignoreUnknownKeys = true }

    sealed interface RenewalResult {
        data class Renewed(val sessionToken: String) : RenewalResult {
            override fun toString(): String = "Renewed(sessionToken=[REDACTED])"
        }
        data object Ended : RenewalResult
        data object Unavailable : RenewalResult
    }

    suspend fun renew(sessionToken: String): RenewalResult {
        val current = cursorSessionClaims(sessionToken) ?: return RenewalResult.Unavailable
        val payload = buildJsonObject {
            put("grant_type", "refresh_token")
            put("client_id", CURSOR_PUBLIC_CLIENT_ID)
            put("refresh_token", current.accessToken)
        }.toString()
        return try {
            val response = httpClient.postJson(
                url = tokenEndpoint,
                jsonBody = payload,
                headers = mapOf("Accept" to "application/json"),
            )
            if (response.statusCode in HTTP_SUCCESS_START..HTTP_SUCCESS_END) {
                parseRenewalBody(response.body, current)
            } else {
                RenewalResult.Unavailable
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            RenewalResult.Unavailable
        } catch (_: IllegalArgumentException) {
            RenewalResult.Unavailable
        }
    }

    private fun parseRenewalBody(body: String, current: CursorSessionClaims): RenewalResult {
        val root = try {
            json.parseToJsonElement(body) as? JsonObject
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        val shouldLogout = (root?.get("shouldLogout") as? JsonPrimitive)?.booleanOrNull == true
        val accessToken = (root?.get("access_token") as? JsonPrimitive)
            ?.takeIf { it.isString }
            ?.content
        val next = accessToken?.let(::cursorSessionClaims)
        val isValidNext = next?.expiresAtMs != null &&
            next.userId == current.userId &&
            next.expiresAtMs > (current.expiresAtMs ?: 0L)
        return when {
            shouldLogout -> RenewalResult.Ended
            isValidNext && next != null -> RenewalResult.Renewed("${next.userId}%3A%3A${next.accessToken}")
            else -> RenewalResult.Unavailable
        }
    }
}
