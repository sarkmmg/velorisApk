package com.teslakey.companion

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.CarGatewayManager
import com.teslakey.companion.server.RemoteCommandPoller
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.server.TeslaMediaUploader
import com.teslakey.companion.server.YouTubeStreamResolver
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
    val youtubeStreamResolver = YouTubeStreamResolver(prefsRepository, serverClient, appScope)
    val carGatewayManager = CarGatewayManager(application.applicationContext, prefsRepository, serverClient, bleEngine, uploader, appScope)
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
        remoteCommandPoller.start()
        youtubeStreamResolver.start()
        carGatewayManager.syncWithConfig()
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
                container.youtubeStreamResolver.start()
                container.carGatewayManager.syncWithConfig()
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
