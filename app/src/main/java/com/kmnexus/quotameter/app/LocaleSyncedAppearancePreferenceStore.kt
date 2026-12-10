package com.kmnexus.quotameter.app

import android.content.Context
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.domain.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class LocaleSyncedAppearancePreferenceStore(
    private val delegate: AppearancePreferenceStore,
    private val appContext: Context,
) : AppearancePreferenceStore {
    override val themeMode: Flow<ThemeMode>
        get() = delegate.themeMode

    override suspend fun setThemeMode(mode: ThemeMode) = delegate.setThemeMode(mode)

    override val languagePreference: Flow<LanguagePreference>
        get() = delegate.languagePreference.map { stored ->
            AppLocaleController.resolveEffectiveLanguagePreference(appContext, stored)
        }

    override suspend fun setLanguagePreference(preference: LanguagePreference) =
        delegate.setLanguagePreference(preference)
}
