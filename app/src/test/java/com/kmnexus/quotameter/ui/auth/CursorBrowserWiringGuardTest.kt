package com.kmnexus.quotameter.ui.auth

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CursorBrowserWiringGuardTest {
    private val moduleDir: File = run {
        val cwd = File(System.getProperty("user.dir") ?: ".").canonicalFile
        if (File(cwd, "src/main/java").isDirectory) cwd else File(cwd, "app").canonicalFile
    }

    @Test
    fun `cursorBrowserPoll is wired from AppContainer through QuotaMeterApp and MainActivity to NavHost`() {
        val appContainer = File(
            moduleDir,
            "src/main/java/com/kmnexus/quotameter/app/AppContainer.kt",
        ).readText()
        val quotaMeterApp = File(
            moduleDir,
            "src/main/java/com/kmnexus/quotameter/QuotaMeterApp.kt",
        ).readText()
        val mainActivity = File(
            moduleDir,
            "src/main/java/com/kmnexus/quotameter/MainActivity.kt",
        ).readText()
        val navHost = File(
            moduleDir,
            "src/main/java/com/kmnexus/quotameter/ui/navigation/QuotaMeterNavHost.kt",
        ).readText()

        val forbiddenDefault =
            "var cursorBrowserPoll: CursorBrowserPoll = createDefaultCursorBrowserPoll(ProviderHttpClient())"
        assertFalse(
            "AppContainer must not keep a mutable default ProviderHttpClient() instance for cursorBrowserPoll",
            appContainer.contains(forbiddenDefault),
        )
        assertTrue(
            "AppContainer must expose cursorBrowserPoll",
            appContainer.contains("cursorBrowserPoll"),
        )
        assertTrue(
            "QuotaMeterApp must delegate cursorBrowserPoll",
            quotaMeterApp.contains("val cursorBrowserPoll") && quotaMeterApp.contains("appContainer.cursorBrowserPoll"),
        )
        assertTrue(
            "MainActivity must pass cursorBrowserPoll to QuotaMeterNavHost",
            mainActivity.contains("cursorBrowserPoll = quotaMeterApp.cursorBrowserPoll"),
        )
        assertTrue(
            "QuotaMeterNavHost must accept cursorBrowserPoll parameter directly",
            navHost.contains("cursorBrowserPoll: CursorBrowserPoll?"),
        )
    }
}
