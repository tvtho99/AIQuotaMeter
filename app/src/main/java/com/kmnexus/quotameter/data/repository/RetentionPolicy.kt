package com.kmnexus.quotameter.data.repository

import androidx.room.withTransaction
import com.kmnexus.quotameter.data.local.db.QuotaMeterDatabase
import com.kmnexus.quotameter.domain.settings.RetentionPreference
import java.time.Duration
import java.time.Instant

data class RetentionCleanupPlan(
    val deleteHistoryBefore: Instant?,
    val deleteQuotaSnapshots: Boolean,
    val deleteRefreshAttempts: Boolean,
    val deleteSessions: Boolean,
)

class RetentionPolicy private constructor(
    private val retention: Duration?,
) {
    fun evaluate(now: Instant): RetentionCleanupPlan {
        val cutoff = retention?.let(now::minus)
        return RetentionCleanupPlan(
            deleteHistoryBefore = cutoff,
            deleteQuotaSnapshots = cutoff != null,
            deleteRefreshAttempts = cutoff != null,
            deleteSessions = false,
        )
    }

    companion object {
        fun forPreference(preference: RetentionPreference): RetentionPolicy =
            RetentionPolicy(
                retention = when (preference) {
                    RetentionPreference.SevenDays -> Duration.ofDays(7)
                    RetentionPreference.ThirtyDays -> Duration.ofDays(30)
                    RetentionPreference.NinetyDays -> Duration.ofDays(90)
                    RetentionPreference.Forever -> null
                },
            )
    }
}

data class RetentionCleanupResult(
    val deletedQuotaSnapshots: Int,
    val deletedRefreshAttempts: Int,
)

interface RetentionCleanup {
    suspend fun cleanup(
        preference: RetentionPreference,
        now: Instant,
    ): RetentionCleanupResult
}

class RetentionCleanupRepository(
    private val database: QuotaMeterDatabase,
) : RetentionCleanup {
    override suspend fun cleanup(
        preference: RetentionPreference,
        now: Instant,
    ): RetentionCleanupResult {
        val plan = RetentionPolicy.forPreference(preference).evaluate(now)
        val cutoff = plan.deleteHistoryBefore
            ?: return RetentionCleanupResult(
                deletedQuotaSnapshots = 0,
                deletedRefreshAttempts = 0,
            )
        val cutoffMillis = cutoff.toEpochMilli()
        val cutoffIso = cutoff.toString()

        return database.withTransaction {
            val deletedSnapshots = database.quotaSnapshotDao().deleteFetchedBefore(cutoffMillis)
            val deletedAttempts = database.refreshAttemptDao().deleteStartedBefore(cutoffMillis)
            database.alertStateDao().deleteResetBefore(cutoffIso = cutoffIso)
            RetentionCleanupResult(
                deletedQuotaSnapshots = deletedSnapshots,
                deletedRefreshAttempts = deletedAttempts,
            )
        }
    }
}
