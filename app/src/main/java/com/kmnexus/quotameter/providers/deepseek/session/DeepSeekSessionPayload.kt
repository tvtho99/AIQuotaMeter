package com.kmnexus.quotameter.providers.deepseek.session

import kotlinx.serialization.Serializable

@Serializable
data class DeepSeekSessionPayload(val apiKey: String) {
    override fun toString(): String = "DeepSeekSessionPayload(apiKey=[REDACTED])"
}
