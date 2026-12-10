package com.kmnexus.quotameter.ui.components

import android.app.Application
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kmnexus.quotameter.domain.theme.ThemeMode
import com.kmnexus.quotameter.ui.theme.QuotaMeterTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class QmLiquidGlassSurfaceTest {

    @get:Rule(order = 0)
    val registerComponentActivityRule = object : ExternalResource() {
        override fun before() {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val activityInfo = ActivityInfo().apply {
                name = ComponentActivity::class.java.name
                packageName = app.packageName
            }
            shadowOf(app.packageManager).addOrUpdateActivity(activityInfo)
            val componentName = ComponentName(app.packageName, ComponentActivity::class.java.name)
            check(app.packageManager.getActivityInfo(componentName, 0).name == ComponentActivity::class.java.name)
        }
    }

    @get:Rule(order = 1)
    val composeRule = createComposeRule()

    @Test
    fun `qm liquid glass surface survives resize, theme flip, and disposal without crashing`() {
        var visible by mutableStateOf(true)
        var collapsed by mutableStateOf(false)
        var darkTheme by mutableStateOf(false)

        composeRule.setContent {
            QuotaMeterTheme(themeMode = if (darkTheme) ThemeMode.DARK else ThemeMode.LIGHT) {
                if (visible) {
                    QmLiquidGlassSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (collapsed) 72.dp else 180.dp),
                        role = LiquidGlassSurfaceRole.Card,
                        cornerRadius = if (collapsed) 20.dp else 28.dp,
                        contentPadding = PaddingValues(16.dp),
                    ) {
                        Text("Quota")
                    }
                }
            }
        }
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()

        collapsed = true
        darkTheme = true
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()

        collapsed = false
        composeRule.waitForIdle()
        visible = false
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `qm liquid glass host survives config updates across resize and immediate detach when hardware accelerated`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val host = QmLiquidGlassHostView(
            context = activity,
            hardwareAcceleratedChecker = { true },
        )
        val container = FrameLayout(activity)
        container.addView(host, FrameLayout.LayoutParams(320, 200))
        activity.setContentView(container)

        host.configure(
            role = LiquidGlassSurfaceRole.Card,
            cornerRadiusPx = 56f,
            isDark = false,
        )
        measureAndLayout(container, width = 320, height = 200)
        ShadowLooper.idleMainLooper()

        host.configure(
            role = LiquidGlassSurfaceRole.Card,
            cornerRadiusPx = 40f,
            isDark = true,
        )
        measureAndLayout(container, width = 320, height = 110)
        ShadowLooper.idleMainLooper()

        host.configure(
            role = LiquidGlassSurfaceRole.Hero,
            cornerRadiusPx = 56f,
            isDark = false,
        )
        measureAndLayout(container, width = 60, height = 200)
        ShadowLooper.idleMainLooper()

        host.release()
        container.removeView(host)
        ShadowLooper.idleMainLooper()

        assertEquals(0, host.childCount)
    }

    private fun measureAndLayout(view: FrameLayout, width: Int, height: Int) {
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
    }
}
