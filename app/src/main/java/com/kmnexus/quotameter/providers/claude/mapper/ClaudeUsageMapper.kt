package com.kmnexus.quotameter.providers.claude.mapper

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
import com.kmnexus.quotameter.providers.claude.dto.ClaudeUsageResponseDto
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

object ClaudeUsageMapper {
    fun map(
        dto: ClaudeUsageResponseDto,
        localAccountId: LocalAccountId,
        providerAccountId: ProviderAccountId?,
        fetchedAt: Instant,
        source: QuotaSnapshotSource,
    ): QuotaSnapshot {
        val windows = buildList {
            dto.five_hour?.let {
                add(toWindow(it, "claude_5h_window", FIVE_HOUR_SECONDS, "5 hours", isPrimary = true))
            }
            dto.seven_day?.let {
                add(toWindow(it, "claude_7d_window", SEVEN_DAY_SECONDS, "7 days", isPrimary = false))
            }
            extraUsageWindow(dto.spend, dto.extra_usage)?.let { add(it) }
            dto.seven_day_opus?.let {
                add(toWindow(it, "claude_7d_opus_window", SEVEN_DAY_SECONDS, "7 days · Opus", isPrimary = false))
            }
            dto.seven_day_sonnet?.let {
                add(toWindow(it, "claude_7d_sonnet_window", SEVEN_DAY_SECONDS, "7 days · Sonnet", isPrimary = false))
            }
        }

        if (windows.isEmpty()) {
            return emptySnapshot(localAccountId, providerAccountId, fetchedAt, source)
        }

        return QuotaSnapshot(
            snapshotId = SnapshotId("claude_${localAccountId.value}-${fetchedAt}"),
            providerId = CLAUDE_PROVIDER_ID,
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

    private fun toWindow(
        window: ClaudeUsageResponseDto.Window,
        windowId: String,
        limitWindowSeconds: Int,
        subLabel: String,
        isPrimary: Boolean,
    ): QuotaWindow {
        val usedPercent = (window.utilization ?: window.usedPercentage)?.coerceIn(0.0, 100.0)?.toInt()
        val availability = when {
            usedPercent == null -> QuotaWindowAvailability.Missing
            usedPercent >= 100 -> QuotaWindowAvailability.Depleted
            else -> QuotaWindowAvailability.Available
        }
        return QuotaWindow(
            windowId = QuotaWindowId(windowId),
            titleKey = windowId,
            usedPercent = usedPercent,
            resetAt = parseIso(window.resets_at),
            limitWindowSeconds = limitWindowSeconds,
            isPrimaryCandidate = isPrimary,
            availability = availability,
            displayKind = QuotaWindowDisplayKind.Percent,
            subLabel = subLabel,
        )
    }

    private fun extraUsageWindow(
        spend: ClaudeUsageResponseDto.Spend?,
        extra: ClaudeUsageResponseDto.ExtraUsage?,
    ): QuotaWindow? =
        spendWindow(spend) ?: legacyExtraUsageWindow(extra)

    private fun spendWindow(spend: ClaudeUsageResponseDto.Spend?): QuotaWindow? {
        val active = spend?.takeIf { it.enabled == true } ?: return null
        val used = moneyToMajor(active.used)
        val limit = moneyToMajor(active.limit)?.takeIf { it > 0.0 }
        return if (used != null && limit != null) {
            val usedPercent = (used / limit * PERCENT_SCALE).coerceIn(0.0, PERCENT_SCALE).toInt()
            buildSpendWindow(usedPercent, used, limit, active.used?.currency ?: active.limit?.currency)
        } else {
            null
        }
    }

    private fun legacyExtraUsageWindow(extra: ClaudeUsageResponseDto.ExtraUsage?): QuotaWindow? {
        val active = extra?.takeIf { it.is_enabled == true } ?: return null
        val scale = scaleForExponent(active.decimalPlaces)
        val limit = scale?.let { active.monthly_limit?.takeIf { value -> value.isFinite() }?.div(it) }
            ?.takeIf { it > 0.0 }
        val used = scale?.let { active.used_credits?.takeIf { value -> value.isFinite() }?.div(it) }
        return if (used != null && limit != null) {
            val usedPercent = (used / limit * PERCENT_SCALE).coerceIn(0.0, PERCENT_SCALE).toInt()
            buildSpendWindow(usedPercent, used, limit, active.currency)
        } else {
            null
        }
    }

    private fun buildSpendWindow(
        usedPercent: Int,
        usedMajor: Double,
        limitMajor: Double,
        currency: String?,
    ): QuotaWindow = QuotaWindow(
        windowId = QuotaWindowId("claude_extra_usage"),
        titleKey = "claude_extra_usage",
        usedPercent = usedPercent,
        resetAt = null,
        limitWindowSeconds = null,
        isPrimaryCandidate = false,
        availability = if (usedPercent >= PERCENT_MAX) {
            QuotaWindowAvailability.Depleted
        } else {
            QuotaWindowAvailability.Available
        },
        displayKind = QuotaWindowDisplayKind.Percent,
        subLabel = formatSpendMajor(usedMajor, limitMajor, currency),
    )

    private fun formatSpendMajor(usedMajor: Double, limitMajor: Double, currency: String?): String {
        val symbol = when (currency?.uppercase(Locale.ROOT)) {
            "USD" -> "$"
            "CNY", "RMB" -> "¥"
            null, "" -> "$"
            else -> "$currency "
        }
        fun money(amount: Double) = symbol + String.format(Locale.US, "%.2f", amount)
        return "${money(usedMajor)} / ${money(limitMajor)}"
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
        snapshotId = SnapshotId("claude_empty_${localAccountId.value}-${fetchedAt}"),
        providerId = CLAUDE_PROVIDER_ID,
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
    private const val FIVE_HOUR_SECONDS = 5 * 3600
    private const val SEVEN_DAY_SECONDS = 7 * 86400
    private val CLAUDE_PROVIDER_ID = ProviderId("claude")
}

private const val DEFAULT_EXPONENT = 2
private const val MAX_EXPONENT = 6
private const val TEN = 10.0

private fun moneyToMajor(money: ClaudeUsageResponseDto.Money?): Double? {
    val minor = money?.amountMinor?.takeIf { it.isFinite() }
    val scale = scaleForExponent(money?.exponent ?: money?.decimalPlaces)
    return if (minor != null && scale != null) minor / scale else null
}

private fun scaleForExponent(exponent: Int?): Double? {
    val exp = exponent ?: DEFAULT_EXPONENT
    if (exp < 0 || exp > MAX_EXPONENT) return null
    var scale = 1.0
    repeat(exp) { scale *= TEN }
    return scale
}
