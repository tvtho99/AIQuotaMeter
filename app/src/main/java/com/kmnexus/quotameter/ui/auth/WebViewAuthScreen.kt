package com.kmnexus.quotameter.ui.auth

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.security.constantTimeEquals
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.ProviderRegistry
import com.kmnexus.quotameter.ui.theme.QuotaMeterShapes
import com.kmnexus.quotameter.ui.theme.QuotaMeterSpacing
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.util.Locale
import kotlinx.coroutines.launch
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
        val extraCookieUrls: List<String> = emptyList(),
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
        val allowAddAnother: Boolean = false,
        val manualPasteEnabled: Boolean = false,
        val onStartAnotherAttempt: (() -> Unit)? = null,
    ) : WebViewAuthConfig
}

@Composable
fun WebViewAuthScreen(
    config: WebViewAuthConfig,
    onCredentialExtracted: suspend (credential: String, redirectUri: String?) -> Result<Unit>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onSaved: () -> Unit = onBack,
    connectedAccounts: List<String> = emptyList(),
) {
    SecureScreenEffect()
    BackHandler(enabled = connectedAccounts.isNotEmpty(), onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val screenTitle = remember(config.providerId) {
        ProviderRegistry.displayNameFor(config.providerId)
    }
    val screenRelease = remember { WebViewReleaseFlag() }
    val session = remember(config) { WebViewAuthSessionState(screenRelease) }
    val tipResId = config.tipResIdOrNull()
    var showTip by remember(config.providerId) { mutableStateOf(tipResId != null) }

    DisposableEffect(Unit) { onDispose { screenRelease.released = true } }
    DisposableEffect(config) { onDispose { session.clearCallbacks() } }

    fun submit(credential: String, redirectUri: String?) {
        if (session.consumed || credential.isBlank()) return
        session.beginSubmit()
        scope.launch {
            val result = suspendRunCatching { onCredentialExtracted(credential, redirectUri) }
                .getOrElse { Result.failure(it) }
            handleSubmitResult(
                result = result,
                config = config,
                session = session,
                context = context,
                onSaved = onSaved,
            )
        }
    }

    AuthScaffold(
        title = screenTitle,
        onBack = onBack,
        modifier = modifier,
        actions = { WebViewAuthToolbarActions(session) },
    ) {
        WebViewAuthContent(
            config = config,
            session = session,
            connectedAccounts = connectedAccounts,
            callbacks = WebViewAuthCallbacks(
                onSubmit = ::submit,
                onLoopbackCredential = onCredentialExtracted,
                onSaved = onSaved,
            ),
            modifier = Modifier.weight(1f),
        )
    }

    if (showTip && tipResId != null) {
        AuthTipDialog(config = config, tipResId = tipResId, onDismiss = { showTip = false })
    }
}

private class WebViewAuthCallbacks(
    val onSubmit: (String, String?) -> Unit,
    val onLoopbackCredential: suspend (String, String?) -> Result<Unit>,
    val onSaved: () -> Unit,
)

private class WebViewAuthSessionState(
    val screenRelease: WebViewReleaseFlag,
) {
    var isVerifying by mutableStateOf(false)
    var errorMessage by mutableStateOf<String?>(null)
    var consumed by mutableStateOf(false)
    var activeWebView by mutableStateOf<WebView?>(null)
    var webViewReload by mutableStateOf<(() -> Unit)?>(null)
    var clearSession by mutableStateOf<(() -> Unit)?>(null)
    var confirmLogin by mutableStateOf<(() -> Unit)?>(null)

    fun beginSubmit() {
        consumed = true
        isVerifying = true
        errorMessage = null
    }

    fun clearCallbacks() {
        activeWebView = null
        webViewReload = null
        clearSession = null
        confirmLogin = null
    }
}

private fun WebViewAuthConfig.tipResIdOrNull(): Int? =
    when (this) {
        is WebViewAuthConfig.Cookie -> tipResId
        is WebViewAuthConfig.OAuthIntercept -> tipResId
        is WebViewAuthConfig.OAuthLoopback -> null
    }

private fun handleSubmitResult(
    result: Result<Unit>,
    config: WebViewAuthConfig,
    session: WebViewAuthSessionState,
    context: Context,
    onSaved: () -> Unit,
) {
    if (result.isSuccess) {
        if (config is WebViewAuthConfig.OAuthLoopback) {
            if (!session.screenRelease.released) onSaved()
        } else {
            val targetView = session.activeWebView
            clearWebViewSession(
                webView = targetView,
                isWebViewReleased = { session.screenRelease.released || session.activeWebView !== targetView },
            ) {
                if (!session.screenRelease.released) onSaved()
            }
        }
    } else {
        session.consumed = false
        session.isVerifying = false
        session.errorMessage = mapSafeAuthErrorMessage(
            context = context,
            safeKey = result.exceptionOrNull()?.message,
            fallbackResId = R.string.auth_verification_failed,
            providerDisplayName = ProviderRegistry.displayNameFor(config.providerId),
        )
    }
}

@Composable
private fun WebViewAuthToolbarActions(session: WebViewAuthSessionState) {
    session.webViewReload?.let { reload ->
        AuthActionIcon(R.drawable.ic_action_refresh, R.string.auth_reload, reload)
    }
    session.clearSession?.let { clear ->
        AuthActionIcon(R.drawable.ic_action_clear, R.string.auth_clear_cookies, clear)
    }
    session.confirmLogin?.let { confirm ->
        AuthActionIcon(R.drawable.ic_action_done, R.string.auth_confirm_login, confirm)
    }
}

@Composable
private fun WebViewAuthContent(
    config: WebViewAuthConfig,
    session: WebViewAuthSessionState,
    connectedAccounts: List<String>,
    callbacks: WebViewAuthCallbacks,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    when (config) {
        is WebViewAuthConfig.Cookie -> CookieAuthBody(
            modifier = modifier,
            config = config,
            session = session,
            onCredential = callbacks.onSubmit,
        )
        is WebViewAuthConfig.OAuthIntercept -> OAuthInterceptBody(
            modifier = modifier,
            config = config,
            isVerifying = session.isVerifying,
            errorMessage = session.errorMessage,
            onCredential = callbacks.onSubmit,
            onFailure = { failure -> session.errorMessage = formatAuthFlowFailure(context, failure) },
            onWebViewReady = { webView -> bindInterceptWebView(webView, config, session) },
        )
        is WebViewAuthConfig.OAuthLoopback -> OAuthLoopbackBody(
            modifier = modifier,
            config = config,
            connectedAccounts = connectedAccounts,
            onCredentialExtracted = callbacks.onLoopbackCredential,
            onDone = callbacks.onSaved,
        )
    }
}

private fun bindInterceptWebView(
    webView: WebView,
    config: WebViewAuthConfig.OAuthIntercept,
    session: WebViewAuthSessionState,
) {
    session.activeWebView = webView
    session.webViewReload = {
        if (session.activeWebView === webView && webView.isAttachedToWindow) {
            session.errorMessage = null
            (webView.webViewClient as? RedirectInterceptClient)?.resetHandled()
            webView.loadUrl(config.authorizationUrl)
        }
    }
    session.clearSession = {
        val isReleased = { session.activeWebView !== webView || !webView.isAttachedToWindow }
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
}

@Composable
private fun AuthTipDialog(
    config: WebViewAuthConfig,
    tipResId: Int,
    onDismiss: () -> Unit,
) {
    val tipIconResId = when (config) {
        is WebViewAuthConfig.Cookie -> R.drawable.ic_action_done
        is WebViewAuthConfig.OAuthIntercept -> R.drawable.ic_action_refresh
        is WebViewAuthConfig.OAuthLoopback -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.auth_tip_got_it))
            }
        },
        title = { Text(stringResource(R.string.auth_tip_title)) },
        text = { AuthTipText(stringResource(tipResId), tipIconResId) },
    )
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
                tint = QuotaMeterTheme.colors.accent,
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
            tint = QuotaMeterTheme.colors.accent,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun CookieAuthBody(
    config: WebViewAuthConfig.Cookie,
    session: WebViewAuthSessionState,
    onCredential: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var selectedRegion by remember { mutableStateOf(config.regions.firstOrNull()) }
    val loginUrl = selectedRegion?.loginUrl ?: config.loginUrl
    val cookieDomain = selectedRegion?.cookieDomain ?: config.cookieDomain
    val cookieUrls = remember(cookieDomain, config.cookiePaths, config.extraCookieUrls) {
        ((config.cookiePaths + "").map { path -> "https://$cookieDomain$path" } + config.extraCookieUrls).distinct()
    }
    val noSession = stringResource(R.string.auth_cookie_no_session)
    val target = remember(config, loginUrl, cookieDomain, cookieUrls, noSession) {
        CookieAuthTarget(config, loginUrl, cookieDomain, cookieUrls, noSession)
    }
    val webViewHolder = remember { CookieWebViewHolder() }
    DisposableEffect(loginUrl) { onDispose { webViewHolder.release() } }

    LaunchedEffect(target) {
        bindCookieWebViewActions(target, webViewHolder, session, onCredential)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (config.regions.isNotEmpty()) {
            CookieRegionSelector(
                regions = config.regions,
                selectedRegion = selectedRegion,
                onSelect = { selectedRegion = it },
            )
        }
        Text(
            text = stringResource(R.string.auth_cookie_instruction),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.sm),
        )
        CookieAuthWebViewBox(
            target = target,
            isVerifying = session.isVerifying,
            holder = webViewHolder,
            onCredential = onCredential,
            onFailure = { failure -> session.errorMessage = formatAuthFlowFailure(context, failure) },
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        session.errorMessage?.takeIf { it.isNotEmpty() }?.let { ErrorLine(it) }
    }
}

