package com.kmnexus.quotameter.data.repository

import com.kmnexus.quotameter.core.concurrency.suspendRunCatching
import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.domain.update.AppUpdateCheckResult
import com.kmnexus.quotameter.domain.update.AppUpdateCheckUseCase
import com.kmnexus.quotameter.domain.update.AppUpdateInfo
import com.kmnexus.quotameter.domain.update.AppVersionComparator
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class GitHubReleaseAppUpdateChecker(
    private val httpClient: ProviderHttpClient,
    private val latestReleaseApiUrl: String = DEFAULT_LATEST_RELEASE_API_URL,
    private val releasesPageUrl: String = DEFAULT_RELEASES_PAGE_URL,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : AppUpdateCheckUseCase {
    override suspend fun checkForUpdate(currentVersionName: String): AppUpdateCheckResult {
        val response = suspendRunCatching {
            httpClient.get(
                url = latestReleaseApiUrl,
                headers = mapOf(
                    "Accept" to "application/vnd.github+json",
                    "User-Agent" to "QuotaMeter-Android",
                ),
            )
        }.getOrElse {
            return AppUpdateCheckResult.Failure("github_release_request_failed")
        }

        if (response.statusCode == HTTP_NOT_FOUND) return AppUpdateCheckResult.NoRelease
        if (response.statusCode !in HTTP_SUCCESS_RANGE) {
            return AppUpdateCheckResult.Failure("github_release_http_${response.statusCode}")
        }

        val release = try {
            json.decodeFromString(GitHubLatestReleaseDto.serializer(), response.body)
        } catch (_: SerializationException) {
            return AppUpdateCheckResult.Failure("github_release_parse_failed")
        } catch (_: IllegalArgumentException) {
            return AppUpdateCheckResult.Failure("github_release_parse_failed")
        }
        val versionName = release.tagName?.takeIf { it.isNotBlank() }
            ?: release.name?.takeIf { it.isNotBlank() }
            ?: return AppUpdateCheckResult.NoRelease

        if (!AppVersionComparator.isRemoteVersionNewer(currentVersionName, versionName)) {
            return AppUpdateCheckResult.UpToDate
        }

        val apkAsset = release.assets.firstNotNullOfOrNull { asset ->
            val safeName = validatedApkFileName(asset.name) ?: return@firstNotNullOfOrNull null
            val safeUrl = validatedTrustedUrl(asset.browserDownloadUrl, ALLOWED_DOWNLOAD_HOSTS)
                ?: return@firstNotNullOfOrNull null
            Triple(safeName, safeUrl, normalizedSha256Digest(asset.digest))
        } ?: return AppUpdateCheckResult.NoApkAsset

        val safeReleasePageUrl = release.htmlUrl
            ?.let { validatedTrustedUrl(it, ALLOWED_PAGE_HOSTS) }
            ?: releasesPageUrl

        return AppUpdateCheckResult.UpdateAvailable(
            AppUpdateInfo(
                versionName = versionName,
                releasePageUrl = safeReleasePageUrl,
                apkDownloadUrl = apkAsset.second,
                apkFileName = apkAsset.first,
                releaseNotes = release.body?.takeIf { it.isNotBlank() },
                apkSha256 = apkAsset.third,
            ),
        )
    }

    @Serializable
    private data class GitHubLatestReleaseDto(
        @SerialName("tag_name") val tagName: String? = null,
        val name: String? = null,
        val body: String? = null,
        @SerialName("html_url") val htmlUrl: String? = null,
        val assets: List<GitHubReleaseAssetDto> = emptyList(),
    )

    @Serializable
    private data class GitHubReleaseAssetDto(
        val name: String = "",
        @SerialName("browser_download_url") val browserDownloadUrl: String = "",
        val digest: String? = null,
    )

    private companion object {
        const val DEFAULT_LATEST_RELEASE_API_URL = "https://api.github.com/repos/tvtho99/AIQuotaMeter/releases/latest"
        const val DEFAULT_RELEASES_PAGE_URL = "https://github.com/tvtho99/AIQuotaMeter/releases"
        const val HTTP_NOT_FOUND = 404
        const val HTTPS_DEFAULT_PORT = 443
        val HTTP_SUCCESS_RANGE = 200..299
        val ALLOWED_PAGE_HOSTS = setOf("github.com")
        val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
        )
        val SAFE_APK_FILENAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\.apk$", RegexOption.IGNORE_CASE)
        val SHA256_DIGEST = Regex("^sha256:([0-9a-fA-F]{64})$", RegexOption.IGNORE_CASE)

        fun normalizedSha256Digest(rawDigest: String?): String? {
            val match = rawDigest?.trim()?.let { SHA256_DIGEST.matchEntire(it) } ?: return null
            return match.groupValues[1].lowercase(Locale.ROOT)
        }

        fun validatedTrustedUrl(rawUrl: String, allowedHosts: Set<String>): String? {
            val parsed = rawUrl.trim().toHttpUrlOrNull()
            val validTransport = parsed != null && parsed.scheme == "https" && parsed.port == HTTPS_DEFAULT_PORT
            val noUserInfo = parsed != null && parsed.username.isEmpty() && parsed.password.isEmpty()
            val hostAllowed = parsed != null && parsed.host.lowercase(Locale.ROOT) in allowedHosts
            return if (validTransport && noUserInfo && hostAllowed) parsed.toString() else null
        }

        fun validatedApkFileName(rawName: String): String? {
            val trimmed = rawName.trim()
            if (trimmed.contains("..") || !SAFE_APK_FILENAME.matches(trimmed)) return null
            return trimmed
        }
    }
}
