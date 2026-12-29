package com.kmnexus.quotameter.providers.grok.dto

import kotlinx.serialization.Serializable

@Serializable
data class GrokBillingResponseDto(
    val currentPeriod: GrokBillingPeriodDto? = null,
    val creditUsagePercent: Double? = null,
    val productUsage: List<GrokProductUsageDto> = emptyList(),
    val prepaidBalance: Double? = null,
    val monthlyLimit: Double? = null,
    val used: Double? = null,
    val billingPeriodStart: String? = null,
    val billingPeriodEnd: String? = null,
)

@Serializable
data class GrokBillingPeriodDto(
    val type: String? = null,
    val start: String? = null,
    val end: String? = null,
)

@Serializable
data class GrokProductUsageDto(
    val product: String? = null,
    val usagePercent: Double? = null,
)
