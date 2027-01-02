package com.teslakey.companion

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.teslakey.companion.server.RtdbWriteResult
import com.teslakey.companion.ui.screens.SmartShareType
import com.teslakey.companion.ui.screens.classifySmartShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

internal data class ParsedSilentShare(
    val payloadUrl: String,
    val inboxType: String,
    val shareType: SmartShareType,
    val isNavigationIntent: Boolean
)

/**
 * Parses incoming Android share (`ACTION_SEND`) and navigation (`geo:`, `google.navigation:`,
 * `yandexnavi://`, `yandexmaps://`) Intents into clean carInbox payloads without requiring UI.
 */
internal object SilentShareIntentParser {
    private const val NAV_ALIAS_CLASS = "com.teslakey.companion.SilentNavForwardAlias"

    private val COORD_PAIR_REGEX = Regex(
        """(-?(?:[1-8]?\d\.\d{2,}|90\.0{2,}))\s*,\s*(-?(?:1[0-7]\d\.\d{2,}|[1-9]?\d\.\d{2,}|180\.0{2,}))"""
    )

    private val DIRECT_VIDEO_REGEX = Regex(
        """(?i)(?:\.(?:mp4|m3u8|webm|mkv|mov)(?:\?|#|$)|vimeo\.com/|twitch\.tv/|dailymotion\.com/|tiktok\.com/|instagram\.com/reel/|facebook\.com/(?:watch|reel)/)"""
    )

    fun parse(intent: Intent?): ParsedSilentShare? {
        if (intent == null) return null
        return parseRaw(
            action = intent.action,
            mimeType = intent.type,
            extraText = intent.getStringExtra(Intent.EXTRA_TEXT),
            extraSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            dataUriString = intent.dataString
        )
    }

    fun parseRaw(
        action: String?,
        mimeType: String?,
        extraText: String?,
        extraSubject: String?,
        dataUriString: String?
    ): ParsedSilentShare? {
        if (action == Intent.ACTION_SEND && (mimeType == null || mimeType.startsWith("text/"))) {
            val raw = extraText?.trim()?.takeIf { it.isNotEmpty() }
                ?: extraSubject?.trim()?.takeIf { it.isNotEmpty() }
                ?: return null
            val baseType = classifySmartShare(raw)
            val resolvedType = if (baseType == SmartShareType.OTHER && DIRECT_VIDEO_REGEX.containsMatchIn(raw)) {
                SmartShareType.VIDEO
            } else {
                baseType
            }
            return ParsedSilentShare(
                payloadUrl = raw,
                inboxType = resolvedType.name.lowercase(Locale.US),
                shareType = resolvedType,
                isNavigationIntent = false
            )
        }

        if (action == Intent.ACTION_VIEW && !dataUriString.isNullOrBlank()) {
            val trimmed = dataUriString.trim()
            val lower = trimmed.lowercase(Locale.US)
            val navTarget = when {
                lower.startsWith("geo:") -> parseGeoUri(trimmed)
                lower.startsWith("google.navigation:") -> parseGoogleNavigationUri(trimmed)
                lower.startsWith("yandexnavi:") || lower.startsWith("yandexmaps:") -> parseYandexNavUri(trimmed)
                else -> null
            } ?: return null

            return ParsedSilentShare(
                payloadUrl = navTarget,
                inboxType = "map",
                shareType = SmartShareType.MAP,
                isNavigationIntent = true
            )
        }

        return null
    }

    private fun parseGeoUri(rawUri: String): String? {
        val ssp = rawUri.substringAfter(':', "")
        val pathPart = ssp.substringBefore('?').trim()
        val queryPart = ssp.substringAfter('?', "")
        val params = parseQueryParams(queryPart)

        val qVal = params["q"]?.trim().orEmpty()
        if (qVal.isNotEmpty()) {
            extractValidCoordPair(qVal)?.let { (lat, lng) ->
                return formatGoogleMapsCoordUrl(lat, lng)
            }
        }
        extractValidCoordPair(pathPart)?.let { (lat, lng) ->
            return formatGoogleMapsCoordUrl(lat, lng)
        }
        if (qVal.isNotEmpty()) {
            return qVal
        }
        return null
    }

