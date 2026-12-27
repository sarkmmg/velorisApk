package com.teslakey.companion.mirror

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

data class MirrorDimensions(
    val width: Int,
    val height: Int
)

data class MirrorCommand(
    val type: String,
    val x: Float = 0f,
    val y: Float = 0f,
    val x1: Float = 0f,
    val y1: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val durationMs: Long = DEFAULT_SWIPE_DURATION_MS,
    val pkg: String = "",
    val ts: Long = 0L,
    val targetDeviceId: String = ""
) {
    companion object {
        const val DEFAULT_SWIPE_DURATION_MS = 250L
    }
}

/**
 * Pure, framework-independent protocol helpers for S3XY Mirror:
 * - Portrait/landscape aspect-preserving dimension scaling (~540px short side)
 * - Firebase RTDB `/teslamedia/{userKey}/mirrorState` encoding
 * - Firebase RTDB `/teslamedia/{userKey}/mirrorCommand` parsing & 10s freshness validation
 * - Stream server frame & stop URL construction
 */
object MirrorProtocol {
    const val DEFAULT_TARGET_SHORT_SIDE = 540
    const val MAX_LONG_SIDE = 1440
    const val MIN_SWIPE_DURATION_MS = 80L
    const val MAX_SWIPE_DURATION_MS = 700L
    const val COMMAND_MAX_AGE_MS = 10_000L
    const val DEFAULT_JPEG_QUALITY = 65
    const val MIN_FRAME_INTERVAL_MS = 70L // ~14 FPS
    const val HEARTBEAT_INTERVAL_MS = 10_000L

    private val parserJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val packageNameRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")

    /**
     * Scales real screen dimensions while preserving portrait or landscape aspect ratio so the
     * shorter side is at most [targetShortSide] (default 540px, e.g. 540x1170 portrait or
     * 1170x540 landscape). Ensures even dimensions >= 2 for clean Surface/ImageReader buffers.
     */
    fun computeScaledDimensions(
        screenW: Int,
        screenH: Int,
        targetShortSide: Int = DEFAULT_TARGET_SHORT_SIDE
    ): MirrorDimensions {
        val safeW = screenW.coerceAtLeast(2)
        val safeH = screenH.coerceAtLeast(2)
        val shortSide = min(safeW, safeH)
        val longSide = maxOf(safeW, safeH)

        val shortScale = if (shortSide > targetShortSide) {
            targetShortSide.toDouble() / shortSide.toDouble()
        } else {
            1.0
        }
        val longScale = if (longSide * shortScale > MAX_LONG_SIDE) {
            MAX_LONG_SIDE.toDouble() / longSide.toDouble()
        } else {
            shortScale
        }

        val scaledW = makeEvenAtLeastTwo((safeW * longScale).roundToInt())
        val scaledH = makeEvenAtLeastTwo((safeH * longScale).roundToInt())
        return MirrorDimensions(width = scaledW, height = scaledH)
    }

    private fun makeEvenAtLeastTwo(value: Int): Int {
        val clamped = value.coerceAtLeast(2)
        return if (clamped % 2 == 0) clamped else (clamped - 1).coerceAtLeast(2)
    }

    fun generateSessionToken(): String {
        val bytes = ByteArray(24)
        java.security.SecureRandom().nextBytes(bytes)
        val encoded = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        return encoded.replace(Regex("[^A-Za-z0-9._-]"), "")
    }

    fun encodeMirrorStateJson(
        active: Boolean,
        width: Int? = null,
        height: Int? = null,
        updatedAt: Long = System.currentTimeMillis(),
        deviceId: String? = null,
        token: String? = null
    ): String {
        return buildJsonObject {
            put("active", active)
            val cleanDeviceId = deviceId?.trim().orEmpty()
            if (active && cleanDeviceId.isNotEmpty()) {
                put("deviceId", cleanDeviceId)
            }
            val cleanToken = token?.trim().orEmpty()
            if (active && cleanToken.isNotEmpty()) {
                put("token", cleanToken)
            }
            if (active && width != null && width > 0) {
                put("width", width)
            }
            if (active && height != null && height > 0) {
                put("height", height)
            }
            put("updatedAt", updatedAt)
        }.toString()
    }

