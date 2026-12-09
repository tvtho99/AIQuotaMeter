package com.kmnexus.quotameter.domain.auth

import androidx.room.withTransaction
import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.dao.ProviderAccountDao
import com.kmnexus.quotameter.data.local.dao.QuotaSnapshotDao
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.data.preferences.CurrentAccountSelection
import com.kmnexus.quotameter.data.preferences.CurrentAccountStore
import com.kmnexus.quotameter.data.repository.toDomain
import com.kmnexus.quotameter.data.repository.toEntity
import com.kmnexus.quotameter.data.secure.ProviderSessionEnvelope
import com.kmnexus.quotameter.data.secure.SecureSessionStore
import com.kmnexus.quotameter.domain.model.AccountStatus
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccount
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.notification.NotificationTargetBoundary
import com.kmnexus.quotameter.providers.SessionImportRouter
import com.kmnexus.quotameter.providers.ValidatedSessionImport
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

class SessionLoginUseCase @Suppress("LongParameterList") constructor(
    private val importRouter: SessionImportRouter,
    private val database: QuotaMeterDatabase,
    private val accountDao: ProviderAccountDao,
    private val snapshotDao: QuotaSnapshotDao,
    private val currentAccountStore: CurrentAccountStore,
    private val stateGuard: VersionedStateGuard,
    private val clock: Clock = Clock.systemUTC(),
    private val notificationTargetBoundary: NotificationTargetBoundary,
    private val secureSessionStore: SecureSessionStore? = null,
) {
    suspend fun importApiKey(
        providerId: ProviderId,
        providerDisplayName: String,
        apiKey: String,
        label: String? = null,
        apiBaseUrl: String? = null,
    ): Result<ProviderAccount> = importAndPersist(providerId, providerDisplayName, label) { account ->
        importRouter.importApiKey(apiKey, account, apiBaseUrl)
    }

    suspend fun importCookie(
        providerId: ProviderId,
        providerDisplayName: String,
        cookieValue: String,
        label: String? = null,
    ): Result<ProviderAccount> = importAndPersist(providerId, providerDisplayName, label) { account ->
        importRouter.importCookie(cookieValue, account)
    }

    suspend fun importOAuthPkce(
        providerId: ProviderId,
        providerDisplayName: String,
        code: String,
        verifier: String,
        redirectUri: String,
        label: String? = null,
    ): Result<ProviderAccount> = importAndPersist(providerId, providerDisplayName, label) { account ->
        importRouter.importOAuthPkce(code, verifier, redirectUri, account)
    }

    suspend fun reloginApiKey(
        localAccountId: LocalAccountId,
        apiKey: String,
        apiBaseUrl: String? = null,
    ): Result<ProviderAccount> = reloginAndPersist(localAccountId) { account ->
        importRouter.importApiKey(apiKey, account, apiBaseUrl)
    }

    suspend fun reloginCookie(
        localAccountId: LocalAccountId,
        cookieValue: String,
    ): Result<ProviderAccount> = reloginAndPersist(localAccountId) { account ->
        importRouter.importCookie(cookieValue, account)
    }

    suspend fun reloginOAuthPkce(
        localAccountId: LocalAccountId,
        code: String,
        verifier: String,
        redirectUri: String,
    ): Result<ProviderAccount> = reloginAndPersist(localAccountId) { account ->
        importRouter.importOAuthPkce(code, verifier, redirectUri, account)
    }

    private suspend fun reloginAndPersist(
        localAccountId: LocalAccountId,
        importFn: suspend (ProviderAccount) -> Result<ValidatedSessionImport>,
    ): Result<ProviderAccount> {
        val existing = accountDao.getById(localAccountId.value)?.toDomain()
            ?: return Result.failure(IllegalStateException("Account not found for re-login: ${localAccountId.value}"))
        val account = existing.copy(status = AccountStatus.Active, updatedAt = clock.instant())
        val importResult = importFn(account)
        val result: Result<ProviderAccount>
        if (importResult.isFailure) {
            result = Result.failure(importResult.exceptionOrNull() ?: RuntimeException("Unknown import error"))
        } else {
            val validated = importResult.getOrThrow()
            result = if (hasProviderAccountMismatch(existing, validated)) {
                Result.failure(IllegalStateException(ERROR_ACCOUNT_MISMATCH))
            } else {
                persistRelogin(localAccountId, account, validated)
            }
        }
        return result
    }

    private suspend fun persistRelogin(
        localAccountId: LocalAccountId,
        account: ProviderAccount,
        validated: ValidatedSessionImport,
    ): Result<ProviderAccount> {
        stateGuard.beginEdit()
        try {
            return notificationTargetBoundary.serialize {
                val stillAlive = accountDao.getById(localAccountId.value)
                    ?.takeIf { !it.status.equals(AccountStatus.Deleted.name, ignoreCase = true) }
                    ?.toDomain()
                if (stillAlive == null) {
                    Result.failure(
                        IllegalStateException(
                            "Re-login discarded: account ${localAccountId.value} " +
                                "was deleted while the credential was being validated",
                        ),
                    )
                } else {
                    val importedId = resolvedProviderAccountId(validated)
                    val collision = stillAlive.providerAccountId == null &&
                        importedId != null &&
                        accountDao.findActiveByProviderAccountId(stillAlive.providerId, importedId)
                            ?.let { it.localAccountId != stillAlive.localAccountId } == true
                    if (collision) {
                        Result.failure(IllegalStateException(ERROR_ACCOUNT_MISMATCH))
                    } else {
                        val finalAccount = account.copy(
                            providerAccountId = stillAlive.providerAccountId ?: importedId,
                            lastSuccessfulRefreshAt = validated.snapshot.fetchedAt,
                        )
                        val finalEnvelope = validated.sessionEnvelope.rekeyFor(finalAccount)
                        val finalSnapshot = validated.snapshot.rekeyFor(finalAccount)
                        commitWithCompensation(
                            envelope = finalEnvelope,
                            writeRows = {
                                database.withTransaction {
                                    accountDao.upsert(finalAccount.toEntity())
                                    snapshotDao.insert(finalSnapshot.toEntity())
                                }
                            },
                            writeSelection = null,
                        )
                        Result.success(finalAccount)
                    }
                }
            }
        } finally {
            stateGuard.endEdit()
        }
    }

    private suspend fun importAndPersist(
        providerId: ProviderId,
        providerDisplayName: String,
        label: String?,
        importFn: suspend (ProviderAccount) -> Result<ValidatedSessionImport>,
    ): Result<ProviderAccount> {
        val now = clock.instant()
        val provisionalLocalId = LocalAccountId("${providerId.value}-${UUID.randomUUID()}")
        val provisionalAccount = ProviderAccount.createNew(
            localAccountId = provisionalLocalId,
            providerId = providerId,
            providerAccountId = null,
            displayName = resolveDisplayName(accountDao, providerId, providerDisplayName, label),
            now = now,
        )

        val importResult = importFn(provisionalAccount)
        if (importResult.isFailure) {
            return Result.failure(
                importResult.exceptionOrNull() ?: RuntimeException("Unknown import error"),
            )
        }
        val validated = importResult.getOrThrow()
        val commitRequest = ImportCommitRequest(
            provisionalAccount = provisionalAccount,
            providerDisplayName = providerDisplayName,
            label = label,
            importedProviderAccountId = resolvedProviderAccountId(validated),
            validated = validated,
            now = now,
        )

        stateGuard.beginEdit()
        try {
            return notificationTargetBoundary.serialize {
                val targetAccount = resolveImportTargetAccount(
                    accountDao = accountDao,
                    request = commitRequest,
                )
                val finalEnvelope = validated.sessionEnvelope.rekeyFor(targetAccount)
                val finalSnapshot = validated.snapshot.rekeyFor(targetAccount)
                val selectionNeedsWrite = currentAccountStore.currentAccountSelection() == null
                commitWithCompensation(
                    envelope = finalEnvelope,
                    writeRows = {
                        database.withTransaction {
                            accountDao.upsert(targetAccount.toEntity())
                            snapshotDao.insert(finalSnapshot.toEntity())
                        }
                    },
                    writeSelection = if (selectionNeedsWrite) {
                        CurrentAccountSelection(
                            providerId = providerId,
                            localAccountId = targetAccount.localAccountId,
                        )
                    } else {
                        null
                    },
                )
                Result.success(targetAccount)
            }
        } finally {
            stateGuard.endEdit()
        }
    }

    private suspend fun commitWithCompensation(
        envelope: ProviderSessionEnvelope,
        writeRows: suspend () -> Unit,
        writeSelection: CurrentAccountSelection?,
    ) {
        val store = secureSessionStore
        var previousEnvelope: ProviderSessionEnvelope? = null
        var envelopeWritten = false
        var selectionWritten = false
        val previousSelection = currentAccountStore.currentAccountSelection()

        val commitResult = runCatching {
            if (store != null) {
                previousEnvelope = store.load(
                    providerId = envelope.providerId,
                    localAccountId = envelope.localAccountId,
                )
                store.save(envelope)
                envelopeWritten = true
            }
            if (writeSelection != null) {
                currentAccountStore.updateCurrentAccountSelection(writeSelection)
                selectionWritten = true
            }
            writeRows()
        }
        commitResult.exceptionOrNull()?.let { throwable ->
            withContext(NonCancellable) {
                if (selectionWritten) {
                    runCatching { currentAccountStore.updateCurrentAccountSelection(previousSelection) }
                }
                if (envelopeWritten && store != null) {
                    runCatching {
                        if (previousEnvelope == null) {
                            store.delete(
                                providerId = envelope.providerId,
                                localAccountId = envelope.localAccountId,
                            )
                        } else {
                            store.save(previousEnvelope)
                        }
                    }
                }
            }
            throw throwable
        }
    }
}

