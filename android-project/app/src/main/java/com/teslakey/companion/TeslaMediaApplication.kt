package com.teslakey.companion

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.RemoteCommandPoller
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.server.TeslaMediaUploader
import com.teslakey.companion.update.AppUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
    val appUpdater = AppUpdater(application.applicationContext)
    @Volatile
    var hasAutoCheckedUpdateThisSession: Boolean = false

    init {
        val cfg = prefsRepository.loadBridgeConfig()
        bleEngine.setActiveVin(cfg.vin)
        bleEngine.setPassiveProximityEnabled(cfg.passivePhoneKeyEnabled)
        bleEngine.setBleEnabled(cfg.bleEnabled)
        bleEngine.setOnTelemetryUpdatedListener { payload ->
            if (bleEngine.hasLiveBleTelemetry.value) {
                uploader.submitSnapshot(payload, immediate = true, fromLiveBle = true)
            }
        }
        remoteCommandPoller.start()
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
                startForegroundPolling()
            }

            override fun onStop(owner: LifecycleOwner) {
                foregroundPollJob?.cancel()
                foregroundPollJob = null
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
