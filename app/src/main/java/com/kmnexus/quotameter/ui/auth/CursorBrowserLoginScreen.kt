package com.kmnexus.quotameter.ui.auth

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme

@Composable
fun CursorBrowserLoginScreen(
    cookieFallbackConfig: WebViewAuthConfig.Cookie,
    pollOnce: CursorBrowserPoll,
    onSessionExtracted: suspend (sessionToken: String) -> Result<Unit>,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SecureScreenEffect()
    val context = LocalContext.current
    val loginViewModel: CursorBrowserLoginViewModel = viewModel(
        factory = remember { CursorBrowserLoginViewModel.factory() },
    )
    val uiState by loginViewModel.uiState.collectAsState()
    var copiedFeedback by remember(uiState.activeLoginUrl) { mutableStateOf(false) }
    val request = remember(pollOnce, onSessionExtracted) {
        CursorBrowserLoginRequest(pollOnce = pollOnce, onSessionApproved = onSessionExtracted)
    }

    if (uiState.useWebViewFallback) {
        WebViewAuthScreen(
            config = cookieFallbackConfig,
            onCredentialExtracted = { cookie, _ -> onSessionExtracted(cookie) },
            onBack = { loginViewModel.switchToBrowserLogin(request) },
            onSaved = onSaved,
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    BindCursorLoginEffects(loginViewModel, request, uiState, context, onSaved)
    val errorMessage = uiState.errorMessageKey?.let { key ->
        mapSafeAuthErrorMessage(
            context = context,
            safeKey = key,
            fallbackResId = R.string.auth_verification_failed,
            providerDisplayName = ProviderRegistry.displayNameFor(cookieFallbackConfig.providerId),
        )
    }
    AuthScaffold(
        title = ProviderRegistry.displayNameFor(cookieFallbackConfig.providerId),
        onBack = {
            loginViewModel.cancelAttempt()
            onBack()
        },
        modifier = modifier,
    ) {
        CursorBrowserLoginBody(
            uiState = uiState,
            errorMessage = errorMessage,
            copiedFeedback = copiedFeedback,
            actions = CursorBrowserLoginActions(
                onReopenOrRetry = { loginViewModel.reopenOrRetry(request) },
                onCopyLink = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText("cursor_login_url", uiState.activeLoginUrl))
                    if (clipboard != null) copiedFeedback = true
                },
                onUseWebView = { loginViewModel.switchToWebViewFallback() },
            ),
            modifier = Modifier.weight(1f),
        )
    }
}

private class CursorBrowserLoginActions(
    val onReopenOrRetry: () -> Unit,
    val onCopyLink: () -> Unit,
    val onUseWebView: () -> Unit,
)

@Composable
private fun BindCursorLoginEffects(
    viewModel: CursorBrowserLoginViewModel,
    request: CursorBrowserLoginRequest,
    uiState: CursorBrowserLoginUiState,
    context: Context,
    onSaved: () -> Unit,
) {
    LaunchedEffect(request) { viewModel.ensureAttemptStarted(request) }
    SyncCursorForegroundEffect(viewModel)
    LaunchedEffect(uiState.pendingLaunchUrl) {
        val url = uiState.pendingLaunchUrl ?: return@LaunchedEffect
        viewModel.onBrowserLaunchHandled(succeeded = openSafeHttpsUrl(context, url))
    }
    LaunchedEffect(uiState.shouldCompleteFlow) {
        if (uiState.shouldCompleteFlow) {
            viewModel.consumeCompletion()
            onSaved()
        }
    }
}

@Composable
private fun CursorBrowserLoginBody(
    uiState: CursorBrowserLoginUiState,
    errorMessage: String?,
    copiedFeedback: Boolean,
    actions: CursorBrowserLoginActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(QuotaMeterSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.md),
    ) {
        when (uiState.phase) {
            CursorBrowserLoginPhase.Verifying -> {
                CircularProgressIndicator(modifier = Modifier.size(40.dp))
                Text(stringResource(R.string.auth_verifying))
            }
            CursorBrowserLoginPhase.Failed,
            CursorBrowserLoginPhase.Cancelled,
            -> CursorBrowserFailedSection(errorMessage = errorMessage, onRetry = actions.onReopenOrRetry)
            CursorBrowserLoginPhase.Starting,
            CursorBrowserLoginPhase.WaitingForBrowser,
            CursorBrowserLoginPhase.Connected,
            -> CursorBrowserWaitingSection(
                canCopyLink = uiState.activeLoginUrl != null,
                copiedFeedback = copiedFeedback,
                errorMessage = errorMessage,
                onReopen = actions.onReopenOrRetry,
                onCopyLink = actions.onCopyLink,
            )
        }
        OutlinedButton(
            onClick = actions.onUseWebView,
            modifier = Modifier.fillMaxWidth(),
            shape = QuotaMeterShapes.md,
        ) {
            Text(stringResource(R.string.auth_cursor_use_webview_fallback))
        }
    }
}

@Composable
private fun CursorBrowserFailedSection(
    errorMessage: String?,
    onRetry: () -> Unit,
) {
    Text(
        text = stringResource(R.string.auth_oauth_failed_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
    errorMessage?.let { CursorErrorText(it) }
    Button(
        onClick = onRetry,
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.md,
        colors = ButtonDefaults.buttonColors(
            containerColor = QuotaMeterTheme.colors.accent,
            contentColor = QuotaMeterTheme.colors.surface,
        ),
    ) {
        Text(stringResource(R.string.auth_oauth_retry))
    }
}

@Composable
private fun CursorBrowserWaitingSection(
    canCopyLink: Boolean,
    copiedFeedback: Boolean,
    errorMessage: String?,
    onReopen: () -> Unit,
    onCopyLink: () -> Unit,
) {
    CircularProgressIndicator(modifier = Modifier.size(40.dp))
    Text(
        text = stringResource(R.string.auth_oauth_waiting),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
    Text(
        text = stringResource(R.string.auth_oauth_browser_instruction),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onReopen) {
            Text(stringResource(R.string.auth_reopen_browser))
        }
        if (canCopyLink) {
            TextButton(onClick = onCopyLink) {
                Text(stringResource(R.string.auth_copy_login_link))
            }
        }
    }
    if (copiedFeedback) {
        Text(
            text = stringResource(R.string.auth_login_link_copied),
            style = MaterialTheme.typography.labelSmall,
            color = QuotaMeterTheme.colors.success,
        )
    }
    errorMessage?.let { CursorErrorText(it) }
}

@Composable
private fun CursorErrorText(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun SyncCursorForegroundEffect(viewModel: CursorBrowserLoginViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        viewModel.setForeground(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        val observer = LifecycleEventObserver { source, _ ->
            viewModel.setForeground(source.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
