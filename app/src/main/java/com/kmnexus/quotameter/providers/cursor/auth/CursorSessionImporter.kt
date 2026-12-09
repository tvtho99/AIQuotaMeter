package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.providers.SessionImporter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import com.kmnexus.quotameter.providers.common.auth.toSafeImporterMessageKey
import com.kmnexus.quotameter.providers.cursor.mapper.CursorUsageMapper
import com.kmnexus.quotameter.providers.cursor.network.CursorUsageClient
import com.kmnexus.quotameter.providers.cursor.session.CursorSessionPayload
import java.time.Clock
import kotlinx.serialization.json.Json

class CursorSessionImporter(
    private val usageClient: CursorUsageClient,
    private val payloadCipher: PayloadCipher,
    private val clock: Clock = Clock.systemUTC(),
) : SessionImporter {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun importFromCookie(
        cookieJson: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> {
        val usageResult = usageClient.fetchUsage(cookieJson)

        return when (usageResult) {
            is CursorUsageClient.Result.Failure ->
                Result.failure(RuntimeException(usageResult.error.toSafeImporterMessageKey()))

            is CursorUsageClient.Result.Success -> {
                val now = clock.instant()
                val payload = CursorSessionPayload(cookieJson)
                val jsonBytes = json.encodeToString(
                    CursorSessionPayload.serializer(),
                    payload,
                ).encodeToByteArray()

                val encrypted = payloadCipher.encrypt(jsonBytes)
                val envelope = ProviderSessionEnvelope(
                    providerId = CURSOR_PROVIDER_ID.value,
                    localAccountId = account.localAccountId.value,
                    providerAccountId = account.providerAccountId?.value,
                    schemaVersion = 1,
                    payloadCiphertext = encrypted.ciphertext,
                    payloadNonce = encrypted.nonce,
                    createdAt = now.toString(),
                    updatedAt = now.toString(),
                )

                val snapshot = CursorUsageMapper.map(
                    dto = usageResult.dto,
                    localAccountId = account.localAccountId,
                    providerAccountId = account.providerAccountId,
                    fetchedAt = now,
                    source = QuotaSnapshotSource.CookieAuth,
                )

                Result.success(ValidatedSessionImport(snapshot, envelope))
            }
        }
    }

    override suspend fun importFromApiKey(
        apiKey: String,
        account: ProviderAccount,
        apiBaseUrl: String?,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("Cursor does not support API key auth"),
        )

    override suspend fun importFromOAuthPkce(
        code: String,
        verifier: String,
        redirectUri: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("Cursor does not support OAuth PKCE auth"),
        )

    private companion object {
        val CURSOR_PROVIDER_ID = ProviderId("cursor")
    }
}
