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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class HomeProviderRefreshCoordinatorUseCaseTest {
    private val fixedNow = Instant.parse("2026-05-23T12:00:00Z")

    @Test
    fun `refreshes all manually refreshable accounts across all providers while returning target provider states`() =
        runTest {
            withFixture { db, provider, useCase ->
                db.providerAccountDao().upsert(accountEntity("ag-1", "antigravity", "Alpha", "active"))
                db.providerAccountDao().upsert(accountEntity("ag-2", "antigravity", "Beta", "needs_reauth"))
                db.providerAccountDao().upsert(accountEntity("ag-disabled", "antigravity", "Disabled", "disabled"))
                db.providerAccountDao().upsert(accountEntity("ag-deleted", "antigravity", "Deleted", "deleted"))
                db.providerAccountDao().upsert(accountEntity("codex-1", "codex", "Codex Main", "active"))
                db.providerAccountDao().upsert(accountEntity("claude-1", "claude", "Claude Backup", "needs_reauth"))
                db.providerAccountDao().upsert(accountEntity("deepseek-disabled", "deepseek", "DS Off", "disabled"))

                val states = useCase.refreshProviderStates(ProviderId("antigravity"))

                assertEquals(
                    setOf("ag-1", "ag-2", "codex-1", "claude-1"),
                    provider.refreshedAccountIds.toSet(),
                )
                assertEquals(List(4) { RefreshTrigger.Manual }, provider.triggers)
                assertEquals(
                    listOf("ag-1", "ag-2", "ag-disabled"),
                    states.map { it.account?.localAccountId?.value },
                )
                assertEquals(
                    CurrentQuotaStatus.Fresh,
                    states.first { it.account?.localAccountId?.value == "ag-1" }.status,
                )
                assertNotNull(db.quotaSnapshotDao().getLatestForAccount("codex", "codex-1"))
                assertNotNull(db.quotaSnapshotDao().getLatestForAccount("claude", "claude-1"))
                assertNull(db.quotaSnapshotDao().getLatestForAccount("deepseek", "deepseek-disabled"))
            }
        }

    private suspend fun withFixture(
        block: suspend (
            QuotaMeterDatabase,
            RecordingRefreshProvider,
            HomeProviderRefreshCoordinatorUseCase,
        ) -> Unit,
    ) {
        val db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            QuotaMeterDatabase::class.java,
        ).build()
        val provider = RecordingRefreshProvider()
        val clock = Clock.fixed(fixedNow, ZoneOffset.UTC)
        val attemptCounter = AtomicInteger(0)
        val refreshCoordinator = RefreshCoordinator(
            provider = provider,
            snapshotStore = RoomQuotaSnapshotStore(db.quotaSnapshotDao()),
            attemptStore = RoomRefreshAttemptStore(db.refreshAttemptDao()),
            attemptIdProvider = AttemptIdProvider { RefreshAttemptId("attempt-${attemptCounter.incrementAndGet()}") },
            clock = clock,
            stateGuard = VersionedStateGuard(),
        )
        val currentAccountReader = object : CurrentAccountReader {
            override suspend fun currentAccountSelection(): CurrentAccountSelection? = null
        }
        val stateRepository = CurrentQuotaStateRepository(
            currentAccountReader = currentAccountReader,
            providerAccountDao = db.providerAccountDao(),
            quotaSnapshotDao = db.quotaSnapshotDao(),
            refreshAttemptDao = db.refreshAttemptDao(),
            clock = clock,
        )
        val useCase = HomeProviderRefreshCoordinatorUseCase(
            currentAccountStore = CurrentQuotaRefreshAccountStore(
                currentAccountReader = currentAccountReader,
                providerAccountDao = db.providerAccountDao(),
            ),
            refreshRunner = MultiAccountRefreshRunner(refreshCoordinator = refreshCoordinator),
            providerQuotaStatesLoader = stateRepository,
        )
        try {
            block(db, provider, useCase)
        } finally {
            db.close()
        }
    }

    private inner class RecordingRefreshProvider : RefreshProvider {
        val refreshedAccountIds = mutableListOf<String>()
        val triggers = mutableListOf<RefreshTrigger>()

        override suspend fun refresh(account: ProviderAccount, trigger: RefreshTrigger): ProviderRefreshResult {
            synchronized(this) {
                refreshedAccountIds += account.localAccountId.value
                triggers += trigger
            }
            return ProviderRefreshResult.Success(
                QuotaSnapshot(
                    snapshotId = SnapshotId("snap-${account.localAccountId.value}"),
                    providerId = account.providerId,
                    localAccountId = account.localAccountId,
                    providerAccountId = account.providerAccountId,
                    fetchedAt = fixedNow,
                    source = QuotaSnapshotSource.ManualRefresh,
                    planType = "pro",
                    windows = listOf(
                        QuotaWindow(
                            windowId = QuotaWindowId("five_hour"),
                            titleKey = "quota_window_five_hour",
                            usedPercent = 25,
                            resetAt = fixedNow.plusSeconds(3_600),
                            limitWindowSeconds = 18_000,
                            isPrimaryCandidate = true,
                            availability = QuotaWindowAvailability.Available,
                        ),
                    ),
                    credits = null,
                    responseDigest = "safe-digest",
                ),
            )
        }
    }

    private fun accountEntity(
        localId: String,
        providerId: String,
        displayName: String,
        status: String,
    ) = ProviderAccountEntity(
        localAccountId = localId,
        providerId = providerId,
        providerAccountId = "remote-$localId",
        displayName = displayName,
        avatarInitial = displayName.first().uppercase(),
        avatarColorKey = localId,
        status = status,
        createdAt = fixedNow.minusSeconds(600).toEpochMilli(),
        updatedAt = fixedNow.minusSeconds(300).toEpochMilli(),
        lastSuccessfulRefreshAt = null,
    )
}
