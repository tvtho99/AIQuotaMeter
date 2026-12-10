package com.kmnexus.quotameter.ui.settings

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.app.NotificationWindowChoicesLoader
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.i18n.AppLocaleController
import com.kmnexus.quotameter.domain.account.AccountListUseCase
import com.kmnexus.quotameter.domain.account.NoopAccountListUseCase
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.currency.CurrencyPreferenceStore
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceStore
import com.kmnexus.quotameter.domain.theme.AppearancePreferenceStore
import com.kmnexus.quotameter.domain.theme.ThemeMode
import com.kmnexus.quotameter.domain.settings.NoopQuotaHistoryClearUseCase
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearUseCase
import com.kmnexus.quotameter.domain.settings.RetentionPreferenceStore
import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.NoopAppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.NoopAppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.NoopUpdatePreferenceStore
import com.kmnexus.quotameter.domain.update.UpdatePreferenceStore
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTypography
import kotlinx.coroutines.launch

@Composable
fun SettingsRoute(
    modifier: Modifier = Modifier,
    accountListUseCase: AccountListUseCase = NoopAccountListUseCase,
    retentionPreferenceStore: RetentionPreferenceStore = InMemoryRetentionPreferenceStore(),
    notificationPreferenceStore: NotificationPreferenceStore = InMemoryNotificationPreferenceStore(),
    backgroundRefreshStatusReader: SettingsBackgroundRefreshStatusReader = InMemoryBackgroundRefreshStatusReader(),
    diagnosticsReader: SettingsDiagnosticsReader = DefaultSettingsDiagnosticsReader,
    quotaHistoryClearUseCase: QuotaHistoryClearUseCase = NoopQuotaHistoryClearUseCase,
    appUpdateChecker: AppUpdateCheckUseCase = NoopAppUpdateCheckUseCase,
    appUpdateDownloader: AppUpdateDownloadUseCase = NoopAppUpdateDownloadUseCase,
    backgroundRefreshScheduler: BackgroundRefreshScheduler = NoopBackgroundRefreshScheduler,
    notificationWindowChoicesLoader: NotificationWindowChoicesLoader =
        NotificationWindowChoicesLoader { _, _ -> emptyList() },
    currencyPreferenceStore: CurrencyPreferenceStore = NoopCurrencyPreferenceStore,
    appearancePreferenceStore: AppearancePreferenceStore = NoopAppearancePreferenceStore,
    updatePreferenceStore: UpdatePreferenceStore = NoopUpdatePreferenceStore,
    updateCheckScheduler: UpdateCheckScheduler = NoopUpdateCheckScheduler,
    openUpdateDialogOnLaunch: Boolean = false,
    viewModel: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(
            accountListUseCase = accountListUseCase,
            retentionPreferenceStore = retentionPreferenceStore,
            notificationPreferenceStore = notificationPreferenceStore,
            backgroundRefreshStatusReader = backgroundRefreshStatusReader,
            diagnosticsReader = diagnosticsReader,
            quotaHistoryClearUseCase = quotaHistoryClearUseCase,
            appUpdateChecker = appUpdateChecker,
            appUpdateDownloader = appUpdateDownloader,
            backgroundRefreshScheduler = backgroundRefreshScheduler,
            notificationWindowChoicesLoader = notificationWindowChoicesLoader,
            currencyPreferenceStore = currencyPreferenceStore,
            appearancePreferenceStore = appearancePreferenceStore,
            updatePreferenceStore = updatePreferenceStore,
            updateCheckScheduler = updateCheckScheduler,
        ),
    ),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val clipboardManager = context.getSystemService(ClipboardManager::class.java)
    val coroutineScope = rememberCoroutineScope()
    val diagnosticsClipboardLabel = stringResource(R.string.settings_diagnostics_clipboard_label)
    var pendingPermissionTargetName by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingPermissionTarget = pendingPermissionTargetName?.let { name ->
        SettingsNotificationPermissionTarget.entries.firstOrNull { it.name == name }
    }
    var batteryOptimizationIgnored by remember { mutableStateOf(context.isIgnoringBatteryOptimizations()) }
    // System dialog always returns RESULT_CANCELED; re-read PowerManager on return.
    val batteryOptimizationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        batteryOptimizationIgnored = context.isIgnoringBatteryOptimizations()
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        when (pendingPermissionTarget) {
            SettingsNotificationPermissionTarget.StatusNotification -> {
                if (granted) {
                    viewModel.setStatusNotificationEnabled(true)
                }
            }
            SettingsNotificationPermissionTarget.AccountErrors -> {
                if (granted) {
                    viewModel.setAccountErrorsEnabled(true)
                }
            }
            null -> Unit
        }
        pendingPermissionTargetName = null
    }
    LaunchedEffect(viewModel) {
        viewModel.loadSettings()
    }
    var updateDialogConsumed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openUpdateDialogOnLaunch) {
        if (openUpdateDialogOnLaunch && !updateDialogConsumed) {
            updateDialogConsumed = true
            viewModel.showAvailableUpdateDialog()
        }
    }
    fun requestPermissionOrEnable(target: SettingsNotificationPermissionTarget, requestedEnabled: Boolean) {
        if (
            SettingsNotificationPermissionGate.shouldRequestPermission(
                sdkInt = Build.VERSION.SDK_INT,
                notificationPermissionGranted = context.hasNotificationPermission(),
                requestedEnabled = requestedEnabled,
            )
        ) {
            pendingPermissionTargetName = target.name
        } else {
            when (target) {
                SettingsNotificationPermissionTarget.StatusNotification ->
                    viewModel.setStatusNotificationEnabled(requestedEnabled)
                SettingsNotificationPermissionTarget.AccountErrors ->
                    viewModel.setAccountErrorsEnabled(requestedEnabled)
            }
        }
    }
    SettingsScreen(
        uiState = uiState,
        modifier = modifier,
        onChoiceDialogRequested = viewModel::requestChoiceDialog,
        onChoiceDialogDismiss = viewModel::dismissChoiceDialog,
        onPersistentNotificationAccountSelected = viewModel::updatePersistentNotificationAccount,
        onPersistentNotificationWindowSelected = viewModel::updatePersistentNotificationWindow,
        onStatusNotificationChanged = { enabled ->
            requestPermissionOrEnable(SettingsNotificationPermissionTarget.StatusNotification, enabled)
        },
        onAccountErrorsChanged = { enabled ->
            requestPermissionOrEnable(SettingsNotificationPermissionTarget.AccountErrors, enabled)
        },
        onCautionThresholdChanged = { caution ->
            viewModel.updateAlertThresholds(caution, uiState.alerts.thresholds.warning)
        },
        onWarningThresholdChanged = { warning ->
            viewModel.updateAlertThresholds(uiState.alerts.thresholds.caution, warning)
        },
        onBalanceCautionChanged = { caution ->
            viewModel.updateBalanceThresholds(caution, uiState.alerts.balanceWarning)
        },
        onBalanceWarningChanged = { warning ->
            viewModel.updateBalanceThresholds(uiState.alerts.balanceCaution, warning)
        },
        onBackgroundRefreshChanged = viewModel::setBackgroundRefreshEnabled,
        onRefreshIntervalSelected = viewModel::updateRefreshInterval,
        onCurrencyTargetSelected = viewModel::updateCurrencyTarget,
        onThemeModeSelected = viewModel::updateThemeMode,
        onLanguageSelected = { language ->
            viewModel.updateLanguage(language) {
                AppLocaleController.applyLanguage(context, language.preference)
            }
        },
        onRetentionSelected = viewModel::updateRetention,
        onClearCurrentHistoryClick = viewModel::requestClearCurrentHistory,
        onClearAllHistoryClick = viewModel::requestClearAllHistory,
        onDataActionConfirm = viewModel::confirmDataAction,
        onDataActionDismiss = viewModel::cancelDataAction,
        onDiagnosticsToggle = viewModel::toggleDiagnosticsExpanded,
        onDiagnosticsCopyClick = {
            coroutineScope.launch {
                suspendRunCatching { viewModel.copyDiagnostics() }.onSuccess { copyModel ->
                    clipboardManager?.setPrimaryClip(
                        ClipData.newPlainText(diagnosticsClipboardLabel, copyModel.text),
                    )
                }
            }
        },
        onDiagnosticsRecheckClick = viewModel::requestDiagnosticsRecheck,
        onAboutRepositoryClick = {
            runCatching { context.startActivity(SettingsRepositoryLinkTarget.openIntent()) }
        },
        onAppUpdateCheckClick = viewModel::checkForUpdates,
        onAppUpdateDismiss = viewModel::dismissPendingUpdate,
        onAppUpdateDownloadClick = viewModel::downloadPendingUpdate,
        onAppUpdateAvailableClick = viewModel::showAvailableUpdateDialog,
        onAppUpdateAutoCheckChanged = viewModel::setAutoCheckUpdates,
        onAppUpdateNotifyChanged = viewModel::setNotifyOnUpdate,
        showBatteryOptimizationHint = SettingsBatteryOptimizationGate.shouldOfferExemption(
            batteryOptimizationIgnored = batteryOptimizationIgnored,
            backgroundRefreshEnabled = uiState.refresh.backgroundRefreshEnabled,
        ),
        onBatteryOptimizationClick = {
            runCatching {
                batteryOptimizationLauncher.launch(
                    SettingsBatteryOptimizationTarget.requestExemptionIntent(context.packageName),
                )
            }
        },
    )
    pendingPermissionTarget?.let {
        NotificationPermissionRationaleDialog(
            onConfirm = {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onDismiss = {
                pendingPermissionTargetName = null
            },
        )
    }
}

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    modifier: Modifier = Modifier,
    onChoiceDialogRequested: (SettingsChoiceDialog) -> Unit = {},
    onChoiceDialogDismiss: () -> Unit = {},
    onPersistentNotificationAccountSelected: (SettingsNotificationAccountSelection) -> Unit = {},
    onPersistentNotificationWindowSelected: (QuotaWindowId) -> Unit = {},
    onStatusNotificationChanged: (Boolean) -> Unit = {},
    onAccountErrorsChanged: (Boolean) -> Unit = {},
    onCautionThresholdChanged: (Int) -> Unit = {},
    onWarningThresholdChanged: (Int) -> Unit = {},
    onBalanceCautionChanged: (Double) -> Unit = {},
    onBalanceWarningChanged: (Double) -> Unit = {},
    onBackgroundRefreshChanged: (Boolean) -> Unit = {},
    onRefreshIntervalSelected: (SettingsRefreshInterval) -> Unit = {},
    onCurrencyTargetSelected: (String) -> Unit = {},
    onThemeModeSelected: (ThemeMode) -> Unit = {},
    onLanguageSelected: (SettingsLanguageOption) -> Unit = {},
    onRetentionSelected: (SettingsRetentionOption) -> Unit = {},
    onClearCurrentHistoryClick: () -> Unit = {},
    onClearAllHistoryClick: () -> Unit = {},
    onDataActionConfirm: () -> Unit = {},
    onDataActionDismiss: () -> Unit = {},
    onDiagnosticsToggle: () -> Unit = {},
    onDiagnosticsCopyClick: () -> Unit = {},
    onDiagnosticsRecheckClick: () -> Unit = {},
    onAboutRepositoryClick: () -> Unit = {},
    onAppUpdateCheckClick: () -> Unit = {},
    onAppUpdateDismiss: () -> Unit = {},
    onAppUpdateDownloadClick: () -> Unit = {},
    onAppUpdateAvailableClick: () -> Unit = {},
    onAppUpdateAutoCheckChanged: (Boolean) -> Unit = {},
    onAppUpdateNotifyChanged: (Boolean) -> Unit = {},
    showBatteryOptimizationHint: Boolean = false,
    onBatteryOptimizationClick: () -> Unit = {},
) {
    val actions = SettingsScreenActions(
        onChoiceDialogRequested = onChoiceDialogRequested,
        onChoiceDialogDismiss = onChoiceDialogDismiss,
        onPersistentNotificationAccountSelected = onPersistentNotificationAccountSelected,
        onPersistentNotificationWindowSelected = onPersistentNotificationWindowSelected,
        onStatusNotificationChanged = onStatusNotificationChanged,
        onAccountErrorsChanged = onAccountErrorsChanged,
        onCautionThresholdChanged = onCautionThresholdChanged,
        onWarningThresholdChanged = onWarningThresholdChanged,
        onBalanceCautionChanged = onBalanceCautionChanged,
        onBalanceWarningChanged = onBalanceWarningChanged,
        onBackgroundRefreshChanged = onBackgroundRefreshChanged,
        onRefreshIntervalSelected = onRefreshIntervalSelected,
        onCurrencyTargetSelected = onCurrencyTargetSelected,
        onThemeModeSelected = onThemeModeSelected,
        onLanguageSelected = onLanguageSelected,
        onRetentionSelected = onRetentionSelected,
        onClearCurrentHistoryClick = onClearCurrentHistoryClick,
        onClearAllHistoryClick = onClearAllHistoryClick,
        onDataActionConfirm = onDataActionConfirm,
        onDataActionDismiss = onDataActionDismiss,
        onDiagnosticsToggle = onDiagnosticsToggle,
        onDiagnosticsCopyClick = onDiagnosticsCopyClick,
        onDiagnosticsRecheckClick = onDiagnosticsRecheckClick,
        onAboutRepositoryClick = onAboutRepositoryClick,
        onAppUpdateCheckClick = onAppUpdateCheckClick,
        onAppUpdateDismiss = onAppUpdateDismiss,
        onAppUpdateDownloadClick = onAppUpdateDownloadClick,
        onAppUpdateAvailableClick = onAppUpdateAvailableClick,
        onAppUpdateAutoCheckChanged = onAppUpdateAutoCheckChanged,
        onAppUpdateNotifyChanged = onAppUpdateNotifyChanged,
        showBatteryOptimizationHint = showBatteryOptimizationHint,
        onBatteryOptimizationClick = onBatteryOptimizationClick,
    )
    SettingsCardsColumn(uiState = uiState, modifier = modifier, actions = actions)
    SettingsDialogs(uiState = uiState, actions = actions)
}

