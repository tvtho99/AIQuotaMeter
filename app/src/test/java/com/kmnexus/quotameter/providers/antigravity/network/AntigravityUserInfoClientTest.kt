package com.kmnexus.quotameter.providers.antigravity.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.domain.refresh.QuotaError
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravityUserInfoClientTest {
    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `normalizes email and derives deterministic account key`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"email":"  Alice.Example@Gmail.COM ","name":"Alice"}""")
                .build(),
        )

        val result = newClient().fetchIdentity("fake-token")

        assertTrue(result is AntigravityUserInfoClient.Result.Success)
        val identity = (result as AntigravityUserInfoClient.Result.Success).identity
        assertEquals("alice.example@gmail.com", identity.email)
        assertEquals("Alice", identity.name)
        assertEquals(antigravityAccountKey("alice.example@gmail.com"), identity.accountKey)
        assertTrue(identity.accountKey.startsWith("sha256:"))
        assertFalse(identity.toString().contains("alice.example@gmail.com"))
        val request = server.takeRequest()
        assertEquals("Bearer fake-token", request.headers["Authorization"])
    }

    @Test
    fun `maps 401 and 403 to auth required`() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"invalid_token"}""").build())

        val result = newClient().fetchIdentity("expired-token")

        assertTrue(result is AntigravityUserInfoClient.Result.Failure)
        val error = (result as AntigravityUserInfoClient.Result.Failure).error
        assertTrue(error is QuotaError.AuthRequired)
        assertEquals(401, error.httpStatus)
    }

    @Test
    fun `fails cleanly when userinfo omits email`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("""{"name":"No Email"}""").build())

        val result = newClient().fetchIdentity("fake-token")

        assertTrue(result is AntigravityUserInfoClient.Result.Failure)
        val error = (result as AntigravityUserInfoClient.Result.Failure).error
        assertTrue(error is QuotaError.Network)
        assertEquals("antigravity_userinfo_no_email", error.diagnosticsDigest)
    }

    private fun newClient(): AntigravityUserInfoClient =
        AntigravityUserInfoClient(
            httpClient = ProviderHttpClient(),
            userInfoUrl = server.url("/oauth2/v2/userinfo").toString(),
        )
}
