package com.kmnexus.quotameter.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.ui.components.LiquidGlassSurfaceRole
import com.kmnexus.quotameter.ui.components.QmLiquidGlassSurface
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant

internal fun homeProviderAccountCardTag(localAccountId: String): String =
    "home_provider_account_$localAccountId"

internal fun homeProviderAccountToggleTag(localAccountId: String): String =
    "home_provider_account_toggle_$localAccountId"

internal fun homeProviderAccountChevronTag(localAccountId: String): String =
    "home_provider_account_chevron_$localAccountId"

private const val HERO_CORNER_RADIUS_DP = 28
private const val EMPTY_CARD_CORNER_RADIUS_DP = 24

private val AccountIdSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

@Composable
internal fun HomeProviderOverviewContent(
    overview: HomeProviderOverviewUi,
    manualRefreshSuccessCount: Int,
    onReloginAccount: (ProviderId, LocalAccountId, String?) -> Unit,
    nowProvider: () -> Instant = Instant::now,
    header: @Composable () -> Unit = {},
) {
    var showResetCountdown by rememberSaveable { mutableStateOf(true) }
    var collapsedAccountIds by rememberSaveable(stateSaver = AccountIdSetSaver) {
        mutableStateOf(emptySet())
    }
    val countdownNow = providerCountdown(overview, collapsedAccountIds, showResetCountdown, nowProvider)
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val spacing = QuotaMeterSpacing.lg
    val accounts = overview.accounts
    LazyColumn(
        state = listState,
        contentPadding = providerListPadding(),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
                header()
                HomeProviderHeroCard(overview, manualRefreshSuccessCount)
            }
        }
        if (accounts.isEmpty()) item { HomeProviderEmptyCard() }
        if (accounts.size > 1) {
            stickyHeader(key = "picker") {
                HomeAccountJumpMenu(accounts) { account ->
                    collapsedAccountIds -= account.localAccountId.value
                    // The overview and pinned picker precede the account rows.
                    val target = 2 + accounts.indexOfFirst { it.localAccountId == account.localAccountId }
                    val pickerHeight = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == "picker" }?.size ?: 0
                    scope.launch { listState.animateScrollToItem(target, -pickerHeight) }
                }
            }
        }
        items(accounts, key = { "account:${it.localAccountId.value}" }) { account ->
            val accountId = account.localAccountId.value
            val isCollapsed = accountId in collapsedAccountIds
            HomeProviderAccountCard(
                account = account,
                state = ProviderAccountCardState(
                    isCollapsed = isCollapsed,
                    countdownNow = countdownNow,
                    onToggleCollapsed = {
                        collapsedAccountIds = if (isCollapsed) {
                            collapsedAccountIds - accountId
                        } else {
                            collapsedAccountIds + accountId
                        }
                    },
                    onToggleResetDisplay = { showResetCountdown = !showResetCountdown },
                    onReloginAccount = onReloginAccount,
                ),
            )
        }
    }
}

private fun providerListPadding() = PaddingValues(
    start = QuotaMeterSpacing.xl,
    end = QuotaMeterSpacing.xl,
    top = QuotaMeterSpacing.xxl,
    bottom = QuotaMeterSpacing.xxl + QuotaMeterSpacing.bottomNavigationClearance,
)

@Composable
private fun providerCountdown(
    overview: HomeProviderOverviewUi,
    collapsedAccountIds: Set<String>,
    showResetCountdown: Boolean,
    nowProvider: () -> Instant,
) = rememberCountdownNow(
    enabled = showResetCountdown,
    shouldTick = overview.accounts.any { account ->
        account.localAccountId.value !in collapsedAccountIds &&
            account.quotaCards.any { it.resetAt != null }
    },
    nowProvider = nowProvider,
)

@Composable
private fun HomeProviderHeroCard(
    overview: HomeProviderOverviewUi,
    manualRefreshSuccessCount: Int,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        QmLiquidGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            role = LiquidGlassSurfaceRole.Hero,
            cornerRadius = HERO_CORNER_RADIUS_DP.dp,
            contentPadding = PaddingValues(QuotaMeterSpacing.lg),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.lg),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
                ) {
                    HomeHeroAvatarBadge(
                        providerIconResId = overview.providerIconResId,
                        avatarInitial = overview.displayName.take(1).uppercase(LocalLocale.current.platformLocale),
                        avatarColorKey = overview.providerId.value,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs)) {
                        Text(
                            text = overview.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = QuotaMeterTheme.colors.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = providerAccountCountText(overview.accountCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = QuotaMeterTheme.colors.secondary,
                            maxLines = 1,
                        )
                        Text(
                            text = stringResource(overview.statusTitleResId),
                            style = MaterialTheme.typography.labelSmall,
                            color = toneColor(overview.tone),
                            maxLines = 1,
                        )
                    }
                }
                if (overview.accountCount > 0) {
                    ProviderReadinessSummary(overview = overview)
                }
            }
        }
        RefreshSuccessSweep(
            successCount = manualRefreshSuccessCount,
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
private fun ProviderReadinessSummary(overview: HomeProviderOverviewUi) {
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
    ) {
        Text(
            text = stringResource(
                R.string.home_provider_ready_summary_format,
                overview.readyAccountCount,
                overview.accountCount,
            ),
            style = MaterialTheme.typography.labelLarge,
            color = QuotaMeterTheme.colors.primary,
            maxLines = 1,
        )
        if (overview.attentionAccountCount > 0) {
            Text(
                text = stringResource(
                    R.string.home_provider_attention_summary_format,
                    overview.attentionAccountCount,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = toneColor(overview.tone),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun HomeProviderEmptyCard() {
    QmLiquidGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        role = LiquidGlassSurfaceRole.Card,
        cornerRadius = EMPTY_CARD_CORNER_RADIUS_DP.dp,
        contentPadding = PaddingValues(QuotaMeterSpacing.lg),
    ) {
        Text(
            text = stringResource(R.string.home_provider_empty_accounts),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
