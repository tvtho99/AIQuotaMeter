package com.kmnexus.quotameter.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.theme.ThemeMode
import com.kmnexus.quotameter.domain.theme.resolveDarkAppearance

enum class QuotaMeterFontScheme {
    SystemDefault,
    GeistHybrid,
    InterJetBrainsMono,
    MonoFocusGeistMono,
}

data class QuotaMeterTextStyles(
    val display: TextStyle,
    val title: TextStyle,
    val body: TextStyle,
    val label: TextStyle,
    val number: TextStyle,
) {
    val material: Typography = Typography(
        displayLarge = display,
        displayMedium = display,
        displaySmall = display,
        headlineLarge = display,
        headlineMedium = display,
        headlineSmall = display,
        titleLarge = title,
        titleMedium = title.copy(fontSize = 17.sp, lineHeight = 20.sp),
        titleSmall = title,
        bodyLarge = body,
        bodyMedium = body,
        bodySmall = body,
        labelLarge = label,
        labelMedium = label,
        labelSmall = label,
    )
}

object QuotaMeterFontFamilies {
    private val weights = arrayOf(
        FontWeight.W400,
        FontWeight.W500,
        FontWeight.W600,
        FontWeight.W700,
        FontWeight.W800,
        FontWeight(850),
    )

    val system = FontFamily.Default
    val geistSans = bundledFontFamily(R.font.geist_variable)
    val geistMono = bundledFontFamily(R.font.geist_mono_variable)
    val inter = bundledFontFamily(R.font.inter_variable)
    val jetBrainsMono = bundledFontFamily(R.font.jetbrains_mono_variable)

    private fun bundledFontFamily(resourceId: Int): FontFamily =
        FontFamily(*weights.map { weight -> Font(resourceId, weight = weight) }.toTypedArray())
}

private val SystemQuotaMeterTextStyles = buildQuotaMeterTextStyles(
    uiFamily = QuotaMeterFontFamilies.system,
    numberFamily = QuotaMeterFontFamilies.system,
)

private val LocalQuotaMeterTextStyles = staticCompositionLocalOf { SystemQuotaMeterTextStyles }

object QuotaMeterTypography {
    val display: TextStyle = SystemQuotaMeterTextStyles.display
    val title: TextStyle = SystemQuotaMeterTextStyles.title
    val body: TextStyle = SystemQuotaMeterTextStyles.body
    val label: TextStyle = SystemQuotaMeterTextStyles.label
    val number: TextStyle = SystemQuotaMeterTextStyles.number
    val material: Typography = SystemQuotaMeterTextStyles.material

    val current: QuotaMeterTextStyles
        @Composable get() = LocalQuotaMeterTextStyles.current

    fun forScheme(scheme: QuotaMeterFontScheme): QuotaMeterTextStyles =
        when (scheme) {
            QuotaMeterFontScheme.SystemDefault -> SystemQuotaMeterTextStyles
            QuotaMeterFontScheme.GeistHybrid -> buildQuotaMeterTextStyles(
                uiFamily = QuotaMeterFontFamilies.geistSans,
                numberFamily = QuotaMeterFontFamilies.geistMono,
            )
            QuotaMeterFontScheme.InterJetBrainsMono -> buildQuotaMeterTextStyles(
                uiFamily = QuotaMeterFontFamilies.inter,
                numberFamily = QuotaMeterFontFamilies.jetBrainsMono,
            )
            QuotaMeterFontScheme.MonoFocusGeistMono -> buildQuotaMeterTextStyles(
                uiFamily = QuotaMeterFontFamilies.geistMono,
                numberFamily = QuotaMeterFontFamilies.geistMono,
            )
        }
}

private fun buildQuotaMeterTextStyles(
    uiFamily: FontFamily,
    numberFamily: FontFamily,
): QuotaMeterTextStyles =
    QuotaMeterTextStyles(
        display = TextStyle(
            fontFamily = uiFamily,
            fontWeight = FontWeight(800),
            fontSize = 31.sp,
            lineHeight = 33.sp,
            letterSpacing = 0.sp,
        ),
        title = TextStyle(
            fontFamily = uiFamily,
            fontWeight = FontWeight(760),
            fontSize = 20.sp,
            lineHeight = 24.sp,
            letterSpacing = 0.sp,
        ),
        body = TextStyle(
            fontFamily = uiFamily,
            fontWeight = FontWeight(500),
            fontSize = 14.sp,
            lineHeight = 21.sp,
            letterSpacing = 0.sp,
        ),
        label = TextStyle(
            fontFamily = uiFamily,
            fontWeight = FontWeight(720),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
        ),
        number = TextStyle(
            fontFamily = numberFamily,
            fontWeight = FontWeight(850),
            fontSize = 39.sp,
            lineHeight = 37.sp,
            letterSpacing = 0.sp,
            fontFeatureSettings = "tnum",
        ),
    )

