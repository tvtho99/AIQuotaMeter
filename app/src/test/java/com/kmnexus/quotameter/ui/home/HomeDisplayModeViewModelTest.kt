package com.kmnexus.quotameter.ui.home

import com.kmnexus.quotameter.data.currency.ExchangeRateReader
import com.kmnexus.quotameter.domain.account.AccountListResult
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceReader
import com.kmnexus.quotameter.domain.currency.CurrencyPreferences
import com.kmnexus.quotameter.domain.currency.ExchangeRates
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
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeDisplayModeViewModelTest {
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
    fun `switching to provider mode persists preference and loads all accounts of selected provider`() = runTest {
        val preferenceStore = InMemoryDisplayPreferenceStore()
        val codexMain = providerAccount("codex-1", "codex", "Codex Main")
        val codexBackup = providerAccount("codex-2", "codex", "Codex Backup")
        val claudeWork = providerAccount("claude-1", "claude", "Claude Work")
        val statesByProvider = mapOf(
            ProviderId("codex") to listOf(
                quotaState(codexMain, usedPercent = 20),
                quotaState(codexBackup, usedPercent = 100, status = CurrentQuotaStatus.Fresh),
            ),
            ProviderId("claude") to listOf(
                quotaState(claudeWork, usedPercent = 40),
            ),
        )
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codexMain, usedPercent = 20) },
            accountListUseCase = AccountListUseCase {
                AccountListResult(
                    accounts = listOf(codexMain, codexBackup, claudeWork),
                    defaultAccountId = codexMain.localAccountId,
                )
            },
            displayPreferenceStore = preferenceStore,
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader { providerId ->
                statesByProvider[providerId].orEmpty()
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()
        assertEquals(HomeDisplayMode.SingleAccount, viewModel.uiState.value.displayMode)
        assertEquals(listOf("claude", "codex"), viewModel.uiState.value.providerChoices.map { it.providerId.value })

        viewModel.selectDisplayMode(HomeDisplayMode.ProviderAccounts)
        advanceUntilIdle()

        assertEquals(HomeDisplayMode.ProviderAccounts, preferenceStore.current.displayMode)
        assertEquals(ProviderId("codex"), preferenceStore.current.selectedProviderId)
        val overview = viewModel.uiState.value.providerOverview
        assertNotNull(overview)
        assertEquals(ProviderId("codex"), overview!!.providerId)
        assertEquals(2, overview.accountCount)
        assertEquals(1, overview.readyAccountCount)
        assertEquals(1, overview.attentionAccountCount)
        assertEquals(listOf("Codex Main", "Codex Backup"), overview.accounts.map { it.displayName })
        assertTrue(overview.accounts[0].isDefault)
        assertFalse(overview.accounts[1].isDefault)
    }

    @Test
    fun `selecting another provider switches overview accounts and persists selection`() = runTest {
        val preferenceStore = InMemoryDisplayPreferenceStore(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("codex"),
            ),
        )
        val codexMain = providerAccount("codex-1", "codex", "Codex Main")
        val agOne = providerAccount("ag-1", "antigravity", "AG One")
        val agTwo = providerAccount("ag-2", "antigravity", "AG Two")
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codexMain, usedPercent = 25) },
            accountListUseCase = AccountListUseCase {
                AccountListResult(
                    accounts = listOf(codexMain, agOne, agTwo),
                    defaultAccountId = codexMain.localAccountId,
                )
            },
            displayPreferenceStore = preferenceStore,
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader { providerId ->
                when (providerId) {
                    ProviderId("codex") -> listOf(quotaState(codexMain, usedPercent = 25))
                    ProviderId("antigravity") -> listOf(
                        quotaState(agOne, usedPercent = 10),
                        quotaState(agTwo, usedPercent = 30),
                    )
                    else -> emptyList()
                }
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()
        assertEquals(ProviderId("codex"), viewModel.uiState.value.providerOverview?.providerId)

        viewModel.selectProvider(ProviderId("antigravity"))
        advanceUntilIdle()

        assertEquals(ProviderId("antigravity"), preferenceStore.current.selectedProviderId)
        assertEquals(ProviderId("antigravity"), viewModel.uiState.value.selectedProviderId)
        assertEquals(
            listOf("AG One", "AG Two"),
            viewModel.uiState.value.providerOverview?.accounts?.map { it.displayName },
        )
    }

    @Test
    fun `restoring persisted provider mode falls back when stored provider has no accounts`() = runTest {
        val preferenceStore = InMemoryDisplayPreferenceStore(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("grok"),
            ),
        )
        val codexMain = providerAccount("codex-1", "codex", "Codex Main")
        val requestedProviders = mutableListOf<ProviderId>()
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codexMain, usedPercent = 15) },
            accountListUseCase = AccountListUseCase {
                AccountListResult(
                    accounts = listOf(codexMain),
                    defaultAccountId = codexMain.localAccountId,
                )
            },
            displayPreferenceStore = preferenceStore,
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader { providerId ->
                requestedProviders += providerId
                if (providerId == ProviderId("codex")) listOf(quotaState(codexMain, usedPercent = 15)) else emptyList()
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()

        assertEquals(HomeDisplayMode.ProviderAccounts, viewModel.uiState.value.displayMode)
        assertEquals(ProviderId("codex"), viewModel.uiState.value.selectedProviderId)
        assertEquals(listOf(ProviderId("codex")), requestedProviders)
        assertEquals(listOf("Codex Main"), viewModel.uiState.value.providerOverview?.accounts?.map { it.displayName })
    }

    @Test
    fun `refresh in provider mode routes to provider refresh and switches cleanly back`() = runTest {
        val preferenceStore = InMemoryDisplayPreferenceStore(
            HomeDisplayPreferences(
                displayMode = HomeDisplayMode.ProviderAccounts,
                selectedProviderId = ProviderId("codex"),
            ),
        )
        val codexMain = providerAccount("codex-1", "codex", "Codex Main")
        val codexSecond = providerAccount("codex-2", "codex", "Codex Second")
        var singleRefreshCalls = 0
        val providerRefreshCalls = mutableListOf<ProviderId>()
        val allowRefreshFinish = CompletableDeferred<Unit>()
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { quotaState(codexMain, usedPercent = 50) },
            refreshUseCase = HomeRefreshUseCase {
                singleRefreshCalls += 1
                quotaState(codexMain, usedPercent = 40)
            },
            accountListUseCase = AccountListUseCase {
                AccountListResult(listOf(codexMain, codexSecond), codexMain.localAccountId)
            },
            displayPreferenceStore = preferenceStore,
            providerQuotaStatesLoader = HomeProviderQuotaStatesLoader {
                listOf(quotaState(codexMain, usedPercent = 50), quotaState(codexSecond, usedPercent = 60))
            },
            providerRefreshUseCase = HomeProviderRefreshUseCase { providerId ->
                providerRefreshCalls += providerId
                allowRefreshFinish.await()
                listOf(quotaState(codexMain, usedPercent = 10), quotaState(codexSecond, usedPercent = 20))
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()
        viewModel.refreshNow()
        runCurrent()
        assertTrue(viewModel.uiState.value.isRefreshing)
        assertEquals(0, singleRefreshCalls)
        assertEquals(listOf(ProviderId("codex")), providerRefreshCalls)

        allowRefreshFinish.complete(Unit)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isRefreshing)
        assertEquals(1, viewModel.uiState.value.manualRefreshSuccessCount)
        assertEquals(
            listOf(90, 80),
            viewModel.uiState.value.providerOverview?.accounts?.map { it.quotaCards.first().percent },
        )

        viewModel.selectDisplayMode(HomeDisplayMode.SingleAccount)
        advanceUntilIdle()
        assertEquals(HomeDisplayMode.SingleAccount, viewModel.uiState.value.displayMode)
        assertNull(viewModel.uiState.value.providerOverview)
        assertEquals(HomeDisplayMode.SingleAccount, preferenceStore.current.displayMode)
    }

    @Test
    fun `manual refresh reloads exchange rates fetched during refresh before mapping balance cards`() = runTest {
        val deepseek = providerAccount("ds-1", "deepseek", "DeepSeek")
        var currentRates: ExchangeRates? = null
        val viewModel = HomeViewModel(
            currentQuotaStateLoader = HomeCurrentQuotaStateLoader { balanceQuotaState(deepseek) },
            refreshUseCase = HomeRefreshUseCase {
                currentRates = ExchangeRates("USD", mapOf("USD" to 1.0, "CNY" to 7.2), now)
                balanceQuotaState(deepseek)
            },
            currencyPreferenceReader = object : CurrencyPreferenceReader {
                override suspend fun currencyPreferences() = CurrencyPreferences(targetCurrency = "USD")
            },
            exchangeRateReader = object : ExchangeRateReader {
                override suspend fun currentRates() = currentRates
            },
            accountListUseCase = AccountListUseCase {
                AccountListResult(listOf(deepseek), deepseek.localAccountId)
            },
        )

        viewModel.loadCurrentState()
        advanceUntilIdle()
        assertEquals("CNY", viewModel.uiState.value.quotaCards.single().balanceCurrency)

        viewModel.refreshNow()
        advanceUntilIdle()
        val card = viewModel.uiState.value.quotaCards.single()
        assertEquals("USD", card.balanceCurrency)
        assertEquals("1.00", card.balanceAmount)
        assertEquals("CNY", card.originalBalanceCurrency)
    }

    private fun balanceQuotaState(account: ProviderAccount): CurrentQuotaState {
        val window = QuotaWindow(
            windowId = QuotaWindowId("balance"),
            titleKey = "balance",
            usedPercent = null,
            resetAt = null,
            limitWindowSeconds = null,
            isPrimaryCandidate = true,
            availability = QuotaWindowAvailability.Available,
            displayKind = QuotaWindowDisplayKind.Balance,
            balanceAmount = "7.20",
            balanceCurrency = "CNY",
        )
        return quotaState(account, usedPercent = 0).copy(
            snapshot = quotaState(account, usedPercent = 0).snapshot?.copy(windows = listOf(window)),
            primaryWindow = window,
        )
    }

    private fun providerAccount(
        id: String,
        providerId: String,
        name: String,
        status: AccountStatus = AccountStatus.Active,
    ) = ProviderAccount.createNew(
        localAccountId = LocalAccountId(id),
        providerId = ProviderId(providerId),
        providerAccountId = ProviderAccountId("remote-$id"),
        displayName = name,
        now = now.minus(Duration.ofHours(1)),
    ).copy(status = status, lastSuccessfulRefreshAt = now.minus(Duration.ofMinutes(5)))

    private fun quotaState(
        account: ProviderAccount,
        usedPercent: Int,
        status: CurrentQuotaStatus = CurrentQuotaStatus.Fresh,
    ): CurrentQuotaState {
        val window = QuotaWindow(
            windowId = QuotaWindowId("five_hour"),
            titleKey = "quota_window_five_hour",
            usedPercent = usedPercent,
            resetAt = now.plus(Duration.ofHours(4)),
            limitWindowSeconds = 18_000,
            isPrimaryCandidate = true,
            availability = if (usedPercent >= 100) {
                QuotaWindowAvailability.Depleted
            } else {
                QuotaWindowAvailability.Available
            },
        )
        val snapshot = QuotaSnapshot(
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
        )
        return CurrentQuotaState(
            status = status,
            freshness = CurrentQuotaFreshness.Fresh,
            account = account,
            snapshot = snapshot,
            latestAttempt = null,
            primaryWindow = window,
            secondaryWindows = emptyList(),
            primaryWindowCanAlert = true,
            error = null,
        )
    }

    private class InMemoryDisplayPreferenceStore(
        initial: HomeDisplayPreferences = HomeDisplayPreferences(),
    ) : HomeDisplayPreferenceStore {
        var current: HomeDisplayPreferences = initial

        override suspend fun homeDisplayPreferences(): HomeDisplayPreferences = current

        override suspend fun updateHomeDisplayPreferences(preferences: HomeDisplayPreferences) {
            current = preferences
        }
    }
}
