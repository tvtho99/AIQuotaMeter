package com.kmnexus.quotameter.providers.cursor

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.providers.cursor.auth.CursorSessionRenewer
import com.kmnexus.quotameter.providers.cursor.auth.isCursorSessionRenewalDue
import com.kmnexus.quotameter.providers.cursor.mapper.CursorUsageMapper
import com.kmnexus.quotameter.providers.cursor.network.CursorUsageClient
import com.kmnexus.quotameter.providers.cursor.session.CursorSessionPayload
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

class CursorRefreshProvider(
    private val client: CursorUsageClient,
    private val sessionStore: SecureSessionStore,
    private val payloadCipher: PayloadCipher,
    private val clock: Clock = Clock.systemUTC(),
    private val sessionRenewer: CursorSessionRenewer? = null,
) : RefreshProvider {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun refresh(
        account: ProviderAccount,
        trigger: RefreshTrigger,
    ): ProviderRefreshResult {
        val envelope = sessionStore.load(account.providerId.value, account.localAccountId.value)
            ?: return ProviderRefreshResult.Failure(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "cursor_session_missing"),
            )
        val session = decodeSession(envelope)
            ?: return ProviderRefreshResult.Failure(
                QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "cursor_session_decode_failed"),
            )
        val activeCookie = when (val prepared = prepareSessionCookie(session, envelope)) {
            is PreparedSession.Failed -> return ProviderRefreshResult.Failure(prepared.error)
            is PreparedSession.Ready -> prepared.cookieValue
        }
        return when (val result = client.fetchUsage(activeCookie)) {
            is CursorUsageClient.Result.Failure -> ProviderRefreshResult.Failure(result.error)
            is CursorUsageClient.Result.Success -> ProviderRefreshResult.Success(
                CursorUsageMapper.map(
                    dto = result.dto,
                    localAccountId = account.localAccountId,
                    providerAccountId = account.providerAccountId,
                    fetchedAt = clock.instant(),
                    source = trigger.toSnapshotSource(),
                ),
            )
        }
    }

    private suspend fun prepareSessionCookie(
        session: CursorSessionPayload,
        envelope: ProviderSessionEnvelope,
    ): PreparedSession {
        val renewer = sessionRenewer
        val now = clock.instant()
        val due = renewer != null && isCursorSessionRenewalDue(session.cookieValue, now.toEpochMilli())
        return if (!due || renewer == null) {
            PreparedSession.Ready(session.cookieValue)
        } else {
            when (val outcome = renewer.renew(session.cookieValue)) {
                CursorSessionRenewer.RenewalResult.Ended -> PreparedSession.Failed(
                    QuotaError.AuthRequired(httpStatus = null, diagnosticsDigest = "cursor_session_ended"),
                )
                CursorSessionRenewer.RenewalResult.Unavailable -> PreparedSession.Ready(session.cookieValue)
                is CursorSessionRenewer.RenewalResult.Renewed -> {
                    val updatedSession = session.copy(cookieValue = outcome.sessionToken)
                    val saveError = persist(updatedSession, envelope, now)
                    saveError?.let(PreparedSession::Failed) ?: PreparedSession.Ready(outcome.sessionToken)
                }
            }
        }
    }

    private suspend fun persist(
        session: CursorSessionPayload,
        previous: ProviderSessionEnvelope,
        now: Instant,
    ): QuotaError? =
        try {
            val jsonBytes = json.encodeToString(CursorSessionPayload.serializer(), session).encodeToByteArray()
            val encrypted = payloadCipher.encrypt(jsonBytes)
            val updated = previous.copy(
                payloadCiphertext = encrypted.ciphertext,
                payloadNonce = encrypted.nonce,
                updatedAt = now.toString(),
            )
            val replaced = withContext(NonCancellable) {
                sessionStore.replaceIfMatches(previous, updated)
            }
            if (replaced) null else QuotaError.Network(diagnosticsDigest = "cursor_refresh_session_save_failed")
        } catch (_: GeneralSecurityException) {
            QuotaError.Network(diagnosticsDigest = "cursor_refresh_session_save_failed")
        } catch (_: IOException) {
            QuotaError.Network(diagnosticsDigest = "cursor_refresh_session_save_failed")
        } catch (_: IllegalArgumentException) {
            QuotaError.Network(diagnosticsDigest = "cursor_refresh_session_save_failed")
        }

    private fun decodeSession(envelope: ProviderSessionEnvelope): CursorSessionPayload? =
        try {
            json.decodeFromString<CursorSessionPayload>(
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

    private sealed interface PreparedSession {
        data class Ready(val cookieValue: String) : PreparedSession
        data class Failed(val error: QuotaError) : PreparedSession
    }

    private fun RefreshTrigger.toSnapshotSource(): QuotaSnapshotSource = when (this) {
        RefreshTrigger.AppOpen -> QuotaSnapshotSource.AppOpenRefresh
        RefreshTrigger.Manual -> QuotaSnapshotSource.ManualRefresh
        RefreshTrigger.Widget -> QuotaSnapshotSource.WidgetRefresh
        RefreshTrigger.ImportValidation -> QuotaSnapshotSource.CookieAuth
        RefreshTrigger.AccountSwitch -> QuotaSnapshotSource.ManualRefresh
        RefreshTrigger.Periodic -> QuotaSnapshotSource.BackgroundRefresh
    }

    companion object {
        val CURSOR_PROVIDER_ID = ProviderId("cursor")
    }
}
