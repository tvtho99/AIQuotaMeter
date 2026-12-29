package com.kmnexus.quotameter.providers.cursor.auth

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.providers.SessionImporter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import com.kmnexus.quotameter.providers.common.auth.toSafeImporterMessageKey
import com.kmnexus.quotameter.providers.cursor.mapper.CursorUsageMapper
import com.kmnexus.quotameter.providers.cursor.network.CursorUsageClient
import com.kmnexus.quotameter.providers.cursor.session.CursorSessionPayload
import java.time.Clock
import kotlinx.serialization.json.Json

class CursorSessionImporter(
    private val usageClient: CursorUsageClient,
    private val payloadCipher: PayloadCipher,
    private val clock: Clock = Clock.systemUTC(),
) : SessionImporter {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun importFromCookie(
        cookieJson: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> {
        val normalizedCookie = normalizeCursorSessionCookie(cookieJson)
            ?: return Result.failure(RuntimeException("error_auth_required"))
        val usageResult = usageClient.fetchUsage(normalizedCookie)

        return when (usageResult) {
            is CursorUsageClient.Result.Failure ->
                Result.failure(RuntimeException(usageResult.error.toSafeImporterMessageKey()))

            is CursorUsageClient.Result.Success -> {
                val now = clock.instant()
                val payload = CursorSessionPayload(normalizedCookie)
                val jsonBytes = json.encodeToString(
                    CursorSessionPayload.serializer(),
                    payload,
                ).encodeToByteArray()

                val encrypted = payloadCipher.encrypt(jsonBytes)
                val envelope = ProviderSessionEnvelope(
                    providerId = CURSOR_PROVIDER_ID.value,
                    localAccountId = account.localAccountId.value,
                    providerAccountId = account.providerAccountId?.value,
                    schemaVersion = 1,
                    payloadCiphertext = encrypted.ciphertext,
                    payloadNonce = encrypted.nonce,
                    createdAt = now.toString(),
                    updatedAt = now.toString(),
                )

                val snapshot = CursorUsageMapper.map(
                    dto = usageResult.dto,
                    localAccountId = account.localAccountId,
                    providerAccountId = account.providerAccountId,
                    fetchedAt = now,
                    source = QuotaSnapshotSource.CookieAuth,
                )

                Result.success(ValidatedSessionImport(snapshot, envelope))
            }
        }
    }

    override suspend fun importFromApiKey(
        apiKey: String,
        account: ProviderAccount,
        apiBaseUrl: String?,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("Cursor does not support API key auth"),
        )

    override suspend fun importFromOAuthPkce(
        code: String,
        verifier: String,
        redirectUri: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(
            UnsupportedOperationException("Cursor does not support OAuth PKCE auth"),
        )

    private companion object {
        val CURSOR_PROVIDER_ID = ProviderId("cursor")
    }
}

private const val MAX_CURSOR_COOKIE_LENGTH = 16 * 1024
private const val COOKIE_HEADER_PREFIX = "cookie:"
private val CURSOR_COOKIE_HEADER_REGEX = Regex("WorkosCursorSessionToken=([^;\\s]+)", RegexOption.IGNORE_CASE)
private val WHITESPACE_REGEX = Regex("\\s")

internal fun normalizeCursorSessionCookie(raw: String): String? {
    val trimmed = raw.trim()
    val unwrapped = if (trimmed.startsWith(COOKIE_HEADER_PREFIX, ignoreCase = true)) {
        trimmed.substring(COOKIE_HEADER_PREFIX.length).trim()
    } else {
        trimmed
    }
    val extracted = CURSOR_COOKIE_HEADER_REGEX.find(unwrapped)?.groupValues?.getOrNull(1) ?: unwrapped
    val token = stripMatchingQuotes(extracted)
    val invalid = trimmed.isEmpty() ||
        trimmed.length > MAX_CURSOR_COOKIE_LENGTH ||
        token.isEmpty() ||
        WHITESPACE_REGEX.containsMatchIn(token)
    return if (invalid) {
        null
    } else {
        val separator = token.indexOf("::")
        if (separator > 0) {
            "${token.substring(0, separator)}%3A%3A${token.substring(separator + 2)}"
        } else {
            token
        }
    }
}

private fun stripMatchingQuotes(value: String): String {
    val doubleQuoted = value.startsWith('"') && value.endsWith('"')
    val singleQuoted = value.startsWith('\'') && value.endsWith('\'')
    return if (value.length >= 2 && (doubleQuoted || singleQuoted)) {
        value.substring(1, value.length - 1).trim()
    } else {
        value
    }
}