object QuotaMeterShapes {
    val xs = RoundedCornerShape(8.dp)
    val sm = RoundedCornerShape(13.dp)
    val md = RoundedCornerShape(16.dp)
    val lg = RoundedCornerShape(22.dp)
    val xl = RoundedCornerShape(28.dp)
    val screen = RoundedCornerShape(39.dp)
    val pill = RoundedCornerShape(999.dp)

    val material = Shapes(
        extraSmall = xs,
        small = sm,
        medium = md,
        large = lg,
        extraLarge = xl,
    )
}

private fun lightScheme(p: QuotaMeterColorPalette) = lightColorScheme(
    primary = p.accent,
    onPrimary = p.surface,
    primaryContainer = p.accentSoft,
    onPrimaryContainer = p.accent,
    inversePrimary = p.accent,
    secondary = p.secondary,
    onSecondary = p.surface,
    secondaryContainer = p.neutralAlt,
    onSecondaryContainer = p.secondary,
    tertiary = p.tertiary,
    onTertiary = p.surface,
    tertiaryContainer = p.neutralAlt,
    onTertiaryContainer = p.tertiary,
    background = p.neutral,
    onBackground = p.primary,
    surface = p.surface,
    onSurface = p.primary,
    surfaceVariant = p.surfaceSoft,
    onSurfaceVariant = p.secondary,
    surfaceTint = p.accent,
    inverseSurface = p.primary,
    inverseOnSurface = p.surface,
    outline = p.border,
    outlineVariant = p.border,
    scrim = p.primary,
    surfaceBright = p.surface,
    surfaceDim = p.neutralAlt,
    surfaceContainer = p.neutral,
    surfaceContainerHigh = p.neutralAlt,
    surfaceContainerHighest = p.neutralAlt,
    surfaceContainerLow = p.surfaceSoft,
    surfaceContainerLowest = p.surface,
    error = p.danger,
    onError = p.surface,
    errorContainer = p.dangerSoft,
    onErrorContainer = p.danger,
    primaryFixed = p.accentSoft,
    primaryFixedDim = p.accentSoft,
    onPrimaryFixed = p.accent,
    onPrimaryFixedVariant = p.accent,
    secondaryFixed = p.neutralAlt,
    secondaryFixedDim = p.neutralAlt,
    onSecondaryFixed = p.primary,
    onSecondaryFixedVariant = p.secondary,
    tertiaryFixed = p.neutralAlt,
    tertiaryFixedDim = p.neutralAlt,
    onTertiaryFixed = p.primary,
    onTertiaryFixedVariant = p.tertiary,
)

private fun darkScheme(p: QuotaMeterColorPalette) = darkColorScheme(
    primary = p.accent,
    onPrimary = Color(0xFF08121F),
    primaryContainer = p.accentSoft,
    onPrimaryContainer = p.accent,
    secondary = p.secondary,
    onSecondary = p.primary,
    secondaryContainer = p.neutralAlt,
    onSecondaryContainer = p.primary,
    tertiary = p.tertiary,
    onTertiary = p.primary,
    background = p.neutral,
    onBackground = p.primary,
    surface = p.surface,
    onSurface = p.primary,
    surfaceVariant = p.surfaceSoft,
    onSurfaceVariant = p.secondary,
    surfaceTint = p.accent,
    inverseSurface = p.primary,
    inverseOnSurface = p.neutral,
    outline = p.border,
    outlineVariant = p.border,
    scrim = Color(0xFF000000),
    error = p.danger,
    onError = Color(0xFF2B0F0F),
    errorContainer = p.dangerSoft,
    onErrorContainer = p.danger,
)

internal fun materialScheme(palette: QuotaMeterColorPalette, dark: Boolean) =
    if (dark) darkScheme(palette) else lightScheme(palette)

@Composable
fun QuotaMeterTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    fontScheme: QuotaMeterFontScheme = QuotaMeterFontScheme.SystemDefault,
    content: @Composable () -> Unit,
) {
    val dark = resolveDarkAppearance(themeMode, isSystemInDarkTheme())
    val palette = if (dark) DarkQuotaMeterColors else LightQuotaMeterColors
    val typography = QuotaMeterTypography.forScheme(fontScheme)
    CompositionLocalProvider(LocalQuotaMeterColors provides palette) {
        MaterialTheme(
            colorScheme = materialScheme(palette, dark),
            typography = typography.material,
            shapes = QuotaMeterShapes.material,
        ) {
            CompositionLocalProvider(
                LocalQuotaMeterTextStyles provides typography,
                content = content,
            )
        }
    }
}