private data class SettingsScreenActions(
    val onChoiceDialogRequested: (SettingsChoiceDialog) -> Unit = {},
    val onChoiceDialogDismiss: () -> Unit = {},
    val onPersistentNotificationAccountSelected: (SettingsNotificationAccountSelection) -> Unit = {},
    val onPersistentNotificationWindowSelected: (QuotaWindowId) -> Unit = {},
    val onStatusNotificationChanged: (Boolean) -> Unit = {},
    val onAccountErrorsChanged: (Boolean) -> Unit = {},
    val onCautionThresholdChanged: (Int) -> Unit = {},
    val onWarningThresholdChanged: (Int) -> Unit = {},
    val onBalanceCautionChanged: (Double) -> Unit = {},
    val onBalanceWarningChanged: (Double) -> Unit = {},
    val onBackgroundRefreshChanged: (Boolean) -> Unit = {},
    val onRefreshIntervalSelected: (SettingsRefreshInterval) -> Unit = {},
    val onCurrencyTargetSelected: (String) -> Unit = {},
    val onThemeModeSelected: (ThemeMode) -> Unit = {},
    val onLanguageSelected: (SettingsLanguageOption) -> Unit = {},
    val onRetentionSelected: (SettingsRetentionOption) -> Unit = {},
    val onClearCurrentHistoryClick: () -> Unit = {},
    val onClearAllHistoryClick: () -> Unit = {},
    val onDataActionConfirm: () -> Unit = {},
    val onDataActionDismiss: () -> Unit = {},
    val onDiagnosticsToggle: () -> Unit = {},
    val onDiagnosticsCopyClick: () -> Unit = {},
    val onDiagnosticsRecheckClick: () -> Unit = {},
    val onAboutRepositoryClick: () -> Unit = {},
    val onAppUpdateCheckClick: () -> Unit = {},
    val onAppUpdateDismiss: () -> Unit = {},
    val onAppUpdateDownloadClick: () -> Unit = {},
    val onAppUpdateAvailableClick: () -> Unit = {},
    val onAppUpdateAutoCheckChanged: (Boolean) -> Unit = {},
    val onAppUpdateNotifyChanged: (Boolean) -> Unit = {},
    val showBatteryOptimizationHint: Boolean = false,
    val onBatteryOptimizationClick: () -> Unit = {},
)

