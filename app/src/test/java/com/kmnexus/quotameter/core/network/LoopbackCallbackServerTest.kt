package com.kmnexus.quotameter.core.network

import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun awaitCode_redirectsToReturnUriAndDrainsBrowserHeaders() = runBlocking {
        val returnUri = "com.kmnexus.quotameter://oauth/return"
        val server = LoopbackCallbackServer(
            expectedState = "state-redirect",
            ioDispatcher = Dispatchers.IO,
            returnUri = returnUri,
        )
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = sendFullBrowserCallback(
            port = server.port,
            requestLine = "GET /callback?state=state-redirect&code=auth-code-99&scope=email HTTP/1.1",
        )

        val result = deferred.await()
        assertTrue(result.isSuccess)
        assertEquals("auth-code-99", result.getOrNull())
        assertTrue(response.startsWith("HTTP/1.1 302 Found"))
        assertTrue(response.contains("Location: $returnUri"))
        assertTrue(response.contains("Referrer-Policy: no-referrer"))
        assertTrue(response.contains("href=\"$returnUri\""))
    }

    @Test
    fun awaitCode_acceptsCallbackConcurrentlyWhileIdlePreconnectSocketRemainsOpen() = runBlocking {
        val server = LoopbackCallbackServer(
            expectedState = "state-concurrent",
            ioDispatcher = Dispatchers.IO,
            clientReadTimeoutMillis = 5_000,
        )
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        delay(80)
        // Simulate Chrome speculative preconnect socket held open with no bytes sent.
        val idlePreconnect = Socket("127.0.0.1", server.port)
        try {
            val response = sendFullBrowserCallback(
                port = server.port,
                requestLine = "GET /callback?code=fast-code&state=state-concurrent HTTP/1.1",
            )
            val result = deferred.await()
            assertTrue(result.isSuccess)
            assertEquals("fast-code", result.getOrNull())
            assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        } finally {
            idlePreconnect.close()
        }
    }

    @Test
    fun awaitCode_ignoresUnsafeReturnUriAndRespondsWithPlainHtml() = runBlocking {
        val server = LoopbackCallbackServer(
            expectedState = "state-unsafe",
            ioDispatcher = Dispatchers.IO,
            returnUri = "com.kmnexus.quotameter://oauth/return\r\nX-Injected: bad",
        )
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = sendCallback(server.port, "GET /callback?code=safe-code&state=state-unsafe HTTP/1.1")

        val result = deferred.await()
        assertTrue(result.isSuccess)
        assertEquals("safe-code", result.getOrNull())
        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertFalse(response.contains("Location:"))
        assertFalse(response.contains("X-Injected"))
    }

    @Test
    fun awaitCode_escapesAmpersandsInHtmlFallbackHrefWhileKeepingLocationHeaderIntact() = runBlocking {
        val returnUri = "com.kmnexus.quotameter://oauth/return?from=browser&step=1"
        val server = LoopbackCallbackServer(
            expectedState = "state-amp",
            ioDispatcher = Dispatchers.IO,
            returnUri = returnUri,
        )
        server.start()
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = sendCallback(server.port, "GET /callback?code=amp-code&state=state-amp HTTP/1.1")

        val result = deferred.await()
        assertTrue(result.isSuccess)
        assertEquals("amp-code", result.getOrNull())
        assertTrue(response.contains("Location: $returnUri\r\n"))
        assertTrue(response.contains("href=\"com.kmnexus.quotameter://oauth/return?from=browser&amp;step=1\""))
    }

    @Test
    fun awaitCode_acceptsLocalhostHostHeaderAndUsesConfiguredRedirectHost() = runBlocking {
        val server = LoopbackCallbackServer(
            expectedState = "state-localhost",
            ioDispatcher = Dispatchers.IO,
            redirectHost = "localhost",
        )
        server.start()
        assertEquals("http://localhost:${server.port}/callback", server.redirectUri)
        val deferred = async(Dispatchers.IO) { server.awaitCode() }

        val response = runBlocking {
            delay(80)
            Socket("127.0.0.1", server.port).use { socket ->
                socket.getOutputStream().bufferedWriter().apply {
                    write("GET /callback?code=local-code&state=state-localhost HTTP/1.1\r\n")
                    write("Host: localhost:${server.port}\r\n")
                    write("\r\n")
                    flush()
                }
                socket.getInputStream().bufferedReader().readText()
            }
        }

        val result = deferred.await()
        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertTrue(result.isSuccess)
        assertEquals("local-code", result.getOrNull())
    }

    @Test
    fun awaitCode_drainsQueuedBacklogConnectionEvenAfterDeadlinePassed() = runBlocking {
        val server = LoopbackCallbackServer(
            expectedState = "state-backlog",
            ioDispatcher = Dispatchers.IO,
            overallTimeoutMillis = 120L,
            clientReadTimeoutMillis = 1_000,
        )
        server.start()
        // Queue a valid HTTP callback in the kernel socket backlog before awaitCode even begins.
        val queuedSocket = Socket("127.0.0.1", server.port)
        queuedSocket.getOutputStream().bufferedWriter().apply {
            write("GET /callback?code=late-code&state=state-backlog HTTP/1.1\r\n")
            write("Host: 127.0.0.1:${server.port}\r\n")
            write("\r\n")
            flush()
        }
        // Wait past the overall deadline before starting accept/drain loop.
        delay(200L)
        val result = server.awaitCode()
        val response = queuedSocket.getInputStream().bufferedReader().readText()
        queuedSocket.close()

        assertTrue(response.startsWith("HTTP/1.1 200 OK"))
        assertTrue(result.isSuccess)
        assertEquals("late-code", result.getOrNull())
    }

    private fun sendFullBrowserCallback(port: Int, requestLine: String): String = runBlocking {
        delay(80)
        Socket("127.0.0.1", port).use { socket ->
            socket.getOutputStream().bufferedWriter().apply {
                write("$requestLine\r\n")
                write("Host: 127.0.0.1:$port\r\n")
                write("Connection: keep-alive\r\n")
                write("Upgrade-Insecure-Requests: 1\r\n")
                write("User-Agent: Mozilla/5.0 (Linux; Android 15) Chrome/134.0.0.0 Mobile Safari/537.36\r\n")
                write("Accept: text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8\r\n")
                write("Sec-Fetch-Site: cross-site\r\n")
                write("Sec-Fetch-Mode: navigate\r\n")
                write("Accept-Language: vi-VN,vi;q=0.9,en-US;q=0.8\r\n")
                write("\r\n")
                flush()
            }
            socket.getInputStream().bufferedReader().readText()
        }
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
