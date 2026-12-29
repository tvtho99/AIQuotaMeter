package com.kmnexus.quotameter.ui.auth

import com.kmnexus.quotameter.ui.navigation.CLAUDE_ALLOWED_HOSTS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OAuthCallbackDecisionTest {
    private val state = "expected-state"

    @Test
    fun acceptsCodeWithMatchingState() {
        assertEquals("abc#expected-state", parseManualAuthCode("abc#expected-state", state))
    }

    @Test
    fun stripsSurroundingWhitespaceAndZeroWidthChars() {
        assertEquals(
            "abc#expected-state",
            parseManualAuthCode(" \u200Babc#expected-state\u200C\n\uFEFF", state),
        )
    }

    @Test
    fun rejectsMissingSeparator() {
        assertNull(parseManualAuthCode("abcexpected-state", state))
    }

    @Test
    fun rejectsWrongStateSuffix() {
        assertNull(parseManualAuthCode("abc#other-state", state))
    }

    @Test
    fun rejectsMultipleSeparators() {
        assertNull(parseManualAuthCode("a#b#expected-state", state))
    }

    @Test
    fun rejectsJunkAfterMatchingStateSegment() {
        // The middle segment equals the expected state exactly; the trailing `#junk` must still
        // fail the "exactly one #" rule (not just the state-equality rule).
        assertNull(parseManualAuthCode("code#expected-state#junk", state))
    }

    @Test
    fun rejectsEmptyOrCodelessInput() {
        assertNull(parseManualAuthCode("", state))
        assertNull(parseManualAuthCode("   ", state))
        assertNull(parseManualAuthCode("#expected-state", state))
    }

    @Test
    fun claudeAllowedHostsAcceptsClaudeComAndClaudeAi() {
        assertTrue(isAllowedWebViewHttpsUrl("https://claude.ai/oauth/authorize", CLAUDE_ALLOWED_HOSTS))
        assertTrue(isAllowedWebViewHttpsUrl("https://claude.com/oauth/authorize", CLAUDE_ALLOWED_HOSTS))
        assertFalse(isAllowedWebViewHttpsUrl("https://evil-claude.com/oauth/authorize", CLAUDE_ALLOWED_HOSTS))
    }
}
