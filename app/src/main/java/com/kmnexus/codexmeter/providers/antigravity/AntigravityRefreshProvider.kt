package com.kmnexus.codexmeter.providers.antigravity

import com.kmnexus.codexmeter.data.secure.PayloadCipher
import com.kmnexus.codexmeter.data.secure.ProviderSessionEnvelope
import com.kmnexus.codexmeter.data.secure.SecureSessionStore
import com.kmnexus.codexmeter.domain.model.ProviderAccount
import com.kmnexus.codexmeter.domain.model.ProviderId
import com.kmnexus.codexmeter.domain.quota.QuotaSnapshotSource
import com.kmnexus.codexmeter.domain.refresh.QuotaError
import com.kmnexus.codexmeter.domain.refresh.RefreshTrigger
import com.kmnexus.codexmeter.providers.antigravity.mapper.AntigravityQuotaMapper
import com.kmnexus.codexmeter.providers.antigravity.network.AntigravityQuotaClient
import com.kmnexus.codexmeter.providers.antigravity.session.AntigravitySessionPayload
import com.kmnexus.codexmeter.providers.common.auth.OAuthTokenClient
import com.kmnexus.codexmeter.providers.common.auth.safeTokenExpiresAtEpochSeconds
import com.kmnexus.codexmeter.refresh.ProviderRefreshResult
import com.kmnexus.codexmeter.refresh.RefreshProvider
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class AntigravityRefreshProvider(
    private val client: AntigravityQuotaClient,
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
                QuotaError.AuthRequired(
                    httpStatus = null,
                    diagnosticsDigest = "antigravity_session_missing",
                ),
            )
        val session = decodeSession(envelope)
            ?: return authRequired("antigravity_session_decode_failed")
        val prepared = prepareSession(session, envelope)
        val activeSession = when (prepared) {
            is PreparedSession.Failed -> return ProviderRefreshResult.Failure(prepared.error)
            is PreparedSession.Ready -> prepared
        }
        return fetchWithOptionalRetry(
            session = activeSession.session,
            envelope = activeSession.envelope,
            alreadyRefreshed = activeSession.alreadyRefreshed,
            account = account,
            trigger = trigger,
        )
    }

    private suspend fun prepareSession(
        session: AntigravitySessionPayload,
        envelope: ProviderSessionEnvelope,
    ): PreparedSession {
        val nowEpoch = clock.instant().epochSecond
        val expired = session.tokenExpiresAtEpochSeconds?.let { it <= nowEpoch + EXPIRY_SKEW_SECONDS } ?: false
        val refreshToken = session.refreshToken?.takeIf { it.isNotBlank() }
        return when {
            !expired -> PreparedSession.Ready(session, envelope, alreadyRefreshed = false)
            refreshToken == null -> PreparedSession.Failed(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "antigravity_token_expired"),
            )
            else -> when (val rotated = refreshAndPersist(session, refreshToken, envelope)) {
                is TokenRefreshOutcome.Failure -> PreparedSession.Failed(rotated.error)
                is TokenRefreshOutcome.Success -> PreparedSession.Ready(
                    session = rotated.session,
                    envelope = rotated.envelope,
                    alreadyRefreshed = true,
                )
            }
        }
    }

    private suspend fun fetchWithOptionalRetry(
        session: AntigravitySessionPayload,
        envelope: ProviderSessionEnvelope,
        alreadyRefreshed: Boolean,
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult {
        var latestSession = session
        var latestEnvelope = envelope
        val initial = client.fetchQuota(latestSession.accessToken, cachedProjectId = latestSession.projectId)
        val isAuthFailure = initial is AntigravityQuotaClient.Result.Failure &&
            initial.error is QuotaError.AuthRequired &&
            initial.error.diagnosticsDigest != AntigravityQuotaClient.VERIFICATION_REQUIRED_DIGEST
        val refreshToken = latestSession.refreshToken?.takeIf { it.isNotBlank() }
        val shouldRetryAuth = isAuthFailure && !alreadyRefreshed && refreshToken != null
        val finalResult = if (shouldRetryAuth) {
            when (val outcome = refreshAndPersist(latestSession, refreshToken, latestEnvelope)) {
                is TokenRefreshOutcome.Failure -> return ProviderRefreshResult.Failure(outcome.error)
                is TokenRefreshOutcome.Success -> {
                    latestSession = outcome.session
                    latestEnvelope = outcome.envelope
                    client.fetchQuota(latestSession.accessToken, cachedProjectId = latestSession.projectId)
                }
            }
        } else {
            initial
        }
        if (finalResult is AntigravityQuotaClient.Result.Success) {
            persistDiscoveredMetadataIfChanged(
                session = latestSession,
                envelope = latestEnvelope,
                projectId = finalResult.projectId,
                tier = finalResult.tier,
            )
        }
        return finalResult.toRefreshResult(account, trigger)
    }

    private suspend fun persistDiscoveredMetadataIfChanged(
        session: AntigravitySessionPayload,
        envelope: ProviderSessionEnvelope,
        projectId: String?,
        tier: String?,
    ) {
        val nextProjectId = projectId?.trim()?.takeIf { it.isNotEmpty() } ?: session.projectId
        val nextTier = tier?.trim()?.takeIf { it.isNotEmpty() } ?: session.planTier
        if (nextProjectId == session.projectId && nextTier == session.planTier) return
        val updatedSession = session.copy(
            projectId = nextProjectId,
            planTier = nextTier,
        )
        // Best-effort metadata cache update: a CAS miss due to concurrent re-login is safe to ignore.
        persist(updatedSession, envelope, clock.instant())
    }

    private fun authRequired(diagnosticsDigest: String): ProviderRefreshResult.Failure =
        ProviderRefreshResult.Failure(QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = diagnosticsDigest))

    private sealed interface PreparedSession {
        data class Ready(
            val session: AntigravitySessionPayload,
            val envelope: ProviderSessionEnvelope,
            val alreadyRefreshed: Boolean,
        ) : PreparedSession

        data class Failed(val error: QuotaError) : PreparedSession
    }

    private fun decodeSession(envelope: ProviderSessionEnvelope): AntigravitySessionPayload? =
        try {
            json.decodeFromString<AntigravitySessionPayload>(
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
        session: AntigravitySessionPayload,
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
        return when (val saveOutcome = persist(updatedSession, expectedEnvelope, now)) {
            is PersistOutcome.Failure -> TokenRefreshOutcome.Failure(saveOutcome.error)
            is PersistOutcome.Success -> TokenRefreshOutcome.Success(updatedSession, saveOutcome.envelope)
        }
    }

    private suspend fun persist(
        session: AntigravitySessionPayload,
        expected: ProviderSessionEnvelope,
        now: Instant,
    ): PersistOutcome =
        try {
            val jsonBytes = json.encodeToString(AntigravitySessionPayload.serializer(), session)
                .encodeToByteArray()
            val encrypted = payloadCipher.encrypt(jsonBytes)
            val updated = expected.copy(
                payloadCiphertext = encrypted.ciphertext,
                payloadNonce = encrypted.nonce,
                updatedAt = now.toString(),
            )
            val replaced = withContext(NonCancellable) {
                sessionStore.replaceIfMatches(expected, updated)
            }
            if (replaced) {
                PersistOutcome.Success(updated)
            } else {
                PersistOutcome.Failure(
                    QuotaError.Network(diagnosticsDigest = "antigravity_refresh_session_save_failed"),
                )
            }
        } catch (_: GeneralSecurityException) {
            PersistOutcome.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_refresh_session_save_failed"))
        } catch (_: IOException) {
            PersistOutcome.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_refresh_session_save_failed"))
        } catch (_: IllegalArgumentException) {
            PersistOutcome.Failure(QuotaError.Network(diagnosticsDigest = "antigravity_refresh_session_save_failed"))
        }

    private fun AntigravityQuotaClient.Result.toRefreshResult(
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult =
        when (this) {
            is AntigravityQuotaClient.Result.Failure -> ProviderRefreshResult.Failure(error)
            is AntigravityQuotaClient.Result.Success -> ProviderRefreshResult.Success(
                if (summary != null) {
                    AntigravityQuotaMapper.mapSummary(
                        dto = summary,
                        tier = tier,
                        localAccountId = account.localAccountId,
                        providerAccountId = account.providerAccountId,
                        fetchedAt = clock.instant(),
                        source = trigger.toSnapshotSource(),
                    )
                } else {
                    AntigravityQuotaMapper.map(
                        tier = tier,
                        models = models,
                        localAccountId = account.localAccountId,
                        providerAccountId = account.providerAccountId,
                        fetchedAt = clock.instant(),
                        source = trigger.toSnapshotSource(),
                    )
                },
            )
        }

    private sealed interface TokenRefreshOutcome {
        data class Success(
            val session: AntigravitySessionPayload,
            val envelope: ProviderSessionEnvelope,
        ) : TokenRefreshOutcome

        data class Failure(val error: QuotaError) : TokenRefreshOutcome
    }

    private sealed interface PersistOutcome {
        data class Success(val envelope: ProviderSessionEnvelope) : PersistOutcome
        data class Failure(val error: QuotaError) : PersistOutcome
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
        val ANTIGRAVITY_PROVIDER_ID = ProviderId("antigravity")
        private const val EXPIRY_SKEW_SECONDS = 60L
    }
}
