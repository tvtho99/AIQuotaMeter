package com.kmnexus.quotameter.providers.cursor.session

import kotlinx.serialization.Serializable

@Serializable
data class CursorSessionPayload(
    val cookieValue: String,
    val accountId: String? = null,
) {
    override fun toString(): String =
        "CursorSessionPayload(cookieValue=[REDACTED], accountId=[REDACTED])"
}
