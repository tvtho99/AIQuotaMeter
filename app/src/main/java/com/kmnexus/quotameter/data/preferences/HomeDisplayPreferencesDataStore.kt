package com.kmnexus.quotameter.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferences
import com.kmnexus.quotameter.domain.model.ProviderId
import java.io.File
import kotlinx.coroutines.flow.first

class HomeDisplayPreferencesDataStore(
    private val dataStore: DataStore<Preferences>,
) : HomeDisplayPreferenceStore {
    override suspend fun homeDisplayPreferences(): HomeDisplayPreferences {
        val preferences = dataStore.data.first()
        val displayMode = HomeDisplayMode.fromStorage(preferences[Keys.HOME_DISPLAY_MODE])
        val selectedProviderId = preferences[Keys.HOME_SELECTED_PROVIDER_ID]
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(::ProviderId)
        return HomeDisplayPreferences(
            displayMode = displayMode,
            selectedProviderId = selectedProviderId,
        )
    }

    override suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences) {
        dataStore.edit { stored ->
            stored[Keys.HOME_DISPLAY_MODE] = preferences.displayMode.storageValue
            val providerId = preferences.selectedProviderId?.value?.trim()?.takeIf { it.isNotEmpty() }
            if (providerId == null) {
                stored.remove(Keys.HOME_SELECTED_PROVIDER_ID)
            } else {
                stored[Keys.HOME_SELECTED_PROVIDER_ID] = providerId
            }
        }
    }

    companion object {
        fun create(file: File): HomeDisplayPreferencesDataStore =
            HomeDisplayPreferencesDataStore(
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { file },
                ),
            )
    }

    object Keys {
        val HOME_DISPLAY_MODE = stringPreferencesKey("home_display_mode")
        val HOME_SELECTED_PROVIDER_ID = stringPreferencesKey("home_selected_provider_id")
    }
}
