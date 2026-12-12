package com.kmnexus.quotameter.app

import android.app.DownloadManager
import com.kmnexus.quotameter.domain.update.ApkStatus
import com.kmnexus.quotameter.domain.update.AppUpdateDownloadResult
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AndroidAppUpdateDownloaderTest {
    private val updateInfo = AppUpdateInfo(
        versionName = "v1.0.4",
        releasePageUrl = "https://github.com/tvtho99/AIQuotaMeter/releases/tag/v1.0.4",
        apkDownloadUrl = "https://github.com/tvtho99/AIQuotaMeter/releases/download/v1.0.4/quotameter-1.0.4.apk",
        apkFileName = "quotameter-1.0.4.apk",
    )

    @Test
    fun `selectLatestDownload picks newest row by timestamp and id ignoring unrelated urls`() {
        val url = updateInfo.apkDownloadUrl
        val rows = listOf(
            DownloadRow(
                id = 10L,
                uri = url,
                status = DownloadManager.STATUS_FAILED,
                localUri = null,
                lastModifiedMillis = 1_000L,
            ),
            DownloadRow(
                id = 99L,
                uri = "https://github.com/tvtho99/AIQuotaMeter/releases/download/v1.0.3/quotameter-1.0.3.apk",
                status = DownloadManager.STATUS_SUCCESSFUL,
                localUri = "file:///tmp/other.apk",
                lastModifiedMillis = 9_999L,
            ),
            DownloadRow(
                id = 11L,
                uri = url,
                status = DownloadManager.STATUS_SUCCESSFUL,
                localUri = "file:///tmp/older.apk",
                lastModifiedMillis = 2_000L,
            ),
            DownloadRow(
                id = 12L,
                uri = url,
                status = DownloadManager.STATUS_SUCCESSFUL,
                localUri = "file:///tmp/newer.apk",
                lastModifiedMillis = 2_000L,
            ),
        )

        val selected = AndroidAppUpdateDownloader.selectLatestDownload(rows, url)

        assertEquals(12L, selected?.id)
        assertNull(AndroidAppUpdateDownloader.selectLatestDownload(rows, "https://github.com/missing.apk"))
    }

    @Test
    fun `verifyApkMetadata accepts valid release upgrade with matching or absent sha256`() {
        val sha = "a".repeat(64)
        val target = baseTarget(expectedSha256 = sha)
        val archive = baseArchive(sha256 = sha.uppercase())

        assertTrue(AndroidAppUpdateDownloader.verifyApkMetadata(target, archive))
        assertTrue(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target.copy(expectedSha256 = null),
                archive.copy(sha256 = null),
            ),
        )
    }

    @Test
    fun `verifyApkMetadata rejects debug package mismatch equal or lower versionCode and bad signers or sha256`() {
        val sha = "a".repeat(64)
        val target = baseTarget(expectedSha256 = sha)
        val archive = baseArchive(sha256 = sha)

        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target.copy(packageName = "com.kmnexus.quotameter.debug"),
                archive,
            ),
        )
        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target,
                archive.copy(versionCode = target.versionCode),
            ),
        )
        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target,
                archive.copy(versionCode = target.versionCode - 1),
            ),
        )
        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target,
                archive.copy(versionName = "1.0.3"),
            ),
        )
        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target,
                archive.copy(signerDigests = setOf("other-signer")),
            ),
        )
        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target.copy(signerDigests = emptySet()),
                archive.copy(signerDigests = emptySet()),
            ),
        )
        assertFalse(
            AndroidAppUpdateDownloader.verifyApkMetadata(
                target,
                archive.copy(sha256 = "b".repeat(64)),
            ),
        )
    }

    @Test
    fun `unsupported debug build reports IncompatibleBuild and refuses to enqueue download`() = runTest {
        val downloader = AndroidAppUpdateDownloader(
            context = RuntimeEnvironment.getApplication(),
            inAppUpdateSupported = false,
        )

        assertEquals(ApkStatus.IncompatibleBuild, downloader.status(updateInfo))
        assertEquals(
            AppUpdateDownloadResult.Failure("debug_build_incompatible"),
            downloader.download(updateInfo),
        )
    }

    private fun baseTarget(expectedSha256: String? = null) = ApkVerificationTarget(
        packageName = "com.kmnexus.quotameter",
        versionCode = 10003L,
        signerDigests = setOf("signer-1"),
        expectedVersionName = "v1.0.4",
        expectedSha256 = expectedSha256,
    )

    private fun baseArchive(sha256: String? = null) = ApkArchiveMetadata(
        packageName = "com.kmnexus.quotameter",
        versionName = "1.0.4",
        versionCode = 10004L,
        signerDigests = setOf("signer-1"),
        sha256 = sha256,
    )
}
