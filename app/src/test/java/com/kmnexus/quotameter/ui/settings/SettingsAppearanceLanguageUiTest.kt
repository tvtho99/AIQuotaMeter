package com.kmnexus.quotameter.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SettingsAppearanceLanguageUiTest {
    @get:Rule(order = 0)
    val registerComponentActivityRule = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val activityInfo = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            shadowOf(app.packageManager).addOrUpdateActivity(activityInfo)
            val componentName = ComponentName(app.packageName, ComponentActivity::class.java.name)
            check(app.packageManager.getActivityInfo(componentName, 0).name == ComponentActivity::class.java.name)
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun `appearance card displays localized language summary in english vietnamese and chinese`() {
        RuntimeEnvironment.setQualifiers("+en")
        composeRule.setContent {
            QuotaMeterTheme {
                SettingsScreen(uiState = SettingsUiState())
            }
        }
        composeRule.onNodeWithText("Language").assertIsDisplayed()
        composeRule.onNodeWithText("Follow system", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `appearance card displays vietnamese language copy`() {
        RuntimeEnvironment.setQualifiers("+vi")
        composeRule.setContent {
            QuotaMeterTheme {
                SettingsScreen(uiState = SettingsUiState())
            }
        }
        composeRule.onNodeWithText("Ngôn ngữ").assertIsDisplayed()
        composeRule.onNodeWithText("Theo hệ thống", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `appearance card displays simplified chinese language copy`() {
        RuntimeEnvironment.setQualifiers("+zh-rCN")
        composeRule.setContent {
            QuotaMeterTheme {
                SettingsScreen(uiState = SettingsUiState())
            }
        }
        composeRule.onNodeWithText("语言").assertIsDisplayed()
        composeRule.onNodeWithText("跟随系统", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `clicking language row opens dialog and selecting option emits callback`() {
        RuntimeEnvironment.setQualifiers("+en")
        var requestedDialog: SettingsChoiceDialog? = null
        var selectedOption: SettingsLanguageOption? = null

        composeRule.setContent {
            var pendingDialog by remember { mutableStateOf<SettingsChoiceDialog?>(null) }
            QuotaMeterTheme {
                SettingsScreen(
                    uiState = SettingsUiState(pendingChoiceDialog = pendingDialog),
                    onChoiceDialogRequested = {
                        requestedDialog = it
                        pendingDialog = it
                    },
                    onChoiceDialogDismiss = { pendingDialog = null },
                    onLanguageSelected = {
                        selectedOption = it
                        pendingDialog = null
                    },
                )
            }
        }

        composeRule.onNodeWithText("Language").performClick()
        assertEquals(SettingsChoiceDialog.Language, requestedDialog)

        composeRule.onNode(hasText("Follow system") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(hasText("English") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(hasText("Tiếng Việt") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        composeRule.onNode(hasText("简体中文") and hasAnyAncestor(isDialog())).assertIsDisplayed()

        composeRule.onNode(hasText("Tiếng Việt") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(SettingsLanguageOption.Vietnamese, selectedOption)
    }
}
