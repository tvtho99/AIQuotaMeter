package com.kmnexus.quotameter.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.ui.resolveProviderErrorMessage

@Composable
internal fun SecureScreenEffect() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = context.findHostActivity()?.window
        val hadSecureFlag = window != null &&
            (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (window != null && !hadSecureFlag) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

internal fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper && current !is Activity) {
        current = current.baseContext
    }
    return current as? Activity
}

private val SAFE_AUTH_ERROR_RESOURCES = mapOf(
    "error_network" to R.string.error_network,
    "error_login_blocked" to R.string.error_login_blocked,
    "error_session_persistence" to R.string.error_session_persistence,
    "error_login_not_wired" to R.string.error_login_not_wired,
    "error_grok_access_denied" to R.string.error_grok_access_denied,
    "error_account_mismatch" to R.string.add_account_device_code_account_mismatch,
    "error_device_code_account_mismatch" to R.string.add_account_device_code_account_mismatch,
    "oauth_state_mismatch" to R.string.auth_callback_state_mismatch,
    "OAuth state mismatch" to R.string.auth_callback_state_mismatch,
    "oauth_denied" to R.string.auth_oauth_denied,
    "oauth_code_missing" to R.string.auth_oauth_code_missing,
    "oauth_loopback_timeout" to R.string.auth_oauth_timeout,
    "oauth_loopback_failed" to R.string.auth_error_unexpected,
    "oauth_loopback_not_started" to R.string.auth_error_unexpected,
    "oauth_loopback_unexpected" to R.string.auth_error_unexpected,
    "oauth_browser_launch_failed" to R.string.auth_error_unexpected,
    "oauth_manual_code_invalid" to R.string.auth_manual_code_invalid,
    "cursor_login_timeout" to R.string.auth_cursor_login_timeout,
    "cursor_login_denied" to R.string.auth_cursor_login_denied,
    "cursor_login_malformed_token" to R.string.auth_cursor_login_malformed_token,
    "antigravity_verification_required" to R.string.auth_antigravity_verification_required,
    "antigravity_oauth_not_configured" to R.string.auth_antigravity_oauth_not_configured,
    "antigravity_sign_in_network" to R.string.auth_antigravity_sign_in_failed,
)

private const val ERROR_AUTH_REQUIRED_KEY = "error_auth_required"
private const val ANTIGRAVITY_NETWORK_PREFIX = "antigravity_sign_in_network:"
private val SAFE_DIGEST_PATTERN = Regex("^[a-z0-9_]{1,64}$")

internal fun mapSafeAuthErrorMessage(
    context: Context,
    safeKey: String?,
    @StringRes fallbackResId: Int,
    providerDisplayName: String,
): String {
    val diagnosticCode = safeKey
        ?.takeIf { it.startsWith(ANTIGRAVITY_NETWORK_PREFIX) }
        ?.removePrefix(ANTIGRAVITY_NETWORK_PREFIX)
        ?.takeIf { SAFE_DIGEST_PATTERN.matches(it) }
    return when {
        diagnosticCode != null ->
            context.getString(R.string.auth_antigravity_sign_in_failed_code, diagnosticCode)
        safeKey == ERROR_AUTH_REQUIRED_KEY ->
            context.getString(R.string.error_auth_required, providerDisplayName)
        else ->
            context.resolveProviderErrorMessage(
                resId = SAFE_AUTH_ERROR_RESOURCES[safeKey] ?: fallbackResId,
                providerDisplayName = providerDisplayName,
            )
    }
}
