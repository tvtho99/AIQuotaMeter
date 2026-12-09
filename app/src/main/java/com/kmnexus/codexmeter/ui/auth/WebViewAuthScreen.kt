package com.kmnexus.codexmeter.ui.auth

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.kmnexus.codexmeter.R
import com.kmnexus.codexmeter.core.concurrency.suspendRunCatching
import com.kmnexus.codexmeter.core.network.LoopbackCallbackServer
import com.kmnexus.codexmeter.core.security.constantTimeEquals
import com.kmnexus.codexmeter.domain.model.ProviderId
import com.kmnexus.codexmeter.providers.ProviderRegistry
import com.kmnexus.codexmeter.ui.theme.CodexMeterSpacing
import com.kmnexus.codexmeter.ui.theme.CodexMeterTheme
import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

sealed interface WebViewAuthConfig {
    val providerId: ProviderId

    data class LoginRegion(
        val label: String,
        val loginUrl: String,
        val cookieDomain: String,
    )

    data class Cookie(
        override val providerId: ProviderId,
        val loginUrl: String,
        val cookieDomain: String,
        val targetCookieNames: List<String>,
        val regions: List<LoginRegion> = emptyList(),
        val autoCapture: Boolean = true,
        val cookiePaths: List<String> = emptyList(),
        val localStorageTokenKey: String? = null,
        val injectOnLoadJs: String? = null,
        val tipResId: Int? = null,
        val allowedHostSuffixes: Set<String> = emptySet(),
    ) : WebViewAuthConfig

    data class OAuthIntercept(
        override val providerId: ProviderId,
        val authorizationUrl: String,
        val redirectUriPrefix: String,
        val expectedState: String,
        val appendStateToCode: Boolean = false,
        val manualPasteEnabled: Boolean = false,
        val tipResId: Int? = null,
        val allowedHostSuffixes: Set<String> = emptySet(),
        val onSessionCleared: (() -> Unit)? = null,
    ) : WebViewAuthConfig

    data class OAuthLoopback(
        override val providerId: ProviderId,
        val expectedState: String,
        val authorizationUrlForRedirect: (redirectUri: String) -> String,
    ) : WebViewAuthConfig
}