@Composable
private fun SettingsCardsColumn(
    uiState: SettingsUiState,
    modifier: Modifier,
    actions: SettingsScreenActions,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.lg),
    ) {
        SettingsHeader()
        SettingsPrimaryCards(uiState = uiState, actions = actions)
        SettingsSecondaryCards(uiState = uiState, actions = actions)
        Spacer(modifier = Modifier.height(QuotaMeterSpacing.bottomNavigationClearance))
    }
}

@Composable
private fun SettingsPrimaryCards(
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
) {
    SettingsSectionLabel(R.string.settings_group_appearance)
    AppearanceCard(
        appearance = uiState.appearance,
        onThemeModeSelected = actions.onThemeModeSelected,
        onLanguageClick = { actions.onChoiceDialogRequested(SettingsChoiceDialog.Language) },
    )
    SettingsSectionLabel(R.string.settings_group_persistent_notification)
    PersistentNotificationCard(
        persistentNotification = uiState.persistentNotification,
        onEnabledChanged = actions.onStatusNotificationChanged,
        onAccountClick = { actions.onChoiceDialogRequested(SettingsChoiceDialog.NotificationAccount) },
        onWindowClick = { actions.onChoiceDialogRequested(SettingsChoiceDialog.NotificationWindow) },
    )
    SettingsSectionLabel(R.string.settings_group_alerts)
    AlertsCard(
        alerts = uiState.alerts,
        targetCurrency = uiState.currency.targetCurrency,
        onAccountErrorsChanged = actions.onAccountErrorsChanged,
        onCautionThresholdChanged = actions.onCautionThresholdChanged,
        onWarningThresholdChanged = actions.onWarningThresholdChanged,
        onBalanceCautionChanged = actions.onBalanceCautionChanged,
        onBalanceWarningChanged = actions.onBalanceWarningChanged,
        onCurrencyTargetClick = { actions.onChoiceDialogRequested(SettingsChoiceDialog.CurrencyTarget) },
    )
    SettingsSectionLabel(R.string.settings_group_refresh)
    RefreshCard(
        refresh = uiState.refresh,
        onBackgroundRefreshChanged = actions.onBackgroundRefreshChanged,
        onIntervalClick = { actions.onChoiceDialogRequested(SettingsChoiceDialog.RefreshInterval) },
        showBatteryOptimizationHint = actions.showBatteryOptimizationHint,
        onBatteryOptimizationClick = actions.onBatteryOptimizationClick,
    )
}

