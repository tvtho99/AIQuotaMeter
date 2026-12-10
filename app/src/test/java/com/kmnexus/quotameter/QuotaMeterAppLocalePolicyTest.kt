package com.kmnexus.quotameter

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuotaMeterAppLocalePolicyTest {
    @Test
    fun `application startup initializes locale via applyStartupLocale without clearing platform override`() {
        val source = sourceFile("src/main/java/com/kmnexus/quotameter/QuotaMeterApp.kt").readText()

        assertFalse(
            "Startup must not call the legacy AppLocaleController.applyToApp helper.",
            source.contains("AppLocaleController.applyToApp"),
        )
        assertFalse(
            "Startup must not wipe platform per-app locale overrides on API 33+.",
            source.contains("AppLocaleController.ensureFollowsSystemLocale"),
        )
        assertTrue(
            "Startup must initialize locale via AppLocaleController.applyStartupLocale.",
            source.contains("AppLocaleController.applyStartupLocale"),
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