private data class CookieAuthTarget(
    val config: WebViewAuthConfig.Cookie,
    val loginUrl: String,
    val cookieDomain: String,
    val cookieUrls: List<String>,
    val noSession: String,
)

private class CookieWebViewHolder {
    var webView: WebView? = null
    var releaseFlag: WebViewReleaseFlag? = null

    fun isAttachedAndAlive(): Boolean {
        val view = webView
        val flag = releaseFlag
        return view != null && flag != null && !flag.released && view.isAttachedToWindow
    }

    fun isReleased(view: WebView?): Boolean =
        view == null || releaseFlag?.released != false || webView !== view

    fun release() {
        releaseFlag?.released = true
        releaseFlag = null
        webView = null
    }
}

private fun bindCookieWebViewActions(
    target: CookieAuthTarget,
    holder: CookieWebViewHolder,
    session: WebViewAuthSessionState,
    onCredential: (String, String?) -> Unit,
) {
    session.webViewReload = {
        if (holder.isAttachedAndAlive()) {
            session.errorMessage = null
            holder.webView?.loadUrl(target.loginUrl)
        }
    }
    session.clearSession = {
        val view = holder.webView
        clearWebViewSession(webView = view, isWebViewReleased = { holder.isReleased(view) }) {
            if (!holder.isReleased(view)) view?.loadUrl(target.loginUrl)
        }
    }
    session.confirmLogin = {
        CookieManager.getInstance().flush()
        confirmCookieOrLocalStorage(target, holder, session, onCredential)
    }
}