@Composable
private fun SettingsSecondaryCards(
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
) {
    SettingsSectionLabel(R.string.settings_group_data)
    DataCard(
        data = uiState.data,
        onRetentionClick = { actions.onChoiceDialogRequested(SettingsChoiceDialog.Retention) },
        onClearCurrentHistoryClick = actions.onClearCurrentHistoryClick,
        onClearAllHistoryClick = actions.onClearAllHistoryClick,
    )
    SettingsSectionLabel(R.string.settings_group_diagnostics)
    DiagnosticsCard(
        diagnostics = uiState.diagnostics,
        onDiagnosticsToggle = actions.onDiagnosticsToggle,
        onDiagnosticsCopyClick = actions.onDiagnosticsCopyClick,
        onDiagnosticsRecheckClick = actions.onDiagnosticsRecheckClick,
    )
    SettingsSectionLabel(R.string.settings_group_about)
    AboutCard(uiState.about, actions.onAboutRepositoryClick)
    AppUpdateCard(
        update = uiState.update,
        onCheckClick = actions.onAppUpdateCheckClick,
        onAvailableUpdateClick = actions.onAppUpdateAvailableClick,
        onAutoCheckChanged = actions.onAppUpdateAutoCheckChanged,
        onNotifyOnUpdateChanged = actions.onAppUpdateNotifyChanged,
    )
}

