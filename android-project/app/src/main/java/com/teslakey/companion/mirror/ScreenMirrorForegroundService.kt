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
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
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
 * Foreground service (mediaProjection) capturing the phone screen via MediaProjection +
 * VirtualDisplay + ImageReader (RGBA_8888), scaling proportionally to ~540px short side
 * (portrait or landscape), compressing to JPEG (quality 65), and streaming frames at ~14 FPS
 * with drop-on-busy backpressure (`AtomicBoolean isUploading`).
 */
class ScreenMirrorForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isUploading = AtomicBoolean(false)
    private val stopNotified = AtomicBoolean(false)

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var heartbeatJob: Job? = null

    @Volatile
    private var captureWidth: Int = 540

    @Volatile
    private var captureHeight: Int = 960

    @Volatile
    private var lastFrameSentAtMs: Long = 0L

    @Volatile
    private var activeUserKey: String = ""

    @Volatile
    private var activeServerBase: String = TeslaMediaServerClient.SERVER_BASE

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stopMirroringAndSelf()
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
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
            stopMirroringAndSelf()
            return START_NOT_STICKY
        }

        val container = (applicationContext as? TeslaMediaApplication)?.container
        val cfg = container?.prefsRepository?.loadBridgeConfig()
        activeUserKey = cfg?.userKey?.trim().orEmpty()
        activeServerBase = cfg?.serverBaseUrl?.trim()?.ifBlank { TeslaMediaServerClient.SERVER_BASE }
            ?: TeslaMediaServerClient.SERVER_BASE

        if (activeUserKey.isEmpty()) {
            stopMirroringAndSelf()
            return START_NOT_STICKY
        }

        stopNotified.set(false)
        startCapturePipeline(resultCode, resultData)
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val projection = mediaProjection ?: return
        val handler = captureHandler ?: return
        handler.post {
            val (screenW, screenH, densityDpi) = getRealScreenMetrics()
            val scaled = MirrorProtocol.computeScaledDimensions(screenW, screenH)
            if (scaled.width != captureWidth || scaled.height != captureHeight) {
                recreateVirtualDisplay(projection, scaled.width, scaled.height, densityDpi, handler)
                MirrorStateHolder.setMirroring(true, scaled.width, scaled.height)
                pushMirrorStateNow(active = true, width = scaled.width, height = scaled.height)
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
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startCapturePipeline(resultCode: Int, resultData: Intent) {
        releaseCapturePipeline()

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = runCatching { manager?.getMediaProjection(resultCode, resultData) }.getOrNull()
        if (projection == null) {
            stopMirroringAndSelf()
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("S3xyMirrorCapture").apply { start() }
        captureThread = thread
        val handler = Handler(thread.looper)
        captureHandler = handler

        // Android 14+ (API 34+) requires registering a MediaProjection.Callback BEFORE createVirtualDisplay
        runCatching { projection.registerCallback(projectionCallback, handler) }

        val (screenW, screenH, densityDpi) = getRealScreenMetrics()
        val scaled = MirrorProtocol.computeScaledDimensions(screenW, screenH)
        recreateVirtualDisplay(projection, scaled.width, scaled.height, densityDpi, handler)

        MirrorStateHolder.setMirroring(true, scaled.width, scaled.height)
        MirrorStateHolder.requestTileSync(this)
        startHeartbeatLoop()
    }

    private fun recreateVirtualDisplay(
        projection: MediaProjection,
        width: Int,
        height: Int,
        densityDpi: Int,
        handler: Handler
    ) {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { imageReader?.close() }
        imageReader = null

        captureWidth = width
        captureHeight = height

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r ->
            onImageAvailable(r, width, height)
        }, handler)
        imageReader = reader

        virtualDisplay = runCatching {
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
        }.getOrNull()

        if (virtualDisplay == null) {
            stopMirroringAndSelf()
        }
    }

    private fun onImageAvailable(reader: ImageReader, width: Int, height: Int) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        var handoffToUploader = false
        try {
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastFrameSentAtMs < MirrorProtocol.MIN_FRAME_INTERVAL_MS) {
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
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * width
            val paddedWidth = width + if (pixelStride > 0) rowPadding / pixelStride else 0

            val rawBitmap = Bitmap.createBitmap(
                paddedWidth.coerceAtLeast(width),
                height,
                Bitmap.Config.ARGB_8888
            )
            rawBitmap.copyPixelsFromBuffer(buffer)

            val finalBitmap = if (paddedWidth > width) {
                Bitmap.createBitmap(rawBitmap, 0, 0, width, height).also {
                    rawBitmap.recycle()
                }
            } else {
                rawBitmap
            }

            val baos = ByteArrayOutputStream(32 * 1024)
            finalBitmap.compress(Bitmap.CompressFormat.JPEG, MirrorProtocol.DEFAULT_JPEG_QUALITY, baos)
            finalBitmap.recycle()
            val jpegBytes = baos.toByteArray()

            if (jpegBytes.isEmpty()) {
                isUploading.set(false)
                return
            }

            lastFrameSentAtMs = nowMs
            val userKey = activeUserKey
            val serverBase = activeServerBase
            val container = (applicationContext as? TeslaMediaApplication)?.container
            if (container == null || userKey.isEmpty()) {
                isUploading.set(false)
                return
            }

            handoffToUploader = true
            serviceScope.launch(Dispatchers.IO) {
                try {
                    container.serverClient.postMirrorFrame(
                        userKey = userKey,
                        width = width,
                        height = height,
                        jpegBytes = jpegBytes,
                        serverBase = serverBase
                    )
                } catch (_: Throwable) {
                    // Best-effort real-time frame push; never crash capture loop
                } finally {
                    isUploading.set(false)
                }
            }
        } catch (_: Throwable) {
            if (!handoffToUploader) {
                isUploading.set(false)
            }
        } finally {
            runCatching { image.close() }
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                val userKey = activeUserKey
                val container = (applicationContext as? TeslaMediaApplication)?.container
                if (container != null && userKey.isNotEmpty()) {
                    runCatching {
                        container.serverClient.updateMirrorState(
                            userKey = userKey,
                            active = true,
                            width = captureWidth,
                            height = captureHeight,
                            updatedAt = System.currentTimeMillis()
                        )
                    }
                }
                delay(MirrorProtocol.HEARTBEAT_INTERVAL_MS)
            }
        }
    }

    private fun pushMirrorStateNow(active: Boolean, width: Int?, height: Int?) {
        val userKey = activeUserKey
        val container = (applicationContext as? TeslaMediaApplication)?.container ?: return
        if (userKey.isEmpty()) return
        container.appScope.launch(Dispatchers.IO) {
            runCatching {
                container.serverClient.updateMirrorState(
                    userKey = userKey,
                    active = active,
                    width = width,
                    height = height,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }
    }

    private fun stopMirroringAndSelf() {
        releaseCapturePipeline()
        notifyStopOnce()
        MirrorStateHolder.setMirroring(false)
        MirrorStateHolder.requestTileSync(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun notifyStopOnce() {
        if (!stopNotified.compareAndSet(false, true)) return
        val app = applicationContext as? TeslaMediaApplication ?: return
        val container = app.container
        val userKey = activeUserKey.ifBlank { container.prefsRepository.loadBridgeConfig().userKey.trim() }
        val serverBase = activeServerBase
        if (userKey.isEmpty()) return

        container.appScope.launch(Dispatchers.IO) {
            runCatching { container.serverClient.postMirrorStop(userKey = userKey, serverBase = serverBase) }
            runCatching { container.serverClient.updateMirrorState(userKey = userKey, active = false) }
        }
    }

    private fun releaseCapturePipeline() {
        heartbeatJob?.cancel()
        heartbeatJob = null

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

        val thread = captureThread
        captureThread = null
        captureHandler = null
        runCatching { thread?.quitSafely() }
        isUploading.set(false)
    }

    private fun getRealScreenMetrics(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.densityDpi.coerceAtLeast(DisplayMetrics.DENSITY_DEFAULT)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Triple(bounds.width().coerceAtLeast(2), bounds.height().coerceAtLeast(2), density)
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay?.getRealMetrics(dm)
            val w = if (dm.widthPixels > 0) dm.widthPixels else resources.displayMetrics.widthPixels
            val h = if (dm.heightPixels > 0) dm.heightPixels else resources.displayMetrics.heightPixels
            val d = if (dm.densityDpi > 0) dm.densityDpi else density
            Triple(w.coerceAtLeast(2), h.coerceAtLeast(2), d)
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
        private const val CHANNEL_ID = "s3xy_mirror_silent_v1"
        private const val NOTIFICATION_ID = 2120
        private const val VIRTUAL_DISPLAY_NAME = "S3XYMirrorDisplay"

        const val ACTION_START = "com.teslakey.companion.mirror.ACTION_START"
        const val ACTION_STOP = "com.teslakey.companion.mirror.ACTION_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
    }
}
