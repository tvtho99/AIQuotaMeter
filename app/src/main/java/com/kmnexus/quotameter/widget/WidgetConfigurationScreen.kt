package com.kmnexus.quotameter.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.ui.quota.quotaWindowLabelRes
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing

internal sealed interface WidgetConfigurationLoadResult {
    data class Loaded(val state: WidgetConfigurationScreenState) : WidgetConfigurationLoadResult
    data object Error : WidgetConfigurationLoadResult
}

internal enum class WidgetSaveOutcome(val shouldFinishOk: Boolean) {
    SavedAndRendered(shouldFinishOk = true),
    SavedRenderFailed(shouldFinishOk = true),
    SaveFailed(shouldFinishOk = false),
}

internal fun toggleWindowSelection(
    current: List<String>,
    windowId: String,
    available: List<String>,
): List<String> {
    val next = if (current.contains(windowId)) {
        current - windowId
    } else {
        if (current.size >= WIDGET_MAX_FIELDS) return current
        current + windowId
    }
    return available.filter { next.contains(it) }
}

internal fun toggleAccountSelection(
    current: List<WidgetAccountSelection>,
    account: WidgetAccountSelection,
): List<WidgetAccountSelection> =
    if (current.contains(account)) {
        current - account
    } else {
        if (current.size >= WIDGET_MAX_ACCOUNTS) current else current + account
    }

internal fun retainAvailableWindowIds(current: List<String>, available: List<String>): List<String> =
    available.filter { current.contains(it) }

internal fun resolveInitialWindowSelection(
    storedWindowIds: List<String>,
    availableWindowIds: List<String>,
    defaultWindowId: String,
): List<String> {
    val effectiveAvailable = availableWindowIds.ifEmpty { DEFAULT_WINDOW_OPTIONS.map { it.windowId } }
    return retainAvailableWindowIds(storedWindowIds, effectiveAvailable)
        .ifEmpty {
            listOfNotNull(
                effectiveAvailable.firstOrNull { it == defaultWindowId } ?: effectiveAvailable.firstOrNull(),
            )
        }
}

internal data class WidgetWindowOption(
    val windowId: String,
    @get:androidx.annotation.StringRes val labelResId: Int,
    val depleted: Boolean = false,
)

internal fun buildWidgetWindowOptions(windows: List<QuotaWindow>): List<WidgetWindowOption> =
    windows
        .filter { it.isWidgetDisplayable() }
        .map {
            WidgetWindowOption(
                windowId = it.windowId.value,
                labelResId = quotaWindowLabelRes(
                    it.windowId.value,
                    it.limitWindowSeconds,
                ),
                depleted = it.availability == QuotaWindowAvailability.Depleted,
            )
        }
        .distinctBy { it.windowId }

internal data class WidgetConfigurationScreenState(
    val accounts: List<ProviderAccount> = emptyList(),
    val selectedAccounts: List<WidgetAccountSelection> = emptyList(),
    val selectedWindowIds: List<String> = emptyList(),
    val defaultWindowId: String = FIVE_HOUR_WINDOW_ID,
    val currentAccountId: String? = null,
    val windowOptionsByAccount: Map<String, List<WidgetWindowOption>> = emptyMap(),
) {
    val windowOptions: List<WidgetWindowOption>
        get() {
            val union = selectedAccounts
                .flatMap { selection -> windowOptionsByAccount[selection.localAccountId].orEmpty() }
                .distinctBy { it.windowId }
            return union.ifEmpty { DEFAULT_WINDOW_OPTIONS }
        }

    val canSave: Boolean
        get() = selectedAccounts.isEmpty() || selectedWindowIds.isNotEmpty()
}

private val DEFAULT_WINDOW_OPTIONS = listOf(
    WidgetWindowOption(FIVE_HOUR_WINDOW_ID, R.string.settings_primary_window_five_hour),
    WidgetWindowOption(WEEKLY_WINDOW_ID, R.string.settings_primary_window_weekly),
)

