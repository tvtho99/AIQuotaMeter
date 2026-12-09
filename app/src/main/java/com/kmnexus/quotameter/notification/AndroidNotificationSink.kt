package com.kmnexus.quotameter.notification

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kmnexus.quotameter.MainActivity
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.domain.settings.NotificationPreferenceReader
import com.kmnexus.quotameter.ui.navigation.QuotaMeterLaunchDestination
import com.kmnexus.quotameter.ui.navigation.QuotaMeterRoute

class AndroidNotificationSink(
    context: Context,
    private val renderer: AndroidNotificationRenderer = AndroidNotificationRenderer(context),
) : NotificationSink {
    private val appContext = context.applicationContext

    @Volatile
    private var channelsLocaleTag: String? = null

    @SuppressLint("MissingPermission")
    override fun post(request: NotificationRequest) {
        if (!hasPostNotificationPermission(appContext)) return
        ensureChannelsCreated()
        try {
            NotificationManagerCompat.from(appContext).notify(
                request.notificationId,
                renderer.render(request),
            )
        } catch (_: SecurityException) {
            return
        }
    }

    override fun cancel(notificationId: Int) {
        NotificationManagerCompat.from(appContext).cancel(notificationId)
    }

    private fun ensureChannelsCreated() {
        val currentLocaleTag = appContext.resources.configuration.locales.toLanguageTags()
        if (channelsLocaleTag != currentLocaleTag) {
            NotificationChannels.createAll(appContext)
            channelsLocaleTag = currentLocaleTag
        }
    }
}

class AndroidNotificationRequestOptionsReader(
    context: Context,
    private val notificationPreferenceReader: NotificationPreferenceReader,
) : NotificationRequestOptionsReader {
    private val appContext = context.applicationContext

    override suspend fun currentOptions(): NotificationRequestOptions {
        val preferences = notificationPreferenceReader.notificationPreferences()
        return NotificationRequestOptions(
            notificationPermissionAvailable = hasNotificationPermission(),
            statusNotificationEnabled = preferences.statusNotificationEnabled,
            quotaAlertsEnabled = preferences.quotaAlertsEnabled,
            accountErrorsEnabled = preferences.accountErrorsEnabled,
        )
    }

    private fun hasNotificationPermission(): Boolean = hasPostNotificationPermission(appContext)
}

class NotificationPreferenceAlertThresholdsReader(
    private val notificationPreferenceReader: NotificationPreferenceReader,
) : AlertThresholdsReader {
    override suspend fun currentThresholds(): AlertThresholds {
        val preferences = notificationPreferenceReader.notificationPreferences()
        return AlertThresholds(
            caution = preferences.cautionThreshold,
            warning = preferences.warningThreshold,
            limit = preferences.limitThreshold,
            balanceCaution = preferences.balanceCautionThreshold,
            balanceWarning = preferences.balanceWarningThreshold,
        )
    }
}

class AndroidNotificationRenderer(
    context: Context,
) {
    private val appContext = context.applicationContext

    fun render(request: NotificationRequest): Notification {
        val title = request.title.resolve(appContext)
        val body = request.body.resolve(appContext)

        val isDeviceCodeWaiting = request.ongoing &&
            request.notificationId == NotificationOrchestrator.AUTH_LOGIN_NOTIFICATION_ID
        val visibility = if (isDeviceCodeWaiting) {
            NotificationCompat.VISIBILITY_SECRET
        } else {
            NotificationCompat.VISIBILITY_PRIVATE
        }
        val builder = NotificationCompat.Builder(appContext, request.channelId)
            .setSmallIcon(R.drawable.ic_notification_status)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentPendingIntent(request.pendingIntent))
            .setOngoing(request.ongoing)
            .setOnlyAlertOnce(request.ongoing)
            .setAutoCancel(!request.ongoing)
            .setPriority(request.priority())
            .setVisibility(visibility)

        if (!isDeviceCodeWaiting) {
            builder.setPublicVersion(
                NotificationCompat.Builder(appContext, request.channelId)
                    .setSmallIcon(R.drawable.ic_notification_status)
                    .setContentTitle(appContext.getString(R.string.app_name))
                    .build(),
            )
        }

        request.timeoutAfterMillis?.let(builder::setTimeoutAfter)
        request.actions.forEach { action ->
            val actionBuilder = NotificationCompat.Action.Builder(
                R.drawable.ic_notification_status,
                action.title.resolve(appContext),
                actionPendingIntent(action.intent),
            )
            if (action.intent.action == NotificationActionType.CopyDeviceCode) {
                actionBuilder.setAuthenticationRequired(true)
            }
            builder.addAction(actionBuilder.build())
        }

        return builder
            .build()
    }

    private fun contentPendingIntent(metadata: NotificationPendingIntentMetadata): PendingIntent {
        val intent = when (metadata.destination) {
            NotificationDestination.Home -> mainActivityIntent(QuotaMeterLaunchDestination.Home)
            NotificationDestination.AddAccount -> mainActivityIntent(QuotaMeterLaunchDestination.AddAccount)
            NotificationDestination.AppUpdate -> mainActivityIntent(QuotaMeterLaunchDestination.SettingsUpdate)
            NotificationDestination.ExternalUrl -> {
                val safeUri = parseSafeExternalHttpsUri(metadata.externalUrl)
                if (safeUri != null) {
                    Intent(Intent.ACTION_VIEW, safeUri).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                    }
                } else {
                    mainActivityIntent(QuotaMeterLaunchDestination.AddAccount)
                }
            }
        }
        return PendingIntent.getActivity(
            appContext,
            metadata.requestCode,
            intent,
            metadata.flags,
        )
    }

    private fun mainActivityIntent(destination: QuotaMeterLaunchDestination): Intent =
        Intent(appContext, MainActivity::class.java).apply {
            putExtra(QuotaMeterRoute.EXTRA_LAUNCH_DESTINATION, destination.value)
        }

    private fun parseSafeExternalHttpsUri(rawUrl: String?): Uri? {
        val candidate = rawUrl?.takeIf { it.isNotBlank() } ?: return null
        val uri = Uri.parse(candidate)
        val isHttps = uri.scheme.equals(HTTPS_SCHEME, ignoreCase = true)
        val hasHost = !uri.host.isNullOrBlank()
        val hasUserInfo = !uri.userInfo.isNullOrEmpty()
        return uri.takeIf { isHttps && hasHost && !hasUserInfo }
    }

    private fun actionPendingIntent(metadata: NotificationActionIntentMetadata): PendingIntent {
        val intent = when (metadata.action) {
            NotificationActionType.CopyDeviceCode -> Intent(
                appContext,
                DeviceCodeLoginCopyCodeReceiver::class.java,
            ).apply {
                action = DeviceCodeLoginCopyCodeReceiver.ACTION_COPY_DEVICE_CODE
                putExtra(DeviceCodeLoginCopyCodeReceiver.EXTRA_ATTEMPT_ID, metadata.attemptId)
            }
        }
        return PendingIntent.getBroadcast(
            appContext,
            metadata.requestCode,
            intent,
            metadata.flags,
        )
    }
}

private fun hasPostNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

private const val HTTPS_SCHEME = "https"

private fun NotificationText.resolve(context: Context): String =
    context.getString(
        resourceId,
        *formatArgs.map { arg -> if (arg is NotificationText) arg.resolve(context) else arg }.toTypedArray(),
    )

private fun NotificationRequest.priority(): Int =
    if (channelId == NotificationChannels.STATUS_CHANNEL_ID) {
        NotificationCompat.PRIORITY_LOW
    } else {
        NotificationCompat.PRIORITY_DEFAULT
    }
