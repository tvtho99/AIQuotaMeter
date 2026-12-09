package com.kmnexus.quotameter.ui.account

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.ui.home.formattedInstant
import com.kmnexus.quotameter.ui.motion.QuotaMeterMotion
import com.kmnexus.quotameter.ui.motion.rememberQuotaMeterAnimatorsEnabled
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.avatarColor
import com.kmnexus.quotameter.ui.theme.avatarInitialColor
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale

@Composable
internal fun DefaultAccountCard(account: AccountItemUi) {
    AccountSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccountAvatar(account = account, size = 48.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
            ) {
                Text(
                    text = account.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.account_default_card_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusBadge(account = account)
        }
    }
}

@Composable
internal fun EmptyAccountsCard(onAddAccountClick: () -> Unit) {
    AccountSurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md)) {
            Text(
                text = stringResource(R.string.account_no_accounts_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.account_no_accounts_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onAddAccountClick, shape = QuotaMeterShapes.md) {
                Text(text = stringResource(R.string.account_add_account))
            }
        }
    }
}

@Composable
internal fun AccountCard(
    account: AccountItemUi,
    onRenameClick: (LocalAccountId) -> Unit,
    onReloginClick: (LocalAccountId) -> Unit,
    onQuotaAlertToggle: (LocalAccountId, QuotaWindowId, Boolean) -> Unit,
    onDeleteClick: (LocalAccountId) -> Unit,
    onToggleExpanded: (LocalAccountId) -> Unit,
) {
    AccountSurfaceCard {
        val animatorsEnabled = rememberQuotaMeterAnimatorsEnabled()
        Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md)) {
            val toggleLabel = stringResource(
                if (account.isExpanded) R.string.account_collapse else R.string.account_expand,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClickLabel = toggleLabel) { onToggleExpanded(account.id) },
                horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AccountAvatar(account = account, size = 44.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(account.statusLabelResId),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = account.lastSuccessfulRefreshAt?.let {
                            stringResource(account.refreshSummaryResId, formattedInstant(it))
                        } ?: stringResource(account.refreshSummaryResId),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusBadge(account = account)
                    AccountExpandIconButton(
                        isExpanded = account.isExpanded,
                        animatorsEnabled = animatorsEnabled,
                        onClick = { onToggleExpanded(account.id) },
                    )
                }
            }
            if (!account.isExpanded && account.quotaSummaries.isNotEmpty()) {
                CollapsedQuotaPreviewGrid(
                    summaries = account.quotaSummaries,
                    onClick = { onToggleExpanded(account.id) },
                )
            }
            AccountDetailsDrawer(
                account = account,
                animatorsEnabled = animatorsEnabled,
                onRenameClick = onRenameClick,
                onReloginClick = onReloginClick,
                onQuotaAlertToggle = onQuotaAlertToggle,
                onDeleteClick = onDeleteClick,
            )
        }
    }
}

