package com.kmnexus.codexmeter.data.secure

import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class FileSecureSessionStore(
    private val directory: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val json: Json = defaultJson,
) : SecureSessionStore {
    private val keyLocks = ConcurrentHashMap<String, Mutex>()

    override suspend fun save(envelope: ProviderSessionEnvelope) {
        val key = storageKey(envelope.providerId, envelope.localAccountId)
        mutexFor(key).withLock {
            withContext(ioDispatcher) {
                writeEnvelopeLocked(key, envelope)
            }
        }
    }

    override suspend fun load(
        providerId: String,
        localAccountId: String,
    ): ProviderSessionEnvelope? {
        val key = storageKey(providerId, localAccountId)
        return mutexFor(key).withLock {
            withContext(ioDispatcher) {
                readEnvelopeLocked(key)
            }
        }
    }

    override suspend fun delete(
        providerId: String,
        localAccountId: String,
    ) {
        val key = storageKey(providerId, localAccountId)
        mutexFor(key).withLock {
            withContext(ioDispatcher) {
                AtomicFile(File(directory, "$key.json")).delete()
            }
        }
    }

    override suspend fun replaceIfMatches(
        expected: ProviderSessionEnvelope,
        updated: ProviderSessionEnvelope,
    ): Boolean {
        if (expected.providerId != updated.providerId ||
            expected.localAccountId != updated.localAccountId
        ) {
            return false
        }
        val key = storageKey(expected.providerId, expected.localAccountId)
        return mutexFor(key).withLock {
            withContext(ioDispatcher) {
                val current = readEnvelopeLocked(key) ?: return@withContext false
                if (current != expected) return@withContext false
                writeEnvelopeLocked(key, updated)
                true
            }
        }
    }

    private fun mutexFor(key: String): Mutex = keyLocks.computeIfAbsent(key) { Mutex() }

    private fun writeEnvelopeLocked(key: String, envelope: ProviderSessionEnvelope) {
        directory.mkdirs()
        AtomicFile(File(directory, "$key.json")).writeUtf8(json.encodeToString(envelope.toStored()))
    }

    private fun readEnvelopeLocked(key: String): ProviderSessionEnvelope? {
        val envelopeFile = AtomicFile(File(directory, "$key.json"))
        return try {
            val content = envelopeFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
            json.decodeFromString<StoredProviderSessionEnvelope>(content).toDomain()
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun storageKey(
        providerId: String,
        localAccountId: String,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$providerId:$localAccountId".toByteArray(Charsets.UTF_8))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun ProviderSessionEnvelope.toStored(): StoredProviderSessionEnvelope =
        StoredProviderSessionEnvelope(
            providerId = providerId,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            schemaVersion = schemaVersion,
            payloadCiphertext = Base64.getEncoder().encodeToString(payloadCiphertext),
            payloadNonce = Base64.getEncoder().encodeToString(payloadNonce),
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private fun StoredProviderSessionEnvelope.toDomain(): ProviderSessionEnvelope =
        ProviderSessionEnvelope(
            providerId = providerId,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            schemaVersion = schemaVersion,
            payloadCiphertext = Base64.getDecoder().decode(payloadCiphertext),
            payloadNonce = Base64.getDecoder().decode(payloadNonce),
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    private companion object {
        val defaultJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

private fun AtomicFile.writeUtf8(content: String) {
    val stream = startWrite()
    var finished = false
    try {
        stream.write(content.toByteArray(Charsets.UTF_8))
        finishWrite(stream)
        finished = true
        val newFile = File("${baseFile.path}.new")
        if (newFile.exists()) {
            Files.move(
                newFile.toPath(),
                baseFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        }
    } catch (throwable: Throwable) {
        if (!finished) {
            failWrite(stream)
        }
        throw throwable
    }
}

@Serializable
private data class StoredProviderSessionEnvelope(
    val providerId: String,
    val localAccountId: String,
    val providerAccountId: String?,
    val schemaVersion: Int,
    val payloadCiphertext: String,
    val payloadNonce: String,
    val createdAt: String,
    val updatedAt: String,
)
