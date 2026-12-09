package com.kmnexus.quotameter.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import com.kmnexus.quotameter.domain.quota.CurrentQuotaState
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.domain.settings.NotificationPreferences
import com.kmnexus.quotameter.refresh.CurrentQuotaStatePublisher
import com.kmnexus.quotameter.refresh.PerAccountQuotaEffectPublisher

class WidgetQuotaStateUpdater(
    context: Context,
    private val factory: WidgetQuotaStateFactory = WidgetQuotaStateFactory(),
    private val widget: QuotaMeterWidget = QuotaMeterWidget(),
    private val notificationPreferenceReader: NotificationPreferenceReader =
        DefaultWidgetNotificationPreferenceReader,
    private val widgetQuotaStateLoader: WidgetQuotaStateLoader? = null,
) : CurrentQuotaStatePublisher, PerAccountQuotaEffectPublisher {
    private val appContext = context.applicationContext

    override suspend fun publishAccountEffects(state: CurrentQuotaState) = publish(state)

    override suspend fun publish(state: CurrentQuotaState) {
        val notificationPreferences = notificationPreferenceReader.notificationPreferences()
        val manager = GlanceAppWidgetManager(appContext)
        manager.getGlanceIds(QuotaMeterWidget::class.java).forEach { glanceId ->
            updateAppWidgetState(appContext, glanceId) { preferences ->
                val configuration = preferences.toWidgetQuotaConfiguration()
                val configuredWidgetState = widgetQuotaStateLoader?.loadWidgetQuotaState(configuration)
                    ?: factory.create(
                        state,
                        notificationPreferences,
                        configuration.selectedWindowIds,
                    )
                preferences.writeWidgetQuotaState(configuredWidgetState)
            }
        }
        widget.updateAll(appContext)
    }
}

private object DefaultWidgetNotificationPreferenceReader : NotificationPreferenceReader {
    override suspend fun notificationPreferences(): NotificationPreferences = NotificationPreferences()
}
