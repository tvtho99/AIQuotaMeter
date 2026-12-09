package com.kmnexus.quotameter.app

import com.kmnexus.quotameter.data.local.dao.QuotaSnapshotDao
import com.kmnexus.quotameter.data.preferences.CurrentAccountReader
import com.kmnexus.quotameter.data.repository.toDomain
import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability

data class NotificationWindowChoice(
    val windowId: QuotaWindowId,
    val limitWindowSeconds: Int? = null,
)

fun interface NotificationWindowChoicesLoader {
    /** Latest snapshot windows for [providerId]/[localAccountId]; null args -> current account. */
    suspend fun windowChoices(providerId: ProviderId?, localAccountId: LocalAccountId?): List<NotificationWindowChoice>
}

class DefaultNotificationWindowChoicesLoader(
    private val currentAccountReader: CurrentAccountReader,
    private val quotaSnapshotDao: QuotaSnapshotDao,
) : NotificationWindowChoicesLoader {
    override suspend fun windowChoices(
        providerId: ProviderId?,
        localAccountId: LocalAccountId?,
    ): List<NotificationWindowChoice> {
        val resolvedProvider: ProviderId
        val resolvedLocal: LocalAccountId
        if (providerId != null && localAccountId != null) {
            resolvedProvider = providerId
            resolvedLocal = localAccountId
        } else {
            val selection = currentAccountReader.currentAccountSelection() ?: return emptyList()
            resolvedProvider = selection.providerId
            resolvedLocal = selection.localAccountId
        }
        val snapshot = quotaSnapshotDao.getLatestForAccount(
            providerId = resolvedProvider.value,
            localAccountId = resolvedLocal.value,
        )?.toDomain() ?: return emptyList()
        return snapshot.windows
            .filterNot { it.availability == QuotaWindowAvailability.Missing }
            .map { NotificationWindowChoice(it.windowId, it.limitWindowSeconds) }
    }
}
