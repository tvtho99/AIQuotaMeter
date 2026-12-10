package com.kmnexus.quotameter.providers.antigravity.network

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.domain.refresh.QuotaError
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravityQuotaClientTest {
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
    fun `sends the resolved project in the summary request body`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(summaryResponse())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertTrue(success.summary != null)

        val loadCodeAssist = server.takeRequest()
        assertEquals("/v1internal:loadCodeAssist", loadCodeAssist.url.encodedPath)
        assertEquals("antigravity/hub/2.23.1 android/arm64", loadCodeAssist.headers["User-Agent"])
        val summary = server.takeRequest()
        assertEquals("/v1internal:retrieveUserQuotaSummary", summary.url.encodedPath)
        assertTrue(summary.body?.utf8().orEmpty().contains("\"project\":\"proj-1\""))
        assertEquals("proj-1", success.projectId)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `resolves the project through onboardUser when loadCodeAssist has none`() = runTest {
        server.enqueue(
            codeAssistResponse(
                project = null,
                allowedTiers = """[{"id":"standard","isDefault":false},{"id":"free","isDefault":true}]""",
            ),
        )
        server.enqueue(onboardResponse(project = "proj-2"))
        server.enqueue(summaryResponse())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertTrue(success.summary != null)
        assertEquals(3, server.requestCount)

        assertEquals("/v1internal:loadCodeAssist", server.takeRequest().url.encodedPath)
        val onboard = server.takeRequest()
        assertEquals("/v1internal:onboardUser", onboard.url.encodedPath)
        val onboardBody = onboard.body?.utf8().orEmpty()
        assertTrue(onboardBody.contains("\"tierId\":\"free\""))
        val summary = server.takeRequest()
        assertEquals("/v1internal:retrieveUserQuotaSummary", summary.url.encodedPath)
        assertTrue(summary.body?.utf8().orEmpty().contains("\"project\":\"proj-2\""))
    }

    @Test
    fun `returns the summary and skips fetchAvailableModels when groups carry known quota`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(summaryResponse())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertEquals("Free", success.tier)
        assertTrue(success.summary != null)
        assertTrue(success.models.isEmpty())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `falls back to fetchAvailableModels and merges retrieveUserQuota for placeholder-full models`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"missing"}""").build())
        server.enqueue(allFullAvailableModelsResponse())
        server.enqueue(mergedRetrieveQuotaResponse())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertNull(success.summary)
        assertEquals(4, server.requestCount)

        assertEquals("/v1internal:loadCodeAssist", server.takeRequest().url.encodedPath)
        assertEquals("/v1internal:retrieveUserQuotaSummary", server.takeRequest().url.encodedPath)
        assertEquals("/v1internal:fetchAvailableModels", server.takeRequest().url.encodedPath)
        assertEquals("/v1internal:retrieveUserQuota", server.takeRequest().url.encodedPath)

        val byModel = success.models.associateBy { it.modelId }
        assertEquals(setOf("gemini-4-argon", "gemini-2.5-flash", "veo-3"), byModel.keys)
        // Both endpoints know argon: bucket fraction/resetTime win, the fetchAvailableModels label stays.
        val argon = byModel.getValue("gemini-4-argon")
        assertEquals("Gemini 4 Argon", argon.label)
        assertEquals(0.42, argon.remainingFraction!!, 0.0)
        assertEquals("2026-06-01T12:00:00Z", argon.resetTime)
        // Known only to retrieveUserQuota: appended with the raw model id as its label.
        val veo = byModel.getValue("veo-3")
        assertEquals("veo-3", veo.label)
        assertEquals(0.8, veo.remainingFraction!!, 0.0)
    }

    @Test
    fun `skips verification when fetchAvailableModels reports a non-full fraction`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(summaryResponse(allDisabledGroups = true))
        server.enqueue(partialAvailableModelsResponse())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertNull(success.summary)
        assertEquals("Gemini 4 Argon", success.models.single { it.modelId == "gemini-4-argon" }.label)
        assertEquals(0.5, success.models.single { it.modelId == "gemini-4-argon" }.remainingFraction!!, 0.0)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `returns an empty model list when the verification quota reports no fractions`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"missing"}""").build())
        server.enqueue(allFullAvailableModelsResponse())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"buckets":[{"modelId":"gemini-2.5-flash","resetTime":"2026-06-01T12:00:00Z"}]}""")
                .build(),
        )

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertNull(success.summary)
        assertTrue(success.models.isEmpty())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `maps an unauthorized summary to auth required without falling back`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":"unauthorized"}""").build())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Failure)
        val error = (result as AntigravityQuotaClient.Result.Failure).error
        assertTrue(error is QuotaError.AuthRequired)
        assertEquals(401, error.httpStatus)
        assertEquals("antigravity_auth_required_401", error.diagnosticsDigest)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `returns summary without fallback when all non-disabled buckets omit remainingFraction due to depletion`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """{"groups":[{"displayName":"Gemini","buckets":[""" +
                        """{"bucketId":"5h","displayName":"Gemini Pro","resetTime":"2026-06-01T05:00:00Z"},""" +
                        """{"bucketId":"weekly","displayName":"Gemini Pro"}]}]}""",
                )
                .build(),
        )

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertTrue(success.summary != null)
        assertTrue(success.models.isEmpty())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `mergeModels maps omitted remainingFraction on depleted buckets to zero instead of placeholder or dropping`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"missing"}""").build())
        server.enqueue(allFullAvailableModelsResponse())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """{"buckets":[""" +
                        """{"modelId":"gemini-4-argon","remainingFraction":0.5,"resetTime":"2026-06-01T12:00:00Z"},""" +
                        """{"modelId":"gemini-2.5-flash","resetTime":"2026-06-01T12:00:00Z"},""" +
                        """{"modelId":"claude-sonnet-4","resetTime":"2026-06-01T12:00:00Z"}]}""",
                )
                .build(),
        )

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        val byModel = success.models.associateBy { it.modelId }
        assertEquals(setOf("gemini-4-argon", "gemini-2.5-flash", "claude-sonnet-4"), byModel.keys)
        assertEquals(0.5, byModel.getValue("gemini-4-argon").remainingFraction!!, 0.0)
        // Existing placeholder model whose bucket omitted remainingFraction must become 0.0, not 1.0.
        assertEquals(0.0, byModel.getValue("gemini-2.5-flash").remainingFraction!!, 0.0)
        // Bucket-only model whose bucket omitted remainingFraction must be kept at 0.0, not dropped.
        assertEquals(0.0, byModel.getValue("claude-sonnet-4").remainingFraction!!, 0.0)
    }

    @Test
    fun `reuses cachedProjectId without onboarding when loadCodeAssist omits project`() = runTest {
        server.enqueue(codeAssistResponse(project = null))
        server.enqueue(summaryResponse())

        val result = newClient().fetchQuota("fake-access-token", cachedProjectId = "cached-proj-9")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertEquals("cached-proj-9", success.projectId)
        assertEquals(2, server.requestCount)
        assertEquals("/v1internal:loadCodeAssist", server.takeRequest().url.encodedPath)
        val summary = server.takeRequest()
        assertEquals("/v1internal:retrieveUserQuotaSummary", summary.url.encodedPath)
        assertTrue(summary.body?.utf8().orEmpty().contains("\"project\":\"cached-proj-9\""))
    }

    @Test
    fun `falls back from daily summary base url to prod base url`() = runTest {
        val dailyServer = MockWebServer()
        dailyServer.start()
        try {
            server.enqueue(codeAssistResponse(project = "proj-1"))
            dailyServer.enqueue(MockResponse.Builder().code(503).body("""{"error":"unavailable"}""").build())
            server.enqueue(summaryResponse())

            val client = AntigravityQuotaClient(
                httpClient = ProviderHttpClient(),
                baseUrl = server.url("/").toString().trimEnd('/'),
                summaryBaseUrl = dailyServer.url("/").toString().trimEnd('/'),
            )
            val result = client.fetchQuota("fake-access-token")

            assertTrue(result is AntigravityQuotaClient.Result.Success)
            assertEquals(1, dailyServer.requestCount)
            assertEquals(2, server.requestCount)
        } finally {
            dailyServer.close()
        }
    }

    @Test
    fun `generic 403 on summary falls back to fetchAvailableModels`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(MockResponse.Builder().code(403).body("""{"error":{"message":"PERMISSION_DENIED"}}""").build())
        server.enqueue(partialAvailableModelsResponse())

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Success)
        val success = result as AntigravityQuotaClient.Result.Success
        assertNull(success.summary)
        assertEquals(0.5, success.models.single { it.modelId == "gemini-4-argon" }.remainingFraction!!, 0.0)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `google verification required 403 fails immediately without fallback`() = runTest {
        server.enqueue(codeAssistResponse(project = "proj-1"))
        server.enqueue(
            MockResponse.Builder()
                .code(403)
                .body(
                    """{"error":{"message":"Please verify your account at https://accounts.google.com/verify"}}""",
                )
                .build(),
        )

        val result = newClient().fetchQuota("fake-access-token")

        assertTrue(result is AntigravityQuotaClient.Result.Failure)
        val error = (result as AntigravityQuotaClient.Result.Failure).error
        assertTrue(error is QuotaError.AuthRequired)
        assertEquals(403, error.httpStatus)
        assertEquals(AntigravityQuotaClient.VERIFICATION_REQUIRED_DIGEST, error.diagnosticsDigest)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `parses string and id-object cloudaicompanionProject shapes without onboarding fallback`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """{"currentTier":{"id":"pro","name":"Pro"},"cloudaicompanionProject":"proj-string-1"}""",
                )
                .build(),
        )
        server.enqueue(summaryResponse())

        val stringResult = newClient().fetchQuota("fake-access-token")
        assertTrue(stringResult is AntigravityQuotaClient.Result.Success)
        assertEquals("proj-string-1", (stringResult as AntigravityQuotaClient.Result.Success).projectId)
        assertEquals("Pro", stringResult.tier)
        assertEquals(2, server.requestCount)

        server.enqueue(codeAssistResponse(project = null, allowedTiers = """[{"id":"free","isDefault":true}]"""))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"response":{"cloudaicompanionProject":{"id":"proj-id-2"}}}""")
                .build(),
        )
        server.enqueue(summaryResponse())

        val idObjectResult = newClient().fetchQuota("fake-access-token")
        assertTrue(idObjectResult is AntigravityQuotaClient.Result.Success)
        assertEquals("proj-id-2", (idObjectResult as AntigravityQuotaClient.Result.Success).projectId)
    }

    private fun newClient(): AntigravityQuotaClient {
        val rootUrl = server.url("/").toString().trimEnd('/')
        return AntigravityQuotaClient(
            httpClient = ProviderHttpClient(),
            baseUrl = rootUrl,
            summaryBaseUrl = rootUrl,
        )
    }

    private fun codeAssistResponse(project: String?, allowedTiers: String = "[]"): MockResponse {
        val projectField = project?.let { "\"cloudaicompanionProject\":{\"value\":\"$it\"}," } ?: ""
        return MockResponse.Builder()
            .code(200)
            .body(
                """{"currentTier":{"id":"free","name":"Free"},"paidTier":{"id":"paid"},""" +
                    """"allowedTiers":$allowedTiers,${projectField}"planInfo":{"planType":"PRO"}}""",
            )
            .build()
    }

    private fun onboardResponse(project: String): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body("""{"response":{"cloudaicompanionProject":{"value":"$project"}}}""")
            .build()

    private fun summaryResponse(allDisabledGroups: Boolean = false): MockResponse {
        val disabledField = if (allDisabledGroups) ""","disabled":true""" else ""
        return MockResponse.Builder()
            .code(200)
            .body(
                """{"groups":[{"displayName":"Gemini","buckets":[""" +
                    """{"bucketId":"5h","displayName":"Gemini Pro","remainingFraction":0.5$disabledField}]}]}""",
            )
            .build()
    }

    private fun allFullAvailableModelsResponse(): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """{"models":{""" +
                    """"gemini-4-argon":{"displayName":"Gemini 4 Argon","quotaInfo":{"remainingFraction":1.0,""" +
                    """"resetTime":"2026-06-02T00:00:00Z"}},""" +
                    """"gemini-2.5-flash":{"quotaInfo":{"remainingFraction":1.0}}}}""",
            )
            .build()

    private fun partialAvailableModelsResponse(): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """{"models":{""" +
                    """"gemini-4-argon":{"displayName":"Gemini 4 Argon","quotaInfo":{"remainingFraction":0.5}}}}""",
            )
            .build()

    private fun mergedRetrieveQuotaResponse(): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """{"buckets":[""" +
                    """{"modelId":"gemini-4-argon","remainingFraction":0.42,"resetTime":"2026-06-01T12:00:00Z"},""" +
                    """{"modelId":"veo-3","remainingFraction":0.8,"resetTime":"2026-06-03T00:00:00Z"}]}""",
            )
            .build()
}
