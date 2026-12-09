package com.kmnexus.quotameter.providers.kimi.session

import kotlinx.serialization.Serializable

@Serializable
data class KimiSessionPayload(
    val cookieValue: String,
    val accountId: String? = null,
    val jwtExpiryEpochSeconds: Long? = null,
) {
    override fun toString(): String =
        "KimiSessionPayload(" +
            "cookieValue=[REDACTED], " +
            "accountId=[REDACTED], " +
            "jwtExpiryEpochSeconds=$jwtExpiryEpochSeconds" +
            ")"
}
