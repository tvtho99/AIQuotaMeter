package com.kmnexus.quotameter.ui.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.ui.motion.MotionQuotaRail
import com.kmnexus.quotameter.ui.quota.formatProviderBalance
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterTypography
import java.time.Instant

private const val QUOTA_TILES_PER_ROW = 2
private const val COMPACT_STATUS_DOT_DP = 8
private const val COMPACT_RAIL_HEIGHT_DP = 5
private const val COMPACT_PERCENT_FONT_SP = 22
private const val COMPACT_PERCENT_LINE_HEIGHT_SP = 25
private const val COMPACT_BALANCE_FONT_SP = 19
private const val COMPACT_BALANCE_LINE_HEIGHT_SP = 22

@StringRes
internal fun compactProviderQuotaTitleRes(@StringRes titleResId: Int): Int =
    when (titleResId) {
        R.string.window_label_family_gemini_5h ->
            R.string.home_provider_window_label_family_gemini_5h
        R.string.window_label_family_gemini_weekly ->
            R.string.home_provider_window_label_family_gemini_7d
        R.string.window_label_family_claude_gpt_5h ->
            R.string.home_provider_window_label_family_claude_gpt_5h
        R.string.window_label_family_claude_gpt_weekly ->
            R.string.home_provider_window_label_family_claude_gpt_7d
        R.string.account_quota_five_hour_label,
        R.string.home_quota_window_five_hour,
        -> R.string.home_provider_window_label_5h
        R.string.account_quota_weekly_label,
        R.string.home_quota_window_weekly,
        R.string.window_label_7d,
        -> R.string.home_provider_window_label_7d
        R.string.window_label_7d_opus -> R.string.home_provider_window_label_7d_opus
        R.string.window_label_7d_sonnet -> R.string.home_provider_window_label_7d_sonnet
        else -> titleResId
    }

@Composable
internal fun ProviderAccountQuotaGrid(
    quotaCards: List<HomeQuotaCardUi>,
    countdownNow: Instant?,
    onToggleResetDisplay: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
    ) {
        quotaCards.chunked(QUOTA_TILES_PER_ROW).forEach { rowCards ->
            if (rowCards.size == QUOTA_TILES_PER_ROW) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
                ) {
                    rowCards.forEach { card ->
                        ProviderAccountQuotaTile(
                            card = card,
                            countdownNow = countdownNow,
                            onToggleResetDisplay = onToggleResetDisplay,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            } else {
                ProviderAccountQuotaTile(
                    card = rowCards.first(),
                    countdownNow = countdownNow,
                    onToggleResetDisplay = onToggleResetDisplay,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ProviderAccountQuotaTile(
    card: HomeQuotaCardUi,
    countdownNow: Instant?,
    onToggleResetDisplay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(QuotaMeterShapes.md)
            .background(QuotaMeterTheme.colors.surfaceSoft)
            .border(1.dp, QuotaMeterTheme.colors.border, QuotaMeterShapes.md)
            .padding(QuotaMeterSpacing.md),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val statusDescription = stringResource(card.statusLabelResId)
            Text(
                text = stringResource(compactProviderQuotaTitleRes(card.titleResId)),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(COMPACT_STATUS_DOT_DP.dp)
                    .clip(CircleShape)
                    .background(toneColor(card.tone))
                    .semantics { contentDescription = statusDescription },
            )
        }
        when (card.displayKind) {
            QuotaWindowDisplayKind.Percent,
            QuotaWindowDisplayKind.MultiModelFraction,
            -> CompactPercentTileBody(card, countdownNow, onToggleResetDisplay)
            QuotaWindowDisplayKind.Balance -> CompactBalanceTileBody(card)
            QuotaWindowDisplayKind.UsageCount -> CompactUsageTileBody(card, countdownNow, onToggleResetDisplay)
        }
    }
}

@Composable
private fun CompactPercentTileBody(
    card: HomeQuotaCardUi,
    countdownNow: Instant?,
    onToggleResetDisplay: () -> Unit,
) {
    val percentText = card.percent?.let {
        stringResource(R.string.home_quota_percent_format, it)
    } ?: stringResource(R.string.home_quota_percent_unavailable)
    CompactMetricValue(
        valueText = percentText,
        valueStyle = QuotaMeterTypography.current.number.copy(
            fontSize = COMPACT_PERCENT_FONT_SP.sp,
            lineHeight = COMPACT_PERCENT_LINE_HEIGHT_SP.sp,
        ),
    )
    MotionQuotaRail(
        percent = card.percent,
        color = toneColor(card.tone),
        height = COMPACT_RAIL_HEIGHT_DP.dp,
        animateInitial = false,
    )
    ResetTimeText(
        resetAt = card.resetAt,
        countdownNow = countdownNow,
        onToggleResetDisplay = onToggleResetDisplay,
    )
}

@Composable
private fun CompactUsageTileBody(
    card: HomeQuotaCardUi,
    countdownNow: Instant?,
    onToggleResetDisplay: () -> Unit,
) {
    CompactMetricValue(
        valueText = "${card.usedCount ?: "–"} / ${card.limitCount ?: "–"}",
        valueStyle = QuotaMeterTypography.current.number.copy(
            fontSize = COMPACT_BALANCE_FONT_SP.sp,
            lineHeight = COMPACT_BALANCE_LINE_HEIGHT_SP.sp,
        ),
    )
    MotionQuotaRail(
        percent = card.percent,
        color = toneColor(card.tone),
        height = COMPACT_RAIL_HEIGHT_DP.dp,
        animateInitial = false,
    )
    ResetTimeText(
        resetAt = card.resetAt,
        countdownNow = countdownNow,
        onToggleResetDisplay = onToggleResetDisplay,
    )
}

@Composable
private fun CompactBalanceTileBody(card: HomeQuotaCardUi) {
    val balanceText = formatProviderBalance(card.balanceAmount, card.balanceCurrency)
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: stringResource(R.string.home_quota_percent_unavailable)
    CompactMetricValue(
        valueText = balanceText,
        valueStyle = QuotaMeterTypography.current.number.copy(
            fontSize = COMPACT_BALANCE_FONT_SP.sp,
            lineHeight = COMPACT_BALANCE_LINE_HEIGHT_SP.sp,
        ),
    )
    val originalBalance = formatProviderBalance(card.originalBalanceAmount, card.originalBalanceCurrency)
    if (originalBalance != null) {
        Text(
            text = originalBalance,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
    if (card.grantedBalance != null || card.toppedUpBalance != null) {
        val nativeCurrency = card.originalBalanceCurrency ?: card.balanceCurrency
        val granted = formatProviderBalance(card.grantedBalance, nativeCurrency).orEmpty()
        val toppedUp = formatProviderBalance(card.toppedUpBalance, nativeCurrency).orEmpty()
        Text(
            text = stringResource(R.string.quota_balance_breakdown_format, granted, toppedUp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
    card.subLabel?.let { label ->
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CompactMetricValue(
    valueText: String,
    valueStyle: TextStyle,
) {
    Text(
        text = valueText,
        style = valueStyle,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth(),
    )
}
