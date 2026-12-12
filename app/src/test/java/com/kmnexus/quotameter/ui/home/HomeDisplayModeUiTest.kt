package com.kmnexus.quotameter.ui.home

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h1280dp")
class HomeDisplayModeUiTest {
    @get:Rule(order = 0)
    val registerComponentActivityRule = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val activityInfo = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            shadowOf(app.packageManager).addOrUpdateActivity(activityInfo)
            val componentName = ComponentName(app.packageName, ComponentActivity::class.java.name)
            check(app.packageManager.getActivityInfo(componentName, 0).name == ComponentActivity::class.java.name)
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    private val fixedNow = Instant.parse("2026-05-23T12:00:00Z")

    @Test
    fun `search jumps to the last provider account without changing the default`() {
        val state = providerModeState()
        val overview = checkNotNull(state.providerOverview)
        val accounts = (1..60).map { number ->
            overview.accounts.first().copy(
                localAccountId = LocalAccountId("ag-$number"),
                displayName = "Team $number",
                isDefault = number == 1,
            )
        }
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = state.copy(
                        providerOverview = overview.copy(accounts = accounts, accountCount = accounts.size),
                    ),
                    onAccountSelected = { _, _ -> error("Navigation must preserve the default") },
                    nowProvider = { fixedNow },
                )
            }
        }

        composeRule.onNodeWithTag(homeProviderAccountToggleTag("ag-1")).performClick()
        composeRule.onNodeWithText("Jump to account").performClick()
        val search = composeRule.onNode(hasSetTextAction())
        search.performTextInput("missing")
        composeRule.onNodeWithText("No matching accounts").assertIsDisplayed()
        search.performTextReplacement("  tEAm 60 ")
        composeRule.onNodeWithText("Team 60").performClick()
        search.assertDoesNotExist()
        composeRule.onNodeWithTag(homeProviderAccountCardTag("ag-60")).assertIsDisplayed()
        composeRule.onNodeWithText("Jump to account").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Team 1").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Default").assertIsDisplayed()
    }

    @Test
    fun `tapping mode switcher emits provider accounts mode callback`() {
        var selectedMode: HomeDisplayMode? = null
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = singleAccountState(),
                    onDisplayModeSelected = { selectedMode = it },
                )
            }
        }

        composeRule.onNodeWithTag(HOME_DISPLAY_MODE_PROVIDER_TAG).assertIsDisplayed().performClick()

        assertEquals(HomeDisplayMode.ProviderAccounts, selectedMode)
    }

    @Test
    fun `provider accounts mode renders all accounts of selected provider and allows switching provider`() {
        var selectedProvider: ProviderId? = null
        var reloginAccountId: LocalAccountId? = null
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = providerModeState(),
                    onProviderSelected = { selectedProvider = it },
                    onReloginAccount = { _, accountId, _ -> reloginAccountId = accountId },
                    nowProvider = { fixedNow },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithTag(HOME_PROVIDER_SELECTOR_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("1/2 ready").assertIsDisplayed()
        composeRule.onNodeWithTag(homeProviderAccountCardTag("ag-1")).assertIsDisplayed()
        composeRule.onNodeWithText("Work AG").assertIsDisplayed()
        composeRule.onNodeWithTag(homeProviderAccountCardTag("ag-2")).assertIsDisplayed()
        composeRule.onNodeWithText("Personal AG").assertIsDisplayed()
        composeRule.onNodeWithText("Log in again to refresh Antigravity quota.")
            .assertIsDisplayed()

        composeRule.onNodeWithText("Re-login").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(LocalAccountId("ag-2"), reloginAccountId)
        composeRule.onNodeWithText("Last attempt", substring = true).assertIsDisplayed()

        composeRule.onNodeWithTag(HOME_PROVIDER_SELECTOR_TAG).performClick()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Codex").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(ProviderId("codex"), selectedProvider)
    }

    @Test
    fun `provider accounts mode without selected provider or refresh renders empty card instead of loading`() {
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = singleAccountState().copy(
                        displayMode = HomeDisplayMode.ProviderAccounts,
                        selectedProviderId = null,
                        providerChoices = emptyList(),
                        providerOverview = null,
                        isRefreshing = false,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("No accounts found for this provider.").assertIsDisplayed()
    }

    @Test
    fun `tapping refresh icon invokes refresh callback in single account mode`() {
        var singleRefreshClicks = 0
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = singleAccountState(),
                    onRefreshClick = { singleRefreshClicks += 1 },
                )
            }
        }
        composeRule.onNodeWithContentDescription("Refresh").assertIsDisplayed().performClick()
        assertEquals(1, singleRefreshClicks)
    }

    @Test
    fun `tapping refresh icon invokes refresh callback in provider accounts mode`() {
        var providerRefreshClicks = 0
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(
                    uiState = providerModeState(),
                    onRefreshClick = { providerRefreshClicks += 1 },
                    nowProvider = { fixedNow },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithContentDescription("Refresh").assertIsDisplayed().performClick()
        assertEquals(1, providerRefreshClicks)
    }

    private fun singleAccountState(): HomeUiState =
        HomeUiState(
            contentStatus = HomeContentStatus.Fresh,
            statusTitleResId = R.string.home_state_fresh_title,
            statusDescriptionResId = R.string.home_state_fresh_description,
            errorMessageResId = null,
            account = HomeAccountUi(
                localAccountId = LocalAccountId("ag-1"),
                providerId = ProviderId("antigravity"),
                displayName = "Work AG",
                avatarInitial = "W",
                avatarColorKey = "ag-1",
                planType = "Pro",
                credits = HomeCreditsUi.Unavailable,
                providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
            ),
            accountChoices = listOf(
                HomeAccountChoiceUi(
                    localAccountId = LocalAccountId("ag-1"),
                    providerId = ProviderId("antigravity"),
                    displayName = "Work AG",
                    avatarInitial = "W",
                    avatarColorKey = "ag-1",
                    providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
                ),
            ),
            providerChoices = listOf(
                HomeProviderChoiceUi(
                    providerId = ProviderId("antigravity"),
                    displayName = "Antigravity",
                    accountCount = 1,
                    providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
                ),
            ),
            selectedProviderId = ProviderId("antigravity"),
            quotaCards = listOf(quotaCard("five_hour", 30)),
            trend = HomeTrendUi(),
            loading = null,
            refresh = HomeRefreshUi(
                titleResId = R.string.home_state_fresh_title,
                descriptionResId = R.string.home_state_fresh_description,
                buttonTextResId = R.string.home_refresh,
                lastSuccessfulRefreshAt = fixedNow,
                lastAttemptFinishedAt = fixedNow,
            ),
            primaryAction = null,
            secondaryAction = null,
            isRefreshing = false,
            displayMode = HomeDisplayMode.SingleAccount,
        )

    private fun providerModeState(): HomeUiState =
        singleAccountState().copy(
            displayMode = HomeDisplayMode.ProviderAccounts,
            providerChoices = listOf(
                HomeProviderChoiceUi(
                    providerId = ProviderId("antigravity"),
                    displayName = "Antigravity",
                    accountCount = 2,
                    providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
                ),
                HomeProviderChoiceUi(
                    providerId = ProviderId("codex"),
                    displayName = "Codex",
                    accountCount = 1,
                    providerIconResId = ProviderRegistry.iconFor(ProviderId("codex")),
                ),
            ),
            selectedProviderId = ProviderId("antigravity"),
            providerOverview = HomeProviderOverviewUi(
                providerId = ProviderId("antigravity"),
                displayName = "Antigravity",
                providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
                accountCount = 2,
                readyAccountCount = 1,
                attentionAccountCount = 1,
                contentStatus = HomeContentStatus.AuthRequired,
                tone = HomeStatusTone.Danger,
                statusTitleResId = R.string.home_state_auth_required_title,
                statusDescriptionResId = R.string.home_state_auth_required_description,
                accounts = listOf(
                    providerAccountUi(
                        id = "ag-1",
                        name = "Work AG",
                        isDefault = true,
                        status = HomeContentStatus.Fresh,
                        cards = listOf(quotaCard("five_hour", 25), quotaCard("weekly", 40)),
                    ),
                    providerAccountUi(
                        id = "ag-2",
                        name = "Personal AG",
                        isDefault = false,
                        status = HomeContentStatus.AuthRequired,
                        cards = emptyList(),
                        errorMessageResId = R.string.error_auth_required,
                    ),
                ),
            ),
        )

    private fun providerAccountUi(
        id: String,
        name: String,
        status: HomeContentStatus,
        isDefault: Boolean = false,
        cards: List<HomeQuotaCardUi> = emptyList(),
        errorMessageResId: Int? = null,
    ): HomeProviderAccountUi =
        HomeProviderAccountUi(
            localAccountId = LocalAccountId(id),
            providerId = ProviderId("antigravity"),
            providerAccountId = "remote-$id",
            displayName = name,
            avatarInitial = name.first().uppercase(),
            avatarColorKey = id,
            isDefault = isDefault,
            contentStatus = status,
            tone = if (status == HomeContentStatus.AuthRequired) HomeStatusTone.Danger else HomeStatusTone.Success,
            statusTitleResId = status.toStatusTitleResId(),
            statusDescriptionResId = status.toStatusDescriptionResId(),
            errorMessageResId = errorMessageResId,
            planType = if (isDefault) "Pro" else "Free",
            credits = HomeCreditsUi.Unavailable,
            quotaCards = cards,
            lastSuccessfulRefreshAt = if (cards.isNotEmpty()) fixedNow else null,
            lastAttemptFinishedAt = fixedNow,
        )

    private fun quotaCard(windowId: String, usedPercent: Int): HomeQuotaCardUi =
        HomeQuotaCardUi(
            windowId = windowId,
            titleResId = if (windowId == "five_hour") {
                R.string.home_quota_window_five_hour
            } else {
                R.string.home_quota_window_weekly
            },
            displayKind = QuotaWindowDisplayKind.Percent,
            usedPercent = usedPercent,
            balanceAmount = null,
            balanceCurrency = null,
            usedCount = null,
            limitCount = null,
            subLabel = null,
            isPrimary = windowId == "five_hour",
            resetAt = fixedNow.plusSeconds(3_600),
            status = HomeQuotaStatus.Normal,
            tone = HomeStatusTone.Success,
            statusLabelResId = R.string.home_quota_status_normal,
        )
}
