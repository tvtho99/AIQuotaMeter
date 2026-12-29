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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OAuthLoopbackKeepAliveTest {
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
    fun keepAlive_startsBeforeBrowserLaunchAndStopsOnSuccess() = runBlocking {
        val events = mutableListOf<String>()
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { LoopbackCallbackServer(expectedState = it).also { s -> activeServer = s } },
            foregroundSettleDelayMillis = 0L,
            keepAlive = LoopbackKeepAlive(
                start = { events += "start" },
                stop = { events += "stop" },
            ),
        )
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "ka-ok",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            onExchangeCredential = { _, _ -> Result.success(Unit) },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser }
        }
        assertEquals(listOf("start"), events)

        sendCallback(requireNotNull(activeServer).port, "ka-ok")
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Connected }
        }
        assertEquals(listOf("start", "stop"), events)
    }

    @Test
    fun keepAlive_stopsOnExchangeFailureTimeoutCodeModeAndCancel() = runBlocking {
        val events = mutableListOf<String>()
        var activeServer: LoopbackCallbackServer? = null
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { state ->
                LoopbackCallbackServer(expectedState = state, overallTimeoutMillis = 100L)
                    .also { activeServer = it }
            },
            foregroundSettleDelayMillis = 0L,
            keepAlive = LoopbackKeepAlive(
                start = { events += "start" },
                stop = { events += "stop" },
            ),
        )
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "ka-fail",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            manualPasteAuthorizationUrl = "https://antigravity.google/auth",
            manualPasteRedirectUri = "https://antigravity.google/oauth-callback",
            onExchangeCredential = { _, _ -> Result.failure(RuntimeException("oauth_denied")) },
        )

        // 1. Exchange failure
        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) { viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser } }
        sendCallback(requireNotNull(activeServer).port, "ka-fail")
        withTimeout(5_000L) { viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Failed } }
        assertTrue(events.last() == "stop")

        // 2. Timeout
        events.clear()
        viewModel.reopenOrRetry(request)
        withTimeout(5_000L) { viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser } }
        assertEquals(listOf("start"), events)
        withTimeout(5_000L) { viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Failed } }
        assertEquals(listOf("start", "stop"), events)

        // 3. Switch to manual code mode
        events.clear()
        viewModel.reopenOrRetry(request)
        withTimeout(5_000L) { viewModel.uiState.first { it.phase == OAuthLoopbackPhase.WaitingForBrowser } }
        viewModel.enterManualPasteMode(request)
        assertEquals(listOf("start", "stop"), events)

        // 4. Screen left / onCleared
        events.clear()
        val method = viewModel.javaClass.getDeclaredMethod("onCleared")
        method.isAccessible = true
        method.invoke(viewModel)
        activeServer?.close()
        kotlinx.coroutines.delay(50L)
        assertEquals(listOf("stop"), events)
    }

    @Test
    fun keepAlive_stopsWhenServerFailsToStart() = runBlocking {
        val events = mutableListOf<String>()
        val viewModel = OAuthLoopbackViewModel(
            serverFactory = { state ->
                object : LoopbackCallbackServer(expectedState = state) {
                    override fun start() {
                        throw java.io.IOException("bind failed")
                    }
                }
            },
            foregroundSettleDelayMillis = 0L,
            keepAlive = LoopbackKeepAlive(
                start = { events += "start" },
                stop = { events += "stop" },
            ),
        )
        val request = OAuthLoopbackAttemptRequest(
            expectedState = "ka-bind-fail",
            authorizationUrlForRedirect = { uri -> "https://accounts.google.com/auth?redirect_uri=$uri" },
            allowAddAnother = false,
            onExchangeCredential = { _, _ -> Result.success(Unit) },
        )

        viewModel.ensureAttemptStarted(request)
        withTimeout(5_000L) { viewModel.uiState.first { it.phase == OAuthLoopbackPhase.Failed } }
        assertEquals(listOf("stop"), events)
    }

    private fun sendCallback(port: Int, state: String) {
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().bufferedWriter().apply {
                write("GET /callback?code=c&state=$state HTTP/1.1\r\n")
                write("Host: 127.0.0.1:$port\r\n\r\n")
                flush()
            }
            socket.getInputStream().bufferedReader().readText()
        }
    }
}