@Composable
fun WebViewAuthScreen(
    config: WebViewAuthConfig,
    onCredentialExtracted: suspend (credential: String, redirectUri: String?) -> Result<Unit>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSaved: () -> Unit = onBack,
) {
    SecureScreenEffect()
    val providerConfig = remember(config.providerId) {
        ProviderRegistry.all.firstOrNull { it.providerId == config.providerId }
    }
    val screenTitle = providerConfig?.displayName ?: config.providerId.value
    val context = LocalContext.current
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember(config) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val screenRelease = remember { WebViewReleaseFlag() }
    var activeWebView by remember(config) { mutableStateOf<WebView?>(null) }

    var consumed by remember(config) { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { screenRelease.released = true }
    }

    fun submit(credential: String, redirectUri: String?) {
        if (consumed || credential.isBlank()) return
        consumed = true
        isVerifying = true
        errorMessage = null
        scope.launch {
            val result = suspendRunCatching { onCredentialExtracted(credential, redirectUri) }
                .getOrElse { Result.failure(it) }
            if (result.isSuccess) {
                val targetView = activeWebView
                clearWebViewSession(
                    webView = targetView,
                    isWebViewReleased = { screenRelease.released || activeWebView !== targetView },
                ) {
                    if (!screenRelease.released) onSaved()
                }
            } else {
                consumed = false
                isVerifying = false
                errorMessage = mapSafeAuthErrorMessage(
                    context = context,
                    safeKey = result.exceptionOrNull()?.message,
                    fallbackResId = R.string.auth_verification_failed,
                )
            }
        }
    }

    val tipResId = when (config) {
        is WebViewAuthConfig.Cookie -> config.tipResId
        is WebViewAuthConfig.OAuthIntercept -> config.tipResId
        is WebViewAuthConfig.OAuthLoopback -> null
    }
    var showTip by remember(config.providerId) { mutableStateOf(tipResId != null) }
    var webViewReload by remember(config) { mutableStateOf<(() -> Unit)?>(null) }
    var clearSession by remember(config) { mutableStateOf<(() -> Unit)?>(null) }
    var confirmLogin by remember(config) { mutableStateOf<(() -> Unit)?>(null) }

    DisposableEffect(config) {
        onDispose {
            activeWebView = null
            webViewReload = null
            clearSession = null
            confirmLogin = null
        }
    }

    AuthScaffold(
        title = screenTitle,
        onBack = onBack,
        modifier = modifier,
        actions = {
            webViewReload?.let { reload ->
                AuthActionIcon(R.drawable.ic_action_refresh, R.string.auth_reload, reload)
            }
            clearSession?.let { clear ->
                AuthActionIcon(R.drawable.ic_action_clear, R.string.auth_clear_cookies, clear)
            }
            confirmLogin?.let { confirm ->
                AuthActionIcon(R.drawable.ic_action_done, R.string.auth_confirm_login, confirm)
            }
        },
    ) {
        when (config) {
            is WebViewAuthConfig.Cookie -> CookieAuthBody(
                modifier = Modifier.weight(1f),
                config = config,
                isVerifying = isVerifying,
                errorMessage = errorMessage,
                onCredential = ::submit,
                onError = { errorMessage = it },
                onClearAction = { clearSession = it },
                onConfirmAction = { confirmLogin = it },
            )
            is WebViewAuthConfig.OAuthIntercept -> OAuthInterceptBody(
                modifier = Modifier.weight(1f),
                config = config,
                isVerifying = isVerifying,
                errorMessage = errorMessage,
                onCredential = ::submit,
                onFailure = { failure -> errorMessage = formatAuthFlowFailure(context, failure) },
                onWebViewReady = { webView ->
                    activeWebView = webView
                    webViewReload = {
                        if (activeWebView === webView && webView.isAttachedToWindow) {
                            webView.loadUrl(config.authorizationUrl)
                        }
                    }
                    clearSession = {
                        val isReleased = { activeWebView !== webView || !webView.isAttachedToWindow }
                        clearWebViewSession(webView = webView, isWebViewReleased = isReleased) {
                            if (!isReleased()) {
                                val resetAttempt = config.onSessionCleared
                                if (resetAttempt != null) {
                                    resetAttempt()
                                } else {
                                    webView.loadUrl(config.authorizationUrl)
                                }
                            }
                        }
                    }
                },
            )
            is WebViewAuthConfig.OAuthLoopback -> OAuthLoopbackBody(
                modifier = Modifier.weight(1f),
                config = config,
                isVerifying = isVerifying,
                errorMessage = errorMessage,
                onCredential = ::submit,
                onError = { errorMessage = it },
            )
        }
    }

    if (showTip && tipResId != null) {
        val tipIconResId = when (config) {
            is WebViewAuthConfig.Cookie -> R.drawable.ic_action_done
            is WebViewAuthConfig.OAuthIntercept -> R.drawable.ic_action_refresh
            is WebViewAuthConfig.OAuthLoopback -> null
        }
        AlertDialog(
            onDismissRequest = { showTip = false },
            confirmButton = {
                TextButton(onClick = { showTip = false }) {
                    Text(stringResource(R.string.auth_tip_got_it))
                }
            },
            title = { Text(stringResource(R.string.auth_tip_title)) },
            text = { AuthTipText(stringResource(tipResId), tipIconResId) },
        )
    }
}

private fun formatAuthFlowFailure(context: Context, failure: AuthFlowFailure): String =
    when (failure) {
        is AuthFlowFailure.Denied -> {
            val safeCode = failure.errorCode?.takeIf { SAFE_OAUTH_ERROR_CODE.matches(it) }
            if (safeCode != null) {
                context.getString(R.string.auth_callback_denied, safeCode)
            } else {
                context.getString(R.string.auth_callback_denied_no_code)
            }
        }
        AuthFlowFailure.StateMismatch -> context.getString(R.string.auth_callback_state_mismatch)
        is AuthFlowFailure.PageLoadFailed ->
            context.getString(R.string.auth_page_load_failed, "ERR_${failure.errorCode}")
        AuthFlowFailure.ManualCodeInvalid -> context.getString(R.string.auth_manual_code_invalid)
    }

