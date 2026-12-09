package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import com.kmnexus.quotameter.refresh.PerAccountQuotaEffectPublisher
import com.kmnexus.quotameter.ui.account.AccountQuotaAlertEvaluationRequester

internal class ImmediateAccountQuotaAlertEvaluationRequester(
    private val loadAccountState: suspend (
        providerId: ProviderId,
        localAccountId: LocalAccountId,
        primaryWindowId: QuotaWindowId,
    ) -> CurrentQuotaState,
    private val perAccountEffectsPublisher: PerAccountQuotaEffectPublisher,
    private val currentQuotaStatePublisher: CurrentQuotaStatePublisher,
    private val stateGuard: VersionedStateGuard,
) : AccountQuotaAlertEvaluationRequester {
    override suspend fun requestQuotaAlertEvaluation(
        providerId: ProviderId,
        localAccountId: LocalAccountId,
        windowId: QuotaWindowId,
    ) {
        val state = loadAccountState(providerId, localAccountId, windowId)
        perAccountEffectsPublisher.publishAccountEffects(state)
        stateGuard.commitSerialized {
            currentQuotaStatePublisher.publish(state)
        }
    }
}
