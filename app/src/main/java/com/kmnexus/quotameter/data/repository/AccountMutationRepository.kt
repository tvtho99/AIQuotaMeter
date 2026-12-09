package com.kmnexus.quotameter.data.repository

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.preferences.CurrentAccountSelection
import com.kmnexus.quotameter.data.preferences.CurrentAccountStore
import com.kmnexus.quotameter.domain.account.AccountRenameUseCase
import com.kmnexus.quotameter.domain.account.AccountSwitchRefreshRequester
import com.kmnexus.quotameter.domain.account.CurrentAccountStateRepublisher
import com.kmnexus.quotameter.domain.account.DefaultAccountSelectUseCase
import com.kmnexus.quotameter.domain.account.NoopAccountSwitchRefreshRequester
import com.kmnexus.quotameter.domain.account.NoopCurrentAccountStateRepublisher
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class AccountMutationRepository(
    private val providerAccountDao: ProviderAccountDao,
    private val currentAccountStore: CurrentAccountStore,
    private val accountSelectRefreshRequester: AccountSwitchRefreshRequester = NoopAccountSwitchRefreshRequester,
    private val currentAccountStateRepublisher: CurrentAccountStateRepublisher = NoopCurrentAccountStateRepublisher,
    private val clock: Clock,
    private val refreshScope: CoroutineScope? = null,
    private val stateGuard: VersionedStateGuard,
    private val notificationTargetBoundary: com.kmnexus.quotameter.notification.NotificationTargetBoundary =
        com.kmnexus.quotameter.notification.NotificationTargetBoundary(),
    private val notificationPreferenceReader: NotificationPreferenceReader? = null,
) : DefaultAccountSelectUseCase, AccountRenameUseCase {
    override suspend fun persistDefaultAccountSelection(
        providerId: ProviderId,
        localAccountId: LocalAccountId,
    ): Boolean {
        stateGuard.beginEdit()
        try {
            return notificationTargetBoundary.serialize {
                val account = providerAccountDao.getById(localAccountId.value)
                    ?.takeIf {
                        it.providerId == providerId.value &&
                            !it.status.equals(DELETED_STATUS, ignoreCase = true)
                    }
                    ?.toDomain()
                    ?: return@serialize false

                currentAccountStore.updateCurrentAccountSelection(
                    CurrentAccountSelection(
                        providerId = account.providerId,
                        localAccountId = account.localAccountId,
                    ),
                )
                true
            }
        } finally {
            stateGuard.endEdit()
        }
    }

    override suspend fun refreshSelectedAccount(
        providerId: ProviderId,
        localAccountId: LocalAccountId,
    ) {
        val account = providerAccountDao.getById(localAccountId.value)
            ?.takeIf { it.providerId == providerId.value }
            ?.toDomain()
            ?: return
        val scope = refreshScope
        if (scope != null) {
            scope.launch {
                runPostMutationEffect {
                    accountSelectRefreshRequester.requestAccountSwitchRefresh(account)
                }
            }.join()
        } else {
            runPostMutationEffect {
                accountSelectRefreshRequester.requestAccountSwitchRefresh(account)
            }
        }
    }

    override suspend fun renameAccount(
        providerId: ProviderId,
        localAccountId: LocalAccountId,
        displayName: String,
    ): ProviderAccount? {
        stateGuard.beginEdit()
        val renamedAccount = try {
            val existing = providerAccountDao.getById(localAccountId.value)
                ?.takeIf { it.providerId == providerId.value }
                ?: return null
            val renamed = existing.toDomain().renamedTo(displayName = displayName, updatedAt = clock.instant())
            val updatedRows = providerAccountDao.updateDisplayName(
                providerId = renamed.providerId.value,
                localAccountId = renamed.localAccountId.value,
                displayName = renamed.displayName,
                avatarInitial = renamed.avatarInitial,
                updatedAt = renamed.updatedAt.toEpochMilli(),
            )
            if (updatedRows == 0) return null

            providerAccountDao.getById(localAccountId.value)?.toDomain()
                ?: return null
        } finally {
            stateGuard.endEdit()
        }
        val currentSelection = currentAccountStore.currentAccountSelection()
        val pinnedSelection = notificationPreferenceReader?.notificationPreferences()?.persistentNotificationAccount
        val matchesCurrent = currentSelection?.providerId == providerId &&
            currentSelection.localAccountId == localAccountId
        val matchesPinned = pinnedSelection?.providerId == providerId &&
            pinnedSelection.localAccountId == localAccountId
        if (matchesCurrent || matchesPinned) {
            runPostMutationEffect {
                currentAccountStateRepublisher.republishCurrentAccountState(renamedAccount)
            }
        }

        return renamedAccount
    }

    private suspend fun runPostMutationEffect(effect: suspend () -> Unit) {
        try {
            effect()
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val DELETED_STATUS = "deleted"
    }
}
