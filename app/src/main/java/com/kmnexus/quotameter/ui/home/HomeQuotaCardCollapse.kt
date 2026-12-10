package com.kmnexus.quotameter.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.ui.motion.MotionQuotaRail
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.quota.formatProviderBalance
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterTypography

private const val EXPANDED_CARD_CORNER_RADIUS_DP = 28
private const val COLLAPSED_CARD_CORNER_RADIUS_DP = 18
private const val COLLAPSED_HORIZONTAL_PADDING_DP = 12
private const val COLLAPSED_VERTICAL_PADDING_DP = 8
private const val COLLAPSED_CONTENT_SPACING_DP = 6
private const val COLLAPSED_TITLE_FONT_SP = 11
private const val COLLAPSED_TITLE_LINE_HEIGHT_SP = 14
private const val COLLAPSED_NUMBER_FONT_SP = 17
private const val COLLAPSED_NUMBER_LINE_HEIGHT_SP = 19
private const val COLLAPSED_USAGE_FONT_SP = 15
private const val COLLAPSED_USAGE_LINE_HEIGHT_SP = 18
private const val COLLAPSED_RAIL_HEIGHT_DP = 4
private const val CORNER_TRIGGER_WIDTH_DP = 48
private const val CORNER_TRIGGER_HEIGHT_DP = 44
private const val EXPANDED_TOGGLE_INSET_DP = 10
private const val COLLAPSED_TOGGLE_INSET_DP = 6
private const val FLOATING_CHIP_SIZE_DP = 26
private const val FLOATING_CHIP_ICON_SIZE_DP = 14
private const val FLOATING_CHIP_ELEVATION_DP = 4
private const val FLOATING_CHIP_BORDER_DP = 1
private const val DARK_CHIP_ALPHA = 0.92f
private const val LIGHT_CHIP_ALPHA = 0.94f
private const val DARK_CHIP_BORDER_ALPHA = 0.55f
private const val LIGHT_CHIP_BORDER_ALPHA = 0.70f
private const val TOGGLE_ANIMATION_MILLIS = 160
private const val TOGGLE_INITIAL_SCALE = 0.82f
internal const val QUOTA_CARD_TOGGLE_AUTO_HIDE_MILLIS = 3_500L

internal data class QuotaCardSurfaceMetrics(
    val cornerRadius: Dp,
    val contentPadding: PaddingValues,
)

internal fun quotaCardSurfaceMetrics(isCollapsed: Boolean): QuotaCardSurfaceMetrics =
    if (isCollapsed) {
        QuotaCardSurfaceMetrics(
            cornerRadius = COLLAPSED_CARD_CORNER_RADIUS_DP.dp,
            contentPadding = PaddingValues(
                horizontal = COLLAPSED_HORIZONTAL_PADDING_DP.dp,
                vertical = COLLAPSED_VERTICAL_PADDING_DP.dp,
            ),
        )
    } else {
        QuotaCardSurfaceMetrics(
            cornerRadius = EXPANDED_CARD_CORNER_RADIUS_DP.dp,
            contentPadding = PaddingValues(QuotaMeterSpacing.lg),
        )
    }

internal fun quotaCardContainerTag(windowId: String): String = "quota_card_container_$windowId"

internal fun quotaCardCornerTriggerTag(windowId: String): String = "quota_card_corner_trigger_$windowId"

internal fun quotaCardFloatingIconTag(windowId: String): String = "quota_card_floating_icon_$windowId"

@Composable
internal fun QuotaCardCornerToggle(
    windowId: String,
    isCollapsed: Boolean,
    isIconVisible: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val toggleLabelResId = if (isCollapsed) R.string.home_quota_card_expand else R.string.home_quota_card_collapse
    val toggleSpec = tween<Float>(durationMillis = TOGGLE_ANIMATION_MILLIS)
    val enterTransition = if (animatorsEnabled) {
        fadeIn(animationSpec = toggleSpec) + scaleIn(initialScale = TOGGLE_INITIAL_SCALE, animationSpec = toggleSpec)
    } else {
        EnterTransition.None
    }
    val exitTransition = if (animatorsEnabled) {
        fadeOut(animationSpec = toggleSpec) + scaleOut(targetScale = TOGGLE_INITIAL_SCALE, animationSpec = toggleSpec)
    } else {
        ExitTransition.None
    }
    val toggleModifier = if (isIconVisible) {
        Modifier
    } else {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClickLabel = stringResource(toggleLabelResId),
            onClick = onToggle,
        )
    }
    Box(
        modifier = modifier
            .testTag(quotaCardCornerTriggerTag(windowId))
            .width(CORNER_TRIGGER_WIDTH_DP.dp)
            .height(CORNER_TRIGGER_HEIGHT_DP.dp)
            .then(toggleModifier),
        contentAlignment = Alignment.TopEnd,
    ) {
        AnimatedVisibility(
            visible = isIconVisible,
            enter = enterTransition,
            exit = exitTransition,
        ) {
            QuotaCardFloatingIconChip(
                windowId = windowId,
                isCollapsed = isCollapsed,
                onToggle = onToggle,
            )
        }
    }
}