@Composable
private fun AuthTipText(raw: String, iconResId: Int?) {
    if (iconResId == null || !raw.contains("%1\$s")) {
        Text(raw)
        return
    }
    val parts = remember(raw) { raw.split("%1\$s", limit = 2) }
    val inlineContent = mapOf(
        "icon" to InlineTextContent(
            Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.TextCenter),
        ) {
            Icon(
                painter = painterResource(iconResId),
                contentDescription = null,
                tint = CodexMeterTheme.colors.accent,
                modifier = Modifier.size(18.dp),
            )
        },
    )
    val annotated = buildAnnotatedString {
        append(parts[0])
        appendInlineContent("icon", "[icon]")
        if (parts.size > 1) append(parts[1])
    }
    Text(text = annotated, inlineContent = inlineContent)
}

@Composable
private fun AuthActionIcon(iconResId: Int, contentDescriptionResId: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            painter = painterResource(iconResId),
            contentDescription = stringResource(contentDescriptionResId),
            tint = CodexMeterTheme.colors.accent,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun CookieAuthBody(
    config: WebViewAuthConfig.Cookie,
    isVerifying: Boolean,
    errorMessage: String?,
    onCredential: (String, String?) -> Unit,
    onError: (String) -> Unit,
    onClearAction: (() -> Unit) -> Unit,
    onConfirmAction: (() -> Unit) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedRegion by remember {
        mutableStateOf(config.regions.firstOrNull())
    }
    val loginUrl = selectedRegion?.loginUrl ?: config.loginUrl
    val cookieDomain = selectedRegion?.cookieDomain ?: config.cookieDomain
    val noSession = stringResource(R.string.auth_cookie_no_session)
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var releaseFlagRef by remember { mutableStateOf<WebViewReleaseFlag?>(null) }
    DisposableEffect(loginUrl) {
        onDispose {
            releaseFlagRef?.released = true
            releaseFlagRef = null
            webViewRef = null
        }
    }

    LaunchedEffect(loginUrl, cookieDomain) {
        onClearAction {
            val view = webViewRef
            val flag = releaseFlagRef
            val isReleased = { view == null || flag == null || flag.released || webViewRef !== view }
            clearWebViewSession(webView = view, isWebViewReleased = isReleased) {
                if (!isReleased()) {
                    view?.loadUrl(loginUrl)
                }
            }
        }
        onConfirmAction {
            CookieManager.getInstance().flush()
            fun captureCookie() {
                val value = (config.cookiePaths + "").firstNotNullOfOrNull { path ->
                    readTargetCookie("https://$cookieDomain$path", config.targetCookieNames)
                }
                if (value != null) onCredential(value, null) else onError(noSession)
            }
            val view = webViewRef
            val storageKey = config.localStorageTokenKey
            if (storageKey != null && view != null &&
                BrowserSessionToken.isTrustedUrl(view.url, cookieDomain)
            ) {
                val origin = JSONObject.quote("https://$cookieDomain")
                val key = JSONObject.quote(storageKey)
                view.evaluateJavascript(
                    """(() => { try {
                        if (location.origin !== $origin) return null;
                        return localStorage.getItem($key);
                    } catch (_) { return null; } })()""".trimIndent(),
                ) { result ->
                    if (webViewRef !== view || !BrowserSessionToken.isTrustedUrl(view.url, cookieDomain)) {
                        onError(noSession)
                    } else {
                        val token = BrowserSessionToken.fromJavascript(result)
                        if (token != null) onCredential(token, null) else captureCookie()
                    }
                }
            } else {
                captureCookie()
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (config.regions.isNotEmpty()) {
            Text(
                text = stringResource(R.string.auth_select_region),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = CodexMeterSpacing.xl, vertical = CodexMeterSpacing.xs),
            )
            config.regions.forEach { region ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = selectedRegion == region,
                            onClick = { selectedRegion = region },
                        )
                        .padding(horizontal = CodexMeterSpacing.xl, vertical = CodexMeterSpacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedRegion == region, onClick = { selectedRegion = region })
                    Text(region.label, modifier = Modifier.padding(start = CodexMeterSpacing.sm))
                }
            }
        }

        Text(
            text = stringResource(R.string.auth_cookie_instruction),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CodexMeterSpacing.xl, vertical = CodexMeterSpacing.sm),
        )

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            key(loginUrl) {
                val releaseFlag = remember { WebViewReleaseFlag() }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        releaseFlag.released = false
                        WebView(ctx).apply {
                            configureAuthWebView(this, useSoftwareLayer = true)
                            webViewClient = CookieCaptureClient(
                                cookieUrl = if (config.autoCapture) "https://$cookieDomain" else null,
                                trustedCookieDomain = cookieDomain,
                                targetCookieNames = config.targetCookieNames,
                                onLoadJs = config.injectOnLoadJs,
                                onCookie = { onCredential(it, null) },
                                allowedHostSuffixes = config.allowedHostSuffixes,
                            )
                            webViewRef = this
                            releaseFlagRef = releaseFlag
                            clearWebViewSession(
                                webView = this,
                                isWebViewReleased = { releaseFlag.released },
                            ) {
                                if (!releaseFlag.released) loadUrl(loginUrl)
                            }
                        }
                    },
                    onRelease = { view ->
                        if (webViewRef === view) {
                            webViewRef = null
                            releaseFlagRef = null
                        }
                        releaseAuthWebView(view, releaseFlag)
                    },
                )
            }
            if (isVerifying) VerifyingOverlay()
        }

        errorMessage?.let { ErrorLine(it) }
    }
}

