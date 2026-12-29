package com.kmnexus.quotameter.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManualAuthCodeParserTest {
    private val expectedState = "state-abc-123"
    private val agyCallback = "https://antigravity.google/oauth-callback"

    @Test
    fun antigravityAcceptsBareCode() {
        assertEquals(
            "4/0Abc-def_123",
            parseManualAuthCode(
                input = " \u200B4/0Abc-def_123\uFEFF ",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
    }

    @Test
    fun antigravityAcceptsCodeHashStateOnlyWhenStateMatches() {
        assertEquals(
            "4/0Abc",
            parseManualAuthCode(
                input = "4/0Abc#$expectedState",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
        assertNull(
            parseManualAuthCode(
                input = "4/0Abc#wrong-state",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
        assertNull(
            parseManualAuthCode(
                input = "a#b#$expectedState",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
    }

    @Test
    fun antigravityAcceptsExactCallbackUrlWithOptionalStateCheck() {
        assertEquals(
            "c1",
            parseManualAuthCode(
                input = "$agyCallback?code=c1&state=$expectedState",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
        assertEquals(
            "c1",
            parseManualAuthCode(
                input = "$agyCallback?code=c1",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
        assertNull(
            parseManualAuthCode(
                input = "$agyCallback?code=c1&state=wrong",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
        assertNull(
            parseManualAuthCode(
                input = "$agyCallback?code=c1&state=",
                expectedState = expectedState,
                format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
    }

    @Test
    fun antigravityRejectsSpoofedOrWrongOriginCallbackUrls() {
        val format = ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl
        val badUrls = listOf(
            "https://evil.test/oauth-callback?code=c1&state=$expectedState",
            "http://antigravity.google/oauth-callback?code=c1&state=$expectedState",
            "$agyCallback/extra?code=c1&state=$expectedState",
            "https://antigravity.google@evil.test/oauth-callback?code=c1&state=$expectedState",
        )
        badUrls.forEach { assertNull(parseManualAuthCode(it, expectedState, format)) }
    }

    @Test
    fun rejectsWhitespaceControlCharsAndOversizedInput() {
        assertNull(parseManualAuthCode("code\nline2", expectedState, ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl))
        assertNull(parseManualAuthCode("code\rline2", expectedState, ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl))
        assertNull(parseManualAuthCode("code\tpart", expectedState, ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl))
        assertNull(parseManualAuthCode("code\u007F", expectedState, ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl))
        assertNull(parseManualAuthCode("two words", expectedState, ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl))
        assertNull(
            parseManualAuthCode(
                "a".repeat(17_000),
                expectedState,
                ManualAuthCodeFormat.AntigravityCodeOrCallbackUrl,
            ),
        )
    }

    @Test
    fun claudeStillRequiresCodeHashState() {
        assertEquals(
            "abc#$expectedState",
            parseManualAuthCode("abc#$expectedState", expectedState, ManualAuthCodeFormat.CodeHashState),
        )
        assertNull(parseManualAuthCode("abc", expectedState, ManualAuthCodeFormat.CodeHashState))
        assertNull(
            parseManualAuthCode(
                "$agyCallback?code=c1&state=$expectedState",
                expectedState,
                ManualAuthCodeFormat.CodeHashState,
            ),
        )
    }

    @Test
    fun loopbackRescueUrlAcceptsExactHostPortPathAndState() {
        val redirect = "http://127.0.0.1:45678/callback"
        assertEquals(
            "c1",
            parseLoopbackRedirectUrl("$redirect?code=c1&state=$expectedState", redirect, expectedState, false),
        )
        assertEquals(
            "c1#$expectedState",
            parseLoopbackRedirectUrl(
                "http://localhost:45678/callback?code=c1&state=$expectedState",
                "http://localhost:45678/callback",
                expectedState,
                true,
            ),
        )
    }

    @Test
    fun loopbackRescueUrlRejectsMismatchedHostPortPathOrState() {
        val redirect = "http://127.0.0.1:45678/callback"
        val badUrls = listOf(
            "http://127.0.0.1:9999/callback?code=c1&state=$expectedState",
            "http://localhost:45678/callback?code=c1&state=$expectedState",
            "$redirect/extra?code=c1&state=$expectedState",
            "$redirect?code=c1&state=wrong",
            "$redirect?code=c1",
            "http://127.0.0.1@evil.test:45678/callback?code=c1&state=$expectedState",
        )
        badUrls.forEach { assertNull(parseLoopbackRedirectUrl(it, redirect, expectedState, false)) }
    }
}
