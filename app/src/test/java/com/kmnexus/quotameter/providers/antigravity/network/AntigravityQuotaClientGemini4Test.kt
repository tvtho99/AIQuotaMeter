package com.kmnexus.quotameter.providers.antigravity.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.providers.antigravity.AntigravityTestFixtures
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravityQuotaClientGemini4Test {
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
    fun `gemini 4 production summary short-circuits without fetching available models`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(AntigravityTestFixtures.gemini4Summary)
                .build(),
        )

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        val summary = success.summary
        assertTrue(summary != null)
        // The production payload (hub 2.18+) carries the Gemini group alongside the
        // Claude/GPT group, so the client must treat it as a known summary and stop after
        // exactly two requests: no fetchAvailableModels and no retrieveUserQuota fallback.
        assertTrue(summary!!.hasKnownQuotaSummary())
        assertTrue(success.models.isEmpty())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `legacy hub 2-9-1 production summary lacks the gemini group yet still short-circuits`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(AntigravityTestFixtures.legacyHubSummary)
                .build(),
        )

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        // This is the pre-fix production shape behind GitHub issue #16: the server answers
        // hub/2.9.1 with only the Claude/GPT group. The summary still counts as known, the
        // client short-circuits, and the Gemini family never reaches the mapper.
        assertTrue(success.summary != null)
        assertTrue(success.models.isEmpty())
        assertEquals(2, server.requestCount)
    }

    private fun newClient(): AntigravityQuotaClient {
        val rootUrl = server.url("/").toString().trimEnd('/')
        return AntigravityQuotaClient(
            httpClient = ProviderHttpClient(),
            baseUrl = rootUrl,
            summaryBaseUrl = rootUrl,
        )
    }

    private fun codeAssistResponse(project: String): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """{"currentTier":{"id":"free","name":"Free"},"paidTier":{"id":"paid"},""" +
                    """"allowedTiers":[],"cloudaicompanionProject":{"value":"$project"},""" +
                    """"planInfo":{"planType":"PRO"}}""",
            )
            .build()
}
