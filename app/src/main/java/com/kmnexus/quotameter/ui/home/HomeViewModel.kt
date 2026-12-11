package com.kmnexus.quotameter.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.account.DefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.account.NoopAccountListUseCase
import com.kmnexus.quotameter.domain.account.NoopDefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferences
import com.kmnexus.quotameter.domain.currency.ExchangeRates
import com.kmnexus.quotameter.domain.currency.withConvertedBalance
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferences
import com.kmnexus.quotameter.domain.home.NoopHomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStatus
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.providerPlanDisplayName
import java.time.Instant
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

fun interface HomeCurrentQuotaStateLoader {
    suspend fun loadCurrentState(): CurrentQuotaState
}

fun interface HomeRefreshUseCase {
    suspend fun refreshCurrentState(): CurrentQuotaState
}

data class HomeTrendQuery(
    val windowId: String,
    val displayKind: QuotaWindowDisplayKind,
    val useModelBucketSum: Boolean,
)

fun interface HomeTrendHistoryLoader {
    suspend fun loadTrend(accountId: LocalAccountId?, query: HomeTrendQuery): List<HomeTrendPointUi>
}

private object NoopHomeCurrentQuotaStateLoader : HomeCurrentQuotaStateLoader {
    override suspend fun loadCurrentState(): CurrentQuotaState =
        com.kmnexus.quotameter.domain.quota.CurrentQuotaStateFactory().create(
            account = null,
            latestSnapshot = null,
            latestAttempt = null,
            now = Instant.EPOCH,
        )
}

private object NoopHomeRefreshUseCase : HomeRefreshUseCase {
    override suspend fun refreshCurrentState(): CurrentQuotaState =
        NoopHomeCurrentQuotaStateLoader.loadCurrentState()
}

private object NoopHomeTrendHistoryLoader : HomeTrendHistoryLoader {
    override suspend fun loadTrend(
        accountId: LocalAccountId?,
        query: HomeTrendQuery,
    ): List<HomeTrendPointUi> = emptyList()
}

private object DefaultHomeNotificationPreferenceReader : NotificationPreferenceReader {
    override suspend fun notificationPreferences(): NotificationPreferences = NotificationPreferences()
}

private object DefaultHomeCurrencyPreferenceReader : CurrencyPreferenceReader {
    override suspend fun currencyPreferences(): CurrencyPreferences = CurrencyPreferences()
}

private object DefaultHomeExchangeRateReader : ExchangeRateReader {
    override suspend fun currentRates(): ExchangeRates? = null
}

