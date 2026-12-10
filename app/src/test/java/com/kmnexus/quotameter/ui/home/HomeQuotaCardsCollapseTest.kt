package com.kmnexus.quotameter.ui.home

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.ui.quota.quotaWindowLabelRes
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant
import kotlin.math.abs
import org.junit.Assert.assertTrue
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
class HomeQuotaCardsCollapseTest {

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
    fun `chevron toggle is always visible at bottom-right when expanded and moves to top-right when collapsed`() {
        val windowId = "antigravity_gemini_5h_window"
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeQuotaCards(
                    quotaCards = listOf(percentCard(windowId = windowId, usedPercent = 0)),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        composeRule.onNodeWithText("Reset unavailable").assertIsDisplayed()
        verifyToggleCornerPosition(
            windowId = windowId,
            expectBottomRight = true,
            expectedDescription = "Collapse quota card",
        )

        advanceUi(5_000L)
        verifyToggleCornerPosition(
            windowId = windowId,
            expectBottomRight = true,
            expectedDescription = "Collapse quota card",
        )

        composeRule.onNodeWithTag(quotaCardCornerTriggerTag(windowId)).performClick()
        advanceUi(200L)

        composeRule.onNodeWithText("Reset unavailable").assertDoesNotExist()
        verifyToggleCornerPosition(
            windowId = windowId,
            expectBottomRight = false,
            expectedDescription = "Expand quota card",
        )

        advanceUi(5_000L)
        verifyToggleCornerPosition(
            windowId = windowId,
            expectBottomRight = false,
            expectedDescription = "Expand quota card",
        )
    }

    @Test
    fun `single corner tap toggles collapse and expand independently of sibling card`() {
        val firstId = "antigravity_gemini_5h_window"
        val secondId = "antigravity_gemini_weekly_window"
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            QuotaMeterTheme {
                HomeQuotaCards(
                    quotaCards = listOf(
                        percentCard(windowId = firstId, usedPercent = 0, resetAt = null),
                        percentCard(
                            windowId = secondId,
                            usedPercent = 25,
                            resetAt = Instant.parse("2026-12-14T10:00:00Z"),
                        ),
                    ),
                )
            }
        }
        composeRule.mainClock.advanceTimeByFrame()

        val expandedHeight = cardHeight(firstId)
        val siblingExpandedHeight = cardHeight(secondId)
        composeRule.onNodeWithText("Reset unavailable").assertIsDisplayed()
        verifyExpandedCorner(firstId)

        composeRule.onNodeWithTag(quotaCardCornerTriggerTag(firstId)).performClick()
        advanceUi(200L)

        verifyCollapsedCorner(firstId)
        val collapsedHeight = cardHeight(firstId)
        assertTrue(
            "Expected collapsed card height ($collapsedHeight) < 60% of expanded ($expandedHeight)",
            collapsedHeight < expandedHeight * 0.6f,
        )
        assertTrue(
            "Expected sibling card to stay expanded ($siblingExpandedHeight)",
            cardHeight(secondId) == siblingExpandedHeight,
        )
        composeRule.onNodeWithText("Gemini · 5-hour").assertIsDisplayed()
        composeRule.onNodeWithText("100%").assertIsDisplayed()
        composeRule.onNodeWithText("Reset unavailable").assertDoesNotExist()

        composeRule.onNodeWithTag(quotaCardCornerTriggerTag(firstId)).performClick()
        advanceUi(200L)

        assertTrue(
            "Expected re-expanded height (${cardHeight(firstId)}) to match original ($expandedHeight)",
            cardHeight(firstId) == expandedHeight,
        )
        composeRule.onNodeWithText("Reset unavailable").assertIsDisplayed()
        verifyExpandedCorner(firstId)

        advanceUi(5_000L)
        verifyExpandedCorner(firstId)
    }

    private fun verifyExpandedCorner(windowId: String) = verifyToggleCornerPosition(
        windowId = windowId,
        expectBottomRight = true,
        expectedDescription = "Collapse quota card",
    )

    private fun verifyCollapsedCorner(windowId: String) = verifyToggleCornerPosition(
        windowId = windowId,
        expectBottomRight = false,
        expectedDescription = "Expand quota card",
    )

    private fun verifyToggleCornerPosition(
        windowId: String,
        expectBottomRight: Boolean,
        expectedDescription: String,
    ) {
        composeRule.onNodeWithTag(quotaCardCornerTriggerTag(windowId)).assertIsDisplayed()
        composeRule
            .onNode(
                hasTestTag(quotaCardChevronIconTag(windowId)) and hasContentDescription(expectedDescription),
                useUnmergedTree = true,
            )
            .assertIsDisplayed()

        val cardBounds = composeRule.onNodeWithTag(quotaCardContainerTag(windowId)).getUnclippedBoundsInRoot()
        val triggerBounds = composeRule.onNodeWithTag(quotaCardCornerTriggerTag(windowId)).getUnclippedBoundsInRoot()
        val iconBounds = composeRule
            .onNodeWithTag(quotaCardChevronIconTag(windowId), useUnmergedTree = true)
            .getUnclippedBoundsInRoot()

        val iconCenterX = (iconBounds.left + iconBounds.right) / 2f
        val iconCenterY = (iconBounds.top + iconBounds.bottom) / 2f
        val cardCenterX = (cardBounds.left + cardBounds.right) / 2f
        val cardCenterY = (cardBounds.top + cardBounds.bottom) / 2f

        assertTrue(
            "Expected chevron icon on right half ($iconCenterX > $cardCenterX)",
            iconCenterX > cardCenterX,
        )
        assertTrue(
            "Expected trigger aligned to card right edge (${triggerBounds.right} vs ${cardBounds.right})",
            abs((triggerBounds.right - cardBounds.right).value) <= 1f,
        )
        if (expectBottomRight) {
            assertTrue(
                "Expected expanded chevron in bottom half ($iconCenterY > $cardCenterY)",
                iconCenterY > cardCenterY,
            )
            assertTrue(
                "Expected expanded trigger aligned to card bottom (${triggerBounds.bottom} vs ${cardBounds.bottom})",
                abs((triggerBounds.bottom - cardBounds.bottom).value) <= 1f,
            )
        } else {
            assertTrue(
                "Expected collapsed chevron in top half ($iconCenterY < $cardCenterY)",
                iconCenterY < cardCenterY,
            )
            assertTrue(
                "Expected collapsed trigger aligned to card top (${triggerBounds.top} vs ${cardBounds.top})",
                abs((triggerBounds.top - cardBounds.top).value) <= 1f,
            )
        }
    }

    private fun cardHeight(windowId: String) =
        composeRule.onNodeWithTag(quotaCardContainerTag(windowId)).getUnclippedBoundsInRoot().height

    private fun advanceUi(millis: Long) {
        composeRule.mainClock.advanceTimeBy(millis)
        composeRule.mainClock.advanceTimeByFrame()
    }

    private fun percentCard(
        windowId: String,
        usedPercent: Int,
        resetAt: Instant? = null,
    ): HomeQuotaCardUi = HomeQuotaCardUi(
        windowId = windowId,
        titleResId = quotaWindowLabelRes(windowId),
        displayKind = QuotaWindowDisplayKind.Percent,
        usedPercent = usedPercent,
        balanceAmount = null,
        balanceCurrency = null,
        usedCount = null,
        limitCount = null,
        subLabel = null,
        isPrimary = false,
        resetAt = resetAt,
        status = HomeQuotaStatus.Normal,
        tone = HomeStatusTone.Success,
        statusLabelResId = R.string.home_quota_status_normal,
    )
}
