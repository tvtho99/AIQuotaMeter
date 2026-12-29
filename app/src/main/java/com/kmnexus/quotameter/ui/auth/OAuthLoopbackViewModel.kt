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
    val manualPasteMode: Boolean = false,
    val manualCode: String = "",
)

internal class OAuthLoopbackAttemptRequest(
    val expectedState: String,
    val authorizationUrlForRedirect: (redirectUri: String) -> String,
    val allowAddAnother: Boolean,
    val appendStateToCode: Boolean = false,
    val redirectHost: String = "127.0.0.1",
    val manualPasteAuthorizationUrl: String? = null,
    val manualPasteRedirectUri: String? = null,
    val manualPasteFormat: ManualAuthCodeFormat = ManualAuthCodeFormat.CodeHashState,
    val onExchangeCredential: suspend (code: String, redirectUri: String) -> Result<Unit>,
)

internal class LoopbackKeepAlive(
    val start: () -> Unit = {},
    val stop: () -> Unit = {},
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
    private val keepAlive: LoopbackKeepAlive = LoopbackKeepAlive(),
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
        val canReopen = current.phase == OAuthLoopbackPhase.WaitingForBrowser &&
            (current.manualPasteMode || activeServer?.isRunning == true)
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

    fun enterManualPasteMode(request: OAuthLoopbackAttemptRequest) {
        val pasteAuthUrl = request.manualPasteAuthorizationUrl ?: return
        val pasteRedirectUri = request.manualPasteRedirectUri ?: return
        keepAlive.stop()
        attemptJob?.cancel()
        attemptJob = null
        activeServer?.close()
        activeServer = null
        activeExpectedState = request.expectedState
        activeRequest = request
        _uiState.update {
            it.copy(
                phase = OAuthLoopbackPhase.WaitingForBrowser,
                activeAuthUrl = pasteAuthUrl,
                activeRedirectUri = pasteRedirectUri,
                pendingLaunchUrl = pasteAuthUrl,
                errorMessageKey = null,
                shouldCompleteFlow = false,
                manualPasteMode = true,
            )
        }
    }

    fun updateManualCode(code: String) {
        _uiState.update { it.copy(manualCode = code) }
    }

    fun submitManualCode(request: OAuthLoopbackAttemptRequest): Boolean {
        val state = _uiState.value
        val redirectUri = if (state.manualPasteMode) {
            request.manualPasteRedirectUri ?: state.activeRedirectUri
        } else {
            state.activeRedirectUri
        }
        val credential = if (redirectUri == null) {
            null
        } else if (state.manualPasteMode) {
            parseManualAuthCode(state.manualCode, request.expectedState, request.manualPasteFormat)
        } else {
            parseLoopbackRedirectUrl(
                input = state.manualCode,
                expectedRedirectUri = redirectUri,
                expectedState = request.expectedState,
                appendStateToCode = request.appendStateToCode,
            )
        }
        val accepted = redirectUri != null && credential != null
        if (accepted && redirectUri != null && credential != null) {
            activeRequest = request
            attemptJob?.cancel()
            activeServer?.close()
            activeServer = null
            _uiState.update { it.copy(manualCode = "", errorMessageKey = null) }
            attemptJob = viewModelScope.launch {
                val hooks = LoopbackAttemptHooks(
                    isCurrentAttempt = { activeServer === null },
                    awaitForeground = { awaitForegroundReady(isForeground, foregroundSettleDelayMillis) },
                    onUpdate = { update -> _uiState.update(update) },
                )
                verifyOAuthCredential(
                    VerifyOAuthParams(
                        code = credential,
                        redirectUri = redirectUri,
                        allowAddAnother = request.allowAddAnother,
                        exchange = { c, r ->
                            val fn = activeRequest
                                ?.takeIf { activeExpectedState == request.expectedState }
                                ?.onExchangeCredential
                                ?: request.onExchangeCredential
                            fn(c, r)
                        },
                        hooks = hooks,
                    ),
                )
            }
        } else if (credential == null) {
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
                manualPasteMode = false,
                manualCode = "",
            )
        }
        attemptJob = viewModelScope.launch {
            runLoopbackAttempt(
                server = server,
                requestProvider = {
                    activeRequest?.takeIf { activeExpectedState == request.expectedState } ?: request
                },
                ioDispatcher = ioDispatcher,
                hooks = LoopbackAttemptHooks(
                    isCurrentAttempt = { activeServer === server },
                    awaitForeground = { awaitForegroundReady(isForeground, foregroundSettleDelayMillis) },
                    onUpdate = { update -> _uiState.update(update) },
                    onStartKeepAlive = keepAlive.start,
                    onStopKeepAlive = keepAlive.stop,
                ),
            )
        }
    }

    override fun onCleared() {
        keepAlive.stop()
        attemptJob?.cancel()
        attemptJob = null
        activeServer?.close()
        activeServer = null
        _uiState.update { it.copy(manualCode = "") }
        super.onCleared()
    }

    companion object {
        const val UNEXPECTED_ERROR_KEY = "oauth_loopback_unexpected"
        const val BROWSER_LAUNCH_ERROR_KEY = "oauth_browser_launch_failed"
        const val MANUAL_CODE_INVALID_ERROR_KEY = "oauth_manual_code_invalid"
        private const val DEFAULT_FOREGROUND_SETTLE_DELAY_MS = 300L

        fun factory(
            redirectHost: String = "127.0.0.1",
            serverFactory: (expectedState: String) -> LoopbackCallbackServer = { expectedState ->
                LoopbackCallbackServer(
                    expectedState = expectedState,
                    returnUri = oauthCallbackReturnUri(),
                    redirectHost = redirectHost,
                )
            },
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
            foregroundSettleDelayMillis: Long = DEFAULT_FOREGROUND_SETTLE_DELAY_MS,
            keepAlive: LoopbackKeepAlive = LoopbackKeepAlive(),
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    OAuthLoopbackViewModel(
                        serverFactory = serverFactory,
                        ioDispatcher = ioDispatcher,
                        foregroundSettleDelayMillis = foregroundSettleDelayMillis,
                        keepAlive = keepAlive,
                    ) as T
            }
    }
}

