package com.kmnexus.quotameter.ui.auth

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginResult
import com.kmnexus.quotameter.domain.auth.NoopDeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class DeviceCodeLoginUiStatus {
    Idle,
    RequestingDeviceCode,
    AwaitingUserAuthorization,
    PollingAuthorization,
    ExchangingToken,
    ValidatingUsage,
    ValidationFailed,
    Saved,
    AccountMismatchDecision,
    Expired,
    Cancelled,
    Failed,
}

data class DeviceCodeLoginUiState(
    val status: DeviceCodeLoginUiStatus,
    val attemptId: String?,
    val userCode: String?,
    val expiresAt: Instant?,
    val pollIntervalSeconds: Int?,
    val verificationUri: String?,
    val connectedAccount: ProviderAccount?,
    @get:StringRes val errorMessageResId: Int?,
    val shouldNavigateHomeAfterSave: Boolean,
) {
    override fun toString(): String =
        "DeviceCodeLoginUiState(status=$status, attemptId=$attemptId, " +
            "userCode=${if (userCode == null) "null" else "[REDACTED]"}, " +
            "expiresAt=$expiresAt, pollIntervalSeconds=$pollIntervalSeconds, " +
            "verificationUri=$verificationUri, connectedAccount=$connectedAccount, " +
            "errorMessageResId=$errorMessageResId, " +
            "shouldNavigateHomeAfterSave=$shouldNavigateHomeAfterSave)"

    companion object {
        val Empty = DeviceCodeLoginUiState(
            status = DeviceCodeLoginUiStatus.Idle,
            attemptId = null,
            userCode = null,
            expiresAt = null,
            pollIntervalSeconds = null,
            verificationUri = null,
            connectedAccount = null,
            errorMessageResId = null,
            shouldNavigateHomeAfterSave = false,
        )
    }
}

