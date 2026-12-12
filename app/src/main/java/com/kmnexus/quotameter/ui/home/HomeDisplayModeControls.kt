package com.kmnexus.quotameter.ui.home

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.home.HomeDisplayMode
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme

internal const val HOME_DISPLAY_MODE_SINGLE_TAG = "home_display_mode_single"
internal const val HOME_DISPLAY_MODE_PROVIDER_TAG = "home_display_mode_provider"
internal const val HOME_PROVIDER_SELECTOR_TAG = "home_provider_selector"

private const val MODE_SWITCHER_SEGMENT_WIDTH_DP = 42
private const val MODE_SWITCHER_SEGMENT_HEIGHT_DP = 34
private const val MODE_SWITCHER_TRACK_PADDING_DP = 3
private const val MODE_SWITCHER_ICON_SIZE_DP = 18
private const val MODE_SWITCHER_ANIM_MILLIS = 240
private const val SELECTOR_AVATAR_SIZE_DP = 20
private const val SELECTOR_ICON_SIZE_DP = 13
private const val SELECTOR_DROPDOWN_AVATAR_DP = 24
private const val SELECTOR_DROPDOWN_ICON_DP = 14
private const val SELECTOR_CHEVRON_SIZE_DP = 16
private const val SELECTOR_MAX_LABEL_WIDTH_DP = 176

private data class HomeDisplayModeOption(
    val mode: HomeDisplayMode,
    @param:DrawableRes val iconResId: Int,
    @param:StringRes val labelResId: Int,
    val tag: String,
)

@Composable
internal fun HomeDisplayModeSwitcher(
    selectedMode: HomeDisplayMode,
    onModeSelected: (HomeDisplayMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = remember {
        listOf(
            HomeDisplayModeOption(
                mode = HomeDisplayMode.SingleAccount,
                iconResId = R.drawable.ic_home_mode_single,
                labelResId = R.string.home_display_mode_single,
                tag = HOME_DISPLAY_MODE_SINGLE_TAG,
            ),
            HomeDisplayModeOption(
                mode = HomeDisplayMode.ProviderAccounts,
                iconResId = R.drawable.ic_home_mode_provider,
                labelResId = R.string.home_display_mode_provider,
                tag = HOME_DISPLAY_MODE_PROVIDER_TAG,
            ),
        )
    }
    val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
    val selectedIndex = options.indexOfFirst { it.mode == selectedMode }.coerceAtLeast(0)
    val segmentWidth = MODE_SWITCHER_SEGMENT_WIDTH_DP.dp
    val segmentHeight = MODE_SWITCHER_SEGMENT_HEIGHT_DP.dp
    val indicatorOffset by animateDpAsState(
        targetValue = segmentWidth * selectedIndex,
        animationSpec = if (animatorsEnabled) {
            tween(durationMillis = MODE_SWITCHER_ANIM_MILLIS, easing = FastOutSlowInEasing)
        } else {
            snap()
        },
        label = "home_display_mode_indicator",
    )

    Box(
        modifier = modifier
            .background(QuotaMeterTheme.colors.neutralAlt, QuotaMeterShapes.pill)
            .border(1.dp, QuotaMeterTheme.colors.border, QuotaMeterShapes.pill)
            .padding(MODE_SWITCHER_TRACK_PADDING_DP.dp),
    ) {
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .height(segmentHeight)
                .background(QuotaMeterTheme.colors.accent, QuotaMeterShapes.pill),
        )
        Row(modifier = Modifier.selectableGroup()) {
            options.forEach { option ->
                HomeDisplayModeSegment(
                    option = option,
                    selected = selectedMode == option.mode,
                    animatorsEnabled = animatorsEnabled,
                    onClick = { onModeSelected(option.mode) },
                )
            }
        }
    }
}

