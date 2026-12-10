package com.kmnexus.quotameter.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.ui.components.LiquidGlassSurfaceRole
import com.kmnexus.quotameter.ui.components.QmLiquidGlassSurface
import com.kmnexus.quotameter.ui.motion.AnimatedQuotaPercent
import com.kmnexus.quotameter.ui.motion.MotionQuotaRail
import com.kmnexus.quotameter.ui.motion.QuotaMeterMotion
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.quota.formatProviderBalance
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTypography
import java.time.Instant
import kotlinx.coroutines.delay

private const val CARDS_PER_ROW = 2
private const val STATUS_DOT_CONTAINER_DP = 15
private const val STATUS_DOT_HALO_DP = 12
private const val STATUS_DOT_CORE_DP = 8
private const val STATUS_DOT_MIN_ALPHA = 0.08f

private val StringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

private data class QuotaCardGridState(
    val collapsedWindowIds: Set<String>,
    val toggledWindowIds: Set<String>,
    val countdownNow: Instant?,
    val toggleAutoHideMillis: Long,
    val onToggleResetDisplay: () -> Unit,
    val onToggleCollapsed: (String) -> Unit,
)

private data class QuotaCardRenderState(
    val countdownNow: Instant?,
    val isCollapsed: Boolean,
    val animateInitial: Boolean,
    val fillRowHeight: Boolean,
    val toggleAutoHideMillis: Long,
    val onToggleResetDisplay: () -> Unit,
    val onToggleCollapsed: () -> Unit,
)

@Composable
internal fun HomeQuotaCards(
    quotaCards: List<HomeQuotaCardUi>,
    nowProvider: () -> Instant = Instant::now,
    toggleAutoHideMillis: Long = QUOTA_CARD_TOGGLE_AUTO_HIDE_MILLIS,
) {
    if (quotaCards.isEmpty()) return
    var showResetCountdown by rememberSaveable { mutableStateOf(false) }
    var collapsedWindowIds by rememberSaveable(stateSaver = StringSetSaver) {
        mutableStateOf(emptySet())
    }
    var toggledWindowIds by rememberSaveable(stateSaver = StringSetSaver) {
        mutableStateOf(emptySet())
    }
    val countdownNow = rememberCountdownNow(
        enabled = showResetCountdown,
        shouldTick = quotaCards.any { it.resetAt != null },
        nowProvider = nowProvider,
    )
    val gridState = QuotaCardGridState(
        collapsedWindowIds = collapsedWindowIds,
        toggledWindowIds = toggledWindowIds,
        countdownNow = countdownNow,
        toggleAutoHideMillis = toggleAutoHideMillis,
        onToggleResetDisplay = { showResetCountdown = !showResetCountdown },
        onToggleCollapsed = { windowId ->
            toggledWindowIds = toggledWindowIds + windowId
            collapsedWindowIds = if (windowId in collapsedWindowIds) {
                collapsedWindowIds - windowId
            } else {
                collapsedWindowIds + windowId
            }
        },
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        quotaCards.chunked(CARDS_PER_ROW).forEach { rowCards ->
            QuotaCardRow(rowCards = rowCards, gridState = gridState)
        }
    }
}

