package com.kmnexus.quotameter.ui.auth

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginNotifier
import com.kmnexus.quotameter.domain.auth.NoopDeviceCodeLoginController
import com.kmnexus.quotameter.domain.auth.NoopDeviceCodeLoginNotifier
import com.kmnexus.quotameter.ui.providerErrorMessage
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing

@Composable
fun AddAccountRoute(
    modifier: Modifier = Modifier,
    entryMode: AddAccountEntryMode = AddAccountEntryMode.Choose,
    deviceCodeLoginController: DeviceCodeLoginController = NoopDeviceCodeLoginController,
    deviceCodeLoginNotifier: DeviceCodeLoginNotifier = NoopDeviceCodeLoginNotifier,
    providerDisplayName: String = "Codex",
    viewModel: DeviceCodeLoginViewModel = viewModel(
        factory = DeviceCodeLoginViewModel.factory(
            controller = deviceCodeLoginController,
            notifier = deviceCodeLoginNotifier,
        ),
    ),
    onBackClick: () -> Unit = {},
    onLoginSaved: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    BackHandler {
        viewModel.cancelLogin()
        onBackClick()
    }
    LaunchedEffect(entryMode, viewModel) {
        viewModel.applyEntryMode(entryMode)
    }
    LaunchedEffect(uiState.shouldNavigateHomeAfterSave, uiState.attemptId) {
        if (uiState.shouldNavigateHomeAfterSave) {
            onLoginSaved()
        }
    }

    AddAccountScreen(
        uiState = uiState,
        modifier = modifier,
        providerDisplayName = providerDisplayName,
        onBackClick = {
            viewModel.cancelLogin()
            onBackClick()
        },
        onStartLoginClick = viewModel::startDeviceCodeLogin,
        onCopyCodeClick = { code -> context.copyToClipboard(code) },
        onOpenVerificationClick = { uri -> openSafeHttpsUrl(context, uri) },
        onRetryValidationClick = viewModel::retryValidation,
        onCancelLoginClick = viewModel::cancelLogin,
        onConfirmAddMismatchClick = viewModel::confirmAddAccountFromMismatch,
        onCancelMismatchClick = {
            viewModel.cancelLogin()
            onBackClick()
        },
    )
}

@Composable
fun AddAccountScreen(
    uiState: DeviceCodeLoginUiState,
    modifier: Modifier = Modifier,
    providerDisplayName: String = "Codex",
    onBackClick: () -> Unit = {},
    onStartLoginClick: () -> Unit = {},
    onCopyCodeClick: (String) -> Unit = {},
    onOpenVerificationClick: (String) -> Unit = {},
    onRetryValidationClick: () -> Unit = {},
    onCancelLoginClick: () -> Unit = {},
    onConfirmAddMismatchClick: () -> Unit = {},
    onCancelMismatchClick: () -> Unit = {},
) {
    SecureScreenEffect()
    if (uiState.status == DeviceCodeLoginUiStatus.AccountMismatchDecision) {
        AccountMismatchDialog(
            onConfirm = onConfirmAddMismatchClick,
            onDismiss = onCancelMismatchClick,
        )
    }
    AuthScaffold(
        title = stringResource(R.string.add_account_title, providerDisplayName),
        onBack = onBackClick,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = QuotaMeterSpacing.xl)
                .padding(top = QuotaMeterSpacing.sm, bottom = QuotaMeterSpacing.xxl),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.lg),
        ) {
            Text(
                text = stringResource(R.string.add_account_description, providerDisplayName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AddAccountDeviceCodeCard(
                uiState = uiState,
                providerDisplayName = providerDisplayName,
                onStartLoginClick = onStartLoginClick,
                onCopyCodeClick = onCopyCodeClick,
                onOpenVerificationClick = onOpenVerificationClick,
                onRetryValidationClick = onRetryValidationClick,
                onCancelLoginClick = onCancelLoginClick,
            )

            Spacer(modifier = Modifier.height(QuotaMeterSpacing.bottomNavigationClearance))
        }
    }
}

@Composable
private fun AddAccountDeviceCodeCard(
    uiState: DeviceCodeLoginUiState,
    providerDisplayName: String,
    onStartLoginClick: () -> Unit,
    onCopyCodeClick: (String) -> Unit,
    onOpenVerificationClick: (String) -> Unit,
    onRetryValidationClick: () -> Unit,
    onCancelLoginClick: () -> Unit,
) {
    AddAccountSurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md)) {
            Text(
                text = stringResource(R.string.add_account_codex_title, providerDisplayName),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            AddAccountStatusText(uiState = uiState, providerDisplayName = providerDisplayName)
            uiState.userCode?.let { code ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.add_account_device_code_format, code),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = { onCopyCodeClick(code) }) {
                        Text(text = stringResource(R.string.add_account_copy_code))
                    }
                }
            }
            uiState.verificationUri?.let { verificationUri ->
                Button(
                    onClick = { onOpenVerificationClick(verificationUri) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = QuotaMeterShapes.md,
                ) {
                    Text(text = stringResource(R.string.add_account_open_verification_page, providerDisplayName))
                }
            }
            AddAccountActionRow(
                status = uiState.status,
                providerDisplayName = providerDisplayName,
                onStartLoginClick = onStartLoginClick,
                onRetryValidationClick = onRetryValidationClick,
                onCancelLoginClick = onCancelLoginClick,
            )
        }
    }
}

