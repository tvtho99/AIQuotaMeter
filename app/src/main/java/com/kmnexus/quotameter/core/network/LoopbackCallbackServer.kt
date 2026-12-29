package com.kmnexus.quotameter.core.network

import com.kmnexus.quotameter.core.security.constantTimeEquals
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext

// Google blocks OAuth in embedded WebViews, requiring an external-browser loopback redirect.
open class LoopbackCallbackServer(
    private val expectedState: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val overallTimeoutMillis: Long = DEFAULT_OVERALL_TIMEOUT_MILLIS,
    private val clientReadTimeoutMillis: Int = DEFAULT_CLIENT_READ_TIMEOUT_MILLIS,
    returnUri: String? = null,
    private val redirectHost: String = LOOPBACK_HOST,
) {
    private val lock = Any()
    private val validatedReturnUri: String? = returnUri?.trim()?.takeIf { candidate ->
        val scheme = candidate.substringBefore("://", missingDelimiterValue = "").lowercase(Locale.US)
        candidate.isNotEmpty() &&
            scheme !in FORBIDDEN_RETURN_SCHEMES &&
            SAFE_RETURN_URI_PATTERN.matches(candidate)
    }

    @Volatile
    private var serverSocket: ServerSocket? = null

    val isRunning: Boolean
        get() = serverSocket?.let { !it.isClosed } == true

    val port: Int
        get() = serverSocket?.takeIf { !it.isClosed }?.localPort
            ?: error("LoopbackCallbackServer not started")

    val redirectUri: String
        get() = "http://$redirectHost:$port$CALLBACK_PATH"

    open fun start() {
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
            coroutineScope {
                val state = AcceptState()
                val acceptJob = launch(ioDispatcher) {
                    coroutineScope {
                        runAcceptLoop(socket, deadlineNanos, state)
                    }
                }
                try {
                    state.outcome.await()
                } finally {
                    close()
                    acceptJob.cancel()
                }
            }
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

    private suspend fun CoroutineScope.runAcceptLoop(
        socket: ServerSocket,
        deadlineNanos: Long,
        state: AcceptState,
    ) {
        var deadlineReached = false
        while (!deadlineReached && !state.outcome.isCompleted && state.ignoredRequests.get() < MAX_IGNORED_REQUESTS) {
            currentCoroutineContext().ensureActive()
            val remainingMillis = (deadlineNanos - System.nanoTime()) / NANOS_PER_MILLI
            if (remainingMillis <= 0L) {
                drainBacklogAfterDeadline(socket, state)
                deadlineReached = true
            } else {
                socket.soTimeout = remainingMillis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    null
                } catch (_: IOException) {
                    state.outcome.complete(Result.failure(IOException("oauth_loopback_failed")))
                    null
                }
                if (client != null) {
                    launch(ioDispatcher) { processClientSocket(client, state) }
                }
            }
        }
        if (!state.outcome.isCompleted && state.ignoredRequests.get() >= MAX_IGNORED_REQUESTS) {
            state.outcome.complete(Result.failure(IOException("oauth_loopback_failed")))
        }
    }

    // After a freeze past the deadline, accept queued kernel backlog requests before timing out.
    private fun drainBacklogAfterDeadline(socket: ServerSocket, state: AcceptState) {
        socket.soTimeout = DRAIN_ACCEPT_TIMEOUT_MILLIS
        while (!state.outcome.isCompleted && state.ignoredRequests.get() < MAX_IGNORED_REQUESTS) {
            val client = try {
                socket.accept()
            } catch (_: SocketTimeoutException) {
                null
            } catch (_: IOException) {
                null
            } ?: break
            try {
                dispatchClientRequest(client, state)
            } catch (_: IOException) {
                recordIgnoredRequest(state)
            } finally {
                closeSocketQuietly(client)
            }
        }
        if (!state.outcome.isCompleted) {
            state.outcome.complete(Result.failure(IOException("oauth_loopback_timeout")))
        }
    }

    private suspend fun processClientSocket(client: Socket, state: AcceptState) {
        val cancelClose = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) closeSocketQuietly(client)
        }
        var permitAcquired = false
        try {
            state.activeClients.acquire()
            permitAcquired = true
            dispatchClientRequest(client, state)
        } catch (_: IOException) {
            recordIgnoredRequest(state)
        } finally {
            cancelClose.dispose()
            closeSocketQuietly(client)
            if (permitAcquired) {
                state.activeClients.release()
            }
        }
    }

    private fun dispatchClientRequest(client: Socket, state: AcceptState) {
        client.soTimeout = clientReadTimeoutMillis
        val input = client.getInputStream()
        val requestLine = readBoundedLine(input, MAX_REQUEST_LINE_BYTES)
        var headerCount = 0
        var headerLine = if (requestLine != null) readBoundedLine(input, MAX_HEADER_LINE_BYTES) else null
        while (!headerLine.isNullOrEmpty() && headerCount < MAX_HEADER_LINES - 1) {
            headerCount += 1
            headerLine = readBoundedLine(input, MAX_HEADER_LINE_BYTES)
        }
        val parts = requestLine?.split(' ').orEmpty()
        val rawPath = parts.getOrNull(1)?.substringBefore('?')?.substringBefore('#')
        val result = when {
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
        if (result != null) {
            state.outcome.complete(result)
        } else {
            recordIgnoredRequest(state)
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
        val returnTarget = validatedReturnUri
        if (returnTarget != null) {
            val safeHtmlHref = returnTarget.replace("&", "&amp;")
            val body = if (ok) {
                "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head>" +
                    "<body><h3>Login complete</h3><p>Returning to QuotaMeter…</p>" +
                    "<p><a href=\"$safeHtmlHref\">Return to QuotaMeter</a></p></body></html>"
            } else {
                "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"></head>" +
                    "<body><h3>Login failed</h3>" +
                    "<p><a href=\"$safeHtmlHref\">Return to QuotaMeter</a></p></body></html>"
            }
            writeResponse(client, status = "302 Found", body = body, location = returnTarget)
        } else {
            writeResponse(
                client,
                status = if (ok) "200 OK" else "400 Bad Request",
                body = if (ok) SUCCESS_BODY else FAILURE_BODY,
            )
        }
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
        var eof = false
        var done = false
        while (length < maxBytes && !failed && !done) {
            val next = try {
                input.read()
            } catch (_: IOException) {
                failed = true
                -1
            }
            when (next) {
                -1 -> {
                    eof = true
                    done = true
                }
                '\n'.code -> done = true
                '\r'.code -> Unit
                else -> bytes[length++] = next.toByte()
            }
        }
        return when {
            failed || length == maxBytes -> null
            eof && length == 0 -> null
            else -> String(bytes, 0, length, Charsets.UTF_8)
        }
    }

    private fun writeResponse(
        client: Socket,
        status: String,
        body: String,
        location: String? = null,
    ) {
        try {
            val payload = body.toByteArray(Charsets.UTF_8)
            val locationHeader = location?.let { "Location: $it\r\n" }.orEmpty()
            val header = "HTTP/1.1 $status\r\n" +
                locationHeader +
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
            try {
                client.shutdownOutput()
            } catch (_: IOException) {
                // Peer already closed before half-close FIN.
            }
        } catch (_: IOException) {
            // Peer already closed before reading completion HTML.
        }
    }

    private class AcceptState {
        val outcome = CompletableDeferred<Result<String>>()
        val ignoredRequests = AtomicInteger(0)
        val activeClients = Semaphore(MAX_CONCURRENT_CLIENTS)
    }

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
        const val CALLBACK_PATH = "/callback"
        const val LISTEN_BACKLOG = 8
        const val MAX_CONCURRENT_CLIENTS = 8
        const val MAX_REQUEST_LINE_BYTES = 8_192
        const val MAX_HEADER_LINE_BYTES = 4_096
        const val MAX_HEADER_LINES = 64
        const val MAX_IGNORED_REQUESTS = 32
        const val DEFAULT_OVERALL_TIMEOUT_MILLIS = 300_000L
        const val DEFAULT_CLIENT_READ_TIMEOUT_MILLIS = 2_000
        const val DRAIN_ACCEPT_TIMEOUT_MILLIS = 250
        const val NANOS_PER_MILLI = 1_000_000L
        val FORBIDDEN_RETURN_SCHEMES = setOf("javascript", "data", "vbscript", "file")
        val SAFE_RETURN_URI_PATTERN =
            Regex("^[A-Za-z][A-Za-z0-9+.-]*://[A-Za-z0-9._~:/?#\\[\\]@!$&()*+,;=%-]+$")
        const val SUCCESS_BODY =
            "<html><body><h3>Login complete</h3><p>Return to QuotaMeter.</p></body></html>"
        const val FAILURE_BODY =
            "<html><body><h3>Login failed</h3><p>Please try again in QuotaMeter.</p></body></html>"
        const val NOT_FOUND_BODY = "<html><body><p>Not found.</p></body></html>"

        fun closeSocketQuietly(client: Socket) {
            try {
                client.close()
            } catch (_: IOException) {
                // Best-effort client socket close.
            }
        }

        fun recordIgnoredRequest(state: AcceptState) {
            if (state.ignoredRequests.incrementAndGet() >= MAX_IGNORED_REQUESTS) {
                state.outcome.complete(Result.failure(IOException("oauth_loopback_failed")))
            }
        }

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