private fun confirmCookieOrLocalStorage(
    target: CookieAuthTarget,
    holder: CookieWebViewHolder,
    session: WebViewAuthSessionState,
    onCredential: (String, String?) -> Unit,
) {
    fun captureCookie() {
        val value = target.cookieUrls.firstNotNullOfOrNull { url ->
            readTargetCookie(url, target.config.targetCookieNames)
        }
        if (value != null) onCredential(value, null) else session.errorMessage = target.noSession
    }
    val view = holder.webView
    val storageKey = target.config.localStorageTokenKey
    if (storageKey != null && view != null && BrowserSessionToken.isTrustedUrl(view.url, target.cookieDomain)) {
        val origin = JSONObject.quote("https://${target.cookieDomain}")
        val key = JSONObject.quote(storageKey)
        view.evaluateJavascript(
            """(() => { try {
                if (location.origin !== $origin) return null;
                return localStorage.getItem($key);
            } catch (_) { return null; } })()""".trimIndent(),
        ) { result ->
            if (holder.webView !== view || !BrowserSessionToken.isTrustedUrl(view.url, target.cookieDomain)) {
                session.errorMessage = target.noSession
            } else {
                val token = BrowserSessionToken.fromJavascript(result)
                if (token != null) onCredential(token, null) else captureCookie()
            }
        }
    } else {
        captureCookie()
    }
}

@Composable
private fun CookieRegionSelector(
    regions: List<WebViewAuthConfig.LoginRegion>,
    selectedRegion: WebViewAuthConfig.LoginRegion?,
    onSelect: (WebViewAuthConfig.LoginRegion) -> Unit,
) {
    Text(
        text = stringResource(R.string.auth_select_region),
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.xs),
    )
    regions.forEach { region ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectable(selected = selectedRegion == region, onClick = { onSelect(region) })
                .padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = selectedRegion == region, onClick = { onSelect(region) })
            Text(region.label, modifier = Modifier.padding(start = QuotaMeterSpacing.sm))
        }
    }
}

