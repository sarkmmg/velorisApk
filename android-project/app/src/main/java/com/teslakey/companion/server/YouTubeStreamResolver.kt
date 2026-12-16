package com.teslakey.companion.server

import com.teslakey.companion.data.SecurePrefsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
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
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

enum class InnertubeClient(
    val clientName: String,
    val clientVersion: String,
    val clientHeaderId: String,
    val userAgent: String
) {
    ANDROID_VR(
        clientName = "ANDROID_VR",
        clientVersion = "1.56.21",
        clientHeaderId = "28",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.56.21 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    ),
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

data class ResolvedInnertubeStream(
    val url: String,
    val userAgent: String,
    val client: InnertubeClient
)

/**
 * Lightweight background listener/relay that watches
 * `/teslamedia/{userKey}/ytResolveRequest.json` and relays direct YouTube `itag = 18` MP4
 * bytes from the phone's own IP (via YouTube Innertube IOS/ANDROID + HttpURLConnection)
 * directly to the requested `pushUrl` using chunked HTTP POST streaming.
 *
 * Keeps at most one active stream relay at a time: any new request cancels the previous stream
 * and closes its sockets immediately before starting the new relay.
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
    private var activeStreamJob: Job? = null
    private val activeSourceConn = AtomicReference<HttpURLConnection?>(null)
    private val activePushConn = AtomicReference<HttpURLConnection?>(null)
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
                    // Never terminate the background listener loop on transient network errors
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        cancelActiveStream()
    }

    private fun cancelActiveStream() {
        activeStreamJob?.cancel()
        activeStreamJob = null
        val src = activeSourceConn.getAndSet(null)
        val dst = activePushConn.getAndSet(null)
        if (src != null || dst != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { src?.disconnect() }
                runCatching { dst?.disconnect() }
            }
        }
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

        val dedupKey = "${request.videoId}:${request.sessionId}:${request.requestedAt}"
        if (handledRequestKeys.contains(dedupKey)) {
            serverClient.deleteYtResolveRequest(userKey)
            return
        }

        markHandled(dedupKey)
        // Immediately delete the handled request and publish "resolving" so Tesla shows live progress
        serverClient.deleteYtResolveRequest(userKey)
        serverClient.writeYtResolveResult(
            userKey = userKey,
            result = YtResolveResult(
                videoId = request.videoId,
                status = "resolving",
                resolvedAt = System.currentTimeMillis(),
                sessionId = request.sessionId.takeIf { it.isNotBlank() }
            )
        )

        if (request.pushUrl.isNotBlank()) {
            if (!isValidPushUrl(request.pushUrl)) {
                writeStreamNotFoundError(userKey, request)
                return
            }
            startRelayStream(userKey, request)
        } else {
            // Legacy fallback when no pushUrl is supplied: resolve direct URL and write to RTDB
            val resolved = resolvePlayableStream(request.videoId)
            if (resolved != null) {
                serverClient.writeYtResolveResult(
                    userKey = userKey,
                    result = YtResolveResult(
                        videoId = request.videoId,
                        status = "resolved",
                        resolvedAt = System.currentTimeMillis(),
                        streamUrl = resolved.url,
                        sessionId = request.sessionId.takeIf { it.isNotBlank() }
                    )
                )
            } else {
                writeStreamNotFoundError(userKey, request)
            }
        }
    }

    private suspend fun writeStreamNotFoundError(userKey: String, request: YtResolveRequest) {
        serverClient.writeYtResolveResult(
            userKey = userKey,
            result = YtResolveResult(
                videoId = request.videoId,
                status = null,
                error = STREAM_NOT_FOUND_ERROR,
                resolvedAt = System.currentTimeMillis(),
                sessionId = request.sessionId.takeIf { it.isNotBlank() }
            )
        )
    }

    private fun startRelayStream(userKey: String, request: YtResolveRequest) {
        // Enforce maximum of 1 active stream: cancel previous relay before launching the new one
        cancelActiveStream()
        activeStreamJob = scope.launch(Dispatchers.IO) {
            try {
                relayMp4ToPushUrl(userKey, request)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Cleanly terminate this stream attempt without disturbing the poller
            }
        }
    }

    private suspend fun relayMp4ToPushUrl(userKey: String, request: YtResolveRequest) {
        // Resolve itag=18 (video/mp4 + audio) or hlsManifestUrl from phone's clean IP:
        // 1. ANDROID_VR (no poToken required), 2. IOS, 3. ANDROID
        var openedSource: HttpURLConnection? = null
        var fallbackHlsUrl: String? = null

        for (client in INNERTUBE_CLIENT_ORDER) {
            if (!currentCoroutineContext().isActive) return
            val rawBody = fetchInnertubePlayerJson(request.videoId, client) ?: continue
            if (fallbackHlsUrl == null) {
                fallbackHlsUrl = extractHlsManifestUrl(rawBody)
            }
            val mp4Url = extractMp4StreamUrl(rawBody) ?: continue
            val conn = openSourceConnection(mp4Url, client.userAgent)
            if (conn != null) {
                openedSource = conn
                break
            }
        }

        val sourceConn = openedSource
        if (sourceConn == null) {
            if (!fallbackHlsUrl.isNullOrBlank()) {
                serverClient.writeYtResolveResult(
                    userKey = userKey,
                    result = YtResolveResult(
                        videoId = request.videoId,
                        status = "resolved",
                        resolvedAt = System.currentTimeMillis(),
                        streamUrl = fallbackHlsUrl,
                        sessionId = request.sessionId.takeIf { it.isNotBlank() }
                    )
                )
            } else {
                writeStreamNotFoundError(userKey, request)
            }
            return
        }

        var pushConn: HttpURLConnection? = null
        var announcedStreaming = false
        activeSourceConn.set(sourceConn)

        try {
            if (!currentCoroutineContext().isActive) return

            val targetConn = (URL(request.pushUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                doInput = true
                useCaches = false
                connectTimeout = PUSH_CONNECT_TIMEOUT_MS
                readTimeout = PUSH_READ_TIMEOUT_MS
                setChunkedStreamingMode(STREAM_CHUNK_SIZE)
                setRequestProperty("Content-Type", "application/octet-stream")
                setRequestProperty("Accept", "*/*")
            }
            pushConn = targetConn
            activePushConn.set(targetConn)

            sourceConn.inputStream.use { input ->
                targetConn.outputStream.use { output ->
                    val buffer = ByteArray(STREAM_CHUNK_SIZE)
                    var bytesSinceFlush = 0

                    while (currentCoroutineContext().isActive) {
                        val bytesRead = input.read(buffer)
                        if (bytesRead == -1) break
                        if (bytesRead <= 0) continue

                        output.write(buffer, 0, bytesRead)
                        bytesSinceFlush += bytesRead

                        if (!announcedStreaming) {
                            output.flush()
                            bytesSinceFlush = 0
                            announcedStreaming = true
                            // Notify RTDB immediately once the POST stream is open & sending MP4 bytes
                            scope.launch(Dispatchers.IO) {
                                serverClient.writeYtResolveResult(
                                    userKey = userKey,
                                    result = YtResolveResult(
                                        videoId = request.videoId,
                                        status = "streaming",
                                        resolvedAt = System.currentTimeMillis(),
                                        sessionId = request.sessionId.takeIf { it.isNotBlank() }
                                    )
                                )
                            }
                        } else if (bytesSinceFlush >= STREAM_FLUSH_THRESHOLD_BYTES) {
                            output.flush()
                            bytesSinceFlush = 0
                        }
                    }

                    if (currentCoroutineContext().isActive) {
                        runCatching { output.flush() }
                    }
                }
            }

            // Finalize HTTP response cleanly when EOF is reached naturally
            if (currentCoroutineContext().isActive) {
                runCatching { targetConn.responseCode }
            }
            if (!announcedStreaming && currentCoroutineContext().isActive) {
                writeStreamNotFoundError(userKey, request)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IOException) {
            // Expected when pushUrl closes (car stopped watching) or source disconnects on cancel;
            // if we never pushed a single byte, report failure so Tesla doesn't hang on "resolving"
            if (!announcedStreaming && currentCoroutineContext().isActive) {
                writeStreamNotFoundError(userKey, request)
            }
        } finally {
            activeSourceConn.compareAndSet(sourceConn, null)
            runCatching { sourceConn.disconnect() }
            if (pushConn != null) {
                activePushConn.compareAndSet(pushConn, null)
                runCatching { pushConn.disconnect() }
            }
        }
    }

    private fun openSourceConnection(mp4Url: String, userAgent: String): HttpURLConnection? {
        return try {
            val conn = (URL(mp4Url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = SOURCE_CONNECT_TIMEOUT_MS
                readTimeout = SOURCE_READ_TIMEOUT_MS
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "*/*")
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = conn.responseCode
            if (code in 200..299) {
                conn
            } else {
                conn.disconnect()
                null
            }
        } catch (_: IOException) {
            null
        }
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

    private suspend fun resolvePlayableStream(videoId: String): ResolvedInnertubeStream? =
        withContext(Dispatchers.IO) {
            for (client in INNERTUBE_CLIENT_ORDER) {
                val rawBody = fetchInnertubePlayerJson(videoId, client) ?: continue
                val url = extractPlayableStreamUrl(rawBody)
                if (!url.isNullOrBlank()) {
                    return@withContext ResolvedInnertubeStream(url, client.userAgent, client)
                }
            }
            null
        }

    private fun fetchInnertubePlayerJson(videoId: String, client: InnertubeClient): String? {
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
                response.body?.string()
            }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        const val INNERTUBE_PLAYER_URL = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"
        const val REQUEST_MAX_AGE_MS = 30_000L
        const val STREAM_CHUNK_SIZE = 8192
        const val STREAM_NOT_FOUND_ERROR = "YouTube stream not found"
        val INNERTUBE_CLIENT_ORDER: List<InnertubeClient> = listOf(
            InnertubeClient.ANDROID_VR,
            InnertubeClient.IOS,
            InnertubeClient.ANDROID
        )
        private const val STREAM_FLUSH_THRESHOLD_BYTES = 32_768
        private const val SOURCE_CONNECT_TIMEOUT_MS = 15_000
        private const val SOURCE_READ_TIMEOUT_MS = 25_000
        private const val PUSH_CONNECT_TIMEOUT_MS = 15_000
        private const val PUSH_READ_TIMEOUT_MS = 30_000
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

        fun isValidPushUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            val trimmed = url.trim()
            if (!trimmed.startsWith("https://", ignoreCase = true)) return false
            if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) return false
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
            val host = uri.host?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return false
            if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host == "0.0.0.0") {
                return false
            }
            return true
        }

        fun buildInnertubePayload(
            videoId: String,
            client: InnertubeClient = InnertubeClient.ANDROID_VR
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
                            InnertubeClient.ANDROID_VR -> {
                                put("deviceMake", "Oculus")
                                put("deviceModel", "Quest 3")
                                put("osName", "Android")
                                put("osVersion", "12L")
                                put("androidSdkVersion", 32)
                            }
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

        fun extractHlsManifestUrl(playerJson: String?): String? {
            if (playerJson.isNullOrBlank()) return null
            val root = runCatching { parserJson.parseToJsonElement(playerJson).jsonObject }.getOrNull()
                ?: return null
            val streamingData = root["streamingData"]?.let {
                runCatching { it.jsonObject }.getOrNull()
            } ?: return null
            val hlsManifestUrl = streamingData.stringOrNull("hlsManifestUrl")
            return if (isSafeHttpsUrl(hlsManifestUrl)) hlsManifestUrl else null
        }

        /**
         * Extracts a direct HTTPS muxed MP4 stream URL (`itag == 18` preferred, falling back
         * to any muxed `video/mp4` entry in `streamingData.formats`). Never returns HLS `.m3u8`
         * playlists so byte-relaying to `pushUrl` always transmits raw MP4 video+audio bytes.
         */
        fun extractMp4StreamUrl(playerJson: String?): String? {
            if (playerJson.isNullOrBlank()) return null
            val root = runCatching { parserJson.parseToJsonElement(playerJson).jsonObject }.getOrNull()
                ?: return null

            val streamingData = root["streamingData"]?.let {
                runCatching { it.jsonObject }.getOrNull()
            } ?: return null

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

        /**
         * Extracts a direct HTTPS playable stream URL for non-relay fallback:
         * 1. `streamingData.hlsManifestUrl`
         * 2. `streamingData.formats` entry with `itag == 18` (or fallback muxed `video/mp4`)
         */
        fun extractPlayableStreamUrl(playerJson: String?): String? {
            val hls = extractHlsManifestUrl(playerJson)
            if (!hls.isNullOrBlank()) return hls
            return extractMp4StreamUrl(playerJson)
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
