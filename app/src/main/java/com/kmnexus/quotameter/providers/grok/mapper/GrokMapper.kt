package com.kmnexus.quotameter.providers.grok.mapper

import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.Credits
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.providers.grok.dto.GrokBillingResponseDto
import java.time.Instant
import java.time.OffsetDateTime

object GrokMapper {
    fun map(
        dto: GrokBillingResponseDto,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot =
        QuotaSnapshot(
            snapshotId = SnapshotId(
                "grok:${localAccountId.value}:${fetchedAt.toEpochMilli()}:${source.name}",
            ),
            providerId = GROK_PROVIDER_ID,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            fetchedAt = fetchedAt,
            source = source,
            planType = null,
            windows = listOf(toUsageWindow(dto)),
            credits = dto.prepaidBalance?.takeIf { it.isFinite() }?.let { prepaidBalance ->
                Credits(hasCredits = true, unlimited = false, balance = prepaidBalance)
            },
            responseDigest = null,
        )

    private fun toUsageWindow(dto: GrokBillingResponseDto): QuotaWindow {
        val period = dto.currentPeriod
        val end = if (period != null) period.end else dto.billingPeriodEnd
        val computedMonthlyPercent = computedMonthlyPercent(dto)
        val rawPercent = dto.creditUsagePercent ?: computedMonthlyPercent
        val usedPercent = rawPercent
            ?.takeIf { it.isFinite() }
            ?.coerceIn(0.0, PERCENT_SCALE)
            ?.toInt()
        val resetAt = parseIso(end)
        val resetDecodeFailed = !end.isNullOrBlank() && resetAt == null
        val periodMissingEnd = period != null && end.isNullOrBlank()
        val available = usedPercent != null && !resetDecodeFailed && !periodMissingEnd
        val availability = when {
            resetDecodeFailed -> QuotaWindowAvailability.DecodeFailed
            available -> QuotaWindowAvailability.Available
            else -> QuotaWindowAvailability.Missing
        }
        val windowId = when {
            period?.type != null -> windowIdFor(period.type)
            dto.creditUsagePercent == null && computedMonthlyPercent != null -> MONTHLY_WINDOW_ID
            else -> windowIdFor(null)
        }

        return QuotaWindow(
            windowId = QuotaWindowId(windowId),
            titleKey = windowId,
            usedPercent = usedPercent.takeIf { available },
            resetAt = resetAt.takeIf { available },
            limitWindowSeconds = null,
            isPrimaryCandidate = true,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.Percent,
        )
    }

    private fun computedMonthlyPercent(dto: GrokBillingResponseDto): Double? {
        val limit = dto.monthlyLimit?.takeIf { it.isFinite() && it > 0.0 }
        val used = dto.used?.takeIf { it.isFinite() && it >= 0.0 }
        return if (limit != null && used != null) (used / limit) * PERCENT_SCALE else null
    }

    private fun windowIdFor(periodType: String?): String = when {
        periodType?.contains("MONTH", ignoreCase = true) == true -> MONTHLY_WINDOW_ID
        periodType?.contains("WEEK", ignoreCase = true) == true -> WEEKLY_WINDOW_ID
        periodType.isNullOrBlank() -> WEEKLY_WINDOW_ID
        else -> GENERIC_PERIOD_WINDOW_ID
    }

    private fun parseIso(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return runCatching { Instant.parse(value) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
    }

    private const val PERCENT_SCALE = 100.0
    private const val WEEKLY_WINDOW_ID = "weekly"
    private const val MONTHLY_WINDOW_ID = "monthly"
    private const val GENERIC_PERIOD_WINDOW_ID = "grok_usage_period"
    private val GROK_PROVIDER_ID = ProviderId("grok")
}
