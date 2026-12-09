package com.kmnexus.codexmeter.providers.minimax.auth

import com.kmnexus.codexmeter.core.network.canonicalAllowedOrigin
import com.kmnexus.codexmeter.data.secure.PayloadCipher
import com.kmnexus.codexmeter.data.secure.ProviderSessionEnvelope
import com.kmnexus.codexmeter.domain.model.ProviderAccount
import com.kmnexus.codexmeter.domain.model.ProviderId
import com.kmnexus.codexmeter.domain.quota.QuotaSnapshot
import com.kmnexus.codexmeter.domain.quota.QuotaSnapshotSource
import com.kmnexus.codexmeter.providers.SessionImporter
import com.kmnexus.codexmeter.providers.ValidatedSessionImport
import com.kmnexus.codexmeter.providers.common.auth.toSafeImporterMessageKey
import com.kmnexus.codexmeter.providers.minimax.mapper.MiniMaxUsageMapper
import com.kmnexus.codexmeter.providers.minimax.network.MiniMaxUsageClient
import com.kmnexus.codexmeter.providers.minimax.session.MiniMaxSessionPayload
import java.time.Clock
import kotlinx.serialization.json.Json

class MiniMaxSessionImporter(
    private val usageClient: MiniMaxUsageClient,
    private val payloadCipher: PayloadCipher,
    private val clock: Clock = Clock.systemUTC(),
    internal val allowInsecureBaseUrlForTests: Boolean = false,
) : SessionImporter {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun importFromApiKey(
        apiKey: String,
        account: ProviderAccount,
        apiBaseUrl: String?,
    ): Result<ValidatedSessionImport> {
        val rawBaseUrl = apiBaseUrl ?: MiniMaxUsageClient.DEFAULT_BASE_URL
        val baseUrl = if (allowInsecureBaseUrlForTests) {
            rawBaseUrl
        } else {
            canonicalAllowedOrigin(rawBaseUrl, MiniMaxUsageClient.ALLOWED_ORIGINS)
                ?: return Result.failure(RuntimeException("error_network"))
        }
        val usageResult = usageClient.fetchUsage(apiKey, baseUrl)

        return when (usageResult) {
            is MiniMaxUsageClient.Result.Failure ->
                Result.failure(RuntimeException(usageResult.error.toSafeImporterMessageKey()))

            is MiniMaxUsageClient.Result.Success -> {
                val now = clock.instant()
                val payload = MiniMaxSessionPayload(apiKey = apiKey, apiBaseUrl = baseUrl)
                val jsonBytes = json.encodeToString(
                    MiniMaxSessionPayload.serializer(),
                    payload,
                ).encodeToByteArray()

                val encrypted = payloadCipher.encrypt(jsonBytes)
                val envelope = ProviderSessionEnvelope(
                    providerId = MINIMAX_PROVIDER_ID.value,
                    localAccountId = account.localAccountId.value,
                    providerAccountId = account.providerAccountId?.value,
                    schemaVersion = 1,
                    payloadCiphertext = encrypted.ciphertext,
                    payloadNonce = encrypted.nonce,
                    createdAt = now.toString(),
                    updatedAt = now.toString(),
                )

                val snapshot = MiniMaxUsageMapper.map(
                    dto = usageResult.dto,
                    localAccountId = account.localAccountId,
                    providerAccountId = account.providerAccountId,
                    fetchedAt = now,
                    source = QuotaSnapshotSource.ApiKeyImport,
                )

                Result.success(ValidatedSessionImport(snapshot, envelope))
            }
        }
    }

    override suspend fun importFromCookie(
        cookieJson: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("MiniMax does not support cookie auth"),
        )

    override suspend fun importFromOAuthPkce(
        code: String,
        verifier: String,
        redirectUri: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("MiniMax does not support OAuth PKCE auth"),
        )

    private companion object {
        val MINIMAX_PROVIDER_ID = ProviderId("minimax")
    }
}
