package com.kmnexus.quotameter.notification

import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import com.kmnexus.quotameter.domain.update.AppUpdateNotifier

class AndroidAppUpdateNotifier(
    private val notificationSink: NotificationSink,
    private val orchestrator: AppUpdateNotificationOrchestrator = AppUpdateNotificationOrchestrator(),
) : AppUpdateNotifier {
    override fun notifyUpdateAvailable(update: AppUpdateInfo) {
        notificationSink.post(orchestrator.updateAvailable(update))
    }
}
