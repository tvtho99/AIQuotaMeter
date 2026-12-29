package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder
import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder.finiteEpochSeconds
import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder.strictString

internal data class CursorSessionClaims(
    val accessToken: String,
    val userId: String,
    val type: String,
    val issuedAtMs: Long?,
    val expiresAtMs: Long?,
) {
    override fun toString(): String =
        "CursorSessionClaims(accessToken=[REDACTED], userId=[REDACTED], type=$type)"
}

private const val SECONDS_TO_MILLIS = 1_000L
private val CURSOR_USER_ID_REGEX = Regex("user_[A-Za-z0-9_]+")
private val CURSOR_SEPARATOR_REGEX = Regex("::|%3A%3A", RegexOption.IGNORE_CASE)

internal fun canonicalCursorUserId(value: String?): String? =
    value?.let { CURSOR_USER_ID_REGEX.find(it)?.value }

internal fun cursorSessionClaims(token: String?): CursorSessionClaims? {
    val accessToken = token
        ?.takeIf { it.isNotBlank() }
        ?.split(CURSOR_SEPARATOR_REGEX)
        ?.lastOrNull()
        ?.takeIf { it.isNotBlank() }
    val payload = accessToken?.let(JwtPayloadDecoder::decode)
    val userId = payload?.let { canonicalCursorUserId(it.strictString("sub")) }
    return if (accessToken != null && payload != null && userId != null) {
        val issuedAtSeconds = payload.finiteEpochSeconds("iat")
            ?: payload.strictString("time")?.toLongOrNull()
            ?: payload.finiteEpochSeconds("time")
        val expiresAtSeconds = payload.finiteEpochSeconds("exp")
        CursorSessionClaims(
            accessToken = accessToken,
            userId = userId,
            type = payload.strictString("type").orEmpty(),
            issuedAtMs = issuedAtSeconds?.takeIf { it > 0L }?.times(SECONDS_TO_MILLIS),
            expiresAtMs = expiresAtSeconds?.takeIf { it > 0L }?.times(SECONDS_TO_MILLIS),
        )
    } else {
        null
    }
}

internal fun toCursorSessionToken(accessToken: String): String? =
    cursorSessionClaims(accessToken)?.let { claims ->
        "${claims.userId}%3A%3A${claims.accessToken}"
    }
