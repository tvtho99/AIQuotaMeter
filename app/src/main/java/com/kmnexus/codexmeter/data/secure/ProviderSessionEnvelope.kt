package com.kmnexus.codexmeter.data.secure

data class ProviderSessionEnvelope(
    val providerId: String,
    val localAccountId: String,
    val providerAccountId: String?,
    val schemaVersion: Int,
    val payloadCiphertext: ByteArray,
    val payloadNonce: ByteArray,
    val createdAt: String,
    val updatedAt: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProviderSessionEnvelope) return false
        return providerId == other.providerId &&
            localAccountId == other.localAccountId &&
            providerAccountId == other.providerAccountId &&
            schemaVersion == other.schemaVersion &&
            payloadCiphertext.contentEquals(other.payloadCiphertext) &&
            payloadNonce.contentEquals(other.payloadNonce) &&
            createdAt == other.createdAt &&
            updatedAt == other.updatedAt
    }

    override fun hashCode(): Int {
        var result = providerId.hashCode()
        result = 31 * result + localAccountId.hashCode()
        result = 31 * result + (providerAccountId?.hashCode() ?: 0)
        result = 31 * result + schemaVersion
        result = 31 * result + payloadCiphertext.contentHashCode()
        result = 31 * result + payloadNonce.contentHashCode()
        result = 31 * result + createdAt.hashCode()
        result = 31 * result + updatedAt.hashCode()
        return result
    }

    override fun toString(): String =
        "ProviderSessionEnvelope(providerId=$providerId, localAccountId=$localAccountId, " +
            "schemaVersion=$schemaVersion, ciphertextBytes=${payloadCiphertext.size}, " +
            "nonceBytes=${payloadNonce.size}, createdAt=$createdAt, updatedAt=$updatedAt)"
}
