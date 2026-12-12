package com.kmnexus.quotameter.domain.update

data class AppUpdateInfo(
    val versionName: String,
    val releasePageUrl: String,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val releaseNotes: String? = null,
    val apkSha256: String? = null,
)

sealed interface AppUpdateCheckResult {
    data class UpdateAvailable(val update: AppUpdateInfo) : AppUpdateCheckResult
    data object UpToDate : AppUpdateCheckResult
    data object NoRelease : AppUpdateCheckResult
    data object NoApkAsset : AppUpdateCheckResult
    data class Failure(val safeReason: String? = null) : AppUpdateCheckResult
}

fun interface AppUpdateCheckUseCase {
    suspend fun checkForUpdate(currentVersionName: String): AppUpdateCheckResult
}

object NoopAppUpdateCheckUseCase : AppUpdateCheckUseCase {
    override suspend fun checkForUpdate(currentVersionName: String): AppUpdateCheckResult = AppUpdateCheckResult.NoRelease
}

sealed interface AppUpdateDownloadResult {
    data class Enqueued(val downloadId: Long) : AppUpdateDownloadResult
    data class Failure(val safeReason: String? = null) : AppUpdateDownloadResult
}

sealed interface ApkStatus {
    data object Missing : ApkStatus
    data object Downloading : ApkStatus
    data class Ready(val contentUri: String) : ApkStatus
    data object IncompatibleBuild : ApkStatus
    data object Failed : ApkStatus
}

fun interface AppUpdateDownloadUseCase {
    suspend fun status(update: AppUpdateInfo): ApkStatus = ApkStatus.Missing
    suspend fun download(update: AppUpdateInfo): AppUpdateDownloadResult
}

object NoopAppUpdateDownloadUseCase : AppUpdateDownloadUseCase {
    override suspend fun download(update: AppUpdateInfo): AppUpdateDownloadResult =
        AppUpdateDownloadResult.Failure("app_update_downloader_not_wired")
}

fun interface AppUpdateNotifier {
    fun notifyUpdateAvailable(update: AppUpdateInfo)
}
