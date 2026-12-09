package com.kmnexus.quotameter.app

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.widget.QuotaMeterWidget

fun interface WidgetCountReader {
    suspend fun configuredWidgetCount(): Int?
}

internal class GlanceWidgetCountReader(
    context: Context,
) : WidgetCountReader {
    private val appContext = context.applicationContext

    override suspend fun configuredWidgetCount(): Int? =
        suspendRunCatching {
            GlanceAppWidgetManager(appContext).getGlanceIds(QuotaMeterWidget::class.java).size
        }.getOrNull()
}
