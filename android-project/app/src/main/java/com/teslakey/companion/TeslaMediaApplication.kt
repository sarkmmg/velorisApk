package com.teslakey.companion

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.CarGatewayManager
import com.teslakey.companion.server.RemoteCommandPoller
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.server.TeslaMediaUploader
import com.teslakey.companion.update.AppUpdater
import com.teslakey.companion.widget.S3xyDriveWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AppContainer(application: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val prefsRepository = SecurePrefsRepository(application.applicationContext)
    val bleEngine = TeslaBleEngine(application.applicationContext)
    val serverClient = TeslaMediaServerClient(
        authTokenProvider = { forceRefresh ->
            val liveToken = TeslaMediaServerClient.fetchFirebaseAuthIdToken(forceRefresh)
            if (!liveToken.isNullOrBlank()) {
                prefsRepository.saveFirebaseIdToken(liveToken)
                liveToken
            } else {
                prefsRepository.getFirebaseIdToken()
            }
        }
    )
    val uploader = TeslaMediaUploader(prefsRepository, serverClient, appScope)
    val remoteCommandPoller = RemoteCommandPoller(prefsRepository, serverClient, bleEngine, uploader, appScope)
    val carGatewayManager = CarGatewayManager(application.applicationContext, prefsRepository, serverClient, bleEngine, uploader, appScope)
    val webRtcLiveStreamer = com.teslakey.companion.webrtc.WebRtcLiveTelemetryStreamer(
        context = application.applicationContext,
        prefs = prefsRepository,
        serverClient = serverClient,
        bleEngine = bleEngine,
        scope = appScope
    )
    val fleetTokenClient = com.teslakey.companion.server.TeslaTokenVaultClient(application.applicationContext)
    val appUpdater = AppUpdater(application.applicationContext)
    @Volatile
    var hasAutoCheckedUpdateThisSession: Boolean = false

    init {
        val cfg = prefsRepository.loadBridgeConfig()
        bleEngine.setActiveTarget(cfg.vin, cfg.bleVehicleKey)
        bleEngine.setCarGatewayMode(cfg.isCarGatewayMode)
        bleEngine.setPassiveProximityEnabled(cfg.passivePhoneKeyEnabled)
        bleEngine.setBackgroundTelemetrySyncEnabled(cfg.uploadTelemetryEnabled)
        bleEngine.setBleEnabled(cfg.bleEnabled)
        SilentShareIntentParser.setNavForwardAliasEnabled(application.applicationContext, cfg.autoForwardNavEnabled)
        bleEngine.preloadCryptoAndSessionInRam()
        bleEngine.setOnTelemetryUpdatedListener { payload ->
            if (bleEngine.hasLiveBleTelemetry.value) {
                uploader.submitSnapshot(payload, immediate = true, fromLiveBle = true)
            }
        }
        bleEngine.setOnLocationUpdatedListener { location ->
            uploader.submitBleLocation(location)
        }
        // Automatically sync Home Screen Widget whenever live BLE state or Remote Start updates
        appScope.launch {
            var widgetSyncJob: Job? = null
            merge(
                bleEngine.connectionState,
                bleEngine.sessionReady,
                bleEngine.controllerState,
                bleEngine.closureState,
                bleEngine.bleTelemetry,
                bleEngine.remoteStartActive,
                bleEngine.bleEnabled
            ).collect {
                widgetSyncJob?.cancel()
                widgetSyncJob = appScope.launch {
                    delay(250L)
                    S3xyDriveWidgetProvider.syncFromEngine(application.applicationContext, bleEngine)
                }
            }
        }
        // Publish active BLE link presence immediately on connect/disconnect + 15s heartbeat while connected
        appScope.launch {
            var bleHeartbeatJob: Job? = null
            var lastPublishedConnected: Boolean? = null
            bleEngine.connectionState.collect { state ->
                val isConnected = state == BleConnectionState.CONNECTED
                if (lastPublishedConnected != isConnected) {
                    lastPublishedConnected = isConnected
                    uploader.publishBleLinkStatus(connected = isConnected)
                    if (!isConnected) {
                        bleHeartbeatJob?.cancel()
                        bleHeartbeatJob = null
                        // Automatically refresh cloud telemetry/link when transitioning away from BLE
                        runCatching { uploader.refreshCloudVehicleStateNow() }
                    } else {
                        bleHeartbeatJob?.cancel()
                        bleHeartbeatJob = appScope.launch {
                            while (isActive && bleEngine.connectionState.value == BleConnectionState.CONNECTED) {
                                delay(BLE_LINK_HEARTBEAT_INTERVAL_MS)
                                if (bleEngine.connectionState.value == BleConnectionState.CONNECTED) {
                                    uploader.publishBleLinkStatus(connected = true)
                                }
                            }
                        }
                    }
                }
            }
        }
        // Stream live OBD2 CAN-Bus battery brick summary to Firebase RTDB (throttled every 10s or on anomaly change)
        appScope.launch {
            var lastUploadedAtMs = 0L
            var lastAnomalyCount = -1
            com.teslakey.companion.obd2.Obd2ScannerManager.state.collect { obdState ->
                val live = obdState.liveData
                if (live.rawFramesRead <= 0 || live.lastUpdatedMs <= 0L) return@collect
                val now = System.currentTimeMillis()
                val anomCount = obdState.activeAnomalies.size
                val due = (now - lastUploadedAtMs) >= OBD2_SYNC_MIN_INTERVAL_MS || anomCount != lastAnomalyCount
                if (!due) return@collect
                val currentCfg = prefsRepository.loadBridgeConfig()
                if (!currentCfg.uploadTelemetryEnabled || currentCfg.userKey.isBlank() || currentCfg.vin.isBlank()) return@collect
                lastUploadedAtMs = now
                lastAnomalyCount = anomCount
                runCatching {
                    serverClient.uploadObd2Summary(
                        userKey = currentCfg.userKey,
                        vin = currentCfg.vin,
                        live = live,
                        anomalies = obdState.activeAnomalies
                    )
                }
            }
        }
        remoteCommandPoller.start()
        carGatewayManager.syncWithConfig()
        webRtcLiveStreamer.start()
    }

    companion object {
        private const val BLE_LINK_HEARTBEAT_INTERVAL_MS = 15_000L
        private const val OBD2_SYNC_MIN_INTERVAL_MS = 10_000L
    }
}

class TeslaMediaApplication : Application() {

    lateinit var container: AppContainer
        private set

    private var foregroundPollJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                container.bleEngine.onAppForegrounded()
                container.uploader.startLocationTracking()
                container.carGatewayManager.syncWithConfig()
                container.webRtcLiveStreamer.start()
                com.teslakey.companion.obd2.Obd2ScannerManager.onAppForegrounded(this@TeslaMediaApplication)
                startForegroundPolling()
            }

            override fun onStop(owner: LifecycleOwner) {
                foregroundPollJob?.cancel()
                foregroundPollJob = null
                container.uploader.stopLocationTracking()
                container.bleEngine.onAppBackgrounded()
            }
        })
    }

    private fun startForegroundPolling() {
        foregroundPollJob?.cancel()
        foregroundPollJob = container.appScope.launch {
            // Immediate refresh on foreground resume
            container.bleEngine.pollSilentlyIfConnected()
            container.uploader.flushIfPending()

            while (isActive) {
                delay(FOREGROUND_POLL_INTERVAL_MS)
                container.bleEngine.pollSilentlyIfConnected()
                container.uploader.flushIfPending()
            }
        }
    }

    companion object {
        private const val FOREGROUND_POLL_INTERVAL_MS = 15_000L
    }
}
