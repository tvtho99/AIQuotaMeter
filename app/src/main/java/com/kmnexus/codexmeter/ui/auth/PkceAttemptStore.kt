package com.kmnexus.codexmeter.ui.auth

import androidx.lifecycle.ViewModel
import com.kmnexus.codexmeter.domain.model.LocalAccountId
import com.kmnexus.codexmeter.domain.model.ProviderId
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale

internal class PkceAttemptStore : ViewModel() {
    data class AttemptKey(
        val providerId: ProviderId,
        val reloginAccountId: LocalAccountId?,
        val nonce: Int,
    )

    data class Params(
        val verifier: String,
        val challenge: String,
        val state: String,
    )

    private val entries = mutableMapOf<AttemptKey, Params>()

    fun paramsFor(key: AttemptKey): Params {
        entries.entries.removeAll { existing ->
            existing.key != key &&
                existing.key.providerId == key.providerId &&
                existing.key.reloginAccountId == key.reloginAccountId
        }
        return entries.getOrPut(key) {
            val verifier = randomHex(VERIFIER_BYTE_COUNT)
            Params(
                verifier = verifier,
                challenge = codeChallengeFor(verifier),
                state = randomHex(STATE_BYTE_COUNT),
            )
        }
    }

    override fun onCleared() {
        entries.clear()
        super.onCleared()
    }

    private companion object {
        const val VERIFIER_BYTE_COUNT = 32
        const val STATE_BYTE_COUNT = 16
        val secureRandom = SecureRandom()

        fun randomHex(byteCount: Int): String {
            val bytes = ByteArray(byteCount)
            secureRandom.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(Locale.US, it) }
        }

        fun codeChallengeFor(verifier: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.UTF_8))
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
