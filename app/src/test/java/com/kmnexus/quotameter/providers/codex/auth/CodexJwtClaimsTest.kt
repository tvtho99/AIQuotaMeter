package com.kmnexus.quotameter.providers.codex.auth

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Test

class CodexJwtClaimsTest {
    @Test
    fun `falls back to top level chatgpt account id and profile email`() {
        val jwt = fakeJwt(
            """
            {
              "chatgpt_account_id": "acct-top-level",
              "https://api.openai.com/profile": {
                "email": "user@example.com"
              }
            }
            """.trimIndent(),
        )

        assertEquals("acct-top-level", CodexJwtClaims.chatGptAccountId(jwt))
        assertEquals("user@example.com", CodexJwtClaims.email(jwt))
    }

    @Test
    fun `prefers nested auth claims over fallbacks`() {
        val jwt = fakeJwt(
            """
            {
              "chatgpt_account_id": "acct-top-level",
              "email": "top@example.com",
              "https://api.openai.com/auth": {
                "chatgpt_account_id": "acct-nested",
                "email": "nested@example.com"
              },
              "https://api.openai.com/profile": {
                "email": "profile@example.com"
              }
            }
            """.trimIndent(),
        )

        assertEquals("acct-nested", CodexJwtClaims.chatGptAccountId(jwt))
        assertEquals("nested@example.com", CodexJwtClaims.email(jwt))
    }

    private fun fakeJwt(payloadJson: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"none"}""".toByteArray(Charsets.UTF_8))
        val payload = encoder.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        return "$header.$payload.sig"
    }
}
