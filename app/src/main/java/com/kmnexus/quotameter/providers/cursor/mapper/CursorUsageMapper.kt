package com.kmnexus.quotameter.providers.cursor.mapper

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
import com.kmnexus.quotameter.providers.cursor.dto.CursorUsageBucket
import com.kmnexus.quotameter.providers.cursor.dto.CursorUsageResponseDto
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

object CursorUsageMapper {
    fun map(
        dto: CursorUsageResponseDto,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot {
        val usage = dto.individualUsage
            ?: return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        val cycleStart = parseTimestamp(dto.billingCycleStart)
        val cycleEnd = parseTimestamp(dto.billingCycleEnd)
        val windowSeconds = windowDurationSeconds(cycleStart, cycleEnd)
        val cycle = BillingCycle(resetAt = cycleEnd, limitWindowSeconds = windowSeconds)
        val planBucket = preferEnabledBucket(usage.plan, usage.overall)

        val windows = buildList {
            planBucket?.let { plan ->
                buildWindow(
                    bucket = plan,
                    spec = WindowSpec("cursor_plan", "cursor_plan_window", "Plan", isPrimary = true),
                    preferRawRatio = false,
                    cycle = cycle,
                )?.let { add(it) }
            }
            usage.onDemand?.takeIf { it.enabled != false }?.let { od ->
                buildWindow(
                    bucket = od,
                    spec = WindowSpec("cursor_on_demand", "cursor_on_demand_window", "On Demand", isPrimary = false),
                    preferRawRatio = true,
                    cycle = cycle,
                )?.let { add(it) }
            }
        }

        if (windows.isEmpty()) {
            return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        }

        return QuotaSnapshot(
            snapshotId = SnapshotId("cursor_${localAccountId.value}-${fetchedAt}"),
            providerId = CURSOR_PROVIDER_ID,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            fetchedAt = fetchedAt,
            source = source,
            planType = dto.membershipType,
            windows = windows,
            credits = null,
            responseDigest = null,
        )
    }

    private fun preferEnabledBucket(
        primary: CursorUsageBucket?,
        fallback: CursorUsageBucket?,
    ): CursorUsageBucket? =
        if (primary?.enabled == false && fallback?.enabled == true) fallback else (primary ?: fallback)

    private data class WindowSpec(
        val windowId: String,
        val titleKey: String,
        val subLabel: String,
        val isPrimary: Boolean,
    )

    private data class BillingCycle(
        val resetAt: Instant?,
        val limitWindowSeconds: Int?,
    )

    private fun buildWindow(
        bucket: CursorUsageBucket,
        spec: WindowSpec,
        preferRawRatio: Boolean,
        cycle: BillingCycle,
    ): QuotaWindow? {
        val used = bucket.used
        val limit = bucket.limit
        val percentUsed = bucket.totalPercentUsed
        if (percentUsed == null && used == null && limit == null) return null

        val rawRatioPercent = if (used != null && limit != null && limit > 0) {
            (used * PERCENT_SCALE / limit).coerceIn(0.0, PERCENT_SCALE).toInt()
        } else {
            null
        }
        val explicitPercent = percentUsed?.coerceIn(0.0, PERCENT_SCALE)?.toInt()
        val usedPercent = if (preferRawRatio) {
            rawRatioPercent ?: explicitPercent
        } else {
            explicitPercent ?: rawRatioPercent
        }
        val availability = when {
            usedPercent == null -> QuotaWindowAvailability.Missing
            usedPercent >= PERCENT_MAX -> QuotaWindowAvailability.Depleted
            else -> QuotaWindowAvailability.Available
        }

        return QuotaWindow(
            windowId = QuotaWindowId(spec.windowId),
            titleKey = spec.titleKey,
            usedPercent = usedPercent,
            resetAt = cycle.resetAt,
            limitWindowSeconds = cycle.limitWindowSeconds,
            isPrimaryCandidate = spec.isPrimary,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.Percent,
            subLabel = spec.subLabel,
        )
    }

    private fun parseTimestamp(element: JsonElement?): Instant? {
        val primitive = element as? JsonPrimitive ?: return null
        val numeric = primitive.doubleOrNull
            ?: primitive.contentOrNull?.trim()?.takeIf { NUMERIC_PATTERN.matches(it) }?.toDoubleOrNull()
        val text = primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        return when {
            numeric != null && numeric.isFinite() && numeric > 0.0 -> {
                val epochMillis = if (numeric > EPOCH_MILLIS_THRESHOLD) {
                    numeric.toLong()
                } else {
                    (numeric * MILLIS_PER_SECOND).toLong()
                }
                Instant.ofEpochMilli(epochMillis)
            }
            text != null -> runCatching { Instant.parse(text) }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
            else -> null
        }
    }

    private fun windowDurationSeconds(start: Instant?, end: Instant?): Int? {
        if (start == null || end == null || !end.isAfter(start)) return null
        return Duration.between(start, end).seconds.takeIf { it in 1..Int.MAX_VALUE }?.toInt()
    }

    private fun emptySnapshot(
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot = QuotaSnapshot(
        snapshotId = SnapshotId("cursor_empty_${localAccountId.value}-${fetchedAt}"),
        providerId = CURSOR_PROVIDER_ID,
        localAccountId = localAccountId,
        providerAccountId = providerAccountId,
        fetchedAt = fetchedAt,
        source = source,
        planType = null,
        windows = emptyList(),
        credits = null,
        responseDigest = null,
    )

    private const val PERCENT_SCALE = 100.0
    private const val PERCENT_MAX = 100
    private const val EPOCH_MILLIS_THRESHOLD = 1e12
    private const val MILLIS_PER_SECOND = 1000.0
    private val NUMERIC_PATTERN = Regex("^\\d+(?:\\.\\d+)?$")
    private val CURSOR_PROVIDER_ID = ProviderId("cursor")
}
