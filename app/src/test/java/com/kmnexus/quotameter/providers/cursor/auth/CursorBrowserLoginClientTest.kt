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
    fun `pollOnce maps 404 and 202 to pending and 200 valid JWT to approved session token`() = runBlocking {
        val jwt = makeValidJwt("user_01APPROVED")
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(202))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"accessToken":"$jwt"}"""))

        assertEquals(
            CursorBrowserLoginClient.PollOutcome.Pending,
            client.pollOnce(uuid = "u-1", verifier = "secret-verifier-never-leak"),
        )
        assertEquals(
            CursorBrowserLoginClient.PollOutcome.Pending,
            client.pollOnce(uuid = "u-1", verifier = "secret-verifier-never-leak"),
        )
        val approved = client.pollOnce(uuid = "u-1", verifier = "secret-verifier-never-leak")
        assertEquals(
            CursorBrowserLoginClient.PollOutcome.Approved("user_01APPROVED%3A%3A$jwt"),
            approved,
        )
        assertFalse(approved.toString().contains(jwt))
    }

    @Test
    fun `pollOnce maps 403 to denied and 500 or 429 to transient failure without leaking verifier`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setResponseCode(429))

        assertEquals(
            CursorBrowserLoginClient.PollOutcome.Denied,
            client.pollOnce(uuid = "u-2", verifier = "secret-verifier-never-leak"),
        )
        val failure = client.pollOnce(uuid = "u-2", verifier = "secret-verifier-never-leak")
        assertEquals(CursorBrowserLoginClient.PollOutcome.TransientFailure, failure)
        assertFalse(failure.toString().contains("secret-verifier-never-leak"))
        assertEquals(
            CursorBrowserLoginClient.PollOutcome.TransientFailure,
            client.pollOnce(uuid = "u-2", verifier = "secret-verifier-never-leak"),
        )
    }

    @Test
    fun `pollOnce maps malformed accessToken in 200 response to malformed token`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"accessToken":"not-a-valid-jwt"}"""),
        )

        assertEquals(
            CursorBrowserLoginClient.PollOutcome.MalformedToken,
            client.pollOnce(uuid = "u-3", verifier = "secret-verifier-never-leak"),
        )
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