@Composable
private fun OAuthInterceptBody(
    config: WebViewAuthConfig.OAuthIntercept,
    isVerifying: Boolean,
    errorMessage: String?,
    onCredential: (String, String?) -> Unit,
    onFailure: (AuthFlowFailure) -> Unit,
    onWebViewReady: (WebView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var manualCode by remember(config) { mutableStateOf("") }
    val manualCodeDescription = stringResource(R.string.auth_manual_paste_hint)

    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            key(config.authorizationUrl, config.expectedState) {
                val releaseFlag = remember { WebViewReleaseFlag() }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        releaseFlag.released = false
                        WebView(ctx).apply {
                            configureAuthWebView(this, useSoftwareLayer = false)
                            webViewClient = RedirectInterceptClient(
                                redirectUriPrefix = config.redirectUriPrefix,
                                expectedState = config.expectedState,
                                appendStateToCode = config.appendStateToCode,
                                onCode = { onCredential(it, config.redirectUriPrefix) },
                                onFailure = onFailure,
                                allowedHostSuffixes = config.allowedHostSuffixes,
                            )
                            onWebViewReady(this)
                            clearWebViewSession(
                                webView = this,
                                isWebViewReleased = { releaseFlag.released },
                            ) {
                                if (!releaseFlag.released) loadUrl(config.authorizationUrl)
                            }
                        }
                    },
                    onRelease = { view ->
                        releaseAuthWebView(view, releaseFlag)
                    },
                )
            }
            if (isVerifying) VerifyingOverlay()
            errorMessage?.let {
                Column(modifier = Modifier.align(Alignment.BottomStart)) { ErrorLine(it) }
            }
        }
        if (config.manualPasteEnabled) {
            Text(
                text = manualCodeDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = CodexMeterSpacing.xl, vertical = CodexMeterSpacing.xs),
            )
            TextButton(
                onClick = { openSafeHttpsUrl(context, config.authorizationUrl) },
                modifier = Modifier.padding(horizontal = CodexMeterSpacing.xl),
            ) { Text(stringResource(R.string.auth_open_in_browser)) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CodexMeterSpacing.xl, vertical = CodexMeterSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = manualCode,
                    onValueChange = { manualCode = it },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = manualCodeDescription },
                )
                TextButton(
                    onClick = {
                        val credential = parseManualAuthCode(manualCode, config.expectedState)
                        if (credential == null) {
                            onFailure(AuthFlowFailure.ManualCodeInvalid)
                        } else {
                            manualCode = ""
                            onCredential(credential, config.redirectUriPrefix)
                        }
                    },
                ) { Text(stringResource(R.string.auth_submit_code)) }
            }
        }
    }
}

