package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CursorSessionRenewerTest {
    private lateinit var server: MockWebServer
    private lateinit var renewer: CursorSessionRenewer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        renewer = CursorSessionRenewer(
            httpClient = ProviderHttpClient(OkHttpClient()),
            tokenEndpoint = server.url("/oauth/token").toString(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `isCursorSessionRenewalDue respects 7-day lead, short session half-life, web type, and missing expiry`() {
        val day = 86_400L
        val baseSec = 1_700_000_000L

        // 30-day session: due within 7 days of expiry, not due before.
        val longToken = makeJwt("user_01LONG", type = "session", iatSec = baseSec, expSec = baseSec + 30 * day)
        assertFalse(isCursorSessionRenewalDue(longToken, (baseSec + 22 * day) * 1_000L))
        assertTrue(isCursorSessionRenewalDue(longToken, (baseSec + 23 * day) * 1_000L))

        // Short 2-day session: due at half-life (1 day remaining), not at 1.5 days remaining.
        val shortToken = makeJwt("user_01SHORT", type = "session", iatSec = baseSec, expSec = baseSec + 2 * day)
        assertFalse(isCursorSessionRenewalDue(shortToken, (baseSec + day / 2) * 1_000L))
        assertTrue(isCursorSessionRenewalDue(shortToken, (baseSec + day) * 1_000L))

        // Web cookie session is never renewed.
        val webToken = makeJwt("user_01WEB", type = "web", iatSec = baseSec, expSec = baseSec + day)
        assertFalse(isCursorSessionRenewalDue(webToken, (baseSec + day - 60L) * 1_000L))

        // Missing expiry is never renewed.
        val noExpToken = makeJwt("user_01NOEXP", type = "session", iatSec = baseSec, expSec = null)
        assertFalse(isCursorSessionRenewalDue(noExpToken, (baseSec + 100 * day) * 1_000L))
    }

    @Test
    fun `renew posts refresh_token grant and accepts newer token for same user`() = runBlocking {
        val oldJwt = makeJwt("user_01SAME", type = "session", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)
        val newJwt = makeJwt("user_01SAME", type = "session", iatSec = 1_700_090_000L, expSec = 1_700_900_000L)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"$newJwt"}"""))

        val outcome = renewer.renew("user_01SAME%3A%3A$oldJwt")

        assertEquals(CursorSessionRenewer.RenewalResult.Renewed("user_01SAME%3A%3A$newJwt"), outcome)
        assertFalse(outcome.toString().contains(newJwt))
        val request = server.takeRequest()
        val body = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("refresh_token", body["grant_type"]?.jsonPrimitive?.content)
        assertEquals(CURSOR_PUBLIC_CLIENT_ID, body["client_id"]?.jsonPrimitive?.content)
        assertEquals(oldJwt, body["refresh_token"]?.jsonPrimitive?.content)
    }

    @Test
    fun `renew rejects different user id and not-later expiry`() = runBlocking {
        val oldJwt = makeJwt("user_01OLD", type = "session", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)
        val otherUserJwt = makeJwt("user_02OTHER", type = "session", iatSec = 1_700_090_000L, expSec = 1_700_900_000L)
        val olderExpJwt = makeJwt("user_01OLD", type = "session", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"$otherUserJwt"}"""))
        assertEquals(CursorSessionRenewer.RenewalResult.Unavailable, renewer.renew(oldJwt))

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"$olderExpJwt"}"""))
        assertEquals(CursorSessionRenewer.RenewalResult.Unavailable, renewer.renew(oldJwt))
    }

    @Test
    fun `renew maps shouldLogout true to Ended and HTTP errors to Unavailable`() = runBlocking {
        val oldJwt = makeJwt("user_01END", type = "session", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"shouldLogout":true}"""))
        assertEquals(CursorSessionRenewer.RenewalResult.Ended, renewer.renew(oldJwt))

        server.enqueue(MockResponse().setResponseCode(500).setBody("error"))
        assertEquals(CursorSessionRenewer.RenewalResult.Unavailable, renewer.renew(oldJwt))
    }

    private fun makeJwt(userId: String, type: String, iatSec: Long, expSec: Long?): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val expPart = expSec?.let { ""","exp":$it""" }.orEmpty()
        val payload = encoder.encodeToString(
            """{"sub":"auth0|$userId","type":"$type","iat":$iatSec$expPart}""".toByteArray(Charsets.UTF_8),
        )
        return "$header.$payload.sig"
    }
}
