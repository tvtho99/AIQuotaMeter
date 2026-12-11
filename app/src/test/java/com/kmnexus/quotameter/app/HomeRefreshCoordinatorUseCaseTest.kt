package com.kmnexus.quotameter.app

import androidx.room.Room
import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.data.local.entity.ProviderAccountEntity
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.data.preferences.CurrentAccountSelection
import com.kmnexus.quotameter.data.repository.RoomQuotaSnapshotStore
import com.kmnexus.quotameter.data.repository.RoomRefreshAttemptStore
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.model.RefreshAttemptId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStatus
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.refresh.AttemptIdProvider
import com.kmnexus.quotameter.refresh.ExchangeRateRefresher
import com.kmnexus.quotameter.refresh.MultiAccountRefreshRunner
import com.kmnexus.quotameter.refresh.ProviderRefreshResult
import com.kmnexus.quotameter.refresh.RefreshCoordinator
import com.kmnexus.quotameter.refresh.RefreshProvider
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric SDK 36 currently requires Java 21, while this project is pinned to Java 17.
@Config(sdk = [35])
class HomeRefreshCoordinatorUseCaseTest {
    @Test
    fun `manual refresh refreshes all manually refreshable accounts across all providers with manual trigger`() =
        runTest {
            withUseCase { db, currentAccountReader, provider, exchangeRateRefresher, useCase ->
                db.providerAccountDao().upsert(account("local-1", "codex", "active"))
                db.providerAccountDao().upsert(account("ag-1", "antigravity", "active"))
                db.providerAccountDao().upsert(account("claude-1", "claude", "needs_reauth"))
                db.providerAccountDao().upsert(account("deepseek-1", "deepseek", "disabled"))
                db.providerAccountDao().upsert(account("grok-1", "grok", "deleted"))
                currentAccountReader.selection = CurrentAccountSelection(ProviderId("codex"), LocalAccountId("local-1"))

                val state = useCase.refreshCurrentState()

                assertEquals(setOf("local-1", "ag-1", "claude-1"), provider.refreshedAccountIds.toSet())
                assertEquals(List(3) { RefreshTrigger.Manual }, provider.triggers)
                assertEquals(1, exchangeRateRefresher.calls)
                assertEquals(CurrentQuotaStatus.Fresh, state.status)
                assertEquals("local-1", state.account?.localAccountId?.value)
                assertNotNull(db.quotaSnapshotDao().getLatestForAccount("antigravity", "ag-1"))
                assertNotNull(db.quotaSnapshotDao().getLatestForAccount("claude", "claude-1"))
                assertNull(db.quotaSnapshotDao().getLatestForAccount("deepseek", "deepseek-1"))
                assertNull(db.quotaSnapshotDao().getLatestForAccount("grok", "grok-1"))
            }
        }

    @Test
    fun `manual refresh isolates per-account provider exceptions so remaining accounts still refresh`() = runTest {
        withUseCase { db, currentAccountReader, provider, _, useCase ->
            db.providerAccountDao().upsert(account("local-1", "codex", "active"))
            db.providerAccountDao().upsert(account("ag-1", "antigravity", "active"))
            RoomQuotaSnapshotStore(db.quotaSnapshotDao()).save(
                snapshot(
                    localAccountId = "local-1",
                    providerId = "codex",
                    snapshotId = "prev-snap",
                    fetchedAt = Instant.parse("2026-05-23T11:30:00Z"),
                ),
            )
            currentAccountReader.selection = CurrentAccountSelection(ProviderId("codex"), LocalAccountId("local-1"))
            provider.exceptionsByAccount["local-1"] = IllegalStateException("store failed")

            val state = useCase.refreshCurrentState()

            assertNotNull(db.quotaSnapshotDao().getLatestForAccount("antigravity", "ag-1"))
            assertEquals("prev-snap", db.quotaSnapshotDao().getLatestForAccount("codex", "local-1")?.snapshotId)
            assertEquals("prev-snap", state.snapshot?.snapshotId?.value)
        }
    }

    @Test
    fun `manual refresh propagates state loader infrastructure exceptions`() = runTest {
        withUseCase { db, currentAccountReader, _, _, useCase ->
            db.providerAccountDao().upsert(account("local-1", "codex", "active"))
            currentAccountReader.exceptionToThrow = IllegalStateException("store failed")

            try {
                useCase.refreshCurrentState()
                fail("Expected infrastructure exception to propagate")
            } catch (exception: IllegalStateException) {
                assertEquals("store failed", exception.message)
            }
        }
    }

