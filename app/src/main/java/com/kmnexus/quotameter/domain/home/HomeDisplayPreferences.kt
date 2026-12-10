package com.kmnexus.quotameter.domain.home

import com.kmnexus.quotameter.domain.model.ProviderId

enum class HomeDisplayMode(val storageValue: String) {
    SingleAccount("single_account"),
    ProviderAccounts("provider_accounts"),
    ;

    companion object {
        fun fromStorage(value: String?): HomeDisplayMode =
            entries.firstOrNull { it.storageValue == value } ?: SingleAccount
    }
}

data class HomeDisplayPreferences(
    val displayMode: HomeDisplayMode = HomeDisplayMode.SingleAccount,
    val selectedProviderId: ProviderId? = null,
)

interface HomeDisplayPreferenceReader {
    suspend fun homeDisplayPreferences(): HomeDisplayPreferences
}

interface HomeDisplayPreferenceStore : HomeDisplayPreferenceReader {
    suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences)
}

object NoopHomeDisplayPreferenceStore : HomeDisplayPreferenceStore {
    override suspend fun homeDisplayPreferences(): HomeDisplayPreferences = HomeDisplayPreferences()

    override suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences) = Unit
}