@Composable
private fun OAuthLoopbackBody(
    config: WebViewAuthConfig.OAuthLoopback,
    isVerifying: Boolean,
    errorMessage: String?,
    onCredential: (String, String?) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var attemptKey by remember(config.expectedState) { mutableIntStateOf(0) }
    val server = remember(config.expectedState, attemptKey) {
        LoopbackCallbackServer(config.expectedState)
    }
    var activeRedirectUri by remember(server) { mutableStateOf<String?>(null) }

    fun launchAuthorization(redirectUri: String) {
        val url = config.authorizationUrlForRedirect(redirectUri)
        if (!openSafeHttpsUrl(context, url)) {
            onError(context.getString(R.string.auth_error_unexpected))
        }
    }

    DisposableEffect(server) {
        onDispose { server.close() }
    }

    LaunchedEffect(server) {
        val startedRedirectUri = startLoopbackServer(server)
        if (startedRedirectUri == null) {
            onError(context.getString(R.string.auth_error_unexpected))
        } else {
            activeRedirectUri = startedRedirectUri
            launchAuthorization(startedRedirectUri)
            server.awaitCode()
                .onSuccess { code -> onCredential(code, startedRedirectUri) }
                .onFailure { throwable ->
                    onError(
                        mapSafeAuthErrorMessage(
                            context = context,
                            safeKey = throwable.message,
                            fallbackResId = R.string.auth_verification_failed,
                        ),
                    )
                }
        }
    }

    OAuthLoopbackContent(
        isVerifying = isVerifying,
        errorMessage = errorMessage,
        onReopenBrowser = {
            val redirectUri = activeRedirectUri
            if (server.isRunning && redirectUri != null) {
                launchAuthorization(redirectUri)
            } else {
                attemptKey += 1
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun OAuthLoopbackContent(
    isVerifying: Boolean,
    errorMessage: String?,
    onReopenBrowser: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(CodexMeterSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (isVerifying) {
            VerifyingOverlay()
        } else {
            CircularProgressIndicator(modifier = Modifier.size(40.dp))
            Text(
                text = stringResource(R.string.auth_oauth_waiting),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = CodexMeterSpacing.md),
            )
            Text(
                text = stringResource(R.string.auth_oauth_browser_instruction),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = CodexMeterSpacing.sm),
            )
            TextButton(
                onClick = onReopenBrowser,
                modifier = Modifier.padding(top = CodexMeterSpacing.lg),
            ) { Text(stringResource(R.string.auth_reopen_browser)) }
        }
        errorMessage?.let { ErrorLine(it) }
    }
}

private suspend fun startLoopbackServer(server: LoopbackCallbackServer): String? =
    withContext(Dispatchers.IO) {
        try {
            server.start()
            server.redirectUri
        } catch (_: IOException) {
            server.close()
            null
        } catch (_: SecurityException) {
            server.close()
            null
        } catch (_: IllegalStateException) {
            server.close()
            null
        }
    }

@Composable
private fun VerifyingOverlay() {
    Column(
        modifier = Modifier.fillMaxSize().padding(CodexMeterSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(40.dp))
        Text(
            text = stringResource(R.string.auth_verifying),
            modifier = Modifier.padding(top = CodexMeterSpacing.md),
        )
    }
}

@Composable
private fun ErrorLine(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(CodexMeterSpacing.md),
    )
}

private class WebViewReleaseFlag(var released: Boolean = false)

private fun clearWebViewSession(
    webView: WebView?,
    isWebViewReleased: () -> Boolean = { false },
    onComplete: () -> Unit = {},
) {
    val cookieManager = CookieManager.getInstance()
    cookieManager.removeAllCookies {
        cookieManager.flush()
        WebStorage.getInstance().deleteAllData()
        if (webView != null && !isWebViewReleased()) {
            webView.clearCache(true)
            webView.clearHistory()
        }
        onComplete()
    }
}

private fun releaseAuthWebView(webView: WebView, releaseFlag: WebViewReleaseFlag) {
    releaseFlag.released = true
    webView.webViewClient = WebViewClient()
    webView.webChromeClient = null
    webView.stopLoading()
    webView.loadUrl("about:blank")
    webView.clearCache(true)
    webView.clearHistory()
    (webView.parent as? ViewGroup)?.removeView(webView)
    webView.removeAllViews()
    webView.destroy()
    clearWebViewSession(webView = null)
}

private fun configureAuthWebView(webView: WebView, useSoftwareLayer: Boolean) {
    webView.layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT,
    )
    val cookieManager = CookieManager.getInstance()
    cookieManager.setAcceptCookie(true)
    cookieManager.setAcceptThirdPartyCookies(webView, false)
    webView.webChromeClient = WebChromeClient()
    if (useSoftwareLayer) {
        webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true
    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowContentAccess = false
        allowFileAccess = false
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        javaScriptCanOpenWindowsAutomatically = false
        loadsImagesAutomatically = true
        useWideViewPort = true
        loadWithOverviewMode = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        userAgentString = userAgentString
            .replace("; wv", "")
            .replace(Regex("Version/\\d+\\.\\d+ "), "")
    }
}

