package com.teslakey.companion.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Build
import com.teslakey.companion.telemetry.VehicleSnapshotMapper
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import io.github.teslablecontrol.ble.BleLinkFactory
import io.github.teslablecontrol.ble.BlePermissions
import io.github.teslablecontrol.ble.VehicleScanner
import io.github.teslablecontrol.core.Activity
import io.github.teslablecontrol.core.CommandOutcome
import io.github.teslablecontrol.core.ControllerState
import io.github.teslablecontrol.core.FailureKind
import io.github.teslablecontrol.core.LinkStatus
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
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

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
    private var activeVin: String = ""

    @Volatile
    private var autoTelemetrySyncedForLink: Boolean = false
    @Volatile
    private var autoConnectAttempted: Boolean = false
    @Volatile
    private var onTelemetryUpdatedListener: ((VehicleTelemetryPayload) -> Unit)? = null
    private val silentPollDepth = AtomicInteger(0)

    private var lastLinkStatus: LinkStatus = LinkStatus.DISCONNECTED
    private var confirmWatchdogJob: Job? = null
    private var headlightsTimerJob: Job? = null

    private val _connectionState = MutableStateFlow(BleConnectionState.DISCONNECTED)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _discoveredCars = MutableStateFlow<List<DiscoveredTesla>>(emptyList())
    val discoveredCars: StateFlow<List<DiscoveredTesla>> = _discoveredCars.asStateFlow()

    private val _nearbyBleCount = MutableStateFlow(0)
    val nearbyBleCount: StateFlow<Int> = _nearbyBleCount.asStateFlow()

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

    private val _lastUpdatedEpochMs = MutableStateFlow<Long?>(null)
    val lastUpdatedEpochMs: StateFlow<Long?> = _lastUpdatedEpochMs.asStateFlow()

    private val _commandConfirmation = MutableStateFlow<CommandConfirmationState?>(null)
    val commandConfirmation: StateFlow<CommandConfirmationState?> = _commandConfirmation.asStateFlow()

    private val _headlightsLit = MutableStateFlow(false)
    val headlightsLit: StateFlow<Boolean> = _headlightsLit.asStateFlow()

    private val _activityStage = MutableStateFlow<Activity?>(null)
    val activityStage: StateFlow<Activity?> = _activityStage.asStateFlow()

    private var passiveProximityEnabled: Boolean = false

    fun setOnTelemetryUpdatedListener(listener: (VehicleTelemetryPayload) -> Unit) {
        onTelemetryUpdatedListener = listener
    }

    fun isBluetoothEnabled(): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        return adapter?.isEnabled == true
    }

    fun setPassiveProximityEnabled(enabled: Boolean) {
        passiveProximityEnabled = enabled
    }

    fun setHeadlightsLit(lit: Boolean) {
        headlightsTimerJob?.cancel()
        _headlightsLit.value = lit
    }

    fun setActiveVin(vin: String) {
        val normalized = vin.trim().uppercase(Locale.US)
        if (normalized == activeVin && controller != null) return
        activeVin = normalized

        val expected = expectedLocalName(normalized)
        _discoveredCars.update { current ->
            current.map { car ->
                car.copy(isExpectedVinMatch = expected != null && car.localName.equals(expected, ignoreCase = true))
            }.sortedWith(
                compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                    .thenByDescending { it.rssi }
            )
        }

        if (VinUtils.isValidVin(normalized)) {
            swapController(normalized)
        }
    }

    fun setShowAllBleDevices(showAll: Boolean) {
        if (_showAllBleDevices.value == showAll) return
        _showAllBleDevices.value = showAll
        if (_connectionState.value == BleConnectionState.SCANNING) {
            startScan(activeVin)
        }
    }

    fun startScan(vin: String) {
        setActiveVin(vin)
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

        scanJob?.cancel()
        _lastError.value = null
        _discoveredCars.value = emptyList()
        _nearbyBleCount.value = 0
        _connectionState.value = BleConnectionState.SCANNING

        val expected = expectedLocalName(activeVin)
        val includeAll = _showAllBleDevices.value
        val seenRawAddresses = java.util.Collections.synchronizedSet(HashSet<String>())
        diagnosticsLog.info("Scanning for Tesla BLE devices${expected?.let { " (target $it)" } ?: ""}${if (includeAll) " [ALL BLE]" else ""}")

        scanJob = scope.launch {
            try {
                val rememberedAddresses = buildSet {
                    if (activeVin.isNotBlank()) {
                        profileStore.find(activeVin)?.bleAddress?.let { add(it) }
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
                    }
                ).collect { sighting ->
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
                    _discoveredCars.update { list ->
                        val existing = list.firstOrNull { it.address.equals(entry.address, ignoreCase = true) }
                        val merged = if (existing != null) {
                            val bestName = when {
                                TeslaBle.isVehicleLocalName(entry.localName) -> entry.localName
                                TeslaBle.isVehicleLocalName(existing.localName) -> existing.localName
                                !entry.localName.startsWith("Tesla BLE (") && !entry.localName.startsWith("BLE ") -> entry.localName
                                else -> existing.localName
                            }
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
                        val updated = list.filterNot { it.address.equals(entry.address, ignoreCase = true) } + merged
                        updated.sortedWith(
                            compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                                .thenByDescending { it.isTeslaMatch }
                                .thenByDescending { it.alreadyConnected }
                                .thenByDescending { it.rssi }
                        )
                    }
                }
            } catch (t: Throwable) {
                _lastError.value = t.message ?: "Bluetooth scan failed"
                if (_connectionState.value == BleConnectionState.SCANNING) {
                    _connectionState.value = BleConnectionState.DISCONNECTED
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_connectionState.value == BleConnectionState.SCANNING) {
            _connectionState.value = BleConnectionState.DISCONNECTED
        }
    }

    fun connect(car: DiscoveredTesla, vin: String, autoEnroll: Boolean = false) {
        val targetVin = resolveVinForAction(vin) ?: return
        stopScan()
        _lastError.value = null
        scope.launch {
            delay(150L)
            rememberVehicleAddress(targetVin, car.address)
            val ctrl = ensureController(targetVin)
            if (autoEnroll) {
                keyManager.getOrCreateKey()
                when (val outcome = ctrl.requestPairing("owner")) {
                    is CommandOutcome.Success -> {
                        _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                        _lastError.value = null
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            } else {
                when (val outcome = ctrl.connect()) {
                    is CommandOutcome.Success -> {
                        _lastError.value = null
                        val paired = ctrl.checkPaired()
                        if (paired == true) {
                            _enrollmentState.value = EnrollmentState.ENROLLED
                            _sessionReady.value = true
                            autoTelemetrySyncedForLink = true
                            ctrl.refreshBodyState()
                            val refreshRes = ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                            if (refreshRes is CommandOutcome.Failure && refreshRes.kind != FailureKind.ASLEEP) {
                                _lastError.value = refreshRes.message
                            }
                        }
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            }
        }
    }

    fun autoConnectIfRemembered(vin: String) {
        if (autoConnectAttempted) return
        val normalized = vin.trim().uppercase(Locale.US)
        if (!VinUtils.isValidVin(normalized)) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return
        val savedAddress = profileStore.find(normalized)?.bleAddress ?: return
        if (_connectionState.value == BleConnectionState.CONNECTED || _connectionState.value == BleConnectionState.CONNECTING) {
            return
        }
        autoConnectAttempted = true
        setActiveVin(normalized)
        scope.launch {
            val ctrl = ensureController(normalized)
            diagnosticsLog.info("Auto-connecting to remembered vehicle $savedAddress")
            if (ctrl.connect() is CommandOutcome.Success) {
                if (ctrl.checkPaired() == true) {
                    _enrollmentState.value = EnrollmentState.ENROLLED
                    _sessionReady.value = true
                    autoTelemetrySyncedForLink = true
                    ctrl.refreshBodyState()
                    ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                }
            }
        }
    }

    fun connectByMac(mac: String, vin: String, autoEnroll: Boolean = false) {
        val cleanMac = mac.trim().uppercase(Locale.US)
        if (!MAC_REGEX.matches(cleanMac)) {
            _lastError.value = "Invalid MAC address format (expected AA:BB:CC:DD:EE:FF)."
            return
        }
        val targetVin = resolveVinForAction(vin) ?: return
        stopScan()
        _lastError.value = null
        scope.launch {
            rememberVehicleAddress(targetVin, cleanMac)
            val ctrl = ensureController(targetVin)
            if (autoEnroll) {
                keyManager.getOrCreateKey()
                when (val outcome = ctrl.requestPairing("owner")) {
                    is CommandOutcome.Success -> {
                        _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            } else {
                when (val outcome = ctrl.connect()) {
                    is CommandOutcome.Success -> {
                        val paired = ctrl.checkPaired()
                        if (paired == true) {
                            _enrollmentState.value = EnrollmentState.ENROLLED
                            _sessionReady.value = true
                            autoTelemetrySyncedForLink = true
                            ctrl.refreshBodyState()
                            ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                        }
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            }
        }
    }

    fun disconnect() {
        stopScan()
        confirmWatchdogJob?.cancel()
        synchronized(controllerLock) {
            controller?.disconnect()
        }
        _connectionState.value = BleConnectionState.DISCONNECTED
        _sessionReady.value = false
    }

    fun sendAddKeyToWhitelist() {
        val targetVin = resolveVinForAction(activeVin) ?: return
        _lastError.value = null
        scope.launch {
            keyManager.getOrCreateKey()
            val ctrl = ensureController(targetVin)
            when (val outcome = ctrl.requestPairing("owner")) {
                is CommandOutcome.Success -> {
                    _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                    _lastError.value = null
                }
                is CommandOutcome.Failure -> {
                    _lastError.value = outcome.message
                }
            }
        }
    }

    fun refreshSession() {
        val targetVin = resolveVinForAction(activeVin) ?: return
        _lastError.value = null
        scope.launch {
            keyManager.getOrCreateKey()
            val ctrl = ensureController(targetVin)
            val paired = ctrl.checkPaired()
            when (paired) {
                true -> {
                    _enrollmentState.value = EnrollmentState.ENROLLED
                    _sessionReady.value = true
                    _lastError.value = null
                    ctrl.refreshBodyState()
                    ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                }
                false -> {
                    _sessionReady.value = false
                    _lastError.value = "Key not confirmed yet. Hold NFC card on console and confirm on car screen."
                }
                null -> {
                    _lastError.value = ctrl.state.value.lastFailure?.message
                        ?: "Could not verify key status over BLE."
                }
            }
        }
    }

    fun executeCommand(commandId: String, args: Map<String, String> = emptyMap()) {
        scope.launch {
            executeCommandAwait(commandId, args)
        }
    }

    suspend fun executeCommandAwait(commandId: String, args: Map<String, String> = emptyMap()): Boolean {
        val targetVin = resolveVinForAction(activeVin) ?: return false
        _lastError.value = null

        if (commandId == "flash-lights") {
            headlightsTimerJob?.cancel()
            _headlightsLit.value = true
            headlightsTimerJob = scope.launch {
                delay(3_200L)
                _headlightsLit.value = false
            }
        }

        val expectation = buildExpectation(commandId, args)
        val domain = expectation?.domain ?: domainForCommand(commandId)
        _commandConfirmation.value = if (expectation != null) {
            CommandConfirmationState(domain = domain, commandId = commandId, unconfirmed = false, retrying = false)
        } else {
            null
        }

        val ctrl = ensureController(targetVin)
        val outcome = ctrl.execute(commandId, args)
        return when (outcome) {
            is CommandOutcome.Success -> {
                _lastError.value = null
                if (expectation != null) {
                    startConfirmationWatchdog(ctrl, commandId, args, expectation)
                } else {
                    // Still refresh quickly after generic command (e.g. wake) so state syncs within 1-2s
                    scope.launch {
                        delay(800L)
                        ctrl.refreshBodyState()
                        ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                    }
                }
                true
            }
            is CommandOutcome.Failure -> {
                _lastError.value = outcome.message
                if (outcome.kind == FailureKind.NOT_PAIRED) {
                    _sessionReady.value = false
                    _enrollmentState.value = EnrollmentState.NOT_ENROLLED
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
            // Immediate targeted re-read at ~800ms so UI & server upload within 1-2 seconds
            delay(800L)
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(_controllerState.value.snapshot)) {
                _commandConfirmation.value = null
                return@launch
            }

            // Wait remaining window up to 5 seconds total
            delay(4_200L)
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(_controllerState.value.snapshot)) {
                _commandConfirmation.value = null
                return@launch
            }

            // Still unconfirmed at 5s -> mark unconfirmed and auto-retry once
            _commandConfirmation.value = CommandConfirmationState(
                domain = expectation.domain,
                commandId = commandId,
                unconfirmed = true,
                retrying = true
            )
            ctrl.execute(commandId, args)
            delay(1_200L)
            readExpectedTarget(ctrl, expectation)
            if (expectation.isSatisfied(_controllerState.value.snapshot)) {
                _commandConfirmation.value = null
            } else {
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
            ctrl.refreshBodyState()
        }
        if (expectation.categories.isNotEmpty()) {
            ctrl.refresh(expectation.categories, wake = false)
        }
    }

    suspend fun pollSilentlyIfConnected() {
        val targetVin = activeVin
        if (!VinUtils.isValidVin(targetVin)) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return
        silentPollDepth.incrementAndGet()
        try {
            val ctrl = ensureController(targetVin)
            if (_connectionState.value != BleConnectionState.CONNECTED) {
                val savedAddress = profileStore.find(targetVin)?.bleAddress ?: return
                diagnosticsLog.info("Periodic poll reconnecting to $savedAddress")
                val conn = ctrl.connect()
                if (conn !is CommandOutcome.Success) return
            }
            val bodyRes = ctrl.refreshBodyState()
            if (bodyRes is CommandOutcome.Success) {
                val isAwake = _controllerState.value.snapshot.isAsleep != true
                if (isAwake) {
                    ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                }
            }
        } finally {
            silentPollDepth.decrementAndGet()
        }
    }

    suspend fun refreshTelemetryNow(wake: Boolean): CommandOutcome? {
        val targetVin = activeVin
        if (!VinUtils.isValidVin(targetVin)) {
            _lastError.value = "Enter a valid 17-character VIN first."
            return null
        }
        val ctrl = ensureController(targetVin)
        ctrl.refreshBodyState()
        val outcome = ctrl.refresh(TELEMETRY_CATEGORIES, wake = wake)
        if (outcome is CommandOutcome.Failure && outcome.kind != FailureKind.ASLEEP) {
            _lastError.value = outcome.message
        } else if (outcome is CommandOutcome.Success) {
            _lastError.value = null
        }
        return outcome
    }

    fun resetKeyAndClearSessions() {
        stopScan()
        confirmWatchdogJob?.cancel()
        synchronized(controllerLock) {
            controller?.resetKey()
        }
        keyManager.replaceWithNewKey()
        _enrollmentState.value = EnrollmentState.NOT_ENROLLED
        _sessionReady.value = false
        _connectionState.value = BleConnectionState.DISCONNECTED
        _bleTelemetry.value = null
        _lastUpdatedEpochMs.value = null
        _commandConfirmation.value = null
        _lastError.value = null
    }

    fun exportPublicKeyPem(): String? = keyManager.publicKeyPem()

    private fun resolveVinForAction(vin: String): String? {
        val normalized = vin.trim().uppercase(Locale.US).ifEmpty { activeVin }
        if (!VinUtils.isValidVin(normalized)) {
            _lastError.value = "Enter a valid 17-character VIN first."
            return null
        }
        val info = VinUtils.parseVinInfo(normalized)
        if (info != null && !info.isBlePhoneKeySupported) {
            _lastError.value = "Pre-2021 Model S and Model X do not support Tesla BLE Phone Key."
            return null
        }
        setActiveVin(normalized)
        return normalized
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
        _controllerState.value = state
        // Background polling and passive status refreshes stay completely silent so controls never dim or flicker
        _activityStage.value = state.activity?.takeIf { act ->
            silentPollDepth.get() == 0 && act.stage != Stage.REFRESHING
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
        lastLinkStatus = state.link

        if (state.link == LinkStatus.DISCONNECTED) {
            autoTelemetrySyncedForLink = false
        }

        if (state.keyPaired == true) {
            _sessionReady.value = true
            _enrollmentState.value = EnrollmentState.ENROLLED
            if (reconnected || (!autoTelemetrySyncedForLink && state.link == LinkStatus.CONNECTED)) {
                autoTelemetrySyncedForLink = true
                val targetVin = activeVin
                if (VinUtils.isValidVin(targetVin)) {
                    scope.launch {
                        silentPollDepth.incrementAndGet()
                        try {
                            val ctrl = ensureController(targetVin)
                            ctrl.refreshBodyState()
                            ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                        } finally {
                            silentPollDepth.decrementAndGet()
                        }
                    }
                }
            }
        } else if (state.keyPaired == false && _enrollmentState.value == EnrollmentState.ENROLLED) {
            _sessionReady.value = false
            _enrollmentState.value = EnrollmentState.NOT_ENROLLED
        }

        val snap: VehicleSnapshot = state.snapshot
        _closureState.value = VehicleClosureState(
            locked = snap.isLocked ?: _closureState.value.locked,
            frunkOpen = snap.isFrunkOpen ?: _closureState.value.frunkOpen,
            trunkOpen = snap.isTrunkOpen ?: _closureState.value.trunkOpen,
            chargePortOpen = snap.isChargePortOpen ?: _closureState.value.chargePortOpen,
            isAwake = snap.isAsleep == false
        )

        val snapshotLatestMs = listOfNotNull(
            snap.bodyUpdatedAtMillis,
            snap.categories.values.maxOfOrNull { it.atMillis }
        ).maxOrNull()
        if (snapshotLatestMs != null) {
            _lastUpdatedEpochMs.value = snapshotLatestMs
        }

        VehicleSnapshotMapper.toTelemetryPayload(snap, activeVin, _bleTelemetry.value)?.let { mapped ->
            val previous = _bleTelemetry.value
            _bleTelemetry.value = mapped
            if (mapped != previous) {
                onTelemetryUpdatedListener?.invoke(mapped)
            }
        }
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
        commandId == "lock" || commandId == "unlock" || commandId == "sentry-mode" -> CommandDomainTag.LOCKS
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

    private suspend fun rememberVehicleAddress(vin: String, address: String) {
        val normalizedVin = vin.trim().uppercase(Locale.US)
        val existing = profileStore.find(normalizedVin)
        if (existing != null) {
            profileStore.update(normalizedVin) { it.copy(bleAddress = address) }
        } else {
            val info = VinUtils.parseVinInfo(normalizedVin)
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
                    vin = normalizedVin,
                    name = info?.modelName ?: normalizedVin.takeLast(6),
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
        private val MAC_REGEX = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")

        val TELEMETRY_CATEGORIES = listOf(
            StateCategory.CHARGE,
            StateCategory.CLIMATE,
            StateCategory.CLOSURES,
            StateCategory.DRIVE,
            StateCategory.TIRE_PRESSURE,
            StateCategory.SOFTWARE_UPDATE,
            StateCategory.CHARGE_SCHEDULE
        )
    }
}
