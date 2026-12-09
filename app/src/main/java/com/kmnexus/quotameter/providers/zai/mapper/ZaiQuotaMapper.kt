package com.kmnexus.quotameter.providers.zai.mapper

import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.providers.zai.dto.ZaiQuotaResponseDto
import java.time.DateTimeException
import java.time.Instant

object ZaiQuotaMapper {
    fun map(
        dto: ZaiQuotaResponseDto,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot {
        val limits = dto.data?.limits.orEmpty()
        if (limits.isEmpty()) {
            return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        }

        val primaryIndex = limits.indexOfFirst { it.unit == PRIMARY_WINDOW_UNIT }
            .takeIf { it >= 0 } ?: 0
        val windows = deduplicateWindows(
            limits.mapIndexed { index, item ->
                item.toQuotaWindow(isPrimary = index == primaryIndex)
            },
        )

        return QuotaSnapshot(
            snapshotId = SnapshotId("zai_${localAccountId.value}-${fetchedAt}"),
            providerId = ZAI_PROVIDER_ID,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            fetchedAt = fetchedAt,
            source = source,
            planType = dto.data?.planName ?: dto.data?.level,
            windows = windows,
            credits = null,
            responseDigest = null,
        )
    }

    private fun deduplicateWindows(windows: List<QuotaWindow>): List<QuotaWindow> {
        val byId = linkedMapOf<String, QuotaWindow>()
        for (candidate in windows) {
            val key = candidate.windowId.value
            val existing = byId[key]
            if (existing == null) {
                byId[key] = candidate
            } else {
                val isPrimary = existing.isPrimaryCandidate || candidate.isPrimaryCandidate
                val preferred = if ((candidate.usedPercent ?: -1) > (existing.usedPercent ?: -1)) {
                    candidate
                } else {
                    existing
                }
                byId[key] = preferred.copy(isPrimaryCandidate = isPrimary)
            }
        }
        return byId.values.toList()
    }

    private fun ZaiQuotaResponseDto.LimitItem.toQuotaWindow(isPrimary: Boolean): QuotaWindow {
        val resetAt = nextResetTime?.takeIf { it > 0L }?.let { epochMillis ->
            try {
                Instant.ofEpochMilli(epochMillis)
            } catch (_: DateTimeException) {
                null
            }
        }

        val limit = usage?.toLong()
        val remainingLong = remaining?.toLong()
        val currentLong = currentValue?.toLong()
        val used = when {
            limit != null && remainingLong != null ->
                maxOf(limit - remainingLong, currentLong ?: Long.MIN_VALUE).coerceAtLeast(0L)
            currentLong != null -> currentLong
            else -> null
        }
        val usedPercent = if (limit != null && limit > 0L && used != null) {
            (used * PERCENT_SCALE / limit).takeIf { it.isFinite() }?.coerceIn(0.0, PERCENT_SCALE)?.toInt()
        } else {
            percentage?.takeIf { it.isFinite() }?.coerceIn(0.0, PERCENT_SCALE)?.toInt()
        }
        val availability = when {
            usedPercent == null -> QuotaWindowAvailability.Missing
            usedPercent >= PERCENT_MAX -> QuotaWindowAvailability.Depleted
            else -> QuotaWindowAvailability.Available
        }

        val windowLabel = when (unit) {
            PRIMARY_WINDOW_UNIT -> "zai_5h_window"
            SECONDARY_WINDOW_UNIT -> "zai_weekly_window"
            else -> {
                val suffix = type?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN_WINDOW_TYPE
                "zai_${suffix}_window"
            }
        }

        return QuotaWindow(
            windowId = QuotaWindowId(windowLabel),
            titleKey = windowLabel,
            usedPercent = usedPercent,
            resetAt = resetAt,
            limitWindowSeconds = when (unit) {
                PRIMARY_WINDOW_UNIT -> FIVE_HOUR_SECONDS
                SECONDARY_WINDOW_UNIT -> WEEKLY_SECONDS
                else -> null
            },
            isPrimaryCandidate = isPrimary,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.Percent,
            subLabel = type,
        )
    }

    private fun emptySnapshot(
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot = QuotaSnapshot(
        snapshotId = SnapshotId("zai_empty_${localAccountId.value}-${fetchedAt}"),
        providerId = ZAI_PROVIDER_ID,
        localAccountId = localAccountId,
        providerAccountId = providerAccountId,
        fetchedAt = fetchedAt,
        source = source,
        planType = null,
        windows = emptyList(),
        credits = null,
        responseDigest = null,
    )

    private const val PRIMARY_WINDOW_UNIT = 3
    private const val SECONDARY_WINDOW_UNIT = 6
    private const val FIVE_HOUR_SECONDS = 5 * 3600
    private const val WEEKLY_SECONDS = 7 * 24 * 3600
    private const val PERCENT_MAX = 100
    private const val PERCENT_SCALE = 100.0
    private const val UNKNOWN_WINDOW_TYPE = "unknown"
    private val ZAI_PROVIDER_ID = ProviderId("zai")
}
