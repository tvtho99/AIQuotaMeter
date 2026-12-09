package com.kmnexus.quotameter.domain.auth

import androidx.room.Room
import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.data.preferences.CurrentAccountSelection
import com.kmnexus.quotameter.data.preferences.CurrentAccountStore
import com.kmnexus.quotameter.data.repository.toEntity
import com.kmnexus.quotameter.data.secure.FakeSecureSessionStore
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.notification.NotificationTargetBoundary
import com.kmnexus.quotameter.providers.SessionImportRouter
import com.kmnexus.quotameter.providers.SessionImporter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric SDK 36 currently requires Java 21, while this project is pinned to Java 17.
@Config(sdk = [35])
class SessionLoginUseCaseTest {

    private val providerId = ProviderId("deepseek")
    private val fixedClock = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC)

    private val successImporter = object : SessionImporter {
        override suspend fun importFromApiKey(
            apiKey: String,
            account: ProviderAccount,
            apiBaseUrl: String?,
        ): Result<ValidatedSessionImport> = Result.success(
            ValidatedSessionImport(snapshot(account.localAccountId), envelope(account)),
        )

        override suspend fun importFromCookie(
            cookieJson: String,
            account: ProviderAccount,
        ) = Result.failure<ValidatedSessionImport>(UnsupportedOperationException())

        override suspend fun importFromOAuthPkce(
            code: String,
            verifier: String,
            redirectUri: String,
            account: ProviderAccount,
        ) = Result.failure<ValidatedSessionImport>(UnsupportedOperationException())
    }

    // --- "first account becomes current" ----------------------------------------------------

    @Test
    fun `first imported account becomes the current account`() = runTest {
        withUseCase(initialSelection = null) { useCase, store, _ ->
            val result = useCase.importApiKey(
                providerId = providerId,
                providerDisplayName = "DeepSeek",
                apiKey = "sk-first",
            )

            assert(result.isSuccess)
            // The store must have received an updateCurrentAccountSelection write.
            assertEquals(providerId, store.selection?.providerId)
        }
    }

    // --- "subsequent account must NOT steal current" ----------------------------------------

    @Test
    fun `second imported account does not replace the current account`() = runTest {
        val existing = CurrentAccountSelection(
            providerId = ProviderId("codex"),
            localAccountId = LocalAccountId("local-already-set"),
        )
        withUseCase(initialSelection = existing) { useCase, store, _ ->
            val result = useCase.importApiKey(
                providerId = providerId,
                providerDisplayName = "DeepSeek",
                apiKey = "sk-second",
            )

            assert(result.isSuccess)
            // Selection must be unchanged — still pointing at the pre-existing account.
            assertEquals(existing, store.selection)
        }
    }

    // --- re-login binds to the existing account ---------------------------------------------

    @Test
    fun `relogin overwrites the existing account in place without creating a duplicate`() = runTest {
        withUseCase(initialSelection = null) { useCase, store, database ->
            val first = useCase.importApiKey(
                providerId = providerId,
                providerDisplayName = "DeepSeek",
                apiKey = "sk-first",
                label = "My DeepSeek",
            ).getOrThrow()
            // Simulate the account having gone stale.
            database.providerAccountDao().updateStatus(
                providerId = providerId.value,
                localAccountId = first.localAccountId.value,
                status = "needs_reauth",
                updatedAt = 0L,
            )
            val selectionBefore = store.selection

            val result = useCase.reloginApiKey(localAccountId = first.localAccountId, apiKey = "sk-renewed")

            assert(result.isSuccess)
            val accounts = database.providerAccountDao().listByProvider(providerId.value)
            assertEquals(1, accounts.size)
            val rebound = accounts.single()
            assertEquals(first.localAccountId.value, rebound.localAccountId)
            assertEquals("My DeepSeek", rebound.displayName)
            assertEquals("active", rebound.status)
            // Re-login never changes which account is current.
            assertEquals(selectionBefore, store.selection)
        }
    }

    @Test
    fun `relogin fails when the target account no longer exists`() = runTest {
        withUseCase(initialSelection = null) { useCase, _, _ ->
            val result = useCase.reloginApiKey(
                localAccountId = LocalAccountId("deepseek-missing"),
                apiKey = "sk-renewed",
            )

            assert(result.isFailure)
        }
    }

    @Test
    fun `import sanitizes control characters and bounds display name length`() = runTest {
        withUseCase(initialSelection = null) { useCase, _, _ ->
            val rawLabel = "  My\u0000\n" + "a".repeat(120)
            val saved = useCase.importApiKey(
                providerId = providerId,
                providerDisplayName = "DeepSeek",
                apiKey = "sk-first",
                label = rawLabel,
            ).getOrThrow()

            assertEquals(80, saved.displayName.length)
            assert(saved.displayName.startsWith("Mya"))
            assert(saved.displayName.none { it.isISOControl() })
        }
    }

    @Test
    fun `relogin rejects mismatched provider account id`() = runTest {
        val mismatchedImporter = object : SessionImporter by successImporter {
            override suspend fun importFromApiKey(
                apiKey: String,
                account: ProviderAccount,
                apiBaseUrl: String?,
            ): Result<ValidatedSessionImport> = Result.success(
                ValidatedSessionImport(
                    snapshot(account.localAccountId).copy(providerAccountId = ProviderAccountId("other-sub")),
                    envelope(account).copy(providerAccountId = "other-sub"),
                ),
            )
        }
        withUseCase(initialSelection = null, importer = mismatchedImporter) { useCase, _, database ->
            val existing = ProviderAccount.createNew(
                localAccountId = LocalAccountId("deepseek-1"),
                providerId = providerId,
                providerAccountId = ProviderAccountId("expected-sub"),
                displayName = "DeepSeek",
                now = fixedClock.instant(),
            )
            database.providerAccountDao().upsert(existing.toEntity())

            val result = useCase.reloginApiKey(localAccountId = existing.localAccountId, apiKey = "sk-other")

            assert(result.isFailure)
            assertEquals("error_account_mismatch", result.exceptionOrNull()?.message)
        }
    }

    @Test
    fun `oauth pkce multi-account import stores distinct identities by email and deduplicates repeat login`() =
        runTest {
        val oauthProviderId = ProviderId("antigravity")
        val identities = ArrayDeque(
            listOf(
                Pair("sha256:alice", "alice@gmail.com"),
                Pair("sha256:bob", "bob@gmail.com"),
                Pair("sha256:alice", "alice@gmail.com"),
            ),
        )
        val oauthImporter = object : SessionImporter by successImporter {
            override suspend fun importFromOAuthPkce(
                code: String,
                verifier: String,
                redirectUri: String,
                account: ProviderAccount,
            ): Result<ValidatedSessionImport> {
                val (key, email) = identities.removeFirst()
                val pid = ProviderAccountId(key)
                return Result.success(
                    ValidatedSessionImport(
                        snapshot = snapshot(account.localAccountId).copy(
                            providerId = oauthProviderId,
                            providerAccountId = pid,
                        ),
                        sessionEnvelope = envelope(account).copy(
                            providerId = oauthProviderId.value,
                            providerAccountId = key,
                        ),
                        resolvedProviderAccountId = pid,
                        resolvedDisplayName = email,
                    ),
                )
            }
        }
        withUseCase(
            initialSelection = null,
            provider = oauthProviderId,
            importer = oauthImporter,
        ) { useCase, store, database ->
            val alice = useCase.importOAuthPkce(
                providerId = oauthProviderId,
                providerDisplayName = "Antigravity",
                code = "code-1",
                verifier = "v1",
                redirectUri = "http://127.0.0.1:1001/callback",
            ).getOrThrow()
            val bob = useCase.importOAuthPkce(
                providerId = oauthProviderId,
                providerDisplayName = "Antigravity",
                code = "code-2",
                verifier = "v2",
                redirectUri = "http://127.0.0.1:1002/callback",
            ).getOrThrow()

            // Rename Alice to verify duplicate re-import preserves custom display name.
            database.providerAccountDao().updateDisplayName(
                providerId = oauthProviderId.value,
                localAccountId = alice.localAccountId.value,
                displayName = "Work Antigravity",
                avatarInitial = "W",
                updatedAt = fixedClock.instant().toEpochMilli(),
            )

            val aliceAgain = useCase.importOAuthPkce(
                providerId = oauthProviderId,
                providerDisplayName = "Antigravity",
                code = "code-3",
                verifier = "v3",
                redirectUri = "http://127.0.0.1:1003/callback",
            ).getOrThrow()

            val allAccounts = database.providerAccountDao().listByProvider(oauthProviderId.value)
            assertEquals(2, allAccounts.size)
            assertEquals("alice@gmail.com", alice.displayName)
            assertEquals("bob@gmail.com", bob.displayName)
            assertEquals(alice.localAccountId, aliceAgain.localAccountId)
            assertEquals("Work Antigravity", aliceAgain.displayName)
            assertEquals(alice.localAccountId, store.selection?.localAccountId)
        }
    }

    @Test
    fun `legacy relogin rejects identity already owned by another account`() = runTest {
        val oauthProviderId = ProviderId("antigravity")
        val collidingImporter = object : SessionImporter by successImporter {
            override suspend fun importFromOAuthPkce(
                code: String,
                verifier: String,
                redirectUri: String,
                account: ProviderAccount,
            ): Result<ValidatedSessionImport> {
                val pid = ProviderAccountId("sha256:bob")
                return Result.success(
                    ValidatedSessionImport(
                        snapshot = snapshot(account.localAccountId).copy(
                            providerId = oauthProviderId,
                            providerAccountId = pid,
                        ),
                        sessionEnvelope = envelope(account).copy(
                            providerId = oauthProviderId.value,
                            providerAccountId = pid.value,
                        ),
                        resolvedProviderAccountId = pid,
                        resolvedDisplayName = "bob@gmail.com",
                    ),
                )
            }
        }
        withUseCase(
            initialSelection = null,
            provider = oauthProviderId,
            importer = collidingImporter,
        ) { useCase, _, database ->
            val legacyAccount = ProviderAccount.createNew(
                localAccountId = LocalAccountId("antigravity-legacy"),
                providerId = oauthProviderId,
                providerAccountId = null,
                displayName = "Antigravity",
                now = fixedClock.instant(),
            )
            val existingBob = ProviderAccount.createNew(
                localAccountId = LocalAccountId("antigravity-bob"),
                providerId = oauthProviderId,
                providerAccountId = ProviderAccountId("sha256:bob"),
                displayName = "bob@gmail.com",
                now = fixedClock.instant(),
            )
            database.providerAccountDao().upsert(legacyAccount.toEntity())
            database.providerAccountDao().upsert(existingBob.toEntity())

            val result = useCase.reloginOAuthPkce(
                localAccountId = legacyAccount.localAccountId,
                code = "code",
                verifier = "v",
                redirectUri = "http://127.0.0.1:1004/callback",
            )

            assert(result.isFailure)
            assertEquals("error_account_mismatch", result.exceptionOrNull()?.message)
        }
    }

    // --- helpers ----------------------------------------------------------------------------

    private suspend fun withUseCase(
        initialSelection: CurrentAccountSelection?,
        provider: ProviderId = providerId,
        importer: SessionImporter = successImporter,
        block: suspend (SessionLoginUseCase, RecordingCurrentAccountStore, QuotaMeterDatabase) -> Unit,
    ) {
        val database = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            QuotaMeterDatabase::class.java,
        ).build()
        val store = RecordingCurrentAccountStore(initialSelection)
        val router = SessionImportRouter(mapOf(provider to importer))
        val useCase = SessionLoginUseCase(
            importRouter = router,
            database = database,
            accountDao = database.providerAccountDao(),
            snapshotDao = database.quotaSnapshotDao(),
            currentAccountStore = store,
            stateGuard = VersionedStateGuard(),
            clock = fixedClock,
            notificationTargetBoundary = NotificationTargetBoundary(),
            secureSessionStore = FakeSecureSessionStore(),
        )
        try {
            block(useCase, store, database)
        } finally {
            database.close()
        }
    }

    private fun envelope(account: ProviderAccount): ProviderSessionEnvelope =
        ProviderSessionEnvelope(
            providerId = providerId.value,
            localAccountId = account.localAccountId.value,
            providerAccountId = account.providerAccountId?.value,
            schemaVersion = 1,
            payloadCiphertext = byteArrayOf(1),
            payloadNonce = byteArrayOf(2),
            createdAt = "fixture",
            updatedAt = "fixture",
        )

    private fun snapshot(localAccountId: LocalAccountId): QuotaSnapshot =
        QuotaSnapshot(
            snapshotId = SnapshotId("${localAccountId.value}:snap"),
            providerId = providerId,
            localAccountId = localAccountId,
            providerAccountId = null,
            fetchedAt = fixedClock.instant(),
            source = QuotaSnapshotSource.ApiKeyImport,
            planType = null,
            windows = emptyList(),
            credits = null,
            responseDigest = null,
        )

    /**
     * A fake [CurrentAccountStore] that records every write.
     * Reads always return the value last written (or the initial value).
     */
    private class RecordingCurrentAccountStore(
        initial: CurrentAccountSelection?,
    ) : CurrentAccountStore {
        var selection: CurrentAccountSelection? = initial
            private set

        /** How many times [updateCurrentAccountSelection] was called. */
        var writeCount: Int = 0
            private set

        override suspend fun currentAccountSelection(): CurrentAccountSelection? = selection

        override suspend fun updateCurrentAccountSelection(selection: CurrentAccountSelection?) {
            this.selection = selection
            writeCount++
        }
    }
}
