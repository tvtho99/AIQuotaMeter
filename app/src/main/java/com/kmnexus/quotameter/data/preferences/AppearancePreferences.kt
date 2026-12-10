package com.kmnexus.quotameter.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.domain.theme.ThemeMode
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AppearancePreferences(
    internal val dataStore: DataStore<Preferences>,
) : AppearancePreferenceStore {
    override val themeMode: Flow<ThemeMode> =
        dataStore.data.map { prefs -> ThemeMode.fromStorage(prefs[Keys.THEME_MODE]) }

    override suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = mode.storageValue }
    }

    override val languagePreference: Flow<LanguagePreference> =
        dataStore.data.map { prefs -> LanguagePreference.fromStorage(prefs[Keys.LANGUAGE_PREFERENCE]) }

    override suspend fun setLanguagePreference(preference: LanguagePreference) {
        dataStore.edit { it[Keys.LANGUAGE_PREFERENCE] = preference.storageName }
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE_PREFERENCE = stringPreferencesKey("language_preference")
    }

    companion object {
        fun create(file: File): AppearancePreferences =
            AppearancePreferences(
                PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    produceFile = { file },
                ),
            )
    }
}
