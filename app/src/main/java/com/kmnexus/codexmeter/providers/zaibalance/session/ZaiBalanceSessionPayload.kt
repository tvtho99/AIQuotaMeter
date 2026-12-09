package com.kmnexus.codexmeter.providers.zaibalance.session

import kotlinx.serialization.Serializable

@Serializable
data class ZaiBalanceSessionPayload(val apiKey: String) {
    override fun toString(): String = "ZaiBalanceSessionPayload(apiKey=[REDACTED])"
}
