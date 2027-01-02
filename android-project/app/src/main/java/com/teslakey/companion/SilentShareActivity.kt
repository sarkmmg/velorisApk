package com.teslakey.companion

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.teslakey.companion.data.TaxiNavForwardTarget
import com.teslakey.companion.server.RtdbWriteResult
import com.teslakey.companion.ui.screens.SmartShareType
import com.teslakey.companion.ui.screens.classifySmartShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

internal data class ParsedSilentShare(
    val payloadUrl: String,
    val inboxType: String,
    val shareType: SmartShareType,
    val isNavigationIntent: Boolean,
    val lat: Double? = null,
    val lng: Double? = null,
    val destinationQuery: String? = null
)

/**
 * Parses incoming Android share (`ACTION_SEND`) and navigation (`geo:`, `google.navigation:`,
 * `yandexnavi://`, `yandexmaps://`, `waze://`) Intents into clean carInbox payloads + coordinates
 * without ever launching UI.
 */
internal object SilentShareIntentParser {
    private val COORD_PAIR_REGEX = Regex(
        """(-?(?:[1-8]?\d\.\d{2,}|90\.0{2,}))\s*,\s*(-?(?:1[0-7]\d\.\d{2,}|[1-9]?\d\.\d{2,}|180\.0{2,}))"""
    )

    private val DIRECT_VIDEO_REGEX = Regex(
        """(?i)(?:\.(?:mp4|m3u8|webm|mkv|mov)(?:\?|#|$)|vimeo\.com/|twitch\.tv/|dailymotion\.com/|tiktok\.com/|instagram\.com/reel/|facebook\.com/(?:watch|reel)/)"""
    )

    private data class NavParseResult(
        val payloadUrl: String,
        val lat: Double? = null,
        val lng: Double? = null,
        val query: String? = null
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
            val coords = extractCoordsFromSharedText(raw)
            val isPlainAddress = resolvedType == SmartShareType.OTHER &&
                !raw.startsWith("http://", ignoreCase = true) &&
                !raw.startsWith("https://", ignoreCase = true)
            val destQuery = when {
                resolvedType == SmartShareType.MAP -> extractQueryFromSharedMapText(raw)
                isPlainAddress -> raw
                else -> null
            }
            return ParsedSilentShare(
                payloadUrl = raw,
                inboxType = if (isPlainAddress && coords != null) "map" else resolvedType.name.lowercase(Locale.US),
                shareType = if (isPlainAddress && coords != null) SmartShareType.MAP else resolvedType,
                isNavigationIntent = false,
                lat = coords?.first,
                lng = coords?.second,
                destinationQuery = destQuery
            )
        }

        if (action == Intent.ACTION_VIEW && !dataUriString.isNullOrBlank()) {
            val trimmed = dataUriString.trim()
            val lower = trimmed.lowercase(Locale.US)
            val navTarget = when {
                lower.startsWith("geo:") -> parseGeoUri(trimmed)
                lower.startsWith("google.navigation:") -> parseGoogleNavigationUri(trimmed)
                lower.startsWith("yandexnavi:") || lower.startsWith("yandexmaps:") -> parseYandexNavUri(trimmed)
                lower.startsWith("waze:") -> parseWazeUri(trimmed)
                else -> null
            } ?: return null

            return ParsedSilentShare(
                payloadUrl = navTarget.payloadUrl,
                inboxType = "map",
                shareType = SmartShareType.MAP,
                isNavigationIntent = true,
                lat = navTarget.lat,
                lng = navTarget.lng,
                destinationQuery = navTarget.query
            )
        }

