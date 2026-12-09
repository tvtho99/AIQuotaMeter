package com.kmnexus.quotameter.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class QuotaMeterThemeTokensTest {
    @Test
    fun `air glass color tokens match design values`() {
        assertEquals(Color(0xFF17181C), LightQuotaMeterColors.primary)
        assertEquals(Color(0xFF6A7280), LightQuotaMeterColors.secondary)
        assertEquals(Color(0xFF8A94A6), LightQuotaMeterColors.tertiary)
        assertEquals(Color(0xFFF5F7FB), LightQuotaMeterColors.neutral)
        assertEquals(Color(0xFFEEF2F8), LightQuotaMeterColors.neutralAlt)
        assertEquals(Color(0xFFFFFFFF), LightQuotaMeterColors.surface)
        assertEquals(Color(0xFFFAFCFF), LightQuotaMeterColors.surfaceSoft)
        assertEquals(Color(0xFFE5EAF2), LightQuotaMeterColors.border)
        assertEquals(Color(0xFF0071E3), LightQuotaMeterColors.accent)
        assertEquals(Color(0xFFF8FBFF), LightQuotaMeterColors.accentSoft)
        assertEquals(Color(0xFF18A058), LightQuotaMeterColors.success)
        assertEquals(Color(0xFFEAF7F0), LightQuotaMeterColors.successSoft)
        assertEquals(Color(0xFFD97706), LightQuotaMeterColors.warning)
        assertEquals(Color(0xFFFFF4E4), LightQuotaMeterColors.warningSoft)
        assertEquals(Color(0xFFDC2626), LightQuotaMeterColors.danger)
        assertEquals(Color(0xFFFEEDEE), LightQuotaMeterColors.dangerSoft)
    }

    @Test
    fun `air glass spacing tokens match design values`() {
        assertEquals(4.dp, QuotaMeterSpacing.xs)
        assertEquals(8.dp, QuotaMeterSpacing.sm)
        assertEquals(12.dp, QuotaMeterSpacing.md)
        assertEquals(16.dp, QuotaMeterSpacing.lg)
        assertEquals(20.dp, QuotaMeterSpacing.xl)
        assertEquals(24.dp, QuotaMeterSpacing.xxl)
    }

    @Test
    fun `air glass shape tokens match design values`() {
        assertEquals(RoundedCornerShape(8.dp), QuotaMeterShapes.xs)
        assertEquals(RoundedCornerShape(13.dp), QuotaMeterShapes.sm)
        assertEquals(RoundedCornerShape(16.dp), QuotaMeterShapes.md)
        assertEquals(RoundedCornerShape(22.dp), QuotaMeterShapes.lg)
        assertEquals(RoundedCornerShape(28.dp), QuotaMeterShapes.xl)
        assertEquals(RoundedCornerShape(39.dp), QuotaMeterShapes.screen)
        assertEquals(RoundedCornerShape(999.dp), QuotaMeterShapes.pill)
    }

    @Test
    fun `air glass typography tokens expose design text styles`() {
        assertEquals(31.sp, QuotaMeterTypography.display.fontSize)
        assertEquals(FontWeight(800), QuotaMeterTypography.display.fontWeight)
        assertEquals(20.sp, QuotaMeterTypography.title.fontSize)
        assertEquals(FontWeight(760), QuotaMeterTypography.title.fontWeight)
        assertEquals(14.sp, QuotaMeterTypography.body.fontSize)
        assertEquals(FontWeight(500), QuotaMeterTypography.body.fontWeight)
        assertEquals(12.sp, QuotaMeterTypography.label.fontSize)
        assertEquals(FontWeight(720), QuotaMeterTypography.label.fontWeight)
        assertEquals(39.sp, QuotaMeterTypography.number.fontSize)
        assertEquals(FontWeight(850), QuotaMeterTypography.number.fontWeight)
    }

    @Test
    fun `air glass typography keeps implementation-safe letter spacing`() {
        // Token names, sizes, and weights follow DESIGN.md; app-level UI guardrails keep letter spacing at 0.sp.
        assertEquals(0.sp, QuotaMeterTypography.display.letterSpacing)
        assertEquals(0.sp, QuotaMeterTypography.title.letterSpacing)
        assertEquals(0.sp, QuotaMeterTypography.body.letterSpacing)
        assertEquals(0.sp, QuotaMeterTypography.label.letterSpacing)
        assertEquals(0.sp, QuotaMeterTypography.number.letterSpacing)
    }

    @Test
    fun `material typography roles map to quotameter tokens`() {
        val material = QuotaMeterTypography.material

        assertEquals(QuotaMeterTypography.display, material.headlineMedium)
        assertEquals(QuotaMeterTypography.body, material.bodySmall)
        assertEquals(QuotaMeterTypography.label, material.labelSmall)
    }

    @Test
    fun `font schemes map display body label and number families`() {
        val system = QuotaMeterTypography.forScheme(QuotaMeterFontScheme.SystemDefault)
        val geist = QuotaMeterTypography.forScheme(QuotaMeterFontScheme.GeistHybrid)
        val inter = QuotaMeterTypography.forScheme(QuotaMeterFontScheme.InterJetBrainsMono)
        val monoFocus = QuotaMeterTypography.forScheme(QuotaMeterFontScheme.MonoFocusGeistMono)

        assertEquals(FontFamily.Default, system.display.fontFamily)
        assertNotEquals(FontFamily.Default, geist.display.fontFamily)
        assertNotEquals(geist.display.fontFamily, geist.number.fontFamily)
        assertNotEquals(inter.display.fontFamily, inter.number.fontFamily)
        assertEquals(monoFocus.display.fontFamily, monoFocus.body.fontFamily)
        assertEquals(monoFocus.display.fontFamily, monoFocus.number.fontFamily)
        assertEquals("tnum", geist.number.fontFeatureSettings)
    }

    @Test
    fun `material color roles map to quotameter tokens`() {
        val material = materialScheme(LightQuotaMeterColors, dark = false)

        assertEquals(LightQuotaMeterColors.accentSoft, material.primaryContainer)
        assertEquals(LightQuotaMeterColors.border, material.outlineVariant)
        assertEquals(LightQuotaMeterColors.accent, material.surfaceTint)
        assertEquals(LightQuotaMeterColors.surfaceSoft, material.surfaceContainerLow)
        assertEquals(LightQuotaMeterColors.neutral, material.surfaceContainer)
        assertEquals(LightQuotaMeterColors.neutralAlt, material.surfaceContainerHighest)
    }
}
