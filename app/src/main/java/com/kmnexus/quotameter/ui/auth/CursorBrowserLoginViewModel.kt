package com.kmnexus.quotameter.ui.auth

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

typealias CursorBrowserPoll = suspend (uuid: String, verifier: String) -> CursorBrowserPollStatus

val LocalCursorBrowserPoll = staticCompositionLocalOf<CursorBrowserPoll?> { null }

sealed interface CursorBrowserPollStatus {
    data object Pending : CursorBrowserPollStatus
    data class Approved(val sessionToken: String) : CursorBrowserPollStatus {
        override fun toString(): String = "Approved(sessionToken=[REDACTED])"
    }
    data object Denied : CursorBrowserPollStatus
    data object MalformedToken : CursorBrowserPollStatus
    data object TransientFailure : CursorBrowserPollStatus
}

enum class CursorBrowserLoginPhase {
    Starting,
    WaitingForBrowser,
    Verifying,
    Connected,
    Failed,
    Cancelled,
}

data class CursorBrowserLoginUiState(
    val phase: CursorBrowserLoginPhase = CursorBrowserLoginPhase.Starting,
    val activeLoginUrl: String? = null,
    val pendingLaunchUrl: String? = null,
    val errorMessageKey: String? = null,
    val shouldCompleteFlow: Boolean = false,
    val useWebViewFallback: Boolean = false,
)

class CursorBrowserLoginRequest(
    val pollOnce: CursorBrowserPoll,
    val onSessionApproved: suspend (sessionToken: String) -> Result<Unit>,
)