@Composable
private fun QuotaCardRow(
    rowCards: List<HomeQuotaCardUi>,
    gridState: QuotaCardGridState,
) {
    if (rowCards.size == CARDS_PER_ROW) {
        val firstCard = rowCards[0]
        val secondCard = rowCards[1]
        val firstCollapsed = firstCard.windowId in gridState.collapsedWindowIds
        val secondCollapsed = secondCard.windowId in gridState.collapsedWindowIds
        val matchRowHeight = firstCollapsed == secondCollapsed
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (matchRowHeight) Modifier.height(IntrinsicSize.Min) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
            verticalAlignment = Alignment.Top,
        ) {
            QuotaCard(
                card = firstCard,
                state = QuotaCardRenderState(
                    countdownNow = gridState.countdownNow,
                    isCollapsed = firstCollapsed,
                    animateInitial = firstCard.windowId !in gridState.toggledWindowIds,
                    fillRowHeight = matchRowHeight,
                    toggleAutoHideMillis = gridState.toggleAutoHideMillis,
                    onToggleResetDisplay = gridState.onToggleResetDisplay,
                    onToggleCollapsed = { gridState.onToggleCollapsed(firstCard.windowId) },
                ),
                modifier = Modifier.weight(1f),
            )
            QuotaCard(
                card = secondCard,
                state = QuotaCardRenderState(
                    countdownNow = gridState.countdownNow,
                    isCollapsed = secondCollapsed,
                    animateInitial = secondCard.windowId !in gridState.toggledWindowIds,
                    fillRowHeight = matchRowHeight,
                    toggleAutoHideMillis = gridState.toggleAutoHideMillis,
                    onToggleResetDisplay = gridState.onToggleResetDisplay,
                    onToggleCollapsed = { gridState.onToggleCollapsed(secondCard.windowId) },
                ),
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        val card = rowCards[0]
        QuotaCard(
            card = card,
            state = QuotaCardRenderState(
                countdownNow = gridState.countdownNow,
                isCollapsed = card.windowId in gridState.collapsedWindowIds,
                animateInitial = card.windowId !in gridState.toggledWindowIds,
                fillRowHeight = false,
                toggleAutoHideMillis = gridState.toggleAutoHideMillis,
                onToggleResetDisplay = gridState.onToggleResetDisplay,
                onToggleCollapsed = { gridState.onToggleCollapsed(card.windowId) },
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun rememberCountdownNow(
    enabled: Boolean,
    shouldTick: Boolean,
    nowProvider: () -> Instant,
): Instant? {
    if (!enabled) return null
    val currentNowProvider by rememberUpdatedState(nowProvider)
    var now by remember { mutableStateOf(currentNowProvider()) }
    if (shouldTick) {
        val lifecycleOwner = LocalLifecycleOwner.current
        LaunchedEffect(lifecycleOwner) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val current = currentNowProvider()
                    now = current
                    delay(nextCountdownTickDelayMillis(current))
                }
            }
        }
    }
    return now
}

@Composable
private fun QuotaCard(
    card: HomeQuotaCardUi,
    state: QuotaCardRenderState,
    modifier: Modifier = Modifier,
) {
    var isFloatingIconVisible by remember(card.windowId) { mutableStateOf(false) }
    var revealGeneration by remember(card.windowId) { mutableIntStateOf(0) }
    LaunchedEffect(card.windowId, isFloatingIconVisible, revealGeneration, state.toggleAutoHideMillis) {
        if (isFloatingIconVisible) {
            delay(state.toggleAutoHideMillis)
            isFloatingIconVisible = false
        }
    }
    val heightModifier = if (state.fillRowHeight) Modifier.fillMaxHeight() else Modifier
    val surfaceMetrics = quotaCardSurfaceMetrics(state.isCollapsed)

    Box(
        modifier = modifier
            .then(heightModifier)
            .testTag(quotaCardContainerTag(card.windowId)),
    ) {
        QmLiquidGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .then(heightModifier),
            role = LiquidGlassSurfaceRole.Card,
            cornerRadius = surfaceMetrics.cornerRadius,
            contentPadding = surfaceMetrics.contentPadding,
        ) {
            if (state.isCollapsed) {
                CollapsedQuotaCard(card = card)
            } else {
                ExpandedQuotaCard(
                    card = card,
                    countdownNow = state.countdownNow,
                    animateInitial = state.animateInitial,
                    onToggleResetDisplay = state.onToggleResetDisplay,
                )
            }
        }
        QuotaCardCornerToggle(
            windowId = card.windowId,
            isCollapsed = state.isCollapsed,
            isIconVisible = isFloatingIconVisible,
            onReveal = {
                isFloatingIconVisible = true
                revealGeneration += 1
            },
            onToggle = {
                isFloatingIconVisible = false
                state.onToggleCollapsed()
            },
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@Composable
private fun ExpandedQuotaCard(
    card: HomeQuotaCardUi,
    countdownNow: Instant?,
    animateInitial: Boolean,
    onToggleResetDisplay: () -> Unit,
) {
    when (card.displayKind) {
        QuotaWindowDisplayKind.Percent,
        QuotaWindowDisplayKind.MultiModelFraction,
        -> PercentQuotaCard(card, countdownNow, animateInitial, onToggleResetDisplay)
        QuotaWindowDisplayKind.Balance -> BalanceQuotaCard(card)
        QuotaWindowDisplayKind.UsageCount -> UsageCountQuotaCard(
            card = card,
            countdownNow = countdownNow,
            animateInitial = animateInitial,
            onToggleResetDisplay = onToggleResetDisplay,
        )
    }
}

@Composable
private fun PercentQuotaCard(
    card: HomeQuotaCardUi,
    countdownNow: Instant?,
    animateInitial: Boolean,
    onToggleResetDisplay: () -> Unit,
) {
    val tone = card.tone
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(card.titleResId),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusDot(tone = tone)
        }
        AnimatedQuotaPercent(
            percent = card.percent,
            style = QuotaMeterTypography.current.number,
            color = MaterialTheme.colorScheme.onSurface,
            animateInitial = animateInitial,
        )
        MotionQuotaRail(
            percent = card.percent,
            color = toneColor(tone),
            animateInitial = animateInitial,
        )
        ResetTimeText(
            resetAt = card.resetAt,
            countdownNow = countdownNow,
            onToggleResetDisplay = onToggleResetDisplay,
        )
        Text(
            text = stringResource(card.statusLabelResId),
            style = MaterialTheme.typography.labelMedium,
            color = toneColor(tone),
            maxLines = 1,
        )
    }
}

@Composable
private fun BalanceQuotaCard(card: HomeQuotaCardUi) {
    val tone = card.tone
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(card.titleResId),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusDot(tone = tone)
        }
        Text(
            text = buildString {
                append(
                    formatProviderBalance(
                        card.balanceAmount,
                        card.balanceCurrency,
                    ).orEmpty(),
                )
            }.trim(),
            style = QuotaMeterTypography.current.number,
            color = MaterialTheme.colorScheme.onSurface,
        )
        val originalBalance = formatProviderBalance(
            card.originalBalanceAmount,
            card.originalBalanceCurrency,
        )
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
        card.subLabel?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Text(
            text = stringResource(card.statusLabelResId),
            style = MaterialTheme.typography.labelMedium,
            color = toneColor(tone),
            maxLines = 1,
        )
    }
}