private class LoopbackAttemptHooks(
    val isCurrentAttempt: () -> Boolean,
    val awaitForeground: suspend () -> Unit,
    val onUpdate: ((OAuthLoopbackUiState) -> OAuthLoopbackUiState) -> Unit,
    val onStartKeepAlive: () -> Unit = {},
    val onStopKeepAlive: () -> Unit = {},
)

private class VerifyOAuthParams(
    val code: String,
    val redirectUri: String,
    val allowAddAnother: Boolean,
    val exchange: suspend (String, String) -> Result<Unit>,
    val hooks: LoopbackAttemptHooks,
)

private suspend fun runLoopbackAttempt(
    server: LoopbackCallbackServer,
    requestProvider: () -> OAuthLoopbackAttemptRequest,
    ioDispatcher: CoroutineDispatcher,
    hooks: LoopbackAttemptHooks,
) {
    val request = requestProvider()
    val redirectUri = startLoopbackServer(server, ioDispatcher)
    if (!hooks.isCurrentAttempt()) return
    if (redirectUri == null) {
        hooks.onStopKeepAlive()
        hooks.onUpdate {
            it.copy(
                phase = OAuthLoopbackPhase.Failed,
                errorMessageKey = OAuthLoopbackViewModel.UNEXPECTED_ERROR_KEY,
            )
        }
        return
    }
    val authUrl = request.authorizationUrlForRedirect(redirectUri)
    hooks.onStartKeepAlive()
    hooks.onUpdate {
        it.copy(
            phase = OAuthLoopbackPhase.WaitingForBrowser,
            activeAuthUrl = authUrl,
            activeRedirectUri = redirectUri,
            pendingLaunchUrl = authUrl,
            errorMessageKey = null,
        )
    }
    val codeResult = server.awaitCode()
    val code = if (hooks.isCurrentAttempt()) codeResult.getOrNull() else null
    if (code != null) {
        val currentRequest = requestProvider()
        val credential = if (currentRequest.appendStateToCode && !code.contains('#')) {
            "$code#${currentRequest.expectedState}"
        } else {
            code
        }
        verifyOAuthCredential(
            VerifyOAuthParams(
                code = credential,
                redirectUri = redirectUri,
                allowAddAnother = currentRequest.allowAddAnother,
                exchange = { c, r -> requestProvider().onExchangeCredential(c, r) },
                hooks = hooks,
            ),
        )
    } else if (hooks.isCurrentAttempt()) {
        hooks.onStopKeepAlive()
        hooks.onUpdate {
            it.copy(
                phase = OAuthLoopbackPhase.Failed,
                pendingLaunchUrl = null,
                errorMessageKey = codeResult.exceptionOrNull()?.message,
            )
        }
    }
}

private suspend fun verifyOAuthCredential(params: VerifyOAuthParams) {
    params.hooks.onUpdate {
        it.copy(phase = OAuthLoopbackPhase.Verifying, pendingLaunchUrl = null, errorMessageKey = null)
    }
    params.hooks.awaitForeground()
    val exchangeResult = suspendRunCatching { params.exchange(params.code, params.redirectUri) }
        .getOrElse { Result.failure(it) }
    if (!params.hooks.isCurrentAttempt()) return
    params.hooks.onStopKeepAlive()
    params.hooks.onUpdate { current ->
        if (exchangeResult.isSuccess) {
            current.copy(
                phase = OAuthLoopbackPhase.Connected,
                errorMessageKey = null,
                manualCode = "",
                shouldCompleteFlow = !params.allowAddAnother,
            )
        } else {
            current.copy(
                phase = OAuthLoopbackPhase.Failed,
                errorMessageKey = exchangeResult.exceptionOrNull()?.message,
            )
        }
    }
}

private suspend fun startLoopbackServer(
    server: LoopbackCallbackServer,
    ioDispatcher: CoroutineDispatcher,
): String? =
    withContext(ioDispatcher) {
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
