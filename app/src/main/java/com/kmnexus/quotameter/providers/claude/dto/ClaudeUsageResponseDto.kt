package com.kmnexus.quotameter.providers.claude.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ClaudeUsageResponseDto(
    val five_hour: Window? = null,
    val seven_day: Window? = null,
    val seven_day_opus: Window? = null,
    val seven_day_sonnet: Window? = null,
    val spend: Spend? = null,
    val extra_usage: ExtraUsage? = null,
) {
    @Serializable
    data class Window(
        val utilization: Double? = null,
        @SerialName("used_percentage")
        val usedPercentage: Double? = null,
        val resets_at: String? = null,
    )

    @Serializable
    data class Money(
        @SerialName("amount_minor")
        val amountMinor: Double? = null,
        val currency: String? = null,
        @SerialName("decimal_places")
        val decimalPlaces: Int? = null,
        val exponent: Int? = null,
    )

    @Serializable
    data class Spend(
        val enabled: Boolean? = null,
        val used: Money? = null,
        val limit: Money? = null,
        val percent: Double? = null,
    )

    @Serializable
    data class ExtraUsage(
        val is_enabled: Boolean? = null,
        val monthly_limit: Double? = null,
        val used_credits: Double? = null,
        val utilization: Double? = null,
        val currency: String? = null,
        @SerialName("decimal_places")
        val decimalPlaces: Int? = null,
    )
}
