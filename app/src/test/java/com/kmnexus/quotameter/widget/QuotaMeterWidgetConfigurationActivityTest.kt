package com.kmnexus.quotameter.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class QuotaMeterWidgetConfigurationActivityTest {
    @Test
    fun `missing appWidgetId finishes immediately with RESULT_CANCELED`() {
        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
        val controller = Robolectric.buildActivity(QuotaMeterWidgetConfigurationActivity::class.java, intent)
        controller.create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
    }

    @Test
    fun `mismatched provider finishes immediately with RESULT_CANCELED`() {
        val app = RuntimeEnvironment.getApplication()
        val appWidgetManager = AppWidgetManager.getInstance(app)
        val shadowWidgetManager = shadowOf(appWidgetManager)
        val widgetId = 42
        shadowWidgetManager.bindAppWidgetId(widgetId, ComponentName("com.other.app", "com.other.app.OtherWidget"))
        shadowWidgetManager.addBoundWidget(
            widgetId,
            AppWidgetProviderInfo().apply {
                provider = ComponentName("com.other.app", "com.other.app.OtherWidget")
            },
        )

        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        val controller = Robolectric.buildActivity(QuotaMeterWidgetConfigurationActivity::class.java, intent)
        controller.create()
        val activity = controller.get()

        assertTrue(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
    }

    @Test
    fun `valid appWidgetId stays alive after create and start without closing by itself`() {
        val app = RuntimeEnvironment.getApplication()
        val appWidgetManager = AppWidgetManager.getInstance(app)
        val shadowWidgetManager = shadowOf(appWidgetManager)
        val widgetId = 7
        val expectedProvider = ComponentName(app, QuotaMeterWidgetReceiver::class.java)
        shadowWidgetManager.bindAppWidgetId(widgetId, expectedProvider)
        shadowWidgetManager.addBoundWidget(
            widgetId,
            AppWidgetProviderInfo().apply {
                provider = expectedProvider
            },
        )

        val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        val controller = Robolectric.buildActivity(QuotaMeterWidgetConfigurationActivity::class.java, intent)
        controller.create().start().resume()
        val activity = controller.get()

        assertFalse(activity.isFinishing)
        assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
    }
}
