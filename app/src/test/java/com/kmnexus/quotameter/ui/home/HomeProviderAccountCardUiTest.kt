package com.kmnexus.quotameter.ui.home

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.domain.settings.LanguagePreference
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.quota.quotaWindowLabelRes
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h1280dp")
class HomeProviderAccountCardUiTest {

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

    private val fixedNow = Instant.parse("2026-12-10T10:00:00Z")

    @Test
    fun `compactProviderQuotaTitleRes resolves 5H and 7D identically across all locales`() {
        val locales = listOf(
            LanguagePreference.English,
            LanguagePreference.Vietnamese,
            LanguagePreference.SimplifiedChinese,
        )
        val expectedMappings = listOf(
            R.string.window_label_family_gemini_5h to "Gemini · 5H",
            R.string.window_label_family_gemini_weekly to "Gemini · 7D",
            R.string.window_label_family_claude_gpt_5h to "Claude · 5H",
            R.string.window_label_family_claude_gpt_weekly to "Claude · 7D",
            R.string.account_quota_five_hour_label to "5H",
            R.string.home_quota_window_five_hour to "5H",
            R.string.account_quota_weekly_label to "7D",
            R.string.home_quota_window_weekly to "7D",
            R.string.window_label_7d to "7D",
            R.string.window_label_7d_opus to "7D · Opus",
            R.string.window_label_7d_sonnet to "7D · Sonnet",
        )
        locales.forEach { preference ->
            val context = AppLocaleController.localizedContext(RuntimeEnvironment.getApplication(), preference)
            expectedMappings.forEach { (sourceResId, expectedText) ->
                assertEquals(expectedText, context.getString(compactProviderQuotaTitleRes(sourceResId)))
            }
        }
        listOf(
            R.string.window_label_family_gemini_cycle,
            R.string.window_label_cycle,
            R.string.window_label_balance,
            R.string.window_label_daily,
        ).forEach { unchangedResId ->
            assertEquals(unchangedResId, compactProviderQuotaTitleRes(unchangedResId))
        }
    }

