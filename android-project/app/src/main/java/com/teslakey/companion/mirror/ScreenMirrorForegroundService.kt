package com.teslakey.companion.mirror

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R
import com.teslakey.companion.TeslaMediaApplication
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.server.TeslaMediaServerClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service (`mediaProjection`) capturing the phone screen via MediaProjection +
 * VirtualDisplay + ImageReader (RGBA_8888), scaling proportionally to ~540px short side
 * (portrait or landscape), compressing to JPEG (quality 65), and streaming frames at ~14 FPS
 * with drop-on-busy backpressure (`AtomicBoolean isUploading`).
 *
 * Strictly enforces all Android 14/15 (Samsung One UI 6/7) MediaProjection requirements:
 * 1. Calls `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` BEFORE
 *    calling `MediaProjectionManager.getMediaProjection(resultCode, resultData)`.
 * 2. Registers `MediaProjection.Callback` (handling `onStop`, `onCapturedContentResize`, and
 *    `onCapturedContentVisibilityChanged`) BEFORE calling `createVirtualDisplay(...)`.
 * 3. Never calls `createVirtualDisplay(...)` more than once per MediaProjection token; handles
 *    orientation & content resize changes via `virtualDisplay.resize(...)` + `setSurface(...)`.
 * 4. Keeps the Tesla browser live even on static screens by re-sending the latest encoded JPEG
 *    every 1s when SurfaceFlinger is idle.
 */
