package com.kmnexus.codexmeter.providers.codex.session

import java.time.Instant

data class CodexSessionPayload(
    val accessToken: String,
    val refreshToken: String,
    val idToken: String?,
    val accountId: String?,
    val accountEmail: String? = null,
    val lastRefresh: Instant?,
    val tokenExpiresAtEpochSeconds: Long? = null,
) {
    override fun toString(): String =
        "CodexSessionPayload(" +
            "accessToken=[REDACTED], " +
            "refreshToken=[REDACTED], " +
            "idToken=[REDACTED], " +
            "accountId=[REDACTED], " +
            "accountEmail=[REDACTED], " +
            "lastRefresh=$lastRefresh, " +
            "tokenExpiresAtEpochSeconds=$tokenExpiresAtEpochSeconds" +
            ")"
}
