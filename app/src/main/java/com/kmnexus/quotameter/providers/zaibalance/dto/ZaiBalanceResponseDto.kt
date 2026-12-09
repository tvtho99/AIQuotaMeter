package com.kmnexus.quotameter.providers.zaibalance.dto

import kotlinx.serialization.Serializable

@Serializable
data class ZaiBalanceResponseDto(
    val code: Int? = null,
    val success: Boolean? = null,
    val availableBalance: Double? = null,
)
