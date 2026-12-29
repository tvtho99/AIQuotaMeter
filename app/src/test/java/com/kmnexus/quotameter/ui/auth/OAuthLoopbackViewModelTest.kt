package com.kmnexus.quotameter.ui.auth

import com.kmnexus.quotameter.core.network.LoopbackCallbackServer
import java.net.Socket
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OAuthLoopbackViewModelTest {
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
    fun ensureAttemptStarted_isIdempotentAndTransitionsToConnected() = runBlocking {
        var createdServers = 0
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { state ->
                createdServers += 1
                LoopbackCallbackServer(
                    expectedState = state,
                    ioDispatcher = Dispatchers.IO,
                    returnUri = "com.kmnexus.quotameter://oauth/return",
                ).also { activeServer = it }
            },
            ioDispatcher = Dispatchers.IO,
        )
        var capturedCode: String? = null
        var capturedRedirect: String? = null
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "state-1",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/o/oauth2/v2/auth?redirect_uri=$uri" },
            allowAddAnother = true,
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
        assertNotNull(waiting.pendingLaunchUrl)

        viewModel.onBrowserLaunchHandled(succeeded = true)
        assertNull(viewModel.uiState.value.pendingLaunchUrl)

        // Calling ensureAttemptStarted again (e.g. after Activity recreation) must keep the same server.
        viewModel.ensureAttemptStarted(request)
        assertEquals(1, createdServers)
        assertNull(viewModel.uiState.value.pendingLaunchUrl)

        val port = activeServer!!.port
        val httpResponse = sendBrowserCallback(port, "GET /callback?code=auth-ok&state=state-1 HTTP/1.1")
        assertTrue(httpResponse.startsWith("HTTP/1.1 302 Found"))
        assertTrue(httpResponse.contains("Location: com.kmnexus.quotameter://oauth/return"))

        val connected = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertEquals("auth-ok", capturedCode)
        assertEquals("http://127.0.0.1:$port/callback", capturedRedirect)
        assertFalse(connected.shouldCompleteFlow)
        assertNull(connected.errorMessageKey)
    }

    @Test
    fun reloginFlow_marksCompletionOnSuccessAndCanBeConsumed() = runBlocking {
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { state ->
                LoopbackCallbackServer(expectedState = state, ioDispatcher = Dispatchers.IO)
                    .also { activeServer = it }
            },
            ioDispatcher = Dispatchers.IO,
        )
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "state-relogin",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            onExchangeCredential = { _, _ -> Result.success(Unit) },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        sendBrowserCallback(activeServer!!.port, "GET /callback?code=relogin-code&state=state-relogin HTTP/1.1")

        val connected = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertTrue(connected.shouldCompleteFlow)

        viewModel.consumeCompletion()
        assertFalse(viewModel.uiState.value.shouldCompleteFlow)
    }

    @Test
    fun exchangeFailure_transitionsToFailedAndReopenRestartsServer() = runBlocking {
        var createdServers = 0
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { state ->
                createdServers += 1
                LoopbackCallbackServer(expectedState = state, ioDispatcher = Dispatchers.IO)
                    .also { activeServer = it }
            },
            ioDispatcher = Dispatchers.IO,
        )
        var shouldFail = true
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "state-fail",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = true,
            onExchangeCredential = { _, _ ->
                if (shouldFail) {
                    Result.failure(RuntimeException("antigravity_oauth_not_configured"))
                } else {
                    Result.success(Unit)
                }
            },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        viewModel.onBrowserLaunchHandled(succeeded = true)

        // While running, reopenOrRetry re-emits launch URL without restarting server.
        viewModel.reopenOrRetry(request)
        assertEquals(1, createdServers)
        assertNotNull(viewModel.uiState.value.pendingLaunchUrl)
        viewModel.onBrowserLaunchHandled(succeeded = true)

        sendBrowserCallback(activeServer!!.port, "GET /callback?code=code-1&state=state-fail HTTP/1.1")
        val failed = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Failed }
        }
        assertEquals("antigravity_oauth_not_configured", failed.errorMessageKey)

        // After failure, reopenOrRetry creates a new server and allows retry to succeed.
        shouldFail = false
        viewModel.reopenOrRetry(request)
        val retrying = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        assertEquals(2, createdServers)
        assertNotNull(retrying.pendingLaunchUrl)

        sendBrowserCallback(activeServer.port, "GET /callback?code=code-2&state=state-fail HTTP/1.1")
        val connected = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertNull(connected.errorMessageKey)
    }

    @Test
    fun defersExchangeUntilForegroundReturns() = runBlocking {
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { expectedState ->
                LoopbackCallbackServer(expectedState = expectedState).also { activeServer = it }
            },
            foregroundSettleDelayMillis = 0L,
        )
        var exchangeStarted = false
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "state-bg",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            onExchangeCredential = { _, _ ->
                exchangeStarted = true
                Result.success(Unit)
            },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        viewModel.setForeground(false)

        sendBrowserCallback(requireNotNull(activeServer).port, "GET /callback?code=code-bg&state=state-bg HTTP/1.1")
        val verifying = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Verifying }
        }
        assertEquals(OAuthLoopbackPhase.Verifying, verifying.phase)
        assertFalse(exchangeStarted)

        viewModel.setForeground(true)
        val connected = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertTrue(exchangeStarted)
        assertTrue(connected.shouldCompleteFlow)
    }

    @Test
    fun ensureAttemptStarted_withSameStateUpdatesExchangeCallbackWithoutRestartingServer() = runBlocking {
        var createdServers = 0
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { expectedState ->
                createdServers += 1
                LoopbackCallbackServer(expectedState = expectedState).also { activeServer = it }
            },
            foregroundSettleDelayMillis = 0L,
        )
        var usedFirstCallback = false
        var usedSecondCallback = false
        val firstRequest = OAuthLoopbackAttemptRequest(
            expectedState = "state-recompose",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            onExchangeCredential = { _, _ ->
                usedFirstCallback = true
                Result.success(Unit)
            },
        )
        val updatedRequest = OAuthLoopbackAttemptRequest(
            expectedState = "state-recompose",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            onExchangeCredential = { _, _ ->
                usedSecondCallback = true
                Result.success(Unit)
            },
        )

        viewModel.ensureAttemptStarted(firstRequest)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        viewModel.ensureAttemptStarted(updatedRequest)
        assertEquals(1, createdServers)

        sendBrowserCallback(
            port = requireNotNull(activeServer).port,
            requestLine = "GET /callback?code=code-ok&state=state-recompose HTTP/1.1",
        )
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertFalse(usedFirstCallback)
        assertTrue(usedSecondCallback)
    }

    @Test
    fun claudeLoopback_usesLocalhostRedirectAndAppendsStateToCode() = runBlocking {
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { expectedState ->
                LoopbackCallbackServer(expectedState = expectedState, redirectHost = "localhost")
                    .also { activeServer = it }
            },
            foregroundSettleDelayMillis = 0L,
        )
        var capturedCode: String? = null
        var capturedRedirect: String? = null
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "claude-state-loopback",
            authorizationUrlForRedirect = { uri -> "https://claude.ai/oauth/authorize?redirect_uri=$uri" },
            allowAddAnother = false,
            appendStateToCode = true,
            redirectHost = "localhost",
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
        val port = requireNotNull(activeServer).port
        assertEquals("http://localhost:$port/callback", waiting.activeRedirectUri)
        assertFalse(waiting.manualPasteMode)

        val badResponse = sendBrowserCallback(port, "GET /callback?code=evil&state=wrong HTTP/1.1", "localhost:$port")
        assertTrue(badResponse.startsWith("HTTP/1.1 400 Bad Request"))
        assertEquals(OAuthLoopbackPhase.WaitingForBrowser, viewModel.uiState.value.phase)

        sendBrowserCallback(port, "GET /callback?code=good&state=claude-state-loopback HTTP/1.1", "localhost:$port")
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertEquals("good#claude-state-loopback", capturedCode)
        assertEquals("http://localhost:$port/callback", capturedRedirect)
    }

    @Test
    fun manualPasteMode_usesOwnAuthorizeAndRedirectUriEvenWhenServerFails() = runBlocking {
        val consoleRedirect = "https://console.anthropic.com/oauth/code/callback"
        val consoleAuthUrl = "https://claude.ai/oauth/authorize?redirect_uri=$consoleRedirect&state=claude-paste"
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { expectedState ->
                object : LoopbackCallbackServer(expectedState = expectedState) {
                    override fun start() {
                        throw java.io.IOException("bind failed")
                    }
                }
            },
            foregroundSettleDelayMillis = 0L,
        )
        var capturedCode: String? = null
        var capturedRedirect: String? = null
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "claude-paste",
            authorizationUrlForRedirect = { uri -> "https://claude.ai/oauth/authorize?redirect_uri=$uri" },
            allowAddAnother = false,
            appendStateToCode = true,
            redirectHost = "localhost",
            manualPasteAuthorizationUrl = consoleAuthUrl,
            manualPasteRedirectUri = consoleRedirect,
            onExchangeCredential = { code, redirectUri ->
                capturedCode = code
                capturedRedirect = redirectUri
                Result.success(Unit)
            },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Failed }
        }

        viewModel.enterManualPasteMode(request)
        val pasteState = viewModel.uiState.value
        assertTrue(pasteState.manualPasteMode)
        assertEquals(consoleAuthUrl, pasteState.activeAuthUrl)
        assertEquals(consoleAuthUrl, pasteState.pendingLaunchUrl)
        assertEquals(consoleRedirect, pasteState.activeRedirectUri)

        viewModel.updateManualCode("auth-code#wrong-state")
        assertEquals("auth-code#wrong-state", viewModel.uiState.value.manualCode)
        assertFalse(viewModel.submitManualCode(request))
        assertEquals(OAuthLoopbackViewModel.MANUAL_CODE_INVALID_ERROR_KEY, viewModel.uiState.value.errorMessageKey)
        assertNull(capturedCode)

        viewModel.updateManualCode("auth-code#claude-paste")
        assertTrue(viewModel.submitManualCode(request))
        val connected = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertEquals("auth-code#claude-paste", capturedCode)
        assertEquals(consoleRedirect, capturedRedirect)
        assertEquals("", connected.manualCode)
        assertNull(connected.errorMessageKey)
    }

    private fun sendBrowserCallback(
        port: Int,
        requestLine: String,
        hostHeader: String = "127.0.0.1:$port",
    ): String =
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().bufferedWriter().apply {
                write("$requestLine\r\n")
                write("Host: $hostHeader\r\n")
                write("User-Agent: Mozilla/5.0 (Linux; Android 15) Chrome/134.0.0.0 Mobile\r\n")
                write("Accept: text/html,application/xhtml+xml\r\n")
                write("Sec-Fetch-Mode: navigate\r\n")
                write("\r\n")
                flush()
            }
            socket.getInputStream().bufferedReader().readText()
        }
}