private const val MAX_DISPLAY_NAME_LENGTH = 80
private const val ERROR_ACCOUNT_MISMATCH = "error_account_mismatch"

private class ImportCommitRequest(
    val provisionalAccount: ProviderAccount,
    val providerDisplayName: String,
    val label: String?,
    val importedProviderAccountId: ProviderAccountId?,
    val validated: ValidatedSessionImport,
    val now: Instant,
)

private suspend fun resolveImportTargetAccount(
    accountDao: ProviderAccountDao,
    request: ImportCommitRequest,
): ProviderAccount {
    val providerId = request.provisionalAccount.providerId
    val existing = request.importedProviderAccountId?.let {
        accountDao.findActiveByProviderAccountId(providerId, it)
    }
    return if (existing != null) {
        existing.copy(
            status = AccountStatus.Active,
            updatedAt = request.now,
            lastSuccessfulRefreshAt = request.validated.snapshot.fetchedAt,
        )
    } else {
        val finalName = resolveImportedDisplayName(
            accountDao = accountDao,
            providerId = providerId,
            providerDisplayName = request.providerDisplayName,
            explicitLabel = request.label,
            resolvedDisplayName = request.validated.resolvedDisplayName,
        )
        ProviderAccount.createNew(
            localAccountId = request.provisionalAccount.localAccountId,
            providerId = providerId,
            providerAccountId = request.importedProviderAccountId,
            displayName = finalName,
            now = request.now,
        ).copy(lastSuccessfulRefreshAt = request.validated.snapshot.fetchedAt)
    }
}

