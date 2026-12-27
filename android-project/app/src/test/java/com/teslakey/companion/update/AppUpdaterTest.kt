package com.teslakey.companion.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `extractVersionCodeFromTag extracts trailing numeric segment`() {
        assertEquals(18, AppUpdater.extractVersionCodeFromTag("v1.0.18"))
        assertEquals(1, AppUpdater.extractVersionCodeFromTag("v1.0.1"))
        assertEquals(104, AppUpdater.extractVersionCodeFromTag("1.2.104"))
        assertEquals(18, AppUpdater.extractVersionCodeFromTag("v1.0.18-beta.2"))
        assertNull(AppUpdater.extractVersionCodeFromTag("latest"))
        assertNull(AppUpdater.extractVersionCodeFromTag(""))
    }

    @Test
    fun `parseLatestReleaseJson detects newer release and prefers S3XY-Drive apk asset`() {
        val sampleJson = """
            {
              "tag_name": "v1.0.18",
              "body": "BLE improvements and Media WebView auto-login",
              "assets": [
                {
                  "name": "other-debug.apk",
                  "browser_download_url": "https://github.com/sarkmmg/velorisApk/releases/download/v1.0.18/other-debug.apk"
                },
                {
                  "name": "S3XY-Drive.apk",
                  "browser_download_url": "https://github.com/sarkmmg/velorisApk/releases/download/v1.0.18/S3XY-Drive.apk"
                }
              ]
            }
        """.trimIndent()

        val result = AppUpdater.parseLatestReleaseJson(sampleJson, currentVersionCode = 12)
        assertTrue(result is UpdateCheckResult.UpdateAvailable)
        val info = (result as UpdateCheckResult.UpdateAvailable).info
        assertEquals("v1.0.18", info.versionName)
        assertEquals(18, info.versionCode)
        assertEquals(
            "https://github.com/sarkmmg/velorisApk/releases/download/v1.0.18/S3XY-Drive.apk",
            info.downloadUrl
        )
        assertEquals("BLE improvements and Media WebView auto-login", info.releaseNotes)
    }

    @Test
    fun `parseLatestReleaseJson returns UpToDate when remote code is not greater`() {
        val sampleJson = """
            {
              "tag_name": "v1.0.18",
              "body": "Current release",
              "assets": [
                {
                  "name": "S3XY-Drive.apk",
                  "browser_download_url": "https://github.com/sarkmmg/velorisApk/releases/download/v1.0.18/S3XY-Drive.apk"
                }
              ]
            }
        """.trimIndent()

        val equalResult = AppUpdater.parseLatestReleaseJson(sampleJson, currentVersionCode = 18)
        assertTrue(equalResult is UpdateCheckResult.UpToDate)

        val olderResult = AppUpdater.parseLatestReleaseJson(sampleJson, currentVersionCode = 25)
        assertTrue(olderResult is UpdateCheckResult.UpToDate)
    }

    @Test
    fun `isTrustedGithubDownloadUrl accepts only HTTPS GitHub hosts`() {
        assertTrue(AppUpdater.isTrustedGithubDownloadUrl("https://github.com/sarkmmg/velorisApk/releases/download/v1.0.18/S3XY-Drive.apk"))
        assertTrue(AppUpdater.isTrustedGithubDownloadUrl("https://objects.githubusercontent.com/github-production-release-asset/S3XY-Drive.apk"))
        assertFalse(AppUpdater.isTrustedGithubDownloadUrl("http://github.com/sarkmmg/velorisApk/releases/download/v1.0.18/S3XY-Drive.apk"))
        assertFalse(AppUpdater.isTrustedGithubDownloadUrl("https://evil.example.com/S3XY-Drive.apk"))
    }

    @Test
    fun `parseRedirectLocation resolves tag and direct APK URL without GitHub API`() {
        val location = "https://github.com/sarkmmg/velorisApk/releases/tag/v1.0.21"
        assertEquals("v1.0.21", AppUpdater.extractTagFromRedirectLocation(location))

        val available = AppUpdater.parseRedirectLocation(location, currentVersionCode = 18)
        assertTrue(available is UpdateCheckResult.UpdateAvailable)
        val info = (available as UpdateCheckResult.UpdateAvailable).info
        assertEquals("v1.0.21", info.versionName)
        assertEquals(21, info.versionCode)
        assertEquals(
            "https://github.com/sarkmmg/velorisApk/releases/download/v1.0.21/S3XY-Drive.apk",
            info.downloadUrl
        )

        val upToDate = AppUpdater.parseRedirectLocation(location, currentVersionCode = 21)
        assertTrue(upToDate is UpdateCheckResult.UpToDate)
    }

    @Test
    fun `formatShortNetworkError maps common network exceptions cleanly`() {
        assertEquals("timeout", AppUpdater.formatShortNetworkError(java.net.SocketTimeoutException("Read timed out")))
        assertEquals("DNS / offline", AppUpdater.formatShortNetworkError(java.net.UnknownHostException("api.github.com")))
    }

    @Test
    fun `shouldPostFallbackNotification always enables fallback on Android 14+ or launch failure`() {
        assertFalse(AppUpdateReplacedReceiver.shouldPostFallbackNotification(sdkInt = 31, directLaunchSucceeded = true))
        assertFalse(AppUpdateReplacedReceiver.shouldPostFallbackNotification(sdkInt = 33, directLaunchSucceeded = true))
        assertTrue(AppUpdateReplacedReceiver.shouldPostFallbackNotification(sdkInt = 33, directLaunchSucceeded = false))
        assertTrue(AppUpdateReplacedReceiver.shouldPostFallbackNotification(sdkInt = 34, directLaunchSucceeded = true))
        assertTrue(AppUpdateReplacedReceiver.shouldPostFallbackNotification(sdkInt = 35, directLaunchSucceeded = true))
        assertTrue(AppUpdateReplacedReceiver.shouldPostFallbackNotification(sdkInt = 35, directLaunchSucceeded = false))
    }
}