private class CookieCaptureClient(
    private val cookieUrl: String?,
    private val trustedCookieDomain: String,
    private val targetCookieNames: List<String>,
    private val onLoadJs: String?,
    private val onCookie: (String) -> Unit,
    private val allowedHostSuffixes: Set<String> = emptySet(),
) : WebViewClient() {
    private var hasInjectedOnLoadJs = false

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return true
        return !isAllowedWebViewHttpsUrl(url, allowedHostSuffixes)
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        val script = onLoadJs
        if (!hasInjectedOnLoadJs && script != null &&
            BrowserSessionToken.isTrustedUrl(url, trustedCookieDomain)
        ) {
            hasInjectedOnLoadJs = true
            view?.evaluateJavascript(script, null)
        }
        tryExtract()
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        tryExtract()
    }

    private fun tryExtract() {
        val target = cookieUrl ?: return
        val value = readTargetCookie(target, targetCookieNames) ?: return
        CookieManager.getInstance().flush()
        onCookie(value)
    }
}

private fun readTargetCookie(cookieUrl: String, targetCookieNames: List<String>): String? {
    val raw = CookieManager.getInstance().getCookie(cookieUrl) ?: return null
    val cookies = raw.split(";").mapNotNull { part ->
        val pair = part.trim().split("=", limit = 2)
        val name = pair.getOrNull(0)?.trim().orEmpty()
        if (name.isEmpty()) null else name to pair.getOrNull(1)?.trim().orEmpty()
    }.toMap()
    return targetCookieNames.firstNotNullOfOrNull { cookies[it]?.takeIf { v -> v.isNotEmpty() } }
}

sealed interface OAuthCallbackDecision {
    data class Capture(val credential: String) : OAuthCallbackDecision

    data class Denied(val errorCode: String?) : OAuthCallbackDecision

    data object StateMismatch : OAuthCallbackDecision

    data object NotCallback : OAuthCallbackDecision
}

sealed interface AuthFlowFailure {
    data class Denied(val errorCode: String?) : AuthFlowFailure

    data object StateMismatch : AuthFlowFailure

    data class PageLoadFailed(val errorCode: Int) : AuthFlowFailure

    data object ManualCodeInvalid : AuthFlowFailure
}

internal fun evaluateOAuthCallback(
    url: String,
    redirectUriPrefix: String,
    expectedState: String,
    appendStateToCode: Boolean,
): OAuthCallbackDecision {
    if (!matchesRedirectEndpoint(url, redirectUriPrefix)) return OAuthCallbackDecision.NotCallback
    val params = callbackQueryParams(url)
    if (params.containsKey("error")) {
        return OAuthCallbackDecision.Denied(params["error"]?.takeIf { it.isNotEmpty() })
    }
    val code = params["code"]?.takeIf { it.isNotEmpty() } ?: return OAuthCallbackDecision.StateMismatch
    val state = params["state"] ?: return OAuthCallbackDecision.StateMismatch
    if (!constantTimeEquals(state, expectedState)) return OAuthCallbackDecision.StateMismatch
    return OAuthCallbackDecision.Capture(if (appendStateToCode) "$code#$state" else code)
}

private fun matchesRedirectEndpoint(url: String, redirectUriPrefix: String): Boolean {
    val target = parseUriOrNull(url)
    val expected = parseUriOrNull(redirectUriPrefix)
    if (target == null || expected == null) return false
    val targetScheme = target.scheme?.lowercase(Locale.US)
    val expectedScheme = expected.scheme?.lowercase(Locale.US)
    val targetHost = target.host?.lowercase(Locale.US)
    val expectedHost = expected.host?.lowercase(Locale.US)
    return targetScheme != null &&
        targetScheme == expectedScheme &&
        targetHost != null &&
        targetHost == expectedHost &&
        target.rawUserInfo == null &&
        expected.rawUserInfo == null &&
        effectivePort(target) == effectivePort(expected) &&
        normalizedUriPath(target) == normalizedUriPath(expected)
}

