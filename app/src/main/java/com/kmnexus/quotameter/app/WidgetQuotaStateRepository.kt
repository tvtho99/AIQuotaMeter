package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.local.dao.QuotaSnapshotDao
import com.kmnexus.quotameter.data.local.dao.RefreshAttemptDao
import com.kmnexus.quotameter.data.repository.toDomain
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferences
import com.kmnexus.quotameter.domain.currency.ExchangeRates
import com.kmnexus.quotameter.domain.currency.withConvertedBalance
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStateFactory
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.widget.WidgetQuotaConfiguration
import com.kmnexus.quotameter.widget.WidgetQuotaState
import com.kmnexus.quotameter.widget.WidgetQuotaStateFactory
import com.kmnexus.quotameter.widget.WidgetQuotaStateLoader
import java.time.Clock

internal class WidgetQuotaStateRepository(
    private val providerAccountDao: ProviderAccountDao,
    private val quotaSnapshotDao: QuotaSnapshotDao,
    private val refreshAttemptDao: RefreshAttemptDao,
    private val currentQuotaStateFactory: CurrentQuotaStateFactory = CurrentQuotaStateFactory(),
    private val widgetQuotaStateFactory: WidgetQuotaStateFactory = WidgetQuotaStateFactory(),
    private val notificationPreferenceReader: NotificationPreferenceReader = DefaultWidgetNotificationPreferenceReader,
    private val currencyPreferenceReader: CurrencyPreferenceReader = DefaultWidgetCurrencyPreferenceReader,
    private val exchangeRateReader: ExchangeRateReader = DefaultWidgetExchangeRateReader,
    private val clock: Clock,
) : WidgetQuotaStateLoader {
    override suspend fun loadWidgetQuotaState(configuration: WidgetQuotaConfiguration): WidgetQuotaState {
        val providerId = configuration.providerId?.takeIf { it.isNotBlank() }
        val localAccountId = configuration.localAccountId?.takeIf { it.isNotBlank() }
        if (providerId == null || localAccountId == null) {
            return widgetQuotaStateFactory.unconfigured(hasAccounts = hasSelectableAccount())
        }
        val account = providerAccountDao.getById(localAccountId)
            ?.toDomain()
            ?.takeIf { it.providerId.value == providerId }
            ?: return widgetQuotaStateFactory.unconfigured(hasAccounts = hasSelectableAccount())

        val latestSnapshot = quotaSnapshotDao.getLatestForAccount(
            providerId = account.providerId.value,
            localAccountId = account.localAccountId.value,
        )?.toDomain()
        val latestAttempt = refreshAttemptDao.getLatestForAccount(
            providerId = account.providerId.value,
            localAccountId = account.localAccountId.value,
        )?.toDomain()
        val primaryWindowId = configuration.selectedWindowIds.firstOrNull()
            ?.let(::QuotaWindowId)
            ?: DEFAULT_WIDGET_PRIMARY_WINDOW_ID
        val currentQuotaState = currentQuotaStateFactory.create(
            account = account,
            latestSnapshot = latestSnapshot,
            latestAttempt = latestAttempt,
            now = clock.instant(),
            primaryWindowId = primaryWindowId,
        )
        val currency = currencyPreferenceReader.currencyPreferences()
        val rates = exchangeRateReader.currentRates()
        val convertedState = currentQuotaState.let { state ->
            state.copy(
                snapshot = state.snapshot?.copy(
                    windows = state.snapshot.windows.map { it.withConvertedBalance(currency.targetCurrency, rates) },
                ),
                primaryWindow = state.primaryWindow?.withConvertedBalance(currency.targetCurrency, rates),
                secondaryWindows = state.secondaryWindows.map { it.withConvertedBalance(currency.targetCurrency, rates) },
            )
        }
        return widgetQuotaStateFactory.create(
            state = convertedState,
            notificationPreferences = notificationPreferenceReader.notificationPreferences(),
            selectedWindowIds = configuration.selectedWindowIds,
        )
    }

    private suspend fun hasSelectableAccount(): Boolean =
        providerAccountDao.listAll().any { it.toDomain().status != AccountStatus.Deleted }
}

private object DefaultWidgetNotificationPreferenceReader : NotificationPreferenceReader {
    override suspend fun notificationPreferences(): NotificationPreferences = NotificationPreferences()
}

private object DefaultWidgetCurrencyPreferenceReader : CurrencyPreferenceReader {
    override suspend fun currencyPreferences(): CurrencyPreferences = CurrencyPreferences()
}

private object DefaultWidgetExchangeRateReader : ExchangeRateReader {
    override suspend fun currentRates(): ExchangeRates? = null
}

private val DEFAULT_WIDGET_PRIMARY_WINDOW_ID = QuotaWindowId("five_hour")
