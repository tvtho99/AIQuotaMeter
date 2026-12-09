package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.refresh.RefreshCoordinator
import com.kmnexus.quotameter.ui.home.HomeRefreshUseCase

internal class HomeRefreshCoordinatorUseCase(
    private val currentAccountStore: CurrentQuotaRefreshAccountStore,
    private val refreshCoordinator: RefreshCoordinator,
    private val currentQuotaStateLoader: CurrentQuotaStateRepository,
) : HomeRefreshUseCase {
    override suspend fun refreshCurrentState(): CurrentQuotaState {
        val account = currentAccountStore.currentAccount()
        if (account != null) {
            refreshCoordinator.refresh(account = account, trigger = RefreshTrigger.Manual)
        }
        return currentQuotaStateLoader.loadCurrentState()
    }
}