@Composable
private fun CookieAuthWebViewBox(
    target: CookieAuthTarget,
    isVerifying: Boolean,
    holder: CookieWebViewHolder,
    onCredential: (String, String?) -> Unit,
    onFailure: (AuthFlowFailure) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        key(target.loginUrl) {
            val releaseFlag = remember { WebViewReleaseFlag() }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    releaseFlag.released = false
                    WebView(ctx).apply {
                        configureAuthWebView(this, useSoftwareLayer = true)
                        webViewClient = CookieCaptureClient(
                            cookieUrls = if (target.config.autoCapture) target.cookieUrls else emptyList(),
                            trustedCookieDomain = target.cookieDomain,
                            targetCookieNames = target.config.targetCookieNames,
                            onLoadJs = target.config.injectOnLoadJs,
                            onCookie = { onCredential(it, null) },
                            onFailure = onFailure,
                            allowedHostSuffixes = target.config.allowedHostSuffixes,
                        )
                        holder.webView = this
                        holder.releaseFlag = releaseFlag
                        clearWebViewSession(webView = this, isWebViewReleased = { releaseFlag.released }) {
                            if (!releaseFlag.released) loadUrl(target.loginUrl)
                        }
                    }
                },
                onRelease = { view ->
                    if (holder.webView === view) holder.release()
                    releaseAuthWebView(view, releaseFlag)
                },
            )
        }
        if (isVerifying) VerifyingOverlay()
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
                modifier = Modifier.padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.xs),
            )
            TextButton(
                onClick = { openSafeHttpsUrl(context, config.authorizationUrl) },
                modifier = Modifier.padding(horizontal = QuotaMeterSpacing.xl),
            ) { Text(stringResource(R.string.auth_open_in_browser)) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = QuotaMeterSpacing.xl, vertical = QuotaMeterSpacing.xs),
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

private data class OAuthLoopbackViewState(
    val phase: OAuthLoopbackPhase,
    val connectedAccounts: List<String>,
    val copiedFeedback: Boolean,
    val canCopyLink: Boolean,
    val errorMessage: String?,
    val manualPasteEnabled: Boolean = false,
    val manualCode: String = "",
)

private data class OAuthLoopbackActions(
    val onReopenBrowser: () -> Unit,
    val onRetry: () -> Unit,
    val onCopyLoginLink: () -> Unit,
    val onAddAnother: () -> Unit,
    val onDone: () -> Unit,
    val onManualCodeChange: (String) -> Unit = {},
    val onSubmitManualCode: () -> Unit = {},
)

@Composable
private fun OAuthLoopbackBody(
    config: WebViewAuthConfig.OAuthLoopback,
    connectedAccounts: List<String>,
    onCredentialExtracted: suspend (String, String?) -> Result<Unit>,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel: OAuthLoopbackViewModel = viewModel(factory = remember { OAuthLoopbackViewModel.factory() })
    val uiState by viewModel.uiState.collectAsState()
    var copiedFeedback by remember(config.expectedState) { mutableStateOf(false) }
    var manualCode by rememberSaveable(config.expectedState) { mutableStateOf("") }

    val attemptRequest = remember(config, onCredentialExtracted) {
        OAuthLoopbackAttemptRequest(
            expectedState = config.expectedState,
            authorizationUrlForRedirect = config.authorizationUrlForRedirect,
            allowAddAnother = config.allowAddAnother,
            onExchangeCredential = { code, redirectUri -> onCredentialExtracted(code, redirectUri) },
        )
    }

    LaunchedEffect(config.expectedState) { viewModel.ensureAttemptStarted(attemptRequest) }
    SyncLoopbackForegroundEffect(viewModel)
    LaunchedEffect(uiState.pendingLaunchUrl) {
        val url = uiState.pendingLaunchUrl ?: return@LaunchedEffect
        viewModel.onBrowserLaunchHandled(succeeded = openSafeHttpsUrl(context, url))
    }
    LaunchedEffect(uiState.shouldCompleteFlow) {
        if (uiState.shouldCompleteFlow) {
            viewModel.consumeCompletion()
            onDone()
        }
    }

    val resolvedError = resolveLoopbackAuthErrorMessage(context, config.providerId, uiState)

    OAuthLoopbackContent(
        state = OAuthLoopbackViewState(
            phase = uiState.phase,
            connectedAccounts = connectedAccounts,
            copiedFeedback = copiedFeedback,
            canCopyLink = uiState.activeAuthUrl != null,
            errorMessage = resolvedError,
            manualPasteEnabled = config.manualPasteEnabled,
            manualCode = manualCode,
        ),
        actions = OAuthLoopbackActions(
            onReopenBrowser = { viewModel.reopenOrRetry(attemptRequest) },
            onRetry = { config.onStartAnotherAttempt?.invoke() ?: viewModel.reopenOrRetry(attemptRequest) },
            onCopyLoginLink = { if (copyTextToClipboard(context, uiState.activeAuthUrl)) copiedFeedback = true },
            onAddAnother = { config.onStartAnotherAttempt?.invoke() },
            onDone = onDone,
            onManualCodeChange = { manualCode = it },
            onSubmitManualCode = {
                if (viewModel.submitManualCode(manualCode, attemptRequest)) {
                    manualCode = ""
                }
            },
        ),
        modifier = modifier,
    )
}