@Composable
private fun CollapsedQuotaPreviewGrid(
    summaries: List<AccountQuotaSummaryUi>,
    onClick: () -> Unit,
) {
    val visibleSummaries = summaries.take(MAX_COLLAPSED_QUOTA_PILLS)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
    ) {
        visibleSummaries.chunked(2).forEach { rowSummaries ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            ) {
                rowSummaries.forEach { summary ->
                    CollapsedQuotaPreviewPill(
                        summary = summary,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowSummaries.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CollapsedQuotaPreviewPill(
    summary: AccountQuotaSummaryUi,
    modifier: Modifier = Modifier,
) {
    val valueText = summary.valueText
        ?: summary.percent?.let { stringResource(R.string.account_quota_percent_format, it) }
        ?: stringResource(R.string.account_quota_placeholder_no_data)
    val valueColor = when (summary.tone) {
        AccountStatusTone.Danger -> QuotaMeterTheme.colors.danger
        AccountStatusTone.Warning -> QuotaMeterTheme.colors.warning
        AccountStatusTone.Success,
        AccountStatusTone.Neutral,
        -> MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = modifier
            .clip(QuotaMeterShapes.sm)
            .background(QuotaMeterTheme.colors.surfaceSoft)
            .border(1.dp, QuotaMeterTheme.colors.border, QuotaMeterShapes.sm)
            .padding(horizontal = QuotaMeterSpacing.md, vertical = QuotaMeterSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(summary.labelResId),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelLarge,
            color = valueColor,
            maxLines = 1,
        )
    }
}

private const val MAX_COLLAPSED_QUOTA_PILLS = 4

@Composable
private fun AccountExpandIconButton(
    isExpanded: Boolean,
    animatorsEnabled: Boolean,
    onClick: () -> Unit,
) {
    val rotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = if (animatorsEnabled) {
            tween(
                durationMillis = QuotaMeterMotion.AccountDrawerDurationMillis,
                easing = FastOutSlowInEasing,
            )
        } else {
            snap()
        },
        label = "account_expand_icon_rotation",
    )
    IconButton(
        onClick = onClick,
        modifier = Modifier.clearAndSetSemantics {},
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_chevron_down),
            contentDescription = null,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer { rotationZ = rotation },
            tint = QuotaMeterTheme.colors.accent,
        )
    }
}

@Composable
private fun AccountDetailsDrawer(
    account: AccountItemUi,
    animatorsEnabled: Boolean,
    onRenameClick: (LocalAccountId) -> Unit,
    onReloginClick: (LocalAccountId) -> Unit,
    onQuotaAlertToggle: (LocalAccountId, QuotaWindowId, Boolean) -> Unit,
    onDeleteClick: (LocalAccountId) -> Unit,
) {
    AnimatedVisibility(
        visible = account.isExpanded,
        modifier = Modifier.clipToBounds(),
        enter = if (animatorsEnabled) {
            expandVertically(
                expandFrom = Alignment.Top,
                animationSpec = tween(
                    durationMillis = QuotaMeterMotion.AccountDrawerDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
            ) + fadeIn(
                animationSpec = tween(
                    durationMillis = QuotaMeterMotion.AccountDrawerDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
            )
        } else {
            EnterTransition.None
        },
        exit = if (animatorsEnabled) {
            shrinkVertically(
                shrinkTowards = Alignment.Top,
                animationSpec = tween(
                    durationMillis = QuotaMeterMotion.AccountDrawerDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
            ) + fadeOut(
                animationSpec = tween(
                    durationMillis = QuotaMeterMotion.AccountDrawerDurationMillis,
                    easing = FastOutSlowInEasing,
                ),
            )
        } else {
            ExitTransition.None
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md)) {
            PlanCreditsRow(account = account)
            QuotaSummaryRow(account.quotaSummaries)
            if (account.modelFamilies.isNotEmpty()) {
                ModelDetailsSection(account.modelFamilies)
            }
            QuotaAlertSwitches(
                account = account,
                onQuotaAlertToggle = onQuotaAlertToggle,
            )
            AccountActions(
                account = account,
                onRenameClick = onRenameClick,
                onReloginClick = onReloginClick,
                onDeleteClick = onDeleteClick,
            )
        }
    }
}

@Composable
internal fun SectionLabel(resId: Int) {
    Text(
        text = stringResource(resId),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun AccountSurfaceCard(content: @Composable () -> Unit) {
    Card(
        shape = QuotaMeterShapes.xl,
        colors = CardDefaults.cardColors(containerColor = QuotaMeterTheme.colors.surface),
        border = BorderStroke(1.dp, QuotaMeterTheme.colors.border),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(QuotaMeterSpacing.lg),
        ) {
            content()
        }
    }
}

@Composable
private fun PlanCreditsRow(account: AccountItemUi) {
    val locales = LocalConfiguration.current.locales
    val locale = (if (!locales.isEmpty) locales[0] else null) ?: Locale.getDefault()
    val planType = account.planType
    val hasCredits = account.credits !is AccountCreditsUi.Unavailable
    if (planType == null && !hasCredits) return
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        if (planType != null) {
            AccountMetadataTile(
                label = stringResource(R.string.account_plan_label),
                value = planType,
                modifier = Modifier.weight(1f),
            )
        }
        if (hasCredits) {
            AccountMetadataTile(
                label = stringResource(R.string.account_credits_label),
                value = account.credits.displayText(locale),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AccountMetadataTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(QuotaMeterShapes.md)
            .background(QuotaMeterTheme.colors.surfaceSoft)
            .padding(QuotaMeterSpacing.md),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuotaSummaryRow(summaries: List<AccountQuotaSummaryUi>) {
    Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md)) {
        summaries.chunked(2).forEach { rowSummaries ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
            ) {
                rowSummaries.forEach { summary ->
                    QuotaSummaryTile(summary = summary, modifier = Modifier.weight(1f))
                }
                if (rowSummaries.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QuotaSummaryTile(
    summary: AccountQuotaSummaryUi,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(QuotaMeterShapes.md)
            .background(QuotaMeterTheme.colors.surfaceSoft)
            .padding(QuotaMeterSpacing.md),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs),
    ) {
        Text(
            text = stringResource(summary.labelResId),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = summary.valueText
                ?: summary.percent?.let {
                    stringResource(R.string.account_quota_percent_format, it)
                }
                ?: stringResource(R.string.account_quota_placeholder_no_data),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        summary.originalValueText?.let { original ->
            Text(
                text = original,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (summary.grantedText != null || summary.toppedUpText != null) {
            Text(
                text = stringResource(
                    R.string.quota_balance_breakdown_format,
                    summary.grantedText.orEmpty(),
                    summary.toppedUpText.orEmpty(),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ModelDetailsSection(families: List<AccountModelFamilyUi>) {
    var expanded by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(QuotaMeterShapes.md)
            .background(QuotaMeterTheme.colors.surfaceSoft)
            .padding(QuotaMeterSpacing.md),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.account_model_details_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (expanded) "▾" else "▸",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (expanded) {
            families.forEach { family ->
                Text(
                    text = family.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                family.models.forEach { model ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = QuotaMeterSpacing.sm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = model.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.account_quota_percent_format, model.remainingPercent),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuotaAlertSwitches(
    account: AccountItemUi,
    onQuotaAlertToggle: (LocalAccountId, QuotaWindowId, Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(QuotaMeterShapes.md)
            .background(QuotaMeterTheme.colors.surfaceSoft)
            .padding(QuotaMeterSpacing.md),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
    ) {
        Text(
            text = stringResource(R.string.account_quota_alerts_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        account.alertToggles.forEach { toggle ->
            QuotaAlertSwitchLine(
                label = stringResource(toggle.labelResId),
                checked = toggle.enabled,
                onCheckedChange = { enabled ->
                    onQuotaAlertToggle(account.id, QuotaWindowId(toggle.windowId), enabled)
                },
            )
        }
    }
}

@Composable
private fun QuotaAlertSwitchLine(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun AccountActions(
    account: AccountItemUi,
    onRenameClick: (LocalAccountId) -> Unit,
    onReloginClick: (LocalAccountId) -> Unit,
    onDeleteClick: (LocalAccountId) -> Unit,
) {
    val actionButtonBorder = BorderStroke(1.dp, QuotaMeterTheme.colors.border)
    Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm)) {
            OutlinedButton(
                onClick = { onRenameClick(account.id) },
                modifier = Modifier.weight(1f),
                shape = QuotaMeterShapes.md,
            ) {
                Text(text = stringResource(R.string.account_rename))
            }
            OutlinedButton(
                onClick = { onReloginClick(account.id) },
                modifier = Modifier.weight(1f),
                shape = QuotaMeterShapes.md,
            ) {
                Text(text = stringResource(R.string.account_relogin))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm)) {
            OutlinedButton(
                onClick = { onDeleteClick(account.id) },
                modifier = Modifier.weight(1f),
                shape = QuotaMeterShapes.md,
                border = actionButtonBorder,
            ) {
                Text(
                    text = stringResource(R.string.account_delete),
                    color = QuotaMeterTheme.colors.danger,
                )
            }
        }
    }
}


@Composable
private fun StatusBadge(account: AccountItemUi) {
    Box(
        modifier = Modifier
            .clip(QuotaMeterShapes.pill)
            .background(account.tone.softColor())
            .padding(horizontal = QuotaMeterSpacing.md, vertical = QuotaMeterSpacing.sm),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(account.badgeLabelResId),
            style = MaterialTheme.typography.labelSmall,
            color = account.tone.color(),
            maxLines = 1,
        )
    }
}

@Composable
private fun AccountAvatar(account: AccountItemUi, size: Dp) {
    val iconRes = account.providerIconResId
    if (iconRes != null) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(QuotaMeterTheme.colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = QuotaMeterTheme.colors.primary,
                modifier = Modifier.size(size * 0.56f),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(avatarColor(account.avatarColorKey)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = account.avatarInitial,
                style = MaterialTheme.typography.titleMedium,
                color = avatarInitialColor(),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AccountCreditsUi.displayText(locale: Locale): String =
    when (this) {
        is AccountCreditsUi.Balance -> stringResource(
            R.string.account_credits_balance_format,
            formatCreditBalance(amount, locale),
        )
        AccountCreditsUi.Unlimited -> stringResource(R.string.account_credits_unlimited)
        AccountCreditsUi.Unavailable -> stringResource(R.string.account_credits_unavailable)
    }

private fun formatCreditBalance(amount: Double, locale: Locale): String =
    NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = 0
        maximumFractionDigits = 2
    }.format(amount)

@Composable
@ReadOnlyComposable
private fun AccountStatusTone.color(): Color =
    when (this) {
        AccountStatusTone.Neutral -> QuotaMeterTheme.colors.secondary
        AccountStatusTone.Success -> QuotaMeterTheme.colors.success
        AccountStatusTone.Warning -> QuotaMeterTheme.colors.warning
        AccountStatusTone.Danger -> QuotaMeterTheme.colors.danger
    }

@Composable
@ReadOnlyComposable
private fun AccountStatusTone.softColor(): Color =
    when (this) {
        AccountStatusTone.Neutral -> QuotaMeterTheme.colors.neutralAlt
        AccountStatusTone.Success -> QuotaMeterTheme.colors.successSoft
        AccountStatusTone.Warning -> QuotaMeterTheme.colors.warningSoft
        AccountStatusTone.Danger -> QuotaMeterTheme.colors.dangerSoft
    }
