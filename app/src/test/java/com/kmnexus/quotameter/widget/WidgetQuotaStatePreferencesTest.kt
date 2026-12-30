package com.kmnexus.quotameter.widget

import androidx.datastore.preferences.core.mutablePreferencesOf
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetQuotaStatePreferencesTest {
    @Test
    fun `state round trips fields in order`() {
        val state = WidgetQuotaState(
            status = WidgetQuotaStatus.Fresh,
            providerName = "Codex",
            providerId = "codex",
            localAccountId = "acc-1",
            accountName = "个人号",
            tone = WidgetQuotaTone.Success,
            clickTarget = WidgetClickTarget.Home,
            fields = listOf(
                WidgetField("five_hour", false, 87, null, null, Instant.parse("2026-06-02T14:30:00Z"), WidgetQuotaTone.Success, limitWindowSeconds = 604800),
                WidgetField("balance", true, null, "8.50", "USD", null, WidgetQuotaTone.Neutral),
            ),
            isUnconfigured = false,
            hasAccounts = true,
            providerIconRes = null,
        )
        val prefs = mutablePreferencesOf().apply { writeWidgetQuotaState(state) }
        val restored = prefs.toWidgetQuotaState()

        assertEquals(2, restored.fields.size)
        assertEquals("five_hour", restored.fields[0].windowId)
        assertEquals(87, restored.fields[0].percent)
        assertEquals(604800, restored.fields[0].limitWindowSeconds)
        assertEquals(Instant.parse("2026-06-02T14:30:00Z"), restored.fields[0].resetAt)
        assertTrue(restored.fields[1].isBalance)
        assertEquals("8.50", restored.fields[1].balanceAmount)
        assertEquals("USD", restored.fields[1].balanceCurrency)
    }

    @Test
    fun `unconfigured flag round trips`() {
        val state = WidgetQuotaState(
            status = WidgetQuotaStatus.NoAccount,
            providerName = "QuotaMeter",
            providerId = null,
            localAccountId = null,
            accountName = null,
            tone = WidgetQuotaTone.Neutral,
            clickTarget = WidgetClickTarget.Home,
            fields = emptyList(),
            isUnconfigured = true,
            hasAccounts = false,
        )
        val prefs = mutablePreferencesOf().apply { writeWidgetQuotaState(state) }
        val restored = prefs.toWidgetQuotaState()
        assertTrue(restored.isUnconfigured)
        assertFalse(restored.hasAccounts)
        assertTrue(restored.fields.isEmpty())
    }

    @Test
    fun `empty preferences default to the unconfigured guide state`() {
        val restored = mutablePreferencesOf().toWidgetQuotaState()

        assertTrue(restored.isUnconfigured)
        assertFalse(restored.hasAccounts)
        assertEquals(WidgetQuotaStatus.NoAccount, restored.status)
        assertTrue(restored.fields.isEmpty())
    }

    @Test
    fun `needsInitialWidgetHydration returns true for empty or no-account unconfigured preferences`() {
        assertTrue(mutablePreferencesOf().needsInitialWidgetHydration())

        val configOnly = mutablePreferencesOf().apply {
            writeWidgetQuotaConfiguration(
                WidgetQuotaConfiguration("antigravity", "acc-1", listOf("antigravity_gemini_5h_window")),
            )
        }
        assertTrue(configOnly.needsInitialWidgetHydration())

        val noAccountsUnconfigured = mutablePreferencesOf().apply {
            writeWidgetQuotaState(WidgetQuotaStateFactory().unconfigured(hasAccounts = false))
        }
        assertTrue(noAccountsUnconfigured.needsInitialWidgetHydration())

        val hasAccountsUnconfigured = mutablePreferencesOf().apply {
            writeWidgetQuotaState(WidgetQuotaStateFactory().unconfigured(hasAccounts = true))
        }
        assertFalse(hasAccountsUnconfigured.needsInitialWidgetHydration())

        val configured = mutablePreferencesOf().apply {
            writeWidgetQuotaState(
                WidgetQuotaState(
                    status = WidgetQuotaStatus.Fresh,
                    providerName = "Antigravity",
                    providerId = "antigravity",
                    localAccountId = "acc-1",
                    accountName = "Main",
                    tone = WidgetQuotaTone.Success,
                    clickTarget = WidgetClickTarget.Home,
                    isUnconfigured = false,
                    hasAccounts = true,
                ),
            )
        }
        assertFalse(configured.needsInitialWidgetHydration())
    }

    @Test
    fun `configuration round trips selected window ids in order`() {
        val config = WidgetQuotaConfiguration(
            providerId = "codex",
            localAccountId = "acc-1",
            selectedWindowIds = listOf("five_hour", "weekly", "balance"),
        )
        val prefs = mutablePreferencesOf().apply { writeWidgetQuotaConfiguration(config) }
        val restored = prefs.toWidgetQuotaConfiguration()
        assertEquals(listOf("five_hour", "weekly", "balance"), restored.selectedWindowIds)
        assertEquals("acc-1", restored.localAccountId)
    }

    @Test
    fun `clearing matching account resets to unconfigured`() {
        val state = WidgetQuotaState(
            status = WidgetQuotaStatus.Fresh,
            providerName = "Codex",
            providerId = "codex",
            localAccountId = "acc-1",
            accountName = "个人号",
            tone = WidgetQuotaTone.Success,
            clickTarget = WidgetClickTarget.Home,
            fields = listOf(WidgetField("five_hour", false, 87, null, null, null, WidgetQuotaTone.Success)),
        )
        val prefs = mutablePreferencesOf().apply {
            writeWidgetQuotaState(state)
            writeWidgetQuotaConfiguration(WidgetQuotaConfiguration("codex", "acc-1", listOf("five_hour")))
        }
        val cleared = prefs.clearWidgetQuotaStateIfAccountMatches("codex", "acc-1")
        assertTrue(cleared)
        val restored = prefs.toWidgetQuotaState()
        assertTrue(restored.isUnconfigured)
        assertTrue(restored.fields.isEmpty())
        assertTrue(prefs.toWidgetQuotaConfiguration().selectedWindowIds.isEmpty())
    }

    @Test
    fun `old single-account preference keys decode into new configuration format`() {
        val prefs = mutablePreferencesOf(
            WidgetQuotaPreferenceKeys.configProviderId to "codex",
            WidgetQuotaPreferenceKeys.configLocalAccountId to "legacy-acc",
            WidgetQuotaPreferenceKeys.configWindowIds to "five_hour\nweekly",
        )
        val restored = prefs.toWidgetQuotaConfiguration()

        assertEquals(listOf(WidgetAccountSelection("codex", "legacy-acc")), restored.selectedAccounts)
        assertEquals("codex", restored.providerId)
        assertEquals("legacy-acc", restored.localAccountId)
        assertEquals(listOf("five_hour", "weekly"), restored.selectedWindowIds)
    }

    @Test
    fun `multi-account configuration and state round trip without storing resource ids`() {
        val config = WidgetQuotaConfiguration(
            selectedAccounts = listOf(
                WidgetAccountSelection("codex", "acc-1"),
                WidgetAccountSelection("deepseek", "acc-2"),
            ),
            selectedWindowIds = listOf("five_hour", "balance"),
        )
        val state = sampleMultiAccountState()
        val prefs = mutablePreferencesOf().apply {
            writeWidgetQuotaConfiguration(config)
            writeWidgetQuotaState(state)
        }
        val restoredConfig = prefs.toWidgetQuotaConfiguration()
        val restoredState = prefs.toWidgetQuotaState()

        assertEquals(config.selectedAccounts, restoredConfig.selectedAccounts)
        assertTrue(restoredConfig.isMultiAccount)
        assertEquals(2, restoredState.accounts.size)
        assertTrue(restoredState.isMultiAccount)
        assertEquals("acc-1", restoredState.accounts[0].localAccountId)
        assertEquals(80, restoredState.accounts[0].field?.percent)
        assertEquals(18_000, restoredState.accounts[0].field?.limitWindowSeconds)
        assertEquals("acc-2", restoredState.accounts[1].localAccountId)
        assertEquals("4.50", restoredState.accounts[1].field?.balanceAmount)
        assertTrue(restoredState.accounts[0].providerIconRes != null)
        assertTrue(restoredState.accounts[1].providerIconRes != null)
        assertFalse(prefs.asMap().keys.any { it.name.contains("icon_res") })
    }

    @Test
    fun `deleting one of several accounts keeps the others`() {
        val config = WidgetQuotaConfiguration(
            selectedAccounts = listOf(
                WidgetAccountSelection("codex", "acc-1"),
                WidgetAccountSelection("deepseek", "acc-2"),
                WidgetAccountSelection("codex", "acc-3"),
            ),
            selectedWindowIds = listOf("five_hour"),
        )
        val state = WidgetQuotaState(
            status = WidgetQuotaStatus.Fresh,
            providerName = "Codex",
            providerId = "codex",
            localAccountId = "acc-1",
            accountName = "One",
            tone = WidgetQuotaTone.Success,
            clickTarget = WidgetClickTarget.Home,
            isUnconfigured = false,
            hasAccounts = true,
            accounts = listOf(
                WidgetAccountRow(
                    WidgetQuotaStatus.Fresh, "Codex", "codex", "acc-1", "One", WidgetQuotaTone.Success, null,
                ),
                WidgetAccountRow(
                    WidgetQuotaStatus.Fresh, "DeepSeek", "deepseek", "acc-2", "Two", WidgetQuotaTone.Warning, null,
                ),
                WidgetAccountRow(
                    WidgetQuotaStatus.Fresh, "Codex", "codex", "acc-3", "Three", WidgetQuotaTone.Danger, null,
                ),
            ),
        )
        val prefs = mutablePreferencesOf().apply {
            writeWidgetQuotaConfiguration(config)
            writeWidgetQuotaState(state)
        }

        val changed = prefs.clearWidgetQuotaStateIfAccountMatches("deepseek", "acc-2")
        assertTrue(changed)
        val restoredConfig = prefs.toWidgetQuotaConfiguration()
        val restoredState = prefs.toWidgetQuotaState()

        assertEquals(
            listOf(WidgetAccountSelection("codex", "acc-1"), WidgetAccountSelection("codex", "acc-3")),
            restoredConfig.selectedAccounts,
        )
        assertEquals(listOf("acc-1", "acc-3"), restoredState.accounts.map { it.localAccountId })
        assertFalse(restoredState.isUnconfigured)
    }

    private fun sampleMultiAccountState(): WidgetQuotaState {
        val firstField = WidgetField(
            windowId = "five_hour",
            isBalance = false,
            percent = 80,
            balanceAmount = null,
            balanceCurrency = null,
            resetAt = Instant.parse("2026-06-02T14:30:00Z"),
            tone = WidgetQuotaTone.Success,
            limitWindowSeconds = 18_000,
        )
        return WidgetQuotaState(
            status = WidgetQuotaStatus.Fresh,
            providerName = "Codex",
            providerId = "codex",
            localAccountId = "acc-1",
            accountName = "Main",
            tone = WidgetQuotaTone.Success,
            clickTarget = WidgetClickTarget.Home,
            isUnconfigured = false,
            hasAccounts = true,
            accounts = listOf(
                WidgetAccountRow(
                    WidgetQuotaStatus.Fresh, "Codex", "codex", "acc-1", "Main", WidgetQuotaTone.Success, firstField,
                ),
                WidgetAccountRow(
                    WidgetQuotaStatus.Fresh,
                    "DeepSeek",
                    "deepseek",
                    "acc-2",
                    "API",
                    WidgetQuotaTone.Warning,
                    WidgetField("balance", true, null, "4.50", "USD", null, WidgetQuotaTone.Warning),
                ),
            ),
        )
    }
}
