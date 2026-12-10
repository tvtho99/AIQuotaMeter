package com.kmnexus.quotameter.providers.antigravity.auth

import com.kmnexus.quotameter.data.secure.PayloadCipher
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.refresh.QuotaError
import com.kmnexus.quotameter.providers.SessionImporter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import com.kmnexus.quotameter.providers.antigravity.mapper.AntigravityQuotaMapper
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityGoogleIdentity
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityQuotaClient
import com.kmnexus.quotameter.providers.antigravity.network.AntigravityUserInfoClient
import com.kmnexus.quotameter.providers.antigravity.network.antigravityAccountKey
import com.kmnexus.quotameter.providers.antigravity.network.normalizeAntigravityEmail
import com.kmnexus.quotameter.providers.antigravity.session.AntigravitySessionPayload
import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder
import com.kmnexus.quotameter.providers.common.auth.JwtPayloadDecoder.strictString
import com.kmnexus.quotameter.providers.common.auth.OAuthTokenClient
import com.kmnexus.quotameter.providers.common.auth.safeTokenExpiresAtEpochSeconds
import com.kmnexus.quotameter.providers.common.auth.toSafeImporterMessageKey
import java.io.IOException
import java.security.GeneralSecurityException
import java.time.Clock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

fun interface ExistingAntigravityAccountLookup {
    suspend fun findLocalAccountId(providerId: String, providerAccountId: String): String?
}

