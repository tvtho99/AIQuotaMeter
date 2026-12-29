package com.kmnexus.quotameter.providers.cursor.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class CursorUsageResponseDto(
    val billingCycleStart: JsonElement? = null,
    val billingCycleEnd: JsonElement? = null,
    val individualUsage: IndividualUsage? = null,
    val membershipType: String? = null,
    val isUnlimited: Boolean? = null,
)

@Serializable
data class IndividualUsage(
    val plan: CursorUsageBucket? = null,
    val onDemand: CursorUsageBucket? = null,
    val overall: CursorUsageBucket? = null,
)

@Serializable
data class CursorUsageBucket(
    val enabled: Boolean? = null,
    val used: Int? = null,
    val limit: Int? = null,
    val remaining: Int? = null,
    val totalPercentUsed: Double? = null,
    val autoPercentUsed: Double? = null,
    val apiPercentUsed: Double? = null,
)
