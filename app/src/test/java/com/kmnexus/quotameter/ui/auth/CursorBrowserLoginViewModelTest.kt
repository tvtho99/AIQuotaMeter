package com.kmnexus.quotameter.ui.auth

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
class CursorBrowserLoginViewModelTest {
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
    fun pendingThenApproved_verifiesAndCompletesAfterForeground() = runBlocking {
        var polls = 0
        var savedToken: String? = null
        val viewModel = CursorBrowserLoginViewModel(
            pollIntervalMillis = 0L,
            foregroundSettleDelayMillis = 0L,
        )
        val request = CursorBrowserLoginRequest(
            pollOnce = { _, _ ->
                polls += 1
                if (polls < 3) {
                    CursorBrowserPollStatus.Pending
                } else {
                    CursorBrowserPollStatus.Approved("user_01OK%3A%3Ajwt")
                }
            },
            onSessionApproved = { token ->
                savedToken = token
                Result.success(Unit)
            },
        )

        viewModel.ensureAttemptStarted(request)
        val waiting = withTimeout(5_000L) {
            viewModel.uiState.first {
                it.phase == CursorBrowserLoginPhase.WaitingForBrowser ||
                    it.phase == CursorBrowserLoginPhase.Connected
            }
        }
        assertNotNull(waiting.activeLoginUrl)

        val connected = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.Connected }
        }
        assertEquals("user_01OK%3A%3Ajwt", savedToken)
        assertTrue(connected.shouldCompleteFlow)
        assertNull(connected.errorMessageKey)
    }

    @Test
    fun denied_transitionsToFailedWithSafeErrorKey() = runBlocking {
        val viewModel = CursorBrowserLoginViewModel(pollIntervalMillis = 0L, foregroundSettleDelayMillis = 0L)
        viewModel.ensureAttemptStarted(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ -> CursorBrowserPollStatus.Denied },
                onSessionApproved = { Result.success(Unit) },
            ),
        )

        val failed = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.Failed }
        }
        assertEquals(CursorBrowserLoginViewModel.DENIED_ERROR_KEY, failed.errorMessageKey)
    }

    @Test
    fun malformedToken_transitionsToFailedWithSafeErrorKey() = runBlocking {
        val viewModel = CursorBrowserLoginViewModel(pollIntervalMillis = 0L, foregroundSettleDelayMillis = 0L)
        viewModel.ensureAttemptStarted(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ -> CursorBrowserPollStatus.MalformedToken },
                onSessionApproved = { Result.success(Unit) },
            ),
        )

        val failed = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.Failed }
        }
        assertEquals(CursorBrowserLoginViewModel.MALFORMED_TOKEN_ERROR_KEY, failed.errorMessageKey)
    }

    @Test
    fun repeatedNetworkFailures_transitionsToFailed() = runBlocking {
        var polls = 0
        val viewModel = CursorBrowserLoginViewModel(
            pollIntervalMillis = 0L,
            maxConsecutiveFailures = 3,
            foregroundSettleDelayMillis = 0L,
        )
        viewModel.ensureAttemptStarted(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ ->
                    polls += 1
                    CursorBrowserPollStatus.TransientFailure
                },
                onSessionApproved = { Result.success(Unit) },
            ),
        )

        val failed = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.Failed }
        }
        assertEquals(3, polls)
        assertEquals(CursorBrowserLoginViewModel.NETWORK_ERROR_KEY, failed.errorMessageKey)
    }

    @Test
    fun timeout_transitionsToFailedWithTimeoutKey() = runBlocking {
        var now = 0L
        val viewModel = CursorBrowserLoginViewModel(
            pollIntervalMillis = 0L,
            timeoutMillis = 100L,
            currentTimeMillis = {
                now += 60L
                now
            },
            foregroundSettleDelayMillis = 0L,
        )
        viewModel.ensureAttemptStarted(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ -> CursorBrowserPollStatus.Pending },
                onSessionApproved = { Result.success(Unit) },
            ),
        )

        val failed = withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.Failed }
        }
        assertEquals(CursorBrowserLoginViewModel.TIMEOUT_ERROR_KEY, failed.errorMessageKey)
    }

    @Test
    fun switchToWebViewFallback_cancelsPollingAndSetsFlag() = runBlocking {
        val viewModel = CursorBrowserLoginViewModel(pollIntervalMillis = 50L, foregroundSettleDelayMillis = 0L)
        viewModel.ensureAttemptStarted(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ -> CursorBrowserPollStatus.Pending },
                onSessionApproved = { Result.success(Unit) },
            ),
        )
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.WaitingForBrowser }
        }

        viewModel.switchToWebViewFallback()
        assertTrue(viewModel.uiState.value.useWebViewFallback)
        assertEquals(CursorBrowserLoginPhase.Cancelled, viewModel.uiState.value.phase)

        viewModel.switchToBrowserLogin(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ -> CursorBrowserPollStatus.Approved("user_01BACK%3A%3Ajwt") },
                onSessionApproved = { Result.success(Unit) },
            ),
        )
        assertFalse(viewModel.uiState.value.useWebViewFallback)
    }

    @Test
    fun cancelAttempt_stopsPollingAndLeavesCancelledState() = runBlocking {
        val viewModel = CursorBrowserLoginViewModel(pollIntervalMillis = 50L, foregroundSettleDelayMillis = 0L)
        viewModel.ensureAttemptStarted(
            CursorBrowserLoginRequest(
                pollOnce = { _, _ -> CursorBrowserPollStatus.Pending },
                onSessionApproved = { Result.success(Unit) },
            ),
        )
        withTimeout(5_000L) {
            viewModel.uiState.first { it.phase == CursorBrowserLoginPhase.WaitingForBrowser }
        }

        viewModel.cancelAttempt()
        assertEquals(CursorBrowserLoginPhase.Cancelled, viewModel.uiState.value.phase)
    }
}
