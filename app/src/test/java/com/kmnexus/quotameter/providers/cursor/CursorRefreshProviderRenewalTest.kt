package com.kmnexus.quotameter.providers.cursor

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.data.secure.EncryptedPayload
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.domain.refresh.RefreshTrigger
import com.kmnexus.quotameter.providers.cursor.auth.CursorSessionRenewer
import com.kmnexus.quotameter.providers.cursor.network.CursorUsageClient
import com.kmnexus.quotameter.providers.cursor.session.CursorSessionPayload
import com.kmnexus.quotameter.refresh.ProviderRefreshResult
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CursorRefreshProviderRenewalTest {
    private lateinit var server: MockWebServer
    private val json = Json { ignoreUnknownKeys = true }
    private val now = Instant.ofEpochSecond(1_700_090_000L)
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val cipher = object : PayloadCipher {
        override fun encrypt(plaintext: ByteArray) = EncryptedPayload(plaintext, ByteArray(12))
        override fun decrypt(ciphertext: ByteArray, nonce: ByteArray) = ciphertext
    }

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
    fun `renewed session is persisted before usage fetch and replaced session fails safely`() = runBlocking {
        val oldJwt = makeJwt("user_01CUR", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)
        val newJwt = makeJwt("user_01CUR", iatSec = 1_700_090_000L, expSec = 1_700_900_000L)
        val store = InMemorySessionStore(encodeEnvelope("user_01CUR%3A%3A$oldJwt"))
        val events = mutableListOf<String>()
        store.onReplace = { events += "saved" }
        val httpClient = ProviderHttpClient(OkHttpClient())
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"$newJwt"}"""))
        val usageClient = fakeUsageClient(events)
        val provider = CursorRefreshProvider(
            client = usageClient,
            sessionStore = store,
            payloadCipher = cipher,
            clock = clock,
            sessionRenewer = CursorSessionRenewer(httpClient, server.url("/oauth/token").toString()),
        )

        // When replaceIfMatches returns false (replaced/deleted meanwhile), refresh stops before usage fetch.
        store.allowReplace = false
        val replacedResult = provider.refresh(account(), RefreshTrigger.Manual)
        assertTrue(replacedResult is ProviderRefreshResult.Failure)
        assertEquals(
            "cursor_refresh_session_save_failed",
            ((replacedResult as ProviderRefreshResult.Failure).error as QuotaError.Network).diagnosticsDigest,
        )
        assertEquals(listOf("saved"), events)

        // When replaceIfMatches succeeds, new session is saved before usage fetch runs.
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"access_token":"$newJwt"}"""))
        store.allowReplace = true
        provider.refresh(account(), RefreshTrigger.Manual)
        assertEquals(listOf("saved", "saved", "usage"), events)
        val savedPayload = json.decodeFromString<CursorSessionPayload>(
            store.load("cursor", "local-cursor")!!.payloadCiphertext.decodeToString(),
        )
        assertEquals("user_01CUR%3A%3A$newJwt", savedPayload.cookieValue)
    }

    @Test
    fun `shouldLogout returns AuthRequired immediately`() = runBlocking {
        val oldJwt = makeJwt("user_01OUT", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)
        val store = InMemorySessionStore(encodeEnvelope("user_01OUT%3A%3A$oldJwt"))
        val httpClient = ProviderHttpClient(OkHttpClient())
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"shouldLogout":true}"""))
        val provider = CursorRefreshProvider(
            client = CursorUsageClient(httpClient),
            sessionStore = store,
            payloadCipher = cipher,
            clock = clock,
            sessionRenewer = CursorSessionRenewer(httpClient, server.url("/oauth/token").toString()),
        )

        val result = provider.refresh(account(), RefreshTrigger.Manual)
        assertTrue(result is ProviderRefreshResult.Failure)
        val error = (result as ProviderRefreshResult.Failure).error
        assertTrue(error is QuotaError.AuthRequired)
        assertEquals("cursor_session_ended", (error as QuotaError.AuthRequired).diagnosticsDigest)
    }

    @Test
    fun `network failure during renewal keeps old session token without failing refresh in renewal step`() =
        runBlocking {
            val oldJwt = makeJwt("user_01NET", iatSec = 1_700_000_000L, expSec = 1_700_100_000L)
            val store = InMemorySessionStore(encodeEnvelope("user_01NET%3A%3A$oldJwt"))
            val httpClient = ProviderHttpClient(OkHttpClient())
            server.enqueue(MockResponse().setResponseCode(503))
            val events = mutableListOf<String>()
            val provider = CursorRefreshProvider(
                client = fakeUsageClient(events),
                sessionStore = store,
                payloadCipher = cipher,
                clock = clock,
                sessionRenewer = CursorSessionRenewer(httpClient, server.url("/oauth/token").toString()),
            )

            val result = provider.refresh(account(), RefreshTrigger.Manual)
            assertEquals(listOf("usage"), events)
            val digest = (result as? ProviderRefreshResult.Failure)?.error?.diagnosticsDigest.orEmpty()
            assertTrue(digest != "cursor_session_ended" && digest != "cursor_refresh_session_save_failed")
            val savedPayload = json.decodeFromString<CursorSessionPayload>(
                store.load("cursor", "local-cursor")!!.payloadCiphertext.decodeToString(),
            )
            assertEquals("user_01NET%3A%3A$oldJwt", savedPayload.cookieValue)
        }

    private fun fakeUsageClient(events: MutableList<String>): CursorUsageClient {
        val interceptorClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                events += "usage"
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return CursorUsageClient(ProviderHttpClient(interceptorClient))
    }

    private fun account(): ProviderAccount = ProviderAccount(
        localAccountId = LocalAccountId("local-cursor"),
        providerId = ProviderId("cursor"),
        providerAccountId = null,
        displayName = "Cursor",
        avatarInitial = "C",
        avatarColorKey = "accent",
        status = AccountStatus.Active,
        createdAt = now,
        updatedAt = now,
        lastSuccessfulRefreshAt = null,
    )

    private fun encodeEnvelope(cookieValue: String): ProviderSessionEnvelope = ProviderSessionEnvelope(
        providerId = "cursor",
        localAccountId = "local-cursor",
        providerAccountId = null,
        schemaVersion = 1,
        payloadCiphertext = json.encodeToString(
            CursorSessionPayload.serializer(),
            CursorSessionPayload(cookieValue),
        ).encodeToByteArray(),
        payloadNonce = ByteArray(12),
        createdAt = now.toString(),
        updatedAt = now.toString(),
    )

    private fun makeJwt(userId: String, iatSec: Long, expSec: Long): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = encoder.encodeToString(
            """{"sub":"auth0|$userId","type":"session","iat":$iatSec,"exp":$expSec}""".toByteArray(Charsets.UTF_8),
        )
        return "$header.$payload.sig"
    }

    private class InMemorySessionStore(
        private var current: ProviderSessionEnvelope?,
    ) : SecureSessionStore {
        var allowReplace: Boolean = true
        var onReplace: (() -> Unit)? = null

        override suspend fun save(envelope: ProviderSessionEnvelope) {
            current = envelope
        }

        override suspend fun load(providerId: String, localAccountId: String): ProviderSessionEnvelope? =
            current?.takeIf { it.providerId == providerId && it.localAccountId == localAccountId }

        override suspend fun replaceIfMatches(
            expected: ProviderSessionEnvelope,
            replacement: ProviderSessionEnvelope,
        ): Boolean {
            onReplace?.invoke()
            return if (allowReplace && current == expected) {
                current = replacement
                true
            } else {
                false
            }
        }

        override suspend fun delete(providerId: String, localAccountId: String) {
            if (current?.providerId == providerId && current?.localAccountId == localAccountId) {
                current = null
            }
        }
    }
}
