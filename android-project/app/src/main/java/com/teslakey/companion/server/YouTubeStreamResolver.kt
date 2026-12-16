package com.teslakey.companion.server

import com.teslakey.companion.data.SecurePrefsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

enum class InnertubeClient(
    val clientName: String,
    val clientVersion: String,
    val clientHeaderId: String,
    val userAgent: String
) {
    IOS(
        clientName = "IOS",
        clientVersion = "19.29.1",
        clientHeaderId = "5",
        userAgent = "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)"
    ),
    ANDROID(
        clientName = "ANDROID",
        clientVersion = "19.29.37",
        clientHeaderId = "3",
        userAgent = "com.google.android.youtube/19.29.37 (Linux; U; Android 14; en_US) gzip"
    )
}

/**
 * Lightweight background listener/resolver that watches
 * `/teslamedia/{userKey}/ytResolveRequest.json` and resolves direct YouTube HLS / MP4
 * streams directly from the Android phone's clean mobile/residential IP via YouTube Innertube,
 * writing the resolved stream URL to `/teslamedia/{userKey}/ytResolveResult.json` and
 * deleting the handled request node.
 */
class YouTubeStreamResolver(
    private val prefsRepository: SecurePrefsRepository,
    private val serverClient: TeslaMediaServerClient,
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private var pollJob: Job? = null
    private val handledRequestKeys = LinkedHashSet<String>()

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                try {
                    pollOnce()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Never terminate the background resolver loop on transient network errors
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun pollOnce() {
        val cfg = prefsRepository.loadBridgeConfig()
        val userKey = cfg.userKey.trim()
        if (userKey.isEmpty()) return

        val request = serverClient.fetchYtResolveRequest(userKey) ?: return
        val nowMs = System.currentTimeMillis()

        // Clean up expired (>30s) or malformed requests so they never accumulate or loop
        if (!isValidVideoId(request.videoId) || !isFreshRequest(request.requestedAt, nowMs)) {
            serverClient.deleteYtResolveRequest(userKey)
            return
        }

        val dedupKey = "${request.videoId}:${request.requestedAt}"
        if (handledRequestKeys.contains(dedupKey)) {
            serverClient.deleteYtResolveRequest(userKey)
            return
        }

        markHandled(dedupKey)

        val streamUrl = resolveStreamUrl(request.videoId)
        if (!streamUrl.isNullOrBlank()) {
            serverClient.writeYtResolveResult(
                userKey = userKey,
                result = YtResolveResult(
                    videoId = request.videoId,
                    streamUrl = streamUrl,
                    resolvedAt = System.currentTimeMillis()
                )
            )
        }

        // Always remove the processed request node so it will not be re-triggered
        serverClient.deleteYtResolveRequest(userKey)
    }

    private fun markHandled(dedupKey: String) {
        handledRequestKeys += dedupKey
        if (handledRequestKeys.size > MAX_HANDLED_CACHE_SIZE) {
            val iterator = handledRequestKeys.iterator()
            if (iterator.hasNext()) {
                iterator.next()
                iterator.remove()
            }
        }
    }

    private suspend fun resolveStreamUrl(videoId: String): String? = withContext(Dispatchers.IO) {
        val clients = listOf(InnertubeClient.IOS, InnertubeClient.ANDROID)
        for (client in clients) {
            val resolved = requestInnertubeStream(videoId, client)
            if (!resolved.isNullOrBlank()) {
                return@withContext resolved
            }
        }
        null
    }

    private fun requestInnertubeStream(videoId: String, client: InnertubeClient): String? {
        val payloadJson = buildInnertubePayload(videoId, client)
        val httpRequest = Request.Builder()
            .url(INNERTUBE_PLAYER_URL)
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", client.userAgent)
            .header("X-YouTube-Client-Name", client.clientHeaderId)
            .header("X-YouTube-Client-Version", client.clientVersion)
            .header("Origin", "https://www.youtube.com")
            .build()

        return try {
            httpClient.newCall(httpRequest).execute().use { response ->
                if (!response.isSuccessful) return null
                val rawBody = response.body?.string().orEmpty()
                extractPlayableStreamUrl(rawBody)
            }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        const val INNERTUBE_PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        const val REQUEST_MAX_AGE_MS = 30_000L
        private const val MAX_FUTURE_CLOCK_SKEW_MS = 30_000L
        private const val POLL_INTERVAL_MS = 1_500L
        private const val MAX_HANDLED_CACHE_SIZE = 64

        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
        private val parserJson = Json { ignoreUnknownKeys = true }

        fun isValidVideoId(videoId: String): Boolean {
            return VIDEO_ID_REGEX.matches(videoId.trim())
        }

        fun isFreshRequest(
            requestedAt: Long,
            nowMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = REQUEST_MAX_AGE_MS
        ): Boolean {
            if (requestedAt <= 0L) return false
            val ageMs = nowMs - requestedAt
            return ageMs in -MAX_FUTURE_CLOCK_SKEW_MS..maxAgeMs
        }

        fun buildInnertubePayload(
            videoId: String,
            client: InnertubeClient = InnertubeClient.IOS
        ): String {
            val root = buildJsonObject {
                put("videoId", videoId.trim())
                put("contentCheckOk", true)
                put("racyCheckOk", true)
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", client.clientName)
                        put("clientVersion", client.clientVersion)
                        put("hl", "en")
                        put("gl", "US")
                        put("utcOffsetMinutes", 0)
                        when (client) {
                            InnertubeClient.IOS -> {
                                put("deviceMake", "Apple")
                                put("deviceModel", "iPhone16,2")
                                put("osName", "iPhone")
                                put("osVersion", "17.5.1.21F90")
                            }
                            InnertubeClient.ANDROID -> {
                                put("androidSdkVersion", 34)
                                put("osName", "Android")
                                put("osVersion", "14")
                            }
                        }
                    }
                }
            }
            return root.toString()
        }

        /**
         * Extracts a direct HTTPS playable stream URL from an Innertube `/youtubei/v1/player`
         * JSON response:
         * 1. `streamingData.hlsManifestUrl` (preferred for IOS / adaptive HLS playback)
         * 2. `streamingData.formats` entry with `itag == 18` (muxed video/mp4 + audio)
         * 3. Any other muxed `streamingData.formats` entry with `video/mp4` and direct `url`
         */
        fun extractPlayableStreamUrl(playerJson: String?): String? {
            if (playerJson.isNullOrBlank()) return null
            val root = runCatching { parserJson.parseToJsonElement(playerJson).jsonObject }.getOrNull()
                ?: return null

            val streamingData = root["streamingData"]?.let {
                runCatching { it.jsonObject }.getOrNull()
            } ?: return null

            val hlsManifestUrl = streamingData.stringOrNull("hlsManifestUrl")
            if (isSafeHttpsUrl(hlsManifestUrl)) {
                return hlsManifestUrl
            }

            val formats: JsonArray = streamingData["formats"]?.let {
                runCatching { it.jsonArray }.getOrNull()
            } ?: return null

            var fallbackMp4Url: String? = null
            for (element in formats) {
                val formatObj = runCatching { element.jsonObject }.getOrNull() ?: continue
                val url = formatObj.stringOrNull("url")
                if (!isSafeHttpsUrl(url)) continue

                val itag = formatObj["itag"]?.jsonPrimitive?.intOrNull
                if (itag == 18) {
                    return url
                }

                if (fallbackMp4Url == null) {
                    val mimeType = formatObj.stringOrNull("mimeType").orEmpty()
                    if (mimeType.contains("video/mp4", ignoreCase = true)) {
                        fallbackMp4Url = url
                    }
                }
            }
            return fallbackMp4Url
        }

        private fun JsonObject.stringOrNull(key: String): String? {
            val primitive = this[key] as? JsonPrimitive ?: return null
            if (!primitive.isString) return null
            return primitive.content.trim().takeIf { it.isNotEmpty() }
        }

        private fun isSafeHttpsUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            return url.startsWith("https://", ignoreCase = true) && !url.any { it.isWhitespace() }
        }
    }
}