private fun parseUriOrNull(raw: String): URI? =
    try {
        URI(raw)
    } catch (_: URISyntaxException) {
        null
    }

private fun effectivePort(uri: URI): Int =
    if (uri.port != -1) {
        uri.port
    } else {
        when (uri.scheme?.lowercase(Locale.US)) {
            "https" -> HTTPS_DEFAULT_PORT
            "http" -> HTTP_DEFAULT_PORT
            else -> -1
        }
    }

private fun normalizedUriPath(uri: URI): String =
    uri.normalize().rawPath.orEmpty().ifEmpty { "/" }

private const val HTTPS_DEFAULT_PORT = 443
private const val HTTP_DEFAULT_PORT = 80
private val SAFE_OAUTH_ERROR_CODE = Regex("[A-Za-z0-9_-]{1,64}")
private val MANUAL_CODE_ZERO_WIDTH_CHARS = charArrayOf('\u200B', '\u200C', '\u200D', '\uFEFF')

internal fun parseManualAuthCode(input: String, expectedState: String): String? {
    val cleaned = input.filter { it !in MANUAL_CODE_ZERO_WIDTH_CHARS }.trim()
    val parts = cleaned.split('#')
    if (parts.size != 2) return null
    val (code, state) = parts
    if (code.isEmpty() || !constantTimeEquals(state, expectedState)) return null
    return cleaned
}

private fun callbackQueryParams(url: String): Map<String, String> {
    val query = url.substringBefore('#').substringAfter('?', "")
    if (query.isEmpty()) return emptyMap()
    val params = linkedMapOf<String, String>()
    for (part in query.split('&')) {
        if (part.isEmpty()) continue
        val name = part.substringBefore('=')
        val rawValue = part.substringAfter('=', "")
        val value = try {
            URLDecoder.decode(rawValue, Charsets.UTF_8.name())
        } catch (_: IllegalArgumentException) {
            rawValue
        }
        params.putIfAbsent(name, value)
    }
    return params
}

private class RedirectInterceptClient(
    private val redirectUriPrefix: String,
    private val expectedState: String,
    private val appendStateToCode: Boolean,
    private val onCode: (String) -> Unit,
    private val onFailure: (AuthFlowFailure) -> Unit,
    private val allowedHostSuffixes: Set<String> = emptySet(),
) : WebViewClient() {
    private var handled = false

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        val url = request?.url?.toString() ?: return true
        return when (
            val decision =
                evaluateOAuthCallback(url, redirectUriPrefix, expectedState, appendStateToCode)
        ) {
            is OAuthCallbackDecision.NotCallback -> !isAllowedWebViewHttpsUrl(url, allowedHostSuffixes)
            is OAuthCallbackDecision.Capture -> {
                if (!handled) {
                    handled = true
                    onCode(decision.credential)
                }
                true
            }
            is OAuthCallbackDecision.Denied -> {
                reportFailure(AuthFlowFailure.Denied(decision.errorCode))
                true
            }
            OAuthCallbackDecision.StateMismatch -> {
                reportFailure(AuthFlowFailure.StateMismatch)
                true
            }
        }
    }

    // Server-side 302 redirects may skip shouldOverrideUrlLoading; also catch them here.
    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        val decision =
            evaluateOAuthCallback(
                url ?: return,
                redirectUriPrefix,
                expectedState,
                appendStateToCode,
            )
        when (decision) {
            is OAuthCallbackDecision.NotCallback -> handled = false
            is OAuthCallbackDecision.Capture -> if (!handled) {
                handled = true
                view?.stopLoading()
                onCode(decision.credential)
            }
            is OAuthCallbackDecision.Denied -> {
                view?.stopLoading()
                reportFailure(AuthFlowFailure.Denied(decision.errorCode))
            }
            OAuthCallbackDecision.StateMismatch -> {
                view?.stopLoading()
                reportFailure(AuthFlowFailure.StateMismatch)
            }
        }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        view?.requestFocus()
    }

    override fun onReceivedError(view: WebView?, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        reportFailure(AuthFlowFailure.PageLoadFailed(error.errorCode))
    }

    private fun reportFailure(failure: AuthFlowFailure) {
        if (!handled) onFailure(failure)
    }
}
