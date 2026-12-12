package com.kmnexus.quotameter.app

import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.net.Uri
import android.os.Environment
import androidx.core.net.toUri
import com.kmnexus.quotameter.BuildConfig
import com.kmnexus.quotameter.R
import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.domain.update.ApkStatus
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadResult
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal data class DownloadRow(
    val id: Long,
    val uri: String?,
    val status: Int,
    val localUri: String?,
    val lastModifiedMillis: Long,
)

internal data class ApkVerificationTarget(
    val packageName: String,
    val versionCode: Long,
    val signerDigests: Set<String>,
    val expectedVersionName: String,
    val expectedSha256: String?,
)

internal data class ApkArchiveMetadata(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long,
    val signerDigests: Set<String>,
    val sha256: String?,
)

class AndroidAppUpdateDownloader(
    context: Context,
    private val inAppUpdateSupported: Boolean = !BuildConfig.DEBUG &&
        !context.applicationContext.packageName.endsWith(DEBUG_PACKAGE_SUFFIX),
) : AppUpdateDownloadUseCase {
    private val appContext = context.applicationContext

    override suspend fun status(update: AppUpdateInfo): ApkStatus = withContext(Dispatchers.IO) {
        if (!inAppUpdateSupported) return@withContext ApkStatus.IncompatibleBuild
        val manager = appContext.getSystemService(DownloadManager::class.java)
            ?: return@withContext ApkStatus.Failed
        val url = validatedDownloadUrl(update.apkDownloadUrl) ?: return@withContext ApkStatus.Failed
        suspendRunCatching { lookup(manager, url, update) }.getOrDefault(ApkStatus.Failed)
    }

    // DownloadManager retains our requests across restarts, including older public downloads.
    private fun lookup(manager: DownloadManager, url: String, update: AppUpdateInfo): ApkStatus {
        val rows = mutableListOf<DownloadRow>()
        manager.query(DownloadManager.Query()).use { cursor ->
            val sourceCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
            val statusCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val idCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val localCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
            val modifiedCol = cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
            while (cursor.moveToNext()) {
                rows += DownloadRow(
                    id = cursor.getLong(idCol),
                    uri = cursor.getString(sourceCol),
                    status = cursor.getInt(statusCol),
                    localUri = cursor.getString(localCol),
                    lastModifiedMillis = cursor.getLong(modifiedCol),
                )
            }
        }
        val latest = selectLatestDownload(rows, url) ?: return ApkStatus.Missing
        return when (latest.status) {
            DownloadManager.STATUS_SUCCESSFUL -> completed(manager, latest, update)
            DownloadManager.STATUS_FAILED -> ApkStatus.Failed
            else -> ApkStatus.Downloading
        }
    }

    private fun completed(manager: DownloadManager, row: DownloadRow, update: AppUpdateInfo): ApkStatus {
        val contentUri = manager.getUriForDownloadedFile(row.id) ?: return ApkStatus.Missing
        val directFile = row.localUri
            ?.toUri()
            ?.takeIf { it.scheme == FILE_SCHEME }
            ?.path
            ?.let(::File)
            ?.takeIf { it.isFile && it.canRead() }
        return if (directFile != null) {
            if (matchesRelease(directFile, update)) ApkStatus.Ready(contentUri.toString()) else ApkStatus.Failed
        } else {
            verifyContentUri(contentUri, update)
        }
    }

    private fun verifyContentUri(contentUri: Uri, update: AppUpdateInfo): ApkStatus {
        val stream = openContentStream(contentUri) ?: return ApkStatus.Missing
        val tempFile = File.createTempFile("update-verify-", ".apk", appContext.cacheDir)
        return try {
            stream.use { input ->
                tempFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (matchesRelease(tempFile, update)) ApkStatus.Ready(contentUri.toString()) else ApkStatus.Failed
        } finally {
            tempFile.delete()
        }
    }

    private fun openContentStream(contentUri: Uri) =
        try {
            appContext.contentResolver.openInputStream(contentUri)
        } catch (_: FileNotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        }

    @Suppress("DEPRECATION")
    private fun matchesRelease(apkFile: File, update: AppUpdateInfo): Boolean {
        val packages = appContext.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES
        val apk = packages.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
        val installed = packages.getPackageInfo(appContext.packageName, flags)
        val expectedSha256 = update.apkSha256?.takeIf { it.isNotBlank() }
        val actualSha256 = if (expectedSha256 != null) fileSha256Hex(apkFile) else null
        val target = ApkVerificationTarget(
            packageName = installed.packageName,
            versionCode = installed.longVersionCode,
            signerDigests = installed.signingInfo.sha256Digests(),
            expectedVersionName = update.versionName,
            expectedSha256 = expectedSha256,
        )
        val archive = ApkArchiveMetadata(
            packageName = apk.packageName,
            versionName = apk.versionName,
            versionCode = apk.longVersionCode,
            signerDigests = apk.signingInfo.sha256Digests(),
            sha256 = actualSha256,
        )
        return verifyApkMetadata(target, archive)
    }

    override suspend fun download(update: AppUpdateInfo): AppUpdateDownloadResult = withContext(Dispatchers.IO) {
        enqueue(update)
    }

    private fun enqueue(update: AppUpdateInfo): AppUpdateDownloadResult {
        if (!inAppUpdateSupported) {
            return AppUpdateDownloadResult.Failure("debug_build_incompatible")
        }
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
                appContext,
                Environment.DIRECTORY_DOWNLOADS,
                "${System.currentTimeMillis()}-$safeFileName",
            )
        AppUpdateDownloadResult.Enqueued(downloadManager.enqueue(request))
    }.getOrElse {
        AppUpdateDownloadResult.Failure("download_enqueue_failed")
    }

    internal companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val DEBUG_PACKAGE_SUFFIX = ".debug"
        private const val FILE_SCHEME = "file"
        private const val HASH_BUFFER_SIZE = 8_192
        private const val HTTPS_DEFAULT_PORT = 443
        private const val SHA256_ALGORITHM = "SHA-256"
        private val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )
        private val SAFE_APK_FILENAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.apk$", RegexOption.IGNORE_CASE)

        internal fun selectLatestDownload(rows: List<DownloadRow>, url: String): DownloadRow? =
            rows.asSequence()
                .filter { it.uri == url }
                .maxWithOrNull(compareBy<DownloadRow> { it.lastModifiedMillis }.thenBy { it.id })

        internal fun verifyApkMetadata(
            target: ApkVerificationTarget,
            archive: ApkArchiveMetadata,
        ): Boolean {
            val expectedVersion = target.expectedVersionName.trim().removePrefix("v").removePrefix("V")
            val shaMatches = target.expectedSha256 == null ||
                archive.sha256.equals(target.expectedSha256, ignoreCase = true)
            return archive.packageName == target.packageName &&
                archive.versionName == expectedVersion &&
                archive.versionCode > target.versionCode &&
                target.signerDigests.isNotEmpty() &&
                target.signerDigests == archive.signerDigests &&
                shaMatches
        }

        private fun SigningInfo?.sha256Digests(): Set<String> =
            this?.apkContentsSigners
                .orEmpty()
                .mapTo(linkedSetOf()) { signature ->
                    sha256Hex(signature.toByteArray())
                }

        private fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance(SHA256_ALGORITHM).digest(bytes).toLowerHex()

        private fun fileSha256Hex(file: File): String {
            val digest = MessageDigest.getInstance(SHA256_ALGORITHM)
            val buffer = ByteArray(HASH_BUFFER_SIZE)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().toLowerHex()
        }

        private fun ByteArray.toLowerHex(): String =
            joinToString("") { byte -> "%02x".format(Locale.ROOT, byte) }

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
