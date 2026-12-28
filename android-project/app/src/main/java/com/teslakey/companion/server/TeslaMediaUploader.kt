package com.teslakey.companion.server

import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.data.TrustedDeviceRecord
import com.teslakey.companion.telemetry.TelemetryMapper
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TeslaMediaUploadState(
    val userKey: String = "",
    val activeVin: String = "",
    val isTrusted: Boolean = true,
    val trustedDevices: List<TrustedDeviceRecord> = emptyList(),
    val globalDefaultTheme: String = SecurePrefsRepository.THEME_S3XY,
    val uploadEnabled: Boolean = true,
    val isUploading: Boolean = false,
    val lastSuccessEpochMs: Long = 0L,
    val lastError: String? = null
)

sealed class QrAccountVehiclesResult {
    data class Success(
        val userKey: String,
        val email: String = "",
        val vehicles: List<AccountVehicleRecord> = emptyList()
    ) : QrAccountVehiclesResult()

    data class Error(val message: String) : QrAccountVehiclesResult()
}

/**
 * Conflated latest-snapshot Firebase RTDB uploader & permanent account sync manager.
 * - Writes telemetry to /teslamedia/{userKey}/vehicles/{VIN}/telemetry.json
 * - Registers this phone permanently in /teslamedia/{userKey}/devices/{deviceId}.json
 * - Publishes deterministic FNV-1a 6-digit pairCode to /teslamedia/_pairIndex/{pairCode}.json
 *   and /teslamedia/{userKey}/account/pairCode.json when linked
 * - Reads/writes /teslamedia/_globalConfig/defaultTheme (write restricted to sarkmmg)
 */
