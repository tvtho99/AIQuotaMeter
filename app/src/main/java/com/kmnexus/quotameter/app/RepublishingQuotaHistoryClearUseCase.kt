package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearResult
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearUseCase
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import com.kmnexus.quotameter.ui.home.HomeCurrentQuotaStateLoader
import kotlinx.coroutines.CancellationException

internal class RepublishingQuotaHistoryClearUseCase(
    private val delegate: QuotaHistoryClearUseCase,
    private val currentQuotaStateLoader: HomeCurrentQuotaStateLoader,
    private val currentQuotaStatePublisher: CurrentQuotaStatePublisher,
    private val stateGuard: VersionedStateGuard,
) : QuotaHistoryClearUseCase {
    override suspend fun clearCurrentAccountHistory(): QuotaHistoryClearResult =
        clearAndRepublish { delegate.clearCurrentAccountHistory() }

    override suspend fun clearAllHistory(): QuotaHistoryClearResult =
        clearAndRepublish { delegate.clearAllHistory() }

    private suspend fun clearAndRepublish(
        clear: suspend () -> QuotaHistoryClearResult,
    ): QuotaHistoryClearResult {
        val result = clear()
        try {
            stateGuard.commitSerialized {
                currentQuotaStatePublisher.publish(currentQuotaStateLoader.loadCurrentState())
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
        }
        return result
    }
}