@Composable
private fun QuotaCardFloatingIconChip(
    windowId: String,
    isCollapsed: Boolean,
    onToggle: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isDark = QuotaMeterTheme.colors.isDark
    val inset = if (isCollapsed) COLLAPSED_TOGGLE_INSET_DP.dp else EXPANDED_TOGGLE_INSET_DP.dp
    val toggleLabelResId = if (isCollapsed) R.string.home_quota_card_expand else R.string.home_quota_card_collapse
    val chipBackground = QuotaMeterTheme.colors.surface.copy(
        alpha = if (isDark) DARK_CHIP_ALPHA else LIGHT_CHIP_ALPHA,
    )
    val chipBorder = QuotaMeterTheme.colors.glassStrokeCool.copy(
        alpha = if (isDark) DARK_CHIP_BORDER_ALPHA else LIGHT_CHIP_BORDER_ALPHA,
    )
    Box(
        modifier = Modifier
            .testTag(quotaCardFloatingIconTag(windowId))
            .width(CORNER_TRIGGER_WIDTH_DP.dp)
            .height(CORNER_TRIGGER_HEIGHT_DP.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = stringResource(toggleLabelResId),
                onClick = onToggle,
            )
            .padding(top = inset, end = inset),
        contentAlignment = Alignment.TopEnd,
    ) {
        Box(
            modifier = Modifier
                .shadow(elevation = FLOATING_CHIP_ELEVATION_DP.dp, shape = CircleShape)
                .size(FLOATING_CHIP_SIZE_DP.dp)
                .clip(CircleShape)
                .background(chipBackground)
                .border(
                    width = FLOATING_CHIP_BORDER_DP.dp,
                    color = chipBorder,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (isCollapsed) R.drawable.ic_add else R.drawable.ic_remove),
                contentDescription = stringResource(toggleLabelResId),
                tint = QuotaMeterTheme.colors.primary,
                modifier = Modifier.size(FLOATING_CHIP_ICON_SIZE_DP.dp),
            )
        }
    }
}

@Composable
internal fun CollapsedQuotaCard(card: HomeQuotaCardUi) {
    val titleStyle = MaterialTheme.typography.labelLarge.copy(
        fontSize = COLLAPSED_TITLE_FONT_SP.sp,
        lineHeight = COLLAPSED_TITLE_LINE_HEIGHT_SP.sp,
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(COLLAPSED_CONTENT_SPACING_DP.dp),
    ) {
        Text(
            text = stringResource(card.titleResId),
            style = titleStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        when (card.displayKind) {
            QuotaWindowDisplayKind.Percent,
            QuotaWindowDisplayKind.MultiModelFraction,
            -> CollapsedPercentMetricRow(card = card)
            QuotaWindowDisplayKind.UsageCount -> CollapsedUsageMetricRow(card = card)
            QuotaWindowDisplayKind.Balance -> CollapsedBalanceMetric(card = card)
        }
    }
}

@Composable
private fun CollapsedPercentMetricRow(card: HomeQuotaCardUi) {
    val percentText = card.percent?.let {
        stringResource(R.string.home_quota_percent_format, it)
    } ?: stringResource(R.string.home_quota_percent_unavailable)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = percentText,
            style = QuotaMeterTypography.current.number.copy(
                fontSize = COLLAPSED_NUMBER_FONT_SP.sp,
                lineHeight = COLLAPSED_NUMBER_LINE_HEIGHT_SP.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        MotionQuotaRail(
            percent = card.percent,
            color = toneColor(card.tone),
            modifier = Modifier.weight(1f),
            height = COLLAPSED_RAIL_HEIGHT_DP.dp,
            animateInitial = false,
        )
    }
}

@Composable
private fun CollapsedUsageMetricRow(card: HomeQuotaCardUi) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${card.usedCount ?: "–"}/${card.limitCount ?: "–"}",
            style = QuotaMeterTypography.current.number.copy(
                fontSize = COLLAPSED_USAGE_FONT_SP.sp,
                lineHeight = COLLAPSED_USAGE_LINE_HEIGHT_SP.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        MotionQuotaRail(
            percent = card.percent,
            color = toneColor(card.tone),
            modifier = Modifier.weight(1f),
            height = COLLAPSED_RAIL_HEIGHT_DP.dp,
            animateInitial = false,
        )
    }
}

@Composable
private fun CollapsedBalanceMetric(card: HomeQuotaCardUi) {
    val balanceText = formatProviderBalance(card.balanceAmount, card.balanceCurrency)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.home_quota_percent_unavailable)
    Text(
        text = balanceText,
        style = QuotaMeterTypography.current.number.copy(
            fontSize = COLLAPSED_NUMBER_FONT_SP.sp,
            lineHeight = COLLAPSED_NUMBER_LINE_HEIGHT_SP.sp,
        ),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
