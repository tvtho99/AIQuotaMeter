package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.domain.account.AccountDeleteUseCase
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import kotlinx.coroutines.CancellationException

internal class RepublishingAccountDeleteUseCase(
    private val delegate: AccountDeleteUseCase,
    private val currentQuotaStateLoader: HomeCurrentQuotaStateLoader,
    private val currentQuotaStatePublisher: CurrentQuotaStatePublisher,
    private val stateGuard: VersionedStateGuard,
) : AccountDeleteUseCase {
    override suspend fun deleteAccount(
        providerId: ProviderId,
        localAccountId: LocalAccountId,
    ) {
        delegate.deleteAccount(
            providerId = providerId,
            localAccountId = localAccountId,
        )
        try {
            stateGuard.commitSerialized {
                currentQuotaStatePublisher.publish(currentQuotaStateLoader.loadCurrentState())
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
        }
    }
}
