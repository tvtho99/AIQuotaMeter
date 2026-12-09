package com.kmnexus.quotameter.app

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadResult
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class AndroidAppUpdateDownloader(
    context: Context,
) : AppUpdateDownloadUseCase {
    private val appContext = context.applicationContext

    override suspend fun download(update: AppUpdateInfo): AppUpdateDownloadResult {
        val safeUrl = validatedDownloadUrl(update.apkDownloadUrl)
        val safeFileName = validatedApkFileName(update.apkFileName)
        val downloadManager = appContext.getSystemService(DownloadManager::class.java)
        return when {
            safeUrl == null -> AppUpdateDownloadResult.Failure("download_url_untrusted")
            safeFileName == null -> AppUpdateDownloadResult.Failure("download_filename_invalid")
            downloadManager == null -> AppUpdateDownloadResult.Failure("download_manager_unavailable")
            else -> enqueueDownload(downloadManager, safeUrl, safeFileName, update.versionName)
        }
    }

    private fun enqueueDownload(
        downloadManager: DownloadManager,
        safeUrl: String,
        safeFileName: String,
        versionName: String,
    ): AppUpdateDownloadResult = suspendRunCatching {
        val request = DownloadManager.Request(Uri.parse(safeUrl))
            .setTitle(safeFileName)
            .setDescription(
                appContext.getString(R.string.settings_update_download_description, versionName),
            )
            .setMimeType(APK_MIME_TYPE)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeFileName)
        AppUpdateDownloadResult.Enqueued(downloadManager.enqueue(request))
    }.getOrElse {
        AppUpdateDownloadResult.Failure("download_enqueue_failed")
    }

    internal companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val HTTPS_DEFAULT_PORT = 443
        private val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )
        private val SAFE_APK_FILENAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.apk$", RegexOption.IGNORE_CASE)

        fun validatedDownloadUrl(rawUrl: String): String? {
            val parsed = rawUrl.trim().toHttpUrlOrNull()
            val isHttps = parsed != null && parsed.scheme == "https" && parsed.port == HTTPS_DEFAULT_PORT
            val hasNoCredentials = parsed != null && parsed.username.isEmpty() && parsed.password.isEmpty()
            val hostAllowed = parsed != null && parsed.host.lowercase(Locale.ROOT) in ALLOWED_DOWNLOAD_HOSTS
            return if (isHttps && hasNoCredentials && hostAllowed) parsed.toString() else null
        }

        fun validatedApkFileName(rawName: String): String? {
            val trimmed = rawName.trim()
            if (trimmed.contains("..") || !SAFE_APK_FILENAME.matches(trimmed)) return null
            return trimmed
        }
    }
}
