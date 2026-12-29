package com.teslakey.companion.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import javax.net.ssl.SSLException

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val downloadUrl: String,
    val releaseNotes: String
)

data class ReleaseHistoryItem(
    val tagName: String,
    val versionLabel: String,
    val publishedDate: String,
    val notes: String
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
 * - Primary check: `https://api.github.com/repos/sarkmmg/velorisApk/releases/latest` with
 *   explicit GitHub API headers (`User-Agent: S3XY-Drive-Android`, `Accept`, `X-GitHub-Api-Version`).
 * - Rate-limit-free fallback: if `api.github.com` returns 403/429 or any error, checks
 *   `https://github.com/sarkmmg/velorisApk/releases/latest` with `instanceFollowRedirects = false`
 *   and parses the `Location` header (`/releases/tag/v1.0.21`).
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
        val primaryResult = checkViaGithubApi(currentVersionCode)
        if (primaryResult !is UpdateCheckResult.Error) {
            return@withContext primaryResult
        }

        val fallbackResult = checkViaHtmlRedirectFallback(currentVersionCode)
        if (fallbackResult !is UpdateCheckResult.Error) {
            return@withContext fallbackResult
        }

        // Prefer primary diagnostic reason (e.g. HTTP 403 / timeout) if informative, else fallback reason
        val reason = primaryResult.message.ifBlank { fallbackResult.message }.ifBlank { "network error" }
        UpdateCheckResult.Error(reason)
    }

    private fun checkViaGithubApi(currentVersionCode: Int): UpdateCheckResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = API_TIMEOUT_MS
                readTimeout = API_TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION)
            }

            val statusCode = conn.responseCode
            if (statusCode !in 200..299) {
                return UpdateCheckResult.Error("HTTP $statusCode")
            }

            val bodyText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (bodyText.isBlank()) {
                return UpdateCheckResult.Error("empty response")
            }
            parseLatestReleaseJson(bodyText, currentVersionCode)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            UpdateCheckResult.Error(formatShortNetworkError(e))
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Rate-limit-free fallback: queries GitHub's HTML `/releases/latest` endpoint with
     * `instanceFollowRedirects = false` and reads the `Location` header
     * (e.g. `https://github.com/sarkmmg/velorisApk/releases/tag/v1.0.21`).
     */
    private fun checkViaHtmlRedirectFallback(currentVersionCode: Int): UpdateCheckResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(HTML_LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = API_TIMEOUT_MS
                readTimeout = API_TIMEOUT_MS
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }

            val statusCode = conn.responseCode
            val locationHeader = conn.getHeaderField("Location")
                ?: conn.getHeaderField("location")
                ?: conn.url?.toString()

            if (statusCode in 300..399 || statusCode in 200..299) {
                val parsed = parseRedirectLocation(locationHeader, currentVersionCode)
                if (parsed != null) {
                    return parsed
                }
                return UpdateCheckResult.Error("HTTP $statusCode")
            }

            UpdateCheckResult.Error("HTTP $statusCode")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            UpdateCheckResult.Error(formatShortNetworkError(e))
        } finally {
            conn?.disconnect()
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
                .header("User-Agent", USER_AGENT)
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
                if (totalBytes > 0L && downloadedBytes != totalBytes) {
                    tempFile.delete()
                    return@withContext Result.failure(
                        IllegalStateException("Incomplete APK download ($downloadedBytes / $totalBytes bytes)")
                    )
                }
            }

            if (!hasValidZipMagic(tempFile) || !hasValidApkZipStructure(tempFile)) {
                tempFile.delete()
                return@withContext Result.failure(IllegalStateException("Downloaded file is not a valid APK archive"))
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
     * Validates APK ZIP integrity, package ID, version downgrade, and signing-certificate match
     * against the currently installed S3XY Drive build. Returns `null` if valid or a clear error.
     */
    private fun validateDownloadedApk(context: Context, apkFile: File): String? {
        if (!apkFile.exists() || apkFile.length() < 1024L) {
            apkFile.delete()
            return "APK ფაილი არ მოიძებნა ან არასრულია."
        }
        if (!hasValidZipMagic(apkFile) || !hasValidApkZipStructure(apkFile)) {
            apkFile.delete()
            return "ჩამოტვირთული ფაილი დაზიანებულია ან არასრულია (არასწორი APK არქივი)."
        }

        val pm = context.packageManager
        val archiveInfo = readArchivePackageInfo(pm, apkFile)
        if (archiveInfo == null) {
            apkFile.delete()
            return "APK ფაილის წაკითხვა ვერ მოხერხდა (დაზიანებული ან არასრული გადმოწერა)."
        }

        if (archiveInfo.packageName != context.packageName) {
            return "პაკეტის სახელი არ ემთხვევა (${archiveInfo.packageName})."
        }

        val installedInfo = readInstalledPackageInfo(pm, context.packageName)
        if (installedInfo != null) {
            val archiveVersionCode = extractLongVersionCode(archiveInfo)
            val installedVersionCode = extractLongVersionCode(installedInfo)
            if (archiveVersionCode < installedVersionCode) {
                return "ჩამოტვირთული ვერსია ($archiveVersionCode) უფრო ძველია ვიდრე დაყენებული ($installedVersionCode)."
            }

            val archiveSigners = extractSignerSha256Set(archiveInfo)
            val installedSigners = extractSignerSha256Set(installedInfo)
            if (archiveSigners.isEmpty() || installedSigners.isEmpty() || archiveSigners.intersect(installedSigners).isEmpty()) {
                return "APK სხვა ხელმოწერითაა აწყობილი (Signature mismatch) — განახლებისთვის ჯერ წაშალეთ ძველი აპი და დააყენეთ ახალი APK, ხოლო მომავალი განახლებებისთვის GitHub Secrets-ში დაამატეთ მუდმივი KEYSTORE_BASE64."
            }
        }
        return null
    }

    /**
     * Validates the downloaded APK, verifies `canRequestPackageInstalls()`, and installs via
     * Android's native [PackageInstaller.Session] (with `FileProvider` `ACTION_VIEW` fallback).
     */
    suspend fun installApk(context: Context, apkFile: File): InstallLaunchResult {
        val validationError = withContext(Dispatchers.IO) {
            validateDownloadedApk(context, apkFile)
        }
        if (validationError != null) {
            return InstallLaunchResult.Failed(validationError)
        }

        if (!canRequestPackageInstalls(context)) {
            return withContext(Dispatchers.Main) {
                try {
                    openUnknownAppSourcesSettings(context)
                    InstallLaunchResult.PermissionRequired
                } catch (e: Exception) {
                    InstallLaunchResult.Failed(e.message ?: "Unable to open install permission settings")
                }
            }
        }

        // Primary path: native PackageInstaller.Session (most reliable on Android 12–15 / Samsung One UI)
        val sessionError = withContext(Dispatchers.IO) {
            runCatching {
                installViaPackageInstallerSession(context, apkFile)
            }.exceptionOrNull()
        }
        if (sessionError == null) {
            return InstallLaunchResult.InstallerLaunched
        }

        // Fallback path: FileProvider ACTION_VIEW
        return withContext(Dispatchers.Main) {
            try {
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
                InstallLaunchResult.Failed(
                    e.message ?: sessionError.message ?: "Unable to launch Android installer"
                )
            }
        }
    }

    suspend fun fetchReleaseHistory(limit: Int = 10): List<ReleaseHistoryItem> = withContext(Dispatchers.IO) {
        val count = limit.coerceIn(1, 20)
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("https://api.github.com/repos/$REPO_SLUG/releases?per_page=$count").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = API_TIMEOUT_MS
                readTimeout = API_TIMEOUT_MS
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", GITHUB_API_VERSION)
            }
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val bodyText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = runCatching { jsonParser.parseToJsonElement(bodyText) as? JsonArray }.getOrNull()
                ?: return@withContext emptyList()
            arr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (tag.isBlank()) return@mapNotNull null
                val published = obj["published_at"]?.jsonPrimitive?.contentOrNull?.take(10).orEmpty()
                val rawBody = obj["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val cleaned = rawBody.lines()
                    .map { it.trimEnd() }
                    .filterNot { it.startsWith("## ") }
                    .joinToString("\n")
                    .trim()
                    .ifBlank { rawBody }
                ReleaseHistoryItem(
                    tagName = tag,
                    versionLabel = normalizeVersionLabel(tag),
                    publishedDate = published,
                    notes = cleaned
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun installViaPackageInstallerSession(context: Context, apkFile: File) {
        val packageInstaller = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apkFile.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

        val sessionId = packageInstaller.createSession(params)
        var session: PackageInstaller.Session? = null
        try {
            session = packageInstaller.openSession(sessionId)
            session.openWrite(TARGET_APK_NAME, 0, apkFile.length()).use { out ->
                FileInputStream(apkFile).use { input ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                    out.flush()
                    session.fsync(out)
                }
            }

            val callbackIntent = Intent(context, UpdateInstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                sessionId,
                callbackIntent,
                flags
            )
            session.commit(pendingIntent.intentSender)
        } catch (t: Throwable) {
            runCatching { session?.abandon() }
            throw t
        } finally {
            runCatching { session?.close() }
        }
    }

    private fun hasValidZipMagic(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            val header = ByteArray(4)
            FileInputStream(file).use { input ->
                val count = input.read(header)
                count == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        }.getOrDefault(false)
    }

    /**
     * Verifies the APK ZIP End-of-Central-Directory and essential Android entries (`AndroidManifest.xml`,
     * `classes.dex`) so truncated or corrupted downloads never reach Android PackageInstaller.
     */
    private fun hasValidApkZipStructure(file: File): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        return runCatching {
            ZipFile(file).use { zip ->
                val manifest = zip.getEntry("AndroidManifest.xml")
                val dex = zip.getEntry("classes.dex")
                manifest != null && manifest.size > 0L && dex != null && dex.size > 0L
            }
        }.getOrDefault(false)
    }

    private fun readArchivePackageInfo(pm: PackageManager, apkFile: File): PackageInfo? = runCatching {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                pm.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            else -> {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
            }
        }
    }.getOrNull()

    private fun readInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo? = runCatching {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            else -> {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            }
        }
    }.getOrNull()

    private fun extractLongVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun extractSignerSha256Set(info: PackageInfo): Set<String> {
        val rawSignatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo != null) {
                if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
            } else {
                null
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()

        val digest = MessageDigest.getInstance("SHA-256")
        return rawSignatures.mapNotNull { sig ->
            runCatching {
                digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }

    companion object {
        const val REPO_SLUG = "sarkmmg/velorisApk"
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO_SLUG/releases/latest"
        const val HTML_LATEST_RELEASE_URL = "https://github.com/$REPO_SLUG/releases/latest"
        const val TARGET_APK_NAME = "S3XY-Drive.apk"
        const val USER_AGENT = "S3XY-Drive-Android"
        const val GITHUB_API_VERSION = "2022-11-28"

        private const val API_TIMEOUT_MS = 15_000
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
            .addNetworkInterceptor { chain ->
                val url = chain.request().url.toString()
                if (!isTrustedGithubDownloadUrl(url)) {
                    throw IOException("Blocked redirect to untrusted host: ${chain.request().url.host}")
                }
                chain.proceed(chain.request())
            }
            .build()

        internal fun buildDirectApkDownloadUrl(tag: String): String {
            val encodedTag = java.net.URLEncoder.encode(tag.trim(), "UTF-8").replace("+", "%20")
            return "https://github.com/$REPO_SLUG/releases/download/$encodedTag/$TARGET_APK_NAME"
        }

        internal fun formatShortNetworkError(error: Throwable): String {
            return when (error) {
                is SocketTimeoutException -> "timeout"
                is UnknownHostException -> "DNS / offline"
                is ConnectException -> "connection refused"
                is SSLException -> "SSL error"
                is IOException -> {
                    val msg = error.message?.trim().orEmpty()
                    when {
                        msg.contains("timeout", ignoreCase = true) -> "timeout"
                        msg.isNotEmpty() -> msg.take(48)
                        else -> "I/O error"
                    }
                }
                else -> error.message?.trim()?.take(48)?.ifEmpty { error.javaClass.simpleName } ?: "network error"
            }
        }

        /**
         * Extracts release tag (e.g. `"v1.0.21"`) from a GitHub redirect `Location` header
         * such as `https://github.com/sarkmmg/velorisApk/releases/tag/v1.0.21`.
         */
        internal fun extractTagFromRedirectLocation(location: String?): String? {
            val raw = location?.trim().orEmpty()
            if (raw.isEmpty()) return null
            val marker = "/releases/tag/"
            val idx = raw.indexOf(marker, ignoreCase = true)
            if (idx < 0) return null
            val after = raw.substring(idx + marker.length)
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore('/')
                .trim()
            if (after.isEmpty()) return null
            return runCatching { URLDecoder.decode(after, "UTF-8") }.getOrDefault(after).trim().ifEmpty { null }
        }

        /**
         * Pure JVM parser for GitHub HTML `/releases/latest` redirect `Location` header.
         */
        internal fun parseRedirectLocation(
            location: String?,
            currentVersionCode: Int
        ): UpdateCheckResult? {
            val tag = extractTagFromRedirectLocation(location) ?: return null
            val remoteCode = extractVersionCodeFromTag(tag) ?: return null
            if (remoteCode > currentVersionCode) {
                val downloadUrl = buildDirectApkDownloadUrl(tag)
                if (isTrustedGithubDownloadUrl(downloadUrl)) {
                    return UpdateCheckResult.UpdateAvailable(
                        UpdateInfo(
                            versionName = normalizeVersionLabel(tag),
                            versionCode = remoteCode,
                            downloadUrl = downloadUrl,
                            releaseNotes = ""
                        )
                    )
                }
            }
            return UpdateCheckResult.UpToDate(
                latestTag = tag,
                remoteCode = remoteCode
            )
        }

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
                ?: return UpdateCheckResult.Error("invalid JSON")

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

            val apkDownloadUrl = preferredApkUrl
                ?: fallbackApkUrl
                ?: tagName.takeIf { it.isNotBlank() }?.let { buildDirectApkDownloadUrl(it) }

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
