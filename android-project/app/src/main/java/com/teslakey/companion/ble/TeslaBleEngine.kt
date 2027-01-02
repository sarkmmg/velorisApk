package com.teslakey.companion.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.server.VehicleLocationRecord
import com.teslakey.companion.telemetry.TelemetryMapper
import com.teslakey.companion.telemetry.VehicleSnapshotMapper
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import io.github.teslablecontrol.ble.BleLinkFactory
import io.github.teslablecontrol.ble.BlePermissions
import io.github.teslablecontrol.ble.VehicleScanner
import com.tesla.generated.carserver.vehicle.Vehicle
import io.github.teslablecontrol.core.Activity
import io.github.teslablecontrol.core.CommandOutcome
import io.github.teslablecontrol.core.ControllerConfig
import io.github.teslablecontrol.core.ControllerState
import io.github.teslablecontrol.core.FailureKind
import io.github.teslablecontrol.core.LinkStatus
import io.github.teslablecontrol.core.OptimisticOverlay
import io.github.teslablecontrol.core.RealVehicleController
import io.github.teslablecontrol.core.Stage
import io.github.teslablecontrol.core.VehicleSnapshot
import io.github.teslablecontrol.data.CarModel
import io.github.teslablecontrol.data.DiagnosticsLog
import io.github.teslablecontrol.data.FileSessionStore
import io.github.teslablecontrol.data.ProfileStore
import io.github.teslablecontrol.data.VehicleProfile
import io.github.teslablecontrol.keys.KeyManager
import io.github.teslablecontrol.protocol.transport.TeslaBle
import io.github.teslablecontrol.protocol.vehicle.StateCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

data class OnDemandGatewayResult(
    val success: Boolean,
    val telemetry: VehicleTelemetryPayload? = null,
    val errorMessage: String? = null
)

enum class CommandDomainTag {
    GENERAL,
    LOCKS,
    CLIMATE,
    CLIMATE_TEMP,
    CHARGING,
    CLOSURES
}

data class CommandConfirmationState(
    val domain: CommandDomainTag,
    val commandId: String,
    val unconfirmed: Boolean = false,
    val retrying: Boolean = false
)

/**
 * Facade connecting TeslaMedia's Compose UI and ForegroundService to the BLE link,
 * VCSEC/Infotainment session crypto, live polling, command confirmation, and telemetry mapper.
 */
class TeslaBleEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val diagnosticsLog = DiagnosticsLog()
    val keyManager = KeyManager(context)
    val sessionStore = FileSessionStore(File(context.noBackupFilesDir, "sessions"))
    val profileStore = ProfileStore(context, scope)
    val scanner = VehicleScanner(context, diagnosticsLog)

    private val linkFactory = BleLinkFactory(
        context = context,
        profiles = profileStore,
        scanner = scanner,
        log = diagnosticsLog,
        rememberAddress = { vin, address ->
            rememberVehicleAddress(vin, address)
        }
    )

    private val controllerLock = Any()
    private var controller: RealVehicleController? = null
    private var controllerObserveJob: Job? = null
    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var pairJob: Job? = null
    private var reconnectJob: Job? = null
    private var persistentGattJob: Job? = null
    private var backgroundIdleDisconnectJob: Job? = null
    private var proximityMonitorJob: Job? = null
    private var gatewayDisconnectJob: Job? = null
    private var verifyEnrollmentPollJob: Job? = null
    private val gatewayBleMutex = Mutex()
    private val lockSoundPlayer = LockSoundPlayer(context)
    private val proximityEngine = ProximityPhoneKeyEngine()
    @Volatile
    private var activeVin: String = ""
    @Volatile
    private var activeBleKey: String = ""
    private val pairGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val connectGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private var lastScanUsedVinFilter: Boolean = false
    @Volatile
    private var onBleKeyChangedListener: ((String) -> Unit)? = null
    @Volatile
    private var onKeyVerifiedListener: ((String, Long) -> Unit)? = null

    @Volatile
    private var manualDisconnectRequested: Boolean = false
    @Volatile
    private var isAppInForeground: Boolean = false
    @Volatile
    private var autoTelemetrySyncedForLink: Boolean = false
    @Volatile
    private var autoConnectAttempted: Boolean = false
    @Volatile
    private var onTelemetryUpdatedListener: ((VehicleTelemetryPayload) -> Unit)? = null
    @Volatile
    private var onLocationUpdatedListener: ((VehicleLocationRecord) -> Unit)? = null
    @Volatile
    private var lastUploadedBleLocation: VehicleLocationRecord? = null
    private val silentPollDepth = AtomicInteger(0)
    private val silentPollInFlight = AtomicBoolean(false)
    private val pollCycleCounter = AtomicInteger(0)
    @Volatile
    private var lastUserCommandEpochMs: Long = 0L
    @Volatile
    private var lastSilentPollCompletedMs: Long = 0L

    private val optimisticLock = Any()
    @Volatile
    private var optimisticOverlay = OptimisticOverlay()
    @Volatile
    private var optimisticAppliedAtMs: Long = 0L
    @Volatile
    private var lastCommandCompletedEpochMs: Long = 0L
    @Volatile
    private var rawControllerState = ControllerState()
    private var optimisticExpiryJob: Job? = null

    private var lastLinkStatus: LinkStatus = LinkStatus.DISCONNECTED
    private var confirmWatchdogJob: Job? = null
    private var headlightsTimerJob: Job? = null
    private var ventAutoCloseJob: Job? = null
    private var remoteStartTimerJob: Job? = null

    private val _connectionState = MutableStateFlow(BleConnectionState.DISCONNECTED)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isConnecting = MutableStateFlow(false)
    val isConnecting: StateFlow<Boolean> = _isConnecting.asStateFlow()

    private val _isPairing = MutableStateFlow(false)
    val isPairing: StateFlow<Boolean> = _isPairing.asStateFlow()

    private val _isVerifyingKey = MutableStateFlow(false)
    val isVerifyingKey: StateFlow<Boolean> = _isVerifyingKey.asStateFlow()

    private val _autoConnectStatus = MutableStateFlow<String?>(null)
    val autoConnectStatus: StateFlow<String?> = _autoConnectStatus.asStateFlow()

    private val _bleKeyStatus = MutableStateFlow(buildBleKeyStatus(BleKeyPairedState.UNPAIRED, null))
    val bleKeyStatus: StateFlow<BleKeyStatusInfo> = _bleKeyStatus.asStateFlow()

    private val _rememberedBleAddress = MutableStateFlow<String?>(null)
    val rememberedBleAddress: StateFlow<String?> = _rememberedBleAddress.asStateFlow()

    private val _discoveredCars = MutableStateFlow<List<DiscoveredTesla>>(emptyList())
    val discoveredCars: StateFlow<List<DiscoveredTesla>> = _discoveredCars.asStateFlow()

    private val _nearbyBleCount = MutableStateFlow(0)
    val nearbyBleCount: StateFlow<Int> = _nearbyBleCount.asStateFlow()

    private val _nearbyBleDevices = MutableStateFlow<List<DiscoveredTesla>>(emptyList())
    val nearbyBleDevices: StateFlow<List<DiscoveredTesla>> = _nearbyBleDevices.asStateFlow()

    private val _showAllBleDevices = MutableStateFlow(false)
    val showAllBleDevices: StateFlow<Boolean> = _showAllBleDevices.asStateFlow()

    private val _enrollmentState = MutableStateFlow(EnrollmentState.NOT_ENROLLED)
    val enrollmentState: StateFlow<EnrollmentState> = _enrollmentState.asStateFlow()

    private val _closureState = MutableStateFlow(VehicleClosureState())
    val closureState: StateFlow<VehicleClosureState> = _closureState.asStateFlow()

    private val _sessionReady = MutableStateFlow(false)
    val sessionReady: StateFlow<Boolean> = _sessionReady.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _currentRssi = MutableStateFlow<Int?>(null)
    val currentRssi: StateFlow<Int?> = _currentRssi.asStateFlow()

    private val _proximityStatus = MutableStateFlow<String?>(null)
    val proximityStatus: StateFlow<String?> = _proximityStatus.asStateFlow()

    private val _controllerState = MutableStateFlow(ControllerState())
    val controllerState: StateFlow<ControllerState> = _controllerState.asStateFlow()

    private val _bleTelemetry = MutableStateFlow<VehicleTelemetryPayload?>(null)
    val bleTelemetry: StateFlow<VehicleTelemetryPayload?> = _bleTelemetry.asStateFlow()

    private val _bleLocation = MutableStateFlow<VehicleLocationRecord?>(null)
    val bleLocation: StateFlow<VehicleLocationRecord?> = _bleLocation.asStateFlow()

    private val _hasLiveBleTelemetry = MutableStateFlow(false)
    val hasLiveBleTelemetry: StateFlow<Boolean> = _hasLiveBleTelemetry.asStateFlow()

    private val _lastUpdatedEpochMs = MutableStateFlow<Long?>(null)
    val lastUpdatedEpochMs: StateFlow<Long?> = _lastUpdatedEpochMs.asStateFlow()

    private val _lastInfotainmentEpochMs = MutableStateFlow<Long?>(null)
    val lastInfotainmentEpochMs: StateFlow<Long?> = _lastInfotainmentEpochMs.asStateFlow()

    private val _commandConfirmation = MutableStateFlow<CommandConfirmationState?>(null)
    val commandConfirmation: StateFlow<CommandConfirmationState?> = _commandConfirmation.asStateFlow()

    private val _headlightsLit = MutableStateFlow(false)
    val headlightsLit: StateFlow<Boolean> = _headlightsLit.asStateFlow()

    private val _ventAutoCloseDeadlineMs = MutableStateFlow<Long?>(null)
    val ventAutoCloseDeadlineMs: StateFlow<Long?> = _ventAutoCloseDeadlineMs.asStateFlow()

    private val _remoteStartActive = MutableStateFlow(false)
    val remoteStartActive: StateFlow<Boolean> = _remoteStartActive.asStateFlow()

    private val _activityStage = MutableStateFlow<Activity?>(null)
    val activityStage: StateFlow<Activity?> = _activityStage.asStateFlow()

    private val _bleEnabled = MutableStateFlow(true)
    val bleEnabled: StateFlow<Boolean> = _bleEnabled.asStateFlow()

    private val _isCarGatewayMode = MutableStateFlow(false)
    val isCarGatewayMode: StateFlow<Boolean> = _isCarGatewayMode.asStateFlow()

    private val _officialTeslaAppDetected = MutableStateFlow(
        OfficialTeslaCoexistence.isOfficialTeslaAppInstalled(context)
    )
    val officialTeslaAppDetected: StateFlow<Boolean> = _officialTeslaAppDetected.asStateFlow()

    private val _officialTeslaBleActive = MutableStateFlow(false)
    val officialTeslaBleActive: StateFlow<Boolean> = _officialTeslaBleActive.asStateFlow()

    @Volatile
    private var carGatewayModeEnabled: Boolean = false

    @Volatile
    private var passiveProximityEnabled: Boolean = false

    @Volatile
    private var backgroundTelemetrySyncEnabled: Boolean = true

    fun refreshOfficialTeslaCoexistenceStatus(): Boolean {
        val installed = OfficialTeslaCoexistence.isOfficialTeslaAppInstalled(context)
        val targetKey = effectiveBleKey()
        val savedAddr = targetKey.takeIf { it.isNotBlank() }?.let { profileStore.find(it)?.bleAddress }
            ?: _rememberedBleAddress.value
        val expectedName = expectedLocalName(activeVin)
        val anotherConnected = OfficialTeslaCoexistence.isVehicleConnectedByAnotherApp(
            context = context,
            targetAddress = savedAddr,
            expectedLocalName = expectedName,
            ourGattConnected = _connectionState.value == BleConnectionState.CONNECTED
        )
        _officialTeslaAppDetected.value = installed
        _officialTeslaBleActive.value = anotherConnected
        return OfficialTeslaCoexistence.shouldYieldAutoBleToOfficialApp(
            passivePhoneKeyEnabled = passiveProximityEnabled,
            officialTeslaInstalled = installed,
            anotherAppHoldsVehicleGatt = anotherConnected,
            backgroundTelemetrySyncEnabled = backgroundTelemetrySyncEnabled
        )
    }

    private fun isBackgroundKeepAliveActive(): Boolean =
        shouldKeepBleAliveInBackground(
            passiveProximityEnabled = passiveProximityEnabled,
            backgroundTelemetrySyncEnabled = backgroundTelemetrySyncEnabled,
            isCarGatewayMode = carGatewayModeEnabled
        )

    /**
     * Pre-loads the Android Keystore ECDSA P-256 [java.security.PrivateKey], 65-byte public key,
     * and cached VCSEC SessionInfo counters into RAM so door-handle and brake-pedal challenges
     * execute with zero disk, Keystore, or UI-thread reads.
     */
    fun preloadCryptoAndSessionInRam() {
        scope.launch {
            runCatching { keyManager.preloadToMemory() }
            val keysToWarm = buildSet {
                val active = effectiveBleKey()
                if (active.isNotBlank()) add(active)
                profileStore.profiles.value.orEmpty().map { it.vin }.filter { it.isNotBlank() }.forEach { add(it) }
            }
            keysToWarm.forEach { key ->
                runCatching { sessionStore.preload(key) }
            }
            refreshOfficialTeslaCoexistenceStatus()
            val targetKey = effectiveBleKey()
            if (targetKey.isNotBlank() && _bleEnabled.value && !carGatewayModeEnabled && !manualDisconnectRequested) {
                ensureController(targetKey)
                if (isBackgroundKeepAliveActive()) {
                    ensurePersistentBackgroundGatt()
                }
            }
        }
    }

    /**
     * Maintains a gentle BALANCED-priority BLE GATT link (`autoConnect = true`) when background
     * telemetry sync or Passive Phone Key is enabled. Never flushes OS GATT cache when the official
     * Tesla app is installed, and NEVER runs proximity lock/unlock/drive when Passive Phone Key is OFF.
     */
    fun ensurePersistentBackgroundGatt() {
        if (!_bleEnabled.value || manualDisconnectRequested || carGatewayModeEnabled) return
        if (!isAppInForeground && !isBackgroundKeepAliveActive()) return
        val targetKey = effectiveBleKey()
        if (targetKey.isBlank()) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return
        if (profileStore.find(targetKey)?.bleAddress.isNullOrBlank()) return
        if (_connectionState.value == BleConnectionState.CONNECTED) return
        if (persistentGattJob?.isActive == true || _isPairing.value || _isScanning.value) return

        persistentGattJob = scope.launch {
            diagnosticsLog.info("Persistent BLE GATT watch active (autoConnect=true, read-only safe) for $targetKey")
            while (
                _bleEnabled.value &&
                !manualDisconnectRequested &&
                !carGatewayModeEnabled &&
                (isAppInForeground || isBackgroundKeepAliveActive()) &&
                !_isScanning.value &&
                !_isPairing.value
            ) {
                if (!BlePermissions.canConnect(context)) break
                if (!BlePermissions.isBluetoothOn(context)) {
                    delay(2_000L)
                    continue
                }
                val currentKey = effectiveBleKey()
                if (currentKey.isBlank() || profileStore.find(currentKey)?.bleAddress.isNullOrBlank()) {
                    break
                }
                if (_connectionState.value == BleConnectionState.CONNECTED) {
                    return@launch
                }

                val ctrl = ensureController(currentKey)
                if (ctrl.hasUrgentCommandPending()) {
                    delay(300L)
                    continue
                }

                try {
                    // Android OS natively reconnects with zero active scanning as soon as the vehicle enters range
                    val transport = linkFactory.waitForVehicle(currentKey)
                    if (!_bleEnabled.value || manualDisconnectRequested || carGatewayModeEnabled || (!isAppInForeground && !isBackgroundKeepAliveActive())) {
                        transport.close()
                        return@launch
                    }
                    val attached = ctrl.attach(transport)
                    if (attached) {
                        diagnosticsLog.info("Persistent BLE GATT connected (BALANCED) for $currentKey")
                        val vcsecReady = runCatching { ctrl.warmVcsecSession() }.getOrDefault(false)
                        if (vcsecReady) {
                            markKeyVerifiedNow("Persistent BLE GATT")
                        }
                        if (passiveProximityEnabled) {
                            ensureProximityMonitorRunning()
                        }
                        return@launch
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    diagnosticsLog.warn("Persistent GATT wait interrupted: ${e.message}")
                    delay(1_500L)
                }
            }
        }
    }

    /**
     * Enables or disables Car Gateway Mode (On-Demand BLE).
     * When enabled, any persistent BLE connection and Passive Phone Key monitoring are
     * immediately torn down so Tesla Walk-Away Door Lock stays 100% protected while parked.
     */
    fun setCarGatewayMode(enabled: Boolean) {
        val changed = carGatewayModeEnabled != enabled
        carGatewayModeEnabled = enabled
        _isCarGatewayMode.value = enabled
        if (enabled) {
            stopScan()
            stopProximityMonitor()
            proximityEngine.reset()
            reconnectJob?.cancel()
            reconnectJob = null
            persistentGattJob?.cancel()
            persistentGattJob = null
            backgroundIdleDisconnectJob?.cancel()
            backgroundIdleDisconnectJob = null
            confirmWatchdogJob?.cancel()
            confirmWatchdogJob = null
            gatewayDisconnectJob?.cancel()
            gatewayDisconnectJob = null
            verifyEnrollmentPollJob?.cancel()
            verifyEnrollmentPollJob = null
            synchronized(controllerLock) {
                controller?.disconnect()
            }
            _isConnecting.value = false
            _isPairing.value = false
            _isVerifyingKey.value = false
            _autoConnectStatus.value = null
            _connectionState.value = BleConnectionState.DISCONNECTED
            _sessionReady.value = false
            _proximityStatus.value = "Car Gateway · On-Demand BLE"
        } else if (changed) {
            gatewayDisconnectJob?.cancel()
            gatewayDisconnectJob = null
            _proximityStatus.value = null
            if (_bleEnabled.value && !manualDisconnectRequested) {
                if (passiveProximityEnabled) {
                    ensureProximityMonitorRunning()
                }
                val targetKey = effectiveBleKey()
                if (targetKey.isNotBlank() && _connectionState.value == BleConnectionState.DISCONNECTED && (isAppInForeground || isBackgroundKeepAliveActive())) {
                    ensurePersistentBackgroundGatt()
                }
            }
        }
    }

    fun setOnTelemetryUpdatedListener(listener: (VehicleTelemetryPayload) -> Unit) {
        onTelemetryUpdatedListener = listener
    }

    fun setOnLocationUpdatedListener(listener: ((VehicleLocationRecord) -> Unit)?) {
        onLocationUpdatedListener = listener
    }

    fun setOnBleKeyChangedListener(listener: ((String) -> Unit)?) {
        onBleKeyChangedListener = listener
    }

    fun setOnKeyVerifiedListener(listener: ((String, Long) -> Unit)?) {
        onKeyVerifiedListener = listener
    }

    fun setLastHandshakeHint(epochMs: Long?) {
        val current = _bleKeyStatus.value
        val resolved = epochMs?.takeIf { it > 0L }
        _bleKeyStatus.value = buildBleKeyStatus(current.pairedState, resolved)
    }

    fun refreshBleKeyStatus() {
        val current = _bleKeyStatus.value
        _bleKeyStatus.value = buildBleKeyStatus(current.pairedState, current.lastHandshakeEpochMs)
    }

    private fun computePublicKeyFingerprint(): String? {
        val pub = keyManager.cachedPublicKey() ?: return null
        if (pub.isEmpty()) return null
        val digest = runCatching {
            java.security.MessageDigest.getInstance("SHA-256").digest(pub)
        }.getOrNull() ?: return null
        return digest.take(6).joinToString(":") { b ->
            String.format(Locale.US, "%02X", b.toInt() and 0xFF)
        }
    }

    private fun buildBleKeyStatus(
        pairedState: BleKeyPairedState,
        lastHandshakeEpochMs: Long?
    ): BleKeyStatusInfo {
        val hasKey = keyManager.currentKey() != null
        val unusable = keyManager.status.value == KeyManager.Status.UNUSABLE
        return BleKeyStatusInfo(
            hasLocalKeyPair = hasKey,
            publicKeyFingerprint = computePublicKeyFingerprint(),
            keyUnusable = unusable,
            pairedState = pairedState,
            lastHandshakeEpochMs = lastHandshakeEpochMs
        )
    }

    private fun updateBleKeyStatus(
        pairedState: BleKeyPairedState? = null,
        lastHandshakeEpochMs: Long? = null,
        clearHandshake: Boolean = false
    ) {
        val current = _bleKeyStatus.value
        val nextPaired = pairedState ?: current.pairedState
        val nextHandshake = when {
            clearHandshake -> null
            lastHandshakeEpochMs != null -> lastHandshakeEpochMs
            else -> current.lastHandshakeEpochMs
        }
        _bleKeyStatus.value = buildBleKeyStatus(nextPaired, nextHandshake)
    }

    private fun markKeyVerifiedNow(reason: String, notifyIfAlreadyReady: Boolean = true) {
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = null
        val wasAlreadyReady = _sessionReady.value && _enrollmentState.value == EnrollmentState.ENROLLED
        _enrollmentState.value = EnrollmentState.ENROLLED
        _sessionReady.value = true
        _isVerifyingKey.value = false
        _autoConnectStatus.value = null
        _lastError.value = null
        if (!wasAlreadyReady || notifyIfAlreadyReady) {
            val now = System.currentTimeMillis()
            updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFIED, lastHandshakeEpochMs = now)
            val key = effectiveBleKey()
            if (key.isNotBlank()) {
                onKeyVerifiedListener?.invoke(key, now)
            }
            diagnosticsLog.info("BLE key verified ($reason) for $key")
        } else {
            updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFIED)
        }
    }

    private fun markKeyUnauthorizedNow(errorMessage: String? = null) {
        _sessionReady.value = false
        _isVerifyingKey.value = false
        _autoConnectStatus.value = null
        val isPendingTap = _enrollmentState.value == EnrollmentState.REQUEST_SENT_TAP_KEYCARD
        if (!isPendingTap) {
            _enrollmentState.value = EnrollmentState.NOT_ENROLLED
        }
        updateBleKeyStatus(
            pairedState = if (isPendingTap) BleKeyPairedState.PENDING_APPROVAL else BleKeyPairedState.UNAUTHORIZED
        )
        if (!errorMessage.isNullOrBlank()) {
            _lastError.value = errorMessage
        }
    }

    private fun startEnrollmentVerificationPolling(targetKey: String) {
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = scope.launch {
            diagnosticsLog.info("Watching VCSEC whitelist approval for $targetKey")
            repeat(20) {
                delay(2_500L)
                if (!_bleEnabled.value || manualDisconnectRequested) return@launch
                if (_enrollmentState.value != EnrollmentState.REQUEST_SENT_TAP_KEYCARD) return@launch
                if (_sessionReady.value) return@launch
                val ctrl = synchronized(controllerLock) { controller } ?: return@launch
                if (ctrl.vin != targetKey) return@launch
                val paired = runCatching { ctrl.checkPaired() }.getOrNull()
                if (paired == true) {
                    markKeyVerifiedNow("NFC key card confirmed")
                    autoTelemetrySyncedForLink = true
                    runCatching { ctrl.refreshBodyState(background = true) }
                    if (VinUtils.isValidVin(activeVin)) {
                        runCatching { ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true) }
                    }
                    return@launch
                }
            }
        }
    }

    fun isBluetoothEnabled(): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        return adapter?.isEnabled == true
    }

    fun setBleEnabled(enabled: Boolean) {
        val changed = _bleEnabled.value != enabled
        _bleEnabled.value = enabled
        if (!enabled) {
            manualDisconnectRequested = true
            stopScan()
            reconnectJob?.cancel()
            reconnectJob = null
            persistentGattJob?.cancel()
            persistentGattJob = null
            connectJob?.cancel()
            connectJob = null
            pairJob?.cancel()
            pairJob = null
            backgroundIdleDisconnectJob?.cancel()
            backgroundIdleDisconnectJob = null
            stopProximityMonitor()
            proximityEngine.reset()
            confirmWatchdogJob?.cancel()
            confirmWatchdogJob = null
            synchronized(controllerLock) {
                controller?.disconnect()
            }
            _isScanning.value = false
            _isConnecting.value = false
            _isPairing.value = false
            _sessionReady.value = false
            _proximityStatus.value = null
            _lastError.value = null
            _connectionState.value = BleConnectionState.DISCONNECTED
        } else if (changed) {
            manualDisconnectRequested = false
            autoConnectAttempted = false
            _lastError.value = null
            val yieldToOfficial = refreshOfficialTeslaCoexistenceStatus()
            val targetKey = effectiveBleKey()
            if (targetKey.isNotBlank() && isAppInForeground && !yieldToOfficial) {
                autoConnectIfRemembered(targetKey)
            }
            if (isBackgroundKeepAliveActive()) {
                ensurePersistentBackgroundGatt()
            }
            if (passiveProximityEnabled) {
                ensureProximityMonitorRunning()
            }
        }
    }

    fun onAppForegrounded() {
        isAppInForeground = true
        backgroundIdleDisconnectJob?.cancel()
        backgroundIdleDisconnectJob = null
        if (!_bleEnabled.value || manualDisconnectRequested || carGatewayModeEnabled) return
        val yieldToOfficial = refreshOfficialTeslaCoexistenceStatus()
        val targetKey = effectiveBleKey()
        if (_connectionState.value == BleConnectionState.DISCONNECTED && targetKey.isNotBlank()) {
            if (!yieldToOfficial) {
                autoConnectAttempted = false
                autoConnectIfRemembered(targetKey)
            }
            if (isBackgroundKeepAliveActive()) {
                ensurePersistentBackgroundGatt()
            }
        }
    }

    fun onAppBackgrounded() {
        isAppInForeground = false
        backgroundIdleDisconnectJob?.cancel()
        backgroundIdleDisconnectJob = null
        if (!_bleEnabled.value || manualDisconnectRequested || carGatewayModeEnabled) return
        if (isBackgroundKeepAliveActive()) {
            // Passive Phone Key explicitly enabled by user -> maintain background GATT & monitor
            ensurePersistentBackgroundGatt()
            if (passiveProximityEnabled) {
                ensureProximityMonitorRunning()
            }
            return
        }
        // Safe default: release BLE GATT cleanly after a brief settle window so S3XY Drive never
        // competes with the official Tesla Phone Key, keeps the car awake, or trips the car alarm.
        stopScan()
        stopProximityMonitor()
        proximityEngine.reset()
        persistentGattJob?.cancel()
        persistentGattJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        backgroundIdleDisconnectJob = scope.launch {
            delay(BACKGROUND_IDLE_RELEASE_MS)
            if (isAppInForeground || isBackgroundKeepAliveActive() || carGatewayModeEnabled) return@launch
            diagnosticsLog.info("App backgrounded (Passive Phone Key OFF) — releasing BLE GATT slot cleanly")
            confirmWatchdogJob?.cancel()
            confirmWatchdogJob = null
            synchronized(controllerLock) {
                controller?.disconnect()
            }
            _isConnecting.value = false
            _connectionState.value = BleConnectionState.DISCONNECTED
            _sessionReady.value = false
        }
    }

    fun setPassiveProximityEnabled(enabled: Boolean) {
        passiveProximityEnabled = enabled
        if (enabled) {
            ensureProximityMonitorRunning()
        } else {
            stopProximityMonitor()
            proximityEngine.reset()
            _proximityStatus.value = null
        }
        if (isBackgroundKeepAliveActive()) {
            backgroundIdleDisconnectJob?.cancel()
            backgroundIdleDisconnectJob = null
            if (_bleEnabled.value && !manualDisconnectRequested && _connectionState.value == BleConnectionState.DISCONNECTED) {
                scheduleAutoReconnect("Passive Phone Key enabled")
            }
        } else if (!isAppInForeground) {
            onAppBackgrounded()
        }
    }

    /**
     * Polls `gatt.readRemoteRssi()` every 400ms while connected for <300ms proximity unlock
     * (`>= -70 dBm` x2 consecutive after `< -82 dBm`), walk-away auto-lock (`< -86 dBm` for 5s),
     * and zero-delay keyless drive authorization.
     */
    fun ensureProximityMonitorRunning() {
        if (carGatewayModeEnabled || !passiveProximityEnabled || !_bleEnabled.value || manualDisconnectRequested) return
        if (proximityMonitorJob?.isActive == true) return
        proximityMonitorJob = scope.launch {
            var tick = 0
            var lastVcsecWarmupAttemptMs = 0L
            while (!carGatewayModeEnabled && passiveProximityEnabled && _bleEnabled.value && !manualDisconnectRequested) {
                delay(PROXIMITY_POLL_INTERVAL_MS)
                if (!passiveProximityEnabled || !_bleEnabled.value || manualDisconnectRequested) break
                val targetKey = effectiveBleKey()
                if (targetKey.isBlank()) continue
                if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) continue

                val now = System.currentTimeMillis()
                val isConnected = _connectionState.value == BleConnectionState.CONNECTED
                if (!isConnected) {
                    val decision = proximityEngine.evaluate(
                        ProximityInput(
                            connected = false,
                            rssiDbm = null,
                            isLocked = _closureState.value.locked,
                            anyDoorOpen = rawControllerState.snapshot.anyDoorOpen,
                            userPresentInCar = rawControllerState.snapshot.isUserPresent,
                            isDriving = isVehicleDriving(),
                            isRemoteStartActive = _remoteStartActive.value,
                            nowMs = now
                        )
                    )
                    _proximityStatus.value = formatProximityStatus(decision.status)
                    if (profileStore.find(targetKey)?.bleAddress != null) {
                        ensurePersistentBackgroundGatt()
                    }
                    continue
                }

                val ctrl = synchronized(controllerLock) { controller } ?: continue
                if (ctrl.hasUrgentCommandPending()) continue

                if (!_sessionReady.value) {
                    // Throttle VCSEC warmup attempts to at most once every 30s (never spam VCSEC every 2s!)
                    if (hasLocalKeyPair() &&
                        _enrollmentState.value != EnrollmentState.NOT_ENROLLED &&
                        now - lastVcsecWarmupAttemptMs >= 30_000L
                    ) {
                        lastVcsecWarmupAttemptMs = now
                        val warmed = runCatching { ctrl.warmVcsecSession() }.getOrDefault(false)
                        if (warmed) {
                            markKeyVerifiedNow("Proximity VCSEC warmup")
                        }
                    }
                    tick++
                    if (!_sessionReady.value) continue
                }

                // Poll gatt.readRemoteRssi() every 400ms with zero blocking on body state reads
                val rawRssi = runCatching { ctrl.readRemoteRssi() }.getOrNull()
                if (rawRssi != null) {
                    _currentRssi.value = rawRssi
                }

                tick++
                // Refresh body state lazily every ~2.4s (6 ticks) ONLY when not in active approach unlock range
                val approachingDoor = rawRssi != null && rawRssi >= ProximityPhoneKeyEngine.DEFAULT_APPROACH_UNLOCK_RSSI_DBM
                val shouldRefreshBody = (tick % BODY_STATE_REFRESH_EVERY_N_TICKS == 0) &&
                    !approachingDoor &&
                    !ctrl.hasUrgentCommandPending() &&
                    (now - lastUserCommandEpochMs >= 2_000L)
                if (shouldRefreshBody) {
                    runCatching { ctrl.refreshBodyState(background = true) }
                }

                val snap = rawControllerState.snapshot
                val decision = proximityEngine.evaluate(
                    ProximityInput(
                        connected = true,
                        rssiDbm = rawRssi,
                        isLocked = snap.isLocked ?: _closureState.value.locked,
                        anyDoorOpen = snap.anyDoorOpen,
                        userPresentInCar = snap.isUserPresent,
                        isDriving = isVehicleDriving(),
                        isRemoteStartActive = _remoteStartActive.value,
                        nowMs = System.currentTimeMillis()
                    )
                )
                _proximityStatus.value = formatProximityStatus(decision.status)

                if (decision.playDoorOpenChime) {
                    lockSoundPlayer.playUnlockChime()
                }

                when (decision.action) {
                    ProximityAction.LOCK_WALK_AWAY -> {
                        diagnosticsLog.info("Phone Key: Walk-Away Auto-Lock (RSSI=${decision.smoothedRssi} dBm, < -86 dBm for 5s)")
                        val ok = executeCommandInternal("lock", emptyMap(), fromProximity = true)
                        if (ok && ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
                                LockSoundEvent.WALK_AWAY_LOCK,
                                isCarStartedOrDriving()
                            )
                        ) {
                            lockSoundPlayer.playLockChime()
                        }
                    }
                    ProximityAction.UNLOCK_APPROACH -> {
                        diagnosticsLog.info("Phone Key: Instant Approach Unlock (RSSI=${decision.smoothedRssi} dBm)")
                        executeCommandInternal("unlock", emptyMap(), fromProximity = true)
                    }
                    ProximityAction.ENABLE_KEYLESS_DRIVE -> {
                        diagnosticsLog.info("Phone Key: Zero-Delay Keyless Drive enabled (RSSI=${decision.smoothedRssi} dBm)")
                        executeCommandInternal("drive", emptyMap(), fromProximity = true)
                    }
                    ProximityAction.NONE -> Unit
                }
            }
        }
    }

    private fun stopProximityMonitor() {
        proximityMonitorJob?.cancel()
        proximityMonitorJob = null
    }

    private fun isCarStartedOrDriving(): Boolean {
        val tel = _bleTelemetry.value
        return ProximityPhoneKeyEngine.isCarStartedOrDriving(
            remoteStartActive = _remoteStartActive.value,
            gear = tel?.gear,
            speedKmh = tel?.speed
        )
    }

    private fun isVehicleDriving(): Boolean {
        val tel = _bleTelemetry.value
        return ProximityPhoneKeyEngine.isCarStartedOrDriving(
            remoteStartActive = false,
            gear = tel?.gear,
            speedKmh = tel?.speed
        )
    }

    private fun formatProximityStatus(status: ProximityStatusCode): String = when (status) {
        ProximityStatusCode.DISCONNECTED -> "BLE Offline · Phone Key waiting"
        ProximityStatusCode.MONITORING -> "Phone Key Active"
        ProximityStatusCode.WALK_AWAY_ARMED -> "Walk-Away Armed · Silent Watch"
        ProximityStatusCode.APPROACHING_SILENT -> "Approaching (Silent)"
        ProximityStatusCode.UNLOCKING_CLOSE_RANGE -> "Unlocking at door…"
        ProximityStatusCode.LOCKING_WALK_AWAY -> "Walk-Away Auto-Locking…"
        ProximityStatusCode.ENABLING_DRIVE -> "Starting Keyless Drive…"
        ProximityStatusCode.DRIVE_READY -> "Ready to Drive"
    }

    fun setBackgroundTelemetrySyncEnabled(enabled: Boolean) {
        backgroundTelemetrySyncEnabled = enabled
        if (isBackgroundKeepAliveActive()) {
            backgroundIdleDisconnectJob?.cancel()
            backgroundIdleDisconnectJob = null
            if (_bleEnabled.value && !manualDisconnectRequested && _connectionState.value == BleConnectionState.DISCONNECTED) {
                scheduleAutoReconnect("Background telemetry sync enabled")
            }
        } else if (!isAppInForeground) {
            onAppBackgrounded()
        }
    }

    fun hasLocalKeyPair(): Boolean = keyManager.currentKey() != null

    fun setHeadlightsLit(lit: Boolean) {
        headlightsTimerJob?.cancel()
        _headlightsLit.value = lit
    }

    fun setActiveTarget(vin: String, savedBleKey: String = "") {
        val cleanSaved = savedBleKey.trim()
        if (cleanSaved.isNotBlank() && activeBleKey.isBlank()) {
            activeBleKey = cleanSaved
        }
        setActiveVin(vin)
    }

    fun findKnownVinForCar(car: DiscoveredTesla, knownVins: Collection<String> = emptyList()): String? {
        val candidates = buildSet {
            knownVins.map { it.trim().uppercase(Locale.US) }.filter { VinUtils.isValidVin(it) }.forEach { add(it) }
            profileStore.profiles.value.orEmpty()
                .map { it.vin.trim().uppercase(Locale.US) }
                .filter { VinUtils.isValidVin(it) }
                .forEach { add(it) }
        }
        if (TeslaBle.isVehicleLocalName(car.localName)) {
            candidates.firstOrNull { TeslaBle.localName(it).equals(car.localName, ignoreCase = true) }?.let { return it }
        }
        profileStore.profiles.value.orEmpty().firstOrNull { profile ->
            VinUtils.isValidVin(profile.vin) &&
                profile.bleAddress.equals(car.address, ignoreCase = true)
        }?.let { return it.vin.trim().uppercase(Locale.US) }
        return null
    }

    fun setActiveVin(vin: String) {
        val normalized = vin.trim().uppercase(Locale.US)
        val previousKey = effectiveBleKey()
        val previousAddress = previousKey.takeIf { it.isNotBlank() }?.let { profileStore.find(it)?.bleAddress }
            ?: _rememberedBleAddress.value
        val wasConnectedOrConnecting = _connectionState.value == BleConnectionState.CONNECTED ||
            _connectionState.value == BleConnectionState.CONNECTING
        val wasVinLess = !VinUtils.isValidVin(activeVin)

        if (normalized != activeVin) {
            _hasLiveBleTelemetry.value = false
            _bleTelemetry.value = null
            _bleLocation.value = null
            lastUploadedBleLocation = null
            _lastUpdatedEpochMs.value = null
            _lastInfotainmentEpochMs.value = null
            proximityEngine.reset()
        }
        activeVin = normalized

        if (VinUtils.isValidVin(normalized)) {
            val expectedName = TeslaBle.localName(normalized)
            val vinMismatchesConnectedCar = TeslaBle.isVehicleLocalName(previousKey) &&
                !expectedName.equals(previousKey, ignoreCase = true)

            activeBleKey = normalized
            onBleKeyChangedListener?.invoke(normalized)
            _rememberedBleAddress.value = profileStore.find(normalized)?.bleAddress ?: previousAddress

            val expected = expectedLocalName(normalized)
            _discoveredCars.update { current ->
                current.map { car ->
                    car.copy(isExpectedVinMatch = expected != null && car.localName.equals(expected, ignoreCase = true))
                }.sortedWith(
                    compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                        .thenByDescending { it.isTeslaMatch }
                        .thenByDescending { it.rssi }
                )
            }

            if (vinMismatchesConnectedCar) {
                _lastError.value = "შეყვანილი VIN არ ემთხვევა დაკავშირებულ Tesla-ს ($previousKey). გადაამოწმეთ 17-ნიშნა VIN კოდი."
            } else {
                _lastError.value = null
            }

            // If user just provided their real 17-char VIN after connecting via BLE Scan,
            // carry over the remembered BLE address synchronously in a coroutine, swap to the
            // VIN-personalized controller, and immediately reconnect + fetch full telemetry.
            if (wasVinLess && previousAddress != null && _bleEnabled.value && !vinMismatchesConnectedCar) {
                manualDisconnectRequested = false
                reconnectJob?.cancel()
                connectJob?.cancel()
                val gen = connectGeneration.incrementAndGet()
                connectJob = scope.launch {
                    _isConnecting.value = true
                    try {
                        rememberVehicleAddress(normalized, previousAddress)
                        sessionStore.clear(normalized)
                        val ctrl = swapController(normalized)
                        delay(GATT_RESET_DELAY_MS)
                        val ok = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) {
                            if (ctrl.connect() is CommandOutcome.Success) {
                                _isVerifyingKey.value = true
                                updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
                                when (ctrl.checkPaired()) {
                                    true -> {
                                        markKeyVerifiedNow("VIN upgrade handshake")
                                        autoTelemetrySyncedForLink = true
                                        ctrl.refreshBodyState(background = true)
                                        val refreshRes = ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                                        if (refreshRes is CommandOutcome.Failure && refreshRes.kind != FailureKind.ASLEEP) {
                                            _lastError.value = refreshRes.message
                                        } else {
                                            _lastError.value = null
                                        }
                                    }
                                    false -> markKeyUnauthorizedNow()
                                    null -> {
                                        _isVerifyingKey.value = false
                                        updateBleKeyStatus(pairedState = BleKeyPairedState.UNPAIRED)
                                    }
                                }
                                true
                            } else {
                                false
                            }
                        }
                        if (ok != true && wasConnectedOrConnecting) {
                            ctrl.disconnect()
                            scheduleAutoReconnect("VIN upgrade reconnect")
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        _lastError.value = e.message ?: "BLE reconnect failed"
                    } finally {
                        if (connectGeneration.get() == gen) {
                            _isConnecting.value = false
                            _isVerifyingKey.value = false
                            if (_connectionState.value == BleConnectionState.CONNECTING) {
                                _connectionState.value = BleConnectionState.DISCONNECTED
                            }
                        }
                    }
                }
                return
            }

            val currentCtrl = synchronized(controllerLock) { controller }
            if (currentCtrl == null || currentCtrl.vin != normalized) {
                swapController(normalized)
            }
            return
        }

        val effectiveKey = effectiveBleKey()
        _rememberedBleAddress.value = effectiveKey.takeIf { it.isNotBlank() }?.let { profileStore.find(it)?.bleAddress }

        val expected = expectedLocalName(normalized)
        _discoveredCars.update { current ->
            current.map { car ->
                car.copy(isExpectedVinMatch = expected != null && car.localName.equals(expected, ignoreCase = true))
            }.sortedWith(
                compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                    .thenByDescending { it.isTeslaMatch }
                    .thenByDescending { it.rssi }
            )
        }

        if (effectiveKey.isNotBlank()) {
            val currentCtrl = synchronized(controllerLock) { controller }
            if (currentCtrl == null || currentCtrl.vin != effectiveKey) {
                swapController(effectiveKey)
            }
        }
    }

    fun setShowAllBleDevices(showAll: Boolean) {
        if (_showAllBleDevices.value == showAll) return
        _showAllBleDevices.value = showAll
        if (_connectionState.value == BleConnectionState.SCANNING) {
            startScan(activeVin)
        }
    }

    fun startScan(vin: String = activeVin, autoConnectMatched: Boolean = true) {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return
        }
        val normalizedVin = vin.trim().uppercase(Locale.US)
        val hasValidVin = VinUtils.isValidVin(normalizedVin)
        lastScanUsedVinFilter = hasValidVin
        if (hasValidVin) {
            val vinInfo = VinUtils.parseVinInfo(normalizedVin)
            if (vinInfo != null && !vinInfo.isBlePhoneKeySupported) {
                _lastError.value = "Pre-2021 Model S and Model X do not support Tesla BLE Phone Key."
                return
            }
            setActiveVin(normalizedVin)
        }
        if (!BlePermissions.canScan(context)) {
            _lastError.value = "Bluetooth permission is missing."
            return
        }
        if (!BlePermissions.isBluetoothOn(context)) {
            _lastError.value = "Bluetooth is turned off."
            return
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R && !BlePermissions.isLocationOn(context)) {
            _lastError.value = "Location services must be enabled on Android 11 or older."
            return
        }

        // Pause persistent background GATT watch while actively scanning for a vehicle
        persistentGattJob?.cancel()
        persistentGattJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        scanJob?.cancel()
        _lastError.value = null
        _autoConnectStatus.value = null
        _discoveredCars.value = emptyList()
        _nearbyBleCount.value = 0
        _nearbyBleDevices.value = emptyList()
        _isScanning.value = true
        _connectionState.value = BleConnectionState.SCANNING

        val expected = if (hasValidVin) expectedLocalName(normalizedVin) else null
        val includeAll = false
        val seenRawAddresses = java.util.Collections.synchronizedSet(HashSet<String>())
        val autoConnectTriggered = AtomicBoolean(false)
        diagnosticsLog.info("Scanning for Tesla BLE vehicle (VIN target=${expected ?: "ANY"}, autoConnect=$autoConnectMatched)")

        scanJob = scope.launch {
            try {
                val rememberedAddresses = buildSet {
                    val key = effectiveBleKey()
                    if (key.isNotBlank()) {
                        profileStore.find(key)?.bleAddress?.let { add(it) }
                    }
                    profileStore.profiles.value.orEmpty().mapNotNull { it.bleAddress }.forEach { add(it) }
                }

                scanner.sightings(
                    name = expected,
                    includeAllNearby = includeAll,
                    rememberedAddresses = rememberedAddresses,
                    onRawPacket = { addr ->
                        if (seenRawAddresses.add(addr.uppercase(Locale.US))) {
                            _nearbyBleCount.value = seenRawAddresses.size
                        }
                    },
                    onNearbyDevice = { nearby ->
                        val addr = nearby.device.address
                        if (_discoveredCars.value.none { it.address.equals(addr, ignoreCase = true) }) {
                            val cleanName = TeslaBle.sanitizeAdvName(nearby.name).ifEmpty { addr }
                            val fallbackEntry = DiscoveredTesla(
                                device = nearby.device,
                                localName = cleanName,
                                address = addr,
                                rssi = nearby.rssi,
                                isExpectedVinMatch = false,
                                isConnectable = nearby.connectable,
                                isTeslaMatch = false,
                                alreadyConnected = false
                            )
                            _nearbyBleDevices.update { current ->
                                val existing = current.firstOrNull { it.address.equals(addr, ignoreCase = true) }
                                val mergedName = when {
                                    !cleanName.equals(addr, ignoreCase = true) -> cleanName
                                    existing != null && !existing.localName.equals(addr, ignoreCase = true) -> existing.localName
                                    else -> addr
                                }
                                val merged = fallbackEntry.copy(localName = mergedName)
                                (current.filterNot { it.address.equals(addr, ignoreCase = true) } + merged)
                                    .sortedByDescending { it.rssi }
                                    .take(15)
                            }
                        }
                    }
                ).collect { sighting ->
                    _nearbyBleDevices.update { list ->
                        list.filterNot { it.address.equals(sighting.device.address, ignoreCase = true) }
                    }
                    val isMatch = expected != null && sighting.name.equals(expected, ignoreCase = true)
                    val entry = DiscoveredTesla(
                        device = sighting.device,
                        localName = sighting.name,
                        address = sighting.device.address,
                        rssi = sighting.rssi,
                        isExpectedVinMatch = isMatch,
                        isConnectable = sighting.connectable,
                        isTeslaMatch = sighting.isTeslaMatch,
                        alreadyConnected = sighting.alreadyConnected
                    )
                    if (isMatch) {
                        _currentRssi.value = sighting.rssi
                    }
                    var latestMerged = entry
                    _discoveredCars.update { list ->
                        val existing = list.firstOrNull { it.address.equals(entry.address, ignoreCase = true) }
                        val merged = if (existing != null) {
                            val bestName = TeslaBle.pickBestVehicleAdvName(
                                expected,
                                entry.localName.takeIf { !it.startsWith("Tesla BLE (") && !it.startsWith("BLE ") },
                                existing.localName.takeIf { !it.startsWith("Tesla BLE (") && !it.startsWith("BLE ") },
                                entry.localName,
                                existing.localName
                            ) ?: entry.localName
                            val bestVinMatch = expected != null && bestName.equals(expected, ignoreCase = true)
                            entry.copy(
                                localName = bestName,
                                isExpectedVinMatch = bestVinMatch || existing.isExpectedVinMatch,
                                isTeslaMatch = existing.isTeslaMatch || entry.isTeslaMatch,
                                alreadyConnected = existing.alreadyConnected || entry.alreadyConnected
                            )
                        } else {
                            entry
                        }
                        latestMerged = merged
                        val updated = list.filterNot { it.address.equals(entry.address, ignoreCase = true) } + merged
                        updated.sortedWith(
                            compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                                .thenByDescending { it.isTeslaMatch }
                                .thenByDescending { it.alreadyConnected }
                                .thenByDescending { it.rssi }
                        )
                    }
                    if (autoConnectMatched && latestMerged.isExpectedVinMatch && autoConnectTriggered.compareAndSet(false, true)) {
                        diagnosticsLog.info("100% VIN BLE match (${latestMerged.localName} / ${latestMerged.address}) — auto-connecting immediately")
                        _autoConnectStatus.value = "ნაპოვნია 100% დამთხვევით (${latestMerged.localName}) — უკავშირდება..."
                        connect(latestMerged, normalizedVin, autoEnroll = false, preserveAutoConnectStatus = true)
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _lastError.value = e.message ?: "Bluetooth scan failed"
            } finally {
                _isScanning.value = false
                if (_connectionState.value == BleConnectionState.SCANNING) {
                    _connectionState.value = BleConnectionState.DISCONNECTED
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _isScanning.value = false
        if (!_isConnecting.value) {
            _autoConnectStatus.value = null
        }
        if (_connectionState.value == BleConnectionState.SCANNING) {
            _connectionState.value = BleConnectionState.DISCONNECTED
        }
    }

    fun connect(
        car: DiscoveredTesla,
        vin: String = activeVin,
        autoEnroll: Boolean = false,
        preserveAutoConnectStatus: Boolean = false
    ) {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return
        }
        val targetKey = resolveBleKeyForCar(car, vin) ?: return
        if (!preserveAutoConnectStatus) {
            _autoConnectStatus.value = null
        }
        _isConnecting.value = !autoEnroll
        _isPairing.value = autoEnroll
        stopScan()
        reconnectJob?.cancel()
        persistentGattJob?.cancel()
        persistentGattJob = null
        connectJob?.cancel()
        pairJob?.cancel()
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = null
        manualDisconnectRequested = false
        _lastError.value = null
        _connectionState.value = BleConnectionState.CONNECTING

        val job = scope.launch {
            try {
                val ctrl = ensureController(targetKey)
                // Always close any prior GATT handle cleanly and settle before opening a new one
                ctrl.disconnect()
                delay(GATT_RESET_DELAY_MS)
                rememberVehicleAddress(targetKey, car.address, car.localName)

                val completed = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) {
                    if (autoEnroll) {
                        keyManager.getOrCreateKey()
                        refreshBleKeyStatus()
                        // Verify VCSEC whitelist first so an already-enrolled key never triggers a redundant card tap
                        _isVerifyingKey.value = true
                        updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
                        val alreadyPaired = runCatching { ctrl.checkPaired() }.getOrNull()
                        _isVerifyingKey.value = false
                        if (alreadyPaired == true) {
                            markKeyVerifiedNow("Key already whitelisted on vehicle")
                            autoTelemetrySyncedForLink = true
                            ctrl.refreshBodyState(background = true)
                            if (VinUtils.isValidVin(activeVin)) {
                                ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                            }
                        } else {
                            when (val outcome = ctrl.requestPairing("owner")) {
                                is CommandOutcome.Success -> {
                                    _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                                    updateBleKeyStatus(pairedState = BleKeyPairedState.PENDING_APPROVAL)
                                    _lastError.value = null
                                    startEnrollmentVerificationPolling(targetKey)
                                }
                                is CommandOutcome.Failure -> {
                                    _lastError.value = outcome.message
                                }
                            }
                        }
                    } else {
                        when (val outcome = ctrl.connect()) {
                            is CommandOutcome.Success -> {
                                _lastError.value = null
                                _isVerifyingKey.value = true
                                updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
                                val paired = ctrl.checkPaired()
                                when (paired) {
                                    true -> {
                                        markKeyVerifiedNow("BLE connect handshake")
                                        autoTelemetrySyncedForLink = true
                                        ctrl.refreshBodyState(background = true)
                                        if (VinUtils.isValidVin(activeVin)) {
                                            val refreshRes = ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                                            if (refreshRes is CommandOutcome.Failure && refreshRes.kind != FailureKind.ASLEEP) {
                                                _lastError.value = refreshRes.message
                                            }
                                        }
                                    }
                                    false -> {
                                        markKeyUnauthorizedNow()
                                    }
                                    null -> {
                                        _isVerifyingKey.value = false
                                        updateBleKeyStatus(pairedState = BleKeyPairedState.UNPAIRED)
                                    }
                                }
                            }
                            is CommandOutcome.Failure -> {
                                _lastError.value = outcome.message
                            }
                        }
                    }
                    true
                }

                if (completed == null) {
                    ctrl.disconnect()
                    _lastError.value = "BLE connection timed out (15s). Tap Reconnect to try again."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _lastError.value = e.message ?: "Bluetooth connection failed"
            } finally {
                _isConnecting.value = false
                _isPairing.value = false
                _isVerifyingKey.value = false
                _autoConnectStatus.value = null
                if (_connectionState.value == BleConnectionState.CONNECTING) {
                    _connectionState.value = BleConnectionState.DISCONNECTED
                }
            }
        }
        if (autoEnroll) pairJob = job else connectJob = job
    }

    fun autoConnectIfRemembered(vinOrBleKey: String) {
        if (!_bleEnabled.value || autoConnectAttempted || carGatewayModeEnabled) return
        if (refreshOfficialTeslaCoexistenceStatus()) {
            diagnosticsLog.info("Skipping auto-BLE connect — yielding BLE slot to official Tesla app")
            return
        }
        val normalized = vinOrBleKey.trim()
        val key = when {
            VinUtils.isValidVin(normalized.uppercase(Locale.US)) -> normalized.uppercase(Locale.US)
            normalized.isNotBlank() -> normalized
            else -> effectiveBleKey()
        }
        if (key.isBlank()) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return
        val savedAddress = profileStore.find(key)?.bleAddress ?: return
        if (_connectionState.value == BleConnectionState.CONNECTED || _connectionState.value == BleConnectionState.CONNECTING) {
            return
        }
        autoConnectAttempted = true
        manualDisconnectRequested = false
        if (VinUtils.isValidVin(key)) {
            setActiveVin(key)
        } else {
            activeBleKey = key
            _rememberedBleAddress.value = savedAddress
        }
        connectJob?.cancel()
        val gen = connectGeneration.incrementAndGet()
        connectJob = scope.launch {
            _isConnecting.value = true
            try {
                val ctrl = ensureController(key)
                diagnosticsLog.info("Auto-connecting to remembered vehicle $savedAddress")
                val ok = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) {
                    if (ctrl.connect() is CommandOutcome.Success) {
                        _isVerifyingKey.value = true
                        updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
                        when (ctrl.checkPaired()) {
                            true -> {
                                markKeyVerifiedNow("Remembered vehicle auto-connect")
                                autoTelemetrySyncedForLink = true
                                ctrl.refreshBodyState(background = true)
                                if (VinUtils.isValidVin(activeVin)) {
                                    ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                                }
                            }
                            false -> markKeyUnauthorizedNow()
                            null -> {
                                _isVerifyingKey.value = false
                                updateBleKeyStatus(pairedState = BleKeyPairedState.UNPAIRED)
                            }
                        }
                        true
                    } else {
                        false
                    }
                }
                if (ok != true) {
                    ctrl.disconnect()
                    scheduleAutoReconnect("Initial auto-connect failed")
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                scheduleAutoReconnect("Auto-connect error")
            } finally {
                if (connectGeneration.get() == gen) {
                    _isConnecting.value = false
                    _isVerifyingKey.value = false
                    if (_connectionState.value == BleConnectionState.CONNECTING) {
                        _connectionState.value = BleConnectionState.DISCONNECTED
                    }
                }
            }
        }
    }

    /**
     * Cancels any stuck connect/pair/scan jobs, tears down GATT cleanly, clears errors,
     * waits 300ms, and performs a fresh BLE connection attempt with a 15-second timeout.
     */
    fun reconnectActiveVehicle(vin: String = activeVin) {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return
        }
        val targetKey = resolveBleKeyForAction(vin) ?: return
        stopScan()
        reconnectJob?.cancel()
        persistentGattJob?.cancel()
        persistentGattJob = null
        connectJob?.cancel()
        pairJob?.cancel()
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = null
        confirmWatchdogJob?.cancel()
        manualDisconnectRequested = false
        _lastError.value = null
        _autoConnectStatus.value = null
        _isPairing.value = false
        _isConnecting.value = true
        _connectionState.value = BleConnectionState.CONNECTING

        val gen = connectGeneration.incrementAndGet()
        connectJob = scope.launch {
            try {
                val ctrl = ensureController(targetKey)
                ctrl.disconnect()
                delay(GATT_RESET_DELAY_MS)

                val completed = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) {
                    when (val outcome = ctrl.connect()) {
                        is CommandOutcome.Success -> {
                            _lastError.value = null
                            _isVerifyingKey.value = true
                            updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
                            when (ctrl.checkPaired()) {
                                true -> {
                                    markKeyVerifiedNow("Reconnect handshake")
                                    autoTelemetrySyncedForLink = true
                                    ctrl.refreshBodyState(background = true)
                                    if (VinUtils.isValidVin(activeVin)) {
                                        ctrl.refresh(LIVE_TELEMETRY_CATEGORIES, wake = false, background = true)
                                    }
                                }
                                false -> markKeyUnauthorizedNow()
                                null -> {
                                    _isVerifyingKey.value = false
                                    updateBleKeyStatus(pairedState = BleKeyPairedState.UNPAIRED)
                                }
                            }
                        }
                        is CommandOutcome.Failure -> {
                            _lastError.value = outcome.message
                        }
                    }
                    true
                }

                if (completed == null) {
                    ctrl.disconnect()
                    _lastError.value = "BLE reconnect timed out (15s). Please try again near the vehicle."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _lastError.value = e.message ?: "BLE reconnect failed"
            } finally {
                if (connectGeneration.get() == gen) {
                    _isConnecting.value = false
                    _isPairing.value = false
                    _isVerifyingKey.value = false
                    if (_connectionState.value == BleConnectionState.CONNECTING) {
                        _connectionState.value = BleConnectionState.DISCONNECTED
                    }
                }
            }
        }
    }

    /**
     * Disconnects active BLE GATT, removes cached paired MAC address/session state for [vin],
     * and optionally regenerates the phone's EC P-256 keypair without clearing Android app cache.
     */
    fun forgetBleVehicle(vin: String = activeVin, regenerateKeypair: Boolean = false) {
        manualDisconnectRequested = true
        stopScan()
        stopProximityMonitor()
        proximityEngine.reset()
        reconnectJob?.cancel()
        persistentGattJob?.cancel()
        persistentGattJob = null
        connectJob?.cancel()
        pairJob?.cancel()
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = null
        confirmWatchdogJob?.cancel()
        optimisticExpiryJob?.cancel()

        val keysToClear = buildSet {
            val normalizedVin = vin.trim().uppercase(Locale.US)
            if (normalizedVin.isNotBlank()) add(normalizedVin)
            if (activeVin.isNotBlank()) add(activeVin)
            if (activeBleKey.isNotBlank()) add(activeBleKey)
        }
        synchronized(optimisticLock) {
            optimisticOverlay = OptimisticOverlay()
            optimisticAppliedAtMs = 0L
            lastCommandCompletedEpochMs = 0L
        }
        synchronized(controllerLock) {
            if (regenerateKeypair) {
                controller?.resetKey()
            } else {
                controller?.disconnect()
            }
        }
        keysToClear.forEach { key ->
            sessionStore.clear(key)
            profileStore.removeNow(key)
        }
        if (regenerateKeypair) {
            runCatching { keyManager.replaceWithNewKey() }
            diagnosticsLog.info("Regenerated phone EC P-256 BLE keypair")
        }
        activeBleKey = ""
        onBleKeyChangedListener?.invoke("")
        autoConnectAttempted = false
        autoTelemetrySyncedForLink = false
        _rememberedBleAddress.value = null
        _discoveredCars.value = emptyList()
        _nearbyBleCount.value = 0
        _nearbyBleDevices.value = emptyList()
        _enrollmentState.value = EnrollmentState.NOT_ENROLLED
        _sessionReady.value = false
        _isScanning.value = false
        _isConnecting.value = false
        _isPairing.value = false
        _isVerifyingKey.value = false
        _autoConnectStatus.value = null
        _connectionState.value = BleConnectionState.DISCONNECTED
        _hasLiveBleTelemetry.value = false
        _bleTelemetry.value = null
        _lastUpdatedEpochMs.value = null
        _lastInfotainmentEpochMs.value = null
        _commandConfirmation.value = null
        _currentRssi.value = null
        _proximityStatus.value = null
        _lastError.value = null
        _bleKeyStatus.value = buildBleKeyStatus(BleKeyPairedState.UNPAIRED, null)
    }

    fun disconnect() {
        manualDisconnectRequested = true
        stopScan()
        stopProximityMonitor()
        proximityEngine.reset()
        reconnectJob?.cancel()
        persistentGattJob?.cancel()
        persistentGattJob = null
        connectJob?.cancel()
        pairJob?.cancel()
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = null
        confirmWatchdogJob?.cancel()
        synchronized(controllerLock) {
            controller?.disconnect()
        }
        _isConnecting.value = false
        _isPairing.value = false
        _isVerifyingKey.value = false
        _autoConnectStatus.value = null
        _connectionState.value = BleConnectionState.DISCONNECTED
        _sessionReady.value = false
    }

    fun sendAddKeyToWhitelist() {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return
        }
        val targetKey = resolveBleKeyForAction(activeVin) ?: return
        stopScan()
        reconnectJob?.cancel()
        pairJob?.cancel()
        verifyEnrollmentPollJob?.cancel()
        verifyEnrollmentPollJob = null
        manualDisconnectRequested = false
        _lastError.value = null
        _isPairing.value = true

        val myPairGen = pairGeneration.incrementAndGet()
        pairJob = scope.launch {
            try {
                keyManager.getOrCreateKey()
                refreshBleKeyStatus()
                val ctrl = ensureController(targetKey)
                val completed = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) {
                    // Check if the car ALREADY whitelisted this phone's key before requesting NFC card tap
                    _isVerifyingKey.value = true
                    updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
                    val alreadyPaired = runCatching { ctrl.checkPaired() }.getOrNull()
                    _isVerifyingKey.value = false
                    if (alreadyPaired == true) {
                        markKeyVerifiedNow("Key already whitelisted")
                        autoTelemetrySyncedForLink = true
                        ctrl.refreshBodyState(background = true)
                        if (VinUtils.isValidVin(activeVin)) {
                            ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                        }
                    } else {
                        when (val outcome = ctrl.requestPairing("owner")) {
                            is CommandOutcome.Success -> {
                                _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                                updateBleKeyStatus(pairedState = BleKeyPairedState.PENDING_APPROVAL)
                                _lastError.value = null
                                startEnrollmentVerificationPolling(targetKey)
                            }
                            is CommandOutcome.Failure -> {
                                _lastError.value = outcome.message
                            }
                        }
                    }
                    true
                }
                if (completed == null) {
                    ctrl.disconnect()
                    _lastError.value = "Key pairing request timed out (15s). Tap Reconnect and try again."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _lastError.value = e.message ?: "Key pairing failed"
            } finally {
                if (pairGeneration.get() == myPairGen) {
                    _isPairing.value = false
                    _isVerifyingKey.value = false
                    if (_connectionState.value == BleConnectionState.CONNECTING) {
                        _connectionState.value = BleConnectionState.DISCONNECTED
                    }
                }
            }
        }
    }

    fun refreshSession() {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return
        }
        val targetKey = resolveBleKeyForAction(activeVin) ?: return
        _lastError.value = null
        connectJob?.cancel()
        val gen = connectGeneration.incrementAndGet()
        connectJob = scope.launch {
            _isConnecting.value = true
            _isVerifyingKey.value = true
            updateBleKeyStatus(pairedState = BleKeyPairedState.VERIFYING)
            try {
                keyManager.getOrCreateKey()
                refreshBleKeyStatus()
                val ctrl = ensureController(targetKey)
                val completed = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) {
                    val paired = ctrl.checkPaired()
                    when (paired) {
                        true -> {
                            markKeyVerifiedNow("Manual session verify")
                            autoTelemetrySyncedForLink = true
                            ctrl.refreshBodyState(background = true)
                            if (VinUtils.isValidVin(activeVin)) {
                                ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                            }
                        }
                        false -> {
                            markKeyUnauthorizedNow("გასაღები ჯერ არ არის დადასტურებული მანქანაზე. მიადეთ NFC ბარათი კონსოლზე და დაადასტურეთ ეკრანზე.")
                        }
                        null -> {
                            _isVerifyingKey.value = false
                            updateBleKeyStatus(pairedState = BleKeyPairedState.UNPAIRED)
                            _lastError.value = ctrl.state.value.lastFailure?.message
                                ?: "Could not verify key status over BLE."
                        }
                    }
                    true
                }
                if (completed == null) {
                    ctrl.disconnect()
                    _lastError.value = "Session verification timed out (15s). Tap Reconnect to try again."
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                _lastError.value = e.message ?: "Could not verify key status over BLE."
            } finally {
                if (connectGeneration.get() == gen) {
                    _isConnecting.value = false
                    _isVerifyingKey.value = false
                    if (_connectionState.value == BleConnectionState.CONNECTING) {
                        _connectionState.value = BleConnectionState.DISCONNECTED
                    }
                }
            }
        }
    }

    private fun scheduleAutoReconnect(reason: String) {
        if (!_bleEnabled.value || manualDisconnectRequested || carGatewayModeEnabled) return
        if (!isAppInForeground && !isBackgroundKeepAliveActive()) return
        val targetKey = effectiveBleKey()
        if (targetKey.isBlank()) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return
        if (profileStore.find(targetKey)?.bleAddress.isNullOrBlank()) return
        if (_isPairing.value || _isScanning.value || _connectionState.value == BleConnectionState.CONNECTED) return

        diagnosticsLog.info("Starting persistent background GATT watch ($reason)")
        ensurePersistentBackgroundGatt()
        return
    }

    fun scheduleVentAutoClose(minutes: Int) {
        val clamped = minutes.coerceIn(0, 240)
        ventAutoCloseJob?.cancel()
        if (clamped <= 0) {
            _ventAutoCloseDeadlineMs.value = null
            return
        }
        val durationMs = clamped * 60_000L
        val deadline = System.currentTimeMillis() + durationMs
        _ventAutoCloseDeadlineMs.value = deadline
        diagnosticsLog.info("Window vent auto-close scheduled in $clamped min")
        ventAutoCloseJob = scope.launch {
            delay(durationMs)
            _ventAutoCloseDeadlineMs.value = null
            diagnosticsLog.info("Window vent auto-close timer expired — sending windows-close")
            executeCommandInternal("windows-close", emptyMap(), fromProximity = false)
        }
    }

    fun cancelVentAutoClose() {
        ventAutoCloseJob?.cancel()
        ventAutoCloseJob = null
        _ventAutoCloseDeadlineMs.value = null
    }

    fun executeCommand(commandId: String, args: Map<String, String> = emptyMap()) {
        if (commandId == "windows-close") {
            cancelVentAutoClose()
        }
        scope.launch {
            executeCommandAwait(commandId, args)
        }
    }

    suspend fun executeCommandAwait(commandId: String, args: Map<String, String> = emptyMap()): Boolean =
        executeCommandInternal(commandId, args, fromProximity = false)

    private suspend fun executeCommandInternal(
        commandId: String,
        args: Map<String, String>,
        fromProximity: Boolean
    ): Boolean {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return false
        }
        val targetKey = resolveBleKeyForAction(activeVin) ?: return false
        _lastError.value = null
        lastUserCommandEpochMs = System.currentTimeMillis()
        confirmWatchdogJob?.cancel()

        if (commandId == "windows-close") {
            cancelVentAutoClose()
        }

        if (commandId == "flash-lights") {
            headlightsTimerJob?.cancel()
            _headlightsLit.value = true
            headlightsTimerJob = scope.launch {
                delay(3_200L)
                _headlightsLit.value = false
            }
        }

        // Instant optimistic UI & live RTDB feedback (< 16ms) before BLE roundtrip completes
        val appliedOptimistic = applyOptimisticForCommand(commandId, args)

        val expectation = buildExpectation(commandId, args)
        val domain = expectation?.domain ?: domainForCommand(commandId)
        _commandConfirmation.value = if (expectation != null) {
            CommandConfirmationState(domain = domain, commandId = commandId, unconfirmed = false, retrying = false)
        } else {
            null
        }

        val ctrl = ensureController(targetKey)
        val rawOutcome = ctrl.execute(commandId, args)
        val outcome = if (rawOutcome is CommandOutcome.Failure &&
            io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError(rawOutcome.message)
        ) {
            CommandOutcome.Success(io.github.teslablecontrol.protocol.vehicle.CommandResult.Done)
        } else {
            rawOutcome
        }
        return when (outcome) {
            is CommandOutcome.Success -> {
                _lastError.value = null
                val completedAt = System.currentTimeMillis()
                lastUserCommandEpochMs = completedAt
                lastCommandCompletedEpochMs = completedAt
                val wasStartedOrDriving = isCarStartedOrDriving()
                if (commandId == "drive") {
                    remoteStartTimerJob?.cancel()
                    _remoteStartActive.value = true
                    remoteStartTimerJob = scope.launch {
                        delay(REMOTE_START_WINDOW_MS)
                        _remoteStartActive.value = false
                    }
                } else if (commandId == "lock") {
                    remoteStartTimerJob?.cancel()
                    _remoteStartActive.value = false
                }
                if (!fromProximity) {
                    proximityEngine.onManualCommandSucceeded(commandId, completedAt)
                    if (commandId == "lock" && ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
                            LockSoundEvent.MANUAL_LOCK,
                            wasStartedOrDriving
                        )
                    ) {
                        lockSoundPlayer.playLockChime()
                    } else if (commandId == "unlock" && ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
                            LockSoundEvent.MANUAL_UNLOCK,
                            wasStartedOrDriving
                        )
                    ) {
                        lockSoundPlayer.playUnlockChime()
                    }
                }
                if (expectation != null) {
                    startConfirmationWatchdog(ctrl, commandId, args, expectation)
                } else {
                    // Quick single-category refresh for non-expectation commands (e.g. seat heater, wake)
                    val targetedCats = targetedCategoriesForCommand(commandId)
                    confirmWatchdogJob?.cancel()
                    confirmWatchdogJob = scope.launch {
                        delay(FAST_CONFIRM_DELAY_MS)
                        if (ctrl.hasUrgentCommandPending()) return@launch
                        if (targetedCats.isNotEmpty() && VinUtils.isValidVin(activeVin)) {
                            ctrl.refresh(targetedCats, wake = false, background = true)
                        } else {
                            ctrl.refreshBodyState(background = true)
                        }
                    }
                }
                true
            }
            is CommandOutcome.Failure -> {
                if (appliedOptimistic) {
                    rollbackOptimisticForCommand(commandId, args)
                }
                val needsVinForCrypto = !VinUtils.isValidVin(activeVin) && commandId != "wake"
                val isTransientDrop = isTransientConnectionLoss(outcome.kind, outcome.message) ||
                    outcome.message.contains("busy", ignoreCase = true)
                if (isTransientDrop) {
                    // Never flash "connection to the vehicle was lost before it answered" as a red banner;
                    // cleanly reset GATT (disconnect -> close -> 400ms -> reconnect) silently in the background.
                    _lastError.value = null
                    ctrl.disconnect()
                    delay(GATT_RESET_DELAY_MS)
                    scheduleAutoReconnect("Silent GATT recovery after $commandId (${outcome.kind})")
                } else {
                    _lastError.value = if (needsVinForCrypto &&
                        (outcome.kind == FailureKind.NOT_PAIRED || outcome.kind == FailureKind.PROTOCOL || outcome.kind == FailureKind.REFUSED)
                    ) {
                        VIN_NEEDED_FOR_ENCRYPTED_COMMANDS
                    } else {
                        outcome.message
                    }
                    if (!needsVinForCrypto && outcome.kind == FailureKind.NOT_PAIRED) {
                        _sessionReady.value = false
                        _enrollmentState.value = EnrollmentState.NOT_ENROLLED
                    }
                }
                _commandConfirmation.value = CommandConfirmationState(
                    domain = domain,
                    commandId = commandId,
                    unconfirmed = true,
                    retrying = false
                )
                false
            }
        }
    }

    private fun startConfirmationWatchdog(
        ctrl: RealVehicleController,
        commandId: String,
        args: Map<String, String>,
        expectation: CommandExpectation
    ) {
        confirmWatchdogJob?.cancel()
        confirmWatchdogJob = scope.launch {
            // Fast targeted single-domain re-read at 350ms so real car confirmation arrives in < 1s
            delay(FAST_CONFIRM_DELAY_MS)
            if (ctrl.hasUrgentCommandPending()) return@launch
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(rawControllerState.snapshot)) {
                clearOptimisticForExpectation(expectation)
                _commandConfirmation.value = null
                return@launch
            }

            // Second quick check at ~1.55s total (covers HVAC compressor / actuator ramp-up)
            delay(1_200L)
            if (ctrl.hasUrgentCommandPending()) return@launch
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(rawControllerState.snapshot)) {
                clearOptimisticForExpectation(expectation)
                _commandConfirmation.value = null
                return@launch
            }

            // Third check at ~4.05s total before retrying once
            delay(2_500L)
            if (ctrl.hasUrgentCommandPending()) return@launch
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(rawControllerState.snapshot)) {
                clearOptimisticForExpectation(expectation)
                _commandConfirmation.value = null
                return@launch
            }

            // Still unconfirmed at ~4s -> mark unconfirmed and auto-retry once
            _commandConfirmation.value = CommandConfirmationState(
                domain = expectation.domain,
                commandId = commandId,
                unconfirmed = true,
                retrying = true
            )
            ctrl.execute(commandId, args)
            delay(900L)
            if (ctrl.hasUrgentCommandPending()) return@launch
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(rawControllerState.snapshot)) {
                clearOptimisticForExpectation(expectation)
                _commandConfirmation.value = null
            } else {
                clearOptimisticForExpectation(expectation)
                _commandConfirmation.value = CommandConfirmationState(
                    domain = expectation.domain,
                    commandId = commandId,
                    unconfirmed = true,
                    retrying = false
                )
            }
        }
    }

    private suspend fun readExpectedTarget(ctrl: RealVehicleController, expectation: CommandExpectation) {
        if (expectation.readBody) {
            ctrl.refreshBodyState(background = true)
        }
        if (expectation.categories.isNotEmpty()) {
            ctrl.refresh(expectation.categories, wake = false, background = true)
        }
    }

    suspend fun pollSilentlyIfConnected() {
        if (!_bleEnabled.value || manualDisconnectRequested || carGatewayModeEnabled) return
        if (!isAppInForeground && !isBackgroundKeepAliveActive()) return
        val targetKey = effectiveBleKey()
        if (targetKey.isBlank()) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return

        val now = System.currentTimeMillis()
        val lastUpdateMs = _lastUpdatedEpochMs.value
        val telemetryIsStale = lastUpdateMs != null && (now - lastUpdateMs > STALE_TELEMETRY_RECONNECT_MS)
        val cachedLocked = rawControllerState.snapshot.isLocked == true || _closureState.value.locked
        val cachedCharging = rawControllerState.snapshot.isCharging == true ||
            _bleTelemetry.value?.charging?.state.equals("Charging", ignoreCase = true)
        val cachedUserPresent = rawControllerState.snapshot.isUserPresent == true

        // Never compete with recent user commands or duplicate back-to-back foreground/resume triggers
        if (now - lastUserCommandEpochMs < USER_COMMAND_QUIET_WINDOW_MS) return
        // While backgrounded on a locked, unoccupied, non-charging car, throttle gentle checks to once per 60s
        if (!isAppInForeground && cachedLocked && !cachedCharging && !cachedUserPresent && (now - lastSilentPollCompletedMs < 60_000L)) {
            return
        }
        if (!telemetryIsStale && now - lastSilentPollCompletedMs < MIN_SILENT_POLL_INTERVAL_MS) return
        if (!silentPollInFlight.compareAndSet(false, true)) return

        silentPollDepth.incrementAndGet()
        try {
            val ctrl = ensureController(targetKey)
            if (ctrl.hasUrgentCommandPending()) return

            if (_connectionState.value != BleConnectionState.CONNECTED) {
                if (refreshOfficialTeslaCoexistenceStatus()) return
                val savedAddress = profileStore.find(targetKey)?.bleAddress ?: return
                diagnosticsLog.info("Periodic poll reconnecting to $savedAddress")
                ctrl.disconnect()
                delay(GATT_RESET_DELAY_MS)
                val conn = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) { ctrl.connect() }
                if (conn !is CommandOutcome.Success) {
                    ctrl.disconnect()
                    scheduleAutoReconnect("Periodic reconnect failed")
                    return
                }
            }
            if (ctrl.hasUrgentCommandPending()) return

            var bodyRes = ctrl.refreshBodyState(background = true)
            if (bodyRes is CommandOutcome.Failure && isTransientConnectionLoss(bodyRes.kind, bodyRes.message)) {
                diagnosticsLog.info("Silent poll body read hit ${bodyRes.kind}; performing clean 400ms GATT reconnect")
                ctrl.disconnect()
                delay(GATT_RESET_DELAY_MS)
                val recovered = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) { ctrl.connect() }
                if (recovered is CommandOutcome.Success && !ctrl.hasUrgentCommandPending()) {
                    bodyRes = ctrl.refreshBodyState(background = true)
                }
            }
            val isChargingNow = rawControllerState.snapshot.isCharging == true ||
                _bleTelemetry.value?.charging?.state.equals("Charging", ignoreCase = true)
            val isLockedNow = rawControllerState.snapshot.isLocked == true || _closureState.value.locked
            val isUserPresentNow = rawControllerState.snapshot.isUserPresent == true

            if (bodyRes is CommandOutcome.Success && !ctrl.hasUrgentCommandPending()) {
                val isAwake = rawControllerState.snapshot.isAsleep != true
                // Tesla auto-locks doors when driving (>8 km/h), so allow live Infotainment telemetry
                // whenever the car is already awake (wake = false NEVER wakes a sleeping car).
                val allowInfotainmentPoll = isAppInForeground || isChargingNow || !isLockedNow || isUserPresentNow || isAwake
                if ((isAwake || isChargingNow) && allowInfotainmentPoll && VinUtils.isValidVin(activeVin)) {
                    val cycle = pollCycleCounter.getAndIncrement()
                    val categories = if (cycle % FULL_TELEMETRY_EVERY_N_POLLS == 0) {
                        TELEMETRY_CATEGORIES
                    } else {
                        LIVE_TELEMETRY_CATEGORIES
                    }
                    var refreshRes = ctrl.refresh(categories, wake = false, background = true)
                    if (refreshRes is CommandOutcome.Failure && isTransientConnectionLoss(refreshRes.kind, refreshRes.message)) {
                        diagnosticsLog.info("Silent poll telemetry hit ${refreshRes.kind}; performing clean 400ms GATT reconnect")
                        ctrl.disconnect()
                        delay(GATT_RESET_DELAY_MS)
                        val recovered = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) { ctrl.connect() }
                        if (recovered is CommandOutcome.Success && !ctrl.hasUrgentCommandPending()) {
                            refreshRes = ctrl.refresh(categories, wake = false, background = true)
                        }
                    }
                    if (refreshRes is CommandOutcome.Failure && isTransientConnectionLoss(refreshRes.kind, refreshRes.message)) {
                        ctrl.disconnect()
                        scheduleAutoReconnect("Telemetry refresh ${refreshRes.kind}")
                        return
                    }
                }
                lastSilentPollCompletedMs = System.currentTimeMillis()
            } else if (bodyRes is CommandOutcome.Failure) {
                if (isTransientConnectionLoss(bodyRes.kind, bodyRes.message) || telemetryIsStale) {
                    ctrl.disconnect()
                    scheduleAutoReconnect("Body state ${bodyRes.kind}")
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            scheduleAutoReconnect("Silent poll exception")
        } finally {
            silentPollDepth.decrementAndGet()
            silentPollInFlight.set(false)
        }
    }

    suspend fun refreshTelemetryNow(wake: Boolean): CommandOutcome? {
        if (!_bleEnabled.value) {
            _lastError.value = BLE_DISABLED_MESSAGE
            return null
        }
        val targetKey = resolveBleKeyForAction(activeVin) ?: return null
        val ctrl = ensureController(targetKey)
        var bodyOutcome = ctrl.refreshBodyState()
        if (bodyOutcome is CommandOutcome.Failure && isTransientConnectionLoss(bodyOutcome.kind, bodyOutcome.message)) {
            ctrl.disconnect()
            delay(GATT_RESET_DELAY_MS)
            val reconnected = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) { ctrl.connect() }
            if (reconnected is CommandOutcome.Success) {
                bodyOutcome = ctrl.refreshBodyState()
            }
        }
        if (!VinUtils.isValidVin(activeVin)) {
            _lastError.value = if (bodyOutcome is CommandOutcome.Failure &&
                bodyOutcome.kind != FailureKind.ASLEEP &&
                !isTransientConnectionLoss(bodyOutcome.kind, bodyOutcome.message)
            ) {
                bodyOutcome.message
            } else if (bodyOutcome is CommandOutcome.Failure &&
                isTransientConnectionLoss(bodyOutcome.kind, bodyOutcome.message)
            ) {
                scheduleAutoReconnect("Silent GATT recovery during body refresh")
                null
            } else {
                VIN_NEEDED_FOR_ENCRYPTED_COMMANDS
            }
            return bodyOutcome
        }
        var outcome = ctrl.refresh(TELEMETRY_CATEGORIES, wake = wake)
        if (outcome is CommandOutcome.Failure && isTransientConnectionLoss(outcome.kind, outcome.message)) {
            ctrl.disconnect()
            delay(GATT_RESET_DELAY_MS)
            val reconnected = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) { ctrl.connect() }
            if (reconnected is CommandOutcome.Success) {
                outcome = ctrl.refresh(TELEMETRY_CATEGORIES, wake = wake)
            }
        }
        if (outcome is CommandOutcome.Failure && isTransientConnectionLoss(outcome.kind, outcome.message)) {
            _lastError.value = null
            ctrl.disconnect()
            scheduleAutoReconnect("Silent GATT recovery during telemetry refresh")
        } else if (outcome is CommandOutcome.Failure && outcome.kind != FailureKind.ASLEEP) {
            _lastError.value = outcome.message
        } else if (outcome is CommandOutcome.Success) {
            _lastError.value = null
        }
        return outcome
    }

    /**
     * Immediately re-reads the targeted BLE state domain(s) after executing a remote command
     * so fresh confirmed car state can be PATCHed to Firebase within 1-2 seconds.
     */
    suspend fun refreshAfterRemoteCommand(bleCommandId: String): VehicleTelemetryPayload? {
        if (!_bleEnabled.value) return null
        val targetVin = activeVin
        if (!SecurePrefsRepository.isAllowedLiveVin(targetVin)) return null
        val ctrl = ensureController(targetVin)
        delay(450L)
        val shouldReadBody = bleCommandId == "lock" ||
            bleCommandId == "unlock" ||
            bleCommandId == "frunk-open" ||
            bleCommandId == "trunk-open" ||
            bleCommandId == "trunk-close" ||
            bleCommandId == "charge-port-open" ||
            bleCommandId == "charge-port-close"
        val categories = when {
            bleCommandId == "charge-port-open" || bleCommandId == "charge-port-close" -> listOf(StateCategory.CHARGE)
            else -> targetedCategoriesForCommand(bleCommandId)
        }
        if (shouldReadBody) {
            ctrl.refreshBodyState(background = true)
        }
        if (categories.isNotEmpty()) {
            ctrl.refresh(categories, wake = false, background = true)
        }
        return _bleTelemetry.value?.takeIf { _hasLiveBleTelemetry.value }
    }

    /**
     * Executes an On-Demand Car Gateway BLE burst:
     * 1. Connects BLE immediately on demand (bypassing persistent idle connection).
     * 2. Optionally reads live body state and executes a remote command (or telemetry refresh).
     * 3. Reads full live vehicle telemetry (battery, rangeKm, insideTemp, outsideTemp,
     *    locked, sentry, tires, charging, gear, location).
     * 4. Schedules guaranteed GATT disconnect (`gatt.disconnect()` / `close()`) after [disconnectDelayMs]
     *    (default 5 seconds) so Tesla Walk-Away Lock stays completely protected.
     */
    suspend fun runOnDemandGatewaySession(
        remoteCommand: String? = null,
        wakeCar: Boolean = true,
        disconnectDelayMs: Long = GATEWAY_DISCONNECT_DELAY_MS
    ): OnDemandGatewayResult = gatewayBleMutex.withLock {
        if (!_bleEnabled.value) {
            return@withLock OnDemandGatewayResult(success = false, errorMessage = BLE_DISABLED_MESSAGE)
        }
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) {
            return@withLock OnDemandGatewayResult(success = false, errorMessage = "Bluetooth permission or adapter unavailable")
        }
        val targetKey = effectiveBleKey()
        if (targetKey.isBlank()) {
            return@withLock OnDemandGatewayResult(success = false, errorMessage = "No vehicle VIN or BLE key configured")
        }

        gatewayDisconnectJob?.cancel()
        gatewayDisconnectJob = null
        reconnectJob?.cancel()
        reconnectJob = null
        confirmWatchdogJob?.cancel()
        confirmWatchdogJob = null

        val ctrl = ensureController(targetKey)
        var connectedHere = false
        try {
            if (_connectionState.value != BleConnectionState.CONNECTED) {
                diagnosticsLog.info("Car Gateway: connecting on-demand BLE for ${remoteCommand ?: "telemetry_sync"}")
                ctrl.disconnect()
                delay(GATT_RESET_DELAY_MS)
                val connOutcome = withTimeoutOrNull(BLE_CONNECT_PAIR_TIMEOUT_MS) { ctrl.connect() }
                if (connOutcome !is CommandOutcome.Success) {
                    val err = (connOutcome as? CommandOutcome.Failure)?.message ?: "On-demand BLE connect timed out"
                    ctrl.disconnect()
                    _connectionState.value = BleConnectionState.DISCONNECTED
                    _sessionReady.value = false
                    return@withLock OnDemandGatewayResult(success = false, errorMessage = err)
                }
                connectedHere = true
            }

            if (!_sessionReady.value) {
                val paired = withTimeoutOrNull(8_000L) { ctrl.checkPaired() }
                if (paired == true) {
                    _enrollmentState.value = EnrollmentState.ENROLLED
                    _sessionReady.value = true
                }
            }

            // Read live body state before resolving toggle commands so toggles reflect real vehicle state
            val isToggleCommand = remoteCommand?.trim()?.lowercase(Locale.US)?.startsWith("toggle_") == true
            if (isToggleCommand || remoteCommand == null || remoteCommand.equals("refresh_telemetry", ignoreCase = true)) {
                runCatching { ctrl.refreshBodyState(background = true) }
                if (isToggleCommand && VinUtils.isValidVin(activeVin)) {
                    val preCats = when (remoteCommand?.trim()?.lowercase(Locale.US)) {
                        "toggle_climate" -> listOf(StateCategory.CLIMATE)
                        "toggle_sentry" -> listOf(StateCategory.CLOSURES)
                        "toggle_charge_port" -> listOf(StateCategory.CHARGE)
                        else -> emptyList()
                    }
                    if (preCats.isNotEmpty()) {
                        runCatching { ctrl.refresh(preCats, wake = false, background = true) }
                    }
                }
            }

            var commandSucceeded = true
            var commandError: String? = null
            if (!remoteCommand.isNullOrBlank() &&
                !remoteCommand.equals("refresh_telemetry", ignoreCase = true) &&
                !remoteCommand.equals("telemetry", ignoreCase = true) &&
                !remoteCommand.equals("refresh", ignoreCase = true)
            ) {
                val closure = _closureState.value
                val telemetry = _bleTelemetry.value
                val snap = rawControllerState.snapshot
                val resolved = TeslaMediaServerClient.resolveRemoteBleCommand(
                    remoteCommand = remoteCommand,
                    isLocked = telemetry?.locked ?: snap.isLocked ?: closure.locked,
                    isClimateOn = telemetry?.climateOn ?: snap.isClimateOn ?: false,
                    isTrunkOpen = telemetry?.trunkOpen ?: snap.isTrunkOpen ?: closure.trunkOpen,
                    isChargePortOpen = telemetry?.chargePortOpen ?: snap.isChargePortOpen ?: closure.chargePortOpen,
                    isSentryOn = telemetry?.sentry ?: snap.isSentryOn ?: false
                )
                if (resolved == null) {
                    commandSucceeded = false
                    commandError = "Unknown remote command: $remoteCommand"
                } else {
                    val rawOutcome = ctrl.execute(resolved.commandId, resolved.args)
                    val outcome = if (rawOutcome is CommandOutcome.Failure &&
                        io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError(rawOutcome.message)
                    ) {
                        CommandOutcome.Success(io.github.teslablecontrol.protocol.vehicle.CommandResult.Done)
                    } else {
                        rawOutcome
                    }
                    if (outcome is CommandOutcome.Failure) {
                        commandSucceeded = false
                        commandError = outcome.message
                    } else {
                        delay(450L)
                    }
                }
            }

            // Read updated telemetry (battery, rangeKm, insideTemp, outsideTemp, locked, sentry, tires, charging, gear)
            runCatching { ctrl.refreshBodyState(background = true) }
            if (VinUtils.isValidVin(activeVin)) {
                runCatching { ctrl.refresh(TELEMETRY_CATEGORIES, wake = wakeCar, background = true) }
            }

            val latestTelemetry = _bleTelemetry.value?.takeIf { _hasLiveBleTelemetry.value }
            OnDemandGatewayResult(
                success = commandSucceeded,
                telemetry = latestTelemetry,
                errorMessage = commandError
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (connectedHere) {
                runCatching { ctrl.disconnect() }
                _connectionState.value = BleConnectionState.DISCONNECTED
                _sessionReady.value = false
            }
            OnDemandGatewayResult(success = false, errorMessage = e.message ?: "On-demand BLE session failed")
        } finally {
            if (carGatewayModeEnabled) {
                scheduleGatewayDisconnect(disconnectDelayMs)
            }
        }
    }

    private fun scheduleGatewayDisconnect(delayMs: Long = GATEWAY_DISCONNECT_DELAY_MS) {
        if (!carGatewayModeEnabled) return
        gatewayDisconnectJob?.cancel()
        gatewayDisconnectJob = scope.launch {
            delay(delayMs.coerceAtLeast(0L))
            if (!carGatewayModeEnabled) return@launch
            gatewayBleMutex.withLock {
                if (!carGatewayModeEnabled) return@withLock
                diagnosticsLog.info("Car Gateway: closing BLE GATT after ${delayMs}ms (Walk-Away Lock protected)")
                confirmWatchdogJob?.cancel()
                confirmWatchdogJob = null
                reconnectJob?.cancel()
                reconnectJob = null
                synchronized(controllerLock) {
                    controller?.disconnect()
                }
                _isConnecting.value = false
                _connectionState.value = BleConnectionState.DISCONNECTED
                _sessionReady.value = false
            }
        }
    }

    fun resetKeyAndClearSessions() {
        forgetBleVehicle(activeVin, regenerateKeypair = true)
    }

    fun exportPublicKeyPem(): String? = keyManager.publicKeyPem()

    private fun effectiveBleKey(): String {
        if (VinUtils.isValidVin(activeVin)) return activeVin
        return activeBleKey.trim()
    }

    private fun resolveBleKeyForCar(car: DiscoveredTesla, vin: String): String? {
        val normalizedVin = vin.trim().uppercase(Locale.US).ifEmpty { activeVin }
        if (VinUtils.isValidVin(normalizedVin)) {
            val info = VinUtils.parseVinInfo(normalizedVin)
            if (info != null && !info.isBlePhoneKeySupported) {
                _lastError.value = "Pre-2021 Model S and Model X do not support Tesla BLE Phone Key."
                return null
            }
            setActiveVin(normalizedVin)
            return normalizedVin
        }
        val bleKey = if (TeslaBle.isVehicleLocalName(car.localName)) {
            car.localName.trim()
        } else {
            "BLE_${car.address.uppercase(Locale.US).replace(":", "")}"
        }
        activeBleKey = bleKey
        onBleKeyChangedListener?.invoke(bleKey)
        _rememberedBleAddress.value = car.address
        return bleKey
    }

    private fun resolveBleKeyForAction(vin: String): String? {
        val normalizedVin = vin.trim().uppercase(Locale.US).ifEmpty { activeVin }
        if (VinUtils.isValidVin(normalizedVin)) {
            val info = VinUtils.parseVinInfo(normalizedVin)
            if (info != null && !info.isBlePhoneKeySupported) {
                _lastError.value = "Pre-2021 Model S and Model X do not support Tesla BLE Phone Key."
                return null
            }
            setActiveVin(normalizedVin)
            return normalizedVin
        }
        val existingKey = activeBleKey.trim()
        if (existingKey.isNotBlank()) return existingKey
        _lastError.value = "აირჩიეთ მანქანა BLE ძებნიდან ან შეიყვანეთ VIN კოდი."
        return null
    }

    private fun ensureController(vin: String): RealVehicleController {
        synchronized(controllerLock) {
            val current = controller
            if (current != null && current.vin == vin) return current
        }
        return swapController(vin)
    }

    private fun swapController(vin: String): RealVehicleController {
        val next = RealVehicleController(
            vin = vin,
            linkFactory = linkFactory,
            keyProvider = { keyManager.currentKey() },
            sessionStore = sessionStore,
            scope = scope,
            config = ControllerConfig(enableFollowUps = false),
            log = diagnosticsLog
        )
        val old: RealVehicleController?
        val prevJob: Job?
        synchronized(controllerLock) {
            old = controller
            prevJob = controllerObserveJob
            controller = next
            controllerObserveJob = scope.launch {
                next.state.collect { state ->
                    applyControllerState(state)
                }
            }
        }
        prevJob?.cancel()
        old?.disconnect()
        return next
    }

    private fun applyControllerState(state: ControllerState) {
        val prevRaw = rawControllerState
        rawControllerState = state

        // Clear optimistic fields when real BLE domain data arrives AFTER the command completed,
        // unless the confirmation watchdog is actively waiting for that actuator (e.g. HVAC ramp-up).
        val activeConfirm = _commandConfirmation.value
        val watchdogWaiting = activeConfirm != null && !activeConfirm.unconfirmed
        val canReconcileOptimistic = !watchdogWaiting &&
            (controller?.hasUrgentCommandPending() != true) &&
            lastCommandCompletedEpochMs >= optimisticAppliedAtMs
        if (canReconcileOptimistic) {
            synchronized(optimisticLock) {
                if (!optimisticOverlay.isEmpty) {
                    var updated = optimisticOverlay
                    val newBodyAt = state.snapshot.bodyUpdatedAtMillis
                    if (newBodyAt != null && newBodyAt != prevRaw.snapshot.bodyUpdatedAtMillis && newBodyAt >= lastCommandCompletedEpochMs) {
                        updated = updated.clearBodyFields()
                    }
                    for ((cat, fetched) in state.snapshot.categories) {
                        val prevAt = prevRaw.snapshot.categories[cat]?.atMillis
                        if (fetched.atMillis != prevAt && fetched.atMillis >= lastCommandCompletedEpochMs) {
                            updated = updated.clearForCategory(cat)
                        }
                    }
                    optimisticOverlay = updated
                }
            }
        }

        val mergedSnapshot = state.snapshot.withOptimistic(optimisticOverlay)
        _controllerState.value = state.copy(snapshot = mergedSnapshot)

        // Never freeze buttons during SENDING or REFRESHING; only surface blocking link transitions
        _activityStage.value = state.activity?.takeIf { act ->
            silentPollDepth.get() == 0 &&
                act.stage != Stage.REFRESHING &&
                act.stage != Stage.SENDING
        }

        if (scanJob == null) {
            _connectionState.value = when (state.link) {
                LinkStatus.DISCONNECTED -> BleConnectionState.DISCONNECTED
                LinkStatus.CONNECTING -> BleConnectionState.CONNECTING
                LinkStatus.CONNECTED -> BleConnectionState.CONNECTED
            }
        } else if (state.link != LinkStatus.DISCONNECTED) {
            _connectionState.value = when (state.link) {
                LinkStatus.CONNECTING -> BleConnectionState.CONNECTING
                LinkStatus.CONNECTED -> BleConnectionState.CONNECTED
                LinkStatus.DISCONNECTED -> BleConnectionState.SCANNING
            }
        }

        val reconnected = lastLinkStatus != LinkStatus.CONNECTED && state.link == LinkStatus.CONNECTED
        val droppedUnexpectedly = lastLinkStatus == LinkStatus.CONNECTED && state.link == LinkStatus.DISCONNECTED
        lastLinkStatus = state.link

        if (state.link == LinkStatus.DISCONNECTED) {
            autoTelemetrySyncedForLink = false
            if (droppedUnexpectedly && passiveProximityEnabled) {
                val decision = proximityEngine.evaluate(
                    ProximityInput(
                        connected = false,
                        rssiDbm = null,
                        isLocked = _closureState.value.locked,
                        anyDoorOpen = rawControllerState.snapshot.anyDoorOpen,
                        userPresentInCar = rawControllerState.snapshot.isUserPresent,
                        isDriving = isVehicleDriving(),
                        isRemoteStartActive = _remoteStartActive.value,
                        nowMs = System.currentTimeMillis()
                    )
                )
                _proximityStatus.value = formatProximityStatus(decision.status)
            }
            if (droppedUnexpectedly && _bleEnabled.value && !manualDisconnectRequested) {
                if (isAppInForeground || isBackgroundKeepAliveActive()) {
                    scheduleAutoReconnect("Unexpected GATT disconnect")
                }
            }
        }

        if (state.keyPaired == true) {
            markKeyVerifiedNow("VCSEC session active", notifyIfAlreadyReady = false)
            if (passiveProximityEnabled && _bleEnabled.value && !manualDisconnectRequested) {
                ensureProximityMonitorRunning()
            }
            if (reconnected || (!autoTelemetrySyncedForLink && state.link == LinkStatus.CONNECTED)) {
                autoTelemetrySyncedForLink = true
                val targetKey = effectiveBleKey()
                if (targetKey.isNotBlank()) {
                    scope.launch {
                        silentPollDepth.incrementAndGet()
                        try {
                            val ctrl = ensureController(targetKey)
                            ctrl.refreshBodyState(background = true)
                            if (VinUtils.isValidVin(activeVin)) {
                                ctrl.refresh(TELEMETRY_CATEGORIES, wake = false, background = true)
                            }
                            lastSilentPollCompletedMs = System.currentTimeMillis()
                        } finally {
                            silentPollDepth.decrementAndGet()
                        }
                    }
                }
            }
        } else if (state.keyPaired == false) {
            markKeyUnauthorizedNow()
        }

        publishDerivedSnapshotState(mergedSnapshot, fromRealBleUpdate = true)
    }

    private fun publishDerivedSnapshotState(snap: VehicleSnapshot, fromRealBleUpdate: Boolean) {
        _closureState.value = VehicleClosureState(
            locked = snap.isLocked ?: _closureState.value.locked,
            frunkOpen = snap.isFrunkOpen ?: _closureState.value.frunkOpen,
            trunkOpen = snap.isTrunkOpen ?: _closureState.value.trunkOpen,
            chargePortOpen = snap.isChargePortOpen ?: _closureState.value.chargePortOpen,
            isAwake = snap.isAsleep == false
        )

        val infotainmentLatestMs = snap.categories.values.maxOfOrNull { it.atMillis }
        val snapshotLatestMs = listOfNotNull(
            snap.bodyUpdatedAtMillis,
            infotainmentLatestMs
        ).maxOrNull()
        val hasRealBlePacket = snapshotLatestMs != null && (
            snap.body != null ||
                snap.charge != null ||
                snap.climate != null ||
                snap.tires != null ||
                snap.drive != null ||
                snap.closures != null
            )
        if (snapshotLatestMs != null) {
            _lastUpdatedEpochMs.value = snapshotLatestMs
        }
        if (infotainmentLatestMs != null && (snap.charge != null || snap.climate != null || snap.drive != null)) {
            _lastInfotainmentEpochMs.value = infotainmentLatestMs
        }
        if (hasRealBlePacket) {
            _hasLiveBleTelemetry.value = true
        }

        VehicleSnapshotMapper.toTelemetryPayload(snap, activeVin, _bleTelemetry.value)?.let { mapped ->
            val previous = _bleTelemetry.value
            _bleTelemetry.value = mapped
            val canUploadLive = fromRealBleUpdate &&
                hasRealBlePacket &&
                _hasLiveBleTelemetry.value &&
                SecurePrefsRepository.isAllowedLiveVin(activeVin) &&
                !TelemetryMapper.isPlaceholderTelemetry(mapped)
            if (canUploadLive && mapped != previous) {
                onTelemetryUpdatedListener?.invoke(mapped)
            }
        }

        extractBleLocation(snap)?.let { bleLoc ->
            _bleLocation.value = bleLoc
            val canUploadLoc = fromRealBleUpdate && SecurePrefsRepository.isAllowedLiveVin(activeVin)
            if (canUploadLoc) {
                val prev = lastUploadedBleLocation
                val movedEnough = prev == null ||
                    abs(bleLoc.lat - prev.lat) >= 0.0001 ||
                    abs(bleLoc.lng - prev.lng) >= 0.0001
                val elapsedEnough = prev == null || (bleLoc.updatedAt - prev.updatedAt) >= BLE_LOCATION_UPLOAD_INTERVAL_MS
                if (movedEnough || elapsedEnough) {
                    lastUploadedBleLocation = bleLoc
                    onLocationUpdatedListener?.invoke(bleLoc)
                }
            }
        }
    }

    private fun extractBleLocation(snap: VehicleSnapshot): VehicleLocationRecord? {
        val loc = snap.location ?: return null
        val (lat, lng) = when {
            loc.hasNativeLatitude() && loc.hasNativeLongitude() ->
                loc.nativeLatitude.toDouble() to loc.nativeLongitude.toDouble()
            loc.hasLatitude() && loc.hasLongitude() ->
                loc.latitude.toDouble() to loc.longitude.toDouble()
            loc.hasGeoLatitude() && loc.hasGeoLongitude() ->
                loc.geoLatitude.toDouble() to loc.geoLongitude.toDouble()
            else -> return null
        }
        if (!TeslaMediaServerClient.isValidCoordinates(lat, lng)) return null

        val heading = when {
            loc.hasGeoHeading() -> loc.geoHeading.toDouble()
            loc.hasHeading() -> loc.heading.toDouble()
            else -> null
        }
        val accuracy = if (loc.hasGeoAccuracy() && loc.geoAccuracy > 0f) {
            loc.geoAccuracy.toDouble()
        } else {
            null
        }
        val updatedAt = snap.categories[StateCategory.LOCATION]?.atMillis
            ?: System.currentTimeMillis()

        return VehicleLocationRecord(
            lat = lat,
            lng = lng,
            heading = heading,
            accuracy = accuracy,
            updatedAt = updatedAt,
            source = "ble"
        )
    }

    private fun publishOptimisticOverlay(next: OptimisticOverlay) {
        synchronized(optimisticLock) {
            optimisticOverlay = next
            if (!next.isEmpty) {
                optimisticAppliedAtMs = System.currentTimeMillis()
            }
        }
        val mergedSnapshot = rawControllerState.snapshot.withOptimistic(next)
        _controllerState.value = rawControllerState.copy(snapshot = mergedSnapshot)
        publishDerivedSnapshotState(mergedSnapshot, fromRealBleUpdate = false)

        optimisticExpiryJob?.cancel()
        if (!next.isEmpty) {
            optimisticExpiryJob = scope.launch {
                delay(OPTIMISTIC_EXPIRY_MS)
                val shouldClear = synchronized(optimisticLock) {
                    !optimisticOverlay.isEmpty && (System.currentTimeMillis() - optimisticAppliedAtMs >= OPTIMISTIC_EXPIRY_MS)
                }
                if (shouldClear) {
                    publishOptimisticOverlay(OptimisticOverlay())
                }
            }
        }
    }

    private fun applyOptimisticForCommand(commandId: String, args: Map<String, String>): Boolean {
        val current = synchronized(optimisticLock) { optimisticOverlay }
        val next: OptimisticOverlay? = when (commandId) {
            "climate-on" -> current.copy(isClimateOn = true)
            "climate-off" -> current.copy(
                isClimateOn = false,
                isFrontDefrosterOn = false,
                climateKeeperMode = Vehicle.ClimateState.ClimateKeeperMode.TypeCase.OFF
            )
            "climate-set-temp" -> args["TEMP"]?.toFloatOrNull()?.let { current.copy(driverTempSetting = it) }
            "preconditioning-max" -> {
                val on = args["STATE"].equals("on", ignoreCase = true)
                current.copy(isFrontDefrosterOn = on, isClimateOn = if (on) true else current.isClimateOn)
            }
            "bioweapon-mode" -> {
                val on = args["STATE"].equals("on", ignoreCase = true)
                current.copy(isBioweaponOn = on, isClimateOn = if (on) true else current.isClimateOn)
            }
            "steering-wheel-heater" -> current.copy(isSteeringWheelHeaterOn = args["STATE"].equals("on", ignoreCase = true))
            "seat-heater" -> {
                val seat = args["SEAT"]
                val level = when (args["LEVEL"]?.lowercase(Locale.US)) {
                    "off", "0" -> 0
                    "low", "1" -> 1
                    "medium", "2" -> 2
                    "high", "3" -> 3
                    else -> args["LEVEL"]?.toIntOrNull()?.coerceIn(0, 3)
                }
                if (seat != null && level != null) {
                    current.copy(seatHeaterLevels = current.seatHeaterLevels + (seat to level))
                } else null
            }
            "climate-keeper" -> {
                val mode = when (args["MODE"]?.lowercase(Locale.US)) {
                    "off" -> Vehicle.ClimateState.ClimateKeeperMode.TypeCase.OFF
                    "on" -> Vehicle.ClimateState.ClimateKeeperMode.TypeCase.ON
                    "dog" -> Vehicle.ClimateState.ClimateKeeperMode.TypeCase.DOG
                    "camp" -> Vehicle.ClimateState.ClimateKeeperMode.TypeCase.PARTY
                    else -> null
                }
                mode?.let {
                    current.copy(
                        climateKeeperMode = it,
                        isClimateOn = if (it == Vehicle.ClimateState.ClimateKeeperMode.TypeCase.OFF) current.isClimateOn else true
                    )
                }
            }
            "lock" -> current.copy(isLocked = true)
            "unlock" -> current.copy(isLocked = false)
            "charging-start" -> current.copy(isCharging = true)
            "charging-stop" -> current.copy(isCharging = false)
            "charging-set-limit" -> args["PERCENT"]?.toIntOrNull()?.let { current.copy(chargeLimit = it) }
            "sentry-mode" -> current.copy(isSentryOn = args["STATE"].equals("on", ignoreCase = true))
            "charge-port-open" -> current.copy(isChargePortOpen = true)
            "charge-port-close" -> current.copy(isChargePortOpen = false)
            "trunk-open" -> current.copy(isTrunkOpen = true)
            "trunk-close" -> current.copy(isTrunkOpen = false)
            "frunk-open" -> current.copy(isFrunkOpen = true)
            "windows-vent" -> current.copy(areWindowsOpen = true)
            "windows-close" -> current.copy(areWindowsOpen = false)
            else -> null
        }
        if (next != null) {
            publishOptimisticOverlay(next)
            return true
        }
        return false
    }

    private fun rollbackOptimisticForCommand(commandId: String, args: Map<String, String>) {
        val current = synchronized(optimisticLock) { optimisticOverlay }
        val rolledBack = when (commandId) {
            "climate-on", "climate-off", "climate-set-temp", "preconditioning-max",
            "bioweapon-mode", "steering-wheel-heater", "climate-keeper" -> current.clearForCategory(StateCategory.CLIMATE)
            "seat-heater" -> {
                val seat = args["SEAT"]
                if (seat != null) current.copy(seatHeaterLevels = current.seatHeaterLevels - seat)
                else current.clearForCategory(StateCategory.CLIMATE)
            }
            "lock", "unlock" -> current.copy(isLocked = null)
            "charging-start", "charging-stop", "charging-set-limit" -> current.clearForCategory(StateCategory.CHARGE)
            "sentry-mode" -> current.copy(isSentryOn = null)
            "charge-port-open", "charge-port-close" -> current.copy(isChargePortOpen = null)
            "trunk-open", "trunk-close" -> current.copy(isTrunkOpen = null)
            "frunk-open" -> current.copy(isFrunkOpen = null)
            "windows-vent", "windows-close" -> current.copy(areWindowsOpen = null)
            else -> current
        }
        publishOptimisticOverlay(rolledBack)
    }

    private fun clearOptimisticForExpectation(expectation: CommandExpectation) {
        val current = synchronized(optimisticLock) { optimisticOverlay }
        if (current.isEmpty) return
        var cleared = if (expectation.readBody) current.clearBodyFields() else current
        for (cat in expectation.categories) {
            cleared = cleared.clearForCategory(cat)
        }
        if (cleared != current) {
            publishOptimisticOverlay(cleared)
        }
    }

    private fun targetedCategoriesForCommand(commandId: String): List<StateCategory> = when {
        commandId.startsWith("climate-") || commandId.startsWith("seat-") ||
            commandId == "steering-wheel-heater" || commandId == "preconditioning-max" ||
            commandId == "bioweapon-mode" || commandId.startsWith("cabin-overheat") -> listOf(StateCategory.CLIMATE)
        commandId.startsWith("charging-") || commandId == "charge-port-heater" -> listOf(StateCategory.CHARGE)
        commandId.startsWith("windows-") || commandId == "sentry-mode" -> listOf(StateCategory.CLOSURES)
        else -> emptyList()
    }

    private fun buildExpectation(commandId: String, args: Map<String, String>): CommandExpectation? = when (commandId) {
        "lock" -> CommandExpectation(CommandDomainTag.LOCKS, readBody = true, categories = emptyList()) {
            it.isLocked == true
        }
        "unlock" -> CommandExpectation(CommandDomainTag.LOCKS, readBody = true, categories = emptyList()) {
            it.isLocked == false
        }
        "climate-on" -> CommandExpectation(CommandDomainTag.CLIMATE, readBody = false, categories = listOf(StateCategory.CLIMATE)) {
            it.isClimateOn == true
        }
        "climate-off" -> CommandExpectation(CommandDomainTag.CLIMATE, readBody = false, categories = listOf(StateCategory.CLIMATE)) {
            it.isClimateOn == false
        }
        "climate-set-temp" -> {
            val expected = args["TEMP"]?.toFloatOrNull()
            CommandExpectation(CommandDomainTag.CLIMATE_TEMP, readBody = false, categories = listOf(StateCategory.CLIMATE)) {
                expected == null || (it.driverTempSetting != null && abs(it.driverTempSetting!! - expected) < 0.35f)
            }
        }
        "charging-start" -> CommandExpectation(CommandDomainTag.CHARGING, readBody = false, categories = listOf(StateCategory.CHARGE)) {
            it.isCharging == true
        }
        "charging-stop" -> CommandExpectation(CommandDomainTag.CHARGING, readBody = false, categories = listOf(StateCategory.CHARGE)) {
            it.isCharging == false
        }
        "charging-set-limit" -> {
            val expected = args["PERCENT"]?.toIntOrNull()
            CommandExpectation(CommandDomainTag.CHARGING, readBody = false, categories = listOf(StateCategory.CHARGE)) {
                expected == null || it.chargeLimit == expected
            }
        }
        "charging-set-amps" -> {
            val expected = args["AMPS"]?.toIntOrNull()
            CommandExpectation(CommandDomainTag.CHARGING, readBody = false, categories = listOf(StateCategory.CHARGE)) { snap ->
                val ch = snap.charge ?: return@CommandExpectation false
                expected == null ||
                    (ch.hasChargingAmps() && ch.chargingAmps == expected) ||
                    (ch.hasChargeCurrentRequest() && ch.chargeCurrentRequest == expected)
            }
        }
        "charge-port-open" -> CommandExpectation(CommandDomainTag.CLOSURES, readBody = true, categories = listOf(StateCategory.CHARGE)) {
            it.isChargePortOpen == true
        }
        "charge-port-close" -> CommandExpectation(CommandDomainTag.CLOSURES, readBody = true, categories = listOf(StateCategory.CHARGE)) {
            it.isChargePortOpen == false
        }
        "trunk-open" -> CommandExpectation(CommandDomainTag.CLOSURES, readBody = true, categories = emptyList()) {
            it.isTrunkOpen == true
        }
        "trunk-close" -> CommandExpectation(CommandDomainTag.CLOSURES, readBody = true, categories = emptyList()) {
            it.isTrunkOpen == false
        }
        "frunk-open" -> CommandExpectation(CommandDomainTag.CLOSURES, readBody = true, categories = emptyList()) {
            it.isFrunkOpen == true
        }
        "sentry-mode" -> {
            val wantOn = args["STATE"].equals("on", ignoreCase = true)
            CommandExpectation(CommandDomainTag.LOCKS, readBody = false, categories = listOf(StateCategory.CLOSURES)) {
                it.isSentryOn == wantOn
            }
        }
        else -> null
    }

    private fun domainForCommand(commandId: String): CommandDomainTag = when {
        commandId == "lock" || commandId == "unlock" || commandId == "sentry-mode" || commandId == "drive" -> CommandDomainTag.LOCKS
        commandId == "climate-set-temp" -> CommandDomainTag.CLIMATE_TEMP
        commandId.startsWith("climate-") || commandId.startsWith("seat-") ||
            commandId == "steering-wheel-heater" || commandId == "preconditioning-max" ||
            commandId == "bioweapon-mode" -> CommandDomainTag.CLIMATE
        commandId.startsWith("charging-") || commandId == "charge-port-heater" -> CommandDomainTag.CHARGING
        commandId.startsWith("trunk-") || commandId.startsWith("frunk-") ||
            commandId.startsWith("charge-port") || commandId.startsWith("windows-") -> CommandDomainTag.CLOSURES
        else -> CommandDomainTag.GENERAL
    }

    private data class CommandExpectation(
        val domain: CommandDomainTag,
        val readBody: Boolean,
        val categories: List<StateCategory>,
        val isSatisfied: (VehicleSnapshot) -> Boolean
    )

    private suspend fun rememberVehicleAddress(key: String, address: String, displayName: String? = null) {
        val normalizedKey = if (VinUtils.isValidVin(key.trim().uppercase(Locale.US))) {
            key.trim().uppercase(Locale.US)
        } else {
            key.trim()
        }
        if (normalizedKey == effectiveBleKey()) {
            _rememberedBleAddress.value = address
        }
        val existing = profileStore.find(normalizedKey)
        if (existing != null) {
            profileStore.update(normalizedKey) { it.copy(bleAddress = address) }
        } else {
            val info = VinUtils.parseVinInfo(normalizedKey)
            val model = when (info?.modelCode) {
                'Y' -> CarModel.MODEL_Y
                '3' -> CarModel.MODEL_3
                'S' -> CarModel.MODEL_S
                'X' -> CarModel.MODEL_X
                'C' -> CarModel.CYBERTRUCK
                else -> CarModel.OTHER
            }
            profileStore.upsert(
                VehicleProfile(
                    vin = normalizedKey,
                    name = info?.modelName ?: displayName?.takeIf { it.isNotBlank() } ?: normalizedKey.takeLast(6),
                    model = model,
                    role = "owner",
                    bleAddress = address
                )
            )
        }
    }

    private fun expectedLocalName(vin: String): String? {
        if (!VinUtils.isValidVin(vin)) return null
        val info = VinUtils.parseVinInfo(vin)
        if (info != null && !info.isBlePhoneKeySupported) return null
        return TeslaBle.localName(vin)
    }

    companion object {
        private const val FAST_CONFIRM_DELAY_MS = 350L
        internal const val GATT_RESET_DELAY_MS = 400L
        private const val BLE_CONNECT_PAIR_TIMEOUT_MS = 15_000L
        private const val STALE_TELEMETRY_RECONNECT_MS = 20_000L
        private const val USER_COMMAND_QUIET_WINDOW_MS = 5_000L
        private const val MIN_SILENT_POLL_INTERVAL_MS = 8_000L
        private const val OPTIMISTIC_EXPIRY_MS = 8_000L
        private const val FULL_TELEMETRY_EVERY_N_POLLS = 3
        private const val BACKGROUND_IDLE_RELEASE_MS = 3_000L
        /** Poll gatt.readRemoteRssi() every 400ms while connected for <300ms proximity response. */
        internal const val PROXIMITY_POLL_INTERVAL_MS = 400L
        /** Refresh VCSEC body state every ~2.4s (6 * 400ms) so RSSI polling never stalls commands. */
        private const val BODY_STATE_REFRESH_EVERY_N_TICKS = 6
        private const val PROXIMITY_RECONNECT_INTERVAL_MS = 5_000L
        private const val APPROACH_WATCH_INTERVAL_MS = 20_000L
        private const val REMOTE_START_WINDOW_MS = 120_000L
        private const val BLE_LOCATION_UPLOAD_INTERVAL_MS = 20_000L
        private const val BLE_DISABLED_MESSAGE = "BLE გამორთულია აპლიკაციაში — ჩართეთ ზედა ღილაკით."
        private const val VIN_NEEDED_FOR_ENCRYPTED_COMMANDS =
            "Tesla-ს დაშიფრული ბრძანებებისთვის საჭიროა 17-ნიშნა VIN — შეიყვანეთ „BLE და გასაღები → VIN კოდით“ განყოფილებაში."
        private val RECONNECT_BACKOFF_MS = listOf(2_000L, 5_000L, 10_000L)

        /** Fast live refresh categories used during periodic foreground polling. */
        val LIVE_TELEMETRY_CATEGORIES = listOf(
            StateCategory.CLIMATE,
            StateCategory.CHARGE,
            StateCategory.CLOSURES,
            StateCategory.DRIVE,
            StateCategory.LOCATION
        )

        val TELEMETRY_CATEGORIES = listOf(
            StateCategory.CHARGE,
            StateCategory.CLIMATE,
            StateCategory.CLOSURES,
            StateCategory.DRIVE,
            StateCategory.LOCATION,
            StateCategory.TIRE_PRESSURE,
            StateCategory.SOFTWARE_UPDATE,
            StateCategory.CHARGE_SCHEDULE
        )

        const val GATEWAY_DISCONNECT_DELAY_MS = 5_000L

        internal fun isTransientConnectionLoss(kind: FailureKind?, message: String?): Boolean {
            if (kind == FailureKind.CONNECTION_LOST || kind == FailureKind.CONNECTION_FAILED) return true
            val msg = message?.lowercase().orEmpty()
            return msg.contains("lost before it answered") ||
                msg.contains("link closed") ||
                msg.contains("not connected")
        }

        internal fun shouldKeepBleAliveInBackground(
            passiveProximityEnabled: Boolean,
            backgroundTelemetrySyncEnabled: Boolean,
            isCarGatewayMode: Boolean = false
        ): Boolean = !isCarGatewayMode && (passiveProximityEnabled || backgroundTelemetrySyncEnabled)
    }
}
