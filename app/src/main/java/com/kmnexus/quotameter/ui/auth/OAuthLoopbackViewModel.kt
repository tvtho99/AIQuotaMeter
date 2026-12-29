package com.kmnexus.quotameter.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.network.LoopbackCallbackServer
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class OAuthLoopbackPhase {
    Starting,
    WaitingForBrowser,
    Verifying,
    Connected,
    Failed,
}

internal data class OAuthLoopbackUiState(
    val phase: OAuthLoopbackPhase = OAuthLoopbackPhase.Starting,
    val activeAuthUrl: String? = null,
    val activeRedirectUri: String? = null,
    val pendingLaunchUrl: String? = null,
    val errorMessageKey: String? = null,
    val shouldCompleteFlow: Boolean = false,
)

internal class OAuthLoopbackAttemptRequest(
    val expectedState: String,
    val authorizationUrlForRedirect: (redirectUri: String) -> String,
    val allowAddAnother: Boolean,
    val onExchangeCredential: suspend (code: String, redirectUri: String) -> Result<Unit>,
)

internal class OAuthLoopbackViewModel(
    private val serverFactory: (expectedState: String) -> LoopbackCallbackServer = { expectedState ->
        LoopbackCallbackServer(
            expectedState = expectedState,
            returnUri = oauthCallbackReturnUri(),
        )
    },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val foregroundSettleDelayMillis: Long = DEFAULT_FOREGROUND_SETTLE_DELAY_MS,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OAuthLoopbackUiState())
    val uiState: StateFlow<OAuthLoopbackUiState> = _uiState.asStateFlow()
    private val isForeground = MutableStateFlow(true)

    private var activeExpectedState: String? = null
    private var activeRequest: OAuthLoopbackAttemptRequest? = null
    private var activeServer: LoopbackCallbackServer? = null
    private var attemptJob: Job? = null

    fun setForeground(foreground: Boolean) {
        isForeground.value = foreground
    }

    fun ensureAttemptStarted(request: OAuthLoopbackAttemptRequest) {
        if (activeExpectedState != request.expectedState) {
            startAttempt(request)
        } else {
            activeRequest = request
        }
    }

    fun reopenOrRetry(request: OAuthLoopbackAttemptRequest) {
        val current = _uiState.value
        val canReopen = current.phase == OAuthLoopbackPhase.WaitingForBrowser && activeServer?.isRunning == true
        val authUrl = current.activeAuthUrl
        if (canReopen && authUrl != null) {
            activeRequest = request
            _uiState.update { it.copy(pendingLaunchUrl = authUrl, errorMessageKey = null) }
        } else {
            startAttempt(request)
        }
    }

    fun onBrowserLaunchHandled(succeeded: Boolean) {
        _uiState.update { current ->
            current.copy(
                pendingLaunchUrl = null,
                errorMessageKey = if (succeeded) current.errorMessageKey else BROWSER_LAUNCH_ERROR_KEY,
            )
        }
    }

    fun submitManualCode(rawCode: String, request: OAuthLoopbackAttemptRequest): Boolean {
        val redirectUri = _uiState.value.activeRedirectUri
        val server = activeServer
        val credential = parseManualAuthCode(rawCode, request.expectedState)
        val canSubmit = redirectUri != null && server != null
        val accepted = redirectUri != null && server != null && credential != null
        if (accepted) {
            activeRequest = request
            attemptJob?.cancel()
            server?.close()
            attemptJob = viewModelScope.launch {
                verifyCredential(
                    requireNotNull(server),
                    requireNotNull(credential),
                    requireNotNull(redirectUri),
                    request,
                )
            }
        } else if (canSubmit && credential == null) {
            _uiState.update { it.copy(errorMessageKey = MANUAL_CODE_INVALID_ERROR_KEY) }
        }
        return accepted
    }

    fun consumeCompletion() {
        _uiState.update { it.copy(shouldCompleteFlow = false) }
    }

    private fun startAttempt(request: OAuthLoopbackAttemptRequest) {
        attemptJob?.cancel()
        activeServer?.close()
        activeExpectedState = request.expectedState
        activeRequest = request
        val server = serverFactory(request.expectedState)
        activeServer = server
        _uiState.update {
            it.copy(
                phase = OAuthLoopbackPhase.Starting,
                activeAuthUrl = null,
                activeRedirectUri = null,
                pendingLaunchUrl = null,
                errorMessageKey = null,
                shouldCompleteFlow = false,
            )
        }
        attemptJob = viewModelScope.launch {
            runAttempt(server, request)
        }
    }

    private suspend fun runAttempt(
        server: LoopbackCallbackServer,
        request: OAuthLoopbackAttemptRequest,
    ) {
        val redirectUri = withContext(ioDispatcher) {
            try {
                server.start()
                server.redirectUri
            } catch (_: IOException) {
                server.close()
                null
            } catch (_: SecurityException) {
                server.close()
                null
            } catch (_: IllegalStateException) {
                server.close()
                null
            }
        }
        if (activeServer !== server) return
        if (redirectUri == null) {
            _uiState.update {
                it.copy(phase = OAuthLoopbackPhase.Failed, errorMessageKey = UNEXPECTED_ERROR_KEY)
            }
            return
        }
        val authUrl = request.authorizationUrlForRedirect(redirectUri)
        _uiState.update {
            it.copy(
                phase = OAuthLoopbackPhase.WaitingForBrowser,
                activeAuthUrl = authUrl,
                activeRedirectUri = redirectUri,
                pendingLaunchUrl = authUrl,
                errorMessageKey = null,
            )
        }
        val codeResult = server.awaitCode()
        val code = if (activeServer === server) codeResult.getOrNull() else null
        if (code != null) {
            verifyCredential(server, code, redirectUri, request)
        } else if (activeServer === server) {
            _uiState.update {
                it.copy(
                    phase = OAuthLoopbackPhase.Failed,
                    pendingLaunchUrl = null,
                    errorMessageKey = codeResult.exceptionOrNull()?.message,
                )
            }
        }
    }

    private suspend fun verifyCredential(
        server: LoopbackCallbackServer,
        code: String,
        redirectUri: String,
        request: OAuthLoopbackAttemptRequest,
    ) {
        _uiState.update {
            it.copy(
                phase = OAuthLoopbackPhase.Verifying,
                pendingLaunchUrl = null,
                errorMessageKey = null,
            )
        }
        awaitForegroundReady(isForeground, foregroundSettleDelayMillis)
        val exchangeCredential = activeRequest
            ?.takeIf { activeExpectedState == request.expectedState }
            ?.onExchangeCredential
            ?: request.onExchangeCredential
        val exchangeResult = suspendRunCatching { exchangeCredential(code, redirectUri) }
            .getOrElse { Result.failure(it) }
        if (activeServer !== server) return
        if (exchangeResult.isSuccess) {
            _uiState.update {
                it.copy(
                    phase = OAuthLoopbackPhase.Connected,
                    errorMessageKey = null,
                    shouldCompleteFlow = !request.allowAddAnother,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    phase = OAuthLoopbackPhase.Failed,
                    errorMessageKey = exchangeResult.exceptionOrNull()?.message,
                )
            }
        }
    }

    override fun onCleared() {
        attemptJob?.cancel()
        attemptJob = null
        activeServer?.close()
        activeServer = null
        super.onCleared()
    }

    companion object {
        const val UNEXPECTED_ERROR_KEY = "oauth_loopback_unexpected"
        const val BROWSER_LAUNCH_ERROR_KEY = "oauth_browser_launch_failed"
        const val MANUAL_CODE_INVALID_ERROR_KEY = "oauth_manual_code_invalid"
        private const val DEFAULT_FOREGROUND_SETTLE_DELAY_MS = 300L

        fun factory(
            serverFactory: (expectedState: String) -> LoopbackCallbackServer = { expectedState ->
                LoopbackCallbackServer(
                    expectedState = expectedState,
                    returnUri = oauthCallbackReturnUri(),
                )
            },
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            foregroundSettleDelayMillis: Long = DEFAULT_FOREGROUND_SETTLE_DELAY_MS,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    OAuthLoopbackViewModel(
                        serverFactory = serverFactory,
                        ioDispatcher = ioDispatcher,
                        foregroundSettleDelayMillis = foregroundSettleDelayMillis,
                    ) as T
            }
    }
}

private suspend fun awaitForegroundReady(
    isForeground: MutableStateFlow<Boolean>,
    foregroundSettleDelayMillis: Long,
) {
    if (!isForeground.value) {
        isForeground.first { it }
        if (foregroundSettleDelayMillis > 0L) {
            delay(foregroundSettleDelayMillis)
        }
    }
}