internal data class WidgetConfigurationActions(
    val onSectionToggle: (WidgetConfigurationSection) -> Unit,
    val onAccountToggled: (ProviderAccount) -> Unit,
    val onWindowToggled: (String) -> Unit,
    val onCancel: () -> Unit,
    val onSave: () -> Unit,
)

@Composable
internal fun WidgetConfigurationRoute(
    appWidgetId: Int,
    loadState: suspend () -> WidgetConfigurationLoadResult,
    onCancel: () -> Unit,
    onSave: (List<WidgetAccountSelection>, List<String>, onFailure: () -> Unit) -> Unit,
) {
    var loadResult by remember(appWidgetId) { mutableStateOf<WidgetConfigurationLoadResult?>(null) }
    var reloadKey by remember(appWidgetId) { mutableStateOf(0) }
    var isSaving by remember(appWidgetId) { mutableStateOf(false) }
    var saveError by remember(appWidgetId) { mutableStateOf(false) }
    var expandedSection by remember(appWidgetId) {
        mutableStateOf<WidgetConfigurationSection?>(WidgetConfigurationSection.Account)
    }

    LaunchedEffect(appWidgetId, reloadKey) {
        loadResult = null
        loadResult = loadState()
    }

    when (val currentResult = loadResult) {
        null -> LoadingConfigurationScreen()
        WidgetConfigurationLoadResult.Error -> ErrorConfigurationScreen(
            isSaving = isSaving,
            saveError = saveError,
            onRetry = { saveError = false; reloadKey += 1 },
            onCancel = onCancel,
            onAddUnconfigured = {
                isSaving = true
                saveError = false
                onSave(emptyList(), emptyList()) { isSaving = false; saveError = true }
            },
        )
        is WidgetConfigurationLoadResult.Loaded -> {
            val currentState = currentResult.state
            WidgetConfigurationScreen(
                state = currentState,
                expandedSection = expandedSection,
                isSaving = isSaving,
                saveError = saveError,
                actions = WidgetConfigurationActions(
                    onSectionToggle = { s -> expandedSection = if (expandedSection == s) null else s },
                    onAccountToggled = { acc ->
                        saveError = false
                        loadResult = WidgetConfigurationLoadResult.Loaded(currentState.withAccountToggled(acc))
                    },
                    onWindowToggled = { id ->
                        saveError = false
                        loadResult = WidgetConfigurationLoadResult.Loaded(currentState.withWindowToggled(id))
                    },
                    onCancel = onCancel,
                    onSave = {
                        isSaving = true
                        saveError = false
                        onSave(currentState.selectedAccounts, currentState.selectedWindowIds) {
                            isSaving = false
                            saveError = true
                        }
                    },
                ),
            )
        }
    }
}

private fun WidgetConfigurationScreenState.withAccountToggled(
    account: ProviderAccount,
): WidgetConfigurationScreenState {
    val selection = WidgetAccountSelection(
        providerId = account.providerId.value,
        localAccountId = account.localAccountId.value,
    )
    val nextAccounts = toggleAccountSelection(selectedAccounts, selection)
    val unionOptions = nextAccounts
        .flatMap { windowOptionsByAccount[it.localAccountId].orEmpty() }
        .distinctBy { it.windowId }
    val nextSelection = if (nextAccounts.isEmpty()) {
        emptyList()
    } else {
        resolveInitialWindowSelection(
            storedWindowIds = selectedWindowIds,
            availableWindowIds = unionOptions.map { it.windowId },
            defaultWindowId = defaultWindowId,
        )
    }
    return copy(
        selectedAccounts = nextAccounts,
        selectedWindowIds = nextSelection,
    )
}

private fun WidgetConfigurationScreenState.withWindowToggled(
    windowId: String,
): WidgetConfigurationScreenState =
    copy(
        selectedWindowIds = toggleWindowSelection(
            current = selectedWindowIds,
            windowId = windowId,
            available = windowOptions.map { it.windowId },
        ),
    )

@Composable
private fun LoadingConfigurationScreen() {
    WidgetConfigurationDialogContainer {
        Column(
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator()
            Text(text = stringResource(R.string.widget_config_loading))
        }
    }
}

