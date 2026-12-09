package com.kmnexus.quotameter.ui.home

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

@Composable
@ReadOnlyComposable
internal fun toneColor(tone: HomeStatusTone): Color =
    when (tone) {
        HomeStatusTone.Neutral -> QuotaMeterTheme.colors.tertiary
        HomeStatusTone.Success -> QuotaMeterTheme.colors.success
        HomeStatusTone.Warning -> QuotaMeterTheme.colors.warning
        HomeStatusTone.Danger -> QuotaMeterTheme.colors.danger
    }
