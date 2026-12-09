package com.kmnexus.quotameter.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color

@Composable
@ReadOnlyComposable
internal fun avatarColor(key: String): Color {
    val colors = listOf(QuotaMeterTheme.colors.accent, QuotaMeterTheme.colors.secondary, QuotaMeterTheme.colors.warning)
    return colors[Math.floorMod(key.hashCode(), colors.size)]
}

@Composable
@ReadOnlyComposable
internal fun avatarInitialColor(): Color =
    if (QuotaMeterTheme.colors.isDark) QuotaMeterTheme.colors.neutral else Color.White
