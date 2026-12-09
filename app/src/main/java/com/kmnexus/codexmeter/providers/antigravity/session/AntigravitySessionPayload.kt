package com.kmnexus.codexmeter.providers.antigravity.session

import kotlinx.serialization.Serializable

@Serializable
data class AntigravitySessionPayload(
    val accessToken: String,
    val refreshToken: String? = null,
    val tokenExpiresAtEpochSeconds: Long? = null,
    val planTier: String? = null,
    val projectId: String? = null,
    val accountEmail: String? = null,
) {
    override fun toString(): String =
        "AntigravitySessionPayload(" +
            "accessToken=[REDACTED], " +
            "refreshToken=[REDACTED], " +
            "tokenExpiresAtEpochSeconds=$tokenExpiresAtEpochSeconds, " +
            "planTier=$planTier, " +
            "hasProjectId=${!projectId.isNullOrBlank()}, " +
            "accountEmail=[REDACTED]" +
            ")"
}
