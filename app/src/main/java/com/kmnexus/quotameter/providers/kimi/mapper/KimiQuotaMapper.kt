package com.kmnexus.quotameter.providers.kimi.mapper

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
import com.kmnexus.quotameter.providers.kimi.dto.KimiQuotaResponseDto
import java.time.Instant
import java.time.OffsetDateTime

object KimiQuotaMapper {
    fun map(
        dto: KimiQuotaResponseDto,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot {
        val usage = dto.codingUsage()
            ?: return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)

        val windows = buildList {
            usage.limits.firstOrNull()?.let { rate ->
                rate.detail?.let { detail ->
                    val w = rate.window
                    add(
                        detailToWindow(
                            detail = detail,
                            windowId = "kimi_rate_window",
                            limitWindowSeconds = w?.let { windowSeconds(it.duration, it.timeUnit) },
                            isPrimary = true,
                            subLabel = w?.let { "${it.duration ?: ""} ${it.timeUnit ?: ""}".trim() },
                        ),
                    )
                }
            }
            usage.detail?.let { cycle ->
                add(
                    detailToWindow(
                        detail = cycle,
                        windowId = "kimi_weekly_window",
                        limitWindowSeconds = null,
                        isPrimary = false,
                        subLabel = null,
                    ),
                )
            }
        }

        if (windows.isEmpty()) {
            return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        }

        return QuotaSnapshot(
            snapshotId = SnapshotId("kimi_${localAccountId.value}-${fetchedAt}"),
            providerId = KIMI_PROVIDER_ID,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            fetchedAt = fetchedAt,
            source = source,
            planType = null,
            windows = windows,
            credits = null,
            responseDigest = null,
        )
    }

    private fun detailToWindow(
        detail: KimiQuotaResponseDto.Detail,
        windowId: String,
        limitWindowSeconds: Int?,
        isPrimary: Boolean,
        subLabel: String?,
    ): QuotaWindow {
        val limit = detail.limit?.toIntOrNull() ?: 0
        val remaining = detail.remaining?.toIntOrNull()
        val used = detail.used?.toIntOrNull()
            ?: remaining?.let { (limit - it).coerceAtLeast(0) }
        val usedPercent = if (limit > 0 && used != null) {
            (used * 100.0 / limit).coerceIn(0.0, 100.0).toInt()
        } else {
            null
        }
        val availability = when {
            limit <= 0 || usedPercent == null -> QuotaWindowAvailability.Missing
            remaining != null && remaining <= 0 -> QuotaWindowAvailability.Depleted
            used != null && used >= limit -> QuotaWindowAvailability.Depleted
            else -> QuotaWindowAvailability.Available
        }

        return QuotaWindow(
            windowId = QuotaWindowId(windowId),
            titleKey = windowId,
            usedPercent = usedPercent,
            resetAt = parseIso(detail.resetTime),
            limitWindowSeconds = limitWindowSeconds,
            isPrimaryCandidate = isPrimary,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.Percent,
            usedCount = used,
            limitCount = limit,
            subLabel = subLabel?.takeIf { it.isNotBlank() },
        )
    }

    private fun windowSeconds(duration: Int?, timeUnit: String?): Int? {
        if (duration == null || duration <= 0) return null
        val multiplier = when (timeUnit) {
            "TIME_UNIT_MINUTE" -> 60L
            "TIME_UNIT_HOUR" -> 3600L
            "TIME_UNIT_DAY" -> 86400L
            else -> return null
        }
        return (duration * multiplier).takeIf { it <= Int.MAX_VALUE }?.toInt()
    }

    private fun parseIso(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return runCatching { Instant.parse(value) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
    }

    private fun emptySnapshot(
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot = QuotaSnapshot(
        snapshotId = SnapshotId("kimi_empty_${localAccountId.value}-${fetchedAt}"),
        providerId = KIMI_PROVIDER_ID,
        localAccountId = localAccountId,
        providerAccountId = providerAccountId,
        fetchedAt = fetchedAt,
        source = source,
        planType = null,
        windows = emptyList(),
        credits = null,
        responseDigest = null,
    )

    private val KIMI_PROVIDER_ID = ProviderId("kimi")
}