class DeviceCodeLoginViewModel(
    private val controller: DeviceCodeLoginController,
    private val notifier: DeviceCodeLoginNotifier = NoopDeviceCodeLoginNotifier,
) : ViewModel() {
    private val _uiState = MutableStateFlow(DeviceCodeLoginUiState.Empty)
    val uiState: StateFlow<DeviceCodeLoginUiState> = _uiState.asStateFlow()

    private var appliedEntryMode: AddAccountEntryMode? = null
    private var actionJob: Job? = null
    private var actionGeneration: Long = 0L
    private var pollJob: Job? = null

    fun applyEntryMode(entryMode: AddAccountEntryMode) {
        if (entryMode is AddAccountEntryMode.ProviderSelection || appliedEntryMode == entryMode) {
            return
        }
        appliedEntryMode = entryMode
        when (entryMode) {
            is AddAccountEntryMode.ProviderSelection -> Unit
            is AddAccountEntryMode.LoginToCodex -> startDeviceCodeLogin()
            is AddAccountEntryMode.CodexRelogin ->
                startDeviceCodeRelogin(entryMode.expectedProviderAccountId, entryMode.reloginAccountId)
            is AddAccountEntryMode.ApiKeyInput -> Unit
            is AddAccountEntryMode.WebViewCookieAuth -> Unit
            is AddAccountEntryMode.WebViewOAuthPkce -> Unit
            is AddAccountEntryMode.DeviceCodeLogin ->
                startDeviceCodeRelogin(entryMode.expectedProviderAccountId, entryMode.reloginAccountId)
        }
    }

    fun startDeviceCodeLogin() {
        if (actionJob?.isActive == true && _uiState.value.status == DeviceCodeLoginUiStatus.RequestingDeviceCode) {
            return
        }
        launchAction(
            immediateState = DeviceCodeLoginUiState.Empty.copy(status = DeviceCodeLoginUiStatus.RequestingDeviceCode),
            onFailure = { DeviceCodeLoginResult.Failed(null, "error_unknown") },
        ) {
            controller.startLogin()
        }
    }

    fun startDeviceCodeRelogin(
        expectedProviderAccountId: String?,
        reloginAccountId: LocalAccountId? = null,
    ) {
        launchAction(
            immediateState = DeviceCodeLoginUiState.Empty.copy(status = DeviceCodeLoginUiStatus.RequestingDeviceCode),
            onFailure = { DeviceCodeLoginResult.Failed(null, "error_unknown") },
        ) {
            if (expectedProviderAccountId.isNullOrBlank()) {
                controller.startLogin()
            } else {
                controller.startRelogin(expectedProviderAccountId, reloginAccountId?.value)
            }
        }
    }

    fun confirmAddAccountFromMismatch() {
        val currentAttemptId = _uiState.value.attemptId
        launchAction(onFailure = { DeviceCodeLoginResult.Failed(currentAttemptId, "error_unknown") }) {
            controller.confirmAddAccountFromMismatch()
        }
    }

    fun retryValidation() {
        val currentAttemptId = _uiState.value.attemptId
        launchAction(onFailure = { DeviceCodeLoginResult.Failed(currentAttemptId, "error_unknown") }) {
            controller.retryValidation()
        }
    }

    fun cancelLogin() {
        val currentAttemptId = _uiState.value.attemptId.orEmpty()
        launchAction(onFailure = { DeviceCodeLoginResult.Cancelled(currentAttemptId) }) {
            controller.cancelLatest()
        }
    }

    private fun launchAction(
        immediateState: DeviceCodeLoginUiState? = null,
        onFailure: () -> DeviceCodeLoginResult,
        block: suspend () -> DeviceCodeLoginResult,
    ) {
        pollJob?.cancel()
        pollJob = null
        actionJob?.cancel()
        val generation = ++actionGeneration
        if (immediateState != null) {
            _uiState.value = immediateState
        }
        actionJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = suspendRunCatching { block() }.getOrElse { onFailure() }
            if (generation == actionGeneration) {
                applyResult(result)
            }
        }
    }

    private fun schedulePoll(result: DeviceCodeLoginResult.AwaitingUserAuthorization) {
        val generation = actionGeneration
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            var nextPoll = result
            while (true) {
                delay(nextPoll.pollIntervalSeconds.coerceAtLeast(1) * 1_000L)
                if (generation != actionGeneration || _uiState.value.attemptId != nextPoll.attemptId) {
                    return@launch
                }
                applyResult(
                    DeviceCodeLoginResult.PollingAuthorization(
                        attemptId = nextPoll.attemptId,
                        userCode = nextPoll.userCode,
                        verificationUri = nextPoll.verificationUri,
                        pollIntervalSeconds = nextPoll.pollIntervalSeconds,
                        expiresAt = nextPoll.expiresAt,
                    ),
                )
                val pollResult = suspendRunCatching { controller.pollLatest() }
                    .getOrElse { DeviceCodeLoginResult.Failed(nextPoll.attemptId, "error_unknown") }
                if (generation != actionGeneration || _uiState.value.attemptId != nextPoll.attemptId) {
                    return@launch
                }
                if (pollResult is DeviceCodeLoginResult.AwaitingUserAuthorization) {
                    _uiState.value = _uiState.value.copy(
                        status = DeviceCodeLoginUiStatus.AwaitingUserAuthorization,
                        attemptId = pollResult.attemptId,
                        userCode = pollResult.userCode,
                        expiresAt = pollResult.expiresAt,
                        pollIntervalSeconds = pollResult.pollIntervalSeconds,
                        verificationUri = pollResult.verificationUri,
                        errorMessageResId = null,
                    )
                    nextPoll = pollResult
                } else {
                    applyResult(pollResult)
                    return@launch
                }
            }
        }
    }

    private fun applyResult(result: DeviceCodeLoginResult) {
        when (result) {
            DeviceCodeLoginResult.Idle -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = DeviceCodeLoginUiState.Empty
            }
            is DeviceCodeLoginResult.RequestingDeviceCode -> {
                _uiState.value = DeviceCodeLoginUiState.Empty.copy(
                    status = DeviceCodeLoginUiStatus.RequestingDeviceCode,
                    attemptId = result.attemptId,
                )
            }
            is DeviceCodeLoginResult.AwaitingUserAuthorization -> {
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.AwaitingUserAuthorization,
                    attemptId = result.attemptId,
                    userCode = result.userCode,
                    expiresAt = result.expiresAt,
                    pollIntervalSeconds = result.pollIntervalSeconds,
                    verificationUri = result.verificationUri,
                    connectedAccount = null,
                    errorMessageResId = null,
                    shouldNavigateHomeAfterSave = false,
                )
                notifier.waitingForAuthorization(
                    attemptId = result.attemptId,
                    userCode = result.userCode,
                    verificationUri = result.verificationUri,
                    expiresAt = result.expiresAt,
                )
                schedulePoll(result)
            }
            is DeviceCodeLoginResult.PollingAuthorization -> {
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.PollingAuthorization,
                    attemptId = result.attemptId,
                    userCode = result.userCode,
                    expiresAt = result.expiresAt,
                    pollIntervalSeconds = result.pollIntervalSeconds,
                    verificationUri = result.verificationUri,
                    errorMessageResId = null,
                )
            }
            is DeviceCodeLoginResult.ExchangingToken -> {
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.ExchangingToken,
                    attemptId = result.attemptId,
                    errorMessageResId = null,
                )
            }
            is DeviceCodeLoginResult.ValidatingUsage -> {
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.ValidatingUsage,
                    attemptId = result.attemptId,
                    errorMessageResId = null,
                )
            }
            is DeviceCodeLoginResult.ValidationFailed -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.ValidationFailed,
                    attemptId = result.attemptId,
                    errorMessageResId = result.safeMessageKey.toDeviceCodeLoginErrorResId(),
                )
                notifier.validationFailed(result.safeMessageKey)
            }
            is DeviceCodeLoginResult.Saved -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.Saved,
                    attemptId = result.attemptId,
                    userCode = null,
                    verificationUri = null,
                    connectedAccount = result.account,
                    errorMessageResId = null,
                    shouldNavigateHomeAfterSave = true,
                )
                notifier.connected(result.account.displayName)
            }
            is DeviceCodeLoginResult.AccountMismatchDecision -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.AccountMismatchDecision,
                    attemptId = result.attemptId,
                    errorMessageResId = result.safeMessageKey.toDeviceCodeLoginErrorResId(),
                )
                notifier.failed(result.safeMessageKey)
            }
            is DeviceCodeLoginResult.Expired -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.Expired,
                    attemptId = result.attemptId,
                    userCode = null,
                    verificationUri = null,
                    errorMessageResId = null,
                )
                notifier.expired()
            }
            is DeviceCodeLoginResult.Cancelled -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.Cancelled,
                    attemptId = result.attemptId,
                    userCode = null,
                    expiresAt = null,
                    pollIntervalSeconds = null,
                    verificationUri = null,
                    errorMessageResId = null,
                )
                notifier.cancelled()
            }
            is DeviceCodeLoginResult.Failed -> {
                pollJob?.cancel()
                pollJob = null
                _uiState.value = _uiState.value.copy(
                    status = DeviceCodeLoginUiStatus.Failed,
                    attemptId = result.attemptId ?: _uiState.value.attemptId,
                    userCode = null,
                    verificationUri = null,
                    errorMessageResId = result.safeMessageKey.toDeviceCodeLoginErrorResId(),
                )
                notifier.failed(result.safeMessageKey)
            }
        }
    }

    override fun onCleared() {
        val shouldCancelActive = _uiState.value.status !in TERMINAL_OR_IDLE_STATUSES
        actionGeneration += 1
        actionJob?.cancel()
        pollJob?.cancel()
        if (shouldCancelActive) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                suspendRunCatching { controller.cancelLatest() }
                notifier.cancelled()
            }
        }
        super.onCleared()
    }

    companion object {
        private val TERMINAL_OR_IDLE_STATUSES = setOf(
            DeviceCodeLoginUiStatus.Idle,
            DeviceCodeLoginUiStatus.Saved,
            DeviceCodeLoginUiStatus.Expired,
            DeviceCodeLoginUiStatus.Cancelled,
            DeviceCodeLoginUiStatus.Failed,
        )
        fun factory(
            controller: DeviceCodeLoginController,
            notifier: DeviceCodeLoginNotifier = NoopDeviceCodeLoginNotifier,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DeviceCodeLoginViewModel(
                        controller = controller,
                        notifier = notifier,
                    ) as T
            }
    }
}

@StringRes
internal fun String.toDeviceCodeLoginErrorResId(): Int =
    when (this) {
        "error_network" -> R.string.error_network
        "error_login_blocked" -> R.string.error_login_blocked
        "error_auth_required" -> R.string.error_auth_required
        "error_session_persistence" -> R.string.error_session_persistence
        "error_login_not_wired" -> R.string.error_login_not_wired
        "error_grok_access_denied" -> R.string.error_grok_access_denied
        "error_codex_access_denied" -> R.string.error_codex_access_denied
        "error_codex_device_login_disabled" -> R.string.error_codex_device_login_disabled
        "error_device_code_account_mismatch" -> R.string.add_account_device_code_account_mismatch
        else -> R.string.error_unknown
    }
