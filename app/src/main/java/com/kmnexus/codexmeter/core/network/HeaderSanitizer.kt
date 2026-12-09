package com.kmnexus.codexmeter.core.network

import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val FIRST_VISIBLE_ASCII = 0x21
private const val SPACE_ASCII = 0x20
private const val LAST_VISIBLE_ASCII = 0x7E
private const val HTTPS_DEFAULT_PORT = 443

fun isValidHeaderToken(value: String, allowSpaces: Boolean = false): Boolean {
    if (value.isEmpty()) return false
    val minCode = if (allowSpaces) SPACE_ASCII else FIRST_VISIBLE_ASCII
    return value.all { ch -> ch.code in minCode..LAST_VISIBLE_ASCII }
}

fun sanitizeHeaderValue(value: String?, allowSpaces: Boolean = false): String? {
    val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return trimmed.takeIf { isValidHeaderToken(it, allowSpaces = allowSpaces) }
}

fun canonicalAllowedOrigin(rawUrl: String, allowedOrigins: Set<String>): String? =
    rawUrl.trim().trimEnd('/').toHttpUrlOrNull()?.takeIf { url ->
        val validTransport = url.scheme == "https" && url.port == HTTPS_DEFAULT_PORT
        val noUserInfo = url.username.isEmpty() && url.password.isEmpty()
        val rootOnly = url.encodedPath == "/" && url.encodedQuery == null && url.encodedFragment == null
        validTransport && noUserInfo && rootOnly
    }?.let { url ->
        "https://${url.host.lowercase(Locale.ROOT)}".takeIf { it in allowedOrigins }
    }
