package com.kmnexus.quotameter.ui.settings

import com.kmnexus.quotameter.domain.settings.LanguagePreference
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.domain.theme.ThemeMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelLanguageTest {

    @get:Rule
    val mainDispatcherRule = SettingsViewModelTest.MainDispatcherRule()

    private class FakeAppearancePreferenceStore(
        initialLanguage: LanguagePreference = LanguagePreference.System,
    ) : AppearancePreferenceStore {
        private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
        private val _languagePreference = MutableStateFlow(initialLanguage)
        var shouldFailLanguageWrite = false

        override val themeMode: Flow<ThemeMode> = _themeMode
        override val languagePreference: Flow<LanguagePreference> = _languagePreference

        override suspend fun setThemeMode(mode: ThemeMode) {
            _themeMode.value = mode
        }

        override suspend fun setLanguagePreference(preference: LanguagePreference) {
            if (shouldFailLanguageWrite) {
                error("disk error")
            }
            _languagePreference.value = preference
        }
    }

    @Test
    fun `default language option is system`() {
        val viewModel = SettingsViewModel()
        assertEquals(SettingsLanguageOption.System, viewModel.uiState.value.appearance.language)
    }

    @Test
    fun `loadSettings reads persisted language from store`() = runTest {
        val store = FakeAppearancePreferenceStore(LanguagePreference.Vietnamese)
        val viewModel = SettingsViewModel(appearancePreferenceStore = store)

        viewModel.loadSettings()
        runCurrent()

        assertEquals(SettingsLanguageOption.Vietnamese, viewModel.uiState.value.appearance.language)
    }

    @Test
    fun `updateLanguage updates state dismisses dialog persists and invokes callback`() = runTest {
        val store = FakeAppearancePreferenceStore(LanguagePreference.System)
        val viewModel = SettingsViewModel(appearancePreferenceStore = store)
        var callbackInvoked = false

        viewModel.requestChoiceDialog(SettingsChoiceDialog.Language)
        assertEquals(SettingsChoiceDialog.Language, viewModel.uiState.value.pendingChoiceDialog)

        viewModel.updateLanguage(SettingsLanguageOption.SimplifiedChinese) {
            callbackInvoked = true
        }
        runCurrent()

        assertEquals(SettingsLanguageOption.SimplifiedChinese, viewModel.uiState.value.appearance.language)
        assertNull(viewModel.uiState.value.pendingChoiceDialog)
        assertEquals(LanguagePreference.SimplifiedChinese, store.languagePreference.first())
        assertTrue(callbackInvoked)
    }

    @Test
    fun `stale loadSettings result does not overwrite newer updateLanguage`() = runTest {
        val readGate = CompletableDeferred<LanguagePreference>()
        var writtenPreference: LanguagePreference? = null
        val store = object : AppearancePreferenceStore {
            override val themeMode: Flow<ThemeMode> = MutableStateFlow(ThemeMode.SYSTEM)
            override val languagePreference: Flow<LanguagePreference> = flow { emit(readGate.await()) }
            override suspend fun setThemeMode(mode: ThemeMode) = Unit
            override suspend fun setLanguagePreference(preference: LanguagePreference) {
                writtenPreference = preference
            }
        }
        val viewModel = SettingsViewModel(appearancePreferenceStore = store)

        viewModel.loadSettings()
        runCurrent()
        viewModel.updateLanguage(SettingsLanguageOption.Vietnamese)
        runCurrent()
        readGate.complete(LanguagePreference.English)
        runCurrent()

        assertEquals(SettingsLanguageOption.Vietnamese, viewModel.uiState.value.appearance.language)
        assertEquals(LanguagePreference.Vietnamese, writtenPreference)
    }

    @Test
    fun `updateLanguage skips onPersisted callback when write fails`() = runTest {
        val store = FakeAppearancePreferenceStore(LanguagePreference.System).apply {
            shouldFailLanguageWrite = true
        }
        val viewModel = SettingsViewModel(appearancePreferenceStore = store)
        var callbackInvoked = false

        viewModel.updateLanguage(SettingsLanguageOption.English) {
            callbackInvoked = true
        }
        runCurrent()

        assertFalse(callbackInvoked)
    }
}
