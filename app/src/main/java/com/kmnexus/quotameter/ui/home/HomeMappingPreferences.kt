package com.kmnexus.quotameter.ui.home

import com.kmnexus.quotameter.domain.currency.CurrencyPreferences
import com.kmnexus.quotameter.domain.currency.ExchangeRates
import com.kmnexus.quotameter.domain.currency.withConvertedBalance
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.providerPlanDisplayName

internal data class HomeMappingPreferences(
    val notificationPreferences: NotificationPreferences,
    val currencyPreferences: CurrencyPreferences,
    val exchangeRates: ExchangeRates?,
)

internal fun buildProviderChoices(accounts: List<HomeAccountChoiceUi>): List<HomeProviderChoiceUi> {
    if (accounts.isEmpty()) return emptyList()
    val countsByProvider = accounts.groupingBy { it.providerId }.eachCount()
    val registryOrder = ProviderRegistry.all.withIndex().associate { (idx, config) -> config.providerId to idx }
    return countsByProvider.entries
        .sortedWith(
            compareBy<Map.Entry<ProviderId, Int>> { registryOrder[it.key] ?: Int.MAX_VALUE }
                .thenBy { ProviderRegistry.displayNameFor(it.key) },
        )
        .map { (providerId, count) ->
            HomeProviderChoiceUi(
                providerId = providerId,
                displayName = ProviderRegistry.displayNameFor(providerId),
                accountCount = count,
                providerIconResId = ProviderRegistry.iconFor(providerId),
            )
        }
}

internal fun resolveSelectedProviderId(
    storedProviderId: ProviderId?,
    fallbackProviderId: ProviderId?,
    providerChoices: List<HomeProviderChoiceUi>,
): ProviderId? {
    if (providerChoices.isEmpty()) {
        return storedProviderId ?: fallbackProviderId
    }
    return storedProviderId?.takeIf { id -> providerChoices.any { it.providerId == id } }
        ?: fallbackProviderId?.takeIf { id -> providerChoices.any { it.providerId == id } }
        ?: providerChoices.first().providerId
}

internal fun mapProviderOverview(
    providerId: ProviderId,
    states: List<CurrentQuotaState>,
    defaultAccountId: LocalAccountId?,
    isRefreshing: Boolean,
    preferences: HomeMappingPreferences,
): HomeProviderOverviewUi {
    val accountItems = states.mapNotNull { state ->
        mapProviderAccountItem(
            state = state,
            defaultAccountId = defaultAccountId,
            preferences = preferences,
        )
    }
    val aggregateStatus = deriveProviderAggregateStatus(
        accounts = accountItems,
        isRefreshing = isRefreshing,
    )
    val readyCount = accountItems.count { it.isReadyForUse() }
    val attentionCount = accountItems.count { it.needsAttention() }

    return HomeProviderOverviewUi(
        providerId = providerId,
        displayName = ProviderRegistry.displayNameFor(providerId),
        providerIconResId = ProviderRegistry.iconFor(providerId),
        accountCount = accountItems.size,
        readyAccountCount = readyCount,
        attentionAccountCount = attentionCount,
        contentStatus = aggregateStatus,
        tone = aggregateStatus.toOverviewTone(attentionCount = attentionCount),
        statusTitleResId = aggregateStatus.toStatusTitleResId(),
        statusDescriptionResId = aggregateStatus.toStatusDescriptionResId(),
        accounts = accountItems,
    )
}

