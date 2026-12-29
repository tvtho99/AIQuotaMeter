package com.kmnexus.quotameter.providers.claude.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.data.secure.EncryptedPayload
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.claude.network.ClaudeUsageClient
import com.kmnexus.quotameter.providers.common.auth.OAuthTokenClient
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class ClaudeLoopbackExchangeTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `loopback exchange sends code state redirect_uri and code_verifier in JSON body`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .setBody("""{"error":"invalid_grant"}"""),
        )
        val httpClient = ProviderHttpClient(OkHttpClient())
        val tokenClient = OAuthTokenClient(
            httpClient = httpClient,
            tokenEndpoint = server.url("/v1/oauth/token").toString(),
            clientId = "9d1c250a-e61b-44d9-88ed-5944d1962f5e",
            diagnosticsPrefix = "claude_oauth",
            useJsonBody = true,
            userAgent = "claude-cli/2.1.0 (external, cli)",
        )
        val usageClient = ClaudeUsageClient(httpClient)
        val cipher = object : PayloadCipher {
            override fun encrypt(plaintext: ByteArray) = EncryptedPayload(plaintext, ByteArray(12))
            override fun decrypt(ciphertext: ByteArray, nonce: ByteArray) = ciphertext
        }
        val importer = ClaudeSessionImporter(
            tokenClient = tokenClient,
            client = usageClient,
            payloadCipher = cipher,
            clock = Clock.fixed(Instant.parse("2026-12-29T12:00:00Z"), ZoneOffset.UTC),
        )
        val account = ProviderAccount(
            localAccountId = LocalAccountId("local-1"),
            providerId = ProviderId("claude"),
            providerAccountId = null,
            displayName = "Claude",
            avatarInitial = "C",
            avatarColorKey = "accent",
            status = AccountStatus.Active,
            createdAt = Instant.parse("2026-12-29T12:00:00Z"),
            updatedAt = Instant.parse("2026-12-29T12:00:00Z"),
            lastSuccessfulRefreshAt = null,
        )

        importer.importFromOAuthPkce(
            code = "auth-code-123#state-xyz",
            verifier = "verifier-abc",
            redirectUri = "http://localhost:45678/callback",
            account = account,
        )

        val recorded = server.takeRequest()
        val body = Json.parseToJsonElement(recorded.body.readUtf8()).jsonObject
        assertEquals("auth-code-123", body["code"]?.jsonPrimitive?.content)
        assertEquals("state-xyz", body["state"]?.jsonPrimitive?.content)
        assertEquals("http://localhost:45678/callback", body["redirect_uri"]?.jsonPrimitive?.content)
        assertEquals("verifier-abc", body["code_verifier"]?.jsonPrimitive?.content)
    }
}
