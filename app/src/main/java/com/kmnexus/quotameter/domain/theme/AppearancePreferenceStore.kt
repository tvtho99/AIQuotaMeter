package com.kmnexus.quotameter.domain.theme

import com.kmnexus.quotameter.domain.settings.LanguagePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

interface AppearancePreferenceStore {
    val themeMode: Flow<ThemeMode>
    suspend fun setThemeMode(mode: ThemeMode)

    val languagePreference: Flow<LanguagePreference>
        get() = flowOf(LanguagePreference.System)

    suspend fun setLanguagePreference(preference: LanguagePreference) = Unit
}
