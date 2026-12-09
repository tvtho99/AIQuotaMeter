package com.kmnexus.quotameter.core.network

import com.kmnexus.quotameter.core.security.constantTimeEquals
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext

// Google blocks OAuth in embedded WebViews, requiring an external-browser loopback redirect.
class LoopbackCallbackServer(
    private val expectedState: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val overallTimeoutMillis: Long = DEFAULT_OVERALL_TIMEOUT_MILLIS,
    private val clientReadTimeoutMillis: Int = DEFAULT_CLIENT_READ_TIMEOUT_MILLIS,
) {
    private val lock = Any()

    @Volatile
    private var serverSocket: ServerSocket? = null

    val isRunning: Boolean
        get() = serverSocket?.let { !it.isClosed } == true

    val port: Int
        get() = serverSocket?.takeIf { !it.isClosed }?.localPort
            ?: error("LoopbackCallbackServer not started")

    val redirectUri: String
        get() = "http://127.0.0.1:$port$CALLBACK_PATH"

    fun start() {
        synchronized(lock) {
            val existing = serverSocket
            if (existing == null || existing.isClosed) {
                serverSocket = ServerSocket(0, LISTEN_BACKLOG, InetAddress.getByName(LOOPBACK_HOST))
            }
        }
    }

    suspend fun awaitCode(): Result<String> = withContext(ioDispatcher) {
        val socket = serverSocket?.takeIf { !it.isClosed }
            ?: return@withContext Result.failure(IllegalStateException("oauth_loopback_not_started"))
        val cancellationHandle = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) close()
        }
        val deadlineNanos = System.nanoTime() + overallTimeoutMillis * NANOS_PER_MILLI
        try {
            acceptUntilCallback(socket, deadlineNanos)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: SocketTimeoutException) {
            Result.failure(IOException("oauth_loopback_timeout"))
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            Result.failure(IOException("oauth_loopback_failed"))
        } finally {
            cancellationHandle.dispose()
            close()
        }
    }

    fun close() {
        val toClose = synchronized(lock) {
            val current = serverSocket
            serverSocket = null
            current
        }
        if (toClose != null) {
            try {
                toClose.close()
            } catch (_: IOException) {
                // Best-effort socket shutdown.
            }
        }
    }

    private suspend fun acceptUntilCallback(socket: ServerSocket, deadlineNanos: Long): Result<String> {
        var ignoredRequests = 0
        var resolved: Result<String>? = null
        while (resolved == null && ignoredRequests < MAX_IGNORED_REQUESTS) {
            currentCoroutineContext().ensureActive()
            val remainingMillis = (deadlineNanos - System.nanoTime()) / NANOS_PER_MILLI
            if (remainingMillis <= 0L) {
                resolved = Result.failure(IOException("oauth_loopback_timeout"))
            } else {
                resolved = acceptSingleRequest(socket, remainingMillis, deadlineNanos)
                if (resolved == null) ignoredRequests += 1
            }
        }
        return resolved ?: Result.failure(IOException("oauth_loopback_failed"))
    }

    private fun acceptSingleRequest(
        socket: ServerSocket,
        remainingMillis: Long,
        deadlineNanos: Long,
    ): Result<String>? {
        socket.soTimeout = remainingMillis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        return try {
            socket.accept().use { client -> handleClient(client) }
        } catch (_: SocketTimeoutException) {
            if (System.nanoTime() >= deadlineNanos) Result.failure(IOException("oauth_loopback_timeout")) else null
        }
    }

    private fun handleClient(client: Socket): Result<String>? {
        client.soTimeout = clientReadTimeoutMillis
        val requestLine = readBoundedLine(client.getInputStream(), MAX_REQUEST_LINE_BYTES)
        val parts = requestLine?.split(' ').orEmpty()
        val rawPath = parts.getOrNull(1)?.substringBefore('?')?.substringBefore('#')
        return when {
            requestLine == null -> {
                writeResponse(client, status = "400 Bad Request", body = FAILURE_BODY)
                null
            }
            parts.getOrNull(0) != "GET" || rawPath != CALLBACK_PATH -> {
                writeResponse(client, status = "404 Not Found", body = NOT_FOUND_BODY)
                null
            }
            else -> evaluateCallbackRequest(client, requestLine)
        }
    }

    private fun evaluateCallbackRequest(client: Socket, requestLine: String): Result<String>? {
        val params = parseQuery(requestLine)
        val state = params["state"]
        val stateMatches = state != null && constantTimeEquals(state, expectedState)
        if (!stateMatches) {
            writeResponse(client, status = "400 Bad Request", body = FAILURE_BODY)
            return null
        }
        val oauthError = params["error"]?.takeIf { it.isNotBlank() }
        val code = params["code"]?.takeIf { it.isNotBlank() }
        val ok = oauthError == null && code != null
        writeResponse(
            client,
            status = if (ok) "200 OK" else "400 Bad Request",
            body = if (ok) SUCCESS_BODY else FAILURE_BODY,
        )
        return when {
            oauthError != null -> Result.failure(IllegalStateException("oauth_denied"))
            code == null -> Result.failure(IllegalStateException("oauth_code_missing"))
            else -> Result.success(code)
        }
    }

    private fun readBoundedLine(input: InputStream, maxBytes: Int): String? {
        val bytes = ByteArray(maxBytes)
        var length = 0
        var failed = false
        while (length < maxBytes && !failed) {
            val next = try {
                input.read()
            } catch (_: IOException) {
                failed = true
                -1
            }
            if (next == -1 || next == '\n'.code) break
            if (next != '\r'.code) {
                bytes[length++] = next.toByte()
            }
        }
        return if (failed || length == maxBytes) null else String(bytes, 0, length, Charsets.UTF_8)
    }

    private fun writeResponse(client: Socket, status: String, body: String) {
        try {
            val payload = body.toByteArray(Charsets.UTF_8)
            val header = "HTTP/1.1 $status\r\n" +
                "Content-Type: text/html; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\n" +
                "Content-Security-Policy: default-src 'none'\r\n" +
                "Referrer-Policy: no-referrer\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                "Connection: close\r\n" +
                "Content-Length: ${payload.size}\r\n\r\n"
            client.getOutputStream().apply {
                write(header.toByteArray(Charsets.US_ASCII))
                write(payload)
                flush()
            }
        } catch (_: IOException) {
            // Peer already closed before reading completion HTML.
        }
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val CALLBACK_PATH = "/callback"
        const val LISTEN_BACKLOG = 4
        const val MAX_REQUEST_LINE_BYTES = 4_096
        const val MAX_IGNORED_REQUESTS = 16
        const val DEFAULT_OVERALL_TIMEOUT_MILLIS = 300_000L
        const val DEFAULT_CLIENT_READ_TIMEOUT_MILLIS = 2_000
        const val NANOS_PER_MILLI = 1_000_000L
        const val SUCCESS_BODY =
            "<html><body><h3>Login complete</h3><p>Return to QuotaMeter.</p></body></html>"
        const val FAILURE_BODY =
            "<html><body><h3>Login failed</h3><p>Please try again in QuotaMeter.</p></body></html>"
        const val NOT_FOUND_BODY = "<html><body><p>Not found.</p></body></html>"

        fun parseQuery(requestLine: String): Map<String, String> {
            val path = requestLine.split(" ").getOrNull(1) ?: return emptyMap()
            val query = path.substringAfter('?', "").substringBefore('#')
            if (query.isEmpty()) return emptyMap()
            return query.split("&").mapNotNull { pair ->
                val parts = pair.split("=", limit = 2)
                val key = parts.getOrNull(0)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val value = parts.getOrNull(1).orEmpty()
                val decoded = try {
                    URLDecoder.decode(value, "UTF-8")
                } catch (_: IllegalArgumentException) {
                    value
                }
                key to decoded
            }.toMap()
        }
    }
}