private suspend fun ProviderAccountDao.findActiveByProviderAccountId(
    providerId: ProviderId,
    providerAccountId: ProviderAccountId,
): ProviderAccount? =
    getByProviderAccountId(providerId.value, providerAccountId.value)
        ?.takeIf { !it.status.equals(AccountStatus.Deleted.name, ignoreCase = true) }
        ?.toDomain()

private fun resolvedProviderAccountId(validated: ValidatedSessionImport): ProviderAccountId? =
    validated.resolvedProviderAccountId
        ?: validated.snapshot.providerAccountId
        ?: validated.sessionEnvelope.providerAccountId?.takeIf { it.isNotBlank() }?.let(::ProviderAccountId)

private fun hasProviderAccountMismatch(
    existing: ProviderAccount,
    validated: ValidatedSessionImport,
): Boolean {
    val expectedId = existing.providerAccountId?.value
    val importedId = resolvedProviderAccountId(validated)?.value
    return expectedId != null && importedId != null && importedId != expectedId
}

private fun ProviderSessionEnvelope.rekeyFor(account: ProviderAccount): ProviderSessionEnvelope =
    copy(
        localAccountId = account.localAccountId.value,
        providerAccountId = account.providerAccountId?.value,
    )

private fun QuotaSnapshot.rekeyFor(account: ProviderAccount): QuotaSnapshot =
    if (localAccountId == account.localAccountId && providerAccountId == account.providerAccountId) {
        this
    } else {
        copy(
            snapshotId = SnapshotId("${account.providerId.value}_${account.localAccountId.value}-$fetchedAt"),
            localAccountId = account.localAccountId,
            providerAccountId = account.providerAccountId,
        )
    }

private suspend fun resolveImportedDisplayName(
    accountDao: ProviderAccountDao,
    providerId: ProviderId,
    providerDisplayName: String,
    explicitLabel: String?,
    resolvedDisplayName: String?,
): String =
    explicitLabel?.let(::sanitizeDisplayName)?.takeIf { it.isNotEmpty() }
        ?: resolvedDisplayName?.let(::sanitizeDisplayName)?.takeIf { it.isNotEmpty() }
        ?: resolveDisplayName(accountDao, providerId, providerDisplayName, null)

private suspend fun resolveDisplayName(
    accountDao: ProviderAccountDao,
    providerId: ProviderId,
    providerDisplayName: String,
    label: String?,
): String {
    val sanitizedLabel = label?.let(::sanitizeDisplayName)
    if (!sanitizedLabel.isNullOrEmpty()) {
        return sanitizedLabel
    }
    val base = sanitizeDisplayName(providerDisplayName)
        .ifEmpty { sanitizeDisplayName(providerId.value) }
    val existingCount = accountDao.listByProvider(providerId.value).size
    return if (existingCount == 0) {
        base
    } else {
        val suffix = " #${existingCount + 1}"
        "${base.take((MAX_DISPLAY_NAME_LENGTH - suffix.length).coerceAtLeast(0))}$suffix"
    }
}

private fun sanitizeDisplayName(raw: String): String =
    raw.filterNot { it.isISOControl() }
        .trim()
        .take(MAX_DISPLAY_NAME_LENGTH)
