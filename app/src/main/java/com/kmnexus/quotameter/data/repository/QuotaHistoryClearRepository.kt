package com.kmnexus.quotameter.data.repository

import androidx.room.withTransaction
import com.kmnexus.quotameter.core.concurrency.VersionedStateGuard
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearResult
import com.kmnexus.quotameter.domain.settings.QuotaHistoryClearUseCase

class QuotaHistoryClearRepository(
    private val database: QuotaMeterDatabase,
    private val currentAccountReader: CurrentAccountReader,
    private val stateGuard: VersionedStateGuard,
) : QuotaHistoryClearUseCase {
    override suspend fun clearCurrentAccountHistory(): QuotaHistoryClearResult {
        stateGuard.beginEdit()
        try {
            val selection = currentAccountReader.currentAccountSelection()
                ?: return QuotaHistoryClearResult(deletedQuotaSnapshots = 0, deletedRefreshAttempts = 0)

            return database.withTransaction {
                val providerId = selection.providerId.value
                val localAccountId = selection.localAccountId.value
                val deletedSnapshots = database.quotaSnapshotDao().deleteForAccount(
                    providerId = providerId,
                    localAccountId = localAccountId,
                )
                val deletedAttempts = database.refreshAttemptDao().deleteForAccount(
                    providerId = providerId,
                    localAccountId = localAccountId,
                )
                database.alertStateDao().deleteForAccount(
                    providerId = providerId,
                    localAccountId = localAccountId,
                )
                QuotaHistoryClearResult(
                    deletedQuotaSnapshots = deletedSnapshots,
                    deletedRefreshAttempts = deletedAttempts,
                )
            }
        } finally {
            stateGuard.endEdit()
        }
    }

    override suspend fun clearAllHistory(): QuotaHistoryClearResult {
        stateGuard.beginEdit()
        try {
            return database.withTransaction {
                val deletedSnapshots = database.quotaSnapshotDao().deleteAll()
                val deletedAttempts = database.refreshAttemptDao().deleteAll()
                database.alertStateDao().deleteAll()
                QuotaHistoryClearResult(
                    deletedQuotaSnapshots = deletedSnapshots,
                    deletedRefreshAttempts = deletedAttempts,
                )
            }
        } finally {
            stateGuard.endEdit()
        }
    }
}
