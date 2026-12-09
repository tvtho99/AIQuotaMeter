package com.kmnexus.quotameter.providers.kimicode.session

import kotlinx.serialization.Serializable

@Serializable
data class KimiCodeSessionPayload(
    val apiKey: String,
    val apiBaseUrl: String? = null,
) {
    override fun toString(): String =
        "KimiCodeSessionPayload(apiKey=[REDACTED], apiBaseUrl=$apiBaseUrl)"
}
