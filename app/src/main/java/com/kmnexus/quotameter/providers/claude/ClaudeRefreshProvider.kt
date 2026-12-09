package com.kmnexus.quotameter.providers.claude

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.providers.claude.mapper.ClaudeUsageMapper
import com.kmnexus.quotameter.providers.claude.network.ClaudeUsageClient
import com.kmnexus.quotameter.providers.claude.session.ClaudeSessionPayload
import com.kmnexus.quotameter.providers.common.auth.OAuthTokenClient
import com.kmnexus.quotameter.providers.common.auth.safeTokenExpiresAtEpochSeconds
import com.kmnexus.quotameter.refresh.ProviderRefreshResult
import com.kmnexus.quotameter.refresh.RefreshProvider
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class ClaudeRefreshProvider(
    private val client: ClaudeUsageClient,
    private val tokenClient: OAuthTokenClient,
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
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "claude_session_missing"),
            )
        val session = decodeSession(envelope)
            ?: return authRequired("claude_session_decode_failed")
        val activeSession = when (val prepared = prepareSession(session, envelope)) {
            is PreparedSession.Failed -> return ProviderRefreshResult.Failure(prepared.error)
            is PreparedSession.Ready -> prepared
        }
        return fetchWithOptionalRetry(activeSession.session, envelope, activeSession.alreadyRefreshed, account, trigger)
    }

    private suspend fun prepareSession(
        session: ClaudeSessionPayload,
        envelope: ProviderSessionEnvelope,
    ): PreparedSession {
        val nowEpoch = clock.instant().epochSecond
        val expired = session.tokenExpiresAtEpochSeconds?.let { it <= nowEpoch + EXPIRY_SKEW_SECONDS } ?: false
        val refreshToken = session.refreshToken?.takeIf { it.isNotBlank() }
        return when {
            !expired -> PreparedSession.Ready(session, alreadyRefreshed = false)
            refreshToken == null -> PreparedSession.Failed(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "claude_token_expired"),
            )
            else -> when (val rotated = refreshAndPersist(session, refreshToken, envelope)) {
                is TokenRefreshOutcome.Failure -> PreparedSession.Failed(rotated.error)
                is TokenRefreshOutcome.Success -> PreparedSession.Ready(rotated.session, alreadyRefreshed = true)
            }
        }
    }

    private suspend fun fetchWithOptionalRetry(
        session: ClaudeSessionPayload,
        envelope: ProviderSessionEnvelope,
        alreadyRefreshed: Boolean,
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult {
        val initial = client.fetchUsage(session.accessToken)
        val isAuthFailure = initial is ClaudeUsageClient.Result.Failure && initial.error is QuotaError.AuthRequired
        val refreshToken = session.refreshToken?.takeIf { it.isNotBlank() }
        val shouldRetryAuth = isAuthFailure && !alreadyRefreshed && refreshToken != null
        val finalResult = if (shouldRetryAuth) {
            when (val outcome = refreshAndPersist(session, refreshToken, envelope)) {
                is TokenRefreshOutcome.Failure -> return ProviderRefreshResult.Failure(outcome.error)
                is TokenRefreshOutcome.Success -> client.fetchUsage(outcome.session.accessToken)
            }
        } else {
            initial
        }
        return when (finalResult) {
            is ClaudeUsageClient.Result.Failure -> ProviderRefreshResult.Failure(finalResult.error)
            is ClaudeUsageClient.Result.Success -> ProviderRefreshResult.Success(
                ClaudeUsageMapper.map(
                    dto = finalResult.dto,
                    localAccountId = account.localAccountId,
                    providerAccountId = account.providerAccountId,
                    fetchedAt = clock.instant(),
                    source = trigger.toSnapshotSource(),
                ),
            )
        }
    }

    private fun authRequired(diagnosticsDigest: String): ProviderRefreshResult.Failure =
        ProviderRefreshResult.Failure(QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = diagnosticsDigest))

    private sealed interface PreparedSession {
        data class Ready(val session: ClaudeSessionPayload, val alreadyRefreshed: Boolean) : PreparedSession
        data class Failed(val error: QuotaError) : PreparedSession
    }

    private fun decodeSession(envelope: ProviderSessionEnvelope): ClaudeSessionPayload? =
        try {
            json.decodeFromString<ClaudeSessionPayload>(
                payloadCipher.decrypt(envelope.payloadCiphertext, envelope.payloadNonce).decodeToString(),
            )
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }

    private suspend fun refreshAndPersist(
        session: ClaudeSessionPayload,
        refreshToken: String,
        expectedEnvelope: ProviderSessionEnvelope,
    ): TokenRefreshOutcome {
        val refreshed = when (val outcome = tokenClient.refresh(refreshToken)) {
            is OAuthTokenClient.Result.Failure -> return TokenRefreshOutcome.Failure(outcome.error)
            is OAuthTokenClient.Result.Success -> outcome.tokens
        }
        val now = clock.instant()
        val updatedSession = session.copy(
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken ?: session.refreshToken,
            tokenExpiresAtEpochSeconds = safeTokenExpiresAtEpochSeconds(now, refreshed.expiresInSeconds),
        )
        val saveError = persist(updatedSession, expectedEnvelope, now)
        return saveError?.let(TokenRefreshOutcome::Failure) ?: TokenRefreshOutcome.Success(updatedSession)
    }

    private suspend fun persist(
        session: ClaudeSessionPayload,
        previous: ProviderSessionEnvelope,
        now: Instant,
    ): QuotaError? =
        try {
            val jsonBytes = json.encodeToString(ClaudeSessionPayload.serializer(), session).encodeToByteArray()
            val encrypted = payloadCipher.encrypt(jsonBytes)
            val updated = previous.copy(
                payloadCiphertext = encrypted.ciphertext,
                payloadNonce = encrypted.nonce,
                updatedAt = now.toString(),
            )
            val replaced = withContext(NonCancellable) {
                sessionStore.replaceIfMatches(previous, updated)
            }
            if (replaced) null else QuotaError.Network(diagnosticsDigest = "claude_refresh_session_save_failed")
        } catch (_: GeneralSecurityException) {
            QuotaError.Network(diagnosticsDigest = "claude_refresh_session_save_failed")
        } catch (_: IOException) {
            QuotaError.Network(diagnosticsDigest = "claude_refresh_session_save_failed")
        } catch (_: IllegalArgumentException) {
            QuotaError.Network(diagnosticsDigest = "claude_refresh_session_save_failed")
        }

    private sealed interface TokenRefreshOutcome {
        data class Success(val session: ClaudeSessionPayload) : TokenRefreshOutcome
        data class Failure(val error: QuotaError) : TokenRefreshOutcome
    }

    private fun RefreshTrigger.toSnapshotSource(): QuotaSnapshotSource = when (this) {
        RefreshTrigger.AppOpen -> QuotaSnapshotSource.AppOpenRefresh
        RefreshTrigger.Manual -> QuotaSnapshotSource.ManualRefresh
        RefreshTrigger.Widget -> QuotaSnapshotSource.WidgetRefresh
        RefreshTrigger.ImportValidation -> QuotaSnapshotSource.OAuthPkceLogin
        RefreshTrigger.AccountSwitch -> QuotaSnapshotSource.ManualRefresh
        RefreshTrigger.Periodic -> QuotaSnapshotSource.BackgroundRefresh
    }

    companion object {
        val CLAUDE_PROVIDER_ID = ProviderId("claude")
        private const val EXPIRY_SKEW_SECONDS = 60L
    }
}
