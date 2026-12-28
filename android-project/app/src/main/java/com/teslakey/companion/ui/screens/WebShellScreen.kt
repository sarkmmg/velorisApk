package com.teslakey.companion.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.teslakey.companion.R
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import java.net.URLEncoder

enum class SmartShareType {
    MUSIC,
    VIDEO,
    MAP,
    OTHER
}

data class PendingShareEvent(
    val id: Long,
    val text: String
)

/**
 * Fullscreen WebView shell for S3XY Drive Media (https://teslamedia.onrender.com).
 *
 * 1. Automatically propagates the Android app's signed-in/linked account via URL:
 *    `{baseUrl}/?pairKey={userKey}&pairEmail={email}&pairName={displayName}&fromApk=1`
 *    (or clears auth localStorage keys and loads `{baseUrl}/?fromApk=1` on Logout/Guest).
 * 2. Enables JS, DOM storage, database, media playback, and 1P/3P cookies, and invokes
 *    `window.S3XYBridge.signInUser(userKey, email, displayName)` on `onPageFinished`.
 * 3. Intercepts `accounts.google.com` OAuth attempts inside WebView and routes them to the
 *    Android app's native Google Sign-In instead of opening a dead-end Chrome Custom Tab.
 * 4. Routes external Android Share links (YouTube, YT Music, Google/Yandex Maps) via
 *    `window.S3XYBridge.routeSmartLink(...)` without reloading an already-loaded WebView,
 *    and appends `&share=...` + post-load JS dispatch on cold start.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebShellScreen(
    targetUrl: String,
    isLinked: Boolean = false,
    userKey: String = "",
    userEmail: String = "",
    userDisplayName: String = "",
    coldStartShareText: String? = null,
    pendingShareEvent: PendingShareEvent? = null,
    onConsumePendingShare: (Long) -> Unit = {},
    onRequestNativeGoogleSignIn: () -> Unit = {}
) {
    val initialColdShare = remember { coldStartShareText?.trim()?.takeIf { it.isNotEmpty() } }
    val resolvedUrl = remember(targetUrl, isLinked, userKey, userEmail, userDisplayName, initialColdShare) {
        buildMediaWebShellUrl(
            baseOrTargetUrl = targetUrl,
            isLinked = isLinked,
            userKey = userKey,
            email = userEmail,
            displayName = userDisplayName,
            shareText = initialColdShare
        )
    }

    val latestResolvedUrl by rememberUpdatedState(resolvedUrl)
    val latestIsLinked by rememberUpdatedState(isLinked)
    val latestUserKey by rememberUpdatedState(userKey)
    val latestUserEmail by rememberUpdatedState(userEmail)
    val latestUserDisplayName by rememberUpdatedState(userDisplayName)
    val latestPendingShareEvent by rememberUpdatedState(pendingShareEvent)
    val latestOnConsumePendingShare by rememberUpdatedState(onConsumePendingShare)
    val latestOnRequestNativeGoogleSignIn by rememberUpdatedState(onRequestNativeGoogleSignIn)

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }
    var isPageLoaded by remember { mutableStateOf(false) }
    var lastDispatchedShareId by remember { mutableStateOf<Long?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isInitialLoading by remember { mutableStateOf(true) }
    var hasOfflineError by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val req = pendingWebPermission
        pendingWebPermission = null
        if (req != null) {
            if (results.values.all { it }) {
                req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
            } else {
                req.deny()
            }
        }
    }

    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            pendingWebPermission?.deny()
            pendingWebPermission = null
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    // Automatically reload WebView whenever userKey / email / displayName / login state / targetUrl changes
    LaunchedEffect(webViewRef, resolvedUrl, isLinked, userKey, userEmail, userDisplayName) {
        val view = webViewRef ?: return@LaunchedEffect
        val parsed = runCatching { Uri.parse(resolvedUrl) }.getOrNull()
        val isSafeScheme = parsed?.scheme == "https" || parsed?.host == "localhost"
        if (!isSafeScheme) return@LaunchedEffect

        if (lastLoadedUrl != null && lastLoadedUrl != resolvedUrl) {
            hasOfflineError = false
            isPageLoaded = false
            lastLoadedUrl = resolvedUrl
            if (!isLinked || userKey.isBlank() || userKey.startsWith("guest_", ignoreCase = true)) {
                // Logout / Guest: wipe all auth keys from localStorage before loading guest URL
                view.evaluateJavascript(buildWebViewGuestClearJs()) {
                    view.loadUrl(resolvedUrl)
                }
            } else {
                view.loadUrl(resolvedUrl)
            }
        }
    }

    // Deliver warm-start Share intents instantaneously via JS without reloading the page
    LaunchedEffect(webViewRef, isPageLoaded, pendingShareEvent?.id) {
        val view = webViewRef ?: return@LaunchedEffect
        val event = pendingShareEvent ?: return@LaunchedEffect
        if (isPageLoaded && lastDispatchedShareId != event.id) {
            lastDispatchedShareId = event.id
            view.evaluateJavascript(buildSmartShareRouteJs(event.text), null)
            latestOnConsumePendingShare(event.id)
        }
    }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            hasOfflineError = false
            isRefreshing = true
            webViewRef?.reload()
        },
        modifier = Modifier.fillMaxSize()
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        keepScreenOn = true

                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.allowFileAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val reqUri = request?.url ?: return false
                                val reqHost = reqUri.host.orEmpty()
                                val reqPath = reqUri.path.orEmpty()

                                // Block Google OAuth popups from escaping into a dead-end Chrome Custom Tab
                                // (which loses window.opener and hangs on a white screen).
                                // Instead, sync if already linked or invoke the app's native Google Sign-In.
                                if (isGoogleOAuthNavigation(reqHost, reqPath)) {
                                    val cleanKey = latestUserKey.trim()
                                    val effectiveLinked = latestIsLinked &&
                                        cleanKey.isNotEmpty() &&
                                        !cleanKey.startsWith("guest_", ignoreCase = true)
                                    if (effectiveLinked) {
                                        view?.evaluateJavascript(
                                            buildWebViewAccountSyncJs(
                                                userKey = cleanKey,
                                                email = latestUserEmail.trim(),
                                                displayName = latestUserDisplayName.trim()
                                            ),
                                            null
                                        )
                                    } else {
                                        latestOnRequestNativeGoogleSignIn()
                                    }
                                    return true
                                }

                                val allowedHost = runCatching {
                                    Uri.parse(latestResolvedUrl).host
                                }.getOrNull() ?: TESLAMEDIA_HOST
                                if ((reqUri.scheme == "https" || reqUri.host == "localhost") && reqHost.equals(allowedHost, ignoreCase = true)) {
                                    return false
                                }
                                if (reqUri.scheme == "teslamedia") {
                                    val converted = convertCustomSchemeToHttps(reqUri, allowedHost)
                                    view?.loadUrl(converted)
                                    return true
                                }
                                runCatching {
                                    CustomTabsIntent.Builder().build().launchUrl(ctx, reqUri)
                                }
                                return true
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                super.onReceivedError(view, request, error)
                                if (request?.isForMainFrame == true) {
                                    hasOfflineError = true
                                    isInitialLoading = false
                                    isRefreshing = false
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isRefreshing = false
                                isInitialLoading = false
                                canGoBack = view?.canGoBack() == true

                                val allowedHost = runCatching {
                                    Uri.parse(latestResolvedUrl).host
                                }.getOrNull() ?: TESLAMEDIA_HOST
                                val finishedHost = runCatching {
                                    url?.let { Uri.parse(it).host }
                                }.getOrNull()

                                if (view != null && finishedHost.equals(allowedHost, ignoreCase = true)) {
                                    isPageLoaded = true
                                    val cleanKey = latestUserKey.trim()
                                    val effectiveLinked = latestIsLinked &&
                                        cleanKey.isNotEmpty() &&
                                        !cleanKey.startsWith("guest_", ignoreCase = true)

                                    if (effectiveLinked) {
                                        view.evaluateJavascript(
                                            buildWebViewAccountSyncJs(
                                                userKey = cleanKey,
                                                email = latestUserEmail.trim(),
                                                displayName = latestUserDisplayName.trim()
                                            ),
                                            null
                                        )
                                    } else {
                                        view.evaluateJavascript(
                                            buildWebViewGuestClearJs(),
                                            null
                                        )
                                    }

                                    val pending = latestPendingShareEvent
                                    if (pending != null && lastDispatchedShareId != pending.id) {
                                        lastDispatchedShareId = pending.id
                                        view.evaluateJavascript(buildSmartShareRouteJs(pending.text), null)
                                        latestOnConsumePendingShare(pending.id)
                                    }
                                    runCatching { CookieManager.getInstance().flush() }
                                }
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onPermissionRequest(request: PermissionRequest) {
                                val allowedHost = runCatching {
                                    Uri.parse(latestResolvedUrl).host
                                }.getOrNull() ?: TESLAMEDIA_HOST
                                val reqHost = request.origin?.host
                                if (reqHost.equals(allowedHost, ignoreCase = true) &&
                                    PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                                ) {
                                    pendingWebPermission?.deny()
                                    pendingWebPermission = request
                                    cameraPermissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                                } else {
                                    request.deny()
                                }
                            }

                            override fun onGeolocationPermissionsShowPrompt(
                                origin: String?,
                                callback: GeolocationPermissions.Callback?
                            ) {
                                if (origin != null && callback != null) {
                                    callback.invoke(origin, false, false)
                                }
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                pendingFileCallback?.onReceiveValue(null)
                                pendingFileCallback = filePathCallback
                                fileChooserLauncher.launch(arrayOf("*/*"))
                                return true
                            }
                        }

                        lastLoadedUrl = resolvedUrl
                        loadUrl(resolvedUrl)
                        webViewRef = this
                    }
                }
            )

            if (isInitialLoading && !hasOfflineError) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBackground),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CircularProgressIndicator(color = TeslaCrimson)
                        Text(
                            text = stringResource(R.string.webshell_loading),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                }
            }

            if (hasOfflineError) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBackground)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudOff,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(R.string.webshell_offline_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.webshell_offline_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            Button(
                                onClick = {
                                    hasOfflineError = false
                                    isInitialLoading = true
                                    lastLoadedUrl = latestResolvedUrl
                                    webViewRef?.loadUrl(latestResolvedUrl)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(stringResource(R.string.webshell_retry))
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val TESLAMEDIA_HOST = "teslamedia.onrender.com"

/**
 * Detects Google OAuth / GSI / Firebase Auth popup URLs that must NEVER be launched into
 * a Chrome Custom Tab from inside WebView (where `window.opener` is lost and the tab hangs).
 */
internal fun isGoogleOAuthNavigation(host: String, path: String = ""): Boolean {
    val normalizedHost = host.trim().lowercase()
    val normalizedPath = path.trim().lowercase()
    if (normalizedHost.isEmpty()) return false
    if (normalizedHost == "accounts.google.com" || normalizedHost.endsWith(".accounts.google.com")) {
        return true
    }
    if (normalizedHost == "gsi.google.com" || normalizedHost == "accounts.youtube.com") {
        return true
    }
    if ((normalizedHost.endsWith(".firebaseapp.com") || normalizedHost.endsWith(".web.app")) &&
        normalizedPath.startsWith("/__/auth/")
    ) {
        return true
    }
    return false
}

/**
 * Pure JVM helper constructing the Media WebView URL:
 * - Linked / Signed in (`isLinked == true` & non-guest `userKey`):
 *   `{baseUrl}/?pairKey={userKey}&pairEmail={email}&pairName={displayName}&fromApk=1`
 *   (preserving any extra share-intent query params).
 * - Guest / Logged out (`isLinked == false`):
 *   `{baseUrl}/?fromApk=1` (stripping any stale auth params).
 */
internal fun buildMediaWebShellUrl(
    baseOrTargetUrl: String,
    isLinked: Boolean,
    userKey: String,
    email: String = "",
    displayName: String = "",
    shareText: String? = null
): String {
    val raw = baseOrTargetUrl.trim().ifEmpty { TeslaMediaServerClient.SERVER_BASE }
    val hashIndex = raw.indexOf('#')
    val withoutHash = if (hashIndex >= 0) raw.substring(0, hashIndex) else raw
    val fragment = if (hashIndex >= 0) raw.substring(hashIndex) else ""

    val queryIndex = withoutHash.indexOf('?')
    val basePart = if (queryIndex >= 0) withoutHash.substring(0, queryIndex) else withoutHash
    val existingQuery = if (queryIndex >= 0) withoutHash.substring(queryIndex + 1) else ""

    val schemeEnd = basePart.indexOf("://").let { if (it >= 0) it + 3 else 0 }
    val pathStart = basePart.indexOf('/', schemeEnd)
    val lastSegment = if (pathStart >= 0) basePart.substringAfterLast('/') else ""
    val isFilePath = pathStart >= 0 && lastSegment.contains('.')
    val normalizedBase = if (basePart.endsWith("/") || isFilePath) basePart else "$basePart/"

    val cleanShare = shareText?.trim().orEmpty()
    val preservedParams = existingQuery
        .split('&')
        .filter { part ->
            if (part.isBlank()) return@filter false
            val key = part.substringBefore('=').trim()
            !key.equals("pairKey", ignoreCase = true) &&
                !key.equals("pairEmail", ignoreCase = true) &&
                !key.equals("pairName", ignoreCase = true) &&
                !key.equals("fromApk", ignoreCase = true) &&
                !(cleanShare.isNotEmpty() && key.equals("share", ignoreCase = true))
        }
        .toMutableList()

    val cleanKey = userKey.trim()
    val effectiveLinked = isLinked &&
        cleanKey.isNotEmpty() &&
        !cleanKey.startsWith("guest_", ignoreCase = true)

    if (effectiveLinked) {
        val cleanEmail = email.trim()
        val cleanName = displayName.trim()
        preservedParams.add("pairKey=${encodeQueryParam(cleanKey)}")
        preservedParams.add("pairEmail=${encodeQueryParam(cleanEmail)}")
        preservedParams.add("pairName=${encodeQueryParam(cleanName)}")
    }
    preservedParams.add("fromApk=1")
    if (cleanShare.isNotEmpty()) {
        preservedParams.add("share=${URLEncoder.encode(cleanShare, "UTF-8")}")
    }

    return "$normalizedBase?${preservedParams.joinToString("&")}$fragment"
}

private val COORDINATES_REGEX = Regex(
    """(?<!\d)-?(?:[1-8]?\d\.\d{2,}|90\.0{2,})\s*,\s*-?(?:1[0-7]\d\.\d{2,}|[1-9]?\d\.\d{2,}|180\.0{2,})(?!\d)"""
)

internal fun classifySmartShare(sharedText: String): SmartShareType {
    val lower = sharedText.trim().lowercase()
    if (lower.isEmpty()) return SmartShareType.OTHER
    if (lower.contains("music.youtube.com")) return SmartShareType.MUSIC
    if (lower.contains("youtube.com") || lower.contains("youtu.be")) return SmartShareType.VIDEO
    val isMapHost = lower.contains("maps.google") ||
        lower.contains("google.com/maps") ||
        lower.contains("maps.app.goo.gl") ||
        lower.contains("goo.gl/maps") ||
        lower.contains("yandex.ru/maps") ||
        lower.contains("yandex.com/maps") ||
        lower.contains("yandex.ge/maps") ||
        lower.contains("yandex.ru/navi") ||
        lower.contains("yandex.com/navi") ||
        lower.contains("yandex.ge/navi") ||
        lower.contains("yandexnavi:") ||
        lower.contains("appmetrica.yandex.com") ||
        lower.contains("ya.cc/") ||
        lower.contains("waze.com") ||
        lower.contains("2gis.")
    if (isMapHost || COORDINATES_REGEX.containsMatchIn(lower)) {
        return SmartShareType.MAP
    }
    return SmartShareType.OTHER
}

internal fun smartShareToastMessage(type: SmartShareType): String? = when (type) {
    SmartShareType.MUSIC -> "🎵 YT Music გაიხსნა მუსიკაში"
    SmartShareType.VIDEO -> "🎬 YouTube გაიგზავნა ვიდეოში"
    SmartShareType.MAP -> "🗺️ მისამართი ჩაისვა რუკაზე"
    SmartShareType.OTHER -> null
}

/**
 * Builds the JS snippet that delivers a shared link directly to `s3xy-firebase-bridge.js` /
 * `auto.html` without reloading the WebView.
 */
internal fun buildSmartShareRouteJs(sharedText: String): String {
    val safeJson = jsStringLiteral(sharedText)
    return """
        (function() {
            if (window.S3XYBridge && typeof window.S3XYBridge.routeSmartLink === 'function') {
                window.S3XYBridge.routeSmartLink($safeJson);
            } else if (typeof window.classifyAndRouteSmartLink === 'function') {
                window.classifyAndRouteSmartLink($safeJson);
            }
        })();
    """.trimIndent()
}

private fun encodeQueryParam(value: String): String {
    if (value.isEmpty()) return ""
    return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

/**
 * Safe JS snippet executed on `onPageFinished` when signed in / linked.
 * Synchronizes `tm_user_key`, `tm_user_email`, `tm_user_name` into `localStorage` and invokes
 * `window.S3XYBridge && window.S3XYBridge.signInUser(userKey, email, displayName)`.
 */
internal fun buildWebViewAccountSyncJs(
    userKey: String,
    email: String,
    displayName: String = ""
): String {
    val cleanKey = userKey.trim()
    val cleanEmail = email.trim()
    val cleanName = displayName.trim()

    val quotedKey = jsStringLiteral(cleanKey)
    val quotedEmail = jsStringLiteral(cleanEmail)
    val quotedName = jsStringLiteral(cleanName)

    val emailStmt = if (cleanEmail.isNotEmpty()) {
        "localStorage.setItem('tm_user_email', $quotedEmail);"
    } else {
        "localStorage.removeItem('tm_user_email');"
    }
    val nameStmt = if (cleanName.isNotEmpty()) {
        "localStorage.setItem('tm_user_name', $quotedName);"
    } else {
        "localStorage.removeItem('tm_user_name');"
    }

    return "(function(){try{" +
        "localStorage.setItem('tm_user_key', $quotedKey);" +
        emailStmt +
        nameStmt +
        "if(window.S3XYBridge&&typeof window.S3XYBridge.signInUser==='function'){" +
        "window.S3XYBridge.signInUser($quotedKey, $quotedEmail, $quotedName);" +
        "}else if(window.S3XYBridge&&typeof window.S3XYBridge.syncFromAccount==='function'){" +
        "window.S3XYBridge.syncFromAccount();" +
        "}" +
        "}catch(e){}})();"
}

/**
 * Safe JS snippet executed when logged out / Guest mode.
 * Clears `tm_user_key`, `tm_user_email`, `tm_user_name`, and `teslamedia_google_auth_v1`
 * from `localStorage`.
 */
internal fun buildWebViewGuestClearJs(): String {
    return "(function(){try{" +
        "var had=localStorage.getItem('tm_user_key')||localStorage.getItem('tm_user_email')||localStorage.getItem('tm_user_name')||localStorage.getItem('teslamedia_google_auth_v1');" +
        "localStorage.removeItem('tm_user_key');" +
        "localStorage.removeItem('tm_user_email');" +
        "localStorage.removeItem('tm_user_name');" +
        "localStorage.removeItem('teslamedia_google_auth_v1');" +
        "if(had&&window.S3XYBridge&&typeof window.S3XYBridge.syncFromAccount==='function'){" +
        "window.S3XYBridge.syncFromAccount();" +
        "}" +
        "}catch(e){}})();"
}

private fun jsStringLiteral(value: String): String {
    val sb = StringBuilder(value.length + 2)
    sb.append('"')
    for (ch in value) {
        when (ch) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '<' -> sb.append("\\u003C")
            '>' -> sb.append("\\u003E")
            '\u2028' -> sb.append("\\u2028")
            '\u2029' -> sb.append("\\u2029")
            else -> sb.append(ch)
        }
    }
    sb.append('"')
    return sb.toString()
}

private fun convertCustomSchemeToHttps(uri: Uri, host: String = TESLAMEDIA_HOST): String {
    val hostPart = uri.host.orEmpty()
    val pathPart = uri.encodedPath.orEmpty()
    val queryPart = uri.encodedQuery?.let { "?$it" }.orEmpty()
    val normalizedPath = buildString {
        if (hostPart.isNotEmpty()) append('/').append(hostPart)
        append(pathPart)
    }.ifEmpty { "/" }
    return "https://$host$normalizedPath$queryPart"
}
