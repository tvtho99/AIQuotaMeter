package com.kmnexus.quotameter.ui.auth

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

internal fun parseSafeHttpsUri(rawUrl: String): URI? {
    val uri = try {
        URI(rawUrl)
    } catch (_: URISyntaxException) {
        null
    }
    return uri?.takeIf {
        it.scheme.equals("https", ignoreCase = true) &&
            !it.host.isNullOrBlank() &&
            it.rawUserInfo == null
    }
}

internal fun isAllowedWebViewHttpsUrl(rawUrl: String, allowedHostSuffixes: Set<String>): Boolean {
    val host = parseSafeHttpsUri(rawUrl)?.host?.lowercase(Locale.US) ?: return false
    return allowedHostSuffixes.isEmpty() || allowedHostSuffixes.any { suffix ->
        val normalized = suffix.lowercase(Locale.US)
        host == normalized || host.endsWith(".$normalized")
    }
}

internal fun openSafeHttpsUrl(
    context: Context,
    rawUrl: String,
    preferCustomTabs: Boolean = true,
): Boolean {
    if (parseSafeHttpsUri(rawUrl) == null) return false
    val uri = Uri.parse(rawUrl)
    val needsNewTask = context !is Activity
    val launchedWithCustomTab = preferCustomTabs && launchSafely {
        val customTabsIntent = CustomTabsIntent.Builder().build()
        if (needsNewTask) {
            customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        customTabsIntent.launchUrl(context, uri)
    }
    return launchedWithCustomTab || launchSafely {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (needsNewTask) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        context.startActivity(intent)
    }
}

private fun launchSafely(action: () -> Unit): Boolean =
    try {
        action()
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
