package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.local.dao.QuotaSnapshotDao
import com.kmnexus.quotameter.data.local.dao.RefreshAttemptDao
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.data.repository.toDomain
import com.kmnexus.quotameter.domain.account.CurrentAccountStateRepublisher
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStateFactory
import com.kmnexus.quotameter.domain.settings.DefaultPrimaryQuotaWindowPreferenceReader
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.domain.settings.PrimaryQuotaWindowPreferenceReader
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import java.time.Clock

internal class CurrentAccountQuotaStateRepublisher(
    private val currentAccountReader: CurrentAccountReader,
    private val providerAccountDao: ProviderAccountDao,
    private val quotaSnapshotDao: QuotaSnapshotDao,
    private val refreshAttemptDao: RefreshAttemptDao,
    private val currentQuotaStatePublisher: CurrentQuotaStatePublisher,
    private val currentQuotaStateFactory: CurrentQuotaStateFactory = CurrentQuotaStateFactory(),
    private val primaryQuotaWindowPreferenceReader: PrimaryQuotaWindowPreferenceReader =
        DefaultPrimaryQuotaWindowPreferenceReader,
    private val clock: Clock = Clock.systemUTC(),
    private val stateGuard: VersionedStateGuard,
    private val notificationPreferenceReader: NotificationPreferenceReader? = null,
) : CurrentAccountStateRepublisher {
    override suspend fun republishCurrentAccountState(account: ProviderAccount) {
        val epoch = stateGuard.captureReadToken(account.localAccountId)
        if (!matchesCurrentOrPinnedTarget(account)) {
            return
        }

        val persistedAccount = providerAccountDao.getById(account.localAccountId.value)
            ?.toDomain()
            ?.takeIf { it.providerId == account.providerId }
            ?: return
        val latestSnapshot = quotaSnapshotDao.getLatestForAccount(
            providerId = persistedAccount.providerId.value,
            localAccountId = persistedAccount.localAccountId.value,
        )?.toDomain()
        val latestAttempt = refreshAttemptDao.getLatestForAccount(
            providerId = persistedAccount.providerId.value,
            localAccountId = persistedAccount.localAccountId.value,
        )?.toDomain()

        stateGuard.commitIfFresh(
            epoch = epoch,
            selectedAccountIdProvider = {
                if (matchesCurrentOrPinnedTarget(account)) {
                    account.localAccountId
                } else {
                    currentAccountReader.currentAccountSelection()?.localAccountId
                }
            },
        ) {
            currentQuotaStatePublisher.publish(
                currentQuotaStateFactory.create(
                    account = persistedAccount,
                    latestSnapshot = latestSnapshot,
                    latestAttempt = latestAttempt,
                    now = clock.instant(),
                    primaryWindowId = primaryQuotaWindowPreferenceReader.primaryQuotaWindowId(),
                ),
            )
        }
    }

    private suspend fun matchesCurrentOrPinnedTarget(account: ProviderAccount): Boolean {
        val currentSelection = currentAccountReader.currentAccountSelection()
        val matchesCurrent = currentSelection?.providerId == account.providerId &&
            currentSelection.localAccountId == account.localAccountId
        if (matchesCurrent) return true
        val pinnedSelection = notificationPreferenceReader?.notificationPreferences()?.persistentNotificationAccount
        return pinnedSelection?.providerId == account.providerId &&
            pinnedSelection.localAccountId == account.localAccountId
    }
}
