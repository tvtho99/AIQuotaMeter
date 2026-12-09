package com.kmnexus.codexmeter.ui.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.kmnexus.codexmeter.R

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

internal fun mapSafeAuthErrorMessage(
    context: Context,
    safeKey: String?,
    @StringRes fallbackResId: Int,
): String {
    val resId = when (safeKey) {
        "error_auth_required" -> R.string.error_auth_required
        "error_network" -> R.string.error_network
        "error_login_blocked" -> R.string.error_login_blocked
        "error_session_persistence" -> R.string.error_session_persistence
        "error_login_not_wired" -> R.string.error_login_not_wired
        "error_grok_access_denied" -> R.string.error_grok_access_denied
        "error_account_mismatch",
        "error_device_code_account_mismatch",
        -> R.string.add_account_device_code_account_mismatch
        "oauth_state_mismatch",
        "OAuth state mismatch",
        -> R.string.auth_callback_state_mismatch
        "oauth_denied" -> R.string.auth_oauth_denied
        "oauth_loopback_timeout" -> R.string.auth_oauth_timeout
        "antigravity_verification_required" -> R.string.auth_antigravity_verification_required
        else -> fallbackResId
    }
    return context.getString(resId)
}