@Composable
private fun ErrorConfigurationScreen(
    isSaving: Boolean,
    saveError: Boolean,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onAddUnconfigured: () -> Unit,
) {
    WidgetConfigurationDialogContainer {
        Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md)) {
            Text(
                text = stringResource(R.string.widget_config_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    if (saveError) R.string.widget_config_save_error else R.string.widget_config_load_error,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onCancel, enabled = !isSaving, shape = QuotaMeterShapes.md) {
                    Text(text = stringResource(R.string.widget_config_cancel))
                }
                TextButton(onClick = onRetry, enabled = !isSaving, shape = QuotaMeterShapes.md) {
                    Text(text = stringResource(R.string.widget_config_retry))
                }
                Button(onClick = onAddUnconfigured, enabled = !isSaving, shape = QuotaMeterShapes.md) {
                    Text(text = stringResource(R.string.widget_config_add_anyway))
                }
            }
        }
    }
}

@Composable
private fun WidgetConfigurationScreen(
    state: WidgetConfigurationScreenState,
    expandedSection: WidgetConfigurationSection?,
    isSaving: Boolean,
    saveError: Boolean,
    actions: WidgetConfigurationActions,
) {
    WidgetConfigurationDialogContainer {
        Column(
            modifier = Modifier
                .heightIn(max = WIDGET_CONFIG_DIALOG_MAX_HEIGHT)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
        ) {
            WidgetConfigHeader(saveError = saveError)
            AccountSelectionSection(
                state = state,
                expanded = expandedSection == WidgetConfigurationSection.Account,
                onToggle = { actions.onSectionToggle(WidgetConfigurationSection.Account) },
                onAccountToggled = actions.onAccountToggled,
            )
            if (state.selectedAccounts.isNotEmpty()) {
                DisplayFieldsSection(
                    state = state,
                    expanded = expandedSection == WidgetConfigurationSection.DisplayFields,
                    onToggle = { actions.onSectionToggle(WidgetConfigurationSection.DisplayFields) },
                    onWindowToggled = actions.onWindowToggled,
                )
            }
            WidgetConfigFooterButtons(
                isSaving = isSaving,
                canSave = state.canSave,
                onCancel = actions.onCancel,
                onSave = actions.onSave,
            )
        }
    }
}

