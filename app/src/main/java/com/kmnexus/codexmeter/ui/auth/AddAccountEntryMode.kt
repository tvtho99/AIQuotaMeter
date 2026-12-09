package com.kmnexus.codexmeter.ui.auth

import com.kmnexus.codexmeter.domain.model.LocalAccountId
import com.kmnexus.codexmeter.domain.model.ProviderId
import java.net.URLDecoder
import java.net.URLEncoder

sealed class AddAccountEntryMode {
    data object ProviderSelection : AddAccountEntryMode()

    data object LoginToCodex : AddAccountEntryMode()

    data class CodexRelogin(
        val expectedProviderAccountId: String?,
        val reloginAccountId: LocalAccountId? = null,
    ) : AddAccountEntryMode()

    data class ApiKeyInput(
        val providerId: ProviderId,
        val reloginAccountId: LocalAccountId? = null,
    ) : AddAccountEntryMode()

    data class WebViewCookieAuth(
        val providerId: ProviderId,
        val reloginAccountId: LocalAccountId? = null,
    ) : AddAccountEntryMode()

    data class WebViewOAuthPkce(
        val providerId: ProviderId,
        val reloginAccountId: LocalAccountId? = null,
    ) : AddAccountEntryMode()

    data class DeviceCodeLogin(
        val providerId: ProviderId,
        val reloginAccountId: LocalAccountId? = null,
        val expectedProviderAccountId: String? = null,
    ) : AddAccountEntryMode()

    val routeValue: String
        get() = when (this) {
            is ProviderSelection -> "select"
            is LoginToCodex -> "login"
            is CodexRelogin -> {
                val expected = expectedProviderAccountId?.let(::encodeRouteSegment).orEmpty()
                "codexrelogin:$expected".withReloginSuffix(reloginAccountId)
            }
            is ApiKeyInput -> "apikey:${encodeRouteSegment(providerId.value)}".withReloginSuffix(reloginAccountId)
            is WebViewCookieAuth -> "cookie:${encodeRouteSegment(providerId.value)}".withReloginSuffix(reloginAccountId)
            is WebViewOAuthPkce -> "pkce:${encodeRouteSegment(providerId.value)}".withReloginSuffix(reloginAccountId)
            is DeviceCodeLogin -> buildDeviceCodeRoute(providerId, reloginAccountId, expectedProviderAccountId)
        }

    companion object {
        private const val DEVICE_CODE_ROUTE_PARTS = 3

        val Choose: AddAccountEntryMode get() = ProviderSelection

        private fun String.withReloginSuffix(reloginAccountId: LocalAccountId?): String =
            if (reloginAccountId == null) this else "$this:${encodeRouteSegment(reloginAccountId.value)}"

        private fun buildDeviceCodeRoute(
            providerId: ProviderId,
            reloginAccountId: LocalAccountId?,
            expectedProviderAccountId: String?,
        ): String {
            val encodedProvider = encodeRouteSegment(providerId.value)
            val expected = expectedProviderAccountId?.takeIf { it.isNotBlank() }
            return when {
                expected != null -> {
                    val encodedRelogin = reloginAccountId?.value?.let(::encodeRouteSegment).orEmpty()
                    "devicecode:$encodedProvider:$encodedRelogin:${encodeRouteSegment(expected)}"
                }
                reloginAccountId != null -> "devicecode:$encodedProvider:${encodeRouteSegment(reloginAccountId.value)}"
                else -> "devicecode:$encodedProvider"
            }
        }

        fun fromRouteValue(routeValue: String?): AddAccountEntryMode {
            if (routeValue == null) return ProviderSelection
            return when {
                routeValue == "select" -> ProviderSelection
                routeValue == "login" -> LoginToCodex
                routeValue.startsWith("codexrelogin:") -> {
                    val segments = routeValue.removePrefix("codexrelogin:").split(":", limit = 2)
                    CodexRelogin(
                        expectedProviderAccountId = segments[0].decodeNonBlankSegment(),
                        reloginAccountId = segments.getOrNull(1)?.decodeNonBlankSegment()?.let(::LocalAccountId),
                    )
                }
                routeValue.startsWith("apikey:") ->
                    routeValue.removePrefix("apikey:").splitProviderAndRelogin(::ApiKeyInput)
                routeValue.startsWith("cookie:") ->
                    routeValue.removePrefix("cookie:").splitProviderAndRelogin(::WebViewCookieAuth)
                routeValue.startsWith("pkce:") ->
                    routeValue.removePrefix("pkce:").splitProviderAndRelogin(::WebViewOAuthPkce)
                routeValue.startsWith("devicecode:") ->
                    routeValue.removePrefix("devicecode:").splitDeviceCodeRoute()
                else -> ProviderSelection
            }
        }

        private fun String.splitDeviceCodeRoute(): AddAccountEntryMode {
            val parts = split(":", limit = DEVICE_CODE_ROUTE_PARTS)
            val providerRaw = parts[0].decodeNonBlankSegment() ?: return ProviderSelection
            val relogin = parts.getOrNull(1)?.decodeNonBlankSegment()?.let(::LocalAccountId)
            val expectedProviderAccountId = parts.getOrNull(2)?.decodeNonBlankSegment()
            return DeviceCodeLogin(
                providerId = ProviderId(providerRaw),
                reloginAccountId = relogin,
                expectedProviderAccountId = expectedProviderAccountId,
            )
        }

        private inline fun String.splitProviderAndRelogin(
            build: (ProviderId, LocalAccountId?) -> AddAccountEntryMode,
        ): AddAccountEntryMode {
            val parts = split(":", limit = 2)
            val providerRaw = parts[0].decodeNonBlankSegment() ?: return ProviderSelection
            val relogin = parts.getOrNull(1)?.decodeNonBlankSegment()?.let(::LocalAccountId)
            return build(ProviderId(providerRaw), relogin)
        }

        private fun String.decodeNonBlankSegment(): String? =
            takeIf { it.isNotEmpty() }?.let(::decodeRouteSegment)?.takeIf { it.isNotBlank() }
    }
}

internal fun encodeRouteSegment(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

private fun decodeRouteSegment(value: String): String =
    try {
        URLDecoder.decode(value, Charsets.UTF_8.name())
    } catch (_: IllegalArgumentException) {
        value
    }
