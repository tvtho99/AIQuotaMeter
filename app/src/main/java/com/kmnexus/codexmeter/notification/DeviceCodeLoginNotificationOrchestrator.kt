package com.kmnexus.codexmeter.notification

import android.app.PendingIntent
import com.kmnexus.codexmeter.R
import java.time.Clock
import java.time.Duration
import java.time.Instant

class DeviceCodeLoginNotificationOrchestrator(
    private val providerDisplayName: String = DEFAULT_PROVIDER_DISPLAY_NAME,
    private val clock: Clock = Clock.systemUTC(),
) {
    fun waitingForAuthorization(
        attemptId: String,
        userCode: String,
        verificationUri: String,
        expiresAt: Instant? = null,
    ): NotificationRequest =
        NotificationRequest(
            notificationId = NotificationOrchestrator.AUTH_LOGIN_NOTIFICATION_ID,
            channelId = NotificationChannels.ACCOUNT_ERRORS_CHANNEL_ID,
            title = NotificationText(
                resourceId = R.string.notification_auth_login_waiting_title,
                formatArgs = listOf(providerDisplayName),
            ),
            body = NotificationText(
                resourceId = R.string.notification_auth_login_waiting_body_format,
                formatArgs = listOf(providerDisplayName),
            ),
            pendingIntent = externalVerificationPendingIntent(
                requestCode = AUTH_LOGIN_CONTENT_REQUEST_CODE,
                verificationUri = verificationUri,
            ),
            ongoing = true,
            actions = listOf(
                NotificationAction(
                    title = NotificationText(R.string.notification_auth_login_copy_code),
                    intent = NotificationActionIntentMetadata(
                        requestCode = AUTH_LOGIN_COPY_REQUEST_CODE,
                        flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        action = NotificationActionType.CopyDeviceCode,
                        attemptId = attemptId,
                    ),
                ),
            ),
            timeoutAfterMillis = expiresAt?.let {
                Duration.between(clock.instant(), it).toMillis().coerceAtLeast(MIN_TIMEOUT_MILLIS)
            },
        )

    fun connected(accountDisplayName: String?): NotificationRequest =
        NotificationRequest(
            notificationId = NotificationOrchestrator.AUTH_LOGIN_NOTIFICATION_ID,
            channelId = NotificationChannels.ACCOUNT_ERRORS_CHANNEL_ID,
            title = NotificationText(
                resourceId = R.string.notification_auth_login_connected_title,
                formatArgs = listOf(providerDisplayName),
            ),
            body = NotificationText(
                resourceId = R.string.notification_auth_login_connected_body_format,
                formatArgs = listOf(accountDisplayName.orEmpty()),
            ),
            pendingIntent = addAccountPendingIntent(AUTH_LOGIN_CONTENT_REQUEST_CODE),
            ongoing = false,
            timeoutAfterMillis = CONNECTED_TIMEOUT_MILLIS,
        )

    fun expired(): NotificationRequest =
        terminalRequest(
            title = R.string.notification_auth_login_expired_title,
            body = R.string.notification_auth_login_expired_body,
        )

    fun failed(safeMessageKey: String): NotificationRequest =
        terminalRequest(
            title = R.string.notification_auth_login_failed_title,
            body = R.string.notification_auth_login_failed_body,
            bodyArgs = listOf(safeMessageKey),
        )

    fun validationFailed(safeMessageKey: String): NotificationRequest =
        terminalRequest(
            title = R.string.notification_auth_login_validation_failed_title,
            body = R.string.notification_auth_login_validation_failed_body,
            bodyArgs = listOf(safeMessageKey),
        )

    private fun terminalRequest(
        title: Int,
        body: Int,
        bodyArgs: List<Any> = emptyList(),
    ): NotificationRequest =
        NotificationRequest(
            notificationId = NotificationOrchestrator.AUTH_LOGIN_NOTIFICATION_ID,
            channelId = NotificationChannels.ACCOUNT_ERRORS_CHANNEL_ID,
            title = NotificationText(
                resourceId = title,
                formatArgs = listOf(providerDisplayName),
            ),
            body = NotificationText(resourceId = body, formatArgs = bodyArgs),
            pendingIntent = addAccountPendingIntent(AUTH_LOGIN_CONTENT_REQUEST_CODE),
            ongoing = false,
        )

    private fun addAccountPendingIntent(requestCode: Int): NotificationPendingIntentMetadata =
        NotificationPendingIntentMetadata(
            requestCode = requestCode,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            destination = NotificationDestination.AddAccount,
        )

    private fun externalVerificationPendingIntent(
        requestCode: Int,
        verificationUri: String,
    ): NotificationPendingIntentMetadata =
        NotificationPendingIntentMetadata(
            requestCode = requestCode,
            flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            destination = NotificationDestination.ExternalUrl,
            externalUrl = verificationUri,
        )

    internal companion object {
        const val DEFAULT_PROVIDER_DISPLAY_NAME = "Codex"
        const val AUTH_LOGIN_CONTENT_REQUEST_CODE = 41
        const val AUTH_LOGIN_COPY_REQUEST_CODE = 42
        const val CONNECTED_TIMEOUT_MILLIS = 5_000L
        const val MIN_TIMEOUT_MILLIS = 1L
    }
}

open class DeviceCodeLoginNotificationRegistry(
    private val clock: Clock = Clock.systemUTC(),
) {
    private var latestAttemptId: String? = null
    private var latestUserCode: String? = null
    private var latestExpiresAt: Instant? = null

    @Synchronized
    fun updateLatest(
        attemptId: String,
        userCode: String,
        expiresAt: Instant? = null,
    ) {
        latestAttemptId = attemptId
        latestUserCode = userCode
        latestExpiresAt = expiresAt
    }

    @Synchronized
    fun codeForAttempt(attemptId: String?): String? {
        val expiresAt = latestExpiresAt
        val expired = expiresAt != null && !clock.instant().isBefore(expiresAt)
        if (expired) {
            clear()
        }
        return latestUserCode.takeIf { !expired && attemptId != null && attemptId == latestAttemptId }
    }

    @Synchronized
    fun clear() {
        latestAttemptId = null
        latestUserCode = null
        latestExpiresAt = null
    }
}

object GlobalDeviceCodeLoginNotificationRegistry : DeviceCodeLoginNotificationRegistry()
