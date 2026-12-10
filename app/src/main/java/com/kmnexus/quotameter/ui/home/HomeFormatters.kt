package com.kmnexus.quotameter.ui.home

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
private const val SECONDS_PER_HOUR = 3_600L
private const val SECONDS_PER_DAY = 86_400L
private const val MIN_TICK_DELAY_MILLIS = 1L
internal const val RESET_COUNTDOWN_UNAVAILABLE = "--:--:--"

@Composable
internal fun formattedInstant(instant: Instant): String {
    val locales = LocalConfiguration.current.locales
    val locale = (if (!locales.isEmpty) locales[0] else null) ?: Locale.getDefault()
    val zoneId = ZoneId.systemDefault()
    return remember(instant, locale, zoneId) {
        val pattern = DateFormat.getBestDateTimePattern(locale, "yMdjm")
        DateTimeFormatter
            .ofPattern(pattern, locale)
            .withZone(zoneId)
            .format(instant)
    }
}

internal fun formatResetCountdown(
    resetAt: Instant?,
    now: Instant,
    unavailableText: String = RESET_COUNTDOWN_UNAVAILABLE,
): String {
    if (resetAt == null) return unavailableText
    val remainingMillis = Duration.between(now, resetAt).toMillis()
    val totalSeconds = if (remainingMillis <= 0L) {
        0L
    } else {
        (remainingMillis + MILLIS_PER_SECOND - 1L) / MILLIS_PER_SECOND
    }
    val days = totalSeconds / SECONDS_PER_DAY
    val hours = (totalSeconds % SECONDS_PER_DAY) / SECONDS_PER_HOUR
    val minutes = (totalSeconds % SECONDS_PER_HOUR) / SECONDS_PER_MINUTE
    val seconds = totalSeconds % SECONDS_PER_MINUTE
    val hms = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    return if (days > 0L) "${days}D $hms" else hms
}

internal fun nextCountdownTickDelayMillis(now: Instant): Long {
    val remainder = Math.floorMod(now.toEpochMilli(), MILLIS_PER_SECOND)
    return (MILLIS_PER_SECOND - remainder).coerceAtLeast(MIN_TICK_DELAY_MILLIS)
}

@Composable
@ReadOnlyComposable
internal fun toneColor(tone: HomeStatusTone): Color =
    when (tone) {
        HomeStatusTone.Neutral -> QuotaMeterTheme.colors.tertiary
        HomeStatusTone.Success -> QuotaMeterTheme.colors.success
        HomeStatusTone.Warning -> QuotaMeterTheme.colors.warning
        HomeStatusTone.Danger -> QuotaMeterTheme.colors.danger
    }
