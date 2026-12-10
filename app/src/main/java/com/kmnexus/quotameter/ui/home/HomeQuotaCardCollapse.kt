package com.kmnexus.quotameter.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
private const val CHEVRON_ICON_SIZE_DP = 16
private const val CHEVRON_COLLAPSED_ROTATION_DEG = 0f
private const val CHEVRON_EXPANDED_ROTATION_DEG = 180f
private const val EXPANDED_CHEVRON_END_INSET_DP = 16
private const val EXPANDED_CHEVRON_BOTTOM_INSET_DP = 16
private const val COLLAPSED_CHEVRON_TOP_INSET_DP = 7
private const val COLLAPSED_CHEVRON_END_INSET_DP = 12
private const val COLLAPSED_TITLE_END_RESERVATION_DP = 22
private const val TOGGLE_ANIMATION_MILLIS = 160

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

internal fun quotaCardChevronIconTag(windowId: String): String = "quota_card_chevron_icon_$windowId"

@Composable
internal fun QuotaCardCornerToggle(
    windowId: String,
    isCollapsed: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val interactionSource = remember { MutableInteractionSource() }
    val toggleLabel = stringResource(
        if (isCollapsed) R.string.home_quota_card_expand else R.string.home_quota_card_collapse,
    )
    val rotation by animateFloatAsState(
        targetValue = if (isCollapsed) CHEVRON_COLLAPSED_ROTATION_DEG else CHEVRON_EXPANDED_ROTATION_DEG,
        animationSpec = if (animatorsEnabled) {
            tween(durationMillis = TOGGLE_ANIMATION_MILLIS, easing = FastOutSlowInEasing)
        } else {
            snap()
        },
        label = "quota_card_chevron_rotation",
    )
    val iconPadding = if (isCollapsed) {
        PaddingValues(top = COLLAPSED_CHEVRON_TOP_INSET_DP.dp, end = COLLAPSED_CHEVRON_END_INSET_DP.dp)
    } else {
        PaddingValues(end = EXPANDED_CHEVRON_END_INSET_DP.dp, bottom = EXPANDED_CHEVRON_BOTTOM_INSET_DP.dp)
    }
    val iconAlignment = if (isCollapsed) Alignment.TopEnd else Alignment.BottomEnd
    Box(
        modifier = modifier
            .testTag(quotaCardCornerTriggerTag(windowId))
            .width(CORNER_TRIGGER_WIDTH_DP.dp)
            .height(CORNER_TRIGGER_HEIGHT_DP.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = toggleLabel,
                onClick = onToggle,
            )
            .padding(iconPadding),
        contentAlignment = iconAlignment,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_chevron_down),
            contentDescription = toggleLabel,
            tint = QuotaMeterTheme.colors.secondary,
            modifier = Modifier
                .testTag(quotaCardChevronIconTag(windowId))
                .size(CHEVRON_ICON_SIZE_DP.dp)
                .graphicsLayer { rotationZ = rotation },
        )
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = COLLAPSED_TITLE_END_RESERVATION_DP.dp),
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
