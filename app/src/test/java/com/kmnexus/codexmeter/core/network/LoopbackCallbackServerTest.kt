package com.kmnexus.codexmeter.core.network

import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackCallbackServerTest {
    @Test
    fun awaitCode_returnsCode_whenStateMatches() = runBlocking {
        val server = LoopbackCallbackServer(expectedState = "state123", ioDispatcher = Dispatchers.IO)
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = sendCallback(server.port, "GET /callback?code=auth-code-xyz&state=state123 HTTP/1.1")

        val result = deferred.await()
        assertTrue(result.isSuccess)
        assertEquals("auth-code-xyz", result.getOrNull())
        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertTrue(response.contains("Referrer-Policy: no-referrer"))
    }

    @Test
    fun awaitCode_ignoresWrongStateCallback_andAcceptsRealCallbackAfterwards() = runBlocking {
        val server = LoopbackCallbackServer(expectedState = "expected", ioDispatcher = Dispatchers.IO)
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val badResponse = sendCallback(server.port, "GET /callback?code=attacker-code&state=wrong HTTP/1.1")
        val goodResponse = sendCallback(server.port, "GET /callback?code=real-code&state=expected HTTP/1.1")

        val result = deferred.await()
        assertTrue(badResponse.startsWith("HTTP/1.1 400 Bad Request"))
        assertTrue(goodResponse.startsWith("HTTP/1.1 200 OK"))
        assertTrue(result.isSuccess)
        assertEquals("real-code", result.getOrNull())
    }

    @Test
    fun awaitCode_timesOutWithoutAcceptingMismatchedState() = runBlocking {
        val server = LoopbackCallbackServer(
            expectedState = "expected",
            ioDispatcher = Dispatchers.IO,
            overallTimeoutMillis = 350L,
        )
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = sendCallback(server.port, "GET /callback?code=abc&state=attacker HTTP/1.1")

        val result = deferred.await()
        assertTrue(response.startsWith("HTTP/1.1 400 Bad Request"))
        assertTrue(result.isFailure)
        assertEquals("oauth_loopback_timeout", result.exceptionOrNull()?.message)
    }

    @Test
    fun awaitCode_failsImmediately_whenOAuthDeniedWithMatchingState() = runBlocking {
        val server = LoopbackCallbackServer(expectedState = "expected", ioDispatcher = Dispatchers.IO)
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = sendCallback(server.port, "GET /callback?error=access_denied&state=expected HTTP/1.1")

        val result = deferred.await()
        assertTrue(response.startsWith("HTTP/1.1 400 Bad Request"))
        assertTrue(result.isFailure)
        assertEquals("oauth_denied", result.exceptionOrNull()?.message)
    }

    @Test
    fun start_bindsLoopbackOnly() {
        val server = LoopbackCallbackServer(expectedState = "s")
        server.start()
        assertTrue("ephemeral port must be assigned", server.port > 0)
        assertTrue(server.redirectUri.startsWith("http://127.0.0.1:"))
        server.close()
    }

    private fun sendCallback(port: Int, requestLine: String): String = runBlocking {
        delay(80)
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().bufferedWriter().apply {
                write("$requestLine\r\n")
                write("Host: 127.0.0.1\r\n")
                write("\r\n")
                flush()
            }
            socket.getInputStream().bufferedReader().readText()
        }
    }
}
