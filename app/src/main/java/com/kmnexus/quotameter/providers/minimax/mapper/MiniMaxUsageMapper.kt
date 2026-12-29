package com.kmnexus.quotameter.providers.minimax.mapper

import com.kmnexus.quotameter.domain.model.LocalAccountId
import com.kmnexus.quotameter.domain.model.ProviderAccountId
import com.kmnexus.quotameter.domain.model.ProviderId
import com.kmnexus.quotameter.domain.model.QuotaWindowId
import com.kmnexus.quotameter.domain.model.SnapshotId
import com.kmnexus.quotameter.domain.quota.QuotaModelBucket
import com.kmnexus.quotameter.domain.quota.QuotaSnapshot
import com.kmnexus.quotameter.domain.quota.QuotaSnapshotSource
import com.kmnexus.quotameter.domain.quota.QuotaWindow
import com.kmnexus.quotameter.domain.quota.QuotaWindowAvailability
import com.kmnexus.quotameter.domain.quota.QuotaWindowDisplayKind
import com.kmnexus.quotameter.providers.minimax.dto.MiniMaxUsageResponseDto
import com.kmnexus.quotameter.providers.minimax.dto.MiniMaxUsageResponseDto.ModelRemain
import java.time.DateTimeException
import java.time.Instant

object MiniMaxUsageMapper {
    fun map(
        dto: MiniMaxUsageResponseDto,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot {
        val modelRemains = dto.effectiveModelRemains.filter { it.current_interval_status != NO_PERMISSION_STATUS }
        if (modelRemains.isEmpty()) {
            return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        }

        val textGenModels = modelRemains.filter { isTextGeneration(it.model_name) }
        val nonTextGenModels = modelRemains.filter { !isTextGeneration(it.model_name) }

        val modelBuckets = buildModelBuckets(nonTextGenModels)
        val primaryWindow = buildPrimaryWindow(textGenModels)?.copy(modelBuckets = modelBuckets)
            ?: modelBuckets.takeIf { it.isNotEmpty() }?.let(::buildBucketsOnlyWindow)
        val secondaryWindow = buildSecondaryWindow(textGenModels)

        val windows = buildList {
            if (primaryWindow != null) add(primaryWindow)
            if (secondaryWindow != null) add(secondaryWindow)
        }

        if (windows.isEmpty()) {
            return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        }

        return QuotaSnapshot(
            snapshotId = SnapshotId("mm_${localAccountId.value}-${fetchedAt}"),
            providerId = MINIMAX_PROVIDER_ID,
            localAccountId = localAccountId,
            providerAccountId = providerAccountId,
            fetchedAt = fetchedAt,
            source = source,
            planType = dto.planName,
            windows = windows,
            credits = null,
            responseDigest = null,
        )
    }

    private fun buildPrimaryWindow(textGenModels: List<ModelRemain>): QuotaWindow? {
        if (textGenModels.isEmpty()) return null

        val hasAnyRemainingCount = textGenModels.any { it.current_interval_usage_count != null }
        val totalRemaining = textGenModels.sumOf { (it.current_interval_usage_count ?: 0).toLong() }
        val totalLimit = textGenModels.sumOf { (it.current_interval_total_count ?: 0).toLong() }
        val usedPercent = usedPercentFor(
            totalRemaining = if (hasAnyRemainingCount) totalRemaining else null,
            totalLimit = totalLimit,
            remainingPercents = textGenModels.mapNotNull { it.current_interval_remaining_percent },
        )
        val availability = availabilityFor(usedPercent, if (hasAnyRemainingCount) totalRemaining else null, totalLimit)

        return QuotaWindow(
            windowId = QuotaWindowId("minimax_interval"),
            titleKey = "minimax_interval_window",
            usedPercent = usedPercent,
            resetAt = textGenModels.firstNotNullOfOrNull { epochToInstant(it.end_time) },
            limitWindowSeconds = INTERVAL_WINDOW_SECONDS,
            isPrimaryCandidate = true,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.MultiModelFraction,
            subLabel = "Interval · ${textGenModels.size} models",
        )
    }

    private fun buildSecondaryWindow(textGenModels: List<ModelRemain>): QuotaWindow? {
        if (textGenModels.isEmpty()) return null

        val hasAnyRemainingCount = textGenModels.any { it.current_weekly_usage_count != null }
        val totalRemaining = textGenModels.sumOf { (it.current_weekly_usage_count ?: 0).toLong() }
        val totalLimit = textGenModels.sumOf { (it.current_weekly_total_count ?: 0).toLong() }
        val usedPercent = usedPercentFor(
            totalRemaining = if (hasAnyRemainingCount) totalRemaining else null,
            totalLimit = totalLimit,
            remainingPercents = textGenModels.mapNotNull { it.current_weekly_remaining_percent },
        ) ?: return null
        val availability = availabilityFor(usedPercent, if (hasAnyRemainingCount) totalRemaining else null, totalLimit)

        return QuotaWindow(
            windowId = QuotaWindowId("minimax_weekly"),
            titleKey = "minimax_weekly_window",
            usedPercent = usedPercent,
            resetAt = textGenModels.firstNotNullOfOrNull { epochToInstant(it.weekly_end_time) },
            limitWindowSeconds = WEEKLY_WINDOW_SECONDS,
            isPrimaryCandidate = false,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.MultiModelFraction,
            subLabel = null,
        )
    }

    private fun buildBucketsOnlyWindow(modelBuckets: List<QuotaModelBucket>): QuotaWindow {
        val minRemaining = modelBuckets.minOf { it.remainingFraction }
        val usedPercent = ((1.0 - minRemaining) * PERCENT_SCALE).coerceIn(0.0, PERCENT_SCALE).toInt()
        val availability = if (minRemaining <= 0.0) {
            QuotaWindowAvailability.Depleted
        } else {
            QuotaWindowAvailability.Available
        }
        return QuotaWindow(
            windowId = QuotaWindowId("minimax_interval"),
            titleKey = "minimax_interval_window",
            usedPercent = usedPercent,
            resetAt = modelBuckets.mapNotNull { it.resetAt }.minOrNull(),
            limitWindowSeconds = INTERVAL_WINDOW_SECONDS,
            isPrimaryCandidate = true,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.MultiModelFraction,
            modelBuckets = modelBuckets,
            subLabel = "Interval · ${modelBuckets.size} models",
        )
    }

    private fun usedPercentFor(totalRemaining: Long?, totalLimit: Long, remainingPercents: List<Int>): Int? =
        when {
            totalLimit > 0L && totalRemaining != null -> {
                val remainingPercent = (totalRemaining * PERCENT_SCALE / totalLimit).coerceIn(0.0, PERCENT_SCALE)
                (PERCENT_MAX - remainingPercent).toInt()
            }
            remainingPercents.isNotEmpty() ->
                (PERCENT_MAX - remainingPercents.average().coerceIn(0.0, PERCENT_SCALE)).toInt()
            else -> null
        }

    private fun availabilityFor(usedPercent: Int?, totalRemaining: Long?, totalLimit: Long): QuotaWindowAvailability =
        when {
            usedPercent == null -> QuotaWindowAvailability.Missing
            totalLimit > 0L && totalRemaining != null && totalRemaining <= 0L -> QuotaWindowAvailability.Depleted
            usedPercent >= PERCENT_MAX -> QuotaWindowAvailability.Depleted
            else -> QuotaWindowAvailability.Available
        }

    private fun buildModelBuckets(nonTextGenModels: List<ModelRemain>): List<QuotaModelBucket> =
        nonTextGenModels.mapNotNull { model ->
            val name = model.model_name ?: return@mapNotNull null
            val remaining = model.current_interval_usage_count
            val limit = model.current_interval_total_count ?: 0
            val fraction = when {
                limit > 0 && remaining != null -> (remaining.toDouble() / limit).coerceIn(0.0, 1.0)
                model.current_interval_remaining_percent != null ->
                    (model.current_interval_remaining_percent / 100.0).coerceIn(0.0, 1.0)
                else -> return@mapNotNull null
            }
            QuotaModelBucket(
                modelId = name,
                displayName = name,
                remainingFraction = fraction,
                resetAt = epochToInstant(model.end_time),
            )
        }

    private fun isTextGeneration(modelName: String?): Boolean {
        if (modelName == null) return false
        val lower = modelName.lowercase()
        // "general" is the coding-plan text model some accounts report instead of "MiniMax-M*"/"M2.*".
        return lower.contains("minimax-m") || lower.startsWith("m2.") || lower == "general"
    }

    /** MiniMax epoch fields are sometimes seconds, sometimes milliseconds. */
    private fun epochToInstant(value: Long?): Instant? {
        if (value == null) return null
        return try {
            when {
                value > EPOCH_MILLIS_THRESHOLD -> Instant.ofEpochMilli(value)
                value > EPOCH_SECONDS_THRESHOLD -> Instant.ofEpochSecond(value)
                else -> null
            }
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun emptySnapshot(
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot = QuotaSnapshot(
        snapshotId = SnapshotId("mm_empty_${localAccountId.value}-${fetchedAt}"),
        providerId = MINIMAX_PROVIDER_ID,
        localAccountId = localAccountId,
        providerAccountId = providerAccountId,
        fetchedAt = fetchedAt,
        source = source,
        planType = null,
        windows = emptyList(),
        credits = null,
        responseDigest = null,
    )

    private const val NO_PERMISSION_STATUS = 3
    private const val PERCENT_MAX = 100
    private const val PERCENT_SCALE = 100.0
    private const val EPOCH_MILLIS_THRESHOLD = 1_000_000_000_000L
    private const val EPOCH_SECONDS_THRESHOLD = 1_000_000_000L
    private const val INTERVAL_WINDOW_SECONDS = 5 * 3600
    private const val WEEKLY_WINDOW_SECONDS = 7 * 86400
    private val MINIMAX_PROVIDER_ID = ProviderId("minimax")
}
