package com.kmnexus.quotameter.ui.settings

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLanguageEntryPolicyTest {
    @Test
    fun `settings screen wires language selector into appearance instead of a standalone language card`() {
        val screenSource = sourceFile(
            "src/main/java/com/kmnexus/quotameter/ui/settings/SettingsScreen.kt",
        ).readText()
        val cardsSource = sourceFile(
            "src/main/java/com/kmnexus/quotameter/ui/settings/SettingsCards.kt",
        ).readText()

        assertFalse(
            "Language selection belongs inside AppearanceCard, not a standalone LanguageCard.",
            screenSource.contains("LanguageCard("),
        )
        assertFalse(
            "The standalone Language section header should not exist alongside Appearance.",
            screenSource.contains("settings_group_language"),
        )
        assertTrue(
            "SettingsScreen must support SettingsChoiceDialog.Language.",
            screenSource.contains("SettingsChoiceDialog.Language"),
        )
        assertTrue(
            "SettingsScreen must pass onLanguageSelected to SettingsRoute/SettingsScreen.",
            screenSource.contains("onLanguageSelected"),
        )
        assertTrue(
            "AppearanceCard must render the language row.",
            cardsSource.contains("settings_language_title"),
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