class ScreenMirrorForegroundService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isUploading = AtomicBoolean(false)
    private val stopNotified = AtomicBoolean(false)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var heartbeatJob: Job? = null
    private var staticKeepAliveJob: Job? = null

    @Volatile
    private var captureWidth: Int = 540

    @Volatile
    private var captureHeight: Int = 960

    @Volatile
    private var lastFrameSentAtMs: Long = 0L

    @Volatile
    private var lastEncodedJpeg: ByteArray? = null

    @Volatile
    private var activeUserKey: String = ""

    @Volatile
    private var activeDeviceId: String = ""

    private val pipelineLock = Any()

    @Volatile
    private var activeServerBase: String = TeslaMediaServerClient.SERVER_BASE

    @Volatile
    private var activeMirrorToken: String = ""

    @Volatile
    private var isContentVisible: Boolean = true

    @Volatile
    private var loggedFirstFrameUpload: Boolean = false

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection stopped by system/user")
            mainHandler.post { stopMirroringAndSelf() }
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width <= 0 || height <= 0) return
            val handler = captureHandler ?: return
            handler.post {
                val (_, _, densityDpi) = getRealScreenMetrics()
                val scaled = MirrorProtocol.computeScaledDimensions(width, height)
                if (scaled.width != captureWidth || scaled.height != captureHeight) {
                    resizeVirtualDisplaySafely(scaled.width, scaled.height, densityDpi, handler)
                }
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            isContentVisible = isVisible
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMirroringAndSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground(mediaProjection) failed", e)
            MirrorStateHolder.markServiceStartAttemptFinished(e.message ?: "Foreground service denied")
            stopMirroringAndSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (intent == null) {
            null
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            Log.e(TAG, "Missing MediaProjection resultCode/resultData")
            MirrorStateHolder.markServiceStartAttemptFinished("Missing screen capture consent")
            stopMirroringAndSelf()
            return START_NOT_STICKY
        }

        val container = (applicationContext as? TeslaMediaApplication)?.container
        val cfg = container?.prefsRepository?.loadBridgeConfig()
        activeUserKey = cfg?.userKey?.trim().orEmpty()
        activeDeviceId = cfg?.deviceId?.trim().orEmpty()
        activeServerBase = resolveServerBaseUrl(cfg?.serverBaseUrl)
        activeMirrorToken = MirrorProtocol.generateSessionToken()

        if (activeUserKey.isEmpty()) {
            Log.e(TAG, "Cannot start mirroring: userKey is blank")
            MirrorStateHolder.markServiceStartAttemptFinished("Account not linked")
            stopMirroringAndSelf()
            return START_NOT_STICKY
        }

        stopNotified.set(false)
        loggedFirstFrameUpload = false
        isContentVisible = true
        lastFrameSentAtMs = 0L
        lastEncodedJpeg = null
        MirrorStateHolder.resetFramesSent()
        startCapturePipeline(resultCode, resultData)
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (mediaProjection == null || virtualDisplay == null) return
        val handler = captureHandler ?: return
        handler.post {
            val (screenW, screenH, densityDpi) = getRealScreenMetrics()
            val scaled = MirrorProtocol.computeScaledDimensions(screenW, screenH)
            if (scaled.width != captureWidth || scaled.height != captureHeight) {
                resizeVirtualDisplaySafely(scaled.width, scaled.height, densityDpi, handler)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseCapturePipeline()
        notifyStopOnce()
        MirrorStateHolder.setMirroring(false)
        MirrorStateHolder.requestTileSync(this)
        heartbeatJob?.cancel()
        heartbeatJob = null
        staticKeepAliveJob?.cancel()
        staticKeepAliveJob = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startCapturePipeline(resultCode: Int, resultData: Intent) {
        releaseCapturePipeline()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = try {
            manager?.getMediaProjection(resultCode, resultData)
        } catch (e: Exception) {
            Log.e(TAG, "getMediaProjection failed", e)
            MirrorStateHolder.markServiceStartAttemptFinished(e.message ?: "getMediaProjection failed")
            stopMirroringAndSelf()
            return
        }
        if (projection == null) {
            MirrorStateHolder.markServiceStartAttemptFinished("MediaProjection returned null")
            stopMirroringAndSelf()
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("S3xyMirrorCapture").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        // Mandatory on Android 14/15 (API 34+): register MediaProjection.Callback BEFORE createVirtualDisplay
        try {
            projection.registerCallback(projectionCallback, handler)
        } catch (e: Exception) {
            Log.e(TAG, "registerCallback failed", e)
            MirrorStateHolder.markServiceStartAttemptFinished(e.message ?: "Callback registration failed")
            stopMirroringAndSelf()
            return
        }

        val (screenW, screenH, densityDpi) = getRealScreenMetrics()
        val scaled = MirrorProtocol.computeScaledDimensions(screenW, screenH)
        val created = createInitialVirtualDisplay(projection, scaled.width, scaled.height, densityDpi, handler)
        if (!created) {
            MirrorStateHolder.markServiceStartAttemptFinished("VirtualDisplay creation failed")
            stopMirroringAndSelf()
            return
        }

        Log.i(TAG, "S3XY Mirror started: ${scaled.width}x${scaled.height} -> $activeServerBase (userKey=$activeUserKey, deviceId=$activeDeviceId)")
        MirrorStateHolder.setMirrorProjectionRunning(true)
        MirrorStateHolder.setMirroring(true, scaled.width, scaled.height)
        MirrorStateHolder.markServiceStartAttemptFinished(null)
        MirrorStateHolder.requestTileSync(this)
        startHeartbeatLoop()
        startStaticKeepAliveLoop()
    }

    private fun createInitialVirtualDisplay(
        projection: MediaProjection,
        width: Int,
        height: Int,
        densityDpi: Int,
        handler: Handler
    ): Boolean = synchronized(pipelineLock) {
        captureWidth = width
        captureHeight = height

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, IMAGE_READER_MAX_IMAGES)
        reader.setOnImageAvailableListener({ r ->
            onImageAvailable(r, width, height)
        }, handler)
        imageReader = reader

        val display = try {
            projection.createVirtualDisplay(
                VIRTUAL_DISPLAY_NAME,
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )
        } catch (e: Exception) {
            Log.e(TAG, "createVirtualDisplay failed", e)
            null
        }
        virtualDisplay = display
        display != null
    }

    /**
     * Resizes the active VirtualDisplay in place (`resize` + `setSurface`) WITHOUT calling
     * `projection.createVirtualDisplay(...)` again, which is forbidden on Android 14/15 single-use tokens.
     */
    private fun resizeVirtualDisplaySafely(
        newWidth: Int,
        newHeight: Int,
        densityDpi: Int,
        handler: Handler
    ) {
        synchronized(pipelineLock) {
            val display = virtualDisplay ?: return
            val oldReader = imageReader

            captureWidth = newWidth
            captureHeight = newHeight
            lastEncodedJpeg = null

            val newReader = ImageReader.newInstance(newWidth, newHeight, PixelFormat.RGBA_8888, IMAGE_READER_MAX_IMAGES)
            newReader.setOnImageAvailableListener({ r ->
                onImageAvailable(r, newWidth, newHeight)
            }, handler)
            imageReader = newReader

            runCatching {
                display.resize(newWidth, newHeight, densityDpi)
                display.surface = newReader.surface
            }.onFailure { e ->
                Log.e(TAG, "VirtualDisplay resize/setSurface failed", e)
            }

            if (oldReader != null) {
                runCatching { oldReader.setOnImageAvailableListener(null, null) }
                runCatching { oldReader.close() }
            }
        }

        MirrorStateHolder.setMirroring(true, newWidth, newHeight)
        pushMirrorStateNow(active = true, width = newWidth, height = newHeight)
    }

    private fun onImageAvailable(reader: ImageReader, width: Int, height: Int) {
        val image = synchronized(pipelineLock) {
            if (imageReader !== reader) return
            runCatching { reader.acquireLatestImage() }.getOrNull()
        } ?: return
        var handoffToUploader = false
        var rawBitmap: Bitmap? = null
        var finalBitmap: Bitmap? = null
        try {
            if (!isContentVisible) return
            val nowMs = System.currentTimeMillis()
            if (lastFrameSentAtMs > 0L && nowMs - lastFrameSentAtMs < MirrorProtocol.MIN_FRAME_INTERVAL_MS) {
                return
            }
            // Drop frame immediately if previous HTTP POST is still in progress (zero queue buildup)
            if (!isUploading.compareAndSet(false, true)) {
                return
            }

            val plane = image.planes.firstOrNull()
            if (plane == null) {
                isUploading.set(false)
                return
            }
            val buffer = plane.buffer
            buffer.rewind()
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedWidth = width + if (pixelStride > 0) rowPadding / pixelStride else 0

            rawBitmap = Bitmap.createBitmap(
                paddedWidth.coerceAtLeast(width),
                height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(buffer)

            finalBitmap = if (paddedWidth > width) {
                Bitmap.createBitmap(rawBitmap, 0, 0, width, height)
            } else {
                rawBitmap
            }

            val baos = ByteArrayOutputStream(32 * 1024)
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, MirrorProtocol.DEFAULT_JPEG_QUALITY, baos)
            val jpegBytes = baos.toByteArray()

            if (jpegBytes.isEmpty()) {
                isUploading.set(false)
                return
            }

            lastEncodedJpeg = jpegBytes
            lastFrameSentAtMs = nowMs
            handoffToUploader = dispatchFrameUpload(width, height, jpegBytes)
            if (!handoffToUploader) {
                isUploading.set(false)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Frame capture/encode error: ${t.message}")
            if (!handoffToUploader) {
                isUploading.set(false)
            }
        } finally {
            if (finalBitmap != null && finalBitmap !== rawBitmap && !finalBitmap.isRecycled) {
                runCatching { finalBitmap.recycle() }
            }
            if (rawBitmap != null && !rawBitmap.isRecycled) {
                runCatching { rawBitmap.recycle() }
            }
            runCatching { image.close() }
        }
    }

    private fun dispatchFrameUpload(width: Int, height: Int, jpegBytes: ByteArray): Boolean {
        val userKey = activeUserKey
        val serverBase = activeServerBase
        val token = activeMirrorToken
        val container = (applicationContext as? TeslaMediaApplication)?.container
        if (container == null || userKey.isEmpty() || token.isEmpty()) {
            return false
        }
        serviceScope.launch(Dispatchers.IO) {
            try {
                val ok = container.serverClient.postMirrorFrame(
                    userKey = userKey,
                    width = width,
                    height = height,
                    jpegBytes = jpegBytes,
                    serverBase = serverBase,
                    mirrorToken = token
                )
                if (ok) {
                    MirrorStateHolder.incrementFramesSent()
                }
                if (!loggedFirstFrameUpload) {
                    loggedFirstFrameUpload = true
                    Log.i(TAG, "First mirror frame upload ok=$ok (${jpegBytes.size} bytes, ${width}x${height})")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Mirror frame upload error: ${t.message}")
            } finally {
                isUploading.set(false)
            }
        }
        return true
    }

    /**
     * SurfaceFlinger only notifies ImageReader when pixels change. Re-sending the latest
     * encoded JPEG once per second while static ensures the Tesla browser always has a fresh frame.
     */
    private fun startStaticKeepAliveLoop() {
        staticKeepAliveJob?.cancel()
        staticKeepAliveJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(STATIC_KEEPALIVE_INTERVAL_MS)
                val cached = lastEncodedJpeg ?: continue
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastFrameSentAtMs >= STATIC_KEEPALIVE_INTERVAL_MS && isUploading.compareAndSet(false, true)) {
                    lastFrameSentAtMs = nowMs
                    if (!dispatchFrameUpload(captureWidth, captureHeight, cached)) {
                        isUploading.set(false)
                    }
                }
            }
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                val userKey = activeUserKey
                val deviceId = activeDeviceId
                val token = activeMirrorToken
                val container = (applicationContext as? TeslaMediaApplication)?.container
                if (container != null && userKey.isNotEmpty() && token.isNotEmpty()) {
                    runCatching {
                        container.serverClient.updateMirrorState(
                            userKey = userKey,
                            active = true,
                            width = captureWidth,
                            height = captureHeight,
                            updatedAt = System.currentTimeMillis(),
                            deviceId = deviceId.ifEmpty { null },
                            token = token
                        )
                    }
                }
                delay(MirrorProtocol.HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private fun pushMirrorStateNow(active: Boolean, width: Int?, height: Int?) {
        val userKey = activeUserKey
        val deviceId = activeDeviceId
        val token = activeMirrorToken
        val container = (applicationContext as? TeslaMediaApplication)?.container ?: return
        if (userKey.isEmpty()) return
        MirrorStateHolder.mirrorScope.launch {
            runCatching {
                container.serverClient.updateMirrorState(
                    userKey = userKey,
                    active = active,
                    width = width,
                    height = height,
                    updatedAt = System.currentTimeMillis(),
                    deviceId = if (active) deviceId.ifEmpty { null } else null,
                    token = if (active) token.ifEmpty { null } else null
                )
            }
        }
    }

    private fun stopMirroringAndSelf() {
        releaseCapturePipeline()
        notifyStopOnce()
        MirrorStateHolder.setMirroring(false)
        MirrorStateHolder.requestTileSync(this)
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun notifyStopOnce() {
        if (!stopNotified.compareAndSet(false, true)) return
        val app = applicationContext as? TeslaMediaApplication ?: return
        val container = app.container
        val userKey = activeUserKey.ifBlank { container.prefsRepository.loadBridgeConfig().userKey.trim() }
        val serverBase = activeServerBase
        val token = activeMirrorToken
        activeMirrorToken = ""
        if (userKey.isEmpty()) return

        MirrorStateHolder.mirrorScope.launch {
            runCatching {
                container.serverClient.postMirrorStop(
                    userKey = userKey,
                    serverBase = serverBase,
                    mirrorToken = token
                )
            }
            runCatching { container.serverClient.updateMirrorState(userKey = userKey, active = false) }
        }
    }

    private fun releaseCapturePipeline() {
        MirrorStateHolder.setMirrorProjectionRunning(false)
        heartbeatJob?.cancel()
        heartbeatJob = null
        staticKeepAliveJob?.cancel()
        staticKeepAliveJob = null

        val thread: HandlerThread?
        synchronized(pipelineLock) {
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null

            runCatching { imageReader?.setOnImageAvailableListener(null, null) }
            runCatching { imageReader?.close() }
            imageReader = null

            val projection = mediaProjection
            mediaProjection = null
            if (projection != null) {
                runCatching { projection.unregisterCallback(projectionCallback) }
                runCatching { projection.stop() }
            }

            thread = captureThread
            captureThread = null
            captureHandler = null
        }
        runCatching { thread?.quitSafely() }
        lastEncodedJpeg = null
        isUploading.set(false)
    }

    private fun getRealScreenMetrics(): Triple<Int, Int, Int> {
        val resDm = resources.displayMetrics
        val fallbackDensity = resDm.densityDpi.coerceAtLeast(DisplayMetrics.DENSITY_DEFAULT)
        val dm = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
        if (display != null) {
            val mode = display.mode
            if (mode != null && mode.physicalWidth > 0 && mode.physicalHeight > 0) {
                val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                val shortSide = minOf(mode.physicalWidth, mode.physicalHeight)
                val longSide = maxOf(mode.physicalWidth, mode.physicalHeight)
                val w = if (isLandscape) longSide else shortSide
                val h = if (isLandscape) shortSide else longSide
                return Triple(w.coerceAtLeast(2), h.coerceAtLeast(2), fallbackDensity)
            }
        }
        return Triple(
            resDm.widthPixels.coerceAtLeast(2),
            resDm.heightPixels.coerceAtLeast(2),
            fallbackDensity
        )
    }

    private fun resolveServerBaseUrl(raw: String?): String {
        val trimmed = raw?.trim().orEmpty().trimEnd('/')
        return if (trimmed.startsWith("https://")) {
            trimmed
        } else {
            TeslaMediaServerClient.SERVER_BASE
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.mirror_notification_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = getString(R.string.mirror_notification_text)
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, ScreenMirrorForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.mirror_notification_title))
            .setContentText(getString(R.string.mirror_notification_text))
            .setSmallIcon(R.drawable.ic_mirror_tile)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.mirror_stop_action), stopPending)
            .build()
    }

    companion object {
        private const val TAG = "S3xyMirror"
        private const val CHANNEL_ID = "s3xy_mirror_silent_v1"
        internal const val NOTIFICATION_ID = 2002
        private const val VIRTUAL_DISPLAY_NAME = "S3XYMirrorDisplay"
        private const val IMAGE_READER_MAX_IMAGES = 3
        private const val STATIC_KEEPALIVE_INTERVAL_MS = 1_000L

        const val ACTION_START = "com.teslakey.companion.mirror.ACTION_START"
        const val ACTION_STOP = "com.teslakey.companion.mirror.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
    }
}
