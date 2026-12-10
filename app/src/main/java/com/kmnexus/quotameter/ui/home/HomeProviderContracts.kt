package com.kmnexus.quotameter.ui.home

import androidx.compose.runtime.staticCompositionLocalOf
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.home.NoopHomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState

fun interface HomeProviderQuotaStatesLoader {
    suspend fun loadProviderStates(providerId: ProviderId): List<CurrentQuotaState>
}

fun interface HomeProviderRefreshUseCase {
    suspend fun refreshProviderStates(providerId: ProviderId): List<CurrentQuotaState>
}

object NoopHomeProviderQuotaStatesLoader : HomeProviderQuotaStatesLoader {
    override suspend fun loadProviderStates(providerId: ProviderId): List<CurrentQuotaState> = emptyList()
}

object NoopHomeProviderRefreshUseCase : HomeProviderRefreshUseCase {
    override suspend fun refreshProviderStates(providerId: ProviderId): List<CurrentQuotaState> = emptyList()
}

data class HomeDisplayDependencies(
    val displayPreferenceStore: HomeDisplayPreferenceStore = NoopHomeDisplayPreferenceStore,
    val providerQuotaStatesLoader: HomeProviderQuotaStatesLoader = NoopHomeProviderQuotaStatesLoader,
    val providerRefreshUseCase: HomeProviderRefreshUseCase = NoopHomeProviderRefreshUseCase,
)

val LocalHomeDisplayDependencies = staticCompositionLocalOf { HomeDisplayDependencies() }
