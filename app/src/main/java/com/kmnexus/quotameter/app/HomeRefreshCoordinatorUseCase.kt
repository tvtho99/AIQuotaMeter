package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.refresh.MultiAccountRefreshRunner
import com.kmnexus.quotameter.ui.home.HomeRefreshUseCase

internal class HomeRefreshCoordinatorUseCase(
    private val currentAccountStore: CurrentQuotaRefreshAccountStore,
    private val refreshRunner: MultiAccountRefreshRunner,
    private val currentQuotaStateLoader: CurrentQuotaStateRepository,
) : HomeRefreshUseCase {
    override suspend fun refreshCurrentState(): CurrentQuotaState {
        val accounts = currentAccountStore.manuallyRefreshableAccounts()
        if (accounts.isNotEmpty()) {
            refreshRunner.refresh(accounts = accounts, trigger = RefreshTrigger.Manual)
        }
        return currentQuotaStateLoader.loadCurrentState()
    }
}
