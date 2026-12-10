package com.kmnexus.quotameter.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.avatarColor
import com.kmnexus.quotameter.ui.theme.avatarInitialColor

private const val HERO_AVATAR_SIZE_DP = 42
private const val HERO_AVATAR_ICON_SIZE_DP = 26
private const val HERO_AVATAR_BORDER_ALPHA = 0.16f

@Composable
internal fun HomeHeroAvatarBadge(
    @DrawableRes providerIconResId: Int?,
    avatarInitial: String,
    avatarColorKey: String,
) {
    if (providerIconResId != null) {
        Box(
            modifier = Modifier
                .size(HERO_AVATAR_SIZE_DP.dp)
                .clip(CircleShape)
                .background(QuotaMeterTheme.colors.surface)
                .border(
                    width = 1.dp,
                    color = QuotaMeterTheme.colors.secondary.copy(alpha = HERO_AVATAR_BORDER_ALPHA),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(providerIconResId),
                contentDescription = null,
                tint = QuotaMeterTheme.colors.primary,
                modifier = Modifier.size(HERO_AVATAR_ICON_SIZE_DP.dp),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(HERO_AVATAR_SIZE_DP.dp)
                .clip(CircleShape)
                .background(avatarColor(avatarColorKey)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = avatarInitial,
                style = MaterialTheme.typography.labelLarge,
                color = avatarInitialColor(),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun HomeAccountAvatarBadge(
    @DrawableRes providerIconResId: Int?,
    avatarInitial: String,
    avatarColorKey: String,
    size: Dp = 38.dp,
    iconSize: Dp = 21.dp,
    initialStyle: TextStyle = MaterialTheme.typography.labelLarge,
) {
    if (providerIconResId != null) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(QuotaMeterTheme.colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(providerIconResId),
                contentDescription = null,
                tint = QuotaMeterTheme.colors.primary,
                modifier = Modifier.size(iconSize),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(avatarColor(avatarColorKey)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = avatarInitial,
                style = initialStyle,
                color = avatarInitialColor(),
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun AccountLabel(account: HomeAccountUi) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(QuotaMeterShapes.lg)
            .background(QuotaMeterTheme.colors.surface)
            .padding(QuotaMeterSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        HomeAccountAvatarBadge(
            providerIconResId = account.providerIconResId,
            avatarInitial = account.avatarInitial,
            avatarColorKey = account.avatarColorKey,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.displayName,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.home_viewing_account),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
