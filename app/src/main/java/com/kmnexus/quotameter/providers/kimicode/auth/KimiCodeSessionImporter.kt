package com.kmnexus.quotameter.providers.kimicode.auth

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.providers.SessionImporter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import com.kmnexus.quotameter.providers.common.auth.toSafeImporterMessageKey
import com.kmnexus.quotameter.providers.kimicode.mapper.KimiCodeUsageMapper
import com.kmnexus.quotameter.providers.kimicode.network.KimiCodeUsageClient
import com.kmnexus.quotameter.providers.kimicode.session.KimiCodeSessionPayload
import java.time.Clock
import kotlinx.serialization.json.Json

class KimiCodeSessionImporter(
    private val usageClient: KimiCodeUsageClient,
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
        val rawBaseUrl = apiBaseUrl ?: KimiCodeUsageClient.DEFAULT_BASE_URL
        val baseUrl = if (allowInsecureBaseUrlForTests) {
            rawBaseUrl
        } else {
            KimiCodeUsageClient.canonicalBaseUrl(rawBaseUrl)
                ?: return Result.failure(RuntimeException("error_network"))
        }
        val usageResult = usageClient.fetchUsage(apiKey, baseUrl)

        return when (usageResult) {
            is KimiCodeUsageClient.Result.Failure ->
                Result.failure(RuntimeException(usageResult.error.toSafeImporterMessageKey()))

            is KimiCodeUsageClient.Result.Success -> {
                val now = clock.instant()
                val payload = KimiCodeSessionPayload(apiKey = apiKey, apiBaseUrl = baseUrl)
                val jsonBytes = json.encodeToString(
                    KimiCodeSessionPayload.serializer(),
                    payload,
                ).encodeToByteArray()

                val encrypted = payloadCipher.encrypt(jsonBytes)
                val envelope = ProviderSessionEnvelope(
                    providerId = KIMI_CODE_PROVIDER_ID.value,
                    localAccountId = account.localAccountId.value,
                    providerAccountId = account.providerAccountId?.value,
                    schemaVersion = 1,
                    payloadCiphertext = encrypted.ciphertext,
                    payloadNonce = encrypted.nonce,
                    createdAt = now.toString(),
                    updatedAt = now.toString(),
                )

                val snapshot = KimiCodeUsageMapper.map(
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
            UnsupportedOperationException("Kimi Code does not support cookie auth"),
        )

    override suspend fun importFromOAuthPkce(
        code: String,
        verifier: String,
        redirectUri: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("Kimi Code does not support OAuth PKCE auth"),
        )

    private companion object {
        val KIMI_CODE_PROVIDER_ID = ProviderId("kimi_code")
    }
}
