package com.kmnexus.quotameter.providers.cursor.auth

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CursorSessionClaimsTest {
    @Test
    fun `cursorSessionClaims parses valid bare and prefixed JWT tokens`() {
        val jwt = makeJwt("""{"sub":"auth0|user_01ABC_def","type":"session","time":"1700000000","exp":1705000000}""")
        val bare = cursorSessionClaims(jwt)
        assertEquals("user_01ABC_def", bare?.userId)
        assertEquals(jwt, bare?.accessToken)
        assertEquals("session", bare?.type)
        assertEquals(1_700_000_000_000L, bare?.issuedAtMs)
        assertEquals(1_705_000_000_000L, bare?.expiresAtMs)

        val prefixed = cursorSessionClaims("user_01ABC_def%3A%3A$jwt")
        assertEquals("user_01ABC_def", prefixed?.userId)
        assertEquals(jwt, prefixed?.accessToken)

        val doubleColon = cursorSessionClaims("user_01ABC_def::$jwt")
        assertEquals("user_01ABC_def", doubleColon?.userId)
        assertEquals(jwt, doubleColon?.accessToken)
    }

    @Test
    fun `cursorSessionClaims rejects malformed tokens or missing user id`() {
        assertNull(cursorSessionClaims(null))
        assertNull(cursorSessionClaims(""))
        assertNull(cursorSessionClaims("not-a-jwt"))
        assertNull(cursorSessionClaims("a.b"))
        assertNull(cursorSessionClaims("a.!!!.c"))
        assertNull(cursorSessionClaims(makeJwt("""{"sub":"no-prefix-here","exp":1705000000}""")))
        assertNull(cursorSessionClaims(makeJwt("""{"type":"web"}""")))
    }

    @Test
    fun `toCursorSessionToken formats approved access token as userId percent-encoded separator`() {
        val jwt = makeJwt("""{"sub":"google-oauth2|user_01XYZ","type":"session","iat":1700000000,"exp":1705000000}""")
        assertEquals("user_01XYZ%3A%3A$jwt", toCursorSessionToken(jwt))
        assertNull(toCursorSessionToken("malformed"))
        assertNull(toCursorSessionToken(makeJwt("""{"sub":"other"}""")))
    }

    private fun makeJwt(payloadJson: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = encoder.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        return "$header.$payload.sig"
    }
}
