package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.data.repository.toDomain
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId

internal class CurrentQuotaRefreshAccountStore(
    private val currentAccountReader: CurrentAccountReader,
    private val providerAccountDao: ProviderAccountDao,
) {
    suspend fun currentAccount(): ProviderAccount? {
        val selection = currentAccountReader.currentAccountSelection() ?: return null
        val account = providerAccountDao.getById(selection.localAccountId.value)?.toDomain() ?: return null
        return account.takeIf {
            it.providerId == selection.providerId && it.status.isManuallyRefreshable()
        }
    }

    suspend fun activeAccounts(): List<ProviderAccount> =
        providerAccountDao.listAll()
            .map { it.toDomain() }
            .filter { it.status == AccountStatus.Active }

    suspend fun manuallyRefreshableAccounts(): List<ProviderAccount> =
        providerAccountDao.listAll()
            .map { it.toDomain() }
            .filter { it.status.isManuallyRefreshable() }

    suspend fun manuallyRefreshableAccountsForProvider(providerId: ProviderId): List<ProviderAccount> =
        providerAccountDao.listByProvider(providerId.value)
            .map { it.toDomain() }
            .filter { it.status.isManuallyRefreshable() }
}

private fun AccountStatus.isManuallyRefreshable(): Boolean =
    this == AccountStatus.Active || this == AccountStatus.NeedsReauth
