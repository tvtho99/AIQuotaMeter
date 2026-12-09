package com.kmnexus.quotameter.providers.deepseek

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.providers.deepseek.mapper.DeepSeekBalanceMapper
import com.kmnexus.quotameter.providers.deepseek.network.DeepSeekBalanceClient
import com.kmnexus.quotameter.providers.deepseek.session.DeepSeekSessionPayload
import com.kmnexus.quotameter.refresh.ProviderRefreshResult
import com.kmnexus.quotameter.refresh.RefreshProvider
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Instant

class DeepSeekRefreshProvider(
    private val client: DeepSeekBalanceClient,
    private val sessionStore: SecureSessionStore,
    private val payloadCipher: PayloadCipher,
    private val clock: Clock = Clock.systemUTC(),
) : RefreshProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun refresh(
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult {
        val envelope = sessionStore.load(account.providerId.value, account.localAccountId.value)
            ?: return ProviderRefreshResult.Failure(
                QuotaError.AuthRequired(
                    httpStatus = null,
                    diagnosticsDigest = "deepseek_session_missing",
                ),
            )
        val session = try {
            json.decodeFromString<DeepSeekSessionPayload>(
                payloadCipher.decrypt(envelope.payloadCiphertext, envelope.payloadNonce).decodeToString(),
            )
        } catch (_: Exception) {
            return ProviderRefreshResult.Failure(
                QuotaError.AuthRequired(
                    httpStatus = null,
                    diagnosticsDigest = "deepseek_session_decode_failed",
                ),
            )
        }

        return when (val result = client.fetchBalance(session.apiKey)) {
            is DeepSeekBalanceClient.Result.Failure ->
                ProviderRefreshResult.Failure(result.error)
            is DeepSeekBalanceClient.Result.Success ->
                ProviderRefreshResult.Success(
                    DeepSeekBalanceMapper.map(
                        dto = result.dto,
                        localAccountId = account.localAccountId,
                        providerAccountId = account.providerAccountId,
                        fetchedAt = clock.instant(),
                        source = trigger.toSnapshotSource(),
                    ),
                )
        }
    }

    private fun RefreshTrigger.toSnapshotSource(): QuotaSnapshotSource = when (this) {
        RefreshTrigger.AppOpen -> QuotaSnapshotSource.AppOpenRefresh
        RefreshTrigger.Manual -> QuotaSnapshotSource.ManualRefresh
        RefreshTrigger.Widget -> QuotaSnapshotSource.WidgetRefresh
        RefreshTrigger.ImportValidation -> QuotaSnapshotSource.ApiKeyImport
        RefreshTrigger.AccountSwitch -> QuotaSnapshotSource.ManualRefresh
        RefreshTrigger.Periodic -> QuotaSnapshotSource.BackgroundRefresh
    }

    companion object {
        val DEEPSEEK_PROVIDER_ID = ProviderId("deepseek")
    }
}