@Composable
private fun HomeDisplayModeSegment(
    option: HomeDisplayModeOption,
    selected: Boolean,
    animatorsEnabled: Boolean,
    onClick: () -> Unit,
) {
    val onSelectedColor = MaterialTheme.colorScheme.onPrimary
    val onUnselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val iconColor by animateColorAsState(
        targetValue = if (selected) onSelectedColor else onUnselectedColor,
        animationSpec = if (animatorsEnabled) tween(durationMillis = MODE_SWITCHER_ANIM_MILLIS) else snap(),
        label = "home_display_mode_icon_color",
    )
    val description = stringResource(option.labelResId)
    Box(
        modifier = Modifier
            .testTag(option.tag)
            .width(MODE_SWITCHER_SEGMENT_WIDTH_DP.dp)
            .height(MODE_SWITCHER_SEGMENT_HEIGHT_DP.dp)
            .clip(QuotaMeterShapes.pill)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(option.iconResId),
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(MODE_SWITCHER_ICON_SIZE_DP.dp),
        )
    }
}

@Composable
internal fun HomeProviderSelector(
    providerChoices: List<HomeProviderChoiceUi>,
    selectedProviderId: ProviderId?,
    onProviderSelected: (ProviderId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedChoice = providerChoices.firstOrNull { it.providerId == selectedProviderId }
        ?: providerChoices.firstOrNull()
        ?: return
    var expanded by remember { mutableStateOf(false) }
    val canSwitch = providerChoices.size > 1

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .testTag(HOME_PROVIDER_SELECTOR_TAG)
                .clip(QuotaMeterShapes.pill)
                .background(QuotaMeterTheme.colors.surface)
                .border(1.dp, QuotaMeterTheme.colors.border, QuotaMeterShapes.pill)
                .then(if (canSwitch) Modifier.clickable { expanded = true } else Modifier)
                .padding(horizontal = QuotaMeterSpacing.md, vertical = QuotaMeterSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HomeAccountAvatarBadge(
                providerIconResId = selectedChoice.providerIconResId,
                avatarInitial = selectedChoice.displayName.take(1).uppercase(LocalLocale.current.platformLocale),
                avatarColorKey = selectedChoice.providerId.value,
                size = SELECTOR_AVATAR_SIZE_DP.dp,
                iconSize = SELECTOR_ICON_SIZE_DP.dp,
                initialStyle = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = "${selectedChoice.displayName} · ${selectedChoice.accountCount}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = SELECTOR_MAX_LABEL_WIDTH_DP.dp),
            )
            if (canSwitch) {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = stringResource(R.string.home_provider_selector),
                    tint = QuotaMeterTheme.colors.accent,
                    modifier = Modifier.size(SELECTOR_CHEVRON_SIZE_DP.dp),
                )
            }
        }
        if (canSwitch) {
            HomeProviderDropdownMenu(
                expanded = expanded,
                providerChoices = providerChoices,
                selectedProviderId = selectedChoice.providerId,
                onDismiss = { expanded = false },
                onProviderSelected = { providerId ->
                    expanded = false
                    onProviderSelected(providerId)
                },
            )
        }
    }
}

@Composable
private fun HomeProviderDropdownMenu(
    expanded: Boolean,
    providerChoices: List<HomeProviderChoiceUi>,
    selectedProviderId: ProviderId,
    onDismiss: () -> Unit,
    onProviderSelected: (ProviderId) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        providerChoices.forEach { choice ->
            val selected = choice.providerId == selectedProviderId
            DropdownMenuItem(
                text = { HomeProviderDropdownRow(choice = choice, selected = selected) },
                onClick = { if (selected) onDismiss() else onProviderSelected(choice.providerId) },
            )
        }
    }
}

@Composable
private fun HomeProviderDropdownRow(
    choice: HomeProviderChoiceUi,
    selected: Boolean,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeAccountAvatarBadge(
            providerIconResId = choice.providerIconResId,
            avatarInitial = choice.displayName.take(1).uppercase(LocalLocale.current.platformLocale),
            avatarColorKey = choice.providerId.value,
            size = SELECTOR_DROPDOWN_AVATAR_DP.dp,
            iconSize = SELECTOR_DROPDOWN_ICON_DP.dp,
            initialStyle = MaterialTheme.typography.labelSmall,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = choice.displayName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = providerAccountCountText(choice.accountCount),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_action_done),
                contentDescription = null,
                tint = QuotaMeterTheme.colors.accent,
                modifier = Modifier.size(SELECTOR_CHEVRON_SIZE_DP.dp),
            )
        }
    }
}

@Composable
internal fun providerAccountCountText(count: Int): String =
    if (count == 1) {
        stringResource(R.string.home_provider_account_count_one)
    } else {
        stringResource(R.string.home_provider_account_count_format, count)
    }
