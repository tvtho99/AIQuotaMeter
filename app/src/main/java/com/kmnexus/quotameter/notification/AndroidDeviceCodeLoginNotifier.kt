package com.kmnexus.quotameter.notification

import com.kmnexus.quotameter.domain.auth.DeviceCodeLoginNotifier
import java.time.Instant

class AndroidDeviceCodeLoginNotifier(
    private val notificationSink: NotificationSink,
    providerDisplayName: String = DeviceCodeLoginNotificationOrchestrator.DEFAULT_PROVIDER_DISPLAY_NAME,
    private val orchestrator: DeviceCodeLoginNotificationOrchestrator = DeviceCodeLoginNotificationOrchestrator(
        providerDisplayName = providerDisplayName,
    ),
    private val registry: DeviceCodeLoginNotificationRegistry = GlobalDeviceCodeLoginNotificationRegistry,
) : DeviceCodeLoginNotifier {
    override fun waitingForAuthorization(attemptId: String, userCode: String, verificationUri: String) =
        waitingForAuthorization(
            attemptId = attemptId,
            userCode = userCode,
            verificationUri = verificationUri,
            expiresAt = null,
        )

    override fun waitingForAuthorization(
        attemptId: String,
        userCode: String,
        verificationUri: String,
        expiresAt: Instant?,
    ) {
        registry.updateLatest(attemptId = attemptId, userCode = userCode, expiresAt = expiresAt)
        notificationSink.post(
            orchestrator.waitingForAuthorization(
                attemptId = attemptId,
                userCode = userCode,
                verificationUri = verificationUri,
                expiresAt = expiresAt,
            ),
        )
    }

    override fun connected(accountDisplayName: String?) {
        registry.clear()
        notificationSink.post(orchestrator.connected(accountDisplayName))
    }

    override fun expired() {
        registry.clear()
        notificationSink.post(orchestrator.expired())
    }

    override fun failed(safeMessageKey: String) {
        registry.clear()
        notificationSink.post(orchestrator.failed(safeMessageKey))
    }

    override fun validationFailed(safeMessageKey: String) {
        registry.clear()
        notificationSink.post(orchestrator.validationFailed(safeMessageKey))
    }

    override fun cancelled() {
        registry.clear()
        notificationSink.cancel(NotificationOrchestrator.AUTH_LOGIN_NOTIFICATION_ID)
    }
}
