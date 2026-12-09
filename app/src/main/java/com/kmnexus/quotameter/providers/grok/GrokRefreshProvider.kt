package com.kmnexus.quotameter.providers.grok

import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.providers.grok.auth.GrokTokenRefresher
import com.kmnexus.quotameter.providers.grok.mapper.GrokMapper
import com.kmnexus.quotameter.providers.grok.network.GrokBillingClient
import com.kmnexus.quotameter.providers.grok.session.GrokSessionPayload
import com.kmnexus.quotameter.refresh.ProviderRefreshResult
import com.kmnexus.quotameter.refresh.RefreshProvider
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class GrokRefreshProvider(
    private val sessionStore: SecureSessionStore,
    private val sessionCipher: GrokSessionCipher,
    private val tokenRefresh: GrokTokenRefresh,
    private val billingFetcher: GrokBillingFetcher,
    private val clock: Clock = Clock.systemUTC(),
) : RefreshProvider {
    override suspend fun refresh(
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult {
        val loadedEnvelope = loadEnvelope(account) ?: return authRequired("grok_session_missing")
        val storedSession = sessionCipher.decrypt(loadedEnvelope).getOrElse {
            return authRequired("grok_session_decode_failed")
        }

        var session = storedSession
        var alreadyRefreshed = false
        if (storedSession.accessTokenIsSpent(clock.instant())) {
            session = when (val rotated = rotateToken(storedSession, loadedEnvelope, account)) {
                is TokenRotation.Failed -> return ProviderRefreshResult.Failure(rotated.error)
                is TokenRotation.Rotated -> rotated.session
            }
            alreadyRefreshed = true
        }

        val billing = billingFetcher.fetchBilling(session.accessToken)
        if (billing is GrokBillingClient.Result.Failure &&
            billing.error is QuotaError.AuthRequired &&
            !alreadyRefreshed
        ) {
            return retryAfterAuthFailure(session, loadedEnvelope, account, trigger)
        }
        return billing.toRefreshResult(session, account, trigger)
    }

    private suspend fun retryAfterAuthFailure(
        session: GrokSessionPayload,
        envelope: ProviderSessionEnvelope,
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult {
        val rotated = when (val rotation = rotateToken(session, envelope, account)) {
            is TokenRotation.Failed -> return ProviderRefreshResult.Failure(rotation.error)
            is TokenRotation.Rotated -> rotation.session
        }
        val retry = billingFetcher.fetchBilling(rotated.accessToken)
        return retry.toRefreshResult(rotated, account, trigger)
    }

    private suspend fun rotateToken(
        session: GrokSessionPayload,
        envelope: ProviderSessionEnvelope,
        account: ProviderAccount,
    ): TokenRotation {
        val refreshed = when (val refresh = tokenRefresh.refresh(session)) {
            is GrokTokenRefresher.Result.Failure -> return TokenRotation.Failed(refresh.error)
            is GrokTokenRefresher.Result.Success -> refresh.session
        }
        val providerAccountId = refreshed.resolveProviderAccountId(account)
        val saveError = saveRefreshedSession(
            session = refreshed,
            expectedEnvelope = envelope,
            targetEnvelope = envelope.copy(providerAccountId = providerAccountId?.value),
        )
        return saveError?.let(TokenRotation::Failed) ?: TokenRotation.Rotated(refreshed)
    }

    private fun GrokBillingClient.Result.toRefreshResult(
        session: GrokSessionPayload,
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult =
        when (this) {
            is GrokBillingClient.Result.Failure -> ProviderRefreshResult.Failure(error)
            is GrokBillingClient.Result.Success -> ProviderRefreshResult.Success(
                GrokMapper.map(
                    dto = dto,
                    localAccountId = account.localAccountId,
                    providerAccountId = session.resolveProviderAccountId(account),
                    fetchedAt = clock.instant(),
                    source = trigger.toSnapshotSource(),
                ),
            )
        }

    private fun GrokSessionPayload.accessTokenIsSpent(now: Instant): Boolean =
        tokenExpiresAtEpochSeconds?.let { it <= now.epochSecond + EXPIRY_SKEW_SECONDS } ?: true

    private fun GrokSessionPayload.resolveProviderAccountId(account: ProviderAccount): ProviderAccountId? =
        accountId
            ?.takeIf { it.isNotBlank() }
            ?.let(::ProviderAccountId)
            ?: account.providerAccountId

    private sealed interface TokenRotation {
        data class Rotated(val session: GrokSessionPayload) : TokenRotation

        data class Failed(val error: QuotaError) : TokenRotation
    }

    private suspend fun loadEnvelope(account: ProviderAccount): ProviderSessionEnvelope? =
        if (account.providerId == GROK_PROVIDER_ID) {
            sessionStore.load(
                providerId = account.providerId.value,
                localAccountId = account.localAccountId.value,
            )
        } else {
            null
        }

    private suspend fun saveRefreshedSession(
        session: GrokSessionPayload,
        expectedEnvelope: ProviderSessionEnvelope,
        targetEnvelope: ProviderSessionEnvelope,
    ): QuotaError? =
        try {
            val updatedEnvelope = sessionCipher.encrypt(
                session = session,
                envelope = targetEnvelope,
                updatedAt = clock.instant(),
            )
            val replaced = withContext(NonCancellable) {
                sessionStore.replaceIfMatches(expectedEnvelope, updatedEnvelope)
            }
            if (replaced) null else QuotaError.Network(diagnosticsDigest = "grok_refresh_session_save_failed")
        } catch (_: GeneralSecurityException) {
            QuotaError.Network(diagnosticsDigest = "grok_refresh_session_save_failed")
        } catch (_: IOException) {
            QuotaError.Network(diagnosticsDigest = "grok_refresh_session_save_failed")
        } catch (_: IllegalArgumentException) {
            QuotaError.Network(diagnosticsDigest = "grok_refresh_session_save_failed")
        } catch (_: IllegalStateException) {
            QuotaError.Network(diagnosticsDigest = "grok_refresh_session_save_failed")
        }

    private fun authRequired(diagnosticsDigest: String): ProviderRefreshResult.Failure =
        ProviderRefreshResult.Failure(
            QuotaError.AuthRequired(
                httpStatus = null,
                diagnosticsDigest = diagnosticsDigest,
            ),
        )

    private fun RefreshTrigger.toSnapshotSource(): QuotaSnapshotSource =
        when (this) {
            RefreshTrigger.AppOpen -> QuotaSnapshotSource.AppOpenRefresh
            RefreshTrigger.Manual -> QuotaSnapshotSource.ManualRefresh
            RefreshTrigger.Widget -> QuotaSnapshotSource.WidgetRefresh
            RefreshTrigger.ImportValidation -> QuotaSnapshotSource.DeviceCodeLogin
            RefreshTrigger.AccountSwitch -> QuotaSnapshotSource.ManualRefresh
            RefreshTrigger.Periodic -> QuotaSnapshotSource.BackgroundRefresh
        }

    private companion object {
        val GROK_PROVIDER_ID = ProviderId("grok")
        const val EXPIRY_SKEW_SECONDS = 60L
    }
}

interface GrokSessionCipher {
    fun decrypt(envelope: ProviderSessionEnvelope): Result<GrokSessionPayload>

    fun encrypt(
        session: GrokSessionPayload,
        envelope: ProviderSessionEnvelope,
        updatedAt: Instant,
    ): ProviderSessionEnvelope
}

fun interface GrokTokenRefresh {
    suspend fun refresh(session: GrokSessionPayload): GrokTokenRefresher.Result
}

fun interface GrokBillingFetcher {
    suspend fun fetchBilling(accessToken: String): GrokBillingClient.Result
}