    fun parseMirrorCommandJson(rawJson: String?): MirrorCommand? {
        if (rawJson.isNullOrBlank()) return null
        val trimmed = rawJson.trim()
        if (trimmed == "null") return null
        val obj = runCatching { parserJson.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            ?: return null

        val type = obj["type"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.US).orEmpty()
        if (type.isEmpty()) return null

        val ts = obj["ts"]?.jsonPrimitive?.longOrNull
            ?: obj["timestamp"]?.jsonPrimitive?.longOrNull
            ?: obj["createdAt"]?.jsonPrimitive?.longOrNull
            ?: 0L

        val x = (obj["x"]?.jsonPrimitive?.doubleOrNull ?: 0.0).toFloat().coerceIn(0f, 1f)
        val y = (obj["y"]?.jsonPrimitive?.doubleOrNull ?: 0.0).toFloat().coerceIn(0f, 1f)
        val x1 = (obj["x1"]?.jsonPrimitive?.doubleOrNull ?: x.toDouble()).toFloat().coerceIn(0f, 1f)
        val y1 = (obj["y1"]?.jsonPrimitive?.doubleOrNull ?: y.toDouble()).toFloat().coerceIn(0f, 1f)
        val x2 = (obj["x2"]?.jsonPrimitive?.doubleOrNull ?: x.toDouble()).toFloat().coerceIn(0f, 1f)
        val y2 = (obj["y2"]?.jsonPrimitive?.doubleOrNull ?: y.toDouble()).toFloat().coerceIn(0f, 1f)
        val rawDuration = obj["durationMs"]?.jsonPrimitive?.longOrNull
            ?: obj["duration"]?.jsonPrimitive?.longOrNull
            ?: MirrorCommand.DEFAULT_SWIPE_DURATION_MS
        val durationMs = rawDuration.coerceIn(MIN_SWIPE_DURATION_MS, MAX_SWIPE_DURATION_MS)
        val pkg = (obj["pkg"]?.jsonPrimitive?.contentOrNull
            ?: obj["packageName"]?.jsonPrimitive?.contentOrNull
            ?: "").trim()
        val targetDeviceId = obj["targetDeviceId"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        return MirrorCommand(
            type = type,
            x = x,
            y = y,
            x1 = x1,
            y1 = y1,
            x2 = x2,
            y2 = y2,
            durationMs = durationMs,
            pkg = pkg,
            ts = ts,
            targetDeviceId = targetDeviceId
        )
    }

    /**
     * Returns true ONLY IF MediaProjection screen mirroring is actively running on THIS phone
     * AND either [targetDeviceId] is blank or matches [localDeviceId].
     */
    fun shouldExecuteMirrorCommand(
        isMirrorProjectionRunning: Boolean,
        targetDeviceId: String?,
        localDeviceId: String?
    ): Boolean {
        if (!isMirrorProjectionRunning) return false
        val cleanTarget = targetDeviceId?.trim().orEmpty()
        if (cleanTarget.isEmpty()) return true
        val cleanLocal = localDeviceId?.trim().orEmpty()
        return cleanLocal.isNotEmpty() && cleanTarget == cleanLocal
    }

    fun isMirrorCommandFresh(
        ts: Long,
        nowMs: Long = System.currentTimeMillis(),
        maxAgeMs: Long = COMMAND_MAX_AGE_MS
    ): Boolean {
        if (ts <= 0L) return false
        val ageMs = nowMs - ts
        return ageMs in -5_000L..maxAgeMs
    }

    fun isValidPackageName(pkg: String): Boolean {
        val clean = pkg.trim()
        return clean.length in 3..128 && packageNameRegex.matches(clean)
    }

    fun normalizedToPixel(normalized: Float, dimensionPx: Int): Float {
        if (dimensionPx <= 1) return 0f
        val clamped = normalized.coerceIn(0f, 1f)
        return (clamped * dimensionPx.toFloat()).coerceIn(1f, (dimensionPx - 1).toFloat())
    }

    fun buildMirrorFrameUrl(
        userKey: String,
        width: Int,
        height: Int,
        serverBase: String
    ): String {
        val cleanBase = serverBase.trimEnd('/')
        val encodedKey = URLEncoder.encode(userKey.trim(), StandardCharsets.UTF_8.name())
        return "$cleanBase/api/drive-stream/mirror/frame?userKey=$encodedKey&w=$width&h=$height"
    }

    fun buildMirrorStopUrl(
        userKey: String,
        serverBase: String
    ): String {
        val cleanBase = serverBase.trimEnd('/')
        val encodedKey = URLEncoder.encode(userKey.trim(), StandardCharsets.UTF_8.name())
        return "$cleanBase/api/drive-stream/mirror/stop?userKey=$encodedKey"
    }
}
