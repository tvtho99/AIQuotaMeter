package com.kmnexus.quotameter.notification

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import com.kmnexus.quotameter.R

class DeviceCodeLoginCopyCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_COPY_DEVICE_CODE) return
        val attemptId = intent.getStringExtra(EXTRA_ATTEMPT_ID)
        val code = GlobalDeviceCodeLoginNotificationRegistry.codeForAttempt(attemptId) ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clipData = ClipData.newPlainText(
            context.getString(R.string.notification_auth_login_copy_code),
            code,
        )
        val sensitiveExtraKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            COMPAT_EXTRA_IS_SENSITIVE
        }
        clipData.description.extras = PersistableBundle().apply {
            putBoolean(sensitiveExtraKey, true)
        }
        clipboard.setPrimaryClip(clipData)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(
                context,
                context.getString(R.string.notification_auth_login_code_copied),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    companion object {
        const val ACTION_COPY_DEVICE_CODE = "com.kmnexus.quotameter.action.COPY_DEVICE_CODE"
        const val EXTRA_ATTEMPT_ID = "com.kmnexus.quotameter.extra.DEVICE_CODE_ATTEMPT_ID"
        private const val COMPAT_EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}
