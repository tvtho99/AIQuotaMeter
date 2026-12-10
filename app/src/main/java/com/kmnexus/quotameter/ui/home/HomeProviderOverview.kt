package com.kmnexus.quotameter.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.components.LiquidGlassSurfaceRole
import com.kmnexus.quotameter.ui.components.QmLiquidGlassSurface
import com.kmnexus.quotameter.ui.providerErrorMessage
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.avatarColor
import com.kmnexus.quotameter.ui.theme.avatarInitialColor
import java.time.Instant
import java.util.Locale

internal fun homeProviderAccountCardTag(localAccountId: String): String =
    "home_provider_account_$localAccountId"

private const val HERO_CORNER_RADIUS_DP = 28
private const val ACCOUNT_CARD_CORNER_RADIUS_DP = 24
private const val ACCOUNT_AVATAR_SIZE_DP = 36
private const val DEFAULT_BADGE_HORIZONTAL_DP = 8
private const val DEFAULT_BADGE_VERTICAL_DP = 2

@Composable
internal fun HomeProviderOverviewContent(
    overview: HomeProviderOverviewUi,
    manualRefreshSuccessCount: Int,
    onReloginAccount: (ProviderId, LocalAccountId, String?) -> Unit,
    nowProvider: () -> Instant = Instant::now,
) {
    var showResetCountdown by rememberSaveable { mutableStateOf(false) }
    val hasAnyResetAt = overview.accounts.any { account -> account.quotaCards.any { it.resetAt != null } }
    val countdownNow = rememberCountdownNow(
        enabled = showResetCountdown,
        shouldTick = hasAnyResetAt,
        nowProvider = nowProvider,
    )

    HomeProviderHeroCard(
        overview = overview,
        manualRefreshSuccessCount = manualRefreshSuccessCount,
    )
    if (overview.accounts.isEmpty()) {
        HomeProviderEmptyCard()
    } else {
        overview.accounts.forEach { account ->
            HomeProviderAccountCard(
                account = account,
                countdownNow = countdownNow,
                onToggleResetDisplay = { showResetCountdown = !showResetCountdown },
                onReloginAccount = onReloginAccount,
            )
        }
    }
}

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
                        avatarInitial = overview.displayName.take(1).uppercase(Locale.getDefault()),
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
        cornerRadius = ACCOUNT_CARD_CORNER_RADIUS_DP.dp,
        contentPadding = PaddingValues(QuotaMeterSpacing.lg),
    ) {
        Text(
            text = stringResource(R.string.home_provider_empty_accounts),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HomeProviderAccountCard(
    account: HomeProviderAccountUi,
    countdownNow: Instant?,
    onToggleResetDisplay: () -> Unit,
    onReloginAccount: (ProviderId, LocalAccountId, String?) -> Unit,
) {
    QmLiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(homeProviderAccountCardTag(account.localAccountId.value)),
        role = LiquidGlassSurfaceRole.Card,
        cornerRadius = ACCOUNT_CARD_CORNER_RADIUS_DP.dp,
        contentPadding = PaddingValues(QuotaMeterSpacing.lg),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
        ) {
            ProviderAccountHeaderRow(account = account)
            if (account.quotaCards.isNotEmpty()) {
                ProviderAccountQuotaGrid(
                    quotaCards = account.quotaCards,
                    countdownNow = countdownNow,
                    onToggleResetDisplay = onToggleResetDisplay,
                )
            } else {
                Text(
                    text = stringResource(account.statusDescriptionResId),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            account.errorMessageResId?.let { errorResId ->
                Text(
                    text = providerErrorMessage(errorResId, ProviderRegistry.displayNameFor(account.providerId)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (account.contentStatus == HomeContentStatus.AuthRequired) {
                OutlinedButton(
                    onClick = {
                        onReloginAccount(
                            account.providerId,
                            account.localAccountId,
                            account.providerAccountId,
                        )
                    },
                    shape = QuotaMeterShapes.md,
                ) {
                    Text(text = stringResource(R.string.account_relogin))
                }
            }
            ProviderAccountRefreshTimeline(account = account)
        }
    }
}

@Composable
private fun ProviderAccountRefreshTimeline(account: HomeProviderAccountUi) {
    account.lastSuccessfulRefreshAt?.let { refreshedAt ->
        Text(
            text = stringResource(R.string.home_last_refresh_format, formattedInstant(refreshedAt)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    val showLastAttempt = account.lastSuccessfulRefreshAt == null || account.errorMessageResId != null
    if (showLastAttempt) {
        account.lastAttemptFinishedAt?.let { attemptedAt ->
            Text(
                text = stringResource(R.string.home_last_attempt_format, formattedInstant(attemptedAt)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProviderAccountHeaderRow(account: HomeProviderAccountUi) {
    val locales = LocalConfiguration.current.locales
    val locale = (if (!locales.isEmpty) locales[0] else null) ?: Locale.getDefault()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(ACCOUNT_AVATAR_SIZE_DP.dp)
                .clip(CircleShape)
                .background(avatarColor(account.avatarColorKey)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = account.avatarInitial,
                style = MaterialTheme.typography.labelLarge,
                color = avatarInitialColor(),
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            ) {
                Text(
                    text = account.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (account.isDefault) {
                    DefaultAccountPillBadge()
                }
            }
            ProviderAccountMetaLine(account = account, locale = locale)
        }
    }
}

@Composable
private fun DefaultAccountPillBadge() {
    Box(
        modifier = Modifier
            .clip(QuotaMeterShapes.pill)
            .background(QuotaMeterTheme.colors.accentSoft)
            .padding(horizontal = DEFAULT_BADGE_HORIZONTAL_DP.dp, vertical = DEFAULT_BADGE_VERTICAL_DP.dp),
    ) {
        Text(
            text = stringResource(R.string.account_badge_default),
            style = MaterialTheme.typography.labelSmall,
            color = QuotaMeterTheme.colors.accent,
            maxLines = 1,
        )
    }
}

@Composable
private fun ProviderAccountMetaLine(
    account: HomeProviderAccountUi,
    locale: Locale,
) {
    val creditsText = if (account.credits !is HomeCreditsUi.Unavailable) {
        account.credits.displayText(locale)
    } else {
        null
    }
    val extraMeta = listOfNotNull(account.planType, creditsText).joinToString(" · ")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
    ) {
        Text(
            text = stringResource(account.statusTitleResId),
            style = MaterialTheme.typography.labelSmall,
            color = toneColor(account.tone),
            maxLines = 1,
        )
        if (extraMeta.isNotEmpty()) {
            Text(
                text = "· $extraMeta",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
