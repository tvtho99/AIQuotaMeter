package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.refresh.MultiAccountRefreshRunner
import com.kmnexus.quotameter.ui.home.HomeProviderQuotaStatesLoader
import com.kmnexus.quotameter.ui.home.HomeProviderRefreshUseCase

internal class HomeProviderRefreshCoordinatorUseCase(
    private val currentAccountStore: CurrentQuotaRefreshAccountStore,
    private val refreshRunner: MultiAccountRefreshRunner,
    private val providerQuotaStatesLoader: HomeProviderQuotaStatesLoader,
) : HomeProviderRefreshUseCase {
    override suspend fun refreshProviderStates(providerId: ProviderId): List<CurrentQuotaState> {
        val accounts = currentAccountStore.manuallyRefreshableAccountsForProvider(providerId)
        if (accounts.isNotEmpty()) {
            refreshRunner.refresh(accounts = accounts, trigger = RefreshTrigger.Manual)
        }
        return providerQuotaStatesLoader.loadProviderStates(providerId)
    }
}
