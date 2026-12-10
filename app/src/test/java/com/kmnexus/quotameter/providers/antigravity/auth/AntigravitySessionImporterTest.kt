package com.kmnexus.quotameter.providers.antigravity.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.data.secure.EncryptedPayload
import com.kmnexus.quotameter.data.secure.FakeSecureSessionStore
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityQuotaClient
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityUserInfoClient
import com.kmnexus.quotameter.providers.antigravity.network.antigravityAccountKey
import com.kmnexus.quotameter.providers.antigravity.session.AntigravitySessionPayload
import com.kmnexus.quotameter.providers.common.auth.OAuthTokenClient
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AntigravitySessionImporterTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private val fixedClock = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC)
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
    fun `imports distinct google accounts with normalized email display name and deterministic account key`() =
        runTest {
        val importer = newImporter()

        enqueueSuccessfulImport(email = "Alice@Gmail.COM", project = "proj-alice", refreshToken = "rt-alice")
        val alice = importer.importFromOAuthPkce(
            code = "code-a",
            verifier = "ver-a",
            redirectUri = "http://127.0.0.1:1234/callback",
            account = provisionalAccount("antigravity-a"),
        ).getOrThrow()

        enqueueSuccessfulImport(email = "bob@gmail.com", project = "proj-bob", refreshToken = "rt-bob")
        val bob = importer.importFromOAuthPkce(
            code = "code-b",
            verifier = "ver-b",
            redirectUri = "http://127.0.0.1:1235/callback",
            account = provisionalAccount("antigravity-b"),
        ).getOrThrow()

        assertEquals("alice@gmail.com", alice.resolvedDisplayName)
        assertEquals(antigravityAccountKey("alice@gmail.com"), alice.resolvedProviderAccountId?.value)
        assertEquals("bob@gmail.com", bob.resolvedDisplayName)
        assertEquals(antigravityAccountKey("bob@gmail.com"), bob.resolvedProviderAccountId?.value)
        assertNotEquals(alice.resolvedProviderAccountId, bob.resolvedProviderAccountId)

        val alicePayload = json.decodeFromString<AntigravitySessionPayload>(
            alice.sessionEnvelope.payloadCiphertext.decodeToString(),
        )
        assertEquals("proj-alice", alicePayload.projectId)
        assertEquals("alice@gmail.com", alicePayload.accountEmail)
        assertEquals("rt-alice", alicePayload.refreshToken)
    }

    @Test
    fun `preserves previous refresh token and project id when google omits refresh token`() = runTest {
        val sessionStore = FakeSecureSessionStore()
        val aliceKey = antigravityAccountKey("alice@gmail.com")
        val existingPayload = AntigravitySessionPayload(
            accessToken = "old-access",
            refreshToken = "kept-refresh-token",
            projectId = "cached-proj-1",
            accountEmail = "alice@gmail.com",
        )
        sessionStore.save(
            ProviderSessionEnvelope(
                providerId = "antigravity",
                localAccountId = "antigravity-existing",
                providerAccountId = aliceKey,
                schemaVersion = 1,
                payloadCiphertext = json.encodeToString(AntigravitySessionPayload.serializer(), existingPayload)
                    .encodeToByteArray(),
                payloadNonce = byteArrayOf(1),
                createdAt = "2026-05-01T00:00:00Z",
                updatedAt = "2026-05-01T00:00:00Z",
            ),
        )
        val importer = newImporter(
            sessionStore = sessionStore,
            existingLookup = ExistingAntigravityAccountLookup { _, providerAccountId ->
                if (providerAccountId == aliceKey) "antigravity-existing" else null
            },
        )
        enqueueSuccessfulImport(email = "alice@gmail.com", project = null, refreshToken = null)

        val imported = importer.importFromOAuthPkce(
            code = "code-2",
            verifier = "ver-2",
            redirectUri = "http://127.0.0.1:1236/callback",
            account = provisionalAccount("antigravity-provisional"),
        ).getOrThrow()

        val payload = json.decodeFromString<AntigravitySessionPayload>(
            imported.sessionEnvelope.payloadCiphertext.decodeToString(),
        )
        assertEquals("kept-refresh-token", payload.refreshToken)
        assertEquals("cached-proj-1", payload.projectId)
    }

    @Test
    fun `falls back to id token email claim when userinfo returns non-auth error`() = runTest {
        val idToken = fakeJwt("""{"email":"fallback@example.com","name":"Fallback"}""")
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"access_token":"at-1","refresh_token":"rt-1","expires_in":3600,"id_token":"$idToken"}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(503).body("""{"error":"unavailable"}""").build())
        server.enqueue(codeAssistResponse(project = "proj-fb"))
        server.enqueue(summaryResponse())

        val imported = newImporter().importFromOAuthPkce(
            code = "code-fb",
            verifier = "ver-fb",
            redirectUri = "http://127.0.0.1:1237/callback",
            account = provisionalAccount("antigravity-fb"),
        ).getOrThrow()

        assertEquals("fallback@example.com", imported.resolvedDisplayName)
        assertEquals(antigravityAccountKey("fallback@example.com"), imported.resolvedProviderAccountId?.value)
    }

    @Test
    fun `maps google verification 403 to dedicated safe importer error key`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"access_token":"at-1","refresh_token":"rt-1","expires_in":3600}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("""{"email":"verify@gmail.com"}""").build())
        server.enqueue(codeAssistResponse(project = "proj-v"))
        server.enqueue(
            MockResponse.Builder()
                .code(403)
                .body(
                    """{"error":{"message":"Please verify your account at https://accounts.google.com/verify"}}""",
                )
                .build(),
        )

        val result = newImporter().importFromOAuthPkce(
            code = "code-v",
            verifier = "ver-v",
            redirectUri = "http://127.0.0.1:1238/callback",
            account = provisionalAccount("antigravity-v"),
        )

        assertTrue(result.isFailure)
        assertEquals("antigravity_verification_required", result.exceptionOrNull()?.message)
    }

    @Test
    fun `maps missing client secret 400 to dedicated not configured error key`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(400)
                .body("""{"error":"invalid_request","error_description":"client_secret is missing."}""")
                .build(),
        )

        val result = newImporter().importFromOAuthPkce(
            code = "code-missing-secret",
            verifier = "ver-missing-secret",
            redirectUri = "http://127.0.0.1:1239/callback",
            account = provisionalAccount("antigravity-ms"),
        )

        assertTrue(result.isFailure)
        assertEquals("antigravity_oauth_not_configured", result.exceptionOrNull()?.message)
    }

    @Test
    fun `maps invalid client 401 to dedicated not configured error key`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(401)
                .body("""{"error":"invalid_client","error_description":"Unauthorized"}""")
                .build(),
        )

        val result = newImporter().importFromOAuthPkce(
            code = "code-bad-secret",
            verifier = "ver-bad-secret",
            redirectUri = "http://127.0.0.1:1240/callback",
            account = provisionalAccount("antigravity-ic"),
        )

        assertTrue(result.isFailure)
        assertEquals("antigravity_oauth_not_configured", result.exceptionOrNull()?.message)
    }

    @Test
    fun `preserves safe diagnostic digest on network failure during sign-in`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"access_token":"at-1","refresh_token":"rt-1","expires_in":3600}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("""{"email":"net@gmail.com"}""").build())
        server.enqueue(codeAssistResponse(project = "proj-n"))
        server.enqueue(MockResponse.Builder().code(500).body("""{"error":"down"}""").build())
        server.enqueue(MockResponse.Builder().code(400).body("""{"error":"bad_project"}""").build())

        val result = newImporter().importFromOAuthPkce(
            code = "code-net",
            verifier = "ver-net",
            redirectUri = "http://127.0.0.1:1241/callback",
            account = provisionalAccount("antigravity-net"),
        )

        assertTrue(result.isFailure)
        assertEquals("antigravity_sign_in_network:antigravity_http_400", result.exceptionOrNull()?.message)
    }

    @Test
    fun `preserves safe diagnostic digest when userinfo fails without id token fallback`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"access_token":"at-1","refresh_token":"rt-1","expires_in":3600}""")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(503).body("""{"error":"unavailable"}""").build())

        val result = newImporter().importFromOAuthPkce(
            code = "code-ui-fail",
            verifier = "ver-ui-fail",
            redirectUri = "http://127.0.0.1:1242/callback",
            account = provisionalAccount("antigravity-ui-fail"),
        )

        assertTrue(result.isFailure)
        assertEquals("antigravity_sign_in_network:antigravity_userinfo_http_503", result.exceptionOrNull()?.message)
    }

    private fun newImporter(
        sessionStore: FakeSecureSessionStore? = null,
        existingLookup: ExistingAntigravityAccountLookup? = null,
    ): AntigravitySessionImporter {
        val rootUrl = server.url("/").toString().trimEnd('/')
        val httpClient = ProviderHttpClient()
        return AntigravitySessionImporter(
            tokenClient = OAuthTokenClient(
                httpClient = httpClient,
                tokenEndpoint = "$rootUrl/oauth/token",
                clientId = "client-id",
                clientSecret = "client-secret",
            ),
            client = AntigravityQuotaClient(
                httpClient = httpClient,
                baseUrl = rootUrl,
                summaryBaseUrl = rootUrl,
            ),
            payloadCipher = passthroughCipher,
            userInfoClient = AntigravityUserInfoClient(
                httpClient = httpClient,
                userInfoUrl = "$rootUrl/oauth2/v2/userinfo",
            ),
            sessionStore = sessionStore,
            existingAccountLookup = existingLookup,
            clock = fixedClock,
        )
    }

    private fun enqueueSuccessfulImport(email: String, project: String?, refreshToken: String?) {
        val refreshField = refreshToken?.let { ""","refresh_token":"$it"""" }.orEmpty()
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"access_token":"at-$email","expires_in":3600$refreshField}""")
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"email":"$email"}""")
                .build(),
        )
        server.enqueue(codeAssistResponse(project = project))
        server.enqueue(summaryResponse())
    }

    private fun codeAssistResponse(project: String?): MockResponse {
        val projectField = project?.let { """"cloudaicompanionProject":{"value":"$it"},""" }.orEmpty()
        return MockResponse.Builder()
            .code(200)
            .body("""{"currentTier":{"id":"free","name":"Free"},$projectField"allowedTiers":[]}""")
            .build()
    }

    private fun summaryResponse(): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """{"groups":[{"displayName":"Gemini","buckets":[""" +
                    """{"bucketId":"5h","displayName":"Gemini Pro","remainingFraction":0.75}]}]}""",
            )
            .build()

    private fun provisionalAccount(localId: String): ProviderAccount =
        ProviderAccount.createNew(
            localAccountId = LocalAccountId(localId),
            providerId = ProviderId("antigravity"),
            providerAccountId = null,
            displayName = "Antigravity",
            now = fixedClock.instant(),
        )

    private fun fakeJwt(payloadJson: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"RS256"}""".toByteArray())
        val payload = encoder.encodeToString(payloadJson.toByteArray())
        return "$header.$payload.sig"
    }
}