    private fun parseGoogleNavigationUri(rawUri: String): String? {
        val ssp = rawUri.substringAfter(':', "")
        val queryStr = if (ssp.contains('?')) ssp.substringAfter('?') else ssp
        val params = parseQueryParams(queryStr)
        val candidate = params["q"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: params["ll"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null

        extractValidCoordPair(candidate)?.let { (lat, lng) ->
            return formatGoogleMapsCoordUrl(lat, lng)
        }
        return candidate
    }

    private fun parseYandexNavUri(rawUri: String): String? {
        val queryStr = rawUri.substringAfter('?', "")
        val params = parseQueryParams(queryStr)

        val latTo = params["lat_to"]?.toDoubleOrNull()
        val lonTo = params["lon_to"]?.toDoubleOrNull()
        if (isValidLatLng(latTo, lonTo)) {
            return formatGoogleMapsCoordUrl(latTo!!, lonTo!!)
        }

        val lat = params["lat"]?.toDoubleOrNull()
        val lon = params["lon"]?.toDoubleOrNull() ?: params["lng"]?.toDoubleOrNull()
        if (isValidLatLng(lat, lon)) {
            return formatGoogleMapsCoordUrl(lat!!, lon!!)
        }

        // rtext=~lat,lon or startLat,startLon~destLat,destLon -> take destination (last segment)
        val rtext = params["rtext"]?.trim().orEmpty()
        if (rtext.isNotEmpty()) {
            val destSeg = rtext.substringAfterLast('~')
            extractValidCoordPair(destSeg)?.let { (dLat, dLng) ->
                return formatGoogleMapsCoordUrl(dLat, dLng)
            }
        }

        // Yandex `pt` / `ll` use lon,lat order
        val lonLatParam = params["pt"]?.substringBefore('~') ?: params["ll"]
        if (!lonLatParam.isNullOrBlank()) {
            val m = COORD_PAIR_REGEX.find(lonLatParam)
            if (m != null) {
                val first = m.groupValues[1].toDoubleOrNull()
                val second = m.groupValues[2].toDoubleOrNull()
                if (isValidLatLng(second, first)) {
                    return formatGoogleMapsCoordUrl(second!!, first!!)
                }
            }
        }

        val text = params["text"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: params["q"]?.trim()?.takeIf { it.isNotEmpty() }
        if (text != null) return text

        return rawUri
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawVal = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = decodeUriComponent(rawKey).lowercase(Locale.US)
            if (key.isNotEmpty()) {
                out[key] = decodeUriComponent(rawVal)
            }
        }
        return out
    }

    private fun decodeUriComponent(raw: String): String =
        runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()) }.getOrDefault(raw)

    private fun extractValidCoordPair(text: String): Pair<Double, Double>? {
        val m = COORD_PAIR_REGEX.find(text) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull()
        val lng = m.groupValues[2].toDoubleOrNull()
        if (!isValidLatLng(lat, lng)) return null
        return lat!! to lng!!
    }

    private fun isValidLatLng(lat: Double?, lng: Double?): Boolean {
        if (lat == null || lng == null) return false
        if (!lat.isFinite() || !lng.isFinite()) return false
        if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return false
        if (kotlin.math.abs(lat) < 0.0001 && kotlin.math.abs(lng) < 0.0001) return false
        return true
    }

    private fun formatGoogleMapsCoordUrl(lat: Double, lng: Double): String =
        String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lng)

    fun setNavForwardAliasEnabled(context: Context, enabled: Boolean) {
        runCatching {
            val component = ComponentName(context.applicationContext, NAV_ALIAS_CLASS)
            val newState = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            context.applicationContext.packageManager.setComponentEnabledSetting(
                component,
                newState,
                PackageManager.DONT_KILL_APP
            )
        }
    }
}

/**
 * Headless, translucent trampoline Activity that forwards shared links (YouTube, video URLs, maps)
 * and incoming Bolt Driver / Yandex Pro navigation Intents straight to Firebase `carInbox`
 * in the background without ever launching `MainActivity` or showing any UI.
 */
class SilentShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appCtx = applicationContext
        val container = (appCtx as? TeslaMediaApplication)?.container
        val parsed = SilentShareIntentParser.parse(intent)

        if (container != null && parsed != null) {
            val cfg = container.prefsRepository.loadBridgeConfig()
            val blockedByNavToggle = parsed.isNavigationIntent && !cfg.autoForwardNavEnabled
            if (!blockedByNavToggle) {
                if (!cfg.isLinked) {
                    showToastOnMain(appCtx, "⚠️ ჯერ დააკავშირე S3XY Drive ანგარიში")
                } else {
                    container.appScope.launch(Dispatchers.IO) {
                        val res = runCatching {
                            container.uploader.sendLinkToCar(parsed.payloadUrl, parsed.inboxType)
                        }.getOrNull()
                        val msg = if (res is RtdbWriteResult.Success) {
                            when {
                                parsed.isNavigationIntent -> "📍 მარშრუტი გაიგზავნა მანქანაში ✓"
                                parsed.shareType == SmartShareType.MAP -> "📍 მარშრუტი გაიგზავნა ✓"
                                parsed.shareType == SmartShareType.MUSIC -> "🎵 მუსიკა გაიგზავნა მანქანაში ✓"
                                parsed.shareType == SmartShareType.VIDEO -> "🎬 ვიდეო გაიგზავნა მანქანაში ✓"
                                else -> "📤 გაიგზავნა მანქანაში ✓"
                            }
                        } else {
                            "⚠️ მანქანაში გაგზავნა ვერ მოხერხდა"
                        }
                        showToastOnMain(appCtx, msg)
                    }
                }
            }
        }

        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun showToastOnMain(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}
