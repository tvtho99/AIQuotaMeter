package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import java.util.Base64
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CursorBrowserLoginClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: CursorBrowserLoginClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = CursorBrowserLoginClient(
            httpClient = ProviderHttpClient(OkHttpClient()),
            pollEndpoint = server.url("/auth/poll").toString(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `buildCursorBrowserLoginUrl includes required PKCE and deep control params`() {
        val url = buildCursorBrowserLoginUrl(uuid = "uuid-123", challenge = "chal_abc")
        assertTrue(url.startsWith("https://cursor.com/loginDeepControl?"))
        assertTrue(url.contains("challenge=chal_abc"))
        assertTrue(url.contains("uuid=uuid-123"))
        assertTrue(url.contains("mode=login"))
        assertTrue(url.contains("redirectTarget=cli"))
    }

    @Test
    fun `pending 404 and 202 then approved returns normalized session token`() = runBlocking {
        val jwt = makeValidJwt("user_01APPROVED")
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"accessToken":"$jwt"}"""),
        )

        val result = client.awaitApproval(
            uuid = "u-1",
            verifier = "secret-verifier-never-leak",
            pollIntervalMillis = 0L,
            timeoutMillis = 5_000L,
            maxConsecutiveFailures = 5,
        )

        assertEquals(
            CursorBrowserLoginClient.LoginResult.Approved("user_01APPROVED%3A%3A$jwt"),
            result,
        )
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `non-404 non-429 4xx response returns denied`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))

        val result = client.awaitApproval(
            uuid = "u-2",
            verifier = "secret-verifier-never-leak",
            pollIntervalMillis = 0L,
            timeoutMillis = 5_000L,
        )

        assertEquals(CursorBrowserLoginClient.LoginResult.Denied, result)
    }

    @Test
    fun `malformed accessToken in 200 response returns malformed token failure`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"accessToken":"not-a-valid-jwt"}"""),
        )

        val result = client.awaitApproval(
            uuid = "u-3",
            verifier = "secret-verifier-never-leak",
            pollIntervalMillis = 0L,
            timeoutMillis = 5_000L,
        )

        assertEquals(CursorBrowserLoginClient.LoginResult.MalformedToken, result)
    }

    @Test
    fun `repeated server failures stop after max consecutive limit without leaking verifier`() = runBlocking {
        repeat(5) {
            server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        }

        val result = client.awaitApproval(
            uuid = "u-4",
            verifier = "secret-verifier-never-leak",
            pollIntervalMillis = 0L,
            timeoutMillis = 5_000L,
            maxConsecutiveFailures = 5,
        )

        assertEquals(CursorBrowserLoginClient.LoginResult.NetworkFailed, result)
        assertFalse(result.toString().contains("secret-verifier-never-leak"))
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `pending resets consecutive failure counter`() = runBlocking {
        val jwt = makeValidJwt("user_01RESET")
        repeat(4) { server.enqueue(MockResponse().setResponseCode(502)) }
        server.enqueue(MockResponse().setResponseCode(404))
        repeat(4) { server.enqueue(MockResponse().setResponseCode(503)) }
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"accessToken":"$jwt"}"""))

        val result = client.awaitApproval(
            uuid = "u-5",
            verifier = "secret-verifier-never-leak",
            pollIntervalMillis = 0L,
            timeoutMillis = 5_000L,
            maxConsecutiveFailures = 5,
        )

        assertEquals(
            CursorBrowserLoginClient.LoginResult.Approved("user_01RESET%3A%3A$jwt"),
            result,
        )
    }

    @Test
    fun `timeout stops polling`() = runBlocking {
        var now = 0L
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(404))

        val result = client.awaitApproval(
            uuid = "u-6",
            verifier = "secret-verifier-never-leak",
            pollIntervalMillis = 0L,
            timeoutMillis = 100L,
            currentTimeMillis = {
                now += 60L
                now
            },
        )

        assertEquals(CursorBrowserLoginClient.LoginResult.Timeout, result)
    }

    private fun makeValidJwt(userId: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = encoder.encodeToString(
            """{"sub":"auth0|$userId","type":"session","time":"1700000000","exp":1705000000}"""
                .toByteArray(Charsets.UTF_8),
        )
        return "$header.$payload.sig"
    }
}
