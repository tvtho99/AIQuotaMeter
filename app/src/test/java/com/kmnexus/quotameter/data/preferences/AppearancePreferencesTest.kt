package com.kmnexus.quotameter.data.preferences

import androidx.datastore.preferences.preferencesDataStoreFile
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import com.kmnexus.quotameter.domain.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric SDK 36 needs Java 21; project is pinned to Java 17.
@Config(sdk = [35])
class AppearancePreferencesTest {
    private fun store(file: String) = AppearancePreferences.create(
        file = RuntimeEnvironment.getApplication().preferencesDataStoreFile(file),
    )

    @Test fun `defaults to system when unset`() = runTest {
        assertEquals(ThemeMode.SYSTEM, store("appearance-default.preferences_pb").themeMode.first())
    }

    @Test fun `persists and reads back each mode`() = runTest {
        val subject = store("appearance-roundtrip.preferences_pb")
        for (mode in ThemeMode.entries) {
            subject.setThemeMode(mode)
            assertEquals(mode, subject.themeMode.first())
        }
    }

    @Test fun `language defaults to system when unset`() = runTest {
        assertEquals(
            LanguagePreference.System,
            store("appearance-language-default.preferences_pb").languagePreference.first(),
        )
    }

    @Test fun `persists and reads back each language preference`() = runTest {
        val subject = store("appearance-language-roundtrip.preferences_pb")
        for (language in LanguagePreference.entries) {
            subject.setLanguagePreference(language)
            assertEquals(language, subject.languagePreference.first())
        }
    }

    @Test fun `updating language preserves theme mode and vice versa`() = runTest {
        val subject = store("appearance-combined.preferences_pb")
        subject.setThemeMode(ThemeMode.DARK)
        subject.setLanguagePreference(LanguagePreference.Vietnamese)

        assertEquals(ThemeMode.DARK, subject.themeMode.first())
        assertEquals(LanguagePreference.Vietnamese, subject.languagePreference.first())

        subject.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, subject.themeMode.first())
        assertEquals(LanguagePreference.Vietnamese, subject.languagePreference.first())
    }
}