private fun mapProviderAccountItem(
    state: CurrentQuotaState,
    defaultAccountId: LocalAccountId?,
    preferences: HomeMappingPreferences,
): HomeProviderAccountUi? {
    val account = state.account ?: return null
    val contentStatus = state.status.toHomeContentStatus()
    val windows = (listOfNotNull(state.primaryWindow) + state.secondaryWindows)
        .distinctBy { it.windowId.value }
    val quotaCards = windows
        .filterNot { it.availability == QuotaWindowAvailability.Missing }
        .map { it.withConvertedBalance(preferences.currencyPreferences.targetCurrency, preferences.exchangeRates) }
        .map { it.toHomeQuotaCard(preferences.notificationPreferences) }

    return HomeProviderAccountUi(
        localAccountId = account.localAccountId,
        providerId = account.providerId,
        providerAccountId = account.providerAccountId?.value,
        displayName = account.displayName,
        avatarInitial = account.avatarInitial,
        avatarColorKey = account.avatarColorKey,
        isDefault = account.localAccountId == defaultAccountId,
        contentStatus = contentStatus,
        tone = contentStatus.toAccountTone(),
        statusTitleResId = contentStatus.toStatusTitleResId(),
        statusDescriptionResId = contentStatus.toStatusDescriptionResId(),
        errorMessageResId = state.error?.safeMessageKey?.toHomeErrorMessageResId(),
        planType = providerPlanDisplayName(account.providerId, state.snapshot?.planType),
        credits = state.snapshot?.credits.toHomeCreditsUi(),
        quotaCards = quotaCards,
        lastSuccessfulRefreshAt = state.snapshot?.fetchedAt ?: account.lastSuccessfulRefreshAt,
        lastAttemptFinishedAt = state.latestAttempt?.finishedAt,
    )
}

private fun deriveProviderAggregateStatus(
    accounts: List<HomeProviderAccountUi>,
    isRefreshing: Boolean,
): HomeContentStatus =
    when {
        isRefreshing -> HomeContentStatus.Loading
        accounts.isEmpty() -> HomeContentStatus.NoData
        accounts.any { it.contentStatus == HomeContentStatus.AuthRequired } -> HomeContentStatus.AuthRequired
        accounts.any { it.contentStatus == HomeContentStatus.ErrorWithLastKnownGood } ->
            HomeContentStatus.ErrorWithLastKnownGood
        accounts.any { it.contentStatus == HomeContentStatus.Expired } -> HomeContentStatus.Expired
        accounts.any { it.contentStatus == HomeContentStatus.PossiblyStale } -> HomeContentStatus.PossiblyStale
        accounts.any { it.contentStatus == HomeContentStatus.Fresh } -> HomeContentStatus.Fresh
        else -> HomeContentStatus.NoData
    }

private fun HomeProviderAccountUi.isReadyForUse(): Boolean =
    contentStatus != HomeContentStatus.AuthRequired &&
        contentStatus != HomeContentStatus.NoData &&
        quotaCards.any { card ->
            card.status != HomeQuotaStatus.Exhausted &&
                card.status != HomeQuotaStatus.Unavailable
        }

private fun HomeProviderAccountUi.needsAttention(): Boolean =
    contentStatus == HomeContentStatus.AuthRequired ||
        contentStatus == HomeContentStatus.ErrorWithLastKnownGood ||
        contentStatus == HomeContentStatus.Expired ||
        quotaCards.any { card ->
            card.status == HomeQuotaStatus.Exhausted ||
                card.status == HomeQuotaStatus.Warning
        }

private fun HomeContentStatus.toOverviewTone(attentionCount: Int): HomeStatusTone =
    when {
        this == HomeContentStatus.AuthRequired -> HomeStatusTone.Danger
        this == HomeContentStatus.ErrorWithLastKnownGood ||
            this == HomeContentStatus.Expired ||
            this == HomeContentStatus.PossiblyStale ||
            attentionCount > 0 -> HomeStatusTone.Warning
        this == HomeContentStatus.Fresh -> HomeStatusTone.Success
        else -> HomeStatusTone.Neutral
    }

private fun HomeContentStatus.toAccountTone(): HomeStatusTone =
    when (this) {
        HomeContentStatus.Fresh -> HomeStatusTone.Success
        HomeContentStatus.PossiblyStale,
        HomeContentStatus.Expired,
        HomeContentStatus.ErrorWithLastKnownGood,
        -> HomeStatusTone.Warning
        HomeContentStatus.AuthRequired -> HomeStatusTone.Danger
        HomeContentStatus.Unauthenticated,
        HomeContentStatus.Loading,
        HomeContentStatus.NoData,
        -> HomeStatusTone.Neutral
    }
