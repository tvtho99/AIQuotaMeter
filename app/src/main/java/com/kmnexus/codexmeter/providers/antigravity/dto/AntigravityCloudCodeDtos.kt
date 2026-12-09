package com.kmnexus.codexmeter.providers.antigravity.dto

import kotlinx.serialization.Serializable

@Serializable
internal data class AntigravityCodeAssistDto(
    val currentTier: TierInfo? = null,
    val paidTier: TierInfo? = null,
    val allowedTiers: List<TierInfo> = emptyList(),
    val cloudaicompanionProject: ProjectRef? = null,
    val planInfo: PlanInfo? = null,
) {
    @Serializable
    data class TierInfo(
        val id: String? = null,
        val name: String? = null,
        val isDefault: Boolean? = null,
    )

    @Serializable
    data class ProjectRef(val value: String? = null)

    @Serializable
    data class PlanInfo(val planType: String? = null)
}

@Serializable
internal data class AntigravityOnboardDto(
    val response: OnboardPayload? = null,
) {
    @Serializable
    data class OnboardPayload(
        val cloudaicompanionProject: AntigravityCodeAssistDto.ProjectRef? = null,
    )
}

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
