package com.kmnexus.quotameter.ui.auth

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.kmnexus.quotameter.MainActivity
import com.kmnexus.quotameter.R

/**
 * Temporary shortService keeping the process alive while an external-browser
 * OAuth loopback callback is awaited. Carries no codes, URLs, state, or tokens.
 */
class OAuthLoopbackKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureNotificationChannel()
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: ForegroundServiceStartNotAllowedException) {
            stopSelf(startId)
        } catch (_: SecurityException) {
            stopSelf(startId)
        } catch (_: IllegalStateException) {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        stopSelf(startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf(startId)
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.auth_oauth_keep_alive_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val returnIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            returnIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_status)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.auth_oauth_keep_alive_notification))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "oauth_loopback_keep_alive"
        private const val NOTIFICATION_ID = 4_102

        fun startSafely(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, OAuthLoopbackKeepAliveService::class.java)
            try {
                appContext.startForegroundService(intent)
            } catch (_: ForegroundServiceStartNotAllowedException) {
                // Best-effort keep-alive: continue loopback login without the service.
            } catch (_: SecurityException) {
                // Best-effort keep-alive: continue loopback login without the service.
            } catch (_: IllegalStateException) {
                // Best-effort keep-alive: continue loopback login without the service.
            }
        }

        fun stopSafely(context: Context) {
            val appContext = context.applicationContext
            try {
                appContext.stopService(Intent(appContext, OAuthLoopbackKeepAliveService::class.java))
            } catch (_: SecurityException) {
                // Best-effort stop.
            } catch (_: IllegalStateException) {
                // Best-effort stop.
            }
        }
    }
}
