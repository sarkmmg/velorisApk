package com.teslakey.companion.mirror

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.quicksettings.TileService
import android.text.TextUtils
import com.teslakey.companion.TeslaMediaApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Process-wide state & control hub for S3XY Mirror so Quick Settings Tile,
 * MirrorPermissionActivity, ScreenMirrorForegroundService, RemoteControlAccessibilityService,
 * and Compose UI stay in sync with full isolation from BLE services and scopes.
 */
object MirrorStateHolder {

    /** Dedicated SupervisorJob scope exclusively for S3XY Mirror control/stop signals (never shared with BLE). */
    internal val mirrorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isMirroring = MutableStateFlow(false)
    val isMirroring: StateFlow<Boolean> = _isMirroring.asStateFlow()

    /** True ONLY while MediaProjection screen capture is actively running on THIS device. */
    @Volatile
    var isMirrorProjectionRunning: Boolean = false
        private set

    private val _mirrorWidth = MutableStateFlow(0)
    val mirrorWidth: StateFlow<Int> = _mirrorWidth.asStateFlow()

    private val _mirrorHeight = MutableStateFlow(0)
    val mirrorHeight: StateFlow<Int> = _mirrorHeight.asStateFlow()

    private val _isAccessibilityRunning = MutableStateFlow(false)
    val isAccessibilityRunning: StateFlow<Boolean> = _isAccessibilityRunning.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _framesSent = MutableStateFlow(0L)
    val framesSent: StateFlow<Long> = _framesSent.asStateFlow()

    /** Increments whenever ScreenMirrorForegroundService completes startForeground/getMediaProjection (or fails). */
    private val _serviceStartSeq = MutableStateFlow(0L)
    val serviceStartSeq: StateFlow<Long> = _serviceStartSeq.asStateFlow()

    fun setMirrorProjectionRunning(running: Boolean) {
        isMirrorProjectionRunning = running
    }

    fun setMirroring(active: Boolean, width: Int = 0, height: Int = 0) {
        isMirrorProjectionRunning = active
        _isMirroring.value = active
        if (active && width > 0 && height > 0) {
            _mirrorWidth.value = width
            _mirrorHeight.value = height
            _lastError.value = null
        } else if (!active) {
            _mirrorWidth.value = 0
            _mirrorHeight.value = 0
            _framesSent.value = 0L
        }
    }

    fun resetFramesSent() {
        _framesSent.value = 0L
    }

    fun incrementFramesSent() {
        _framesSent.value = _framesSent.value + 1L
    }

    fun markServiceStartAttemptFinished(errorMessage: String? = null) {
        if (!errorMessage.isNullOrBlank()) {
            _lastError.value = errorMessage
        }
        _serviceStartSeq.value = _serviceStartSeq.value + 1L
    }

    fun setAccessibilityRunning(running: Boolean) {
        _isAccessibilityRunning.value = running
    }

    fun requestStartMirroring(context: Context) {
        _lastError.value = null
        val intent = Intent(context, MirrorPermissionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun requestStopMirroring(context: Context) {
        val appContext = context.applicationContext
        val wasRunning = _isMirroring.value
        setMirroring(false)
        requestTileSync(appContext)

        runCatching {
            val stopIntent = Intent(appContext, ScreenMirrorForegroundService::class.java).apply {
                action = ScreenMirrorForegroundService.ACTION_STOP
            }
            appContext.startService(stopIntent)
        }.onFailure {
            runCatching {
                appContext.stopService(Intent(appContext, ScreenMirrorForegroundService::class.java))
            }
        }

        // Always guarantee stop notification to backend + Firebase even if service was already killed
        if (!wasRunning) {
            notifyMirrorStoppedAsync(appContext)
        }
    }

    fun notifyMirrorStoppedAsync(context: Context) {
        val app = context.applicationContext as? TeslaMediaApplication ?: return
        val container = app.container
        mirrorScope.launch {
            val userKey = container.prefsRepository.loadBridgeConfig().userKey.trim()
            if (userKey.isNotEmpty()) {
                runCatching { container.serverClient.postMirrorStop(userKey) }
                runCatching { container.serverClient.updateMirrorState(userKey = userKey, active = false) }
            }
        }
    }

    fun requestTileSync(context: Context) {
        runCatching {
            TileService.requestListeningState(
                context.applicationContext,
                ComponentName(context.applicationContext, MirrorTileService::class.java)
            )
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        if (_isAccessibilityRunning.value) return true
        val expectedComponent = ComponentName(context, RemoteControlAccessibilityService::class.java)
        val expectedFlat = expectedComponent.flattenToString()
        val expectedShort = expectedComponent.flattenToShortString()
        val enabledServices = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull() ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val entry = splitter.next().trim()
            if (entry.equals(expectedFlat, ignoreCase = true) ||
                entry.equals(expectedShort, ignoreCase = true)
            ) {
                return true
            }
        }
        return false
    }
}
