package com.kmnexus.quotameter.providers.antigravity.dto

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
internal data class AntigravityCodeAssistDto(
    val currentTier: TierInfo? = null,
    val paidTier: TierInfo? = null,
    val allowedTiers: List<TierInfo> = emptyList(),
    val cloudaicompanionProject: JsonElement? = null,
    val planInfo: PlanInfo? = null,
) {
    @Serializable
    data class TierInfo(
        val id: String? = null,
        val name: String? = null,
        val isDefault: Boolean? = null,
    )

    @Serializable
    data class PlanInfo(val planType: String? = null)
}

@Serializable
internal data class AntigravityOnboardDto(
    val response: OnboardPayload? = null,
) {
    @Serializable
    data class OnboardPayload(
        val cloudaicompanionProject: JsonElement? = null,
    )
}

internal fun JsonElement?.extractAntigravityProjectId(): String? =
    when (this) {
        is JsonPrimitive -> if (isString) content.trim().takeIf { it.isNotEmpty() } else null
        is JsonObject -> PROJECT_ID_KEYS.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }
        else -> null
    }

private val PROJECT_ID_KEYS = listOf("value", "id", "projectId")

@Serializable
internal data class AntigravityAvailableModelsDto(
    val models: Map<String, ModelEntry> = emptyMap(),
) {
    @Serializable
    data class ModelEntry(
        val displayName: String? = null,
        val label: String? = null,
        val quotaInfo: QuotaInfo? = null,
    ) {
        @Serializable
        data class QuotaInfo(
            val remainingFraction: Double? = null,
            val resetTime: String? = null,
        )
    }
}
