package com.kmnexus.quotameter.providers.antigravity.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.domain.refresh.QuotaError
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravityQuotaClientErrorTest {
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
    fun `rate limited 429 on loadCodeAssist fails immediately without cascading`() = runTest {
        server.enqueue(MockResponse.Builder().code(429).body("""{"error":"rate limited"}""").build())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Failure)
        val error = (result as AntigravityQuotaClient.Result.Failure).error
        assertTrue(error is QuotaError.Network)
        assertEquals("antigravity_rate_limited_429", error.diagnosticsDigest)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `rate limited 429 on summary stops fallback to second base url`() = runTest {
        val dailyServer = MockWebServer()
        dailyServer.start()
        try {
            server.enqueue(codeAssistResponse(project = "proj-1"))
            dailyServer.enqueue(MockResponse.Builder().code(429).body("""{"error":"rate limited"}""").build())

            val client = AntigravityQuotaClient(
                httpClient = ProviderHttpClient(),
                baseUrl = server.url("/").toString().trimEnd('/'),
                summaryBaseUrl = dailyServer.url("/").toString().trimEnd('/'),
            )
            val result = client.fetchQuota("fake-access-token")

            assertTrue(result is AntigravityQuotaClient.Result.Failure)
            val error = (result as AntigravityQuotaClient.Result.Failure).error
            assertTrue(error is QuotaError.Network)
            assertEquals("antigravity_rate_limited_429", error.diagnosticsDigest)
            assertEquals(1, dailyServer.requestCount)
            assertEquals(1, server.requestCount)
        } finally {
            dailyServer.close()
        }
    }

    @Test
    fun `generic 403 on retrieveUserQuota returns network error instead of auth required`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(MockResponse.Builder().code(403).body("""{"error":{"message":"PERMISSION_DENIED"}}""").build())
        server.enqueue(MockResponse.Builder().code(403).body("""{"error":{"message":"PERMISSION_DENIED"}}""").build())
        server.enqueue(MockResponse.Builder().code(403).body("""{"error":{"message":"PERMISSION_DENIED"}}""").build())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Failure)
        val error = (result as AntigravityQuotaClient.Result.Failure).error
        assertTrue(error is QuotaError.Network)
        assertEquals("antigravity_permission_denied_403", error.diagnosticsDigest)
    }

    private fun newClient(): AntigravityQuotaClient {
        val rootUrl = server.url("/").toString().trimEnd('/')
        return AntigravityQuotaClient(
            httpClient = ProviderHttpClient(),
            baseUrl = rootUrl,
            summaryBaseUrl = rootUrl,
        )
    }

    private fun codeAssistResponse(project: String?): MockResponse {
        val projectField = project?.let { "\"cloudaicompanionProject\":{\"value\":\"$it\"}," } ?: ""
        return MockResponse.Builder()
            .code(200)
            .body(
                """{"currentTier":{"id":"free","name":"Free"},"paidTier":{"id":"paid"},""" +
                    """"allowedTiers":[],${projectField}"planInfo":{"planType":"PRO"}}""",
            )
            .build()
    }
}
