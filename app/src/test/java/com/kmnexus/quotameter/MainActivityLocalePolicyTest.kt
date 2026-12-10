package com.kmnexus.quotameter

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainActivityLocalePolicyTest {
    @Test
    fun `main activity does not apply platform locale from compose language state`() {
        val source = sourceFile("src/main/java/com/kmnexus/quotameter/MainActivity.kt").readText()

        assertFalse(
            "Applying LocaleManager from Compose state can recreate MainActivity before DataStore emits " +
                "the saved preference, causing a System-target locale loop.",
            source.contains("LaunchedEffect(languagePreference)"),
        )
        assertFalse(
            "MainActivity must not collect language overrides directly inside Compose.",
            source.contains("languagePreferenceFlow()"),
        )
        assertFalse(
            "MainActivity should not wrap Compose content with QuotaMeterLocalizedContent.",
            source.contains("QuotaMeterLocalizedContent("),
        )
        assertFalse(
            "MainActivity should not apply app locales directly.",
            source.contains("AppLocaleController.applyToApp(this@MainActivity"),
        )
        assertTrue(
            "MainActivity must wrap base context via AppLocaleController.wrapContextForLegacyApi.",
            source.contains("attachBaseContext") &&
                source.contains("AppLocaleController.wrapContextForLegacyApi"),
        )
    }

    private fun sourceFile(path: String): File {
        val moduleFile = File(path)
        if (moduleFile.exists()) return moduleFile

        val rootFile = File("app", path)
        if (rootFile.exists()) return rootFile

        error("Cannot locate $path from ${File(".").absolutePath}")
    }
}
