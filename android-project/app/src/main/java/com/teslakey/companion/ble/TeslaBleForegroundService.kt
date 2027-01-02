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
import com.teslakey.companion.server.CarGatewayManager
import com.teslakey.companion.widget.S3xyDriveWidgetProvider
import io.github.teslablecontrol.ble.BlePermissions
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
        val container = (applicationContext as? TeslaMediaApplication)?.container
        val cfg = container?.prefsRepository?.loadBridgeConfig()
        if (!startOrUpdateForeground(cfg?.isCarGatewayMode == true)) {
            isServiceRunning = false
            stopSelf()
            return
        }
        isServiceRunning = true

        registerScreenOnReceiver()
        // Pre-load ECDSA P-256 PrivateKey, public key bytes, and VCSEC SessionInfo counter in RAM
        container?.bleEngine?.preloadCryptoAndSessionInRam()
        container?.remoteCommandPoller?.start()
        container?.carGatewayManager?.syncWithConfig()
        container?.webRtcLiveStreamer?.start()
        if (cfg?.isCarGatewayMode != true && cfg?.bleEnabled == true && (cfg.passivePhoneKeyEnabled || cfg.uploadTelemetryEnabled)) {
            container?.bleEngine?.ensurePersistentBackgroundGatt()
            if (cfg.passivePhoneKeyEnabled) {
                container?.bleEngine?.ensureProximityMonitorRunning()
            }
        }
        startBackgroundPollLoop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val container = (applicationContext as? TeslaMediaApplication)?.container
        val cfg = container?.prefsRepository?.loadBridgeConfig()
        startOrUpdateForeground(cfg?.isCarGatewayMode == true)
        container?.bleEngine?.preloadCryptoAndSessionInRam()
        container?.remoteCommandPoller?.start()
        container?.carGatewayManager?.syncWithConfig()
        container?.webRtcLiveStreamer?.start()
        if (cfg?.isCarGatewayMode != true && cfg?.bleEnabled == true && (cfg.passivePhoneKeyEnabled || cfg.uploadTelemetryEnabled)) {
            container?.bleEngine?.ensurePersistentBackgroundGatt()
            if (cfg.passivePhoneKeyEnabled) {
                container?.bleEngine?.ensureProximityMonitorRunning()
            }
        }
        if (backgroundPollJob?.isActive != true) {
            startBackgroundPollLoop()
        }
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        isServiceRunning = false
        backgroundPollJob?.cancel()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        stopSelf(startId)
    }

    private fun startOrUpdateForeground(wantsLocation: Boolean): Boolean {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return runCatching { startForeground(NOTIFICATION_ID, notification) }.isSuccess
        }
        val canConnect = BlePermissions.canConnect(this)
        val hasFineLoc = CarGatewayManager.hasLocationPermission(this)
        val baseType = if (canConnect) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        }
        val desiredType = if (wantsLocation && hasFineLoc) {
            baseType or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            baseType
        }
        return runCatching {
            startForeground(NOTIFICATION_ID, notification, desiredType)
        }.recoverCatching {
            // Fallback without location if background location restriction rejects LOCATION FGS type
            startForeground(NOTIFICATION_ID, notification, baseType)
        }.isSuccess
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isServiceRunning = false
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
                    val container = (applicationContext as? TeslaMediaApplication)?.container ?: return
                    val cfg = container.prefsRepository.loadBridgeConfig()
                    if (!cfg.isCarGatewayMode && !cfg.passivePhoneKeyEnabled && !cfg.uploadTelemetryEnabled) return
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
        container.remoteCommandPoller.start()
        container.bleEngine.setCarGatewayMode(cfg.isCarGatewayMode)
        container.bleEngine.setPassiveProximityEnabled(cfg.passivePhoneKeyEnabled)
        container.bleEngine.setBackgroundTelemetrySyncEnabled(cfg.uploadTelemetryEnabled)

        val now = System.currentTimeMillis()
        val hasFleetToken = container.prefsRepository.hasTeslaApiToken()

        // In Car Gateway Mode, NEVER maintain persistent BLE or proximity monitor (Walk-Away Lock safety!)
        if (cfg.isCarGatewayMode) {
            container.carGatewayManager.start()
            if (cfg.uploadTelemetryEnabled && hasFleetToken && (now - lastFleetBgSyncMs >= FLEET_BG_SYNC_INTERVAL_MS)) {
                lastFleetBgSyncMs = now
                runCatching { container.fleetTokenClient.fetchLiveTelemetry() }
            }
            return
        }

        val shouldPollBleTelemetry = container.bleEngine.bleEnabled.value &&
            cfg.bleEnabled &&
            (cfg.passivePhoneKeyEnabled || cfg.uploadTelemetryEnabled)

        val wakeLock = if (shouldPollBleTelemetry || (cfg.uploadTelemetryEnabled && hasFleetToken)) {
            runCatching {
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)?.apply {
                    setReferenceCounted(false)
                    acquire(POLL_WAKE_LOCK_TIMEOUT_MS)
                }
            }.getOrNull()
        } else null

        try {
            if (shouldPollBleTelemetry) {
                container.bleEngine.ensurePersistentBackgroundGatt()
                // STRICT: ONLY start proximity auto-lock/unlock monitor if explicitly enabled by user
                if (cfg.passivePhoneKeyEnabled) {
                    container.bleEngine.ensureProximityMonitorRunning()
                }
                container.bleEngine.pollSilentlyIfConnected()
                container.uploader.flushIfPending()
                S3xyDriveWidgetProvider.syncFromEngine(applicationContext, container.bleEngine)
            }

            // Sleep-safe Tesla Fleet API background telemetry fallback (never wakes a sleeping car)
            // Uses infotainment timestamp (charge/climate/drive), NOT body closure pings, so auto-locked
            // driving or body-only BLE replies never mask stale battery/climate telemetry.
            val bleInfotainmentAt = container.bleEngine.lastInfotainmentEpochMs.value ?: 0L
            val bleIsFresh = container.bleEngine.connectionState.value == BleConnectionState.CONNECTED &&
                bleInfotainmentAt > 0L &&
                (now - bleInfotainmentAt < FLEET_BG_SYNC_INTERVAL_MS)
            if (cfg.uploadTelemetryEnabled && hasFleetToken && !bleIsFresh && (now - lastFleetBgSyncMs >= FLEET_BG_SYNC_INTERVAL_MS)) {
                lastFleetBgSyncMs = now
                runCatching { container.fleetTokenClient.fetchLiveTelemetry() }
            }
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
        // Remove the legacy channel so existing installs immediately pick up setShowBadge(false) and IMPORTANCE_MIN
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.service_notification_channel_name),
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = getString(R.string.service_notification_text)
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
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setNumber(0)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(pendingIntent)
            .build()
    }

    companion object {
        private const val LEGACY_CHANNEL_ID = "teslamedia_connected_device"
        private const val CHANNEL_ID = "teslamedia_connected_device_silent_v2"
        internal const val NOTIFICATION_ID = 1001
        private const val INITIAL_POLL_DELAY_MS = 3_000L
        private const val BACKGROUND_POLL_INTERVAL_MS = 20_000L
        private const val FLEET_BG_SYNC_INTERVAL_MS = 60_000L
        private const val POLL_WAKE_LOCK_TIMEOUT_MS = 15_000L
        private const val WAKE_LOCK_TAG = "s3xydrive:ble_background_poll"
        const val ACTION_STOP = "com.teslakey.companion.action.STOP_SERVICE"

        @Volatile
        internal var isServiceRunning: Boolean = false

        @Volatile
        private var lastFleetBgSyncMs: Long = 0L

        internal fun shouldRunBackgroundSync(
            bleEnabled: Boolean,
            passivePhoneKeyEnabled: Boolean,
            uploadTelemetryEnabled: Boolean,
            isCarGatewayMode: Boolean = false,
            hasTeslaFleetToken: Boolean = false
        ): Boolean = isCarGatewayMode ||
            (bleEnabled && (passivePhoneKeyEnabled || uploadTelemetryEnabled)) ||
            (uploadTelemetryEnabled && hasTeslaFleetToken)
    }
}