@Composable
private fun AddAccountStatusText(
    uiState: DeviceCodeLoginUiState,
    providerDisplayName: String,
) {
    val errorMessageResId = uiState.errorMessageResId
    val connectedAccount = uiState.connectedAccount
    val text = when {
        errorMessageResId != null -> providerErrorMessage(errorMessageResId, providerDisplayName)
        connectedAccount != null -> stringResource(R.string.add_account_device_code_connected, connectedAccount.displayName)
        else -> stringResource(deviceCodeStatusResId(uiState.status))
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (errorMessageResId != null) {
            MaterialTheme.colorScheme.error
        } else if (connectedAccount != null || uiState.status == DeviceCodeLoginUiStatus.Saved) {
            QuotaMeterTheme.colors.success
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

private fun deviceCodeStatusResId(status: DeviceCodeLoginUiStatus): Int =
    when (status) {
        DeviceCodeLoginUiStatus.Idle -> R.string.add_account_device_code_idle
        DeviceCodeLoginUiStatus.RequestingDeviceCode -> R.string.add_account_device_code_requesting
        DeviceCodeLoginUiStatus.AwaitingUserAuthorization -> R.string.add_account_device_code_waiting
        DeviceCodeLoginUiStatus.PollingAuthorization -> R.string.add_account_device_code_polling
        DeviceCodeLoginUiStatus.ExchangingToken -> R.string.add_account_device_code_exchanging
        DeviceCodeLoginUiStatus.ValidatingUsage -> R.string.add_account_device_code_validating
        DeviceCodeLoginUiStatus.ValidationFailed -> R.string.add_account_device_code_validation_failed
        DeviceCodeLoginUiStatus.Saved -> R.string.add_account_device_code_saved
        DeviceCodeLoginUiStatus.AccountMismatchDecision -> R.string.add_account_device_code_account_mismatch
        DeviceCodeLoginUiStatus.Expired -> R.string.add_account_device_code_expired
        DeviceCodeLoginUiStatus.Cancelled -> R.string.add_account_device_code_cancelled
        DeviceCodeLoginUiStatus.Failed -> R.string.add_account_device_code_failed
    }

@Composable
private fun AddAccountActionRow(
    status: DeviceCodeLoginUiStatus,
    providerDisplayName: String,
    onStartLoginClick: () -> Unit,
    onRetryValidationClick: () -> Unit,
    onCancelLoginClick: () -> Unit,
) {
    when (status) {
        DeviceCodeLoginUiStatus.RequestingDeviceCode,
        DeviceCodeLoginUiStatus.ExchangingToken,
        DeviceCodeLoginUiStatus.ValidatingUsage -> Row(
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                text = stringResource(R.string.add_account_device_code_in_progress),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        DeviceCodeLoginUiStatus.AwaitingUserAuthorization,
        DeviceCodeLoginUiStatus.PollingAuthorization -> OutlinedButton(
            onClick = onCancelLoginClick,
            modifier = Modifier.fillMaxWidth(),
            shape = QuotaMeterShapes.md,
        ) {
            Text(text = stringResource(R.string.add_account_cancel_login))
        }
        DeviceCodeLoginUiStatus.ValidationFailed -> Row(
            horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        ) {
            Button(onClick = onRetryValidationClick, shape = QuotaMeterShapes.md) {
                Text(text = stringResource(R.string.add_account_retry_validation))
            }
            OutlinedButton(onClick = onStartLoginClick, shape = QuotaMeterShapes.md) {
                Text(text = stringResource(R.string.add_account_restart_login))
            }
        }
        DeviceCodeLoginUiStatus.Idle,
        DeviceCodeLoginUiStatus.Expired,
        DeviceCodeLoginUiStatus.Cancelled,
        DeviceCodeLoginUiStatus.Failed,
        DeviceCodeLoginUiStatus.AccountMismatchDecision,
        DeviceCodeLoginUiStatus.Saved -> Button(
            onClick = onStartLoginClick,
            modifier = Modifier.fillMaxWidth(),
            shape = QuotaMeterShapes.md,
        ) {
            Text(text = stringResource(R.string.add_account_start_device_code_login, providerDisplayName))
        }
    }
}

@Composable
private fun AccountMismatchDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(R.string.add_account_mismatch_dialog_title)) },
        text = {
            Text(
                text = stringResource(R.string.add_account_mismatch_dialog_message),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = stringResource(R.string.add_account_mismatch_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.add_account_mismatch_dialog_cancel))
            }
        },
    )
}

@Composable
private fun AddAccountSurfaceCard(content: @Composable () -> Unit) {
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

private const val CLIPBOARD_EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

private fun Context.copyToClipboard(text: String) {
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ClipDescription.EXTRA_IS_SENSITIVE
    } else {
        CLIPBOARD_EXTRA_IS_SENSITIVE
    }
    val clip = ClipData.newPlainText(getString(R.string.add_account_copy_code), text).apply {
        description.extras = PersistableBundle().apply {
            putBoolean(sensitiveKey, true)
        }
    }
    clipboard.setPrimaryClip(clip)
}
