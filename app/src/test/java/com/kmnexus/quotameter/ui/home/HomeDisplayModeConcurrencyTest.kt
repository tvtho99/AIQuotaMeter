package com.kmnexus.quotameter.ui.home

import com.kmnexus.quotameter.domain.account.AccountListResult
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferenceStore
import com.kmnexus.quotameter.domain.home.HomeDisplayPreferences
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.CurrentQuotaFreshness
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.quota.CurrentQuotaStatus
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeDisplayModeConcurrencyTest {
    private val now = Instant.parse("2026-05-23T12:00:00Z")
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `rapid provider switches serialize preference writes so final provider wins`() = runTest {
        val firstWriteStarted = CompletableDeferred<Unit>()
        val releaseFirstWrite = CompletableDeferred<Unit>()
        val writtenProviders = mutableListOf<ProviderId?>()
        val preferenceStore = object : HomeDisplayPreferenceStore {
            var current = HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("codex"),
            )

            override suspend fun homeDisplayPreferences(): HomeDisplayPreferences = current

            override suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences) {
                if (preferences.selectedProviderId == ProviderId("claude")) {
                    withContext(NonCancellable) {
                        firstWriteStarted.complete(Unit)
                        releaseFirstWrite.await()
                        current = preferences
                        writtenProviders += preferences.selectedProviderId
                    }
                } else {
                    current = preferences
                    writtenProviders += preferences.selectedProviderId
                }
            }
        }
        val codex = providerAccount("codex-1", "codex", "Codex")
        val claude = providerAccount("claude-1", "claude", "Claude")
        val ag = providerAccount("ag-1", "antigravity", "Antigravity")
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codex) },
            accountListUseCase = AccountListUseCase {
                AccountListResult(listOf(codex, claude, ag), codex.localAccountId)
            },
            displayPreferenceStore = preferenceStore,
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader { providerId ->
                when (providerId.value) {
                    "codex" -> listOf(quotaState(codex))
                    "claude" -> listOf(quotaState(claude))
                    "antigravity" -> listOf(quotaState(ag))
                    else -> emptyList()
                }
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()

        viewModel.selectProvider(ProviderId("claude"))
        runCurrent()
        assertTrue(firstWriteStarted.isCompleted)

        viewModel.selectProvider(ProviderId("antigravity"))
        runCurrent()
        releaseFirstWrite.complete(Unit)
        advanceUntilIdle()

        assertEquals(ProviderId("antigravity"), preferenceStore.current.selectedProviderId)
        assertEquals(listOf(ProviderId("claude"), ProviderId("antigravity")), writtenProviders)
        assertEquals(ProviderId("antigravity"), viewModel.uiState.value.providerOverview?.providerId)
    }

    @Test
    fun `provider overview load failure emits fallback overview instead of hanging on loading`() = runTest {
        val codex = providerAccount("codex-1", "codex", "Codex")
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codex) },
            accountListUseCase = AccountListUseCase {
                AccountListResult(listOf(codex), codex.localAccountId)
            },
            displayPreferenceStore = object : HomeDisplayPreferenceStore {
                override suspend fun homeDisplayPreferences(): HomeDisplayPreferences =
                    HomeDisplayPreferences(
                        displayMode = HomeDisplayMode.ProviderAccounts,
                        selectedProviderId = ProviderId("codex"),
                    )

                override suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences) = Unit
            },
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader {
                throw IllegalStateException("db unavailable")
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()

        val overview = viewModel.uiState.value.providerOverview
        assertNotNull(overview)
        assertEquals(HomeContentStatus.NoData, overview!!.contentStatus)
        assertTrue(overview.accounts.isEmpty())
    }

    @Test
    fun `cancelled refresh finally block does not clear refreshing flag of newer refresh`() = runTest {
        val firstRefreshStarted = CompletableDeferred<Unit>()
        val releaseFirstRefreshCleanup = CompletableDeferred<Unit>()
        val secondRefreshRelease = CompletableDeferred<Unit>()
        val codex = providerAccount("codex-1", "codex", "Codex")
        val ag = providerAccount("ag-1", "antigravity", "AG")
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codex) },
            accountListUseCase = AccountListUseCase {
                AccountListResult(listOf(codex, ag), codex.localAccountId)
            },
            displayPreferenceStore = object : HomeDisplayPreferenceStore {
                var current = HomeDisplayPreferences(
                    displayMode = HomeDisplayMode.ProviderAccounts,
                    selectedProviderId = ProviderId("codex"),
                )

                override suspend fun homeDisplayPreferences(): HomeDisplayPreferences = current

                override suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences) {
                    current = preferences
                }
            },
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader { providerId ->
                if (providerId == ProviderId("codex")) listOf(quotaState(codex)) else listOf(quotaState(ag))
            },
            providerRefreshUseCase = HomeProviderRefreshUseCase { providerId ->
                if (providerId == ProviderId("codex")) {
                    try {
                        firstRefreshStarted.complete(Unit)
                        CompletableDeferred<Unit>().await()
                    } finally {
                        withContext(NonCancellable) {
                            releaseFirstRefreshCleanup.await()
                        }
                    }
                    listOf(quotaState(codex))
                } else {
                    secondRefreshRelease.await()
                    listOf(quotaState(ag))
                }
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()

        viewModel.refreshNow()
        runCurrent()
        assertTrue(firstRefreshStarted.isCompleted)
        assertTrue(viewModel.uiState.value.isRefreshing)

        viewModel.selectProvider(ProviderId("antigravity"))
        runCurrent()
        viewModel.refreshNow()
        runCurrent()
        assertTrue(viewModel.uiState.value.isRefreshing)

        releaseFirstRefreshCleanup.complete(Unit)
        runCurrent()
        assertTrue(viewModel.uiState.value.isRefreshing)

        secondRefreshRelease.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isRefreshing)
    }

    @Test
    fun `loadCurrentState while manual refresh is active keeps refreshing indicator`() = runTest {
        val releaseRefresh = CompletableDeferred<Unit>()
        val codex = providerAccount("codex-1", "codex", "Codex")
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codex) },
            refreshUseCase = HomeRefreshUseCase {
                releaseRefresh.await()
                quotaState(codex)
            },
            accountListUseCase = AccountListUseCase {
                AccountListResult(listOf(codex), codex.localAccountId)
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()

        viewModel.refreshNow()
        runCurrent()
        assertTrue(viewModel.uiState.value.isRefreshing)

        viewModel.loadCurrentState()
        runCurrent()
        assertTrue(viewModel.uiState.value.isRefreshing)

        releaseRefresh.complete(Unit)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isRefreshing)
    }

    private fun providerAccount(id: String, providerId: String, name: String) =
        ProviderAccount.createNew(
            localAccountId = LocalAccountId(id),
            providerId = ProviderId(providerId),
            providerAccountId = ProviderAccountId("remote-$id"),
            displayName = name,
            now = now.minus(Duration.ofHours(1)),
        ).copy(status = AccountStatus.Active, lastSuccessfulRefreshAt = now.minus(Duration.ofMinutes(5)))

    private fun quotaState(account: ProviderAccount): CurrentQuotaState {
        val window = QuotaWindow(
            windowId = QuotaWindowId("five_hour"),
            titleKey = "quota_window_five_hour",
            usedPercent = 20,
            resetAt = now.plus(Duration.ofHours(4)),
            limitWindowSeconds = 18_000,
            isPrimaryCandidate = true,
            availability = QuotaWindowAvailability.Available,
        )
        return CurrentQuotaState(
            status = CurrentQuotaStatus.Fresh,
            freshness = CurrentQuotaFreshness.Fresh,
            account = account,
            snapshot = QuotaSnapshot(
                snapshotId = SnapshotId("snap-${account.localAccountId.value}"),
                providerId = account.providerId,
                localAccountId = account.localAccountId,
                providerAccountId = account.providerAccountId,
                fetchedAt = now.minus(Duration.ofMinutes(2)),
                source = QuotaSnapshotSource.ManualRefresh,
                planType = "plus",
                windows = listOf(window),
                credits = null,
                responseDigest = "safe-digest",
            ),
            latestAttempt = null,
            primaryWindow = window,
            secondaryWindows = emptyList(),
            primaryWindowCanAlert = true,
            error = null,
        )
    }
}
