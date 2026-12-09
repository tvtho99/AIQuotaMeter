package com.kmnexus.codexmeter.data.secure

interface SecureSessionStore {
    suspend fun save(envelope: ProviderSessionEnvelope)

    suspend fun load(
        providerId: String,
        localAccountId: String,
    ): ProviderSessionEnvelope?

    suspend fun delete(
        providerId: String,
        localAccountId: String,
    )

    /**
     * Atomically replaces [expected] with [updated] only if the stored envelope still matches
     * [expected]. Prevents a late token refresh from overwriting a concurrent re-login or
     * resurrecting a deleted session file.
     */
    suspend fun replaceIfMatches(
        expected: ProviderSessionEnvelope,
        updated: ProviderSessionEnvelope,
    ): Boolean {
        val current = load(expected.providerId, expected.localAccountId)
        val matches = current != null && current == expected
        if (matches) save(updated)
        return matches
    }
}