    private suspend fun withUseCase(
        block: suspend (
            QuotaMeterDatabase,
            InMemoryCurrentAccountReader,
            RecordingRefreshProvider,
            RecordingExchangeRateRefresher,
            HomeRefreshCoordinatorUseCase,
        ) -> Unit,
    ) {
        val db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            QuotaMeterDatabase::class.java,
        ).build()
        val currentAccountReader = InMemoryCurrentAccountReader()
        val provider = RecordingRefreshProvider()
        val exchangeRateRefresher = RecordingExchangeRateRefresher()
        val clock = Clock.fixed(Instant.parse("2026-05-23T12:00:00Z"), ZoneOffset.UTC)
        val attemptCounter = AtomicInteger(0)
        val refreshCoordinator = RefreshCoordinator(
            provider = provider,
            snapshotStore = RoomQuotaSnapshotStore(db.quotaSnapshotDao()),
            attemptStore = RoomRefreshAttemptStore(db.refreshAttemptDao()),
            attemptIdProvider = AttemptIdProvider { RefreshAttemptId("attempt-${attemptCounter.incrementAndGet()}") },
            clock = clock,
            stateGuard = VersionedStateGuard(),
        )
        val currentQuotaStateRepository = CurrentQuotaStateRepository(
            currentAccountReader = currentAccountReader,
            providerAccountDao = db.providerAccountDao(),
            quotaSnapshotDao = db.quotaSnapshotDao(),
            refreshAttemptDao = db.refreshAttemptDao(),
            clock = clock,
        )
        val useCase = HomeRefreshCoordinatorUseCase(
            currentAccountStore = CurrentQuotaRefreshAccountStore(
                currentAccountReader = currentAccountReader,
                providerAccountDao = db.providerAccountDao(),
            ),
            refreshRunner = MultiAccountRefreshRunner(
                refreshCoordinator = refreshCoordinator,
                exchangeRateRefresher = exchangeRateRefresher,
            ),
            currentQuotaStateLoader = currentQuotaStateRepository,
        )

        try {
            block(db, currentAccountReader, provider, exchangeRateRefresher, useCase)
        } finally {
            db.close()
        }
    }

    private class InMemoryCurrentAccountReader : CurrentAccountReader {
        var selection: CurrentAccountSelection? = null
        var exceptionToThrow: RuntimeException? = null

        override suspend fun currentAccountSelection(): CurrentAccountSelection? {
            exceptionToThrow?.let { throw it }
            return selection
        }
    }

    private class RecordingExchangeRateRefresher : ExchangeRateRefresher {
        var calls = 0

        override suspend fun refreshExchangeRates() {
            calls += 1
        }
    }

    private inner class RecordingRefreshProvider : RefreshProvider {
        val refreshedAccountIds = mutableListOf<String>()
        val triggers = mutableListOf<RefreshTrigger>()
        val exceptionsByAccount = mutableMapOf<String, RuntimeException>()

        override suspend fun refresh(account: ProviderAccount, trigger: RefreshTrigger): ProviderRefreshResult {
            synchronized(this) {
                refreshedAccountIds += account.localAccountId.value
                triggers += trigger
            }
            exceptionsByAccount[account.localAccountId.value]?.let { throw it }
            return ProviderRefreshResult.Success(
                snapshot(
                    localAccountId = account.localAccountId.value,
                    providerId = account.providerId.value,
                ),
            )
        }
    }

    private fun account(
        localId: String = "local-1",
        providerId: String = "codex",
        status: String = "active",
    ) = ProviderAccountEntity(
        localAccountId = localId,
        providerId = providerId,
        providerAccountId = "acct-$localId",
        displayName = "Account $localId",
        avatarInitial = localId.first().uppercase(),
        avatarColorKey = localId,
        status = status,
        createdAt = Instant.parse("2026-05-23T11:00:00Z").toEpochMilli(),
        updatedAt = Instant.parse("2026-05-23T11:30:00Z").toEpochMilli(),
        lastSuccessfulRefreshAt = null,
    )

    private fun snapshot(
        localAccountId: String = "local-1",
        providerId: String = "codex",
        snapshotId: String = "snapshot-$localAccountId",
        fetchedAt: Instant = Instant.parse("2026-05-23T12:00:00Z"),
    ) = QuotaSnapshot(
        snapshotId = SnapshotId(snapshotId),
        providerId = ProviderId(providerId),
        localAccountId = LocalAccountId(localAccountId),
        providerAccountId = ProviderAccountId("acct-$localAccountId"),
        fetchedAt = fetchedAt,
        source = QuotaSnapshotSource.ManualRefresh,
        planType = "plus",
        windows = listOf(
            QuotaWindow(
                windowId = QuotaWindowId("five_hour"),
                titleKey = "quota_window_five_hour",
                usedPercent = 62,
                resetAt = Instant.parse("2026-05-23T17:00:00Z"),
                limitWindowSeconds = 18_000,
                isPrimaryCandidate = true,
                availability = QuotaWindowAvailability.Available,
            ),
        ),
        credits = null,
        responseDigest = "safe-digest",
    )
}