        return null
    }

    private fun parseGeoUri(rawUri: String): NavParseResult? {
        val ssp = rawUri.substringAfter(':', "")
        val pathPart = ssp.substringBefore('?').trim()
        val queryPart = ssp.substringAfter('?', "")
        val params = parseQueryParams(queryPart)

        val qVal = params["q"]?.trim().orEmpty()
        if (qVal.isNotEmpty()) {
            extractValidCoordPair(qVal)?.let { (lat, lng) ->
                return NavParseResult(
                    payloadUrl = formatGoogleMapsCoordUrl(lat, lng),
                    lat = lat,
                    lng = lng,
                    query = qVal
                )
            }
        }
        extractValidCoordPair(pathPart)?.let { (lat, lng) ->
            return NavParseResult(
                payloadUrl = formatGoogleMapsCoordUrl(lat, lng),
                lat = lat,
                lng = lng,
                query = qVal.ifBlank { null }
            )
        }
        if (qVal.isNotEmpty()) {
            return NavParseResult(payloadUrl = qVal, query = qVal)
        }
        return null
    }

    private fun parseGoogleNavigationUri(rawUri: String): NavParseResult? {
        val ssp = rawUri.substringAfter(':', "")
        val queryStr = if (ssp.contains('?')) ssp.substringAfter('?') else ssp
        val params = parseQueryParams(queryStr)
        val candidate = params["q"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: params["ll"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null

        extractValidCoordPair(candidate)?.let { (lat, lng) ->
            return NavParseResult(
                payloadUrl = formatGoogleMapsCoordUrl(lat, lng),
                lat = lat,
                lng = lng,
                query = candidate
            )
        }
        return NavParseResult(payloadUrl = candidate, query = candidate)
    }

    private fun parseYandexNavUri(rawUri: String): NavParseResult? {
        val queryStr = rawUri.substringAfter('?', "")
        val params = parseQueryParams(queryStr)

        val latTo = params["lat_to"]?.toDoubleOrNull()
        val lonTo = params["lon_to"]?.toDoubleOrNull()
        if (isValidLatLng(latTo, lonTo)) {
            return NavParseResult(
                payloadUrl = formatGoogleMapsCoordUrl(latTo!!, lonTo!!),
                lat = latTo,
                lng = lonTo,
                query = params["text"]?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        val lat = params["lat"]?.toDoubleOrNull()
        val lon = params["lon"]?.toDoubleOrNull() ?: params["lng"]?.toDoubleOrNull()
        if (isValidLatLng(lat, lon)) {
            return NavParseResult(
                payloadUrl = formatGoogleMapsCoordUrl(lat!!, lon!!),
                lat = lat,
                lng = lon,
                query = params["text"]?.trim()?.takeIf { it.isNotEmpty() }
            )
        }

        // rtext=~lat,lon or startLat,startLon~destLat,destLon -> take destination (last segment)
        val rtext = params["rtext"]?.trim().orEmpty()
        if (rtext.isNotEmpty()) {
            val destSeg = rtext.substringAfterLast('~')
            extractValidCoordPair(destSeg)?.let { (dLat, dLng) ->
                return NavParseResult(
                    payloadUrl = formatGoogleMapsCoordUrl(dLat, dLng),
                    lat = dLat,
                    lng = dLng
                )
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
                    return NavParseResult(
                        payloadUrl = formatGoogleMapsCoordUrl(second!!, first!!),
                        lat = second,
                        lng = first
                    )
                }
            }
        }

        val text = params["text"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: params["q"]?.trim()?.takeIf { it.isNotEmpty() }
        if (text != null) return NavParseResult(payloadUrl = text, query = text)

        return NavParseResult(payloadUrl = rawUri)
    }

    private fun parseWazeUri(rawUri: String): NavParseResult? {
        val queryStr = rawUri.substringAfter('?', "")
        val params = parseQueryParams(queryStr)

        // waze://?ll=41.7151,44.8271&navigate=yes
        val ll = params["ll"]?.trim().orEmpty()
        if (ll.isNotEmpty()) {
            extractValidCoordPair(ll)?.let { (lat, lng) ->
                return NavParseResult(
                    payloadUrl = formatGoogleMapsCoordUrl(lat, lng),
                    lat = lat,
                    lng = lng,
                    query = params["q"]?.trim()?.takeIf { it.isNotEmpty() }
                )
            }
        }

        val lat = params["lat"]?.toDoubleOrNull()
        val lon = params["lon"]?.toDoubleOrNull() ?: params["lng"]?.toDoubleOrNull()
        if (isValidLatLng(lat, lon)) {
            return NavParseResult(
                payloadUrl = formatGoogleMapsCoordUrl(lat!!, lon!!),
                lat = lat,
                lng = lon
            )
        }

        val qVal = params["q"]?.trim()?.takeIf { it.isNotEmpty() }
        if (qVal != null) {
            extractValidCoordPair(qVal)?.let { (cLat, cLng) ->
                return NavParseResult(
                    payloadUrl = formatGoogleMapsCoordUrl(cLat, cLng),
                    lat = cLat,
                    lng = cLng,
                    query = qVal
                )
            }
            return NavParseResult(payloadUrl = qVal, query = qVal)
        }

        return NavParseResult(payloadUrl = rawUri)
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

    private val GOOGLE_3D4D_REGEX = Regex("""!3d(-?\d+\.\d{2,})!4d(-?\d+\.\d{2,})""")
    private val URL_EXTRACT_REGEX = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

    private fun extractCoordsFromSharedText(raw: String): Pair<Double, Double>? {
        // 1. Google Maps !3d<lat>!4d<lng> pin coordinates
        GOOGLE_3D4D_REGEX.find(raw)?.let { m ->
            val lat = m.groupValues[1].toDoubleOrNull()
            val lng = m.groupValues[2].toDoubleOrNull()
            if (isValidLatLng(lat, lng)) return lat!! to lng!!
        }

        // 2. Yandex URLs (lon,lat order in pt / ll / whatshere[point], or rtext=~lat,lon)
        val lower = raw.lowercase(Locale.US)
        if (lower.contains("yandex") || lower.contains("ya.cc")) {
            val urlStr = URL_EXTRACT_REGEX.find(raw)?.value ?: raw
            val queryStr = urlStr.substringAfter('?', "")
            val params = parseQueryParams(queryStr)
            val latTo = params["lat_to"]?.toDoubleOrNull()
            val lonTo = params["lon_to"]?.toDoubleOrNull()
            if (isValidLatLng(latTo, lonTo)) return latTo!! to lonTo!!

            val rtext = params["rtext"]?.trim().orEmpty()
            if (rtext.isNotEmpty()) {
                extractValidCoordPair(rtext.substringAfterLast('~'))?.let { return it }
            }
            val lonLatParam = params["whatshere[point]"]
                ?: params["pt"]?.substringBefore('~')
                ?: params["ll"]
            if (!lonLatParam.isNullOrBlank()) {
                val m = COORD_PAIR_REGEX.find(lonLatParam)
                if (m != null) {
                    val first = m.groupValues[1].toDoubleOrNull()
                    val second = m.groupValues[2].toDoubleOrNull()
                    if (isValidLatLng(second, first)) return second!! to first!!
                }
            }
        }

        // 3. Standard lat,lng anywhere in text/URL (e.g. @41.7151,44.8271 or ?q=41.7151,44.8271)
        return extractValidCoordPair(raw)
    }

    private fun extractQueryFromSharedMapText(raw: String): String? {
        val urlMatch = URL_EXTRACT_REGEX.find(raw)
        if (urlMatch != null) {
            val beforeUrl = raw.substring(0, urlMatch.range.first).trim().trimEnd('-', ':', '|', ',')
            if (beforeUrl.length >= 3) return beforeUrl
            val queryStr = urlMatch.value.substringAfter('?', "")
            val params = parseQueryParams(queryStr)
            val paramQuery = params["q"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: params["text"]?.trim()?.takeIf { it.isNotEmpty() }
                ?: params["destination"]?.trim()?.takeIf { it.isNotEmpty() }
            if (paramQuery != null) return paramQuery
            return urlMatch.value
        }
        return raw.trim().takeIf { it.isNotEmpty() }
    }

    fun shouldForwardToNavApp(parsed: ParsedSilentShare): Boolean {
        if (parsed.isNavigationIntent) return true
        if (parsed.shareType == SmartShareType.MAP) return true
        if (parsed.lat != null && parsed.lng != null) return true
        return parsed.shareType == SmartShareType.OTHER &&
            !parsed.payloadUrl.startsWith("http://", ignoreCase = true) &&
            !parsed.payloadUrl.startsWith("https://", ignoreCase = true)
    }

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

    /**
     * Kept for backwards compatibility with callers; all navigation intent filters now live
     * directly on [SilentShareActivity] (labeled "TeslaMedia") so Android Share/chooser
     * always detects the app reliably.
     */
    fun setNavForwardAliasEnabled(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") enabled: Boolean) = Unit

    /**
     * Launches the driver's chosen external navigation app with an explicit package name so it can
     * NEVER loop back into [SilentShareActivity].
     */
    fun forwardToExternalNavApp(
        context: Context,
        target: TaxiNavForwardTarget,
        parsed: ParsedSilentShare
    ): Boolean {
        if (target == TaxiNavForwardTarget.NONE) return false
        val lat = parsed.lat
        val lng = parsed.lng
        val rawQuery = parsed.destinationQuery?.trim().orEmpty()
        val isRawHttpQuery = rawQuery.startsWith("http://", ignoreCase = true) ||
            rawQuery.startsWith("https://", ignoreCase = true)
        val searchQuery = if (isRawHttpQuery) "" else rawQuery
        val encodedQuery = runCatching { URLEncoder.encode(searchQuery, StandardCharsets.UTF_8.name()) }.getOrDefault(searchQuery)

        val candidates: List<Pair<String, String>> = when (target) {
            TaxiNavForwardTarget.NONE -> emptyList()
            TaxiNavForwardTarget.YANDEX_NAVI -> buildList {
                if (lat != null && lng != null) {
                    val latStr = String.format(Locale.US, "%.6f", lat)
                    val lngStr = String.format(Locale.US, "%.6f", lng)
                    add("yandexnavi://build_route_on_map?lat_to=$latStr&lon_to=$lngStr" to "ru.yandex.yandexnavi")
                    add("yandexmaps://build_route_on_map?lat_to=$latStr&lon_to=$lngStr" to "ru.yandex.yandexmaps")
                } else if (searchQuery.isNotEmpty()) {
                    add("yandexnavi://map_search?text=$encodedQuery" to "ru.yandex.yandexnavi")
                    add("yandexmaps://maps.yandex.ru/?text=$encodedQuery" to "ru.yandex.yandexmaps")
                } else if (isRawHttpQuery) {
                    add(rawQuery to "ru.yandex.yandexmaps")
                    add(rawQuery to "ru.yandex.yandexnavi")
                }
            }
            TaxiNavForwardTarget.GOOGLE_MAPS -> buildList {
                if (lat != null && lng != null) {
                    val latStr = String.format(Locale.US, "%.6f", lat)
                    val lngStr = String.format(Locale.US, "%.6f", lng)
                    add("google.navigation:q=$latStr,$lngStr" to "com.google.android.apps.maps")
                } else if (searchQuery.isNotEmpty()) {
                    add("google.navigation:q=$encodedQuery" to "com.google.android.apps.maps")
                } else if (isRawHttpQuery) {
                    add(rawQuery to "com.google.android.apps.maps")
                }
            }
            TaxiNavForwardTarget.WAZE -> buildList {
                if (lat != null && lng != null) {
                    val latStr = String.format(Locale.US, "%.6f", lat)
                    val lngStr = String.format(Locale.US, "%.6f", lng)
                    add("waze://?ll=$latStr,$lngStr&navigate=yes" to "com.waze")
                } else if (searchQuery.isNotEmpty()) {
                    add("waze://?q=$encodedQuery&navigate=yes" to "com.waze")
                } else if (isRawHttpQuery) {
                    add(rawQuery to "com.waze")
                }
            }
        }

        val selfPackage = context.packageName
        for ((uriStr, pkg) in candidates) {
            if (pkg.isBlank() || pkg == selfPackage) continue
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
            if (started) return true
        }

        // Play Store fallback if the chosen navigation app is not installed
        val fallbackPkg = target.packageName?.takeIf { it.isNotBlank() && it != selfPackage } ?: return false
        val marketStarted = runCatching {
            val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$fallbackPkg")).apply {
                setPackage("com.android.vending")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(marketIntent)
            true
        }.getOrDefault(false)
        if (marketStarted) return true

        return runCatching {
            val webIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=$fallbackPkg")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(webIntent)
            true
        }.getOrDefault(false)
    }
}

/**
 * Headless, invisible trampoline Activity ("TeslaMedia") that catches Bolt Driver, Yandex Pro / Go,
 * Waze, Google Maps navigation Intents and shared links/addresses 100% silently in the background:
 * 1. Sends destination immediately to Firebase `/teslamedia/{userKey}/carInbox.json`
 * 2. Shows a brief Toast (`"მისამართი გაიგზავნა მანქანაში ✓"`)
 * 3. Optionally forwards to Yandex Navigator / Google Maps / Waze (explicit `setPackage` loop guard)
 * 4. Finishes immediately without EVER bringing `MainActivity` to the foreground.
 */
class SilentShareActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val appCtx = applicationContext
        val container = (appCtx as? TeslaMediaApplication)?.container
        val parsed = SilentShareIntentParser.parse(intent)

        if (container != null && parsed != null) {
            val cfg = container.prefsRepository.loadBridgeConfig()
            val isNavOrAddress = SilentShareIntentParser.shouldForwardToNavApp(parsed)
            val blockedByNavToggle = parsed.isNavigationIntent && !cfg.autoForwardNavEnabled

            if (!blockedByNavToggle) {
                if (!cfg.isLinked) {
                    showToastOnMain(appCtx, "⚠️ ჯერ დააკავშირე TeslaMedia ანგარიში")
                } else {
                    container.appScope.launch(Dispatchers.IO) {
                        val res = runCatching {
                            container.uploader.sendLinkToCar(parsed.payloadUrl, parsed.inboxType)
                        }.getOrNull()
                        val msg = if (res is RtdbWriteResult.Success) {
                            when {
                                isNavOrAddress -> "მისამართი გაიგზავნა მანქანაში ✓"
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

            // Forward navigation intents AND shared map links/addresses to the driver's chosen nav app
            if (isNavOrAddress) {
                val forwardTarget = TaxiNavForwardTarget.fromId(cfg.taxiNavForwardTarget)
                if (forwardTarget != TaxiNavForwardTarget.NONE) {
                    SilentShareIntentParser.forwardToExternalNavApp(appCtx, forwardTarget, parsed)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            finishAndRemoveTask()
        } else {
            finish()
        }
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun showToastOnMain(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}