private fun resolveLoopbackAuthErrorMessage(
    context: Context,
    providerId: ProviderId,
    uiState: OAuthLoopbackUiState,
): String? =
    if (uiState.errorMessageKey != null || uiState.phase == OAuthLoopbackPhase.Failed) {
        mapSafeAuthErrorMessage(
            context = context,
            safeKey = uiState.errorMessageKey,
            fallbackResId = R.string.auth_verification_failed,
            providerDisplayName = ProviderRegistry.displayNameFor(providerId),
        )
    } else {
        null
    }

private fun copyTextToClipboard(context: Context, text: String?): Boolean {
    val clipboard = if (text.isNullOrEmpty()) null else context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText("oauth_login_url", text))
    return clipboard != null
}

@Composable
private fun SyncLoopbackForegroundEffect(viewModel: OAuthLoopbackViewModel) {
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

@Composable
private fun OAuthLoopbackContent(
    state: OAuthLoopbackViewState,
    actions: OAuthLoopbackActions,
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
        when (state.phase) {
            OAuthLoopbackPhase.Verifying -> VerifyingOverlay()
            OAuthLoopbackPhase.Connected -> OAuthLoopbackConnectedSection(
                connectedAccounts = state.connectedAccounts,
                onAddAnother = actions.onAddAnother,
                onDone = actions.onDone,
            )
            OAuthLoopbackPhase.Failed -> OAuthLoopbackFailedSection(
                state = state,
                actions = actions,
            )
            OAuthLoopbackPhase.Starting,
            OAuthLoopbackPhase.WaitingForBrowser,
            -> {
                OAuthLoopbackWaitingSection(state = state, actions = actions)
                state.errorMessage?.let { ErrorLine(it) }
            }
        }
    }
}

@Composable
private fun OAuthLoopbackFailedSection(
    state: OAuthLoopbackViewState,
    actions: OAuthLoopbackActions,
) {
    Text(
        text = stringResource(R.string.auth_oauth_failed_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
    )
    state.errorMessage?.let { ErrorLine(it) }
    Button(
        onClick = actions.onRetry,
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.md,
        colors = ButtonDefaults.buttonColors(
            containerColor = QuotaMeterTheme.colors.accent,
            contentColor = QuotaMeterTheme.colors.surface,
        ),
    ) {
        Text(stringResource(R.string.auth_oauth_retry))
    }
    if (state.manualPasteEnabled && state.canCopyLink) {
        OAuthManualPasteSection(
            manualCode = state.manualCode,
            onManualCodeChange = actions.onManualCodeChange,
            onSubmit = actions.onSubmitManualCode,
        )
    }
    if (state.connectedAccounts.isNotEmpty()) {
        Spacer(modifier = Modifier.height(QuotaMeterSpacing.sm))
        SessionConnectedAccountsCard(connectedAccounts = state.connectedAccounts)
        OutlinedButton(
            onClick = actions.onDone,
            modifier = Modifier.fillMaxWidth(),
            shape = QuotaMeterShapes.md,
        ) {
            Text(stringResource(R.string.auth_oauth_done))
        }
    }
}

@Composable
private fun OAuthLoopbackWaitingSection(
    state: OAuthLoopbackViewState,
    actions: OAuthLoopbackActions,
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
        TextButton(onClick = actions.onReopenBrowser) {
            Text(stringResource(R.string.auth_reopen_browser))
        }
        if (state.canCopyLink) {
            TextButton(onClick = actions.onCopyLoginLink) {
                Text(stringResource(R.string.auth_copy_login_link))
            }
        }
    }
    if (state.copiedFeedback) {
        Text(
            text = stringResource(R.string.auth_login_link_copied),
            style = MaterialTheme.typography.labelSmall,
            color = QuotaMeterTheme.colors.success,
        )
    }
    if (state.manualPasteEnabled && state.canCopyLink) {
        OAuthManualPasteSection(
            manualCode = state.manualCode,
            onManualCodeChange = actions.onManualCodeChange,
            onSubmit = actions.onSubmitManualCode,
        )
    }
    if (state.connectedAccounts.isNotEmpty()) {
        Spacer(modifier = Modifier.height(QuotaMeterSpacing.sm))
        SessionConnectedAccountsCard(connectedAccounts = state.connectedAccounts)
        OutlinedButton(
            onClick = actions.onDone,
            modifier = Modifier.fillMaxWidth(),
            shape = QuotaMeterShapes.md,
        ) {
            Text(stringResource(R.string.auth_oauth_done))
        }
    }
}