@Composable
private fun SettingsDialogs(
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
) {
    uiState.data.pendingAction?.let { action ->
        ConfirmDataActionDialog(action, actions.onDataActionConfirm, actions.onDataActionDismiss)
    }
    uiState.pendingChoiceDialog?.let { dialog ->
        SettingsChoiceDialogContent(
            dialog = dialog,
            uiState = uiState,
            actions = actions,
        )
    }
    uiState.update.pendingUpdate?.let { update ->
        AppUpdateAvailableDialog(
            versionName = update.versionName,
            releaseNotes = update.releaseNotes,
            onDownloadClick = actions.onAppUpdateDownloadClick,
            onDismiss = actions.onAppUpdateDismiss,
        )
    }
}

@Composable
private fun SettingsHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm)) {
        Text(
            text = stringResource(R.string.settings_title),
            style = QuotaMeterTypography.current.display,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.settings_description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun SwitchRow(
    @StringRes titleResId: Int,
    @StringRes descriptionResId: Int?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SettingsItemText(titleResId, descriptionResId, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
internal fun DestructiveActionRow(@StringRes titleResId: Int, @StringRes descriptionResId: Int, onClick: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SettingsItemText(titleResId, descriptionResId, modifier = Modifier.weight(1f))
        TextButton(onClick = onClick, shape = QuotaMeterShapes.md) {
            Text(text = stringResource(R.string.settings_data_clear_action), color = QuotaMeterTheme.colors.danger)
        }
    }
}

@Composable
internal fun SettingsItemText(@StringRes titleResId: Int, @StringRes descriptionResId: Int?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.xs)) {
        Text(text = stringResource(titleResId), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (descriptionResId != null) {
            Text(text = stringResource(descriptionResId), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun OptionColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        content = content,
    )
}

@Composable
internal fun OptionButton(@StringRes labelResId: Int, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = QuotaMeterShapes.md) {
            Text(text = stringResource(labelResId))
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = QuotaMeterShapes.md) {
            Text(text = stringResource(labelResId))
        }
    }
}

@Composable
internal fun OptionTextButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = QuotaMeterShapes.md) {
            Text(text = label)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = QuotaMeterShapes.md) {
            Text(text = label)
        }
    }
}