@Composable
private fun WidgetConfigHeader(saveError: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs)) {
        Text(
            text = stringResource(R.string.widget_config_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.widget_config_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (saveError) {
        Text(
            text = stringResource(R.string.widget_config_save_error),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun AccountSelectionSection(
    state: WidgetConfigurationScreenState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAccountToggled: (ProviderAccount) -> Unit,
) {
    WidgetConfigurationExpandableOption(
        title = stringResource(R.string.widget_config_account_section),
        summary = state.selectedAccountLabel(),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        if (state.accounts.isEmpty()) {
            Text(
                text = stringResource(R.string.widget_config_no_accounts),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs)) {
                state.accounts.forEach { account ->
                    val selection = WidgetAccountSelection(
                        providerId = account.providerId.value,
                        localAccountId = account.localAccountId.value,
                    )
                    val checked = state.selectedAccounts.contains(selection)
                    val enabled = checked || state.selectedAccounts.size < WIDGET_MAX_ACCOUNTS
                    AccountOptionRow(
                        account = account,
                        selected = checked,
                        enabled = enabled,
                        current = account.localAccountId.value == state.currentAccountId,
                        onClick = { onAccountToggled(account) },
                    )
                }
                Text(
                    text = stringResource(R.string.widget_config_accounts_limit, WIDGET_MAX_ACCOUNTS),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DisplayFieldsSection(
    state: WidgetConfigurationScreenState,
    expanded: Boolean,
    onToggle: () -> Unit,
    onWindowToggled: (String) -> Unit,
) {
    WidgetConfigurationExpandableOption(
        title = stringResource(R.string.widget_config_fields_section),
        summary = state.fieldsSummary(),
        expanded = expanded,
        onToggle = onToggle,
    ) {
        state.windowOptions.forEach { option ->
            val checked = state.selectedWindowIds.contains(option.windowId)
            val enabled = checked || state.selectedWindowIds.size < WIDGET_MAX_FIELDS
            FieldOptionRow(
                label = if (option.depleted) {
                    "${stringResource(option.labelResId)} · ${stringResource(R.string.home_quota_status_exhausted)}"
                } else {
                    stringResource(option.labelResId)
                },
                checked = checked,
                enabled = enabled,
                onClick = { onWindowToggled(option.windowId) },
            )
        }
        Text(
            text = stringResource(R.string.widget_config_fields_limit, WIDGET_MAX_FIELDS),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WidgetConfigFooterButtons(
    isSaving: Boolean,
    canSave: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onCancel, enabled = !isSaving, shape = QuotaMeterShapes.md) {
            Text(text = stringResource(R.string.widget_config_cancel))
        }
        Button(
            onClick = onSave,
            enabled = !isSaving && canSave,
            shape = QuotaMeterShapes.md,
        ) {
            Text(
                text = stringResource(
                    if (isSaving) R.string.widget_config_saving else R.string.widget_config_save,
                ),
            )
        }
    }
}

@Composable
private fun WidgetConfigurationDialogContainer(content: @Composable () -> Unit) {
    Surface(color = androidx.compose.ui.graphics.Color.Transparent) {
        Box(
            modifier = Modifier
                .widthIn(min = WIDGET_CONFIG_DIALOG_MIN_WIDTH, max = WIDGET_CONFIG_DIALOG_MAX_WIDTH)
                .padding(WIDGET_CONFIG_DIALOG_OUTER_PADDING),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = QuotaMeterShapes.xl,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                shadowElevation = 16.dp,
            ) {
                Box(modifier = Modifier.padding(QuotaMeterSpacing.lg)) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun WidgetConfigurationExpandableOption(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.lg,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(QuotaMeterSpacing.md),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle),
                horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = if (expanded) "⌃" else "⌄",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (expanded) {
                Column(content = content)
            }
        }
    }
}

@Composable
private fun WidgetConfigurationScreenState.selectedAccountLabel(): String {
    val labels = selectedAccounts.mapNotNull { sel ->
        accounts.firstOrNull {
            it.providerId.value == sel.providerId && it.localAccountId.value == sel.localAccountId
        }?.displayName
    }
    return when {
        labels.isEmpty() -> stringResource(R.string.widget_config_account_none)
        labels.size == 1 -> labels.single()
        else -> stringResource(R.string.widget_config_accounts_selected_count, labels.size)
    }
}

@Composable
private fun WidgetConfigurationScreenState.fieldsSummary(): String {
    val labels = selectedWindowIds.mapNotNull { id ->
        windowOptions.firstOrNull { it.windowId == id }?.let { stringResource(it.labelResId) }
    }
    return if (labels.isEmpty()) {
        stringResource(R.string.widget_config_account_none)
    } else {
        labels.joinToString(separator = " · ")
    }
}

@Composable
private fun AccountOptionRow(
    account: ProviderAccount,
    selected: Boolean,
    enabled: Boolean,
    current: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = selected,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, enabled = enabled, onCheckedChange = { onClick() })
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = account.displayName,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            Text(
                text = if (current) {
                    stringResource(R.string.widget_config_account_current)
                } else {
                    account.providerId.value
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FieldOptionRow(label: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, enabled = enabled, onCheckedChange = { onClick() })
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val WIDGET_CONFIG_DIALOG_MIN_WIDTH = 300.dp
private val WIDGET_CONFIG_DIALOG_MAX_WIDTH = 420.dp
private val WIDGET_CONFIG_DIALOG_MAX_HEIGHT = 560.dp
private val WIDGET_CONFIG_DIALOG_OUTER_PADDING = 12.dp
private const val FIVE_HOUR_WINDOW_ID = "five_hour"
private const val WEEKLY_WINDOW_ID = "weekly"
