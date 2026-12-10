package com.kmnexus.quotameter.ui.home

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.components.LiquidGlassSurfaceRole
import com.kmnexus.quotameter.ui.components.QmLiquidGlassSurface
import com.kmnexus.quotameter.ui.motion.QuotaMeterMotion
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.providerErrorMessage
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.avatarColor
import com.kmnexus.quotameter.ui.theme.avatarInitialColor
import java.time.Instant
import java.util.Locale

private const val ACCOUNT_CARD_CORNER_RADIUS_DP = 24
private const val COLLAPSED_ACCOUNT_CARD_CORNER_RADIUS_DP = 18
private const val ACCOUNT_AVATAR_SIZE_DP = 36
private const val DEFAULT_BADGE_HORIZONTAL_DP = 8
private const val DEFAULT_BADGE_VERTICAL_DP = 2
private const val ACCOUNT_CHEVRON_ICON_SIZE_DP = 18
private const val ACCOUNT_TOGGLE_MIN_HEIGHT_DP = 48
private const val CHEVRON_COLLAPSED_ROTATION_DEG = 0f
private const val CHEVRON_EXPANDED_ROTATION_DEG = 180f

internal data class ProviderAccountCardState(
    val isCollapsed: Boolean,
    val countdownNow: Instant?,
    val onToggleCollapsed: () -> Unit,
    val onToggleResetDisplay: () -> Unit,
    val onReloginAccount: (ProviderId, LocalAccountId, String?) -> Unit,
)

@Composable
internal fun HomeProviderAccountCard(
    account: HomeProviderAccountUi,
    state: ProviderAccountCardState,
) {
    QmLiquidGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(homeProviderAccountCardTag(account.localAccountId.value)),
        role = LiquidGlassSurfaceRole.Card,
        cornerRadius = if (state.isCollapsed) {
            COLLAPSED_ACCOUNT_CARD_CORNER_RADIUS_DP.dp
        } else {
            ACCOUNT_CARD_CORNER_RADIUS_DP.dp
        },
        contentPadding = PaddingValues(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            ProviderAccountHeaderRow(
                account = account,
                isCollapsed = state.isCollapsed,
                onToggleCollapsed = state.onToggleCollapsed,
            )
            if (!state.isCollapsed) {
                ProviderAccountExpandedBody(
                    account = account,
                    state = state,
                )
            }
        }
    }
}

@Composable
private fun ProviderAccountExpandedBody(
    account: HomeProviderAccountUi,
    state: ProviderAccountCardState,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = QuotaMeterSpacing.lg,
                end = QuotaMeterSpacing.lg,
                bottom = QuotaMeterSpacing.lg,
            ),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        if (account.quotaCards.isNotEmpty()) {
            ProviderAccountQuotaGrid(
                quotaCards = account.quotaCards,
                countdownNow = state.countdownNow,
                onToggleResetDisplay = state.onToggleResetDisplay,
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
                    state.onReloginAccount(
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
private fun ProviderAccountHeaderRow(
    account: HomeProviderAccountUi,
    isCollapsed: Boolean,
    onToggleCollapsed: () -> Unit,
) {
    val locales = LocalConfiguration.current.locales
    val locale = (if (!locales.isEmpty) locales[0] else null) ?: Locale.getDefault()
    val toggleLabel = stringResource(
        if (isCollapsed) R.string.home_provider_account_expand else R.string.home_provider_account_collapse,
    )
    val headerPadding = if (isCollapsed) {
        PaddingValues(horizontal = QuotaMeterSpacing.lg, vertical = QuotaMeterSpacing.md)
    } else {
        PaddingValues(
            start = QuotaMeterSpacing.lg,
            top = QuotaMeterSpacing.lg,
            end = QuotaMeterSpacing.lg,
            bottom = QuotaMeterSpacing.md,
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isCollapsed) Modifier.defaultMinSize(minHeight = ACCOUNT_TOGGLE_MIN_HEIGHT_DP.dp) else Modifier,
            )
            .testTag(homeProviderAccountToggleTag(account.localAccountId.value))
            .clickable(
                role = Role.Button,
                onClickLabel = toggleLabel,
                onClick = onToggleCollapsed,
            )
            .padding(headerPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        if (isCollapsed) {
            Text(
                text = account.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            ProviderAccountExpandedHeaderContent(
                account = account,
                locale = locale,
                modifier = Modifier.weight(1f),
            )
        }
        ProviderAccountChevronIcon(
            localAccountId = account.localAccountId.value,
            isCollapsed = isCollapsed,
        )
    }
}

@Composable
private fun ProviderAccountExpandedHeaderContent(
    account: HomeProviderAccountUi,
    locale: Locale,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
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

@Composable
private fun ProviderAccountChevronIcon(
    localAccountId: String,
    isCollapsed: Boolean,
) {
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val rotation by animateFloatAsState(
        targetValue = if (isCollapsed) CHEVRON_COLLAPSED_ROTATION_DEG else CHEVRON_EXPANDED_ROTATION_DEG,
        animationSpec = if (animatorsEnabled) {
            tween(
                durationMillis = QuotaMeterMotion.AccountDrawerDurationMillis,
                easing = FastOutSlowInEasing,
            )
        } else {
            snap()
        },
        label = "provider_account_chevron_rotation",
    )
    Icon(
        painter = painterResource(R.drawable.ic_chevron_down),
        contentDescription = null,
        tint = QuotaMeterTheme.colors.secondary,
        modifier = Modifier
            .testTag(homeProviderAccountChevronTag(localAccountId))
            .size(ACCOUNT_CHEVRON_ICON_SIZE_DP.dp)
            .graphicsLayer { rotationZ = rotation },
    )
}