class AntigravitySessionImporter(
    private val tokenClient: OAuthTokenClient,
    private val client: AntigravityQuotaClient,
    private val payloadCipher: PayloadCipher,
    private val userInfoClient: AntigravityUserInfoClient,
    private val sessionStore: SecureSessionStore? = null,
    private val existingAccountLookup: ExistingAntigravityAccountLookup? = null,
    private val clock: Clock = Clock.systemUTC(),
) : SessionImporter {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun importFromOAuthPkce(
        code: String,
        verifier: String,
        redirectUri: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        when (val tokenResult = tokenClient.exchangeAuthorizationCode(code, verifier, redirectUri)) {
            is OAuthTokenClient.Result.Failure ->
                Result.failure(RuntimeException(tokenResult.error.toAntigravityImporterMessageKey()))
            is OAuthTokenClient.Result.Success ->
                importWithTokens(account, tokenResult.tokens)
        }

    private suspend fun importWithTokens(
        account: ProviderAccount,
        tokens: OAuthTokenClient.OAuthTokens,
    ): Result<ValidatedSessionImport> =
        when (val identityResult = resolveIdentity(tokens)) {
            is IdentityOutcome.Failure ->
                Result.failure(RuntimeException(identityResult.error.toAntigravityImporterMessageKey()))
            is IdentityOutcome.Success -> {
                val previousSession = loadPreviousSession(account, identityResult.identity.accountKey)
                when (val quotaResult = client.fetchQuota(tokens.accessToken, previousSession?.projectId)) {
                    is AntigravityQuotaClient.Result.Failure ->
                        Result.failure(RuntimeException(quotaResult.error.toAntigravityImporterMessageKey()))
                    is AntigravityQuotaClient.Result.Success ->
                        Result.success(
                            buildValidatedImport(
                                account = account,
                                tokens = tokens,
                                identity = identityResult.identity,
                                previousSession = previousSession,
                                quotaResult = quotaResult,
                            ),
                        )
                }
            }
        }

    private suspend fun resolveIdentity(tokens: OAuthTokenClient.OAuthTokens): IdentityOutcome =
        when (val result = userInfoClient.fetchIdentity(tokens.accessToken)) {
            is AntigravityUserInfoClient.Result.Success -> IdentityOutcome.Success(result.identity)
            is AntigravityUserInfoClient.Result.Failure -> {
                if (result.error is QuotaError.AuthRequired) {
                    IdentityOutcome.Failure(result.error)
                } else {
                    identityFromIdToken(tokens.idToken)?.let(IdentityOutcome::Success)
                        ?: IdentityOutcome.Failure(result.error)
                }
            }
        }

    private fun identityFromIdToken(idToken: String?): AntigravityGoogleIdentity? {
        val claims = JwtPayloadDecoder.decode(idToken)
        val normalizedEmail = claims?.let { normalizeAntigravityEmail(it.strictString("email")) }
        return normalizedEmail?.let { email ->
            AntigravityGoogleIdentity(
                email = email,
                accountKey = antigravityAccountKey(email),
                name = claims.strictString("name"),
            )
        }
    }

    private suspend fun loadPreviousSession(
        account: ProviderAccount,
        accountKey: String,
    ): AntigravitySessionPayload? {
        val store = sessionStore
        val envelope = if (store == null) {
            null
        } else {
            store.load(ANTIGRAVITY_PROVIDER_ID.value, account.localAccountId.value)
                ?: existingAccountLookup
                    ?.findLocalAccountId(ANTIGRAVITY_PROVIDER_ID.value, accountKey)
                    ?.let { existingId -> store.load(ANTIGRAVITY_PROVIDER_ID.value, existingId) }
        }
        return envelope?.let(::decodeSessionOrNull)
    }

    private fun decodeSessionOrNull(envelope: ProviderSessionEnvelope): AntigravitySessionPayload? =
        try {
            json.decodeFromString<AntigravitySessionPayload>(
                payloadCipher.decrypt(envelope.payloadCiphertext, envelope.payloadNonce).decodeToString(),
            )
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        }

    private fun buildValidatedImport(
        account: ProviderAccount,
        tokens: OAuthTokenClient.OAuthTokens,
        identity: AntigravityGoogleIdentity,
        previousSession: AntigravitySessionPayload?,
        quotaResult: AntigravityQuotaClient.Result.Success,
    ): ValidatedSessionImport {
        val now = clock.instant()
        val providerAccountId = ProviderAccountId(identity.accountKey)
        val effectiveRefreshToken = tokens.refreshToken?.takeIf { it.isNotBlank() }
            ?: previousSession?.refreshToken?.takeIf { it.isNotBlank() }
        val payload = AntigravitySessionPayload(
            accessToken = tokens.accessToken,
            refreshToken = effectiveRefreshToken,
            tokenExpiresAtEpochSeconds = safeTokenExpiresAtEpochSeconds(now, tokens.expiresInSeconds),
            planTier = quotaResult.tier,
            projectId = quotaResult.projectId ?: previousSession?.projectId,
            accountEmail = identity.email,
        )
        val jsonBytes = json.encodeToString(AntigravitySessionPayload.serializer(), payload).encodeToByteArray()
        val encrypted = payloadCipher.encrypt(jsonBytes)
        val envelope = ProviderSessionEnvelope(
            providerId = ANTIGRAVITY_PROVIDER_ID.value,
            localAccountId = account.localAccountId.value,
            providerAccountId = providerAccountId.value,
            schemaVersion = 1,
            payloadCiphertext = encrypted.ciphertext,
            payloadNonce = encrypted.nonce,
            createdAt = now.toString(),
            updatedAt = now.toString(),
        )
        val snapshot = if (quotaResult.summary != null) {
            AntigravityQuotaMapper.mapSummary(
                dto = quotaResult.summary,
                tier = quotaResult.tier,
                localAccountId = account.localAccountId,
                providerAccountId = providerAccountId,
                fetchedAt = now,
                source = QuotaSnapshotSource.OAuthPkceLogin,
            )
        } else {
            AntigravityQuotaMapper.map(
                tier = quotaResult.tier,
                models = quotaResult.models,
                localAccountId = account.localAccountId,
                providerAccountId = providerAccountId,
                fetchedAt = now,
                source = QuotaSnapshotSource.OAuthPkceLogin,
            )
        }
        return ValidatedSessionImport(
            snapshot = snapshot,
            sessionEnvelope = envelope,
            resolvedProviderAccountId = providerAccountId,
            resolvedDisplayName = identity.email,
        )
    }

    private fun QuotaError.toAntigravityImporterMessageKey(): String =
        when {
            diagnosticsDigest == AntigravityQuotaClient.VERIFICATION_REQUIRED_DIGEST ->
                ANTIGRAVITY_VERIFICATION_REQUIRED_KEY
            diagnosticsDigest?.endsWith(CLIENT_CONFIG_DIGEST_SUFFIX) == true ->
                ANTIGRAVITY_OAUTH_NOT_CONFIGURED_KEY
            this is QuotaError.Network -> {
                val safeCode = diagnosticsDigest?.takeIf { SAFE_DIAGNOSTIC_CODE.matches(it) }
                if (safeCode != null) {
                    "$ANTIGRAVITY_SIGN_IN_NETWORK_PREFIX$safeCode"
                } else {
                    ANTIGRAVITY_SIGN_IN_NETWORK_KEY
                }
            }
            else -> toSafeImporterMessageKey()
        }

    override suspend fun importFromApiKey(
        apiKey: String,
        account: ProviderAccount,
        apiBaseUrl: String?,
    ): Result<ValidatedSessionImport> =
        Result.failure(UnsupportedOperationException("Antigravity does not support API key auth"))

    override suspend fun importFromCookie(
        cookieJson: String,
        account: ProviderAccount,
    ): Result<ValidatedSessionImport> =
        Result.failure(UnsupportedOperationException("Antigravity does not support cookie auth"))

    private sealed interface IdentityOutcome {
        data class Success(val identity: AntigravityGoogleIdentity) : IdentityOutcome
        data class Failure(val error: QuotaError) : IdentityOutcome
    }

    private companion object {
        val ANTIGRAVITY_PROVIDER_ID = ProviderId("antigravity")
        const val ANTIGRAVITY_VERIFICATION_REQUIRED_KEY = "antigravity_verification_required"
        const val ANTIGRAVITY_OAUTH_NOT_CONFIGURED_KEY = "antigravity_oauth_not_configured"
        const val ANTIGRAVITY_SIGN_IN_NETWORK_KEY = "antigravity_sign_in_network"
        const val ANTIGRAVITY_SIGN_IN_NETWORK_PREFIX = "antigravity_sign_in_network:"
        const val CLIENT_CONFIG_DIGEST_SUFFIX = "_client_config"
        val SAFE_DIAGNOSTIC_CODE = Regex("^[a-z0-9_]{1,64}$")
    }
}