class CursorBrowserLoginViewModel(
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    private val pollIntervalMillis: Long = DEFAULT_POLL_INTERVAL_MILLIS,
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_CONSECUTIVE_FAILURES,
    private val foregroundSettleDelayMillis: Long = DEFAULT_FOREGROUND_SETTLE_DELAY_MS,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
    private val uuidGenerator: () -> String = { UUID.randomUUID().toString() },
    private val verifierGenerator: () -> String = ::generatePkceVerifier,
) : ViewModel() {
    private val _uiState = MutableStateFlow(CursorBrowserLoginUiState())
    val uiState: StateFlow<CursorBrowserLoginUiState> = _uiState.asStateFlow()
    private val isForeground = MutableStateFlow(true)
    private var activeAttemptId: Int = 0
    private var activeUuid: String? = null
    private var activeVerifier: String? = null
    private var activeRequest: CursorBrowserLoginRequest? = null
    private var pollJob: Job? = null

    fun setForeground(foreground: Boolean) {
        isForeground.value = foreground
    }

    fun ensureAttemptStarted(request: CursorBrowserLoginRequest) {
        activeRequest = request
        val state = _uiState.value
        if (!state.useWebViewFallback && (activeUuid == null || state.phase == CursorBrowserLoginPhase.Starting)) {
            startAttempt(request)
        }
    }

    fun reopenOrRetry(request: CursorBrowserLoginRequest) {
        activeRequest = request
        val current = _uiState.value
        val loginUrl = current.activeLoginUrl
        val canReopen = current.phase == CursorBrowserLoginPhase.WaitingForBrowser &&
            pollJob?.isActive == true &&
            loginUrl != null
        if (canReopen) {
            _uiState.update { it.copy(pendingLaunchUrl = loginUrl, errorMessageKey = null) }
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

    fun switchToWebViewFallback() {
        cancelAttempt()
        _uiState.update { it.copy(useWebViewFallback = true) }
    }

    fun switchToBrowserLogin(request: CursorBrowserLoginRequest) {
        _uiState.update { it.copy(useWebViewFallback = false) }
        startAttempt(request)
    }

    fun cancelAttempt() {
        activeAttemptId += 1
        pollJob?.cancel()
        pollJob = null
        activeUuid = null
        activeVerifier = null
        _uiState.update {
            it.copy(phase = CursorBrowserLoginPhase.Cancelled, pendingLaunchUrl = null, errorMessageKey = null)
        }
    }

    fun consumeCompletion() {
        _uiState.update { it.copy(shouldCompleteFlow = false) }
    }

    private fun startAttempt(request: CursorBrowserLoginRequest) {
        activeAttemptId += 1
        pollJob?.cancel()
        val attemptId = activeAttemptId
        val uuid = uuidGenerator()
        val verifier = verifierGenerator()
        val loginUrl = buildLoginDeepControlUrl(uuid = uuid, challenge = sha256Base64Url(verifier))
        activeUuid = uuid
        activeVerifier = verifier
        activeRequest = request
        _uiState.update {
            it.copy(
                phase = CursorBrowserLoginPhase.WaitingForBrowser,
                activeLoginUrl = loginUrl,
                pendingLaunchUrl = loginUrl,
                errorMessageKey = null,
                shouldCompleteFlow = false,
            )
        }
        val pollConfig = CursorPollConfig(
            uuid = uuid,
            verifier = verifier,
            timeoutMillis = timeoutMillis,
            pollIntervalMillis = pollIntervalMillis,
            maxConsecutiveFailures = maxConsecutiveFailures,
            currentTimeMillis = currentTimeMillis,
        )
        pollJob = viewModelScope.launch {
            runCursorAttemptFlow(
                config = pollConfig,
                awaitForeground = { awaitCursorForegroundReady(isForeground, foregroundSettleDelayMillis) },
                attemptStillActive = { attemptId == activeAttemptId },
                requestProvider = { activeRequest ?: request },
                onStateUpdate = { update -> if (attemptId == activeAttemptId) _uiState.update(update) },
            )
        }
    }

    override fun onCleared() {
        cancelAttempt()
        super.onCleared()
    }

    companion object {
        const val TIMEOUT_ERROR_KEY = "cursor_login_timeout"
        const val DENIED_ERROR_KEY = "cursor_login_denied"
        const val MALFORMED_TOKEN_ERROR_KEY = "cursor_login_malformed_token"
        const val NETWORK_ERROR_KEY = "error_network"
        const val BROWSER_LAUNCH_ERROR_KEY = "oauth_browser_launch_failed"
        const val UNEXPECTED_ERROR_KEY = "oauth_loopback_unexpected"
        private const val DEFAULT_TIMEOUT_MILLIS = 300_000L
        private const val DEFAULT_POLL_INTERVAL_MILLIS = 2_000L
        private const val DEFAULT_MAX_CONSECUTIVE_FAILURES = 5
        private const val DEFAULT_FOREGROUND_SETTLE_DELAY_MS = 300L

        fun factory(): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    CursorBrowserLoginViewModel() as T
            }
    }
}

private class CursorPollConfig(
    val uuid: String,
    val verifier: String,
    val timeoutMillis: Long,
    val pollIntervalMillis: Long,
    val maxConsecutiveFailures: Int,
    val currentTimeMillis: () -> Long,
)

private suspend fun runCursorAttemptFlow(
    config: CursorPollConfig,
    awaitForeground: suspend () -> Unit,
    attemptStillActive: () -> Boolean,
    requestProvider: () -> CursorBrowserLoginRequest,
    onStateUpdate: ((CursorBrowserLoginUiState) -> CursorBrowserLoginUiState) -> Unit,
) {
    val outcome = awaitCursorPollOutcome(
        config = config,
        attemptStillActive = attemptStillActive,
        poller = { requestProvider().pollOnce },
    )
    if (!attemptStillActive()) return
    val errorKey = cursorPollErrorKey(outcome)
    when {
        outcome is CursorBrowserPollStatus.Approved -> {
            onStateUpdate {
                it.copy(phase = CursorBrowserLoginPhase.Verifying, pendingLaunchUrl = null, errorMessageKey = null)
            }
            awaitForeground()
            val result = suspendRunCatching { requestProvider().onSessionApproved(outcome.sessionToken) }
                .getOrElse { Result.failure(it) }
            onStateUpdate { state -> applyApprovedResult(state, result) }
        }
        errorKey != null -> onStateUpdate {
            it.copy(phase = CursorBrowserLoginPhase.Failed, pendingLaunchUrl = null, errorMessageKey = errorKey)
        }
    }
}

private fun applyApprovedResult(
    state: CursorBrowserLoginUiState,
    result: Result<Unit>,
): CursorBrowserLoginUiState =
    if (result.isSuccess) {
        state.copy(
            phase = CursorBrowserLoginPhase.Connected,
            errorMessageKey = null,
            shouldCompleteFlow = true,
        )
    } else {
        state.copy(
            phase = CursorBrowserLoginPhase.Failed,
            pendingLaunchUrl = null,
            errorMessageKey = result.exceptionOrNull()?.message ?: CursorBrowserLoginViewModel.UNEXPECTED_ERROR_KEY,
        )
    }

private fun cursorPollErrorKey(outcome: CursorBrowserPollStatus?): String? =
    when (outcome) {
        CursorBrowserPollStatus.Denied -> CursorBrowserLoginViewModel.DENIED_ERROR_KEY
        CursorBrowserPollStatus.MalformedToken -> CursorBrowserLoginViewModel.MALFORMED_TOKEN_ERROR_KEY
        CursorBrowserPollStatus.TransientFailure -> CursorBrowserLoginViewModel.NETWORK_ERROR_KEY
        CursorBrowserPollStatus.Pending -> CursorBrowserLoginViewModel.TIMEOUT_ERROR_KEY
        is CursorBrowserPollStatus.Approved,
        null,
        -> null
    }

private suspend fun awaitCursorForegroundReady(
    isForeground: MutableStateFlow<Boolean>,
    settleDelayMillis: Long,
) {
    if (!isForeground.value) {
        isForeground.first { it }
        if (settleDelayMillis > 0L) delay(settleDelayMillis)
    }
}

private suspend fun awaitCursorPollOutcome(
    config: CursorPollConfig,
    attemptStillActive: () -> Boolean,
    poller: () -> CursorBrowserPoll,
): CursorBrowserPollStatus? {
    val startMs = config.currentTimeMillis()
    var consecutiveFailures = 0
    var terminal: CursorBrowserPollStatus? = null
    while (attemptStillActive() && terminal == null) {
        if (config.currentTimeMillis() - startMs >= config.timeoutMillis) {
            terminal = CursorBrowserPollStatus.Pending
        } else {
            if (config.pollIntervalMillis > 0L) delay(config.pollIntervalMillis)
            val status = suspendRunCatching { poller()(config.uuid, config.verifier) }
                .getOrElse { CursorBrowserPollStatus.TransientFailure }
            consecutiveFailures = if (status == CursorBrowserPollStatus.Pending) 0 else consecutiveFailures + 1
            val reachedLimit = status == CursorBrowserPollStatus.TransientFailure &&
                consecutiveFailures >= config.maxConsecutiveFailures
            if (reachedLimit || (status != CursorBrowserPollStatus.Pending &&
                    status != CursorBrowserPollStatus.TransientFailure)
            ) {
                terminal = status
            }
        }
    }
    return terminal
}

private const val VERIFIER_BYTES = 32
private const val LOGIN_ENDPOINT = "https://cursor.com/loginDeepControl"
private val secureRandom = SecureRandom()

private fun generatePkceVerifier(): String {
    val bytes = ByteArray(VERIFIER_BYTES)
    secureRandom.nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

private fun sha256Base64Url(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

private fun buildLoginDeepControlUrl(uuid: String, challenge: String): String {
    val encodedChallenge = URLEncoder.encode(challenge, Charsets.UTF_8.name())
    val encodedUuid = URLEncoder.encode(uuid, Charsets.UTF_8.name())
    return "$LOGIN_ENDPOINT?challenge=$encodedChallenge&uuid=$encodedUuid&mode=login&redirectTarget=cli"
}
