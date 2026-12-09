package com.kmnexus.codexmeter.core.network

import com.kmnexus.codexmeter.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody

data class ProviderHttpResponse(
    val statusCode: Int,
    val body: String,
    /** Response header names lower-cased (HTTP header names are case-insensitive). */
    val headers: Map<String, String> = emptyMap(),
)

class ProviderHttpClient(
    okHttpClient: OkHttpClient = OkHttpClient.Builder().build(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES,
) {
    private val client = okHttpClient
        .newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(okHttpClient.callTimeoutMillis.clampedTimeoutMillis(), TimeUnit.MILLISECONDS)
        .connectTimeout(okHttpClient.connectTimeoutMillis.clampedTimeoutMillis(), TimeUnit.MILLISECONDS)
        .readTimeout(okHttpClient.readTimeoutMillis.clampedTimeoutMillis(), TimeUnit.MILLISECONDS)
        .writeTimeout(okHttpClient.writeTimeoutMillis.clampedTimeoutMillis(), TimeUnit.MILLISECONDS)
        .build()

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): ProviderHttpResponse = executeRequest(
        Request.Builder()
            .url(url.toHttpUrl())
            .get()
            .applyHeaders(headers)
            .build(),
    )

    suspend fun postForm(
        url: String,
        formFields: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): ProviderHttpResponse {
        val formBody = FormBody.Builder().apply {
            formFields.forEach { (name, value) -> add(name, value) }
        }.build()
        return executeRequest(
            Request.Builder()
                .url(url.toHttpUrl())
                .post(formBody)
                .applyHeaders(headers)
                .build(),
        )
    }

    suspend fun postJson(
        url: String,
        jsonBody: String,
        headers: Map<String, String> = emptyMap(),
    ): ProviderHttpResponse = executeRequest(
        Request.Builder()
            .url(url.toHttpUrl())
            .post(jsonBody.toRequestBody(APPLICATION_JSON_MEDIA_TYPE))
            .applyHeaders(headers)
            .build(),
    )

    fun withNoRetry(): ProviderHttpClient = ProviderHttpClient(
        okHttpClient = client.newBuilder().retryOnConnectionFailure(false).build(),
        ioDispatcher = ioDispatcher,
        maxResponseBytes = maxResponseBytes,
    )

    private fun Request.Builder.applyHeaders(headers: Map<String, String>): Request.Builder {
        val hasUserAgent = headers.keys.any { it.equals(USER_AGENT_HEADER, ignoreCase = true) }
        if (!hasUserAgent) {
            header(USER_AGENT_HEADER, defaultUserAgent())
        }
        headers.forEach { (name, value) -> header(name, value) }
        return this
    }

    private suspend fun executeRequest(request: Request): ProviderHttpResponse =
        withContext(ioDispatcher) {
            val call = client.newCall(request)
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(
                    object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                        }

                        override fun onResponse(call: Call, response: Response) {
                            val result = try {
                                response.use { res ->
                                    ProviderHttpResponse(
                                        statusCode = res.code,
                                        body = res.body.readUtf8Capped(maxResponseBytes),
                                        headers = res.headers.toMap().mapKeys { (name, _) -> name.lowercase() },
                                    )
                                }
                            } catch (io: IOException) {
                                if (continuation.isActive) continuation.resumeWithException(io)
                                return
                            }
                            if (continuation.isActive) continuation.resume(result)
                        }
                    },
                )
            }
        }

    private fun ResponseBody.readUtf8Capped(limitBytes: Long): String {
        val declared = contentLength()
        if (declared > limitBytes) {
            throw IOException("HTTP response body exceeds limit")
        }
        val buffer = ByteArray(READ_BUFFER_BYTES)
        val output = ByteArrayOutputStream()
        var total = 0L
        byteStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > limitBytes) {
                    throw IOException("HTTP response body exceeds limit")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun Int.clampedTimeoutMillis(): Long =
        when {
            this == NO_TIMEOUT -> MAX_TIMEOUT_MILLIS
            this > MAX_TIMEOUT_MILLIS -> MAX_TIMEOUT_MILLIS
            else -> toLong()
        }

    companion object {
        /**
         * Disables OkHttp connection-failure replay so rotated OAuth refresh tokens
         * are not burned (ADR-0004).
         */
        fun noRetry(): ProviderHttpClient = ProviderHttpClient(
            okHttpClient = OkHttpClient.Builder().retryOnConnectionFailure(false).build(),
        )

        fun defaultUserAgent(): String = "CodexMeter/${BuildConfig.VERSION_NAME}"

        private const val USER_AGENT_HEADER = "User-Agent"
        private const val NO_TIMEOUT = 0
        private const val MAX_TIMEOUT_MILLIS = 30_000L
        private const val DEFAULT_MAX_RESPONSE_BYTES = 1_048_576L
        private const val READ_BUFFER_BYTES = 8_192
        private val APPLICATION_JSON_MEDIA_TYPE = "application/json".toMediaType()
    }
}
