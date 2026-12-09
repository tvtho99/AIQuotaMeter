package com.kmnexus.quotameter.ui.navigation

import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.ui.auth.AddAccountEntryMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class QuotaMeterRouteTest {
    @Test
    fun `bottom tabs are home account settings in order`() {
        assertEquals(
            listOf(QuotaMeterRoute.Home, QuotaMeterRoute.Account, QuotaMeterRoute.Settings),
            QuotaMeterRoute.bottomTabs,
        )
        assertEquals(
            listOf("home", "account", "settings"),
            QuotaMeterRoute.bottomTabs.map { it.route },
        )
    }

    @Test
    fun `bottom tabs declare label content description and icon resources`() {
        QuotaMeterRoute.bottomTabs.forEach { route ->
            assertNotEquals("label resource must be set for ${route.route}", 0, route.labelResId)
            assertNotEquals(
                "content description resource must be set for ${route.route}",
                0,
                route.contentDescriptionResId,
            )
            assertNotEquals("icon resource must be set for ${route.route}", 0, route.iconResId)
        }

        assertEquals(R.string.tab_home, QuotaMeterRoute.Home.labelResId)
        assertEquals(R.string.tab_home_content_description, QuotaMeterRoute.Home.contentDescriptionResId)
        assertEquals(R.drawable.ic_tab_home, QuotaMeterRoute.Home.iconResId)

        assertEquals(R.string.tab_account, QuotaMeterRoute.Account.labelResId)
        assertEquals(R.string.tab_account_content_description, QuotaMeterRoute.Account.contentDescriptionResId)
        assertEquals(R.drawable.ic_tab_account, QuotaMeterRoute.Account.iconResId)

        assertEquals(R.string.tab_settings, QuotaMeterRoute.Settings.labelResId)
        assertEquals(R.string.tab_settings_content_description, QuotaMeterRoute.Settings.contentDescriptionResId)
        assertEquals(R.drawable.ic_tab_settings, QuotaMeterRoute.Settings.iconResId)
    }

    @Test
    fun `widget launch destination resolves add account route`() {
        assertEquals(
            QuotaMeterRoute.Home.route,
            QuotaMeterRoute.startRouteForLaunchDestination(null),
        )
        assertEquals(
            QuotaMeterRoute.Home.route,
            QuotaMeterRoute.startRouteForLaunchDestination(QuotaMeterLaunchDestination.Home.value),
        )
        assertEquals(
            QuotaMeterRoute.AddAccount.route,
            QuotaMeterRoute.startRouteForLaunchDestination(QuotaMeterLaunchDestination.AddAccount.value),
        )
    }

    @Test
    fun `add account routes only preserve device code login entry mode`() {
        assertEquals(
            "add_account/login",
            QuotaMeterRoute.AddAccount.routeFor(AddAccountEntryMode.LoginToCodex),
        )
        assertEquals(
            AddAccountEntryMode.LoginToCodex,
            AddAccountEntryMode.fromRouteValue("login"),
        )
        assertEquals(
            AddAccountEntryMode.Choose,
            AddAccountEntryMode.fromRouteValue("import"),
        )
        assertEquals(
            AddAccountEntryMode.Choose,
            AddAccountEntryMode.fromRouteValue("unexpected"),
        )
    }

    @Test
    fun `device code entry mode round-trips through the route value`() {
        val grok = com.kmnexus.quotameter.domain.model.ProviderId("grok")
        val mode = AddAccountEntryMode.DeviceCodeLogin(grok)
        assertEquals("devicecode:grok", mode.routeValue)
        assertEquals(mode, AddAccountEntryMode.fromRouteValue(mode.routeValue))

        val relogin = AddAccountEntryMode.DeviceCodeLogin(
            providerId = grok,
            reloginAccountId = com.kmnexus.quotameter.domain.model.LocalAccountId("acct-1"),
        )
        assertEquals("devicecode:grok:acct-1", relogin.routeValue)
        assertEquals(relogin, AddAccountEntryMode.fromRouteValue(relogin.routeValue))

        val reloginWithExpected = AddAccountEntryMode.DeviceCodeLogin(
            providerId = grok,
            reloginAccountId = com.kmnexus.quotameter.domain.model.LocalAccountId("acct-1"),
            expectedProviderAccountId = "sub-789",
        )
        assertEquals("devicecode:grok:acct-1:sub-789", reloginWithExpected.routeValue)
        assertEquals(reloginWithExpected, AddAccountEntryMode.fromRouteValue(reloginWithExpected.routeValue))

        val expectedWithoutReloginId = AddAccountEntryMode.DeviceCodeLogin(
            providerId = grok,
            reloginAccountId = null,
            expectedProviderAccountId = "sub-789",
        )
        assertEquals("devicecode:grok::sub-789", expectedWithoutReloginId.routeValue)
        assertEquals(expectedWithoutReloginId, AddAccountEntryMode.fromRouteValue(expectedWithoutReloginId.routeValue))

        val reservedChars = AddAccountEntryMode.DeviceCodeLogin(
            providerId = grok,
            reloginAccountId = com.kmnexus.quotameter.domain.model.LocalAccountId("acct:1/2"),
            expectedProviderAccountId = "sub?3#4%5 6",
        )
        assertEquals(reservedChars, AddAccountEntryMode.fromRouteValue(reservedChars.routeValue))
    }

    @Test
    fun `antigravity oauth url forces google account chooser and offline consent`() {
        val url = buildAntigravityAuthorizationUrl(
            redirectUri = "http://127.0.0.1:43210/callback",
            codeChallenge = "challenge-xyz",
            state = "state-abc",
        )

        assertEquals(true, url.startsWith("https://accounts.google.com/o/oauth2/v2/auth?"))
        assertEquals(true, url.contains("access_type=offline"))
        assertEquals(true, url.contains("prompt=select_account%20consent"))
        assertEquals(true, url.contains("code_challenge=challenge-xyz"))
        assertEquals(true, url.contains("code_challenge_method=S256"))
        assertEquals(true, url.contains("state=state-abc"))
        assertEquals(true, url.contains("userinfo.email"))
        assertEquals(true, url.contains("userinfo.profile"))
    }
}
