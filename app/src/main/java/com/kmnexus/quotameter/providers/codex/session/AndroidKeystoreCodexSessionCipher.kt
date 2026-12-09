package com.kmnexus.quotameter.providers.codex.session

import com.kmnexus.quotameter.data.secure.AesGcmPayloadCipher
import com.kmnexus.quotameter.data.secure.AndroidKeystoreSecretKeyProvider
import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.providers.codex.CodexSessionCipher
import java.security.GeneralSecurityException
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AndroidKeystoreCodexSessionCipher(
    keyAlias: String = DEFAULT_KEY_ALIAS,
    private val json: Json = defaultJson,
    private val payloadCipher: PayloadCipher = AesGcmPayloadCipher(AndroidKeystoreSecretKeyProvider(keyAlias)),
) : CodexSessionCipher {
    override fun decrypt(envelope: ProviderSessionEnvelope): Result<CodexSessionPayload> =
        try {
            require(envelope.schemaVersion == CODEX_SESSION_SCHEMA_VERSION)
            val plaintext = payloadCipher.decrypt(envelope.payloadCiphertext, envelope.payloadNonce).decodeToString()
            Result.success(json.decodeFromString<StoredCodexSessionPayload>(plaintext).toDomain())
        } catch (_: GeneralSecurityException) {
            Result.failure(IllegalStateException(DECRYPT_ERROR_MESSAGE))
        } catch (_: SerializationException) {
            Result.failure(IllegalStateException(DECRYPT_ERROR_MESSAGE))
        } catch (_: IllegalArgumentException) {
            Result.failure(IllegalStateException(DECRYPT_ERROR_MESSAGE))
        } catch (_: DateTimeParseException) {
            Result.failure(IllegalStateException(DECRYPT_ERROR_MESSAGE))
        }

    override fun encrypt(
        session: CodexSessionPayload,
        envelope: ProviderSessionEnvelope,
        updatedAt: Instant,
    ): ProviderSessionEnvelope {
        val plaintext = json.encodeToString(session.toStored()).toByteArray(Charsets.UTF_8)
        val encrypted = payloadCipher.encrypt(plaintext)
        return envelope.copy(
            schemaVersion = CODEX_SESSION_SCHEMA_VERSION,
            payloadCiphertext = encrypted.ciphertext,
            payloadNonce = encrypted.nonce,
            updatedAt = updatedAt.toString(),
        )
    }

    private fun CodexSessionPayload.toStored(): StoredCodexSessionPayload =
        StoredCodexSessionPayload(
            accessToken = accessToken,
            refreshToken = refreshToken,
            idToken = idToken,
            accountId = accountId,
            accountEmail = accountEmail,
            lastRefresh = lastRefresh?.toString(),
            tokenExpiresAtEpochSeconds = tokenExpiresAtEpochSeconds,
        )

    private fun StoredCodexSessionPayload.toDomain(): CodexSessionPayload =
        CodexSessionPayload(
            accessToken = accessToken,
            refreshToken = refreshToken,
            idToken = idToken,
            accountId = accountId,
            accountEmail = accountEmail,
            lastRefresh = lastRefresh?.let(Instant::parse),
            tokenExpiresAtEpochSeconds = tokenExpiresAtEpochSeconds,
        )

    private companion object {
        const val CODEX_SESSION_SCHEMA_VERSION = 1
        const val DEFAULT_KEY_ALIAS = "quotameter_codex_session_key"
        const val DECRYPT_ERROR_MESSAGE = "Unable to decrypt Codex session."

        val defaultJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}

@Serializable
private data class StoredCodexSessionPayload(
    val accessToken: String,
    val refreshToken: String,
    val idToken: String?,
    val accountId: String?,
    val accountEmail: String? = null,
    val lastRefresh: String?,
    val tokenExpiresAtEpochSeconds: Long? = null,
)
