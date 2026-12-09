package com.kmnexus.codexmeter.data.secure

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AesGcmPayloadCipher(
    private val secretKeyProvider: () -> SecretKey,
) : PayloadCipher {
    override fun encrypt(plaintext: ByteArray): EncryptedPayload = encrypt(plaintext, aad = null)

    override fun decrypt(ciphertext: ByteArray, nonce: ByteArray): ByteArray = decrypt(ciphertext, nonce, aad = null)

    fun encrypt(plaintext: ByteArray, aad: ByteArray?): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKeyProvider())
        if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedPayload(ciphertext = ciphertext, nonce = cipher.iv.copyOf())
    }

    fun decrypt(ciphertext: ByteArray, nonce: ByteArray, aad: ByteArray?): ByteArray {
        require(nonce.size == GCM_NONCE_BYTES) { "Invalid GCM nonce length" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKeyProvider(), GCMParameterSpec(TAG_BITS, nonce))
        if (aad != null && aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val GCM_NONCE_BYTES = 12
    }
}