@Composable
private fun ConfirmDataActionDialog(
    action: SettingsPendingDataAction,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(action.titleResId)) },
        text = { Text(text = stringResource(action.messageResId)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = stringResource(R.string.settings_data_confirm_clear), color = QuotaMeterTheme.colors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.account_cancel))
            }
        },
    )
}

@Composable
private fun AppUpdateAvailableDialog(
    versionName: String,
    releaseNotes: String?,
    onDownloadClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.settings_update_dialog_title)) },
        text = {
            Column {
                Text(text = stringResource(R.string.settings_update_dialog_message, versionName))
                if (!releaseNotes.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(QuotaMeterSpacing.sm))
                    Text(
                        text = releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDownloadClick) {
                Text(text = stringResource(R.string.settings_update_dialog_download))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.settings_update_dialog_cancel))
            }
        },
    )
}

@Composable
private fun SettingsChoiceDialogContent(
    dialog: SettingsChoiceDialog,
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
) {
    AlertDialog(
        onDismissRequest = actions.onChoiceDialogDismiss,
        title = { Text(text = stringResource(choiceDialogTitleResId(dialog))) },
        text = {
            OptionColumn(modifier = Modifier.verticalScroll(rememberScrollState())) {
                SettingsChoiceDialogOptions(
                    dialog = dialog,
                    uiState = uiState,
                    actions = actions,
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = actions.onChoiceDialogDismiss) {
                Text(text = stringResource(R.string.account_cancel))
            }
        },
    )
}

@StringRes
private fun choiceDialogTitleResId(dialog: SettingsChoiceDialog): Int =
    when (dialog) {
        SettingsChoiceDialog.NotificationAccount -> R.string.settings_notification_account_title
        SettingsChoiceDialog.NotificationWindow -> R.string.settings_notification_display_quota_title
        SettingsChoiceDialog.Retention -> R.string.settings_retention_title
        SettingsChoiceDialog.RefreshInterval -> R.string.settings_refresh_interval_title
        SettingsChoiceDialog.CurrencyTarget -> R.string.settings_currency_target_title
        SettingsChoiceDialog.Language -> R.string.settings_language_title
    }

@Composable
private fun SettingsChoiceDialogOptions(
    dialog: SettingsChoiceDialog,
    uiState: SettingsUiState,
    actions: SettingsScreenActions,
) {
    when (dialog) {
        SettingsChoiceDialog.NotificationAccount ->
            uiState.persistentNotification.accountChoices.forEach { choice ->
                OptionTextButton(
                    label = choice.selection.displayName,
                    selected = uiState.persistentNotification.accountSelection == choice.selection,
                ) {
                    actions.onPersistentNotificationAccountSelected(choice.selection)
                }
            }
        SettingsChoiceDialog.NotificationWindow ->
            uiState.persistentNotification.windowChoices.forEach { choice ->
                OptionButton(
                    choice.labelResId,
                    uiState.persistentNotification.selectedWindowId == choice.windowId,
                ) {
                    actions.onPersistentNotificationWindowSelected(choice.windowId)
                }
            }
        SettingsChoiceDialog.Retention -> SettingsRetentionOption.entries.forEach { option ->
            OptionButton(option.labelResId, uiState.data.retention == option) {
                actions.onRetentionSelected(option)
            }
        }
        SettingsChoiceDialog.RefreshInterval -> SettingsRefreshInterval.entries.forEach { option ->
            OptionButton(option.labelResId, uiState.refresh.interval == option) {
                actions.onRefreshIntervalSelected(option)
            }
        }
        SettingsChoiceDialog.CurrencyTarget -> uiState.currency.supportedCurrencies.forEach { code ->
            OptionTextButton(
                label = code,
                selected = uiState.currency.targetCurrency == code,
            ) {
                actions.onCurrencyTargetSelected(code)
            }
        }
        SettingsChoiceDialog.Language -> SettingsLanguageOption.entries.forEach { option ->
            OptionButton(option.labelResId, uiState.appearance.language == option) {
                actions.onLanguageSelected(option)
            }
        }
    }
}

@Composable
private fun SettingsSectionLabel(@StringRes resId: Int) {
    Text(text = stringResource(resId), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NotificationPermissionRationaleDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.settings_notification_permission_title)) },
        text = { Text(text = stringResource(R.string.settings_notification_permission_description)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = stringResource(R.string.settings_notification_permission_allow))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.account_cancel))
            }
        },
    )
}

@Composable
internal fun SettingsSurfaceCard(content: @Composable () -> Unit) {
    Card(
        shape = QuotaMeterShapes.xl,
        colors = CardDefaults.cardColors(containerColor = QuotaMeterTheme.colors.surface),
        border = BorderStroke(1.dp, QuotaMeterTheme.colors.border),
    ) {
        Box(modifier = Modifier.fillMaxWidth().padding(QuotaMeterSpacing.lg)) {
            content()
        }
    }
}

private enum class SettingsNotificationPermissionTarget {
    StatusNotification,
    AccountErrors,
}

private fun Context.hasNotificationPermission(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

private fun Context.isIgnoringBatteryOptimizations(): Boolean? =
    (getSystemService(Context.POWER_SERVICE) as? PowerManager)
        ?.isIgnoringBatteryOptimizations(packageName)
