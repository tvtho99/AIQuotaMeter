package com.kmnexus.quotameter.widget

import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetStatusGlowRendererTest {
    @Test
    fun `same tone size and density reuses the same bitmap instance`() {
        val context = RuntimeEnvironment.getApplication()
        WidgetStatusGlowRenderer.clearCacheForTest()

        val first = WidgetStatusGlowRenderer.render(context, WidgetQuotaTone.Success)
        val second = WidgetStatusGlowRenderer.render(context, WidgetQuotaTone.Success)

        assertSame(first, second)
    }

    @Test
    fun `different tone returns a distinct bitmap instance`() {
        val context = RuntimeEnvironment.getApplication()
        WidgetStatusGlowRenderer.clearCacheForTest()

        val success = WidgetStatusGlowRenderer.render(context, WidgetQuotaTone.Success)
        val danger = WidgetStatusGlowRenderer.render(context, WidgetQuotaTone.Danger)

        assertNotSame(success, danger)
    }

    @Test
    fun `density change returns a fresh bitmap matching the new density`() {
        val app = RuntimeEnvironment.getApplication()
        WidgetStatusGlowRenderer.clearCacheForTest()

        val lowConfig = Configuration(app.resources.configuration).apply { densityDpi = 160 }
        val highConfig = Configuration(app.resources.configuration).apply { densityDpi = 320 }
        val lowContext = app.createConfigurationContext(lowConfig)
        val highContext = app.createConfigurationContext(highConfig)

        val lowBitmap = WidgetStatusGlowRenderer.render(lowContext, WidgetQuotaTone.Warning)
        val highBitmap = WidgetStatusGlowRenderer.render(highContext, WidgetQuotaTone.Warning)

        assertNotSame(lowBitmap, highBitmap)
        assertEquals(lowBitmap.width * 2, highBitmap.width)
        assertEquals(lowBitmap.height * 2, highBitmap.height)
    }
}
