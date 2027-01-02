package com.teslakey.companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.teslakey.companion.auth.FirebaseGoogleAuthHelper
import com.teslakey.companion.auth.GoogleAuthUser
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.ble.TeslaBleForegroundService
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.data.VehicleGarageEntry
import com.teslakey.companion.mirror.MirrorStateHolder
import com.teslakey.companion.nfc.NfcKeyCardStore
import com.teslakey.companion.server.AccountVehicleRecord
import com.teslakey.companion.server.CarGatewayManager
import com.teslakey.companion.server.PairInputResult
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.server.TeslaMediaUploader
import com.teslakey.companion.ui.TeslaKeyApp
import com.teslakey.companion.ui.TeslaKeyDestination
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.screens.OnboardingPermissionStep
import com.teslakey.companion.ui.screens.PendingShareEvent
import com.teslakey.companion.ui.screens.classifySmartShare
import com.teslakey.companion.ui.screens.smartShareToastMessage
import com.teslakey.companion.ui.theme.TeslaMediaTheme
import com.teslakey.companion.update.AppUpdateUiState
import com.teslakey.companion.update.AppUpdater
import com.teslakey.companion.update.InstallLaunchResult
import com.teslakey.companion.update.ManualUpdateCheckStatus
import com.teslakey.companion.update.UpdateCheckResult
import com.teslakey.companion.update.UpdateInstallBus
import com.teslakey.companion.update.UpdateInstallEvent
import com.teslakey.companion.widget.S3xyDriveWidgetProvider
import io.github.teslablecontrol.ble.BlePermissions
import io.github.teslablecontrol.core.CommandOutcome
import io.github.teslablecontrol.core.FailureKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : FragmentActivity() {

    private lateinit var prefsRepository: SecurePrefsRepository
    private lateinit var bleEngine: TeslaBleEngine
    private lateinit var uploader: TeslaMediaUploader
    private lateinit var carGatewayManager: CarGatewayManager
    private lateinit var appUpdater: AppUpdater
    private lateinit var nfcKeyCardStore: NfcKeyCardStore
    private lateinit var fleetClient: com.teslakey.companion.server.TeslaTokenVaultClient
    private var updateDownloadJob: Job? = null

    private var activeDestination by mutableStateOf(TeslaKeyDestination.OVERVIEW)
    private var webShellUrl by mutableStateOf(TeslaMediaServerClient.SERVER_BASE)
    private var coldStartShareText by mutableStateOf<String?>(null)
    private var pendingShareEvent by mutableStateOf<PendingShareEvent?>(null)
    private var nextShareEventId: Long = 1L
    private var bridgeConfig by mutableStateOf(BridgeConfig())
    private var hasPermissions by mutableStateOf(false)
    private var hasCameraPermission by mutableStateOf(false)
    private var isBluetoothEnabled by mutableStateOf(false)
    private var isLocationRequiredAndOff by mutableStateOf(false)
    private var isIgnoringBatteryOptimizations by mutableStateOf(false)
    private var isMirrorAccessibilityEnabled by mutableStateOf(false)
    private var isAsleep by mutableStateOf(false)
    private var isSyncing by mutableStateOf(false)
    private var telemetryError by mutableStateOf<String?>(null)
    private var currentLanguage by mutableStateOf(LocaleHelper.LANG_KA)
    private var showSplash by mutableStateOf(true)
    private var isSigningInGoogle by mutableStateOf(false)
    private var googleAuthError by mutableStateOf<String?>(null)
    private var updateUiState by mutableStateOf(AppUpdateUiState())

    // Sequential onboarding state (only prompts missing permissions once)
    private var onboardingQueue by mutableStateOf<List<OnboardingPermissionStep>>(emptyList())
    private var onboardingIndex by mutableIntStateOf(0)
    private var onboardingStepDenied by mutableStateOf(false)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    private val blePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        refreshSystemFlags()
        val granted = hasPermissions && results.values.all { it }
        if (granted) {
            syncBackgroundServiceState()
        }
        handleOnboardingStepOutcome(OnboardingPermissionStep.BLUETOOTH, granted)
    }

    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshSystemFlags()
        handleOnboardingStepOutcome(OnboardingPermissionStep.CAMERA, granted)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshSystemFlags()
        handleOnboardingStepOutcome(OnboardingPermissionStep.NOTIFICATIONS, granted)
    }

    private val batteryOptimizationLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshSystemFlags()
        val granted = BlePermissions.isIgnoringBatteryOptimizations(this)
        handleOnboardingStepOutcome(OnboardingPermissionStep.BATTERY, granted)
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        isBluetoothEnabled = bleEngine.isBluetoothEnabled()
    }

    private val gatewayLocationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshSystemFlags()
        carGatewayManager.syncWithConfig()
        syncBackgroundServiceState()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        currentLanguage = LocaleHelper.getLanguage(this)

        val container = (application as TeslaMediaApplication).container
        prefsRepository = container.prefsRepository
        bleEngine = container.bleEngine
        uploader = container.uploader
        carGatewayManager = container.carGatewayManager
        appUpdater = container.appUpdater
        appUpdater.cleanupInstalledApkIfNeeded()
        nfcKeyCardStore = NfcKeyCardStore.getInstance(applicationContext)
        fleetClient = com.teslakey.companion.server.TeslaTokenVaultClient(applicationContext)

        bridgeConfig = prefsRepository.loadBridgeConfig()
        webShellUrl = bridgeConfig.serverBaseUrl
        bleEngine.setOnBleKeyChangedListener { key ->
            prefsRepository.setBleVehicleKey(key)
            runOnUiThread {
                if (bridgeConfig.bleVehicleKey != key) {
                    bridgeConfig = bridgeConfig.copy(bleVehicleKey = key)
                }
            }
        }
        bleEngine.setActiveTarget(bridgeConfig.vin, bridgeConfig.bleVehicleKey)
        bleEngine.setCarGatewayMode(bridgeConfig.isCarGatewayMode)
        bleEngine.setPassiveProximityEnabled(bridgeConfig.passivePhoneKeyEnabled)
        bleEngine.setBackgroundTelemetrySyncEnabled(bridgeConfig.uploadTelemetryEnabled)
        bleEngine.setBleEnabled(bridgeConfig.bleEnabled)
        com.teslakey.companion.ui.components.FeatureHighlightStore.init(applicationContext)
        com.teslakey.companion.obd2.Obd2ScannerManager.init(applicationContext)
        com.teslakey.companion.climate.ClimateScheduleStore.init(applicationContext)
        carGatewayManager.syncWithConfig()
        refreshSystemFlags()
        syncBackgroundServiceState()
        initializeOnboardingQueue()
        handleIncomingIntent(intent, isColdStart = true)

        // Surface native Android PackageInstaller session results (e.g. confirmation prompt or error)
        lifecycleScope.launch {
            UpdateInstallBus.events.collect { event ->
                when (event) {
                    is UpdateInstallEvent.PendingUserAction -> {
                        runCatching {
                            startActivity(event.confirmIntent)
                        }.onFailure { err ->
                            updateUiState = updateUiState.copy(
                                showDialog = true,
                                isMinimized = false,
                                awaitingInstallPermission = false,
                                downloadError = err.message ?: "Unable to open Android installer."
                            )
                        }
                    }
                    UpdateInstallEvent.Success -> {
                        appUpdater.clearCachedApkMeta(deleteFile = true)
                        updateUiState = updateUiState.copy(
                            showDialog = false,
                            isMinimized = false,
                            awaitingInstallPermission = false,
                            downloadError = null,
                            downloadedApkFile = null
                        )
                    }
                    UpdateInstallEvent.Cancelled -> {
                        // Keep downloadedApkFile persisted so the user can install later without re-downloading
                        updateUiState = updateUiState.copy(
                            awaitingInstallPermission = false
                        )
                    }
                    is UpdateInstallEvent.Error -> {
                        appUpdater.clearCachedApkMeta(deleteFile = true)
                        updateUiState = updateUiState.copy(
                            showDialog = true,
                            isMinimized = false,
                            awaitingInstallPermission = false,
                            downloadedApkFile = null,
                            downloadError = event.message
                        )
                    }
                }
            }
        }

        // Quiet background update check on app startup
        if (!container.hasAutoCheckedUpdateThisSession) {
            container.hasAutoCheckedUpdateThisSession = true
            runAutoUpdateCheck(force = true, initialDelayMs = 1200L)
        }
        FirebaseGoogleAuthHelper.checkPendingAuthResult(
            context = this,
            onSuccess = { user -> handleGoogleSignInSuccess(user) },
            onError = { err ->
                isSigningInGoogle = false
                googleAuthError = err
            }
        )
        FirebaseGoogleAuthHelper.syncExistingUser(this) { user ->
            if (!user.idToken.isNullOrBlank()) {
                prefsRepository.saveFirebaseIdToken(user.idToken)
            }
            if (!bridgeConfig.googleAccountEmail.equals(user.email, ignoreCase = true)) {
                val previousUserKey = bridgeConfig.userKey
                bridgeConfig = prefsRepository.saveGoogleAccount(user.email, user.displayName)
                uploader.onAccountSignedIn(previousUserKey, currentLanguage)
            }
        }

        setContent {
            LaunchedEffect(Unit) {
                delay(650L)
                showSplash = false
            }

            val connectionState by bleEngine.connectionState.collectAsState()
            val bleEnabled by bleEngine.bleEnabled.collectAsState()
            val isScanning by bleEngine.isScanning.collectAsState()
            val isConnecting by bleEngine.isConnecting.collectAsState()
            val isPairing by bleEngine.isPairing.collectAsState()
            val isVerifyingKey by bleEngine.isVerifyingKey.collectAsState()
            val autoConnectStatus by bleEngine.autoConnectStatus.collectAsState()
            val bleKeyStatus by bleEngine.bleKeyStatus.collectAsState()
            val rememberedBleAddress by bleEngine.rememberedBleAddress.collectAsState()
            val discoveredCars by bleEngine.discoveredCars.collectAsState()
            val nearbyBleCount by bleEngine.nearbyBleCount.collectAsState()
            val nearbyBleDevices by bleEngine.nearbyBleDevices.collectAsState()
            val enrollmentState by bleEngine.enrollmentState.collectAsState()
            val closureState by bleEngine.closureState.collectAsState()
            val activityState by bleEngine.activityStage.collectAsState()
            val controllerState by bleEngine.controllerState.collectAsState()
            val bleTelemetry by bleEngine.bleTelemetry.collectAsState()
            val lastUpdatedEpochMs by bleEngine.lastUpdatedEpochMs.collectAsState()
            val confirmationState by bleEngine.commandConfirmation.collectAsState()
            val headlightsLit by bleEngine.headlightsLit.collectAsState()
            val ventAutoCloseDeadlineMs by bleEngine.ventAutoCloseDeadlineMs.collectAsState()
            val remoteStartActive by bleEngine.remoteStartActive.collectAsState()
            val lastBleError by bleEngine.lastError.collectAsState()
            val currentRssi by bleEngine.currentRssi.collectAsState()
            val proximityStatus by bleEngine.proximityStatus.collectAsState()
            val sessionReady by bleEngine.sessionReady.collectAsState()
            val uploadState by uploader.state.collectAsState()
            val vehicleLocation by uploader.vehicleLocation.collectAsState()
            val isRefreshingLocation by uploader.isRefreshingLocation.collectAsState()
            val activeBleLink by uploader.activeBleLink.collectAsState()
            val cloudTelemetry by uploader.cloudTelemetry.collectAsState()
            val fleetTelemetry by com.teslakey.companion.server.TeslaFleetTelemetryCache.telemetry.collectAsState()
            val onlineCommandStatus by uploader.onlineCommandStatus.collectAsState()
            val isMirroring by MirrorStateHolder.isMirroring.collectAsState()
            val mirrorWidth by MirrorStateHolder.mirrorWidth.collectAsState()
            val mirrorHeight by MirrorStateHolder.mirrorHeight.collectAsState()
            val mirrorFramesSent by MirrorStateHolder.framesSent.collectAsState()
            val isAccessibilityRunning by MirrorStateHolder.isAccessibilityRunning.collectAsState()
            val nfcKeyCardState by nfcKeyCardStore.state.collectAsState()
            val keyManagerStatus by bleEngine.keyManager.status.collectAsState()
            val hasLocalBleKey = keyManagerStatus == io.github.teslablecontrol.keys.KeyManager.Status.READY

            androidx.compose.runtime.DisposableEffect(bleEngine) {
                bleEngine.setOnKeyVerifiedListener { verifiedKey, epochMs ->
                    runOnUiThread {
                        prefsRepository.recordBleHandshakeSuccess(verifiedKey, epochMs)
                        val targetVin = if (VinUtils.isValidVin(verifiedKey)) verifiedKey else bridgeConfig.vin
                        if (VinUtils.isValidVin(targetVin)) {
                            prefsRepository.recordBleHandshakeSuccess(targetVin, epochMs)
                        }
                        bridgeConfig = prefsRepository.markVinKeyEnrolledLocally(targetVin, true)
                    }
                }
                onDispose {
                    bleEngine.setOnKeyVerifiedListener(null)
                }
            }

            LaunchedEffect(bridgeConfig.effectiveBleKey) {
                val targetKey = bridgeConfig.effectiveBleKey
                val savedHandshake = prefsRepository.getLastBleHandshakeMs(targetKey)
                    ?: prefsRepository.getLastBleHandshakeMs(bridgeConfig.vin)
                bleEngine.setLastHandshakeHint(savedHandshake)
            }

            val isOnlineRemoteMode = !bridgeConfig.isCarGatewayMode &&
                connectionState != BleConnectionState.CONNECTED &&
                (
                    (bridgeConfig.isLinked && SecurePrefsRepository.isAllowedLiveVin(bridgeConfig.vin)) ||
                        prefsRepository.hasTeslaApiToken()
                )

            val bestRemoteTelemetry = listOfNotNull(fleetTelemetry, cloudTelemetry)
                .maxByOrNull { it.updatedAt ?: 0L }

            val effectiveTelemetry = if (connectionState == BleConnectionState.CONNECTED && bleTelemetry != null) {
                bleTelemetry
            } else {
                bestRemoteTelemetry ?: bleTelemetry
            }

            val effectiveLastUpdatedEpochMs = if (connectionState == BleConnectionState.CONNECTED && lastUpdatedEpochMs != null) {
                lastUpdatedEpochMs
            } else {
                bestRemoteTelemetry?.updatedAt ?: lastUpdatedEpochMs
            }

            val effectiveClosureState = if (connectionState == BleConnectionState.CONNECTED || bestRemoteTelemetry == null) {
                closureState
            } else {
                closureState.copy(
                    locked = bestRemoteTelemetry.locked ?: closureState.locked,
                    frunkOpen = bestRemoteTelemetry.frunkOpen ?: closureState.frunkOpen,
                    trunkOpen = bestRemoteTelemetry.trunkOpen ?: closureState.trunkOpen,
                    chargePortOpen = bestRemoteTelemetry.chargePortOpen ?: closureState.chargePortOpen
                )
            }

            LaunchedEffect(sessionReady, bridgeConfig.vin) {
                if (sessionReady) {
                    val activeVin = bridgeConfig.vin
                    if (!bridgeConfig.isKeyEnrolledForVin(activeVin, hasLocalKeyPair = true)) {
                        bridgeConfig = prefsRepository.markVinKeyEnrolledLocally(activeVin, true)
                    }
                }
            }

            LaunchedEffect(uploadState.globalDefaultTheme) {
                if (uploadState.globalDefaultTheme != bridgeConfig.globalDefaultTheme) {
                    bridgeConfig = bridgeConfig.copy(globalDefaultTheme = uploadState.globalDefaultTheme)
                }
            }

            LaunchedEffect(
                effectiveClosureState.locked,
                effectiveTelemetry?.charging?.state,
                effectiveTelemetry?.gear,
                effectiveTelemetry?.speed
            ) {
                val isCharging = effectiveTelemetry?.charging?.state.equals("Charging", ignoreCase = true)
                com.teslakey.companion.obd2.Obd2ScannerManager.onVehicleStateChanged(
                    locked = effectiveTelemetry?.locked ?: effectiveClosureState.locked,
                    charging = isCharging,
                    gear = effectiveTelemetry?.gear,
                    speedKmh = effectiveTelemetry?.speed
                )
            }

            LaunchedEffect(
                hasPermissions,
                isBluetoothEnabled,
                bleEnabled,
                hasLocalBleKey,
                bridgeConfig.isKeyEnrolled,
                bridgeConfig.enrolledLocalVins,
                bridgeConfig.vin,
                bridgeConfig.bleVehicleKey
            ) {
                val targetKey = bridgeConfig.effectiveBleKey
                val locallyEnrolled = bridgeConfig.isKeyEnrolledForVin(bridgeConfig.vin, hasLocalKeyPair = hasLocalBleKey)
                if (bleEnabled && hasPermissions && isBluetoothEnabled && locallyEnrolled && targetKey.isNotBlank()) {
                    bleEngine.autoConnectIfRemembered(targetKey)
                }
            }

            val currentOnboardingStep: OnboardingPermissionStep? = when {
                bridgeConfig.onboardingCompleted || onboardingQueue.isEmpty() -> null
                onboardingIndex < onboardingQueue.size -> onboardingQueue[onboardingIndex]
                else -> OnboardingPermissionStep.ALL_SET
            }

            TeslaMediaTheme(themeMode = bridgeConfig.effectiveTheme) {
                TeslaKeyApp(
                    showSplash = showSplash,
                    onboardingStep = currentOnboardingStep,
                    onboardingStepNumber = (onboardingIndex + 1).coerceAtMost(onboardingQueue.size.coerceAtLeast(1)),
                    onboardingTotalSteps = onboardingQueue.size.coerceAtLeast(1),
                    onboardingDenied = onboardingStepDenied,
                    onOnboardingAllowStep = { step -> requestOnboardingStep(step) },
                    onOnboardingSkipStep = { advanceOnboardingStep() },
                    onOnboardingFinish = {
                        bridgeConfig = bridgeConfig.copy(onboardingCompleted = true)
                        prefsRepository.setOnboardingCompleted(true)
                        onboardingQueue = emptyList()
                    },
                    activeDestination = activeDestination,
                    onSelectDestination = { dest ->
                        if (dest != TeslaKeyDestination.WEBSHELL) {
                            coldStartShareText = null
                        }
                        if (dest == TeslaKeyDestination.LOCATION_CHARGERS) {
                            lifecycleScope.launch {
                                uploader.refreshVehicleLocationNow()
                            }
                        }
                        activeDestination = dest
                    },
                    webShellUrl = webShellUrl,
                    coldStartShareText = coldStartShareText,
                    pendingShareEvent = pendingShareEvent,
                    onConsumePendingShare = { consumedId ->
                        if (pendingShareEvent?.id == consumedId) {
                            pendingShareEvent = null
                        }
                        coldStartShareText = null
                    },
                    config = bridgeConfig,
                    uploadState = uploadState,
                    hasRequiredPermissions = hasPermissions,
                    hasCameraPermission = hasCameraPermission,
                    isBluetoothEnabled = isBluetoothEnabled,
                    bleEnabled = bleEnabled,
                    onToggleBleEnabled = { enabled ->
                        prefsRepository.setBleEnabled(enabled)
                        bridgeConfig = bridgeConfig.copy(bleEnabled = enabled)
                        bleEngine.setBleEnabled(enabled)
                        syncBackgroundServiceState()
                    },
                    isLocationRequiredAndOff = isLocationRequiredAndOff,
                    connectionState = connectionState,
                    discoveredCars = discoveredCars,
                    nearbyBleCount = nearbyBleCount,
                    nearbyBleDevices = nearbyBleDevices,
                    enrollmentState = enrollmentState,
                    closureState = effectiveClosureState,
                    activityStage = activityState?.stage,
                    vehicleSnapshot = controllerState.snapshot,
                    bleTelemetry = effectiveTelemetry,
                    lastUpdatedEpochMs = effectiveLastUpdatedEpochMs,
                    confirmationState = confirmationState,
                    headlightsLit = headlightsLit,
                    ventAutoCloseDeadlineMs = ventAutoCloseDeadlineMs,
                    onSetVentAutoCloseMinutes = { mins ->
                        bridgeConfig = prefsRepository.saveVentAutoCloseMinutes(mins)
                    },
                    onVentWithTimer = { mins ->
                        bleEngine.executeCommand("windows-vent", emptyMap())
                        if (mins > 0) {
                            bleEngine.scheduleVentAutoClose(mins)
                        } else {
                            bleEngine.cancelVentAutoClose()
                        }
                    },
                    onCancelVentTimer = {
                        bleEngine.cancelVentAutoClose()
                    },
                    remoteStartActive = remoteStartActive,
                    lastBleError = lastBleError,
                    currentRssi = currentRssi,
                    proximityStatus = proximityStatus,
                    activeBleLink = activeBleLink,
                    isOnlineRemoteMode = isOnlineRemoteMode,
                    onlineCommandStatus = onlineCommandStatus,
                    vehicleLocation = vehicleLocation,
                    isRefreshingLocation = isRefreshingLocation,
                    onRefreshLocation = {
                        lifecycleScope.launch {
                            uploader.refreshCloudVehicleStateNow()
                        }
                    },
                    sessionReady = sessionReady,
                    hasLocalBleKey = hasLocalBleKey,
                    publicKeyPem = bleEngine.exportPublicKeyPem(),
                    currentLanguage = currentLanguage,
                    onChangeLanguage = { lang ->
                        if (lang != currentLanguage) {
                            LocaleHelper.setLanguage(this, lang)
                            currentLanguage = lang
                            uploader.syncAccountAndSettings(lang)
                            S3xyDriveWidgetProvider.requestUpdateAll(this)
                            recreate()
                        }
                    },
                    isVehicleAsleep = isAsleep,
                    isSyncingTelemetry = isSyncing,
                    telemetryError = telemetryError,
                    onVinChange = { updatedVin ->
                        val clean = updatedVin.trim().uppercase()
                        val next = bridgeConfig.copy(vin = clean)
                        prefsRepository.saveBridgeConfig(next)
                        if (VinUtils.isValidVin(clean)) {
                            val info = VinUtils.parseVinInfo(clean)
                            val detectedModelId = VehicleModelPreset.fromVin(clean)?.id
                                ?: bridgeConfig.vehicleModelId
                            val existingEntry = bridgeConfig.vehicles.firstOrNull { it.vin.equals(clean, ignoreCase = true) }
                            bridgeConfig = prefsRepository.upsertVehicle(
                                VehicleGarageEntry(
                                    vin = clean,
                                    nickname = existingEntry?.nickname?.takeIf { it.isNotBlank() }
                                        ?: info?.shortTitle?.takeIf { it.isNotBlank() }
                                        ?: VehicleModelPreset.resolve(detectedModelId, clean).displayName,
                                    modelId = detectedModelId,
                                    paintHex = existingEntry?.paintHex ?: bridgeConfig.vehiclePaintHex,
                                    tpmsMinBar = existingEntry?.tpmsMinBar ?: bridgeConfig.tpmsMinBar
                                ),
                                makeActive = true
                            )
                        } else {
                            bridgeConfig = prefsRepository.loadBridgeConfig()
                        }
                        bleEngine.setActiveVin(bridgeConfig.vin)
                        uploader.setLiveBleTelemetryReady(bleEngine.hasLiveBleTelemetry.value)
                        uploader.refreshFromPrefs()
                        uploader.syncActiveVehicleSettings()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                    },
                    onSelectVehicle = { targetVin ->
                        bridgeConfig = prefsRepository.selectActiveVehicle(targetVin)
                        bleEngine.setActiveVin(bridgeConfig.vin)
                        uploader.setLiveBleTelemetryReady(bleEngine.hasLiveBleTelemetry.value)
                        uploader.refreshFromPrefs()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                        lifecycleScope.launch { fleetClient.fetchLiveTelemetry() }
                    },
                    onAddVehicle = { entry ->
                        bridgeConfig = prefsRepository.upsertVehicle(entry, makeActive = true)
                        bleEngine.setActiveVin(bridgeConfig.vin)
                        uploader.setLiveBleTelemetryReady(bleEngine.hasLiveBleTelemetry.value)
                        uploader.refreshFromPrefs()
                        uploader.syncActiveVehicleSettings()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                        lifecycleScope.launch { fleetClient.fetchLiveTelemetry() }
                    },
                    onDeleteVehicle = { targetVin ->
                        val wasActive = bridgeConfig.vin.equals(targetVin, ignoreCase = true)
                        if (wasActive) {
                            bleEngine.forgetBleVehicle(targetVin, regenerateKeypair = false)
                            uploader.setLiveBleTelemetryReady(false)
                            prefsRepository.setBleVehicleKey("")
                        }
                        bridgeConfig = prefsRepository.deleteVehicle(targetVin)
                        bleEngine.setActiveVin(bridgeConfig.vin)
                        uploader.refreshFromPrefs()
                        uploader.syncActiveVehicleSettings()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                    },
                    onSelectAppearance = { modelId, paintHex ->
                        bridgeConfig = prefsRepository.saveVehicleAppearance(modelId, paintHex)
                        uploader.syncActiveVehicleSettings()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                    },
                    onUpdateTpmsMinBar = { minBar ->
                        bridgeConfig = prefsRepository.updateActiveVehicleTpmsMinBar(minBar)
                        uploader.syncActiveVehicleSettings()
                    },
                    onChangePersonalTheme = { theme ->
                        bridgeConfig = prefsRepository.savePersonalTheme(theme)
                        uploader.syncAccountAndSettings(currentLanguage)
                    },
                    isSigningInGoogle = isSigningInGoogle,
                    googleAuthError = googleAuthError,
                    onSignInWithGoogle = {
                        isSigningInGoogle = true
                        googleAuthError = null
                        FirebaseGoogleAuthHelper.startGoogleSignIn(
                            activity = this,
                            onSuccess = { user -> handleGoogleSignInSuccess(user) },
                            onError = { err ->
                                isSigningInGoogle = false
                                googleAuthError = err
                            }
                        )
                    },
                    onSignOutAccount = {
                        FirebaseGoogleAuthHelper.signOut(this)
                        googleAuthError = null
                        bridgeConfig = prefsRepository.signOutAccount()
                        webShellUrl = bridgeConfig.serverBaseUrl
                        clearWebShellOriginStorage(bridgeConfig.serverBaseUrl)
                        uploader.refreshFromPrefs()
                    },
                    onRefreshTrustedDevices = {
                        uploader.refreshTrustedDevices()
                    },
                    onDisconnectTrustedDevice = { targetDeviceId ->
                        val res = uploader.disconnectTrustedDevice(targetDeviceId)
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        res
                    },
                    onAdminWriteGlobalTheme = { theme ->
                        val res = uploader.updateGlobalDefaultTheme(theme)
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        res
                    },
                    onUpdateQuickControlsOrder = { newOrder ->
                        val sanitized = SecurePrefsRepository.sanitizeQuickControlsOrder(newOrder)
                        bridgeConfig = bridgeConfig.copy(quickControlsOrder = sanitized)
                        prefsRepository.saveQuickControlsOrder(sanitized)
                        uploader.syncAccountAndSettings(currentLanguage)
                    },
                    onRequestPermissions = {
                        runCatching {
                            blePermissionLauncher.launch(BlePermissions.required.toTypedArray())
                        }
                    },
                    onRequestCameraPermission = {
                        runCatching {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onOpenAppSettings = { openAppSettings() },
                    onOpenLocationSettings = { openLocationSettings() },
                    onEnableBluetooth = {
                        if (BlePermissions.canConnect(this)) {
                            runCatching {
                                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                            }
                        } else {
                            runCatching {
                                blePermissionLauncher.launch(BlePermissions.required.toTypedArray())
                            }
                        }
                    },
                    onStartScan = { bleEngine.startScan(bridgeConfig.vin, autoConnectMatched = true) },
                    onStopScan = { bleEngine.stopScan() },
                    onConnectCar = { car ->
                        val resolvedVin = if (VinUtils.isValidVin(bridgeConfig.vin)) {
                            bridgeConfig.vin
                        } else {
                            bleEngine.findKnownVinForCar(car, bridgeConfig.vehicles.map { it.vin })?.also { matchedVin ->
                                bridgeConfig = if (bridgeConfig.vehicles.any { it.vin.equals(matchedVin, ignoreCase = true) }) {
                                    prefsRepository.selectActiveVehicle(matchedVin)
                                } else {
                                    val info = VinUtils.parseVinInfo(matchedVin)
                                    val detectedModelId = VehicleModelPreset.fromVin(matchedVin)?.id
                                        ?: bridgeConfig.vehicleModelId
                                    prefsRepository.upsertVehicle(
                                        VehicleGarageEntry(
                                            vin = matchedVin,
                                            nickname = info?.shortTitle ?: VehicleModelPreset.resolve(detectedModelId, matchedVin).displayName,
                                            modelId = detectedModelId,
                                            paintHex = bridgeConfig.vehiclePaintHex,
                                            tpmsMinBar = bridgeConfig.tpmsMinBar
                                        ),
                                        makeActive = true
                                    )
                                }
                                uploader.refreshFromPrefs()
                            } ?: ""
                        }
                        bleEngine.connect(car, resolvedVin, autoEnroll = false)
                    },
                    onConfirmAndPairCar = { car ->
                        val resolvedVin = if (VinUtils.isValidVin(bridgeConfig.vin)) {
                            bridgeConfig.vin
                        } else {
                            bleEngine.findKnownVinForCar(car, bridgeConfig.vehicles.map { it.vin })?.also { matchedVin ->
                                bridgeConfig = if (bridgeConfig.vehicles.any { it.vin.equals(matchedVin, ignoreCase = true) }) {
                                    prefsRepository.selectActiveVehicle(matchedVin)
                                } else {
                                    val info = VinUtils.parseVinInfo(matchedVin)
                                    val detectedModelId = VehicleModelPreset.fromVin(matchedVin)?.id
                                        ?: bridgeConfig.vehicleModelId
                                    prefsRepository.upsertVehicle(
                                        VehicleGarageEntry(
                                            vin = matchedVin,
                                            nickname = info?.shortTitle ?: VehicleModelPreset.resolve(detectedModelId, matchedVin).displayName,
                                            modelId = detectedModelId,
                                            paintHex = bridgeConfig.vehiclePaintHex,
                                            tpmsMinBar = bridgeConfig.tpmsMinBar
                                        ),
                                        makeActive = true
                                    )
                                }
                                uploader.refreshFromPrefs()
                            } ?: ""
                        }
                        bleEngine.connect(car, resolvedVin, autoEnroll = true)
                    },
                    onDisconnect = { bleEngine.disconnect() },
                    onRefreshSession = { bleEngine.refreshSession() },
                    onEnrollKey = { bleEngine.sendAddKeyToWhitelist() },
                    isScanning = isScanning,
                    isConnecting = isConnecting,
                    isPairing = isPairing,
                    isVerifyingKey = isVerifyingKey,
                    autoConnectStatus = autoConnectStatus,
                    bleKeyStatus = bleKeyStatus,
                    rememberedBleAddress = rememberedBleAddress,
                    onReconnectBle = { bleEngine.reconnectActiveVehicle(bridgeConfig.vin) },
                    onForgetBle = {
                        val targetKey = bridgeConfig.effectiveBleKey
                        bleEngine.forgetBleVehicle(bridgeConfig.vin, regenerateKeypair = false)
                        uploader.setLiveBleTelemetryReady(false)
                        prefsRepository.setBleVehicleKey("")
                        prefsRepository.clearBleHandshake(bridgeConfig.vin)
                        if (targetKey.isNotBlank()) prefsRepository.clearBleHandshake(targetKey)
                        bridgeConfig = prefsRepository.markVinKeyEnrolledLocally(bridgeConfig.vin, false)
                    },
                    onResetBleCache = { regenerateKeypair ->
                        val targetKey = bridgeConfig.effectiveBleKey
                        bleEngine.forgetBleVehicle(bridgeConfig.vin, regenerateKeypair = regenerateKeypair)
                        uploader.setLiveBleTelemetryReady(false)
                        prefsRepository.setBleVehicleKey("")
                        prefsRepository.clearBleHandshake(bridgeConfig.vin)
                        if (targetKey.isNotBlank()) prefsRepository.clearBleHandshake(targetKey)
                        bridgeConfig = prefsRepository.markVinKeyEnrolledLocally(bridgeConfig.vin, false)
                    },
                    onLock = {
                        dispatchVehicleCommand("lock")
                    },
                    onUnlockWithBiometric = {
                        executeProtectedCommand {
                            dispatchVehicleCommand("unlock")
                        }
                    },
                    onTrunkWithBiometric = {
                        executeProtectedCommand {
                            dispatchVehicleCommand("trunk-open")
                        }
                    },
                    onFrunkWithBiometric = {
                        executeProtectedCommand {
                            dispatchVehicleCommand("frunk-open")
                        }
                    },
                    onRemoteStartWithBiometric = {
                        executeProtectedCommand {
                            dispatchVehicleCommand("drive")
                        }
                    },
                    onWakeVehicle = {
                        dispatchVehicleCommand("wake")
                    },
                    onExecuteBleCommand = { cmd, args ->
                        dispatchVehicleCommand(cmd, args)
                    },
                    onTogglePassivePhoneKey = { enabled ->
                        bridgeConfig = bridgeConfig.copy(passivePhoneKeyEnabled = enabled)
                        prefsRepository.setPassivePhoneKey(enabled)
                        bleEngine.setPassiveProximityEnabled(enabled)
                        syncBackgroundServiceState()
                    },
                    isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                    onToggleCarGatewayMode = { enabled ->
                        bridgeConfig = bridgeConfig.copy(isCarGatewayMode = enabled)
                        prefsRepository.setCarGatewayMode(enabled)
                        bleEngine.setCarGatewayMode(enabled)
                        uploader.publishBleLinkStatus(connected = bleEngine.connectionState.value == BleConnectionState.CONNECTED)
                        carGatewayManager.syncWithConfig()
                        if (enabled && !CarGatewayManager.hasLocationPermission(this)) {
                            runCatching {
                                gatewayLocationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        }
                        syncBackgroundServiceState()
                    },
                    onToggleAutoForwardNav = { enabled ->
                        bridgeConfig = bridgeConfig.copy(autoForwardNavEnabled = enabled)
                        prefsRepository.setAutoForwardNavEnabled(enabled)
                        SilentShareIntentParser.setNavForwardAliasEnabled(this, enabled)
                    },
                    onSelectTaxiForwardTarget = { target ->
                        bridgeConfig = bridgeConfig.copy(taxiNavForwardTarget = target.id)
                        prefsRepository.setTaxiNavForwardTarget(target.id)
                    },
                    onRequestIgnoreBatteryOptimizations = {
                        requestIgnoreBatteryOptimizations()
                    },
                    isMirroring = isMirroring,
                    mirrorWidth = mirrorWidth,
                    mirrorHeight = mirrorHeight,
                    mirrorFramesSent = mirrorFramesSent,
                    isMirrorAccessibilityEnabled = isMirrorAccessibilityEnabled || isAccessibilityRunning,
                    onToggleMirroring = { enabled ->
                        if (enabled) {
                            MirrorStateHolder.requestStartMirroring(this)
                        } else {
                            MirrorStateHolder.requestStopMirroring(this)
                        }
                    },
                    onOpenMirrorAccessibilitySettings = {
                        openAccessibilitySettings()
                    },
                    onOpenAppInfo = {
                        openAppSettings()
                    },
                    onSyncTelemetryNow = { wake -> syncTelemetryOnce(wake) },
                    onLinkByQrOrCode = { rawInput ->
                        val res = uploader.linkByQrOrSixDigitCode(rawInput)
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        syncBackgroundServiceState()
                        res
                    },
                    onLinkQrAndFetchVehicles = { rawInput ->
                        val res = uploader.linkAccountAndFetchVehicles(rawInput)
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        syncBackgroundServiceState()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                        res
                    },
                    onFetchCurrentAccountVehicles = {
                        uploader.fetchSavedVehiclesForCurrentAccount()
                    },
                    onSelectAccountVehicleAndConnect = { allVehicles, selected ->
                        val toGarageEntry: (AccountVehicleRecord) -> VehicleGarageEntry = { rec ->
                            val preset = VehicleModelPreset.resolve(rec.modelId, rec.vin)
                            val info = VinUtils.parseVinInfo(rec.vin)
                            VehicleGarageEntry(
                                vin = rec.vin,
                                nickname = rec.nickname.ifBlank { info?.modelName ?: preset.displayName },
                                modelId = preset.id,
                                paintHex = rec.paintHex.ifBlank { bridgeConfig.vehiclePaintHex },
                                tpmsMinBar = rec.tpmsMinBar
                            )
                        }
                        allVehicles
                            .filterNot { it.vin.equals(selected.vin, ignoreCase = true) }
                            .forEach { rec ->
                                prefsRepository.upsertVehicle(toGarageEntry(rec), makeActive = false)
                            }
                        bridgeConfig = prefsRepository.upsertVehicle(toGarageEntry(selected), makeActive = true)
                        bleEngine.setActiveVin(bridgeConfig.vin)
                        uploader.setLiveBleTelemetryReady(bleEngine.hasLiveBleTelemetry.value)
                        uploader.refreshFromPrefs()
                        uploader.syncActiveVehicleSettings()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)

                        val vinInfo = VinUtils.parseVinInfo(bridgeConfig.vin)
                        if (
                            !bridgeConfig.isCarGatewayMode &&
                            bridgeConfig.bleEnabled &&
                            hasPermissions &&
                            isBluetoothEnabled &&
                            vinInfo?.isBlePhoneKeySupported != false
                        ) {
                            bleEngine.startScan(bridgeConfig.vin, autoConnectMatched = true)
                        }
                    },
                    onToggleUploadTelemetry = { enabled ->
                        uploader.setUploadEnabled(enabled)
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        bleEngine.setBackgroundTelemetrySyncEnabled(enabled)
                        syncBackgroundServiceState()
                    },
                    onSendNow = {
                        uploader.sendNow(
                            fallbackPayload = bleEngine.bleTelemetry.value,
                            hasLiveTelemetry = bleEngine.hasLiveBleTelemetry.value
                        )
                    },
                    onSaveConfig = { updated ->
                        val cleanVin = SecurePrefsRepository.sanitizeVinKey(updated.vin)
                        val autoModelId = VehicleModelPreset.fromVin(cleanVin)?.id
                        val resolvedConfig = if (autoModelId != null) {
                            val updatedVehicles = updated.vehicles.map { entry ->
                                if (entry.vin.equals(cleanVin, ignoreCase = true)) {
                                    entry.copy(modelId = autoModelId)
                                } else {
                                    entry
                                }
                            }
                            updated.copy(
                                vin = cleanVin,
                                vehicleModelId = autoModelId,
                                vehicles = updatedVehicles
                            )
                        } else {
                            updated.copy(vin = cleanVin)
                        }
                        prefsRepository.saveBridgeConfig(resolvedConfig)
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        webShellUrl = bridgeConfig.serverBaseUrl
                        bleEngine.setActiveVin(bridgeConfig.vin)
                        bleEngine.setCarGatewayMode(bridgeConfig.isCarGatewayMode)
                        bleEngine.setPassiveProximityEnabled(bridgeConfig.passivePhoneKeyEnabled)
                        bleEngine.setBackgroundTelemetrySyncEnabled(bridgeConfig.uploadTelemetryEnabled)
                        uploader.setLiveBleTelemetryReady(bleEngine.hasLiveBleTelemetry.value)
                        uploader.refreshFromPrefs()
                        uploader.syncAccountAndSettings(currentLanguage)
                        uploader.syncActiveVehicleSettings()
                        carGatewayManager.syncWithConfig()
                        S3xyDriveWidgetProvider.requestUpdateAll(this)
                        syncBackgroundServiceState()
                    },
                    onClearWebCache = { clearWebShellCache() },
                    updateUiState = updateUiState,
                    onCheckForUpdates = { checkForUpdatesManually() },
                    onStartAppUpdate = { startOrInstallAppUpdate() },
                    onMinimizeAppUpdate = { minimizeAppUpdateDialog() },
                    onReopenAppUpdate = { reopenAppUpdateDialog() },
                    onDismissAppUpdate = { dismissAppUpdateDialog() },
                    onResetBleKey = {
                        val targetKey = bridgeConfig.effectiveBleKey
                        bleEngine.resetKeyAndClearSessions()
                        uploader.setLiveBleTelemetryReady(false)
                        prefsRepository.clearBleHandshake(bridgeConfig.vin)
                        if (targetKey.isNotBlank()) prefsRepository.clearBleHandshake(targetKey)
                        bridgeConfig = prefsRepository.markVinKeyEnrolledLocally(bridgeConfig.vin, false)
                        activeDestination = TeslaKeyDestination.CONNECTION
                    },
                    onResetAll = {
                        carGatewayManager.stop()
                        bleEngine.setCarGatewayMode(false)
                        bleEngine.resetKeyAndClearSessions()
                        uploader.setLiveBleTelemetryReady(false)
                        runCatching { stopService(Intent(this, TeslaBleForegroundService::class.java)) }
                        prefsRepository.clearAll()
                        clearWebShellCache()
                        bridgeConfig = prefsRepository.loadBridgeConfig()
                        webShellUrl = bridgeConfig.serverBaseUrl
                        uploader.refreshFromPrefs()
                        telemetryError = null
                        isAsleep = false
                        activeDestination = TeslaKeyDestination.CONNECTION
                    },
                    nfcKeyCardState = nfcKeyCardState,
                    onToggleNfcKeyCard = { enabled ->
                        nfcKeyCardStore.setCardEnabled(enabled)
                    },
                    onRegenerateNfcKey = {
                        nfcKeyCardStore.regenerateKey()
                    },
                    onOpenNfcSettings = {
                        openNfcSettings()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.teslakey.companion.update.AppUpdateReplacedReceiver.cancelUpdateCompleteNotification(this)
        refreshSystemFlags()
        nfcKeyCardStore.refreshSystemState()
        uploader.refreshFromPrefs()
        bleEngine.setCarGatewayMode(bridgeConfig.isCarGatewayMode)
        bleEngine.setPassiveProximityEnabled(bridgeConfig.passivePhoneKeyEnabled)
        bleEngine.setBackgroundTelemetrySyncEnabled(bridgeConfig.uploadTelemetryEnabled)
        carGatewayManager.syncWithConfig()
        syncBackgroundServiceState()
        val activeStep = onboardingQueue.getOrNull(onboardingIndex)
        if (!bridgeConfig.onboardingCompleted && activeStep != null && isStepSatisfied(activeStep)) {
            onboardingStepDenied = false
            advanceOnboardingStep()
        }
        if (!bridgeConfig.isCarGatewayMode &&
            bridgeConfig.bleEnabled &&
            hasPermissions &&
            isBluetoothEnabled &&
            bridgeConfig.effectiveBleKey.isNotBlank()
        ) {
            lifecycleScope.launch {
                bleEngine.pollSilentlyIfConnected()
                uploader.flushIfPending()
            }
        }
        // Resume APK installation automatically after user grants "Install unknown apps"
        val pendingApk = updateUiState.downloadedApkFile
            ?: updateUiState.availableUpdate?.let { appUpdater.getCachedApkForVersion(it.versionCode) }
        if (updateUiState.awaitingInstallPermission && pendingApk != null && appUpdater.canRequestPackageInstalls(this)) {
            triggerApkInstall(pendingApk)
        } else {
            // Throttled background update check when returning from background (every ~20 min)
            runAutoUpdateCheck(force = false)
        }
    }

    override fun onDestroy() {
        bleEngine.setOnBleKeyChangedListener(null)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent, isColdStart = false)
    }

    private fun refreshSystemFlags() {
        hasPermissions = BlePermissions.canScan(this)
        hasCameraPermission = BlePermissions.hasCamera(this)
        isBluetoothEnabled = bleEngine.isBluetoothEnabled()
        isLocationRequiredAndOff = BlePermissions.isLocationRequiredForBle() && !BlePermissions.isLocationOn(this)
        isIgnoringBatteryOptimizations = BlePermissions.isIgnoringBatteryOptimizations(this)
        isMirrorAccessibilityEnabled = MirrorStateHolder.isAccessibilityServiceEnabled(this)
    }

    private fun openAccessibilitySettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure {
            openAppSettings()
        }
    }

    private fun openNfcSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_NFC_SETTINGS))
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            }.onFailure {
                openAppSettings()
            }
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        val directIntent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:$packageName")
        )
        runCatching {
            batteryOptimizationLauncher.launch(directIntent)
        }.onFailure {
            runCatching {
                batteryOptimizationLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                openAppSettings()
            }
        }
    }

    private fun initializeOnboardingQueue() {
        if (bridgeConfig.onboardingCompleted) {
            onboardingQueue = emptyList()
            return
        }
        val missingSteps = mutableListOf<OnboardingPermissionStep>()
        if (!BlePermissions.canScan(this)) missingSteps += OnboardingPermissionStep.BLUETOOTH
        if (!BlePermissions.hasCamera(this)) missingSteps += OnboardingPermissionStep.CAMERA
        if (!BlePermissions.hasNotifications(this)) missingSteps += OnboardingPermissionStep.NOTIFICATIONS
        if (!BlePermissions.isIgnoringBatteryOptimizations(this)) missingSteps += OnboardingPermissionStep.BATTERY

        if (missingSteps.isEmpty()) {
            bridgeConfig = bridgeConfig.copy(onboardingCompleted = true)
            prefsRepository.setOnboardingCompleted(true)
            onboardingQueue = emptyList()
        } else {
            onboardingQueue = missingSteps
            onboardingIndex = 0
            onboardingStepDenied = false
        }
    }

    private fun isStepSatisfied(step: OnboardingPermissionStep): Boolean = when (step) {
        OnboardingPermissionStep.BLUETOOTH -> BlePermissions.canScan(this)
        OnboardingPermissionStep.CAMERA -> BlePermissions.hasCamera(this)
        OnboardingPermissionStep.NOTIFICATIONS -> BlePermissions.hasNotifications(this)
        OnboardingPermissionStep.BATTERY -> BlePermissions.isIgnoringBatteryOptimizations(this)
        OnboardingPermissionStep.ALL_SET -> true
    }

    private fun requestOnboardingStep(step: OnboardingPermissionStep) {
        onboardingStepDenied = false
        when (step) {
            OnboardingPermissionStep.BLUETOOTH -> runCatching {
                blePermissionLauncher.launch(BlePermissions.required.toTypedArray())
            }
            OnboardingPermissionStep.CAMERA -> runCatching {
                cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
            OnboardingPermissionStep.NOTIFICATIONS -> {
                val perm = BlePermissions.notifications
                if (perm != null) {
                    runCatching { notificationPermissionLauncher.launch(perm) }
                } else {
                    advanceOnboardingStep()
                }
            }
            OnboardingPermissionStep.BATTERY -> {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
                runCatching {
                    batteryOptimizationLauncher.launch(intent)
                }.onFailure {
                    openAppSettings()
                }
            }
            OnboardingPermissionStep.ALL_SET -> Unit
        }
    }

    private fun handleOnboardingStepOutcome(step: OnboardingPermissionStep, granted: Boolean) {
        val current = onboardingQueue.getOrNull(onboardingIndex) ?: return
        if (current != step) return
        if (granted || isStepSatisfied(step)) {
            onboardingStepDenied = false
            advanceOnboardingStep()
        } else {
            onboardingStepDenied = true
        }
    }

    private fun advanceOnboardingStep() {
        onboardingStepDenied = false
        onboardingIndex = (onboardingIndex + 1).coerceAtMost(onboardingQueue.size)
    }

    private fun clearWebShellOriginStorage(baseUrl: String) {
        runCatching {
            val parsed = Uri.parse(baseUrl)
            val scheme = parsed.scheme ?: "https"
            val host = parsed.host ?: return
            val portSuffix = if (parsed.port != -1) ":${parsed.port}" else ""
            WebStorage.getInstance().deleteOrigin("$scheme://$host$portSuffix/")
            CookieManager.getInstance().flush()
        }
    }

    private fun clearWebShellCache() {
        runCatching {
            val tempWebView = WebView(this)
            try {
                tempWebView.clearCache(true)
            } finally {
                tempWebView.destroy()
            }
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    private fun handleIncomingIntent(intent: Intent?, isColdStart: Boolean = false) {
        if (intent == null) return
        if (intent.action == "android.service.quicksettings.action.QS_TILE_PREFERENCES") {
            activeDestination = TeslaKeyDestination.SETTINGS
            return
        }
        if (intent.action == Intent.ACTION_VIEW) {
            val dataUri = intent.data ?: return
            if (dataUri.scheme == "s3xydrive" && dataUri.host == "tesla-callback") {
                val code = dataUri.getQueryParameter("code").orEmpty().trim()
                val state = dataUri.getQueryParameter("state").orEmpty().trim()
                val err = dataUri.getQueryParameter("error").orEmpty().trim()
                com.teslakey.companion.server.TeslaFleetOAuthHolder.emit(code, state, err)
                return
            }
            val urlString = dataUri.toString()
            val parsedPair = TeslaMediaServerClient.parsePairingInput(urlString)
            if (parsedPair is PairInputResult.PairKey) {
                if (!bridgeConfig.isLinked) {
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        android.app.AlertDialog.Builder(this)
                            .setTitle(getString(R.string.app_name))
                            .setMessage("Link account \"${parsedPair.userKey}\"?")
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                lifecycleScope.launch {
                                    uploader.linkByQrOrSixDigitCode(urlString)
                                    bridgeConfig = prefsRepository.loadBridgeConfig()
                                    activeDestination = TeslaKeyDestination.QR_PAIR
                                }
                            }
                            .setNegativeButton(android.R.string.cancel, null)
                            .show()
                    }
                } else {
                    activeDestination = TeslaKeyDestination.QR_PAIR
                }
                return
            }
            if (dataUri.scheme == "https" && dataUri.host == "teslamedia.onrender.com") {
                coldStartShareText = null
                webShellUrl = urlString
                activeDestination = TeslaKeyDestination.WEBSHELL
                return
            }
            if (dataUri.scheme == "teslamedia") {
                val hostPart = dataUri.host.orEmpty()
                val pathPart = dataUri.encodedPath.orEmpty()
                val queryPart = dataUri.encodedQuery?.let { "?$it" }.orEmpty()
                val normalizedPath = buildString {
                    if (hostPart.isNotEmpty()) append('/').append(hostPart)
                    append(pathPart)
                }.ifEmpty { "/" }
                coldStartShareText = null
                webShellUrl = "${TeslaMediaServerClient.SERVER_BASE}$normalizedPath$queryPart"
                activeDestination = TeslaKeyDestination.WEBSHELL
                return
            }
        }

        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/plain") == true) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: return

            val shareType = classifySmartShare(sharedText)
            if (bridgeConfig.isLinked && !bridgeConfig.userKey.startsWith("guest_", ignoreCase = true)) {
                lifecycleScope.launch {
                    val res = uploader.sendLinkToCar(sharedText, shareType.name.lowercase())
                    if (res is com.teslakey.companion.server.RtdbWriteResult.Success) {
                        val toastMsg = when (shareType) {
                            com.teslakey.companion.ui.screens.SmartShareType.MAP -> "📍 ნავიგაციის ლინკი გაიგზავნა მანქანაში!"
                            com.teslakey.companion.ui.screens.SmartShareType.MUSIC -> "🎵 YT Music გაიგზავნა მანქანაში!"
                            com.teslakey.companion.ui.screens.SmartShareType.VIDEO -> "🎬 YouTube ვიდეო გაიგზავნა მანქანაში!"
                            com.teslakey.companion.ui.screens.SmartShareType.OTHER -> "📤 ლინკი გაიგზავნა მანქანაში!"
                        }
                        Toast.makeText(this@MainActivity, toastMsg, Toast.LENGTH_LONG).show()
                        activeDestination = TeslaKeyDestination.OVERVIEW
                    } else {
                        Toast.makeText(this@MainActivity, "⚠️ ლინკის გაგზავნა ვერ მოხერხდა — სცადე ხელახლა", Toast.LENGTH_LONG).show()
                    }
                }
                return
            }

            smartShareToastMessage(shareType)?.let { msg ->
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }

            val eventId = nextShareEventId++
            val needsFreshWebView = isColdStart || activeDestination != TeslaKeyDestination.WEBSHELL
            if (needsFreshWebView) {
                coldStartShareText = sharedText
                webShellUrl = bridgeConfig.serverBaseUrl
            }
            pendingShareEvent = PendingShareEvent(id = eventId, text = sharedText)
            activeDestination = TeslaKeyDestination.WEBSHELL
        }
    }

    private fun executeProtectedCommand(onSuccess: () -> Unit) {
        if (!bridgeConfig.requireBiometricConfirmation) {
            onSuccess()
            return
        }
        requireBiometricVerification(onSuccess)
    }

    private fun requireBiometricVerification(onSuccess: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuth = BiometricManager.from(this).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            // Fail closed when biometric/device lock is required but unavailable or not enrolled
            Toast.makeText(
                this,
                getString(R.string.biometric_unlock_subtitle),
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.biometric_unlock_title))
            .setSubtitle(getString(R.string.biometric_unlock_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()
        runCatching { prompt.authenticate(promptInfo) }
    }

    private fun dispatchVehicleCommand(
        commandId: String,
        args: Map<String, String> = emptyMap()
    ) {
        val isLocalBleReady = bleEngine.bleEnabled.value &&
            bleEngine.connectionState.value == BleConnectionState.CONNECTED
        if (isLocalBleReady) {
            bleEngine.executeCommand(commandId, args)
            return
        }
        if (prefsRepository.hasTeslaApiToken()) {
            (application as TeslaMediaApplication).container.appScope.launch {
                val res = fleetClient.sendFleetCommand(commandId, args, bridgeConfig.vin)
                runOnUiThread {
                    res.fold(
                        onSuccess = {
                            Toast.makeText(this@MainActivity, "✅ ბრძანება გაიგზავნა (Tesla Fleet API)", Toast.LENGTH_SHORT).show()
                        },
                        onFailure = { err ->
                            val msg = err.message.orEmpty()
                            if (msg == "virtual_key_required") {
                                Toast.makeText(
                                    this@MainActivity,
                                    "🔑 დაამატე ვირტუალური გასაღები (პარამეტრები → Tesla API → ვირტუალური გასაღები)",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else if (!bridgeConfig.isCarGatewayMode &&
                                bridgeConfig.isLinked &&
                                SecurePrefsRepository.isAllowedLiveVin(bridgeConfig.vin)
                            ) {
                                uploader.sendOnlineCommand(commandId, args)
                            } else {
                                Toast.makeText(this@MainActivity, "⚠️ Fleet ბრძანება: $msg", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
            return
        }
        val canUseOnlineRemote = !bridgeConfig.isCarGatewayMode &&
            bridgeConfig.isLinked &&
            SecurePrefsRepository.isAllowedLiveVin(bridgeConfig.vin)
        if (canUseOnlineRemote) {
            uploader.sendOnlineCommand(commandId, args)
            return
        }
        bleEngine.executeCommand(commandId, args)
    }

    private fun syncTelemetryOnce(wake: Boolean) {
        (application as TeslaMediaApplication).container.appScope.launch {
            runOnUiThread {
                isSyncing = true
                telemetryError = null
            }
            try {
                val isLocalBleReady = bleEngine.bleEnabled.value &&
                    bleEngine.connectionState.value == BleConnectionState.CONNECTED
                val canUseFleet = !isLocalBleReady && prefsRepository.hasTeslaApiToken()
                val canUseOnlineRemote = !isLocalBleReady &&
                    !bridgeConfig.isCarGatewayMode &&
                    bridgeConfig.isLinked &&
                    SecurePrefsRepository.isAllowedLiveVin(bridgeConfig.vin)

                if (canUseFleet) {
                    if (wake) {
                        fleetClient.sendFleetCommand("wake", emptyMap(), bridgeConfig.vin)
                        delay(2500L)
                    }
                    when (val res = fleetClient.fetchLiveTelemetry()) {
                        is com.teslakey.companion.server.TeslaVaultTelemetryResult.Success -> {
                            runOnUiThread { isAsleep = false; telemetryError = null }
                        }
                        is com.teslakey.companion.server.TeslaVaultTelemetryResult.Error -> {
                            runOnUiThread {
                                if (res.code == "asleep") {
                                    isAsleep = true
                                } else {
                                    telemetryError = res.detail.ifBlank { res.code }
                                }
                            }
                        }
                    }
                    fleetClient.fetchFleetVehicles()
                    if (canUseOnlineRemote) {
                        uploader.refreshCloudVehicleStateNow()
                    }
                } else if (canUseOnlineRemote) {
                    uploader.requestOnlineTelemetryRefresh()
                    uploader.refreshCloudVehicleStateNow()
                } else if (bridgeConfig.effectiveBleKey.isNotBlank()) {
                    when (val outcome = bleEngine.refreshTelemetryNow(wake)) {
                        is CommandOutcome.Success -> {
                            runOnUiThread { isAsleep = false }
                            val payload = bleEngine.bleTelemetry.value
                            if (payload != null && bleEngine.hasLiveBleTelemetry.value) {
                                uploader.submitSnapshot(payload, immediate = true, fromLiveBle = true)
                            }
                        }
                        is CommandOutcome.Failure -> {
                            runOnUiThread {
                                if (outcome.kind == FailureKind.ASLEEP) {
                                    isAsleep = true
                                } else if (TeslaBleEngine.isTransientConnectionLoss(outcome.kind, outcome.message)) {
                                    telemetryError = null
                                } else {
                                    telemetryError = outcome.message
                                }
                            }
                        }
                        null -> Unit
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                runOnUiThread { telemetryError = e.message }
            } finally {
                runOnUiThread { isSyncing = false }
            }
        }
    }

    private var lastServiceGatewayMode: Boolean? = null

    private fun syncBackgroundServiceState() {
        val shouldRun = (hasPermissions || bridgeConfig.isCarGatewayMode || prefsRepository.hasTeslaApiToken()) &&
            TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = bridgeConfig.bleEnabled,
                passivePhoneKeyEnabled = bridgeConfig.passivePhoneKeyEnabled,
                uploadTelemetryEnabled = bridgeConfig.uploadTelemetryEnabled,
                isCarGatewayMode = bridgeConfig.isCarGatewayMode,
                hasTeslaFleetToken = prefsRepository.hasTeslaApiToken()
            )
        if (shouldRun) {
            val modeChanged = lastServiceGatewayMode != null && lastServiceGatewayMode != bridgeConfig.isCarGatewayMode
            lastServiceGatewayMode = bridgeConfig.isCarGatewayMode
            startConnectedDeviceServiceSafely(forcePromote = modeChanged)
        } else {
            lastServiceGatewayMode = null
            runCatching {
                stopService(Intent(this, TeslaBleForegroundService::class.java))
            }
        }
    }

    private fun startConnectedDeviceServiceSafely(forcePromote: Boolean = false) {
        // Avoid redundant restarts unless Car Gateway Mode changed and FGS type needs promotion
        if (TeslaBleForegroundService.isServiceRunning && !forcePromote) return
        runCatching {
            val serviceIntent = Intent(this, TeslaBleForegroundService::class.java)
            ContextCompat.startForegroundService(this, serviceIntent)
        }
    }

    private fun openAppSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            startActivity(intent)
        }
    }

    private fun handleGoogleSignInSuccess(user: GoogleAuthUser) {
        isSigningInGoogle = false
        googleAuthError = null
        val previousUserKey = bridgeConfig.userKey
        if (!user.idToken.isNullOrBlank()) {
            prefsRepository.saveFirebaseIdToken(user.idToken)
        }
        bridgeConfig = prefsRepository.saveGoogleAccount(user.email, user.displayName)
        uploader.onAccountSignedIn(previousUserKey, currentLanguage)
        syncBackgroundServiceState()
    }

    private fun openLocationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun runAutoUpdateCheck(force: Boolean, initialDelayMs: Long = 0L) {
        if (updateUiState.isDownloading ||
            updateUiState.showDialog ||
            updateUiState.manualCheckStatus == ManualUpdateCheckStatus.CHECKING
        ) {
            return
        }
        if (!force && !appUpdater.shouldRunAutoCheck()) {
            return
        }
        lifecycleScope.launch {
            if (initialDelayMs > 0L) {
                delay(initialDelayMs)
            }
            if (updateUiState.isDownloading || updateUiState.showDialog) {
                return@launch
            }
            when (val result = appUpdater.checkForUpdateDetailed()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    appUpdater.markAutoCheckCompleted()
                    val cachedApk = appUpdater.getCachedApkForVersion(result.info.versionCode)
                    val alreadyPromptedSameVersion = !force &&
                        updateUiState.availableUpdate?.versionCode == result.info.versionCode
                    updateUiState = updateUiState.copy(
                        availableUpdate = result.info,
                        showDialog = if (alreadyPromptedSameVersion) updateUiState.showDialog else true,
                        isMinimized = if (alreadyPromptedSameVersion) updateUiState.isMinimized else false,
                        downloadedApkFile = cachedApk ?: updateUiState.downloadedApkFile?.takeIf {
                            updateUiState.availableUpdate?.versionCode == result.info.versionCode &&
                                it.exists() && it.length() > 0L
                        },
                        downloadProgress = if (cachedApk != null) 100 else updateUiState.downloadProgress,
                        manualCheckStatus = ManualUpdateCheckStatus.UPDATE_AVAILABLE,
                        manualCheckError = null
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    appUpdater.markAutoCheckCompleted()
                    appUpdater.cleanupInstalledApkIfNeeded()
                }
                is UpdateCheckResult.Error -> Unit
            }
        }
    }

    private fun checkForUpdatesManually() {
        if (updateUiState.manualCheckStatus == ManualUpdateCheckStatus.CHECKING) {
            return
        }
        if (updateUiState.isDownloading) {
            reopenAppUpdateDialog()
            return
        }
        updateUiState = updateUiState.copy(
            manualCheckStatus = ManualUpdateCheckStatus.CHECKING,
            manualCheckError = null
        )
        lifecycleScope.launch {
            when (val result = appUpdater.checkForUpdateDetailed()) {
                is UpdateCheckResult.UpdateAvailable -> {
                    appUpdater.markAutoCheckCompleted()
                    val cachedApk = appUpdater.getCachedApkForVersion(result.info.versionCode)
                    val isDifferentVersion = updateUiState.availableUpdate?.versionCode != result.info.versionCode
                    val resolvedApk = cachedApk
                        ?: if (isDifferentVersion) null else updateUiState.downloadedApkFile?.takeIf {
                            it.exists() && it.length() > 0L
                        }
                    updateUiState = updateUiState.copy(
                        availableUpdate = result.info,
                        showDialog = true,
                        isMinimized = false,
                        downloadError = null,
                        downloadedApkFile = resolvedApk,
                        downloadProgress = if (resolvedApk != null) 100 else 0,
                        awaitingInstallPermission = if (isDifferentVersion) false else updateUiState.awaitingInstallPermission,
                        manualCheckStatus = ManualUpdateCheckStatus.UPDATE_AVAILABLE,
                        manualCheckError = null
                    )
                }
                is UpdateCheckResult.UpToDate -> {
                    appUpdater.markAutoCheckCompleted()
                    appUpdater.cleanupInstalledApkIfNeeded()
                    updateUiState = updateUiState.copy(
                        manualCheckStatus = ManualUpdateCheckStatus.UP_TO_DATE,
                        manualCheckError = null
                    )
                }
                is UpdateCheckResult.Error -> {
                    val reason = result.message.trim()
                    val errorText = if (reason.isNotEmpty()) {
                        getString(R.string.update_check_failed_with_reason, reason)
                    } else {
                        getString(R.string.update_check_failed)
                    }
                    updateUiState = updateUiState.copy(
                        manualCheckStatus = ManualUpdateCheckStatus.ERROR,
                        manualCheckError = errorText
                    )
                }
            }
        }
    }

    private fun startOrInstallAppUpdate() {
        val info = updateUiState.availableUpdate ?: return
        if (updateUiState.isDownloading) return

        val existingApk = updateUiState.downloadedApkFile?.takeIf { it.exists() && it.length() > 0L }
            ?: appUpdater.getCachedApkForVersion(info.versionCode)
        if (existingApk != null) {
            updateUiState = updateUiState.copy(
                downloadedApkFile = existingApk,
                downloadProgress = 100,
                downloadError = null
            )
            triggerApkInstall(existingApk)
            return
        }

        updateUiState = updateUiState.copy(
            isDownloading = true,
            downloadProgress = 0,
            downloadError = null,
            awaitingInstallPermission = false
        )
        updateDownloadJob?.cancel()
        val appScope = (application as TeslaMediaApplication).container.appScope
        updateDownloadJob = appScope.launch {
            val downloadResult = appUpdater.downloadApk(
                downloadUrl = info.downloadUrl,
                targetVersionCode = info.versionCode,
                targetVersionName = info.versionName
            ) { progress ->
                runOnUiThread {
                    updateUiState = updateUiState.copy(downloadProgress = progress)
                }
            }
            downloadResult.fold(
                onSuccess = { apkFile ->
                    runOnUiThread {
                        val wasMinimized = updateUiState.isMinimized
                        updateUiState = updateUiState.copy(
                            isDownloading = false,
                            downloadProgress = 100,
                            downloadedApkFile = apkFile,
                            downloadError = null
                        )
                        if (wasMinimized) {
                            val vClean = info.versionName.removePrefix("v").removePrefix("V")
                            Toast.makeText(
                                this@MainActivity,
                                "✓ განახლება v$vClean გადმოწერილია — დააჭირეთ ინსტალაციისთვის",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            triggerApkInstall(apkFile)
                        }
                    }
                },
                onFailure = { err ->
                    runOnUiThread {
                        val detail = err.message?.trim().orEmpty()
                        val msg = if (detail.isNotEmpty()) {
                            "${getString(R.string.update_download_failed)} ($detail)"
                        } else {
                            getString(R.string.update_download_failed)
                        }
                        updateUiState = updateUiState.copy(
                            isDownloading = false,
                            isMinimized = false,
                            showDialog = true,
                            downloadProgress = 0,
                            downloadError = msg
                        )
                    }
                }
            )
        }
    }

    private fun triggerApkInstall(apkFile: File) {
        lifecycleScope.launch {
            when (val result = appUpdater.installApk(this@MainActivity, apkFile)) {
                InstallLaunchResult.InstallerLaunched -> {
                    updateUiState = updateUiState.copy(
                        awaitingInstallPermission = false,
                        downloadError = null,
                        showDialog = false,
                        isMinimized = false
                    )
                }
                InstallLaunchResult.PermissionRequired -> {
                    updateUiState = updateUiState.copy(
                        awaitingInstallPermission = true,
                        downloadError = null,
                        showDialog = true,
                        isMinimized = false
                    )
                }
                is InstallLaunchResult.Failed -> {
                    appUpdater.clearCachedApkMeta(deleteFile = true)
                    updateUiState = updateUiState.copy(
                        showDialog = true,
                        isMinimized = false,
                        awaitingInstallPermission = false,
                        downloadedApkFile = null,
                        downloadError = result.message
                    )
                }
            }
        }
    }

    private fun minimizeAppUpdateDialog() {
        updateUiState = updateUiState.copy(
            showDialog = false,
            isMinimized = true
        )
    }

    private fun reopenAppUpdateDialog() {
        updateUiState = updateUiState.copy(
            showDialog = true,
            isMinimized = false
        )
    }

    private fun dismissAppUpdateDialog() {
        if (updateUiState.isDownloading) {
            minimizeAppUpdateDialog()
            return
        }
        // Keep downloadedApkFile persisted so tapping "მოგვიანებით" never forces a re-download
        updateUiState = updateUiState.copy(
            showDialog = false,
            isMinimized = false,
            downloadError = null
        )
    }
}
