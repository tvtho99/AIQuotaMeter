package com.kmnexus.quotameter.ui.auth

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.home.HomeAccountUi
import com.kmnexus.quotameter.ui.home.HomeContentStatus
import com.kmnexus.quotameter.ui.home.HomeCreditsUi
import com.kmnexus.quotameter.ui.home.HomeRefreshUi
import com.kmnexus.quotameter.ui.home.HomeScreen
import com.kmnexus.quotameter.ui.home.HomeTrendUi
import com.kmnexus.quotameter.ui.home.HomeUiState
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.net.Socket
import java.net.URI
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ProviderAuthErrorCopyTest {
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
    @Config(sdk = [35], qualifiers = "vi")
    fun `antigravity oauth loopback auth required error names Antigravity in Vietnamese`() {
        val redirectUriRef = AtomicReference<String?>(null)
        composeRule.setContent {
            QuotaMeterTheme {
                WebViewAuthScreen(
                    config = WebViewAuthConfig.OAuthLoopback(
                        providerId = ProviderId("antigravity"),
                        expectedState = "state-ag-vi",
                        authorizationUrlForRedirect = { redirectUri ->
                            redirectUriRef.set(redirectUri)
                            "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$redirectUri"
                        },
                    ),
                    onCredentialExtracted = { _, _ ->
                        Result.failure(RuntimeException("error_auth_required"))
                    },
                    onBack = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            redirectUriRef.get() != null
        }
        val port = URI(requireNotNull(redirectUriRef.get())).port
        sendLoopbackCallback(port, "GET /callback?code=code-ag&state=state-ag-vi HTTP/1.1")

        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithText("Đăng nhập chưa hoàn tất").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Đăng nhập lại để làm mới hạn mức Antigravity.").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Codex", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `antigravity oauth loopback auth required error names Antigravity in English`() {
        val redirectUriRef = AtomicReference<String?>(null)
        composeRule.setContent {
            QuotaMeterTheme {
                WebViewAuthScreen(
                    config = WebViewAuthConfig.OAuthLoopback(
                        providerId = ProviderId("antigravity"),
                        expectedState = "state-ag-en",
                        authorizationUrlForRedirect = { redirectUri ->
                            redirectUriRef.set(redirectUri)
                            "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$redirectUri"
                        },
                    ),
                    onCredentialExtracted = { _, _ ->
                        Result.failure(RuntimeException("error_auth_required"))
                    },
                    onBack = {},
                )
            }
        }

        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            redirectUriRef.get() != null
        }
        val port = URI(requireNotNull(redirectUriRef.get())).port
        sendLoopbackCallback(port, "GET /callback?code=code-ag&state=state-ag-en HTTP/1.1")

        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithText("Sign-in did not complete").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Log in again to refresh Antigravity quota.").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Codex", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `api key auth required error names selected provider instead of Codex`() {
        composeRule.setContent {
            QuotaMeterTheme {
                ApiKeyAuthScreen(
                    providerId = ProviderId("deepseek"),
                    onImportApiKey = { _, _, _ ->
                        Result.failure(RuntimeException("error_auth_required"))
                    },
                    onBack = {},
                )
            }
        }

        composeRule.onNodeWithText("API Key").performTextInput("sk-test-token")
        composeRule.onNodeWithText("Verify & Save").performClick()

        composeRule.waitUntil(timeoutMillis = WAIT_TIMEOUT_MS) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithText("Log in again to refresh", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Log in again to refresh DeepSeek quota.").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Codex", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `device code auth required error names Grok instead of Codex`() {
        composeRule.setContent {
            QuotaMeterTheme {
                AddAccountScreen(
                    uiState = DeviceCodeLoginUiState.Empty.copy(
                        status = DeviceCodeLoginUiStatus.Failed,
                        errorMessageResId = R.string.error_auth_required,
                    ),
                    providerDisplayName = "Grok",
                )
            }
        }

        composeRule.onNodeWithText("Log in again to refresh Grok quota.").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Codex", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `home single account auth required error names selected provider instead of Codex`() {
        val now = Instant.parse("2026-05-23T12:00:00Z")
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = HomeUiState(
                        contentStatus = HomeContentStatus.AuthRequired,
                        statusTitleResId = R.string.home_state_auth_required_title,
                        statusDescriptionResId = R.string.home_state_auth_required_description,
                        errorMessageResId = R.string.error_auth_required,
                        account = HomeAccountUi(
                            localAccountId = LocalAccountId("ag-1"),
                            providerId = ProviderId("antigravity"),
                            displayName = "user@example.com",
                            avatarInitial = "U",
                            avatarColorKey = "ag-1",
                            planType = "Pro",
                            credits = HomeCreditsUi.Unavailable,
                            providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
                        ),
                        quotaCards = emptyList(),
                        trend = HomeTrendUi(),
                        loading = null,
                        refresh = HomeRefreshUi(
                            titleResId = R.string.home_state_auth_required_title,
                            descriptionResId = R.string.home_state_auth_required_description,
                            buttonTextResId = R.string.home_refresh,
                            lastSuccessfulRefreshAt = now,
                            lastAttemptFinishedAt = now,
                        ),
                        primaryAction = null,
                        secondaryAction = null,
                        isRefreshing = false,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Log in again to refresh Antigravity quota.")
            .performScrollTo()
            .assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithText("Codex", substring = true).fetchSemanticsNodes().size)
    }

    private fun sendLoopbackCallback(port: Int, requestLine: String) {
        val thread = Thread {
            Socket("127.0.0.1", port).use { socket ->
                socket.getOutputStream().bufferedWriter().apply {
                    write("$requestLine\r\n")
                    write("Host: 127.0.0.1:$port\r\n")
                    write("Accept: text/html\r\n")
                    write("\r\n")
                    flush()
                }
                socket.getInputStream().bufferedReader().readText()
            }
        }
        thread.start()
        thread.join(WAIT_TIMEOUT_MS)
    }

    private companion object {
        const val WAIT_TIMEOUT_MS = 5_000L
    }
}
