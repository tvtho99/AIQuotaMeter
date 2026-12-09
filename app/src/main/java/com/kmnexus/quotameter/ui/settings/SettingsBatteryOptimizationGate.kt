package com.kmnexus.quotameter.ui.settings

object SettingsBatteryOptimizationGate {
    fun shouldOfferExemption(
        batteryOptimizationIgnored: Boolean?,
        backgroundRefreshEnabled: Boolean,
    ): Boolean =
        backgroundRefreshEnabled && batteryOptimizationIgnored == false
}
