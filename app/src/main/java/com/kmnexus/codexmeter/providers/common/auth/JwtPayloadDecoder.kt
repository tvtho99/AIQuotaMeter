package com.kmnexus.codexmeter.providers.common.auth

import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal object JwtPayloadDecoder {
    private const val JWT_SEGMENT_COUNT = 3
    private const val BASE64_BLOCK_SIZE = 4
    private val json = Json { ignoreUnknownKeys = true }

    fun decode(jwt: String?): JsonObject? {
        val parts = jwt?.takeIf { it.isNotBlank() }?.split('.')
        val payloadSegment = parts?.takeIf { it.size == JWT_SEGMENT_COUNT }?.get(1)?.takeIf { it.isNotEmpty() }
        return payloadSegment?.let(::decodeSegment)
    }

    private fun decodeSegment(payloadSegment: String): JsonObject? {
        val remainder = payloadSegment.length % BASE64_BLOCK_SIZE
        val padded = if (remainder == 0) {
            payloadSegment
        } else {
            payloadSegment + "=".repeat(BASE64_BLOCK_SIZE - remainder)
        }
        return try {
            val decoded = Base64.getUrlDecoder().decode(padded).decodeToString()
            json.parseToJsonElement(decoded) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SerializationException) {
            null
        }
    }

    fun JsonObject.strictString(key: String): String? {
        val primitive = (this[key] as? JsonPrimitive)?.takeIf { it.isString }
        return primitive?.content?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun JsonObject.finiteEpochSeconds(key: String): Long? {
        val primitive = this[key] as? JsonPrimitive
        val fromDouble = primitive?.doubleOrNull?.takeIf { value ->
            value.isFinite() && value >= Long.MIN_VALUE.toDouble() && value < Long.MAX_VALUE.toDouble()
        }?.toLong()
        return primitive?.longOrNull ?: fromDouble
    }
}
