package com.teslakey.companion.ble

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R
import com.teslakey.companion.TeslaMediaApplication
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.widget.S3xyDriveWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service (connectedDevice) maintaining BLE presence, 20s background telemetry
 * polling, screen-on immediate refresh, widget sync, and encrypted TeslaMedia server uploads
 * even when the app is minimized or the screen is off.
 */
class TeslaBleForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var backgroundPollJob: Job? = null
    private var screenOnReceiver: BroadcastReceiver? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            stopSelf()
            return
        }

        registerScreenOnReceiver()
        val container = (applicationContext as? TeslaMediaApplication)?.container
        container?.remoteCommandPoller?.start()
        container?.youtubeStreamResolver?.start()
        container?.bleEngine?.ensureProximityMonitorRunning()
        startBackgroundPollLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val container = (applicationContext as? TeslaMediaApplication)?.container
        container?.remoteCommandPoller?.start()
        container?.youtubeStreamResolver?.start()
        container?.bleEngine?.ensureProximityMonitorRunning()
        if (backgroundPollJob?.isActive != true) {
            startBackgroundPollLoop()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        screenOnReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenOnReceiver = null
        backgroundPollJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerScreenOnReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_SCREEN_ON) {
                    serviceScope.launch {
                        runSingleBackgroundSyncCycle()
                    }
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_ON)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(receiver, filter)
            }
            screenOnReceiver = receiver
        }
    }

    private fun startBackgroundPollLoop() {
        backgroundPollJob?.cancel()
        backgroundPollJob = serviceScope.launch {
            delay(INITIAL_POLL_DELAY_MS)
            while (isActive) {
                runSingleBackgroundSyncCycle()
                delay(BACKGROUND_POLL_INTERVAL_MS)
            }
        }
    }

    private suspend fun runSingleBackgroundSyncCycle() {
        val container = (applicationContext as? TeslaMediaApplication)?.container ?: return
        val cfg = container.prefsRepository.loadBridgeConfig()
        container.bleEngine.setPassiveProximityEnabled(cfg.passivePhoneKeyEnabled)
        container.bleEngine.setBackgroundTelemetrySyncEnabled(cfg.uploadTelemetryEnabled)
        if (cfg.passivePhoneKeyEnabled && cfg.bleEnabled) {
            container.bleEngine.ensureProximityMonitorRunning()
        }
        if (!shouldRunBackgroundSync(
                bleEnabled = container.bleEngine.bleEnabled.value && cfg.bleEnabled,
                passivePhoneKeyEnabled = cfg.passivePhoneKeyEnabled,
                uploadTelemetryEnabled = cfg.uploadTelemetryEnabled
            )
        ) {
            return
        }

        val wakeLock = runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire(POLL_WAKE_LOCK_TIMEOUT_MS)
            }
        }.getOrNull()

        try {
            container.bleEngine.pollSilentlyIfConnected()
            container.uploader.flushIfPending()
            S3xyDriveWidgetProvider.syncFromEngine(applicationContext, container.bleEngine)
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_notification_title),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.service_notification_text)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setSmallIcon(R.drawable.ic_teslamedia_notification)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "teslamedia_connected_device"
        private const val NOTIFICATION_ID = 2110
        private const val INITIAL_POLL_DELAY_MS = 3_000L
        private const val BACKGROUND_POLL_INTERVAL_MS = 20_000L
        private const val POLL_WAKE_LOCK_TIMEOUT_MS = 15_000L
        private const val WAKE_LOCK_TAG = "s3xydrive:ble_background_poll"
        const val ACTION_STOP = "com.teslakey.companion.action.STOP_SERVICE"

        internal fun shouldRunBackgroundSync(
            bleEnabled: Boolean,
            passivePhoneKeyEnabled: Boolean,
            uploadTelemetryEnabled: Boolean
        ): Boolean = bleEnabled && (passivePhoneKeyEnabled || uploadTelemetryEnabled)
    }
}
