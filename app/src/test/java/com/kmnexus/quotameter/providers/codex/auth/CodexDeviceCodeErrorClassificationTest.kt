package com.kmnexus.quotameter.providers.codex.auth

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CodexDeviceCodeErrorClassificationTest {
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
    fun `poll slow down returns slow down result instead of pending`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(400)
                .body("""{"error":"slow_down"}""")
                .build(),
        )
        val result = newClient().pollAuthorization(sampleChallenge())

        assertTrue(result is CodexDeviceCodeClient.Result.SlowDown)
    }

    @Test
    fun `poll access denied returns clear codex access denied message key`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(400)
                .body("""{"error":"access_denied"}""")
                .build(),
        )
        val result = newClient().pollAuthorization(sampleChallenge())

        assertTrue(result is CodexDeviceCodeClient.Result.Failure)
        val failure = result as CodexDeviceCodeClient.Result.Failure
        assertEquals("error_codex_access_denied", failure.error.safeMessageKey)
    }

    @Test
    fun `poll expired token returns expired result`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(400)
                .body("""{"error":{"code":"expired_token"}}""")
                .build(),
        )
        val result = newClient().pollAuthorization(sampleChallenge())

        assertTrue(result is CodexDeviceCodeClient.Result.Expired)
    }

    @Test
    fun `poll http 200 with access denied error body returns access denied failure`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body("""{"error":"authorization_denied"}""")
                .build(),
        )
        val result = newClient().pollAuthorization(sampleChallenge())

        assertTrue(result is CodexDeviceCodeClient.Result.Failure)
        val failure = result as CodexDeviceCodeClient.Result.Failure
        assertEquals("error_codex_access_denied", failure.error.safeMessageKey)
    }

    @Test
    fun `request device code 403 without cloudflare maps to device login disabled`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(403)
                .body("""{"error":{"code":"device_code_disabled"}}""")
                .build(),
        )
        val result = newClient().requestDeviceCode()

        assertTrue(result is CodexDeviceCodeClient.Result.Failure)
        val failure = result as CodexDeviceCodeClient.Result.Failure
        assertEquals("error_codex_device_login_disabled", failure.error.safeMessageKey)
    }

    private fun newClient(): CodexDeviceCodeClient =
        CodexDeviceCodeClient(
            httpClient = ProviderHttpClient(),
            userCodeEndpointUrl = server.url("/api/accounts/deviceauth/usercode").toString(),
            tokenEndpointUrl = server.url("/api/accounts/deviceauth/token").toString(),
            allowInsecureHttpForTests = true,
        )

    private fun sampleChallenge(): DeviceCodeChallenge =
        DeviceCodeChallenge(
            userCode = "ABCD-EFGH",
            deviceAuthId = "synthetic-device-auth-id",
            verificationUri = CodexOAuthConfig.DEVICE_VERIFICATION_URL,
            intervalSeconds = 5,
            expiresInSeconds = 900,
        )
}
