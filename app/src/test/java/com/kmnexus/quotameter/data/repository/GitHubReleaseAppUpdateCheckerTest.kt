package com.kmnexus.quotameter.data.repository

import com.kmnexus.quotameter.core.network.ProviderHttpClient
import com.kmnexus.quotameter.domain.update.AppUpdateCheckResult
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GitHubReleaseAppUpdateCheckerTest {
    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `newer latest release with apk asset returns update`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "https://github.com/tvtho99/AIQuotaMeter/releases/tag/v0.2.0",
                      "assets": [
                        {
                          "name": "QuotaMeter-0.2.0.apk",
                          "browser_download_url": "https://github.com/tvtho99/AIQuotaMeter/releases/download/v0.2.0/QuotaMeter-0.2.0.apk"
                        },
                        {
                          "name": "source.zip",
                          "browser_download_url": "https://example.test/source.zip"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        val checker = newChecker()

        val result = checker.checkForUpdate(currentVersionName = "0.1.0-debug")

        assertTrue(result is AppUpdateCheckResult.UpdateAvailable)
        val update = (result as AppUpdateCheckResult.UpdateAvailable).update
        assertEquals("v0.2.0", update.versionName)
        assertEquals("QuotaMeter-0.2.0.apk", update.apkFileName)
        assertEquals(
            "https://github.com/tvtho99/AIQuotaMeter/releases/download/v0.2.0/QuotaMeter-0.2.0.apk",
            update.apkDownloadUrl,
        )
        assertEquals("/repos/tvtho99/AIQuotaMeter/releases/latest", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `same latest release is up to date`() = runTest {
        server.enqueue(latestReleaseResponse(tagName = "v0.1.0"))
        val checker = newChecker()

        val result = checker.checkForUpdate(currentVersionName = "0.1.0-debug")

        assertEquals(AppUpdateCheckResult.UpToDate, result)
    }

    @Test
    fun `latest release without apk asset is reported separately`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "https://github.com/tvtho99/AIQuotaMeter/releases/tag/v0.2.0",
                      "assets": [
                        {
                          "name": "QuotaMeter-0.2.0.zip",
                          "browser_download_url": "https://example.test/QuotaMeter-0.2.0.zip"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        val checker = newChecker()

        val result = checker.checkForUpdate(currentVersionName = "0.1.0")

        assertEquals(AppUpdateCheckResult.NoApkAsset, result)
    }

    @Test
    fun `github latest release 404 is no release`() = runTest {
        server.enqueue(MockResponse.Builder().code(404).body("{} ").build())
        val checker = newChecker()

        val result = checker.checkForUpdate(currentVersionName = "0.1.0")

        assertEquals(AppUpdateCheckResult.NoRelease, result)
    }

    @Test
    fun `maps release body to release notes`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "https://github.com/tvtho99/AIQuotaMeter/releases/tag/v0.2.0",
                      "body": "## Changes\n- new stuff",
                      "assets": [
                        {
                          "name": "QuotaMeter-0.2.0.apk",
                          "browser_download_url": "https://github.com/tvtho99/AIQuotaMeter/releases/download/v0.2.0/app.apk"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = newChecker().checkForUpdate(currentVersionName = "0.1.0")

        val update = (result as AppUpdateCheckResult.UpdateAvailable).update
        assertEquals("## Changes\n- new stuff", update.releaseNotes)
    }

    @Test
    fun `missing release body yields null notes`() = runTest {
        server.enqueue(latestReleaseResponse(tagName = "v0.2.0"))

        val result = newChecker().checkForUpdate(currentVersionName = "0.1.0")

        val update = (result as AppUpdateCheckResult.UpdateAvailable).update
        assertNull(update.releaseNotes)
    }

    @Test
    fun `rejects apk asset with untrusted host or traversal filename`() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v0.2.0",
                      "html_url": "https://evil.test/release",
                      "assets": [
                        {
                          "name": "../evil.apk",
                          "browser_download_url": "https://github.com/tvtho99/AIQuotaMeter/releases/download/v0.2.0/evil.apk"
                        },
                        {
                          "name": "QuotaMeter-0.2.0.apk",
                          "browser_download_url": "http://github.com/tvtho99/AIQuotaMeter/releases/download/v0.2.0/QuotaMeter.apk"
                        },
                        {
                          "name": "QuotaMeter-0.2.0.apk",
                          "browser_download_url": "https://evil.test/QuotaMeter.apk"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val result = newChecker().checkForUpdate(currentVersionName = "0.1.0")

        assertEquals(AppUpdateCheckResult.NoApkAsset, result)
    }

    @Test
    fun `parses valid sha256 asset digest and ignores invalid digest`() = runTest {
        val upperHex = "A1B2C3D4".repeat(8)
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v1.0.4",
                      "html_url": "https://github.com/tvtho99/AIQuotaMeter/releases/tag/v1.0.4",
                      "assets": [
                        {
                          "name": "quotameter-1.0.4.apk",
                          "browser_download_url": "https://github.com/tvtho99/AIQuotaMeter/releases/download/v1.0.4/quotameter-1.0.4.apk",
                          "digest": "SHA256:$upperHex"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    """
                    {
                      "tag_name": "v1.0.4",
                      "html_url": "https://github.com/tvtho99/AIQuotaMeter/releases/tag/v1.0.4",
                      "assets": [
                        {
                          "name": "quotameter-1.0.4.apk",
                          "browser_download_url": "https://github.com/tvtho99/AIQuotaMeter/releases/download/v1.0.4/quotameter-1.0.4.apk",
                          "digest": "sha256:not-hex"
                        }
                      ]
                    }
                    """.trimIndent(),
                )
                .build(),
        )

        val checker = newChecker()
        val valid = (checker.checkForUpdate("1.0.3") as AppUpdateCheckResult.UpdateAvailable).update
        val invalid = (checker.checkForUpdate("1.0.3") as AppUpdateCheckResult.UpdateAvailable).update

        assertEquals(upperHex.lowercase(), valid.apkSha256)
        assertNull(invalid.apkSha256)
    }

    private fun newChecker(): GitHubReleaseAppUpdateChecker =
        GitHubReleaseAppUpdateChecker(
            httpClient = ProviderHttpClient(),
            latestReleaseApiUrl = server.url("/repos/tvtho99/AIQuotaMeter/releases/latest").toString(),
        )

    private fun latestReleaseResponse(tagName: String): MockResponse =
        MockResponse.Builder()
            .code(200)
            .body(
                """
                {
                  "tag_name": "$tagName",
                  "html_url": "https://github.com/tvtho99/AIQuotaMeter/releases/tag/$tagName",
                  "assets": [
                    {
                      "name": "QuotaMeter-$tagName.apk",
                      "browser_download_url": "https://github.com/tvtho99/AIQuotaMeter/releases/download/$tagName/QuotaMeter.apk"
                    }
                  ]
                }
                """.trimIndent(),
            )
            .build()
}