@Composable
private fun UsageCountQuotaCard(
    card: HomeQuotaCardUi,
    countdownNow: Instant?,
    animateInitial: Boolean,
    onToggleResetDisplay: () -> Unit,
) {
    val tone = card.tone
    val percent = card.percent
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(card.titleResId),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StatusDot(tone = tone)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${card.usedCount ?: "–"} / ${card.limitCount ?: "–"}",
                style = QuotaMeterTypography.current.number,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        MotionQuotaRail(
            percent = percent,
            color = toneColor(tone),
            animateInitial = animateInitial,
        )
        ResetTimeText(
            resetAt = card.resetAt,
            countdownNow = countdownNow,
            onToggleResetDisplay = onToggleResetDisplay,
        )
        Text(
            text = stringResource(card.statusLabelResId),
            style = MaterialTheme.typography.labelMedium,
            color = toneColor(tone),
            maxLines = 1,
        )
    }
}

@Composable
private fun ResetTimeText(
    resetAt: Instant?,
    countdownNow: Instant?,
    onToggleResetDisplay: () -> Unit,
) {
    val isCountdown = countdownNow != null
    val text = if (isCountdown) {
        formatResetCountdown(
            resetAt = resetAt,
            now = countdownNow,
            unavailableText = stringResource(R.string.home_reset_countdown_unavailable),
        )
    } else {
        resetAt?.let {
            stringResource(R.string.home_reset_at_format, formattedInstant(it))
        } ?: stringResource(R.string.home_reset_unavailable)
    }
    val toggleLabel = stringResource(
        if (isCountdown) R.string.home_reset_toggle_date else R.string.home_reset_toggle_countdown,
    )
    val baseStyle = MaterialTheme.typography.labelSmall
    val style = if (isCountdown) baseStyle.copy(fontFeatureSettings = "tnum") else baseStyle
    Text(
        text = text,
        style = style,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = toggleLabel,
                onClick = onToggleResetDisplay,
            ),
    )
}

@Composable
private fun StatusDot(tone: HomeStatusTone) {
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val shouldBreathe = QuotaMeterMotion.statusDotBreathEnabled(
        isSemanticTone = tone != HomeStatusTone.Neutral,
        animatorsEnabled = animatorsEnabled,
    )
    val color = toneColor(tone)
    val haloScale: Float
    val haloAlpha: Float
    if (shouldBreathe) {
        val transition = rememberInfiniteTransition(label = "quota_status_dot_breath")
        val animatedScale by transition.animateFloat(
            initialValue = 1f,
            targetValue = QuotaMeterMotion.StatusDotBreathMaxScale,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = QuotaMeterMotion.StatusDotBreathDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "quota_status_dot_halo_scale",
        )
        val animatedAlpha by transition.animateFloat(
            initialValue = QuotaMeterMotion.StatusDotBreathMinAlpha,
            targetValue = STATUS_DOT_MIN_ALPHA,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = QuotaMeterMotion.StatusDotBreathDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "quota_status_dot_halo_alpha",
        )
        haloScale = animatedScale
        haloAlpha = animatedAlpha
    } else {
        haloScale = 1f
        haloAlpha = 0f
    }

    Box(
        modifier = Modifier
            .size(STATUS_DOT_CONTAINER_DP.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (haloAlpha > 0f) {
            Box(
                modifier = Modifier
                    .size(STATUS_DOT_HALO_DP.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .clip(CircleShape)
                    .background(color),
            )
        }
        Box(
            modifier = Modifier
                .size(STATUS_DOT_CORE_DP.dp)
                .clip(CircleShape)
                .background(color),
        )
    }
}