class HomeViewModel(
    private val currentQuotaStateLoader: HomeCurrentQuotaStateLoader = NoopHomeCurrentQuotaStateLoader,
    private val refreshUseCase: HomeRefreshUseCase = NoopHomeRefreshUseCase,
    private val trendHistoryLoader: HomeTrendHistoryLoader = NoopHomeTrendHistoryLoader,
    private val notificationPreferenceReader: NotificationPreferenceReader = DefaultHomeNotificationPreferenceReader,
    private val currencyPreferenceReader: CurrencyPreferenceReader = DefaultHomeCurrencyPreferenceReader,
    private val exchangeRateReader: ExchangeRateReader = DefaultHomeExchangeRateReader,
    private val accountListUseCase: AccountListUseCase = NoopAccountListUseCase,
    private val defaultAccountSelectUseCase: DefaultAccountSelectUseCase = NoopDefaultAccountSelectUseCase,
    private val displayPreferenceStore: HomeDisplayPreferenceStore = NoopHomeDisplayPreferenceStore,
    private val providerQuotaStatesLoader: HomeProviderQuotaStatesLoader = NoopHomeProviderQuotaStatesLoader,
    private val providerRefreshUseCase: HomeProviderRefreshUseCase = NoopHomeProviderRefreshUseCase,
) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState.loading())
    private var currentTrendAccountId: LocalAccountId? = null
    private var currentTrendQuery: HomeTrendQuery? = null
    private var notificationPreferences = NotificationPreferences()
    private var currencyPreferences: CurrencyPreferences = CurrencyPreferences()
    private var exchangeRates: ExchangeRates? = null
    private var displayPreferences = HomeDisplayPreferences()
    private val trendPointsByAccount = mutableMapOf<LocalAccountId?, List<HomeTrendPointUi>>()
    private var currentStateLoadJob: Job? = null
    private var trendLoadJob: Job? = null
    private var accountListLoadJob: Job? = null
    private var selectAccountJob: Job? = null
    private var providerLoadJob: Job? = null
    private var displayModeMutationJob: Job? = null
    private var refreshJob: Job? = null
    private var accountSelectionGeneration: Long = 0L
    private var displayPreferencesGeneration: Long = 0L
    private var refreshGeneration: Long = 0L
    private var manualRefreshSuccessCount = 0
    private var hasLoadedPersistedState = false

    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    fun updateCurrentQuotaState(state: CurrentQuotaState, isRefreshing: Boolean = false) {
        currentTrendAccountId = state.account?.localAccountId
        currentTrendQuery = state.trendWindow()?.toTrendQuery()
        clearTrendCacheFor(currentTrendAccountId)
        _uiState.value = mapToUiState(state = state, isRefreshing = isRefreshing)
        if (state.account != null && currentTrendQuery != null) {
            loadTrend()
        }
    }

    fun loadCurrentState() {
        if (currentStateLoadJob?.isActive == true) {
            return
        }
        currentStateLoadJob = viewModelScope.launch {
            val prefGeneration = displayPreferencesGeneration
            loadNotificationPreferences()
            loadDisplayPreferencesIfUnchanged(prefGeneration)
            val loadedChoices = loadAccountChoicesOrNull()
            if (loadedChoices != null) {
                applyAccountChoices(loadedChoices)
            }
            val persistedState = loadPersistedCurrentStateOrNull()
            val activeRefresh = refreshJob?.isActive == true
            if (persistedState != null) {
                hasLoadedPersistedState = true
                updateCurrentQuotaState(state = persistedState, isRefreshing = activeRefresh)
                if (
                    persistedState.status != CurrentQuotaStatus.Unauthenticated &&
                    displayPreferences.displayMode == HomeDisplayMode.ProviderAccounts
                ) {
                    val targetProviderId = resolveActiveProviderId(persistedState.account?.providerId)
                    if (targetProviderId != null) {
                        loadProviderOverview(targetProviderId)
                    } else {
                        _uiState.value = _uiState.value.copy(
                            selectedProviderId = null,
                            providerOverview = null,
                        )
                    }
                }
            } else {
                _uiState.value = _uiState.value.copy(isRefreshing = activeRefresh)
            }
        }
    }

    fun selectDisplayMode(mode: HomeDisplayMode) {
        if (displayPreferences.displayMode == mode && _uiState.value.displayMode == mode) return
        displayPreferencesGeneration += 1
        val generation = displayPreferencesGeneration
        cancelActiveRefresh()
        providerLoadJob?.cancel()
        val resolvedProviderId = resolveActiveProviderId(_uiState.value.account?.providerId)
        val updatedPreferences = HomeDisplayPreferences(
            displayMode = mode,
            selectedProviderId = resolvedProviderId,
        )
        displayPreferences = updatedPreferences
        val existingOverview = _uiState.value.providerOverview?.takeIf { it.providerId == resolvedProviderId }
        _uiState.value = _uiState.value.copy(
            displayMode = mode,
            selectedProviderId = resolvedProviderId,
            providerOverview = if (mode == HomeDisplayMode.ProviderAccounts) existingOverview else null,
            isRefreshing = false,
        )
        val previousJob = displayModeMutationJob
        previousJob?.cancel()
        displayModeMutationJob = viewModelScope.launch {
            previousJob?.join()
            if (displayPreferencesGeneration != generation) return@launch
            suspendRunCatching {
                displayPreferenceStore.updateHomeDisplayPreferences(updatedPreferences)
            }
            if (displayPreferencesGeneration != generation) return@launch
            if (mode == HomeDisplayMode.ProviderAccounts) {
                if (resolvedProviderId != null) {
                    loadProviderOverview(resolvedProviderId)
                }
            } else if (hasLoadedPersistedState) {
                loadCurrentState()
            }
        }
    }

    fun selectProvider(providerId: ProviderId) {
        val currentState = _uiState.value
        val alreadyShowingProvider =
            displayPreferences.displayMode == HomeDisplayMode.ProviderAccounts &&
                currentState.selectedProviderId == providerId &&
                currentState.providerOverview?.providerId == providerId
        if (alreadyShowingProvider) return
        displayPreferencesGeneration += 1
        val generation = displayPreferencesGeneration
        cancelActiveRefresh()
        providerLoadJob?.cancel()
        val updatedPreferences = HomeDisplayPreferences(
            displayMode = HomeDisplayMode.ProviderAccounts,
            selectedProviderId = providerId,
        )
        displayPreferences = updatedPreferences
        _uiState.value = _uiState.value.copy(
            displayMode = HomeDisplayMode.ProviderAccounts,
            selectedProviderId = providerId,
            providerOverview = _uiState.value.providerOverview?.takeIf { it.providerId == providerId },
            isRefreshing = false,
        )
        val previousJob = displayModeMutationJob
        previousJob?.cancel()
        displayModeMutationJob = viewModelScope.launch {
            previousJob?.join()
            if (displayPreferencesGeneration != generation) return@launch
            suspendRunCatching {
                displayPreferenceStore.updateHomeDisplayPreferences(updatedPreferences)
            }
            if (displayPreferencesGeneration != generation) return@launch
            loadProviderOverview(providerId)
        }
    }

    fun selectAccount(providerId: ProviderId, localAccountId: LocalAccountId) {
        val previousJob = selectAccountJob
        previousJob?.cancel()
        selectAccountJob = viewModelScope.launch {
            previousJob?.join()
            val saved = suspendRunCatching {
                defaultAccountSelectUseCase.persistDefaultAccountSelection(providerId, localAccountId)
            }.getOrDefault(false)
            if (!saved) {
                return@launch
            }
            accountSelectionGeneration += 1
            cancelActiveRefresh()
            currentStateLoadJob?.join()
            loadCurrentState()
            val refreshed = suspendRunCatching {
                defaultAccountSelectUseCase.refreshSelectedAccount(providerId, localAccountId)
            }.isSuccess
            if (!refreshed) {
                return@launch
            }
            currentStateLoadJob?.join()
            loadCurrentState()
        }
    }

    private suspend fun loadAccountChoicesOrNull(): List<HomeAccountChoiceUi>? =
        suspendRunCatching {
            accountListUseCase.loadAccounts().accounts
                .filterNot { it.status == AccountStatus.Deleted }
                .map { account ->
                    HomeAccountChoiceUi(
                        localAccountId = account.localAccountId,
                        providerId = account.providerId,
                        displayName = account.displayName,
                        avatarInitial = account.avatarInitial,
                        avatarColorKey = account.avatarColorKey,
                        providerIconResId = ProviderRegistry.iconFor(account.providerId),
                    )
                }
        }.getOrNull()

    private fun applyAccountChoices(choices: List<HomeAccountChoiceUi>): ProviderId? {
        val providerChoices = buildProviderChoices(choices)
        val resolvedProviderId = resolveSelectedProviderId(
            storedProviderId = displayPreferences.selectedProviderId,
            fallbackProviderId = _uiState.value.account?.providerId,
            providerChoices = providerChoices,
        )
        _uiState.value = _uiState.value.copy(
            accountChoices = choices,
            providerChoices = providerChoices,
            selectedProviderId = resolvedProviderId,
        )
        return resolvedProviderId
    }

    private fun refreshAccountChoices() {
        if (accountListLoadJob?.isActive == true) return
        accountListLoadJob = viewModelScope.launch {
            val choices = loadAccountChoicesOrNull() ?: return@launch
            val resolvedProviderId = applyAccountChoices(choices)
            val shouldReloadProvider =
                displayPreferences.displayMode == HomeDisplayMode.ProviderAccounts &&
                    _uiState.value.contentStatus != HomeContentStatus.Unauthenticated &&
                    resolvedProviderId != null &&
                    _uiState.value.providerOverview?.providerId != resolvedProviderId
            if (shouldReloadProvider) {
                loadProviderOverview(resolvedProviderId)
            }
        }
    }

    private fun cancelActiveRefresh() {
        refreshGeneration += 1
        refreshJob?.cancel()
    }

    fun refreshNow() {
        if (displayPreferences.displayMode == HomeDisplayMode.ProviderAccounts) {
            refreshProviderNow()
        } else {
            refreshSingleAccountNow()
        }
    }

    private fun refreshSingleAccountNow() {
        if (refreshJob?.isActive == true) return
        val generation = accountSelectionGeneration
        val prefGeneration = displayPreferencesGeneration
        val currentRefreshGeneration = ++refreshGeneration
        val expectedAccountId = currentTrendAccountId
        _uiState.value = _uiState.value.copy(isRefreshing = true)
        refreshJob = viewModelScope.launch {
            var applied = false
            try {
                val refreshedState = suspendRunCatching {
                    refreshUseCase.refreshCurrentState()
                }.getOrNull()
                if (refreshedState != null) {
                    loadNotificationPreferences()
                }
                val isCurrentSelection = accountSelectionGeneration == generation &&
                    displayPreferencesGeneration == prefGeneration &&
                    displayPreferences.displayMode == HomeDisplayMode.SingleAccount &&
                    currentTrendAccountId == expectedAccountId &&
                    (
                        expectedAccountId == null ||
                            refreshedState?.account == null ||
                            refreshedState.account.localAccountId == expectedAccountId
                        )
                if (refreshedState != null && isCurrentSelection) {
                    if (refreshedState.status.isRefreshSweepSuccess()) {
                        manualRefreshSuccessCount += 1
                    }
                    updateCurrentQuotaState(refreshedState)
                    applied = true
                }
            } finally {
                if (!applied && refreshGeneration == currentRefreshGeneration) {
                    _uiState.value = _uiState.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private fun refreshProviderNow() {
        if (refreshJob?.isActive == true) return
        val targetProviderId = resolveActiveProviderId(_uiState.value.account?.providerId) ?: return
        val prefGeneration = displayPreferencesGeneration
        val currentRefreshGeneration = ++refreshGeneration
        _uiState.value = _uiState.value.copy(isRefreshing = true)
        refreshJob = viewModelScope.launch {
            var applied = false
            try {
                val refreshedStates = suspendRunCatching {
                    providerRefreshUseCase.refreshProviderStates(targetProviderId)
                }.getOrNull()
                if (refreshedStates != null) {
                    loadNotificationPreferences()
                }
                val isStillActive = displayPreferencesGeneration == prefGeneration &&
                    displayPreferences.displayMode == HomeDisplayMode.ProviderAccounts &&
                    resolveActiveProviderId(_uiState.value.account?.providerId) == targetProviderId
                if (refreshedStates != null && isStillActive) {
                    if (refreshedStates.any { it.status.isRefreshSweepSuccess() }) {
                        manualRefreshSuccessCount += 1
                    }
                    val overview = mapProviderOverview(
                        providerId = targetProviderId,
                        states = refreshedStates,
                        defaultAccountId = _uiState.value.account?.localAccountId,
                        isRefreshing = false,
                        preferences = currentMappingPreferences(),
                    )
                    _uiState.value = _uiState.value.copy(
                        selectedProviderId = targetProviderId,
                        providerOverview = overview,
                        isRefreshing = false,
                        manualRefreshSuccessCount = manualRefreshSuccessCount,
                    )
                    refreshAccountChoices()
                    applied = true
                }
            } finally {
                if (!applied && refreshGeneration == currentRefreshGeneration) {
                    _uiState.value = _uiState.value.copy(isRefreshing = false)
                }
            }
        }
    }

    private fun loadProviderOverview(providerId: ProviderId) {
        val prefGeneration = displayPreferencesGeneration
        providerLoadJob?.cancel()
        providerLoadJob = viewModelScope.launch {
            val states = suspendRunCatching {
                providerQuotaStatesLoader.loadProviderStates(providerId)
            }.getOrNull()
            val isStillActive = displayPreferencesGeneration == prefGeneration &&
                displayPreferences.displayMode == HomeDisplayMode.ProviderAccounts
            if (!isStillActive) return@launch
            if (states == null) {
                if (_uiState.value.providerOverview?.providerId != providerId) {
                    val fallbackOverview = mapProviderOverview(
                        providerId = providerId,
                        states = emptyList(),
                        defaultAccountId = _uiState.value.account?.localAccountId,
                        isRefreshing = false,
                        preferences = currentMappingPreferences(),
                    )
                    _uiState.value = _uiState.value.copy(
                        selectedProviderId = providerId,
                        providerOverview = fallbackOverview,
                    )
                }
                return@launch
            }
            val overview = mapProviderOverview(
                providerId = providerId,
                states = states,
                defaultAccountId = _uiState.value.account?.localAccountId,
                isRefreshing = _uiState.value.isRefreshing,
                preferences = currentMappingPreferences(),
            )
            _uiState.value = _uiState.value.copy(
                selectedProviderId = providerId,
                providerOverview = overview,
            )
        }
    }

    private suspend fun loadDisplayPreferencesIfUnchanged(expectedGeneration: Long) {
        val loaded = suspendRunCatching {
            displayPreferenceStore.homeDisplayPreferences()
        }.getOrNull() ?: return
        if (displayPreferencesGeneration == expectedGeneration) {
            displayPreferences = loaded
        }
    }

    private suspend fun loadNotificationPreferences() {
        suspendRunCatching {
            notificationPreferenceReader.notificationPreferences()
        }.onSuccess { preferences ->
            notificationPreferences = preferences
        }
        suspendRunCatching {
            currencyPreferenceReader.currencyPreferences()
        }.onSuccess { preferences ->
            currencyPreferences = preferences
        }
        suspendRunCatching {
            exchangeRateReader.currentRates()
        }.onSuccess { rates ->
            exchangeRates = rates
        }
    }

    internal suspend fun loadPreferencesForTest() {
        notificationPreferences = notificationPreferenceReader.notificationPreferences()
        currencyPreferences = currencyPreferenceReader.currencyPreferences()
        exchangeRates = exchangeRateReader.currentRates()
    }

    private suspend fun loadPersistedCurrentStateOrNull(): CurrentQuotaState? =
        suspendRunCatching {
            currentQuotaStateLoader.loadCurrentState()
        }.getOrNull()

    private fun resolveActiveProviderId(fallbackProviderId: ProviderId?): ProviderId? =
        resolveSelectedProviderId(
            storedProviderId = displayPreferences.selectedProviderId,
            fallbackProviderId = fallbackProviderId,
            providerChoices = _uiState.value.providerChoices,
        )

    private fun currentMappingPreferences(): HomeMappingPreferences =
        HomeMappingPreferences(
            notificationPreferences = notificationPreferences,
            currencyPreferences = currencyPreferences,
            exchangeRates = exchangeRates,
        )

    fun mapToUiState(
        state: CurrentQuotaState,
        isRefreshing: Boolean = false,
    ): HomeUiState {
        val current = _uiState.value
        val activeDisplayMode = displayPreferences.displayMode
        if (state.status == CurrentQuotaStatus.Unauthenticated) {
            return HomeUiState.unauthenticated(isRefreshing = isRefreshing).copy(
                accountChoices = current.accountChoices,
                displayMode = activeDisplayMode,
                providerChoices = current.providerChoices,
                selectedProviderId = null,
                providerOverview = null,
            )
        }

        val contentStatus = state.status.toHomeContentStatus()
        val statusTitleResId = contentStatus.toStatusTitleResId()
        val statusDescriptionResId = contentStatus.toStatusDescriptionResId()
        val quotaCards = state.allWindows()
            .filterNot { it.availability == QuotaWindowAvailability.Missing }
            .map { it.withConvertedBalance(currencyPreferences.targetCurrency, exchangeRates) }
            .map { window -> window.toHomeQuotaCard(notificationPreferences) }
        val effectiveRefreshing = isRefreshing || state.status == CurrentQuotaStatus.Loading
        val resolvedProviderId = resolveSelectedProviderId(
            storedProviderId = displayPreferences.selectedProviderId,
            fallbackProviderId = state.account?.providerId,
            providerChoices = current.providerChoices,
        )

        return HomeUiState(
            contentStatus = contentStatus,
            statusTitleResId = statusTitleResId,
            statusDescriptionResId = statusDescriptionResId,
            errorMessageResId = state.error?.safeMessageKey?.toHomeErrorMessageResId(),
            account = state.account?.let {
                HomeAccountUi(
                    localAccountId = it.localAccountId,
                    providerId = it.providerId,
                    displayName = it.displayName,
                    avatarInitial = it.avatarInitial,
                    avatarColorKey = it.avatarColorKey,
                    planType = providerPlanDisplayName(it.providerId, state.snapshot?.planType),
                    credits = state.snapshot?.credits.toHomeCreditsUi(),
                    providerIconResId = ProviderRegistry.iconFor(it.providerId),
                )
            },
            accountChoices = current.accountChoices,
            quotaCards = quotaCards,
            trend = HomeTrendUi(
                metricLabelResId = state.trendWindow()?.displayKind.metricLabelResId(),
                points = trendPointsByAccount[state.account?.localAccountId].orEmpty(),
            ),
            loading = if (state.status == CurrentQuotaStatus.Loading && quotaCards.isEmpty()) {
                HomeLoadingUi(
                    titleResId = R.string.home_loading_card_title,
                    descriptionResId = R.string.home_loading_card_description,
                )
            } else {
                null
            },
            refresh = HomeRefreshUi(
                titleResId = if (effectiveRefreshing) R.string.home_state_loading_title else statusTitleResId,
                descriptionResId = if (effectiveRefreshing) {
                    R.string.home_state_loading_description
                } else {
                    statusDescriptionResId
                },
                buttonTextResId = if (effectiveRefreshing) R.string.home_refreshing else R.string.home_refresh,
                lastSuccessfulRefreshAt = state.snapshot?.fetchedAt ?: state.account?.lastSuccessfulRefreshAt,
                lastAttemptFinishedAt = state.latestAttempt?.finishedAt,
            ),
            primaryAction = state.primaryAction(),
            secondaryAction = null,
            isRefreshing = effectiveRefreshing,
            manualRefreshSuccessCount = manualRefreshSuccessCount,
            displayMode = activeDisplayMode,
            providerChoices = current.providerChoices,
            selectedProviderId = resolvedProviderId,
            providerOverview = if (activeDisplayMode == HomeDisplayMode.ProviderAccounts) {
                current.providerOverview?.takeIf { it.providerId == resolvedProviderId }
            } else {
                null
            },
        )
    }

    private fun CurrentQuotaStatus.isRefreshSweepSuccess(): Boolean =
        this == CurrentQuotaStatus.Fresh || this == CurrentQuotaStatus.PossiblyStale

    private fun CurrentQuotaState.primaryAction(): HomeActionUi? =
        when (status) {
            CurrentQuotaStatus.Unauthenticated,
            CurrentQuotaStatus.AuthRequired,
            -> HomeActionUi(
                kind = HomeActionKind.LoginToCodex,
                labelResId = R.string.home_login_to_codex,
            )
            else -> null
        }

    private fun CurrentQuotaState.allWindows(): List<QuotaWindow> =
        (listOfNotNull(primaryWindow) + secondaryWindows).distinctBy { it.windowId.value }

    private fun loadTrend() {
        val accountId = currentTrendAccountId
        val query = currentTrendQuery ?: return
        trendLoadJob?.cancel()
        trendLoadJob = viewModelScope.launch {
            val points = suspendRunCatching {
                trendHistoryLoader.loadTrend(accountId = accountId, query = query)
            }.getOrDefault(emptyList())
            trendPointsByAccount[accountId] = points
            if (currentTrendAccountId == accountId) {
                _uiState.value = _uiState.value.copy(
                    trend = _uiState.value.trend.copy(points = points),
                )
            }
        }
    }

    private fun clearTrendCacheFor(accountId: LocalAccountId?) {
        trendPointsByAccount.remove(accountId)
    }

    private fun CurrentQuotaState.trendWindow(): QuotaWindow? =
        primaryWindow
            ?: secondaryWindows.firstOrNull { it.isPrimaryCandidate }
            ?: secondaryWindows.firstOrNull()

    private fun QuotaWindow.toTrendQuery(): HomeTrendQuery =
        HomeTrendQuery(
            windowId = windowId.value,
            displayKind = displayKind,
            useModelBucketSum = usesModelBucketSum,
        )

    private fun QuotaWindowDisplayKind?.metricLabelResId(): Int =
        when (this) {
            QuotaWindowDisplayKind.Balance -> R.string.home_trend_metric_spend
            QuotaWindowDisplayKind.UsageCount -> R.string.home_trend_metric_calls
            else -> R.string.home_trend_metric_usage
        }

    internal fun testQuotaStatusFor(window: QuotaWindow): HomeQuotaStatus =
        window
            .withConvertedBalance(currencyPreferences.targetCurrency, exchangeRates)
            .toHomeQuotaStatus(notificationPreferences)

    companion object {
        fun factory(
            currentQuotaStateLoader: HomeCurrentQuotaStateLoader,
            refreshUseCase: HomeRefreshUseCase,
            trendHistoryLoader: HomeTrendHistoryLoader = NoopHomeTrendHistoryLoader,
            notificationPreferenceReader: NotificationPreferenceReader = DefaultHomeNotificationPreferenceReader,
            currencyPreferenceReader: CurrencyPreferenceReader = DefaultHomeCurrencyPreferenceReader,
            exchangeRateReader: ExchangeRateReader = DefaultHomeExchangeRateReader,
            accountListUseCase: AccountListUseCase = NoopAccountListUseCase,
            defaultAccountSelectUseCase: DefaultAccountSelectUseCase = NoopDefaultAccountSelectUseCase,
            displayPreferenceStore: HomeDisplayPreferenceStore = NoopHomeDisplayPreferenceStore,
            providerQuotaStatesLoader: HomeProviderQuotaStatesLoader = NoopHomeProviderQuotaStatesLoader,
            providerRefreshUseCase: HomeProviderRefreshUseCase = NoopHomeProviderRefreshUseCase,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    HomeViewModel(
                        currentQuotaStateLoader = currentQuotaStateLoader,
                        refreshUseCase = refreshUseCase,
                        trendHistoryLoader = trendHistoryLoader,
                        notificationPreferenceReader = notificationPreferenceReader,
                        currencyPreferenceReader = currencyPreferenceReader,
                        exchangeRateReader = exchangeRateReader,
                        accountListUseCase = accountListUseCase,
                        defaultAccountSelectUseCase = defaultAccountSelectUseCase,
                        displayPreferenceStore = displayPreferenceStore,
                        providerQuotaStatesLoader = providerQuotaStatesLoader,
                        providerRefreshUseCase = providerRefreshUseCase,
                    ) as T
            }
    }
}
