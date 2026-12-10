package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.local.dao.QuotaSnapshotDao
import com.kmnexus.quotameter.data.local.dao.RefreshAttemptDao
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.data.preferences.CurrentAccountSelection
import com.kmnexus.quotameter.data.repository.toDomain
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferences
import com.kmnexus.quotameter.domain.currency.ExchangeRates
import com.kmnexus.quotameter.domain.currency.withConvertedBalance
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStateFactory
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.settings.DefaultPrimaryQuotaWindowPreferenceReader
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.domain.settings.PrimaryQuotaWindowPreferenceReader
import com.kmnexus.quotameter.notification.NotificationAccountTargetResolver
import com.kmnexus.quotameter.notification.StatusNotificationStateLoader
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import com.kmnexus.quotameter.ui.home.HomeProviderQuotaStatesLoader
import java.time.Clock
import java.time.Instant

internal class CurrentQuotaStateRepository(
    private val currentAccountReader: CurrentAccountReader,
    private val providerAccountDao: ProviderAccountDao,
    private val quotaSnapshotDao: QuotaSnapshotDao,
    private val refreshAttemptDao: RefreshAttemptDao,
    private val currentQuotaStateFactory: CurrentQuotaStateFactory = CurrentQuotaStateFactory(),
    private val primaryQuotaWindowPreferenceReader: PrimaryQuotaWindowPreferenceReader =
        DefaultPrimaryQuotaWindowPreferenceReader,
    private val notificationPreferenceReader: NotificationPreferenceReader =
        DefaultStatusNotificationPreferenceReader,
    private val clock: Clock,
    private val currencyPreferenceReader: CurrencyPreferenceReader = DefaultCurrencyPreferenceReader,
    private val exchangeRateReader: ExchangeRateReader = DefaultExchangeRateReader,
    private val notificationTargetResolver: NotificationAccountTargetResolver? = null,
) : HomeCurrentQuotaStateLoader, HomeProviderQuotaStatesLoader, StatusNotificationStateLoader {
    override suspend fun loadCurrentState(): CurrentQuotaState {
        val selection = currentAccountReader.currentAccountSelection()
            ?: return unauthenticatedState()
        val account = loadAccount(selection)
            ?: return unauthenticatedState()
        return loadState(
            account = account,
            primaryWindowId = primaryQuotaWindowPreferenceReader.primaryQuotaWindowId(),
        )
    }

    override suspend fun loadProviderStates(providerId: ProviderId): List<CurrentQuotaState> {
        val primaryWindowId = primaryQuotaWindowPreferenceReader.primaryQuotaWindowId()
        val now = clock.instant()
        return providerAccountDao.listByProvider(providerId.value)
            .map { it.toDomain() }
            .filterNot { it.status == AccountStatus.Deleted }
            .map { account ->
                loadState(
                    account = account,
                    primaryWindowId = primaryWindowId,
                    now = now,
                )
            }
    }

    override suspend fun loadStatusNotificationState(refreshedState: CurrentQuotaState): CurrentQuotaState {
        val preferences = notificationPreferenceReader.notificationPreferences()
        val account = notificationTargetResolver?.let { resolver ->
            resolver.resolveTargetSelection()?.let { loadAccount(it) }
        } ?: run {
            val configuredAccount = preferences.persistentNotificationAccount
                ?.let { selection ->
                    loadAccount(
                        CurrentAccountSelection(
                            providerId = selection.providerId,
                            localAccountId = selection.localAccountId,
                        ),
                    )
                }
            val fallbackSelection = currentAccountReader.currentAccountSelection()
            configuredAccount
                ?: fallbackSelection?.let { loadAccount(it) }
        } ?: return unauthenticatedState()

        val state = loadState(
            account = account,
            primaryWindowId = preferences.persistentNotificationWindowId,
        )
        val currency = currencyPreferenceReader.currencyPreferences()
        val rates = exchangeRateReader.currentRates()
        val resolvedPrimary = resolveNotificationPrimaryWindow(state)
        return state.copy(
            primaryWindow = resolvedPrimary?.withConvertedBalance(currency.targetCurrency, rates),
        )
    }

    suspend fun loadAccountState(
        providerId: ProviderId,
        localAccountId: LocalAccountId,
        primaryWindowId: QuotaWindowId,
    ): CurrentQuotaState {
        val account = loadAccount(
            CurrentAccountSelection(
                providerId = providerId,
                localAccountId = localAccountId,
            ),
        ) ?: return unauthenticatedState()
        return loadState(
            account = account,
            primaryWindowId = primaryWindowId,
        )
    }

    private suspend fun loadAccount(selection: CurrentAccountSelection): ProviderAccount? =
        providerAccountDao.getById(selection.localAccountId.value)
            ?.toDomain()
            ?.takeIf { it.providerId == selection.providerId }

    private suspend fun loadState(
        account: ProviderAccount,
        primaryWindowId: QuotaWindowId,
        now: Instant = clock.instant(),
    ): CurrentQuotaState {
        val latestSnapshot = quotaSnapshotDao.getLatestForAccount(
            providerId = account.providerId.value,
            localAccountId = account.localAccountId.value,
        )?.toDomain()
        val latestAttempt = refreshAttemptDao.getLatestForAccount(
            providerId = account.providerId.value,
            localAccountId = account.localAccountId.value,
        )?.toDomain()

        return currentQuotaStateFactory.create(
            account = account,
            latestSnapshot = latestSnapshot,
            latestAttempt = latestAttempt,
            now = now,
            primaryWindowId = primaryWindowId,
        )
    }

    private fun unauthenticatedState(): CurrentQuotaState =
        currentQuotaStateFactory.create(
            account = null,
            latestSnapshot = null,
            latestAttempt = null,
            now = clock.instant(),
        )
}

internal fun resolveNotificationPrimaryWindow(state: CurrentQuotaState): QuotaWindow? {
    val chosen = state.primaryWindow?.takeUnless { it.availability == QuotaWindowAvailability.Missing }
    if (chosen != null) return chosen
    val windows = state.snapshot?.windows.orEmpty()
    return windows.firstOrNull { it.isPrimaryCandidate && it.availability.isPresentable }
        ?: windows.firstOrNull { it.isPrimaryCandidate }
        ?: windows.firstOrNull()
}

private object DefaultStatusNotificationPreferenceReader : NotificationPreferenceReader {
    override suspend fun notificationPreferences(): NotificationPreferences = NotificationPreferences()
}

private object DefaultCurrencyPreferenceReader : CurrencyPreferenceReader {
    override suspend fun currencyPreferences() = CurrencyPreferences()
}

private object DefaultExchangeRateReader : ExchangeRateReader {
    override suspend fun currentRates(): ExchangeRates? = null
}