@Composable
private fun OAuthManualPasteSection(
    manualCode: String,
    onManualCodeChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    val description = stringResource(R.string.auth_manual_paste_hint)
    Text(
        text = description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedTextField(
            value = manualCode,
            onValueChange = onManualCodeChange,
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = description },
        )
        TextButton(onClick = onSubmit) {
            Text(stringResource(R.string.auth_submit_code))
        }
    }
}

@Composable
private fun OAuthLoopbackConnectedSection(
    connectedAccounts: List<String>,
    onAddAnother: () -> Unit,
    onDone: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(QuotaMeterTheme.colors.successSoft),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_action_done),
            contentDescription = null,
            tint = QuotaMeterTheme.colors.success,
            modifier = Modifier.size(28.dp),
        )
    }
    Text(
        text = stringResource(R.string.auth_oauth_connected_title),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
    if (connectedAccounts.size > 1) {
        Text(
            text = stringResource(R.string.auth_oauth_connected_count_format, connectedAccounts.size),
            style = MaterialTheme.typography.labelLarge,
            color = QuotaMeterTheme.colors.success,
        )
    }
    Text(
        text = stringResource(R.string.auth_oauth_add_another_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    if (connectedAccounts.isNotEmpty()) {
        SessionConnectedAccountsCard(connectedAccounts = connectedAccounts)
    }
    Button(
        onClick = onAddAnother,
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.md,
        colors = ButtonDefaults.buttonColors(
            containerColor = QuotaMeterTheme.colors.accent,
            contentColor = QuotaMeterTheme.colors.surface,
        ),
    ) {
        Text(stringResource(R.string.auth_oauth_add_another))
    }
    OutlinedButton(
        onClick = onDone,
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.md,
    ) {
        Text(stringResource(R.string.auth_oauth_done))
    }
}

@Composable
private fun SessionConnectedAccountsCard(connectedAccounts: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = QuotaMeterShapes.lg,
        colors = CardDefaults.cardColors(containerColor = QuotaMeterTheme.colors.surface),
        border = BorderStroke(1.dp, QuotaMeterTheme.colors.border),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(QuotaMeterSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
        ) {
            Text(
                text = stringResource(R.string.auth_oauth_session_accounts_label),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            connectedAccounts.forEach { accountName ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(QuotaMeterSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_action_done),
                        contentDescription = null,
                        tint = QuotaMeterTheme.colors.success,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = accountName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun VerifyingOverlay() {
    Column(
        modifier = Modifier.fillMaxSize().padding(QuotaMeterSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(40.dp))
        Text(
            text = stringResource(R.string.auth_verifying),
            modifier = Modifier.padding(top = QuotaMeterSpacing.md),
        )
    }
}

@Composable
private fun ErrorLine(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(QuotaMeterSpacing.md),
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
    private val cookieUrls: List<String>,
    private val trustedCookieDomain: String,
    private val targetCookieNames: List<String>,
    private val onLoadJs: String?,
    private val onCookie: (String) -> Unit,
    private val onFailure: (AuthFlowFailure) -> Unit,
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

    override fun onReceivedError(view: WebView?, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        onFailure(AuthFlowFailure.PageLoadFailed(error.errorCode))
    }

    private fun tryExtract() {
        val value = cookieUrls.firstNotNullOfOrNull { target ->
            readTargetCookie(target, targetCookieNames)
        } ?: return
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

    fun resetHandled() {
        handled = false
    }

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
