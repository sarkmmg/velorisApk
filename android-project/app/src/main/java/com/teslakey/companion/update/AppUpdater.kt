package com.teslakey.companion.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.teslakey.companion.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val downloadUrl: String,
    val releaseNotes: String
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: UpdateInfo) : UpdateCheckResult
    data class UpToDate(val latestTag: String?, val remoteCode: Int?) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

sealed interface InstallLaunchResult {
    data object InstallerLaunched : InstallLaunchResult
    data object PermissionRequired : InstallLaunchResult
    data class Failed(val message: String) : InstallLaunchResult
}

enum class ManualUpdateCheckStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    ERROR
}

data class AppUpdateUiState(
    val availableUpdate: UpdateInfo? = null,
    val showDialog: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Int = 0,
    val downloadedApkFile: File? = null,
    val awaitingInstallPermission: Boolean = false,
    val downloadError: String? = null,
    val manualCheckStatus: ManualUpdateCheckStatus = ManualUpdateCheckStatus.IDLE,
    val manualCheckError: String? = null
)

/**
 * In-App Auto-Updater powered by GitHub Releases (`sarkmmg/velorisApk`).
 *
 * - Checks `releases/latest`, parses the trailing numeric version code from `tag_name`
 *   (e.g. `"v1.0.18"` -> `18`), and compares against `BuildConfig.VERSION_CODE`.
 * - Downloads `S3XY-Drive.apk` into `cacheDir/updates/S3XY-Drive.apk` with 0..100% progress.
 * - Verifies `canRequestPackageInstalls()` before launching the Android package installer
 *   via `FileProvider`.
 */
