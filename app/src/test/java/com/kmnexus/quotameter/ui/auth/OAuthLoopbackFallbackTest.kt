package com.kmnexus.quotameter.ui.auth

import com.kmnexus.quotameter.core.network.LoopbackCallbackServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OAuthLoopbackFallbackTest {
    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun stuckRedirectRescue_worksAfterLoopbackTimeoutWithExactRedirectUri() = runBlocking {
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { expectedState ->
                LoopbackCallbackServer(
                    expectedState = expectedState,
                    overallTimeoutMillis = 120L,
                ).also { activeServer = it }
            },
            foregroundSettleDelayMillis = 0L,
        )
        var capturedCode: String? = null
        var capturedRedirect: String? = null
        val agyRedirect = "https://antigravity.google/oauth-callback"
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "agy-state-timeout",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            manualPasteFormat = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            manualPasteAuthorizationUrl = "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$agyRedirect",
            manualPasteRedirectUri = agyRedirect,
            onExchangeCredential = { code, redirectUri ->
                capturedCode = code
                capturedRedirect = redirectUri
                Result.success(Unit)
            },
        )

        viewModel.ensureAttemptStarted(request)
        val waiting = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        val expectedRedirect = "http://127.0.0.1:${requireNotNull(activeServer).port}/callback"
        assertEquals(expectedRedirect, waiting.activeRedirectUri)

        val failed = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Failed }
        }
        assertEquals(expectedRedirect, failed.activeRedirectUri)
        assertEquals("oauth_loopback_timeout", failed.errorMessageKey)

        viewModel.updateManualCode("http://127.0.0.1:1/callback?code=evil&state=agy-state-timeout")
        assertFalse(viewModel.submitManualCode(request))
        assertNull(capturedCode)

        viewModel.updateManualCode("$expectedRedirect?code=rescued-code&state=agy-state-timeout")
        assertTrue(viewModel.submitManualCode(request))
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertEquals("rescued-code", capturedCode)
        assertEquals(expectedRedirect, capturedRedirect)
    }

    @Test
    fun antigravityManualPasteMode_acceptsBareCodeAndUsesAgyRedirectUri() = runBlocking {
        val agyRedirect = "https://antigravity.google/oauth-callback"
        val agyAuthUrl = "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$agyRedirect"
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { expectedState -> LoopbackCallbackServer(expectedState = expectedState) },
            foregroundSettleDelayMillis = 0L,
        )
        var capturedCode: String? = null
        var capturedRedirect: String? = null
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "agy-paste-state",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            manualPasteFormat = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            manualPasteAuthorizationUrl = agyAuthUrl,
            manualPasteRedirectUri = agyRedirect,
            onExchangeCredential = { code, redirectUri ->
                capturedCode = code
                capturedRedirect = redirectUri
                Result.success(Unit)
            },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }

        viewModel.enterManualPasteMode(request)
        viewModel.updateManualCode("4/0AgyBareCode")
        assertTrue(viewModel.submitManualCode(request))
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertEquals("4/0AgyBareCode", capturedCode)
        assertEquals(agyRedirect, capturedRedirect)
    }
}
