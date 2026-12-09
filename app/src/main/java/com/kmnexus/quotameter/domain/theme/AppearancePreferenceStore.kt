package com.kmnexus.quotameter.domain.theme

import kotlinx.coroutines.flow.Flow

interface AppearancePreferenceStore {
    val themeMode: Flow<ThemeMode>
    suspend fun setThemeMode(mode: ThemeMode)
}
