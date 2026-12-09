package com.kmnexus.quotameter.providers.antigravity

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.data.secure.EncryptedPayload
import com.kmnexus.quotameter.data.secure.FakeSecureSessionStore
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityQuotaClient
import com.kmnexus.quotameter.providers.antigravity.session.AntigravitySessionPayload
import com.kmnexus.quotameter.providers.common.auth.OAuthTokenClient
import com.kmnexus.quotameter.refresh.ProviderRefreshResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravityRefreshProviderTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private val fixedClock = Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC)
    private val passthroughCipher = object : PayloadCipher {
        override fun encrypt(plaintext: ByteArray): EncryptedPayload =
            EncryptedPayload(ciphertext = plaintext, nonce = byteArrayOf(1, 2, 3))

        override fun decrypt(ciphertext: ByteArray, nonce: ByteArray): ByteArray = ciphertext
    }

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `refreshes expired token and persists newly discovered projectId using updated envelope`() = runTest {
        val sessionStore = FakeSecureSessionStore()
        val account = antigravityAccount("antigravity-1", "alice@gmail.com")
        saveSession(
            sessionStore = sessionStore,
            account = account,
            payload = AntigravitySessionPayload(
                accessToken = "expired-token",
                refreshToken = "rt-1",
                tokenExpiresAtEpochSeconds = fixedClock.instant().epochSecond - 10,
                projectId = null,
                accountEmail = "alice@gmail.com",
            ),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"access_token":"fresh-token","expires_in":3600}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"currentTier":{"id":"pro","name":"Pro"},"cloudaicompanionProject":{"value":"proj-new"}}""")
                .build(),
        )
        server.enqueue(summaryResponse(remaining = 0.8))

        val result = newProvider(sessionStore).refresh(account, RefreshTrigger.Manual)

        assertTrue(result is ProviderRefreshResult.Success)
        val storedEnvelope = sessionStore.load("antigravity", account.localAccountId.value)!!
        val storedPayload = json.decodeFromString<AntigravitySessionPayload>(
            storedEnvelope.payloadCiphertext.decodeToString(),
        )
        assertEquals("fresh-token", storedPayload.accessToken)
        assertEquals("rt-1", storedPayload.refreshToken)
        assertEquals("proj-new", storedPayload.projectId)
        assertEquals("Pro", storedPayload.planTier)
    }

    @Test
    fun `two antigravity accounts refresh independently with isolated sessions`() = runTest {
        val sessionStore = FakeSecureSessionStore()
        val alice = antigravityAccount("antigravity-alice", "alice@gmail.com")
        val bob = antigravityAccount("antigravity-bob", "bob@gmail.com")
        saveSession(
            sessionStore,
            alice,
            AntigravitySessionPayload(
                accessToken = "token-alice",
                refreshToken = "rt-alice",
                tokenExpiresAtEpochSeconds = fixedClock.instant().epochSecond + 3600,
                projectId = "proj-alice",
                accountEmail = "alice@gmail.com",
            ),
        )
        saveSession(
            sessionStore,
            bob,
            AntigravitySessionPayload(
                accessToken = "token-bob",
                refreshToken = "rt-bob",
                tokenExpiresAtEpochSeconds = fixedClock.instant().epochSecond + 3600,
                projectId = "proj-bob",
                accountEmail = "bob@gmail.com",
            ),
        )
        val provider = newProvider(sessionStore)

        server.enqueue(MockResponse.Builder().code(200).body("""{"currentTier":{"name":"Pro"}}""").build())
        server.enqueue(summaryResponse(remaining = 0.9))
        val aliceResult = provider.refresh(alice, RefreshTrigger.Periodic)

        server.enqueue(MockResponse.Builder().code(200).body("""{"currentTier":{"name":"Free"}}""").build())
        server.enqueue(summaryResponse(remaining = 0.2))
        val bobResult = provider.refresh(bob, RefreshTrigger.Periodic)

        assertTrue(aliceResult is ProviderRefreshResult.Success)
        assertTrue(bobResult is ProviderRefreshResult.Success)
        val aliceSnapshot = (aliceResult as ProviderRefreshResult.Success).snapshot
        val bobSnapshot = (bobResult as ProviderRefreshResult.Success).snapshot
        assertEquals(alice.localAccountId, aliceSnapshot.localAccountId)
        assertEquals(bob.localAccountId, bobSnapshot.localAccountId)
        assertEquals(9, aliceSnapshot.windows.single().usedPercent)
        assertEquals(80, bobSnapshot.windows.single().usedPercent)

        assertEquals("Bearer token-alice", server.takeRequest().headers["Authorization"])
        val aliceSummaryReq = server.takeRequest()
        assertTrue(aliceSummaryReq.body?.utf8().orEmpty().contains("\"project\":\"proj-alice\""))
        assertEquals("Bearer token-bob", server.takeRequest().headers["Authorization"])
        val bobSummaryReq = server.takeRequest()
        assertTrue(bobSummaryReq.body?.utf8().orEmpty().contains("\"project\":\"proj-bob\""))
    }

    private fun newProvider(sessionStore: FakeSecureSessionStore): AntigravityRefreshProvider {
        val rootUrl = server.url("/").toString().trimEnd('/')
        val httpClient = ProviderHttpClient()
        return AntigravityRefreshProvider(
            client = AntigravityQuotaClient(httpClient = httpClient, baseUrl = rootUrl, summaryBaseUrl = rootUrl),
            tokenClient = OAuthTokenClient(
                httpClient = httpClient,
                tokenEndpoint = "$rootUrl/oauth/token",
                clientId = "client-id",
                clientSecret = "client-secret",
            ),
            sessionStore = sessionStore,
            payloadCipher = passthroughCipher,
            clock = fixedClock,
        )
    }

    private suspend fun saveSession(
        sessionStore: FakeSecureSessionStore,
        account: ProviderAccount,
        payload: AntigravitySessionPayload,
    ) {
        sessionStore.save(
            ProviderSessionEnvelope(
                providerId = "antigravity",
                localAccountId = account.localAccountId.value,
                providerAccountId = account.providerAccountId?.value,
                schemaVersion = 1,
                payloadCiphertext = json.encodeToString(AntigravitySessionPayload.serializer(), payload)
                    .encodeToByteArray(),
                payloadNonce = byteArrayOf(1, 2),
                createdAt = "2026-06-01T00:00:00Z",
                updatedAt = "2026-06-01T00:00:00Z",
            ),
        )
    }

    private fun antigravityAccount(localId: String, email: String): ProviderAccount =
        ProviderAccount.createNew(
            localAccountId = LocalAccountId(localId),
            providerId = ProviderId("antigravity"),
            providerAccountId = ProviderAccountId("sha256:$localId"),
            displayName = email,
            now = fixedClock.instant(),
        )

    private fun summaryResponse(remaining: Double): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """{"groups":[{"displayName":"Gemini","buckets":[""" +
                    """{"bucketId":"5h","displayName":"Gemini Pro","remainingFraction":$remaining}]}]}""",
            )
            .build()
}