class TeslaMediaUploader(
    private val prefs: SecurePrefsRepository,
    private val client: TeslaMediaServerClient,
    private val scope: CoroutineScope
) {
    private val initialConfig = prefs.loadBridgeConfig()
    private val _state = MutableStateFlow(
        TeslaMediaUploadState(
            userKey = initialConfig.userKey,
            activeVin = initialConfig.vin,
            isTrusted = true,
            globalDefaultTheme = initialConfig.globalDefaultTheme,
            uploadEnabled = initialConfig.uploadTelemetryEnabled,
            lastSuccessEpochMs = initialConfig.lastUploadEpochMs,
            lastError = initialConfig.lastUploadError.takeIf { it.isNotBlank() }
        )
    )
    val state: StateFlow<TeslaMediaUploadState> = _state.asStateFlow()

    private val _vehicleLocation = MutableStateFlow<VehicleLocationRecord?>(null)
    val vehicleLocation: StateFlow<VehicleLocationRecord?> = _vehicleLocation.asStateFlow()

    private val _isRefreshingLocation = MutableStateFlow(false)
    val isRefreshingLocation: StateFlow<Boolean> = _isRefreshingLocation.asStateFlow()

    private val _activeBleLink = MutableStateFlow<ActiveBleLinkRecord?>(null)
    val activeBleLink: StateFlow<ActiveBleLinkRecord?> = _activeBleLink.asStateFlow()

    private val _cloudTelemetry = MutableStateFlow<VehicleTelemetryPayload?>(null)
    val cloudTelemetry: StateFlow<VehicleTelemetryPayload?> = _cloudTelemetry.asStateFlow()

    private val _onlineCommandStatus = MutableStateFlow<String?>(null)
    val onlineCommandStatus: StateFlow<String?> = _onlineCommandStatus.asStateFlow()

    private val queueLock = Mutex()
    @Volatile
    private var latestPending: VehicleTelemetryPayload? = null
    @Volatile
    private var hasLiveBleTelemetry: Boolean = false
    @Volatile
    private var isLocalBleConnected: Boolean = false
    private var backoffIndex = 0
    private var nextAllowedAttemptMs = 0L
    private var workerJob: Job? = null
    private var locationPollingJob: Job? = null
    private var onlineFollowUpJob: Job? = null
    @Volatile
    private var lastLocationScopeKey: String = "${initialConfig.userKey}|${initialConfig.vin}"

    init {
        scope.launch {
            bootstrapPermanentSession()
            runCatching { refreshCloudVehicleStateNow() }
        }
    }

    fun refreshFromPrefs() {
        val cfg = prefs.loadBridgeConfig()
        val newScopeKey = "${cfg.userKey}|${cfg.vin}"
        val scopeChanged = newScopeKey != lastLocationScopeKey
        if (scopeChanged) {
            lastLocationScopeKey = newScopeKey
            _vehicleLocation.value = null
            _cloudTelemetry.value = null
            _activeBleLink.value = null
        }
        _state.update {
            it.copy(
                userKey = cfg.userKey,
                activeVin = cfg.vin,
                globalDefaultTheme = cfg.globalDefaultTheme,
                uploadEnabled = cfg.uploadTelemetryEnabled,
                lastSuccessEpochMs = cfg.lastUploadEpochMs,
                lastError = cfg.lastUploadError.takeIf { e -> e.isNotBlank() }
            )
        }
        if (scopeChanged) {
            scope.launch {
                runCatching { refreshVehicleLocationNow() }
            }
        }
    }

    suspend fun bootstrapPermanentSession() {
        val cfg = prefs.loadBridgeConfig()
        val deviceRecord = TrustedDeviceRecord(
            deviceId = cfg.deviceId,
            label = prefs.defaultDeviceLabel(),
            trusted = true,
            lastSeen = System.currentTimeMillis()
        )
        if (cfg.isLinked) {
            client.syncPairIndexAndAccountCode(cfg.userKey, cfg.googleAccountEmail)
            client.registerTrustedDevice(cfg.userKey, deviceRecord)
            if (cfg.googleAccountEmail.isNotBlank()) {
                client.syncProfile(cfg.userKey, cfg.googleAccountEmail)
            }
            // Ensure no leftover temporary guest_{deviceId} node remains for an already linked device
            cleanupGuestNamespaceNow(SecurePrefsRepository.guestUserKey(cfg.deviceId))
        }
        val remoteDevices = if (cfg.isLinked) client.fetchTrustedDevices(cfg.userKey) else emptyList()
        val remoteTheme = client.fetchGlobalDefaultTheme()
        if (remoteTheme != null) {
            prefs.saveGlobalDefaultTheme(remoteTheme)
        }
        _state.update {
            it.copy(
                userKey = cfg.userKey,
                activeVin = cfg.vin,
                trustedDevices = if (remoteDevices.isNotEmpty()) remoteDevices else if (cfg.isLinked) listOf(deviceRecord) else emptyList(),
                globalDefaultTheme = remoteTheme ?: cfg.globalDefaultTheme
            )
        }
    }

    suspend fun linkByQrOrSixDigitCode(rawInput: String): PairLinkResult {
        val currentCfg = prefs.loadBridgeConfig()
        if (currentCfg.isLinked) {
            return PairLinkResult.Error("Sign out first to link a different account")
        }
        val previousGuestKeys = linkedSetOf(
            currentCfg.userKey,
            SecurePrefsRepository.guestUserKey(currentCfg.deviceId)
        )

        val resolved: PairLinkResult = when (val parsed = TeslaMediaServerClient.parsePairingInput(rawInput)) {
            is PairInputResult.PairKey -> PairLinkResult.Success(userKey = parsed.userKey, email = "")
            is PairInputResult.SixDigitCode -> client.lookupPairCode(parsed.code)
            is PairInputResult.Invalid -> PairLinkResult.Error("Scan a ?pairKey QR code or enter a 6-digit code")
        }

        if (resolved is PairLinkResult.Success) {
            val updatedCfg = prefs.saveLinkedUserKey(resolved.userKey, resolved.email)
            val deviceRecord = TrustedDeviceRecord(
                deviceId = updatedCfg.deviceId,
                label = prefs.defaultDeviceLabel(),
                trusted = true,
                lastSeen = System.currentTimeMillis()
            )
            client.syncPairIndexAndAccountCode(updatedCfg.userKey, updatedCfg.googleAccountEmail)
            client.syncProfile(updatedCfg.userKey, updatedCfg.googleAccountEmail)
            client.registerTrustedDevice(updatedCfg.userKey, deviceRecord)
            // Immediately delete temporary /teslamedia/guest_{deviceId}.json once linked to permanent account
            cleanupGuestNamespaceNow(*previousGuestKeys.toTypedArray())
            val devices = client.fetchTrustedDevices(updatedCfg.userKey)
            _state.update {
                it.copy(
                    userKey = updatedCfg.userKey,
                    isTrusted = true,
                    trustedDevices = if (devices.isNotEmpty()) devices else listOf(deviceRecord),
                    lastError = null
                )
            }
            if (hasLiveBleTelemetry && latestPending != null) {
                triggerUploadLoop(immediate = true)
            }
        }
        return resolved
    }

    /**
     * Links the app to a site QR (`?pairKey={userKey}`) or 6-digit pair code during Connection setup,
     * then immediately checks `/teslamedia/{userKey}/vehicles` for any previously saved VIN codes.
     */
    suspend fun linkAccountAndFetchVehicles(rawInput: String): QrAccountVehiclesResult {
        val currentCfg = prefs.loadBridgeConfig()
        val previousGuestKeys = linkedSetOf(
            currentCfg.userKey,
            SecurePrefsRepository.guestUserKey(currentCfg.deviceId)
        )

        val resolved: PairLinkResult = when (val parsed = TeslaMediaServerClient.parsePairingInput(rawInput)) {
            is PairInputResult.PairKey -> PairLinkResult.Success(userKey = parsed.userKey, email = "")
            is PairInputResult.SixDigitCode -> client.lookupPairCode(parsed.code)
            is PairInputResult.Invalid -> PairLinkResult.Error("Scan a ?pairKey QR code or enter a 6-digit code")
        }

        return when (resolved) {
            is PairLinkResult.Error -> QrAccountVehiclesResult.Error(resolved.message)
            is PairLinkResult.Success -> {
                val updatedCfg = prefs.saveLinkedUserKey(resolved.userKey, resolved.email)
                val deviceRecord = TrustedDeviceRecord(
                    deviceId = updatedCfg.deviceId,
                    label = prefs.defaultDeviceLabel(),
                    trusted = true,
                    lastSeen = System.currentTimeMillis()
                )
                client.syncPairIndexAndAccountCode(updatedCfg.userKey, updatedCfg.googleAccountEmail)
                client.syncProfile(updatedCfg.userKey, updatedCfg.googleAccountEmail)
                client.registerTrustedDevice(updatedCfg.userKey, deviceRecord)
                cleanupGuestNamespaceNow(*previousGuestKeys.toTypedArray())

                val devices = client.fetchTrustedDevices(updatedCfg.userKey)
                val vehicles = client.fetchAccountVehicles(updatedCfg.userKey)
                _state.update {
                    it.copy(
                        userKey = updatedCfg.userKey,
                        isTrusted = true,
                        trustedDevices = if (devices.isNotEmpty()) devices else listOf(deviceRecord),
                        lastError = null
                    )
                }
                if (hasLiveBleTelemetry && latestPending != null) {
                    triggerUploadLoop(immediate = true)
                }
                scope.launch {
                    runCatching { refreshVehicleLocationNow() }
                }
                QrAccountVehiclesResult.Success(
                    userKey = updatedCfg.userKey,
                    email = updatedCfg.googleAccountEmail,
                    vehicles = vehicles
                )
            }
        }
    }

    suspend fun fetchSavedVehiclesForCurrentAccount(): QrAccountVehiclesResult {
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isLinked || cfg.userKey.isBlank() || cfg.userKey.startsWith("guest_")) {
            return QrAccountVehiclesResult.Error("Account is not linked yet")
        }
        val vehicles = client.fetchAccountVehicles(cfg.userKey)
        return QrAccountVehiclesResult.Success(
            userKey = cfg.userKey,
            email = cfg.googleAccountEmail,
            vehicles = vehicles
        )
    }

    suspend fun cleanupGuestNamespaceNow(vararg candidateGuestKeys: String) {
        candidateGuestKeys
            .map { it.trim() }
            .filter { it.startsWith("guest_") && it.length > "guest_".length }
            .distinct()
            .forEach { guestKey ->
                runCatching { client.deleteGuestNamespace(guestKey) }
            }
    }

    fun onAccountSignedIn(previousUserKey: String, language: String) {
        scope.launch {
            val cfg = prefs.loadBridgeConfig()
            val guestKeys = linkedSetOf(
                previousUserKey,
                SecurePrefsRepository.guestUserKey(cfg.deviceId)
            )
            if (cfg.isLinked) {
                client.syncPairIndexAndAccountCode(cfg.userKey, cfg.googleAccountEmail)
                client.syncProfile(cfg.userKey, cfg.googleAccountEmail)
                client.syncUserSettings(
                    userKey = cfg.userKey,
                    theme = cfg.effectiveTheme,
                    language = language,
                    quickControlsOrder = cfg.quickControlsOrder
                )
                val deviceRecord = TrustedDeviceRecord(
                    deviceId = cfg.deviceId,
                    label = prefs.defaultDeviceLabel(),
                    trusted = true,
                    lastSeen = System.currentTimeMillis()
                )
                client.registerTrustedDevice(cfg.userKey, deviceRecord)
                if (SecurePrefsRepository.isAllowedLiveVin(cfg.vin)) {
                    client.syncVehicleSettings(
                        userKey = cfg.userKey,
                        vin = cfg.vin,
                        model = cfg.vehicleModelId.ifBlank { "model_y" },
                        paintColor = cfg.vehiclePaintHex,
                        tpmsMinBar = cfg.tpmsMinBar
                    )
                }
                // Immediately delete temporary /teslamedia/guest_{deviceId}.json
                cleanupGuestNamespaceNow(*guestKeys.toTypedArray())
                val devices = client.fetchTrustedDevices(cfg.userKey)
                _state.update {
                    it.copy(
                        userKey = cfg.userKey,
                        activeVin = cfg.vin,
                        trustedDevices = if (devices.isNotEmpty()) devices else listOf(deviceRecord),
                        lastError = null
                    )
                }
                if (hasLiveBleTelemetry && latestPending != null) {
                    triggerUploadLoop(immediate = true)
                }
                runCatching { refreshVehicleLocationNow() }
            }
        }
    }

    suspend fun refreshTrustedDevices() {
        val cfg = prefs.loadBridgeConfig()
        val devices = if (cfg.isLinked) client.fetchTrustedDevices(cfg.userKey) else emptyList()
        _state.update { it.copy(userKey = cfg.userKey, trustedDevices = devices) }
    }

    suspend fun disconnectTrustedDevice(targetDeviceId: String): RtdbWriteResult {
        val cfg = prefs.loadBridgeConfig()
        val res = client.removeTrustedDevice(cfg.userKey, targetDeviceId)
        val remaining = _state.value.trustedDevices.filterNot { it.deviceId == targetDeviceId }
        if (targetDeviceId == cfg.deviceId) {
            runCatching { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() }
            val fallbackCfg = prefs.signOutAccount()
            _state.update {
                it.copy(
                    userKey = fallbackCfg.userKey,
                    trustedDevices = remaining
                )
            }
        } else {
            _state.update { it.copy(trustedDevices = remaining) }
        }
        return res
    }

    fun syncAccountAndSettings(language: String) {
        scope.launch {
            val cfg = prefs.loadBridgeConfig()
            if (cfg.isLinked) {
                client.syncPairIndexAndAccountCode(cfg.userKey, cfg.googleAccountEmail)
            }
            client.syncProfile(cfg.userKey, cfg.googleAccountEmail)
            client.syncUserSettings(
                userKey = cfg.userKey,
                theme = cfg.effectiveTheme,
                language = language,
                quickControlsOrder = cfg.quickControlsOrder
            )
            val deviceRecord = TrustedDeviceRecord(
                deviceId = cfg.deviceId,
                label = prefs.defaultDeviceLabel(),
                trusted = true,
                lastSeen = System.currentTimeMillis()
            )
            client.registerTrustedDevice(cfg.userKey, deviceRecord)
            val devices = if (cfg.isLinked) client.fetchTrustedDevices(cfg.userKey) else emptyList()
            _state.update {
                it.copy(
                    userKey = cfg.userKey,
                    activeVin = cfg.vin,
                    trustedDevices = if (devices.isNotEmpty()) devices else listOf(deviceRecord)
                )
            }
        }
    }

    fun syncActiveVehicleSettings() {
        scope.launch {
            val cfg = prefs.loadBridgeConfig()
            if (!SecurePrefsRepository.isAllowedLiveVin(cfg.vin)) return@launch
            client.syncVehicleSettings(
                userKey = cfg.userKey,
                vin = cfg.vin,
                model = cfg.vehicleModelId.ifBlank { "model_y" },
                paintColor = cfg.vehiclePaintHex,
                tpmsMinBar = cfg.tpmsMinBar
            )
        }
    }

    suspend fun updateGlobalDefaultTheme(theme: String): RtdbWriteResult {
        val cfg = prefs.loadBridgeConfig()
        val res = client.writeGlobalDefaultTheme(cfg.userKey, theme)
        if (res is RtdbWriteResult.Success) {
            val normalized = SecurePrefsRepository.normalizeThemeMode(theme)
            prefs.saveGlobalDefaultTheme(normalized)
            _state.update { it.copy(globalDefaultTheme = normalized, lastError = null) }
        } else if (res is RtdbWriteResult.Error) {
            _state.update { it.copy(lastError = res.message) }
        }
        return res
    }

    fun setUploadEnabled(enabled: Boolean) {
        prefs.setUploadTelemetryEnabled(enabled)
        _state.update { it.copy(uploadEnabled = enabled) }
        if (enabled && latestPending != null) {
            triggerUploadLoop(immediate = true)
        }
    }

    fun setLiveBleTelemetryReady(ready: Boolean) {
        hasLiveBleTelemetry = ready
        if (!ready) {
            latestPending = null
        }
    }

    fun submitSnapshot(
        payload: VehicleTelemetryPayload,
        immediate: Boolean = false,
        fromLiveBle: Boolean = true
    ) {
        if (!fromLiveBle) return
        if (TelemetryMapper.isPlaceholderTelemetry(payload)) return
        val cfg = prefs.loadBridgeConfig()
        val targetVin = SecurePrefsRepository.sanitizeVinKey(payload.vin ?: cfg.vin)
        if (!SecurePrefsRepository.isAllowedLiveVin(targetVin)) return

        hasLiveBleTelemetry = true
        latestPending = payload.copy(vin = targetVin)
        if (!cfg.uploadTelemetryEnabled) return
        triggerUploadLoop(immediate = immediate)
    }

    fun sendNow(fallbackPayload: VehicleTelemetryPayload?, hasLiveTelemetry: Boolean = hasLiveBleTelemetry) {
        if (!hasLiveTelemetry) return
        if (fallbackPayload != null && !TelemetryMapper.isPlaceholderTelemetry(fallbackPayload)) {
            val cfg = prefs.loadBridgeConfig()
            val targetVin = SecurePrefsRepository.sanitizeVinKey(fallbackPayload.vin ?: cfg.vin)
            if (SecurePrefsRepository.isAllowedLiveVin(targetVin)) {
                latestPending = fallbackPayload.copy(vin = targetVin)
            }
        }
        backoffIndex = 0
        nextAllowedAttemptMs = 0L
        if (latestPending == null) return
        triggerUploadLoop(immediate = true)
    }

    fun flushIfPending() {
        if (hasLiveBleTelemetry && latestPending != null) {
            triggerUploadLoop(immediate = false)
        }
    }

    /**
     * Called when Tesla BLE GetLocationState delivers live GPS coordinates from the car.
     * Immediately updates UI state and mirrors coordinates to
     * /teslamedia/{userKey}/vehicles/{VIN}/location.json so remote devices see the car's location.
     */
    fun submitBleLocation(location: VehicleLocationRecord) {
        if (!TeslaMediaServerClient.isValidCoordinates(location.lat, location.lng)) return
        val cfg = prefs.loadBridgeConfig()
        val targetVin = SecurePrefsRepository.sanitizeVinKey(cfg.vin)
        val scopeKey = "${cfg.userKey}|$targetVin"
        val normalized = location.copy(
            updatedAt = if (location.updatedAt > 0L) location.updatedAt else System.currentTimeMillis(),
            source = "ble"
        )
        val current = _vehicleLocation.value
        if (lastLocationScopeKey != scopeKey || current == null || normalized.updatedAt >= current.updatedAt) {
            lastLocationScopeKey = scopeKey
            _vehicleLocation.value = normalized
        }
        if (cfg.uploadTelemetryEnabled && cfg.userKey.isNotBlank() && SecurePrefsRepository.isAllowedLiveVin(targetVin)) {
            scope.launch {
                runCatching {
                    client.uploadVehicleLocation(
                        userKey = cfg.userKey,
                        vin = targetVin,
                        location = normalized
                    )
                }
            }
        }
    }

    fun publishGatewayLocationLocal(location: VehicleLocationRecord) {
        if (!TeslaMediaServerClient.isValidCoordinates(location.lat, location.lng)) return
        val cfg = prefs.loadBridgeConfig()
        val scopeKey = "${cfg.userKey}|${SecurePrefsRepository.sanitizeVinKey(cfg.vin)}"
        lastLocationScopeKey = scopeKey
        _vehicleLocation.value = location
    }

    /**
     * Fetches the latest vehicle GPS coordinates from Firebase RTDB:
     * primary /teslamedia/{userKey}/vehicles/{VIN}/location, fallback /teslamedia/{userKey}/location.
     * Merges with any active BLE GPS reading by keeping the freshest timestamp.
     */
    suspend fun refreshVehicleLocationNow(): VehicleLocationRecord? {
        val cfg = prefs.loadBridgeConfig()
        val cleanUserKey = cfg.userKey.trim()
        if (cleanUserKey.isBlank()) return _vehicleLocation.value
        val scopeKey = "$cleanUserKey|${cfg.vin}"
        if (lastLocationScopeKey.isNotBlank() && lastLocationScopeKey != scopeKey) {
            lastLocationScopeKey = scopeKey
            _vehicleLocation.value = null
        }
        _isRefreshingLocation.value = true
        return try {
            val remote = client.fetchVehicleLocation(cleanUserKey, cfg.vin)
            if (remote != null && TeslaMediaServerClient.isValidCoordinates(remote.lat, remote.lng)) {
                val current = _vehicleLocation.value
                val shouldReplace = current == null ||
                    lastLocationScopeKey != scopeKey ||
                    remote.updatedAt > current.updatedAt ||
                    (remote.updatedAt == current.updatedAt && current.source != "ble")
                if (shouldReplace) {
                    lastLocationScopeKey = scopeKey
                    _vehicleLocation.value = remote
                }
            }
            _vehicleLocation.value
        } finally {
            _isRefreshingLocation.value = false
        }
    }

    fun updateObservedActiveBleLink(record: ActiveBleLinkRecord?) {
        _activeBleLink.value = record
    }

    /**
     * Publishes this device's live BLE connection status to `/vehicles/{VIN}/activeBleLink`.
     * When disconnecting, only clears the node if this device currently owns it so another
     * phone's active BLE session is never overwritten.
     */
    fun publishBleLinkStatus(connected: Boolean) {
        isLocalBleConnected = connected
        scope.launch {
            val cfg = prefs.loadBridgeConfig()
            val cleanVin = SecurePrefsRepository.sanitizeVinKey(cfg.vin)
            if (!cfg.isLinked || cfg.userKey.isBlank() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
                return@launch
            }
            val now = System.currentTimeMillis()
            if (!connected) {
                val existing = client.fetchActiveBleLink(cfg.userKey, cleanVin)
                if (existing != null &&
                    existing.connected &&
                    existing.deviceId.isNotBlank() &&
                    existing.deviceId != cfg.deviceId
                ) {
                    _activeBleLink.value = existing
                    return@launch
                }
            }
            val label = prefs.defaultDeviceLabel()
            val result = client.publishActiveBleLink(
                userKey = cfg.userKey,
                vin = cleanVin,
                deviceId = cfg.deviceId,
                deviceLabel = label,
                connected = connected,
                isCarGateway = cfg.isCarGatewayMode,
                updatedAt = now
            )
            if (result is RtdbWriteResult.Success) {
                _activeBleLink.value = ActiveBleLinkRecord(
                    deviceId = cfg.deviceId,
                    deviceLabel = label,
                    connected = connected,
                    isCarGateway = cfg.isCarGatewayMode,
                    updatedAt = now
                )
            }
        }
    }

    suspend fun refreshCloudVehicleStateNow() {
        val cfg = prefs.loadBridgeConfig()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(cfg.vin)
        if (!cfg.isLinked || cfg.userKey.isBlank() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return
        }
        runCatching { refreshVehicleLocationNow() }
        val activeLink = runCatching { client.fetchActiveBleLink(cfg.userKey, cleanVin) }.getOrNull()
        _activeBleLink.value = activeLink
        if (!isLocalBleConnected) {
            val remoteTelemetry = runCatching { client.fetchVehicleTelemetry(cfg.userKey, cleanVin) }.getOrNull()
            if (remoteTelemetry != null) {
                _cloudTelemetry.value = remoteTelemetry
            }
        }
    }

    /**
     * Online Remote Mode command dispatch: enqueues a BLE command into Firebase RTDB so the
     * in-car Car Bridge phone executes it over BLE and pushes updated telemetry back.
     */
    fun sendOnlineCommand(
        commandId: String,
        args: Map<String, String> = emptyMap()
    ) {
        val remoteCmd = TeslaMediaServerClient.bleCommandToRemoteCommand(commandId, args) ?: return
        scope.launch {
            val cfg = prefs.loadBridgeConfig()
            val cleanVin = SecurePrefsRepository.sanitizeVinKey(cfg.vin)
            if (!cfg.isLinked || cfg.userKey.isBlank() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
                return@launch
            }
            _onlineCommandStatus.value = "sending:$commandId"
            val res = client.enqueueVehicleCommand(
                userKey = cfg.userKey,
                vin = cleanVin,
                command = remoteCmd,
                sourceDeviceId = cfg.deviceId
            )
            if (res is RtdbWriteResult.Success) {
                _onlineCommandStatus.value = "sent:$commandId"
                scheduleOnlineTelemetryFollowUp()
            } else {
                _onlineCommandStatus.value = "error:${(res as? RtdbWriteResult.Error)?.message.orEmpty()}"
            }
        }
    }

    fun requestOnlineTelemetryRefresh() {
        scope.launch {
            val cfg = prefs.loadBridgeConfig()
            val cleanVin = SecurePrefsRepository.sanitizeVinKey(cfg.vin)
            if (!cfg.isLinked || cfg.userKey.isBlank() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
                return@launch
            }
            _onlineCommandStatus.value = "syncing"
            client.sendTelemetryRequest(
                userKey = cfg.userKey,
                vin = cleanVin,
                reason = "online_remote"
            )
            scheduleOnlineTelemetryFollowUp()
        }
    }

    private fun scheduleOnlineTelemetryFollowUp() {
        onlineFollowUpJob?.cancel()
        onlineFollowUpJob = scope.launch {
            delay(2_500L)
            runCatching { refreshCloudVehicleStateNow() }
            delay(3_500L)
            runCatching { refreshCloudVehicleStateNow() }
            _onlineCommandStatus.value = null
        }
    }

    fun startLocationTracking() {
        if (locationPollingJob?.isActive == true) return
        locationPollingJob = scope.launch {
            while (isActive) {
                runCatching { refreshCloudVehicleStateNow() }
                delay(LOCATION_POLL_INTERVAL_MS)
            }
        }
    }

    fun stopLocationTracking() {
        locationPollingJob?.cancel()
        locationPollingJob = null
    }

    private val workerStartLock = Any()

    private fun triggerUploadLoop(immediate: Boolean) {
        if (immediate) {
            nextAllowedAttemptMs = 0L
        }
        synchronized(workerStartLock) {
            if (workerJob?.isActive == true) return
            workerJob = scope.launch {
                try {
                    while (true) {
                        val cfg = prefs.loadBridgeConfig()
                        if (!cfg.uploadTelemetryEnabled || !hasLiveBleTelemetry) break

                        val now = System.currentTimeMillis()
                        if (now < nextAllowedAttemptMs) {
                            delay((nextAllowedAttemptMs - now).coerceAtMost(MAX_BACKOFF_MS))
                            continue
                        }

                        val snapshot = queueLock.withLock {
                            latestPending.also { latestPending = null }
                        } ?: break

                        val targetVin = SecurePrefsRepository.sanitizeVinKey(snapshot.vin ?: cfg.vin)
                        if (!SecurePrefsRepository.isAllowedLiveVin(targetVin) || TelemetryMapper.isPlaceholderTelemetry(snapshot)) {
                            continue
                        }

                        _state.update { it.copy(isUploading = true, userKey = cfg.userKey, activeVin = targetVin) }
                        val res = client.uploadVehicleTelemetry(
                            userKey = cfg.userKey,
                            vin = targetVin,
                            payload = snapshot
                        )
                        _state.update { it.copy(isUploading = false) }

                        when (res) {
                            is RtdbWriteResult.Success -> {
                                val okAt = System.currentTimeMillis()
                                backoffIndex = 0
                                nextAllowedAttemptMs = 0L
                                prefs.recordUploadSuccess(okAt)
                                _state.update {
                                    it.copy(
                                        lastSuccessEpochMs = okAt,
                                        lastError = null
                                    )
                                }
                            }
                            is RtdbWriteResult.Error -> {
                                queueLock.withLock {
                                    if (latestPending == null) {
                                        latestPending = snapshot
                                    }
                                }
                                val delayMs = BACKOFF_STEPS_MS[backoffIndex.coerceAtMost(BACKOFF_STEPS_MS.lastIndex)]
                                backoffIndex = (backoffIndex + 1).coerceAtMost(BACKOFF_STEPS_MS.lastIndex)
                                nextAllowedAttemptMs = System.currentTimeMillis() + delayMs
                                prefs.recordUploadError(res.message)
                                _state.update { it.copy(lastError = res.message) }
                                delay(delayMs)
                            }
                        }
                    }
                } finally {
                    _state.update { it.copy(isUploading = false) }
                    val hasMore = queueLock.withLock { latestPending != null }
                    if (hasMore && hasLiveBleTelemetry) {
                        synchronized(workerStartLock) {
                            workerJob = null
                        }
                        triggerUploadLoop(immediate = false)
                    }
                }
            }
        }
    }

    suspend fun sendLinkToCar(url: String, type: String): RtdbWriteResult {
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isLinked || cfg.userKey.isBlank() || cfg.userKey.startsWith("guest_", ignoreCase = true)) {
            return RtdbWriteResult.Error("Account not linked")
        }
        return client.sendCarInboxLink(cfg.userKey, url, type)
    }

    companion object {
        private val BACKOFF_STEPS_MS = longArrayOf(
            5_000L,
            15_000L,
            30_000L,
            60_000L,
            120_000L,
            300_000L
        )
        private const val MAX_BACKOFF_MS = 300_000L
        private const val LOCATION_POLL_INTERVAL_MS = 8_000L
    }
}