    @Test
    fun `provider quota tiles hide status labels and keep compact titles and metric values`() {
        val cards = listOf(
            sampleCard("antigravity_gemini_5h_window", usedPercent = 0, status = HomeQuotaStatus.Normal),
            sampleCard("antigravity_gemini_weekly_window", usedPercent = 25, status = HomeQuotaStatus.Caution),
            sampleCard(
                "five_hour",
                usedPercent = 88,
                status = HomeQuotaStatus.Warning,
                displayKind = QuotaWindowDisplayKind.UsageCount,
                usedCount = 12,
                limitCount = 100,
            ),
            sampleCard(
                "antigravity_claude_gpt_weekly_window",
                usedPercent = 100,
                status = HomeQuotaStatus.Exhausted,
                displayKind = QuotaWindowDisplayKind.UsageCount,
                usedCount = 50,
                limitCount = 50,
            ),
            sampleCard(
                "balance",
                usedPercent = null,
                status = HomeQuotaStatus.Unavailable,
                displayKind = QuotaWindowDisplayKind.Balance,
                balanceAmount = "12.50",
                balanceCurrency = "USD",
            ),
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    HomeProviderOverviewContent(
                        overview = sampleOverview(
                            listOf(sampleAccount("ag-1", "kunaichan9x@gmail.com", cards = cards)),
                        ),
                        manualRefreshSuccessCount = 0,
                        onReloginAccount = { _, _, _ -> },
                        nowProvider = { fixedNow },
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        val expectedTexts = listOf(
            "Gemini · 5H", "Gemini · 7D", "5H", "Claude · 7D", "Balance",
            "100%", "75%", "12 / 100", "50 / 50", "$12.50",
        )
        expectedTexts.forEach { text ->
            composeRule.onNodeWithText(text).assertIsDisplayed()
        }
        listOf("Normal", "Caution", "Tight", "Exhausted", "Unavailable").forEach { statusText ->
            composeRule.onNodeWithText(statusText).assertDoesNotExist()
            composeRule.onNodeWithContentDescription(statusText).assertExists()
        }
    }

    @Test
    fun `provider overview shows live countdown by default and toggles to reset date`() {
        val clock = AtomicReference(fixedNow)
        val cards = listOf(
            sampleCard("five_hour", usedPercent = 20, resetAt = fixedNow.plusSeconds(3_600L + 120L + 5L)),
            sampleCard(
                "weekly",
                usedPercent = 40,
                resetAt = fixedNow.plusSeconds(3 * 86_400L + 4 * 3_600L + 300L + 6L),
            ),
            sampleCard("antigravity_claude_gpt_5h_window", usedPercent = 10, resetAt = null),
        )
        val uiState = providerHomeUiState(
            sampleAccount("ag-1", "kunaichan9x@gmail.com", isDefault = true, cards = cards),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeScreen(uiState = uiState, nowProvider = { clock.get() })
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("01:02:05").assertIsDisplayed()
        composeRule.onNodeWithText("3D 04:05:06").assertIsDisplayed()
        composeRule.onNodeWithText("--:--:--").assertIsDisplayed()

        clock.set(fixedNow.plusSeconds(1L))
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("01:02:04").assertIsDisplayed()
        composeRule.onNodeWithText("3D 04:05:05").assertIsDisplayed()

        composeRule.onNodeWithText("01:02:04").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("Reset unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("01:02:04").assertDoesNotExist()

        composeRule.onNodeWithText("Reset unavailable").performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithText("01:02:04").assertIsDisplayed()
    }

    private fun providerHomeUiState(account: HomeProviderAccountUi) = HomeUiState(
        contentStatus = HomeContentStatus.Fresh,
        statusTitleResId = R.string.home_state_fresh_title,
        statusDescriptionResId = R.string.home_state_fresh_description,
        errorMessageResId = null,
        account = null,
        trend = HomeTrendUi(),
        loading = null,
        refresh = HomeRefreshUi(
            R.string.home_state_fresh_title,
            R.string.home_state_fresh_description,
            R.string.home_refresh,
            fixedNow,
            fixedNow,
        ),
        primaryAction = null,
        secondaryAction = null,
        isRefreshing = false,
        displayMode = HomeDisplayMode.ProviderAccounts,
        selectedProviderId = ProviderId("antigravity"),
        providerOverview = sampleOverview(listOf(account)),
    )

    @Test
    fun `account panel collapses to email only independently and restores on expand`() {
        val primary = sampleAccount(
            id = "ag-1",
            email = "kunaichan9x@gmail.com",
            isDefault = true,
            cards = listOf(
                sampleCard("antigravity_gemini_5h_window", usedPercent = 0),
                sampleCard("antigravity_gemini_weekly_window", usedPercent = 25),
            ),
        )
        val secondary = sampleAccount(
            id = "ag-2",
            email = "backup@example.com",
            planType = null,
            contentStatus = HomeContentStatus.AuthRequired,
            errorMessageResId = R.string.error_auth_required,
            lastSuccessfulRefreshAt = null,
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                Column(modifier = Modifier.fillMaxSize()) {
                    HomeProviderOverviewContent(
                        overview = sampleOverview(listOf(primary, secondary), HomeContentStatus.AuthRequired),
                        manualRefreshSuccessCount = 0,
                        onReloginAccount = { _, _, _ -> },
                        nowProvider = { fixedNow },
                    )
                }
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        val expandedHeight = cardHeight("ag-1")
        composeRule.onNodeWithText("Default").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini · 5H").assertIsDisplayed()

        composeRule.onNodeWithTag(homeProviderAccountToggleTag("ag-1")).performClick()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.mainClock.advanceTimeByFrame()

        val collapsedHeight = cardHeight("ag-1")
        assertTrue("Collapsed $collapsedHeight >= 50% of $expandedHeight", collapsedHeight < expandedHeight * 0.5f)
        composeRule.onNodeWithText("kunaichan9x@gmail.com").assertIsDisplayed()
        listOf("Default", "Pro", "Data fresh", "Gemini · 5H", "Gemini · 7D").forEach {
            composeRule.onNodeWithText(it).assertDoesNotExist()
        }
        composeRule.onNodeWithText("Last successful refresh", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("backup@example.com").assertIsDisplayed()
        composeRule.onNodeWithText("Re-login").assertIsDisplayed()

        composeRule.onNodeWithTag(homeProviderAccountToggleTag("ag-1")).performClick()
        composeRule.mainClock.advanceTimeBy(300L)
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals(expandedHeight, cardHeight("ag-1"))
        composeRule.onNodeWithText("Default").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini · 5H").assertIsDisplayed()
    }

    private fun cardHeight(accountId: String) =
        composeRule.onNodeWithTag(homeProviderAccountCardTag(accountId)).getUnclippedBoundsInRoot().height

    @Test
    @Config(sdk = [35], qualifiers = "vi-w412dp-h1280dp")
    fun `vietnamese provider overview uses 5H 7D labels and hides Vietnamese status labels`() {
        val cards = listOf(
            sampleCard("antigravity_gemini_5h_window", usedPercent = 0, status = HomeQuotaStatus.Normal),
            sampleCard("antigravity_gemini_weekly_window", usedPercent = 25, status = HomeQuotaStatus.Normal),
            sampleCard("antigravity_claude_gpt_5h_window", usedPercent = 90, status = HomeQuotaStatus.Warning),
            sampleCard("antigravity_claude_gpt_weekly_window", usedPercent = 45, status = HomeQuotaStatus.Normal),
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeProviderOverviewContent(
                    overview = sampleOverview(listOf(sampleAccount("ag-1", "kunaichan9x@gmail.com", cards = cards))),
                    manualRefreshSuccessCount = 0,
                    onReloginAccount = { _, _, _ -> },
                    nowProvider = { fixedNow },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()
        listOf("Gemini · 5H", "Gemini · 7D", "Claude · 5H", "Claude · 7D").forEach { label ->
            composeRule.onNodeWithText(label).assertIsDisplayed()
        }
        listOf("Bình thường", "Sắp hết", "5 giờ", "Hàng tuần").forEach { hiddenText ->
            composeRule.onNodeWithText(hiddenText, substring = true).assertDoesNotExist()
        }
    }

    private fun sampleOverview(
        accounts: List<HomeProviderAccountUi>,
        contentStatus: HomeContentStatus = HomeContentStatus.Fresh,
    ): HomeProviderOverviewUi = HomeProviderOverviewUi(
        providerId = ProviderId("antigravity"),
        displayName = "Antigravity",
        providerIconResId = ProviderRegistry.iconFor(ProviderId("antigravity")),
        accountCount = accounts.size,
        readyAccountCount = accounts.count { it.quotaCards.isNotEmpty() },
        attentionAccountCount = accounts.count { it.contentStatus == HomeContentStatus.AuthRequired },
        contentStatus = contentStatus,
        tone = if (contentStatus == HomeContentStatus.AuthRequired) HomeStatusTone.Danger else HomeStatusTone.Success,
        statusTitleResId = contentStatus.toStatusTitleResId(),
        statusDescriptionResId = contentStatus.toStatusDescriptionResId(),
        accounts = accounts,
    )

    private fun sampleAccount(
        id: String,
        email: String,
        isDefault: Boolean = false,
        planType: String? = "Pro",
        contentStatus: HomeContentStatus = HomeContentStatus.Fresh,
        cards: List<HomeQuotaCardUi> = emptyList(),
        errorMessageResId: Int? = null,
        lastSuccessfulRefreshAt: Instant? = fixedNow,
    ): HomeProviderAccountUi = HomeProviderAccountUi(
        localAccountId = LocalAccountId(id),
        providerId = ProviderId("antigravity"),
        providerAccountId = "remote-$id",
        displayName = email,
        avatarInitial = email.first().uppercase(),
        avatarColorKey = id,
        isDefault = isDefault,
        contentStatus = contentStatus,
        tone = if (contentStatus == HomeContentStatus.AuthRequired) HomeStatusTone.Danger else HomeStatusTone.Success,
        statusTitleResId = contentStatus.toStatusTitleResId(),
        statusDescriptionResId = contentStatus.toStatusDescriptionResId(),
        errorMessageResId = errorMessageResId,
        planType = planType,
        credits = HomeCreditsUi.Unavailable,
        quotaCards = cards,
        lastSuccessfulRefreshAt = lastSuccessfulRefreshAt,
        lastAttemptFinishedAt = fixedNow,
    )

    private fun sampleCard(
        windowId: String,
        usedPercent: Int?,
        status: HomeQuotaStatus = HomeQuotaStatus.Normal,
        displayKind: QuotaWindowDisplayKind = QuotaWindowDisplayKind.Percent,
        usedCount: Int? = null,
        limitCount: Int? = null,
        balanceAmount: String? = null,
        balanceCurrency: String? = null,
        resetAt: Instant? = fixedNow.plusSeconds(3_600L),
    ): HomeQuotaCardUi {
        val (tone, statusLabelResId) = when (status) {
            HomeQuotaStatus.Normal -> HomeStatusTone.Success to R.string.home_quota_status_normal
            HomeQuotaStatus.Caution -> HomeStatusTone.Warning to R.string.home_quota_status_caution
            HomeQuotaStatus.Warning -> HomeStatusTone.Danger to R.string.home_quota_status_warning
            HomeQuotaStatus.Exhausted -> HomeStatusTone.Danger to R.string.home_quota_status_exhausted
            HomeQuotaStatus.Unavailable -> HomeStatusTone.Neutral to R.string.home_quota_status_unavailable
        }
        val limitSeconds = if (windowId == "five_hour") 18_000 else 604_800
        return HomeQuotaCardUi(
            windowId = windowId,
            titleResId = quotaWindowLabelRes(windowId, limitWindowSeconds = limitSeconds),
            displayKind = displayKind,
            usedPercent = usedPercent,
            balanceAmount = balanceAmount,
            balanceCurrency = balanceCurrency,
            usedCount = usedCount,
            limitCount = limitCount,
            subLabel = null,
            isPrimary = false,
            resetAt = resetAt,
            status = status,
            tone = tone,
            statusLabelResId = statusLabelResId,
        )
    }
}
