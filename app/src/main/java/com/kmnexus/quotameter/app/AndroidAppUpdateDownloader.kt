package com.kmnexus.quotameter.app

import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.Environment
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadResult
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import com.kmnexus.quotameter.domain.update.ApkStatus
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class AndroidAppUpdateDownloader(
    context: Context,
) : AppUpdateDownloadUseCase {
    private val appContext = context.applicationContext

    override suspend fun status(update: AppUpdateInfo): ApkStatus = withContext(Dispatchers.IO) {
        val manager = appContext.getSystemService(DownloadManager::class.java)
            ?: return@withContext ApkStatus.Failed
        val url = validatedDownloadUrl(update.apkDownloadUrl) ?: return@withContext ApkStatus.Failed
        suspendRunCatching { lookup(manager, url, update) }.getOrDefault(ApkStatus.Failed)
    }

    // DownloadManager retains our requests across restarts, including older public downloads.
    private fun lookup(manager: DownloadManager, url: String, update: AppUpdateInfo): ApkStatus {
        manager.query(DownloadManager.Query()).use { rows ->
            val source = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
            val status = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val id = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val local = rows.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
            while (rows.moveToNext()) {
                if (rows.getString(source) != url) continue
                return when (rows.getInt(status)) {
                    DownloadManager.STATUS_SUCCESSFUL ->
                        completed(manager, rows.getLong(id), rows.getString(local), update)
                    DownloadManager.STATUS_FAILED -> ApkStatus.Failed
                    else -> ApkStatus.Downloading
                }
            }
        }
        return ApkStatus.Missing
    }

    private fun completed(manager: DownloadManager, id: Long, local: String?, update: AppUpdateInfo): ApkStatus {
        val uri = manager.getUriForDownloadedFile(id)
        val path = local?.toUri()?.path
        return when {
            uri == null || path == null || !java.io.File(path).isFile -> ApkStatus.Missing
            matchesRelease(path, update) -> ApkStatus.Ready(uri.toString())
            else -> ApkStatus.Failed
        }
    }

    @Suppress("DEPRECATION")
    private fun matchesRelease(path: String, update: AppUpdateInfo): Boolean {
        val packages = appContext.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val apk = packages.getPackageArchiveInfo(path, flags) ?: return false
        val installed = packages.getPackageInfo(appContext.packageName, flags)
        val signers = installed.signingInfo?.apkContentsSigners.orEmpty()
        return apk.packageName == installed.packageName &&
            apk.versionName == update.versionName.trim().removePrefix("v").removePrefix("V") &&
            apk.longVersionCode >= installed.longVersionCode &&
            signers.isNotEmpty() && signers.toSet() == apk.signingInfo?.apkContentsSigners?.toSet()
    }

    override suspend fun download(update: AppUpdateInfo): AppUpdateDownloadResult = withContext(Dispatchers.IO) {
        enqueue(update)
    }

    private fun enqueue(update: AppUpdateInfo): AppUpdateDownloadResult {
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
        val request = DownloadManager.Request(safeUrl.toUri())
            .setTitle(safeFileName)
            .setDescription(
                appContext.getString(R.string.settings_update_download_description, versionName),
            )
            .setMimeType(APK_MIME_TYPE)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(
                appContext, Environment.DIRECTORY_DOWNLOADS, "${System.currentTimeMillis()}-$safeFileName",
            )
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
