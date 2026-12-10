package com.kmnexus.quotameter.ui.home

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class HomeQuotaCardsResetToggleTest {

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

    @Test
    fun `clicking reset line toggles live countdown across cards and ticks each second`() {
        val baseNow = Instant.parse("2026-12-10T10:00:00Z")
        val clock = AtomicReference(baseNow)
        val cards = listOf(
            quotaCard(
                windowId = "gemini_5h",
                titleResId = R.string.home_quota_window_five_hour,
                resetAt = baseNow.plusSeconds(3600L + 2 * 60L + 5L),
            ),
            quotaCard(
                windowId = "gemini_weekly",
                titleResId = R.string.home_quota_window_weekly,
                resetAt = baseNow.plusSeconds(3 * 86_400L + 4 * 3600L + 5 * 60L + 6L),
            ),
            quotaCard(
                windowId = "claude_5h",
                titleResId = R.string.home_quota_window_usage_count,
                displayKind = QuotaWindowDisplayKind.UsageCount,
                resetAt = null,
            ),
        )

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeQuotaCards(
                    quotaCards = cards,
                    nowProvider = { clock.get() },
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Reset unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("Reset unavailable").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("01:02:05").assertIsDisplayed()
        composeRule.onNodeWithText("3D 04:05:06").assertIsDisplayed()
        composeRule.onNodeWithText("--:--:--").assertIsDisplayed()

        clock.set(baseNow.plusSeconds(1L))
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("01:02:04").assertIsDisplayed()
        composeRule.onNodeWithText("3D 04:05:05").assertIsDisplayed()
        composeRule.onNodeWithText("--:--:--").assertIsDisplayed()

        composeRule.onNodeWithText("01:02:04").performClick()
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Reset unavailable").assertIsDisplayed()
    }

    private fun quotaCard(
        windowId: String,
        titleResId: Int,
        resetAt: Instant?,
        displayKind: QuotaWindowDisplayKind = QuotaWindowDisplayKind.Percent,
    ): HomeQuotaCardUi = HomeQuotaCardUi(
        windowId = windowId,
        titleResId = titleResId,
        displayKind = displayKind,
        usedPercent = 25,
        balanceAmount = null,
        balanceCurrency = null,
        usedCount = 10,
        limitCount = 100,
        subLabel = null,
        isPrimary = false,
        resetAt = resetAt,
        status = HomeQuotaStatus.Normal,
        tone = HomeStatusTone.Success,
        statusLabelResId = R.string.home_quota_status_normal,
    )
}