class AppUpdater(
    private val appContext: Context,
    private val httpClient: OkHttpClient = defaultHttpClient()
) {

    suspend fun checkForUpdate(
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateInfo? {
        return when (val result = checkForUpdateDetailed(currentVersionCode)) {
            is UpdateCheckResult.UpdateAvailable -> result.info
            else -> null
        }
    }

    suspend fun checkForUpdateDetailed(
        currentVersionCode: Int = BuildConfig.VERSION_CODE
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "S3XY-Drive-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyText = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error("GitHub HTTP ${response.code}")
                }
                if (bodyText.isBlank()) {
                    return@withContext UpdateCheckResult.Error("Empty release response")
                }
                parseLatestReleaseJson(bodyText, currentVersionCode)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.message ?: "Network error")
        }
    }

    /**
     * Downloads the release APK into `cacheDir/updates/S3XY-Drive.apk`, reporting 0..100% progress
     * on the main dispatcher (`-1` if total size is unknown).
     */
    suspend fun downloadApk(
        downloadUrl: String,
        onProgress: (Int) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isTrustedGithubDownloadUrl(downloadUrl)) {
            return@withContext Result.failure(IllegalArgumentException("Untrusted update download URL"))
        }

        val updatesDir = File(appContext.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        val targetFile = File(updatesDir, TARGET_APK_NAME)
        val tempFile = File(updatesDir, "$TARGET_APK_NAME.tmp")

        try {
            if (tempFile.exists()) tempFile.delete()

            val request = Request.Builder()
                .url(downloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "S3XY-Drive-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Download HTTP ${response.code}"))
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Empty APK response"))

                val totalBytes = body.contentLength()
                var downloadedBytes = 0L
                var lastReportedPercent = -2

                withContext(Dispatchers.Main) {
                    onProgress(if (totalBytes > 0L) 0 else -1)
                }

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloadedBytes += read

                            if (totalBytes > 0L) {
                                val percent = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (percent != lastReportedPercent) {
                                    lastReportedPercent = percent
                                    withContext(Dispatchers.Main) {
                                        onProgress(percent)
                                    }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (downloadedBytes <= 0L) {
                    tempFile.delete()
                    return@withContext Result.failure(IllegalStateException("Downloaded APK is empty"))
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            withContext(Dispatchers.Main) {
                onProgress(100)
            }
            Result.success(targetFile)
        } catch (ce: CancellationException) {
            tempFile.delete()
            throw ce
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    fun canRequestPackageInstalls(context: Context = appContext): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openUnknownAppSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    /**
     * Checks `canRequestPackageInstalls()`:
     * - If not yet granted, opens `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for this app and
     *   returns [InstallLaunchResult.PermissionRequired].
     * - If granted, launches the Android package installer via `FileProvider`.
     */
    fun installApk(context: Context, apkFile: File): InstallLaunchResult {
        if (!apkFile.exists() || apkFile.length() <= 0L) {
            return InstallLaunchResult.Failed("APK file not found")
        }

        if (!canRequestPackageInstalls(context)) {
            return try {
                openUnknownAppSourcesSettings(context)
                InstallLaunchResult.PermissionRequired
            } catch (e: Exception) {
                InstallLaunchResult.Failed(e.message ?: "Unable to open install permission settings")
            }
        }

        return try {
            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallLaunchResult.InstallerLaunched
        } catch (e: Exception) {
            InstallLaunchResult.Failed(e.message ?: "Unable to launch installer")
        }
    }

    companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/sarkmmg/velorisApk/releases/latest"
        const val TARGET_APK_NAME = "S3XY-Drive.apk"
        private const val UPDATES_DIR_NAME = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val DOWNLOAD_BUFFER_BYTES = 8 * 1024

        private val jsonParser = Json { ignoreUnknownKeys = true }

        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .writeTimeout(30L, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /**
         * Extracts the trailing numeric version code from a GitHub release tag.
         * Examples:
         * - `"v1.0.18"` -> `18`
         * - `"1.0.42"` -> `42`
         * - `"v1.0.18-beta.1"` -> `18`
         * - `"latest"` -> `null`
         */
        internal fun extractVersionCodeFromTag(tagName: String): Int? {
            val trimmed = tagName.trim()
            if (trimmed.isEmpty()) return null
            val corePart = trimmed.substringBefore('-')
            val fromCore = Regex("\\d+").findAll(corePart).lastOrNull()?.value?.toIntOrNull()
            if (fromCore != null) return fromCore
            return Regex("\\d+").findAll(trimmed).lastOrNull()?.value?.toIntOrNull()
        }

        internal fun normalizeVersionLabel(tagName: String): String {
            val clean = tagName.trim()
            if (clean.isEmpty()) return ""
            return if (clean.startsWith("v", ignoreCase = true)) {
                "v${clean.substring(1)}"
            } else {
                "v$clean"
            }
        }

        internal fun isTrustedGithubDownloadUrl(rawUrl: String): Boolean {
            val clean = rawUrl.trim()
            if (clean.isEmpty()) return false
            val uri = runCatching { URI(clean) }.getOrNull() ?: return false
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase().orEmpty()
            return host == "github.com" ||
                host.endsWith(".github.com") ||
                host == "githubusercontent.com" ||
                host.endsWith(".githubusercontent.com")
        }

        /**
         * Pure JVM parser for GitHub `/releases/latest` JSON payload.
         */
        internal fun parseLatestReleaseJson(
            jsonBody: String,
            currentVersionCode: Int
        ): UpdateCheckResult {
            val root = runCatching { jsonParser.parseToJsonElement(jsonBody) as? JsonObject }
                .getOrNull()
                ?: return UpdateCheckResult.Error("Invalid GitHub release JSON")

            val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val releaseNotes = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val remoteCode = extractVersionCodeFromTag(tagName)

            val assets = root["assets"] as? JsonArray
            var preferredApkUrl: String? = null
            var fallbackApkUrl: String? = null

            assets?.forEach { element ->
                val assetObj = element as? JsonObject ?: return@forEach
                val assetName = assetObj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val downloadUrl = assetObj["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (!isTrustedGithubDownloadUrl(downloadUrl)) return@forEach

                if (assetName.equals(TARGET_APK_NAME, ignoreCase = true)) {
                    preferredApkUrl = downloadUrl
                } else if (fallbackApkUrl == null && assetName.endsWith(".apk", ignoreCase = true)) {
                    fallbackApkUrl = downloadUrl
                }
            }

            val apkDownloadUrl = preferredApkUrl ?: fallbackApkUrl

            if (remoteCode != null && remoteCode > currentVersionCode && !apkDownloadUrl.isNullOrBlank()) {
                return UpdateCheckResult.UpdateAvailable(
                    UpdateInfo(
                        versionName = normalizeVersionLabel(tagName),
                        versionCode = remoteCode,
                        downloadUrl = apkDownloadUrl,
                        releaseNotes = releaseNotes
                    )
                )
            }

            return UpdateCheckResult.UpToDate(
                latestTag = tagName.ifBlank { null },
                remoteCode = remoteCode
            )
        }
    }
}
