package com.kmnexus.quotameter.ui.settings

import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.update.ApkStatus
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing

@Composable
internal fun UpdatePrompt(model: SettingsViewModel, fromNotification: Boolean) {
    var notificationConsumed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(model, fromNotification) {
        if (!fromNotification) {
            model.checkAtLaunch()
        } else if (!notificationConsumed) {
            notificationConsumed = true
            model.showAvailableUpdateDialog()
        }
    }
    val state by model.uiState.collectAsState()
    val update = state.update
    val info = update.pendingUpdate ?: return
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var installFailed by rememberSaveable(info.apkDownloadUrl) { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) {
            model.downloadPendingUpdate()
        } else {
            installFailed = true
        }
    }
    LaunchedEffect(info) {
        if (update.apk == null) model.inspectPendingUpdate()
    }
    LaunchedEffect(update.installRequested, lifecycle) {
        val ready = update.apk as? ApkStatus.Ready ?: return@LaunchedEffect
        if (!update.installRequested) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            installFailed = runCatching {
                if (context.packageManager.canRequestPackageInstalls()) {
                    val installIntent = Intent(Intent.ACTION_VIEW)
                        .setDataAndType(ready.contentUri.toUri(), "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is android.app.Activity) {
                        installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(installIntent)
                } else {
                    permission.launch(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()),
                    )
                }
            }.isFailure
            model.consumeInstallRequest()
        }
    }
    UpdateDialog(
        update = update,
        installFailed = installFailed,
        onDismiss = model::dismissPendingUpdate,
        onConfirm = {
            installFailed = false
            model.downloadPendingUpdate()
        },
    )
}

@Composable
private fun UpdateDialog(
    update: SettingsUpdateUi,
    installFailed: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val info = update.pendingUpdate ?: return
    val action = when (update.apk) {
        null -> R.string.settings_update_checking
        ApkStatus.Downloading -> R.string.settings_update_status_downloading
        is ApkStatus.Ready -> R.string.settings_update_install
        else -> R.string.settings_update_dialog_download
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_update_dialog_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.settings_update_dialog_message, info.versionName))
                val error = updateDialogErrorResId(update, installFailed)
                if (error != null) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                if (!info.releaseNotes.isNullOrBlank()) {
                    Spacer(Modifier.height(QuotaMeterSpacing.sm))
                    Text(info.releaseNotes, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = isUpdateConfirmEnabled(update),
                onClick = onConfirm,
            ) { Text(stringResource(action)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.settings_update_dialog_cancel))
            }
        },
    )
}

private fun updateDialogErrorResId(update: SettingsUpdateUi, installFailed: Boolean): Int? =
    when {
        installFailed -> R.string.settings_update_install_failed
        update.apk == ApkStatus.IncompatibleBuild -> R.string.settings_update_status_debug_build_incompatible
        update.apk == ApkStatus.Failed -> R.string.settings_update_status_download_failed
        else -> null
    }

private fun isUpdateConfirmEnabled(update: SettingsUpdateUi): Boolean =
    update.apk != null &&
        update.apk != ApkStatus.Downloading &&
        update.apk != ApkStatus.IncompatibleBuild &&
        !update.installRequested
