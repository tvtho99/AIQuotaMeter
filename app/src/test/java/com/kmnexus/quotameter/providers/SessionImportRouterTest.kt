package com.kmnexus.quotameter.providers

import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SessionImportRouterTest {
    private val testSnapshot = QuotaSnapshot(
        snapshotId = SnapshotId("s1"),
        providerId = ProviderId("deepseek"),
        localAccountId = LocalAccountId("a1"),
        providerAccountId = null,
        fetchedAt = Instant.EPOCH,
        source = QuotaSnapshotSource.ApiKeyImport,
        planType = null,
        windows = emptyList(),
        credits = null,
        responseDigest = null,
    )

    private val deepseekImporter = object : SessionImporter {
        override suspend fun importFromApiKey(
            apiKey: String,
            account: ProviderAccount,
            apiBaseUrl: String?,
        ) = Result.success(
            ValidatedSessionImport(
                snapshot = testSnapshot,
                sessionEnvelope = com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope(
                    providerId = "deepseek",
                    localAccountId = account.localAccountId.value,
                    providerAccountId = account.providerAccountId?.value,
                    schemaVersion = 1,
                    payloadCiphertext = byteArrayOf(1),
                    payloadNonce = byteArrayOf(2),
                    createdAt = "fixture",
                    updatedAt = "fixture",
                ),
            ),
        )
        override suspend fun importFromCookie(cookieJson: String, account: ProviderAccount) =
            Result.failure<ValidatedSessionImport>(UnsupportedOperationException())
        override suspend fun importFromOAuthPkce(
            code: String,
            verifier: String,
            redirectUri: String,
            account: ProviderAccount,
        ) = Result.failure<ValidatedSessionImport>(UnsupportedOperationException())
    }

    @Test
    fun routesToCorrectImporter() = runTest {
        val router = SessionImportRouter(mapOf(ProviderId("deepseek") to deepseekImporter))
        val account = ProviderAccount.createNew(
            LocalAccountId("a1"),
            ProviderId("deepseek"),
            null,
            "Test",
            Instant.EPOCH,
        )
        val result = router.importApiKey("sk-test", account)
        assertTrue(result.isSuccess)
    }

    @Test(expected = NoSuchElementException::class)
    fun missingProvider_throws() = runTest {
        val router = SessionImportRouter(emptyMap())
        val account = ProviderAccount.createNew(
            LocalAccountId("a1"),
            ProviderId("codex"),
            null,
            "Test",
            Instant.EPOCH,
        )
        router.importApiKey("sk-test", account)
    }
}
