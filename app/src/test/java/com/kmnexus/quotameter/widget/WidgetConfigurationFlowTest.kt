package com.kmnexus.quotameter.widget

import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetConfigurationFlowTest {
    private val now: Instant = Instant.parse("2026-06-02T09:00:00Z")

    private fun account(id: String, providerId: String = "codex") = ProviderAccount(
        localAccountId = LocalAccountId(id),
        providerId = ProviderId(providerId),
        providerAccountId = ProviderAccountId("acct-$id"),
        displayName = "Account $id",
        avatarInitial = "A",
        avatarColorKey = id,
        status = AccountStatus.Active,
        createdAt = now,
        updatedAt = now,
        lastSuccessfulRefreshAt = null,
    )

    @Test
    fun `no accounts allows saving unconfigured widget`() {
        val state = WidgetConfigurationScreenState(
            accounts = emptyList(),
            selectedAccounts = emptyList(),
            selectedWindowIds = emptyList(),
        )

        assertTrue(state.canSave)
    }

    @Test
    fun `account without snapshot falls back to default window selection so save starts enabled`() {
        val acc = account("acc-no-snapshot")
        val selected = listOf(WidgetAccountSelection("codex", "acc-no-snapshot"))
        val initialWindows = resolveInitialWindowSelection(
            storedWindowIds = emptyList(),
            availableWindowIds = emptyList(),
            defaultWindowId = "five_hour",
        )
        val state = WidgetConfigurationScreenState(
            accounts = listOf(acc),
            selectedAccounts = selected,
            selectedWindowIds = initialWindows,
            defaultWindowId = "five_hour",
            windowOptionsByAccount = mapOf("acc-no-snapshot" to emptyList()),
        )

        assertEquals(listOf("five_hour"), state.selectedWindowIds)
        assertTrue(state.canSave)
    }

    @Test
    fun `load failure returns typed Error result instead of null`() = runTest {
        val logged = mutableListOf<String>()
        val result = loadWidgetConfigurationResult(logWarning = { logged += it }) {
            error("database unavailable")
        }

        assertEquals(WidgetConfigurationLoadResult.Error, result)
        assertEquals(listOf("widget_config_load_failed:IllegalStateException"), logged)
    }

    @Test
    fun `render failure after persist still succeeds with SavedRenderFailed`() = runTest {
        var persisted = false
        val logged = mutableListOf<String>()
        val outcome = persistAndRenderWidgetConfiguration(
            persist = { persisted = true },
            render = { error("remote views failed") },
            logWarning = { logged += it },
        )

        assertTrue(persisted)
        assertEquals(WidgetSaveOutcome.SavedRenderFailed, outcome)
        assertTrue(outcome.shouldFinishOk)
        assertEquals(listOf("widget_config_render_failed:IllegalStateException"), logged)
    }

    @Test
    fun `persist failure returns SaveFailed and does not finish ok`() = runTest {
        var rendered = false
        val logged = mutableListOf<String>()
        val outcome = persistAndRenderWidgetConfiguration(
            persist = { error("datastore write failed") },
            render = { rendered = true },
            logWarning = { logged += it },
        )

        assertFalse(rendered)
        assertEquals(WidgetSaveOutcome.SaveFailed, outcome)
        assertFalse(outcome.shouldFinishOk)
        assertEquals(listOf("widget_config_persist_failed:IllegalStateException"), logged)
    }

    @Test
    fun `state load failure during save still persists config without overwriting existing state`() = runTest {
        var configPersisted = false
        var stateWritten = false
        var rendered = false
        val logged = mutableListOf<String>()

        val outcome = saveWidgetConfigurationWithFallback(
            loadState = { error("db unavailable") },
            persistConfigAndOptionalState = { loadedState ->
                configPersisted = true
                if (loadedState != null) stateWritten = true
            },
            render = { rendered = true },
            logWarning = { logged += it },
        )

        assertTrue(configPersisted)
        assertFalse(stateWritten)
        assertTrue(rendered)
        assertEquals(WidgetSaveOutcome.SavedAndRendered, outcome)
        assertTrue(outcome.shouldFinishOk)
        assertEquals(listOf("widget_config_state_load_failed:IllegalStateException"), logged)
    }

    @Test
    fun `multi-account window options are the ordered distinct union of selected accounts`() {
        val acc1 = account("acc-1", "codex")
        val acc2 = account("acc-2", "deepseek")
        val state = WidgetConfigurationScreenState(
            accounts = listOf(acc1, acc2),
            selectedAccounts = listOf(
                WidgetAccountSelection("codex", "acc-1"),
                WidgetAccountSelection("deepseek", "acc-2"),
            ),
            windowOptionsByAccount = mapOf(
                "acc-1" to listOf(
                    WidgetWindowOption("five_hour", R.string.settings_primary_window_five_hour),
                    WidgetWindowOption("weekly", R.string.settings_primary_window_weekly),
                ),
                "acc-2" to listOf(
                    WidgetWindowOption("weekly", R.string.settings_primary_window_weekly),
                    WidgetWindowOption("balance", R.string.settings_primary_window_five_hour),
                ),
            ),
        )

        assertEquals(listOf("five_hour", "weekly", "balance"), state.windowOptions.map { it.windowId })
    }

    @Test
    fun `toggle account selection enforces WIDGET_MAX_ACCOUNTS cap`() {
        val accounts = (1..(WIDGET_MAX_ACCOUNTS + 2)).map {
            WidgetAccountSelection("codex", "acc-$it")
        }
        var selected = emptyList<WidgetAccountSelection>()
        accounts.forEach { selected = toggleAccountSelection(selected, it) }

        assertEquals(WIDGET_MAX_ACCOUNTS, selected.size)
        val removed = toggleAccountSelection(selected, accounts.first())
        assertEquals(WIDGET_MAX_ACCOUNTS - 1, removed.size)
    }
}
