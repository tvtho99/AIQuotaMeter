package com.kmnexus.quotameter.core.i18n

import android.app.LocaleManager
import android.os.LocaleList
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric SDK 36 currently requires Java 21, while this project is pinned to Java 17.
@Config(sdk = [35])
class AppLocaleControllerTest {
    @Test
    fun `localized context resolves simplified chinese resources`() {
        val context = AppLocaleController.localizedContext(
            context = RuntimeEnvironment.getApplication(),
            preference = LanguagePreference.SimplifiedChinese,
        )

        assertEquals("设置", context.getString(R.string.settings_title))
    }

    @Test
    fun `localized context resolves english resources`() {
        val context = AppLocaleController.localizedContext(
            context = RuntimeEnvironment.getApplication(),
            preference = LanguagePreference.English,
        )

        assertEquals("Settings", context.getString(R.string.settings_title))
    }

    @Test
    fun `localized context resolves vietnamese resources`() {
        val context = AppLocaleController.localizedContext(
            context = RuntimeEnvironment.getApplication(),
            preference = LanguagePreference.Vietnamese,
        )

        assertEquals("Cài đặt", context.getString(R.string.settings_title))
    }

    @Test
    fun `localized context for system locale does not reuse previous override`() {
        val systemLocale = AppLocaleController.supportedSystemLocaleList(LocaleList.getDefault())[0]
        val previousOverride = if (systemLocale.language == "en") {
            LanguagePreference.SimplifiedChinese
        } else {
            LanguagePreference.English
        }
        val overriddenContext = AppLocaleController.localizedContext(
            context = RuntimeEnvironment.getApplication(),
            preference = previousOverride,
        )

        val systemContext = AppLocaleController.localizedContext(
            context = overriddenContext,
            preference = LanguagePreference.System,
        )

        assertNotEquals(systemLocale.language, overriddenContext.resources.configuration.locales[0].language)
        assertEquals(systemLocale.language, systemContext.resources.configuration.locales[0].language)
    }

    @Test
    fun `system language resolution falls back to english when unsupported`() {
        assertEquals(
            "en",
            AppLocaleController.supportedSystemLocaleList(LocaleList.forLanguageTags("ja-JP"))
                .toLanguageTags(),
        )
    }

    @Test
    fun `system language resolution keeps supported simplified chinese`() {
        assertEquals(
            "zh-CN",
            AppLocaleController.supportedSystemLocaleList(LocaleList.forLanguageTags("zh-CN,en"))
                .toLanguageTags(),
        )
    }

    @Test
    fun `system language resolution keeps supported vietnamese`() {
        assertEquals(
            "vi",
            AppLocaleController.supportedSystemLocaleList(LocaleList.forLanguageTags("vi-VN,en"))
                .toLanguageTags(),
        )
        assertEquals(
            "vi",
            AppLocaleController.supportedSystemLocaleList(LocaleList.forLanguageTags("ja-JP,vi"))
                .toLanguageTags(),
        )
    }

    @Test
    fun `applyStartupLocale preserves persisted platform locale override on api 33+`() {
        val context = RuntimeEnvironment.getApplication()
        val localeManager = context.getSystemService(LocaleManager::class.java)
        localeManager.applicationLocales = LocaleList.forLanguageTags("vi")

        AppLocaleController.applyStartupLocale(context)

        assertEquals("vi", localeManager.applicationLocales.toLanguageTags())
        assertEquals(LanguagePreference.Vietnamese, AppLocaleController.currentPlatformLanguagePreference(context))
    }

    @Test
    fun `applyStartupLocale leaves empty platform locale list unset when system default is active`() {
        val context = RuntimeEnvironment.getApplication()
        val localeManager = context.getSystemService(LocaleManager::class.java)
        localeManager.applicationLocales = LocaleList.getEmptyLocaleList()

        AppLocaleController.applyStartupLocale(context)

        assertEquals("", localeManager.applicationLocales.toLanguageTags())
        assertEquals(LanguagePreference.System, AppLocaleController.currentPlatformLanguagePreference(context))
    }

    @Test
    fun `applyLanguage updates LocaleManager applicationLocales and clears for system`() {
        val context = RuntimeEnvironment.getApplication()
        val localeManager = context.getSystemService(LocaleManager::class.java)

        AppLocaleController.applyLanguage(context, LanguagePreference.English)
        assertEquals("en", localeManager.applicationLocales.toLanguageTags())

        AppLocaleController.applyLanguage(context, LanguagePreference.SimplifiedChinese)
        assertEquals("zh-CN", localeManager.applicationLocales.toLanguageTags())

        AppLocaleController.applyLanguage(context, LanguagePreference.Vietnamese)
        assertEquals("vi", localeManager.applicationLocales.toLanguageTags())

        AppLocaleController.applyLanguage(context, LanguagePreference.System)
        assertEquals("", localeManager.applicationLocales.toLanguageTags())
    }

    @Test
    fun `currentPlatformLanguagePreference maps platform locale tags`() {
        val context = RuntimeEnvironment.getApplication()
        val localeManager = context.getSystemService(LocaleManager::class.java)

        localeManager.applicationLocales = LocaleList.getEmptyLocaleList()
        assertEquals(LanguagePreference.System, AppLocaleController.currentPlatformLanguagePreference(context))

        localeManager.applicationLocales = LocaleList.forLanguageTags("en-US")
        assertEquals(LanguagePreference.English, AppLocaleController.currentPlatformLanguagePreference(context))

        localeManager.applicationLocales = LocaleList.forLanguageTags("vi-VN")
        assertEquals(LanguagePreference.Vietnamese, AppLocaleController.currentPlatformLanguagePreference(context))

        localeManager.applicationLocales = LocaleList.forLanguageTags("zh-Hans-CN")
        assertEquals(
            LanguagePreference.SimplifiedChinese,
            AppLocaleController.currentPlatformLanguagePreference(context),
        )
    }

    @Test
    fun `language preference parses storage values and locale tags`() {
        assertEquals(LanguagePreference.System, LanguagePreference.fromStorage(null))
        assertEquals(LanguagePreference.System, LanguagePreference.fromStorage("unknown"))
        assertEquals(LanguagePreference.English, LanguagePreference.fromStorage("en"))
        assertEquals(LanguagePreference.Vietnamese, LanguagePreference.fromStorage("vi"))
        assertEquals(LanguagePreference.SimplifiedChinese, LanguagePreference.fromStorage("zh_hans"))

        assertEquals(LanguagePreference.System, LanguagePreference.fromLocaleTag(null))
        assertEquals(LanguagePreference.System, LanguagePreference.fromLocaleTag("ja-JP"))
        assertEquals(LanguagePreference.System, LanguagePreference.fromLocaleTag("zh-TW"))
        assertEquals(LanguagePreference.English, LanguagePreference.fromLocaleTag("en-GB"))
        assertEquals(LanguagePreference.Vietnamese, LanguagePreference.fromLocaleTag("vi-VN"))
        assertEquals(LanguagePreference.SimplifiedChinese, LanguagePreference.fromLocaleTag("zh-CN"))
        assertEquals(LanguagePreference.SimplifiedChinese, LanguagePreference.fromLocaleTag("zh-Hans"))
    }
}
