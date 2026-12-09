package com.kmnexus.quotameter.providers.zai.auth

import com.kmnexus.quotameter.core.network.canonicalAllowedOrigin
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.providers.SessionImporter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import com.kmnexus.quotameter.providers.common.auth.toSafeImporterMessageKey
import com.kmnexus.quotameter.providers.zai.mapper.ZaiQuotaMapper
import com.kmnexus.quotameter.providers.zai.network.ZaiQuotaClient
import com.kmnexus.quotameter.providers.zai.session.ZaiSessionPayload
import java.time.Clock
import kotlinx.serialization.json.Json

class ZaiSessionImporter(
    private val client: ZaiQuotaClient,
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
        val rawBaseUrl = apiBaseUrl ?: ZaiQuotaClient.DEFAULT_BASE_URL
        val baseUrl = if (allowInsecureBaseUrlForTests) {
            rawBaseUrl
        } else {
            canonicalAllowedOrigin(rawBaseUrl, ZaiQuotaClient.ALLOWED_ORIGINS)
                ?: return Result.failure(RuntimeException("error_network"))
        }
        return when (val result = client.fetchQuota(apiKey, baseUrl)) {
            is ZaiQuotaClient.Result.Failure ->
                Result.failure(RuntimeException(result.error.toSafeImporterMessageKey()))
            is ZaiQuotaClient.Result.Success -> {
                val now = clock.instant()
                val nowStr = now.toString()

                val payload = ZaiSessionPayload(apiKey = apiKey, apiBaseUrl = baseUrl)
                val jsonBytes = json.encodeToString(ZaiSessionPayload.serializer(), payload)
                    .encodeToByteArray()

                val encrypted = payloadCipher.encrypt(jsonBytes)
                val envelope = ProviderSessionEnvelope(
                    providerId = account.providerId.value,
                    localAccountId = account.localAccountId.value,
                    providerAccountId = account.providerAccountId?.value,
                    schemaVersion = 1,
                    payloadCiphertext = encrypted.ciphertext,
                    payloadNonce = encrypted.nonce,
                    createdAt = nowStr,
                    updatedAt = nowStr,
                )

                val snapshot = ZaiQuotaMapper.map(
                    dto = result.dto,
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
        Result.failure(UnsupportedOperationException("Zai does not support cookie auth"))

    override suspend fun importFromOAuthPkce(
        code: String,
        verifier: String,
        redirectUri: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(UnsupportedOperationException("Zai does not support OAuth PKCE auth"))
}
