package com.teslakey.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.BleKeyStatusInfo
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.data.TaxiNavForwardTarget
import com.teslakey.companion.data.VehicleGarageEntry
import com.teslakey.companion.nfc.NfcKeyCardUiState
import com.teslakey.companion.server.AccountVehicleRecord
import com.teslakey.companion.server.ActiveBleLinkRecord
import com.teslakey.companion.server.PairLinkResult
import com.teslakey.companion.server.QrAccountVehiclesResult
import com.teslakey.companion.server.RtdbWriteResult
import com.teslakey.companion.server.TeslaFleetTelemetryCache
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.server.TeslaMediaUploadState
import com.teslakey.companion.server.VehicleLocationRecord
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.AppUpdateDialog
import com.teslakey.companion.ui.components.AppUpdateFloatingBanner
import com.teslakey.companion.ui.components.FeatureHighlightStore
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.components.S3xyDriveWordmark
import com.teslakey.companion.ui.components.TeslaBlueDot
import com.teslakey.companion.ui.components.TeslaMediaLogo
import com.teslakey.companion.ui.components.TeslaMediaSplashOverlay
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.components.VinScannerDialog
import com.teslakey.companion.ui.components.rememberFeatureUnseen
import com.teslakey.companion.update.AppUpdateUiState
import com.teslakey.companion.ui.screens.ChargingScreen
import com.teslakey.companion.ui.screens.ClimateScreen
import com.teslakey.companion.ui.screens.ConnectionScreen
import com.teslakey.companion.ui.screens.DiagnosticsScreen
import com.teslakey.companion.ui.screens.LocationChargersScreen
import com.teslakey.companion.ui.screens.OnboardingPermissionStep
import com.teslakey.companion.ui.screens.PendingShareEvent
import com.teslakey.companion.ui.screens.PermissionsOnboardingScreen
import com.teslakey.companion.ui.screens.QrPairingScreen
import com.teslakey.companion.ui.screens.SettingsScreen
import com.teslakey.companion.ui.screens.TaxiCheckerboardIcon
import com.teslakey.companion.ui.screens.TaxiDriverScreen
import com.teslakey.companion.ui.screens.TaxiYellow
import com.teslakey.companion.ui.screens.TelemetryScreen
import com.teslakey.companion.ui.screens.VehicleOverviewScreen
import com.teslakey.companion.ui.screens.WebShellScreen
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.Stage
import io.github.teslablecontrol.core.VehicleSnapshot
import io.github.teslablecontrol.protocol.transport.TeslaBle
import kotlinx.coroutines.launch
import java.util.Locale

enum class TeslaKeyDestination {
    OVERVIEW,
    CLIMATE,
    CHARGING,
    LOCATION_CHARGERS,
    TELEMETRY,
    DIAGNOSTICS,
    TAXI_MODE,
    QR_PAIR,
    WEBSHELL,
    CONNECTION,
    OBD2,
    SETTINGS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeslaKeyApp(
    showSplash: Boolean,
    onboardingStep: OnboardingPermissionStep?,
    onboardingStepNumber: Int,
    onboardingTotalSteps: Int,
    onboardingDenied: Boolean,
    onOnboardingAllowStep: (OnboardingPermissionStep) -> Unit,
    onOnboardingSkipStep: (OnboardingPermissionStep) -> Unit,
    onOnboardingFinish: () -> Unit,
    activeDestination: TeslaKeyDestination,
    onSelectDestination: (TeslaKeyDestination) -> Unit,
    webShellUrl: String,
    coldStartShareText: String? = null,
    pendingShareEvent: PendingShareEvent? = null,
    onConsumePendingShare: (Long) -> Unit = {},
    config: BridgeConfig,
    uploadState: TeslaMediaUploadState,
    hasRequiredPermissions: Boolean,
    hasCameraPermission: Boolean,
    isBluetoothEnabled: Boolean,
    bleEnabled: Boolean = true,
    onToggleBleEnabled: (Boolean) -> Unit = {},
    isLocationRequiredAndOff: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    nearbyBleCount: Int = 0,
    nearbyBleDevices: List<DiscoveredTesla> = emptyList(),
    enrollmentState: EnrollmentState,
    closureState: VehicleClosureState,
    activityStage: Stage?,
    vehicleSnapshot: VehicleSnapshot,
    bleTelemetry: VehicleTelemetryPayload?,
    lastUpdatedEpochMs: Long?,
    confirmationState: CommandConfirmationState?,
    headlightsLit: Boolean,
    ventAutoCloseDeadlineMs: Long? = null,
    onSetVentAutoCloseMinutes: (Int) -> Unit = {},
    onVentWithTimer: (Int) -> Unit = {},
    onCancelVentTimer: () -> Unit = {},
    remoteStartActive: Boolean = false,
    lastBleError: String?,
    currentRssi: Int?,
    proximityStatus: String?,
    activeBleLink: ActiveBleLinkRecord? = null,
    isOnlineRemoteMode: Boolean = false,
    onlineCommandStatus: String? = null,
    vehicleLocation: VehicleLocationRecord? = null,
    isRefreshingLocation: Boolean = false,
    onRefreshLocation: () -> Unit = {},
    sessionReady: Boolean,
    publicKeyPem: String?,
    currentLanguage: String,
    onChangeLanguage: (String) -> Unit,
    isVehicleAsleep: Boolean,
    isSyncingTelemetry: Boolean,
    telemetryError: String?,
    onVinChange: (String) -> Unit,
    onSelectVehicle: (String) -> Unit,
    onAddVehicle: (VehicleGarageEntry) -> Unit,
    onDeleteVehicle: (String) -> Unit = {},
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onUpdateTpmsMinBar: (Double) -> Unit,
    onChangePersonalTheme: (String) -> Unit,
    isSigningInGoogle: Boolean = false,
    googleAuthError: String? = null,
    onSignInWithGoogle: () -> Unit,
    onSignOutAccount: () -> Unit,
    onRefreshTrustedDevices: suspend () -> Unit,
    onDisconnectTrustedDevice: suspend (String) -> RtdbWriteResult,
    onAdminWriteGlobalTheme: suspend (String) -> RtdbWriteResult,
    onUpdateQuickControlsOrder: (List<String>) -> Unit = {},
    onRequestPermissions: () -> Unit,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectCar: (DiscoveredTesla) -> Unit,
    onConfirmAndPairCar: (DiscoveredTesla) -> Unit,
    onDisconnect: () -> Unit,
    onRefreshSession: () -> Unit,
    onEnrollKey: () -> Unit,
    isScanning: Boolean = false,
    isConnecting: Boolean = false,
    isPairing: Boolean = false,
    isVerifyingKey: Boolean = false,
    autoConnectStatus: String? = null,
    bleKeyStatus: BleKeyStatusInfo = BleKeyStatusInfo(),
    rememberedBleAddress: String? = null,
    onReconnectBle: () -> Unit = {},
    onForgetBle: () -> Unit = {},
    onResetBleCache: (regenerateKeypair: Boolean) -> Unit = { _ -> onForgetBle() },
    onLock: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onTrunkWithBiometric: () -> Unit,
    onFrunkWithBiometric: () -> Unit,
    onRemoteStartWithBiometric: () -> Unit = {},
    onWakeVehicle: () -> Unit,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit,
    onTogglePassivePhoneKey: (Boolean) -> Unit,
    isIgnoringBatteryOptimizations: Boolean = false,
    onToggleCarGatewayMode: (Boolean) -> Unit = {},
    onToggleAutoForwardNav: (Boolean) -> Unit = {},
    onSelectTaxiForwardTarget: (TaxiNavForwardTarget) -> Unit = {},
    onRequestIgnoreBatteryOptimizations: () -> Unit = {},
    isMirroring: Boolean = false,
    mirrorWidth: Int = 0,
    mirrorHeight: Int = 0,
    mirrorFramesSent: Long = 0L,
    isMirrorAccessibilityEnabled: Boolean = false,
    onToggleMirroring: (Boolean) -> Unit = {},
    onOpenMirrorAccessibilitySettings: () -> Unit = {},
    onOpenAppInfo: () -> Unit = {},
    onSyncTelemetryNow: (Boolean) -> Unit,
    onLinkByQrOrCode: suspend (String) -> PairLinkResult,
    onLinkQrAndFetchVehicles: suspend (String) -> QrAccountVehiclesResult = {
        QrAccountVehiclesResult.Error("Unavailable")
    },
    onFetchCurrentAccountVehicles: suspend () -> QrAccountVehiclesResult = {
        QrAccountVehiclesResult.Error("Unavailable")
    },
    onSelectAccountVehicleAndConnect: (List<AccountVehicleRecord>, AccountVehicleRecord) -> Unit = { _, _ -> },
    onToggleUploadTelemetry: (Boolean) -> Unit,
    onSendNow: () -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onClearWebCache: () -> Unit,
    updateUiState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForUpdates: () -> Unit = {},
    onStartAppUpdate: () -> Unit = {},
    onMinimizeAppUpdate: () -> Unit = {},
    onReopenAppUpdate: () -> Unit = {},
    onDismissAppUpdate: () -> Unit = {},
    onResetBleKey: () -> Unit,
    onResetAll: () -> Unit,
    hasLocalBleKey: Boolean = true,
    nfcKeyCardState: NfcKeyCardUiState = NfcKeyCardUiState(),
    onToggleNfcKeyCard: (Boolean) -> Unit = {},
    onRegenerateNfcKey: () -> Unit = {},
    onOpenNfcSettings: () -> Unit = {}
) {
    val isVehicleConfirmed = sessionReady || config.isKeyEnrolledForVin(config.vin, hasLocalKeyPair = hasLocalBleKey)
    val effectiveAsleep = vehicleSnapshot.isAsleep ?: isVehicleAsleep
    val modelPreset = VehicleModelPreset.resolve(config.vehicleModelId, config.vin)

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    var showGarageDialog by remember { mutableStateOf(false) }
    var showQuickVinDialog by remember { mutableStateOf(false) }

    var wasConfirmed by rememberSaveable { mutableStateOf(isVehicleConfirmed) }
    LaunchedEffect(isVehicleConfirmed) {
        if (isVehicleConfirmed && !wasConfirmed) {
            onSelectDestination(TeslaKeyDestination.OVERVIEW)
        } else if (
            !isVehicleConfirmed &&
            activeDestination != TeslaKeyDestination.SETTINGS &&
            activeDestination != TeslaKeyDestination.WEBSHELL &&
            activeDestination != TeslaKeyDestination.QR_PAIR &&
            activeDestination != TeslaKeyDestination.DIAGNOSTICS &&
            activeDestination != TeslaKeyDestination.TAXI_MODE
        ) {
            onSelectDestination(TeslaKeyDestination.CONNECTION)
        }
        wasConfirmed = isVehicleConfirmed
    }

    val effectiveDestination = when {
        isVehicleConfirmed -> activeDestination
        activeDestination == TeslaKeyDestination.SETTINGS ||
            activeDestination == TeslaKeyDestination.WEBSHELL ||
            activeDestination == TeslaKeyDestination.QR_PAIR ||
            activeDestination == TeslaKeyDestination.DIAGNOSTICS ||
            activeDestination == TeslaKeyDestination.TAXI_MODE -> activeDestination
        else -> TeslaKeyDestination.CONNECTION
    }

    val navigateFromDrawer: (TeslaKeyDestination) -> Unit = { dest ->
        onSelectDestination(dest)
        drawerScope.launch { drawerState.close() }
    }

    val fleetVehicles by TeslaFleetTelemetryCache.vehicles.collectAsState()
    val mergedGarageVehicles = remember(config.vehicles, fleetVehicles) {
        val existingVins = config.vehicles.map { it.vin.uppercase() }.toSet()
        val extraFromFleet = fleetVehicles
            .filter { it.vin.isNotBlank() && it.vin.uppercase() !in existingVins }
            .map { car ->
                VehicleGarageEntry(
                    vin = car.vin.uppercase(),
                    nickname = car.displayName,
                    modelId = VehicleModelPreset.resolve("", car.vin).id
                )
            }
        config.vehicles + extraFromFleet
    }
    val selectOrAddFleetVehicle: (String, String) -> Unit = { targetVin, displayName ->
        val norm = targetVin.trim().uppercase()
        val alreadySaved = config.vehicles.any { it.vin.equals(norm, ignoreCase = true) }
        if (alreadySaved) {
            onSelectVehicle(norm)
        } else {
            onAddVehicle(
                VehicleGarageEntry(
                    vin = norm,
                    nickname = displayName,
                    modelId = VehicleModelPreset.resolve("", norm).id
                )
            )
        }
    }

    if (showGarageDialog) {
        val savedGarageVins = remember(config.vehicles) {
            config.vehicles.map { it.vin.uppercase() }.toSet()
        }
        MultiVehicleGarageDialog(
            vehicles = mergedGarageVehicles,
            savedVins = savedGarageVins,
            activeVin = config.vin,
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = onRequestCameraPermission,
            onOpenAppSettings = onOpenAppSettings,
            onSelectVin = { selectedVin ->
                val fleetName = fleetVehicles.firstOrNull { it.vin.equals(selectedVin, ignoreCase = true) }?.displayName.orEmpty()
                selectOrAddFleetVehicle(selectedVin, fleetName)
                showGarageDialog = false
            },
            onAddVehicle = { entry ->
                onAddVehicle(entry)
                showGarageDialog = false
            },
            onDeleteVehicle = { targetVin ->
                onDeleteVehicle(targetVin)
            },
            onDismiss = { showGarageDialog = false }
        )
    }

    if (showQuickVinDialog) {
        QuickVinDialog(
            initialVin = config.vin,
            connectedBleLocalName = config.bleVehicleKey.takeIf { TeslaBle.isVehicleLocalName(it) },
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = onRequestCameraPermission,
            onOpenAppSettings = onOpenAppSettings,
            onSaveVin = { enteredVin ->
                onVinChange(enteredVin)
                showQuickVinDialog = false
            },
            onDismiss = { showQuickVinDialog = false }
        )
    }

    if (updateUiState.showDialog && updateUiState.availableUpdate != null) {
        AppUpdateDialog(
            state = updateUiState,
            onStartUpdate = onStartAppUpdate,
            onMinimize = onMinimizeAppUpdate,
            onDismiss = onDismissAppUpdate
        )
    }

    val bleStatusShort = when (connectionState) {
        BleConnectionState.CONNECTED -> stringResource(R.string.ble_connected_short)
        BleConnectionState.CONNECTING, BleConnectionState.SCANNING -> stringResource(R.string.ble_connecting_short)
        BleConnectionState.DISCONNECTED -> stringResource(R.string.ble_disconnected_short)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (onboardingStep != null) {
            PermissionsOnboardingScreen(
                step = onboardingStep,
                stepNumber = onboardingStepNumber,
                totalSteps = onboardingTotalSteps,
                wasDenied = onboardingDenied,
                onAllowStep = onOnboardingAllowStep,
                onSkipStep = onOnboardingSkipStep,
                onOpenAppSettings = onOpenAppSettings,
                onFinishAllSet = onOnboardingFinish
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = effectiveDestination != TeslaKeyDestination.WEBSHELL,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = SurfaceCard,
                        drawerContentColor = TextPrimary,
                        modifier = Modifier.width(304.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Drawer Header with S3XY Drive Logo + Active Vehicle + Permanent RTDB Namespace
                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            TeslaMediaLogo(size = 34.dp, drawOuterBackground = true)
                                            Column(modifier = Modifier.weight(1f)) {
                                                S3xyDriveWordmark(fontSize = 17.sp)
                                                Text(
                                                    text = if (config.vin.isNotBlank()) {
                                                        "${modelPreset.displayName} · ${config.vin.takeLast(6)}"
                                                    } else {
                                                        modelPreset.displayName
                                                    },
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    color = TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (connectionState == BleConnectionState.CONNECTED) {
                                            IconButton(onClick = onDisconnect, modifier = Modifier.size(34.dp)) {
                                                Icon(
                                                    imageVector = Icons.Rounded.LinkOff,
                                                    contentDescription = stringResource(R.string.disconnect_device),
                                                    tint = TextSecondary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        val bleColor = when (connectionState) {
                                            BleConnectionState.CONNECTED -> if (sessionReady) EmeraldNominal else AmberWarning
                                            BleConnectionState.CONNECTING, BleConnectionState.SCANNING -> AmberWarning
                                            BleConnectionState.DISCONNECTED -> TextSecondary
                                        }
                                        Surface(
                                            shape = CircleShape,
                                            color = bleColor,
                                            modifier = Modifier.size(8.dp)
                                        ) {}
                                        Text(
                                            text = if (currentRssi != null) "$bleStatusShort · $currentRssi dBm" else bleStatusShort,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = bleColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // Permanent RTDB Namespace Badge
                                    Text(
                                        text = "/teslamedia/${config.userKey}",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = S3xyCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            if (isVehicleConfirmed) {
                                DrawerSectionHeader(stringResource(R.string.drawer_section_vehicle))

                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.OVERVIEW,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.OVERVIEW) },
                                    icon = { Icon(Icons.Rounded.DirectionsCar, contentDescription = null) },
                                    label = { Text(stringResource(R.string.nav_key), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = drawerItemColors()
                                )

                                val cabinBadge = vehicleSnapshot.insideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.CLIMATE,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.CLIMATE) },
                                    icon = { Icon(Icons.Rounded.AcUnit, contentDescription = null) },
                                    label = { Text(stringResource(R.string.nav_climate), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    badge = cabinBadge?.let { { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = TextSecondary) } },
                                    colors = drawerItemColors()
                                )

                                val chargeBadge = (vehicleSnapshot.batteryLevel ?: bleTelemetry?.battery)?.let { "$it%" }
                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.CHARGING,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.CHARGING) },
                                    icon = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
                                    label = { Text(stringResource(R.string.nav_charging), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    badge = chargeBadge?.let { { Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = EmeraldNominal) } },
                                    colors = drawerItemColors()
                                )

                                val showTelemetryDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_TELEMETRY_DECK)
                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.TELEMETRY,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.TELEMETRY) },
                                    icon = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                                    label = { Text(stringResource(R.string.nav_telemetry), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    badge = if (showTelemetryDot) { { TeslaBlueDot(visible = true, size = 7.dp) } } else null,
                                    colors = drawerItemColors()
                                )

                                HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(vertical = 6.dp))
                                DrawerSectionHeader(stringResource(R.string.drawer_section_map))
                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.LOCATION_CHARGERS,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.LOCATION_CHARGERS) },
                                    icon = { Icon(Icons.Rounded.LocationOn, contentDescription = null) },
                                    label = { Text(stringResource(R.string.georgia_chargers_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = drawerItemColors()
                                )

                                HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(vertical = 6.dp))
                            }

                            val obd2State by com.teslakey.companion.obd2.Obd2ScannerManager.state.collectAsState()
                            val showConnectDot = rememberFeatureUnseen(
                                FeatureHighlightStore.FEATURE_CONNECT_HUB,
                                FeatureHighlightStore.FEATURE_OBD2
                            )
                            DrawerSectionHeader("კავშირი")
                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.CONNECTION || effectiveDestination == TeslaKeyDestination.QR_PAIR,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.CONNECTION) },
                                icon = {
                                    val drawerBtTint = when {
                                        isBluetoothEnabled && connectionState == BleConnectionState.CONNECTED && sessionReady -> EmeraldNominal
                                        isBluetoothEnabled && (connectionState == BleConnectionState.CONNECTING || connectionState == BleConnectionState.SCANNING || connectionState == BleConnectionState.CONNECTED) -> AmberWarning
                                        else -> S3xyCyan
                                    }
                                    Icon(
                                        imageVector = when {
                                            !isBluetoothEnabled -> Icons.Rounded.BluetoothDisabled
                                            connectionState == BleConnectionState.CONNECTED -> Icons.Rounded.BluetoothConnected
                                            else -> Icons.Rounded.Bluetooth
                                        },
                                        contentDescription = null,
                                        tint = drawerBtTint
                                    )
                                },
                                label = { Text("Connect", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                badge = if (showConnectDot) { { TeslaBlueDot(visible = true, size = 7.dp) } } else null,
                                colors = drawerItemColors()
                            )

                            if (obd2State.isConnected || obd2State.savedAdapterAddress.isNotBlank()) {
                                val hasAnomaly = obd2State.activeAnomalies.isNotEmpty()
                                val badgeText = when {
                                    hasAnomaly -> "⚠️ ${obd2State.activeAnomalies.size}"
                                    obd2State.standbyForCarSleep -> "😴"
                                    obd2State.isConnected -> obd2State.liveData.realSohPct?.let { "${it.toInt()}%" } ?: "●"
                                    else -> "AUTO"
                                }
                                val badgeTint = when {
                                    hasAnomaly -> TeslaCrimson
                                    obd2State.isConnected -> EmeraldNominal
                                    else -> S3xyCyan
                                }
                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.OBD2,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.OBD2) },
                                    icon = { Icon(Icons.Rounded.Speed, contentDescription = null, tint = badgeTint) },
                                    label = { Text("OBD2 სკანერი", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    badge = { Text(badgeText, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = badgeTint) },
                                    colors = drawerItemColors()
                                )
                            }

                            val activeDiagAlertCount =
                                (bleTelemetry?.vehicleAlerts?.size ?: 0) +
                                    obd2State.liveData.dtcCodes.size +
                                    obd2State.activeAnomalies.size
                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.DIAGNOSTICS,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.DIAGNOSTICS) },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.DocumentScanner,
                                        contentDescription = null,
                                        tint = if (activeDiagAlertCount > 0) TeslaCrimson else S3xyCyan
                                    )
                                },
                                label = {
                                    Text(
                                        text = "დიაგნოსტიკა",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                badge = {
                                    if (activeDiagAlertCount > 0) {
                                        Text(
                                            text = "⚠ $activeDiagAlertCount",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = TeslaCrimson
                                        )
                                    } else {
                                        Text(
                                            text = "AI",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = S3xyCyan
                                        )
                                    }
                                },
                                colors = drawerItemColors()
                            )

                            val taxiTarget = TaxiNavForwardTarget.fromId(config.taxiNavForwardTarget)
                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.TAXI_MODE,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.TAXI_MODE) },
                                icon = { TaxiCheckerboardIcon(modifier = Modifier.size(22.dp)) },
                                label = {
                                    Text(
                                        text = "ტაქსისტებისთვის",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                badge = {
                                    Text(
                                        text = taxiTarget.shortLabelKa,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = if (config.autoForwardNavEnabled) TaxiYellow else TextSecondary
                                    )
                                },
                                colors = drawerItemColors()
                            )

                            HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(vertical = 6.dp))
                            DrawerSectionHeader(stringResource(R.string.drawer_section_system))

                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.SETTINGS,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.SETTINGS) },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                label = { Text(stringResource(R.string.nav_settings), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = drawerItemColors()
                            )
                        }
                    }
                }
            ) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        Column {
                            TopAppBar(
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.background,
                                    titleContentColor = TextPrimary,
                                    navigationIconContentColor = TextPrimary,
                                    actionIconContentColor = TextPrimary
                                ),
                                navigationIcon = {
                                    val showDrawerDot = rememberFeatureUnseen(
                                        FeatureHighlightStore.FEATURE_TELEMETRY_DECK,
                                        FeatureHighlightStore.FEATURE_CONNECT_HUB,
                                        FeatureHighlightStore.FEATURE_OBD2
                                    )
                                    Box(modifier = Modifier.padding(start = 10.dp, end = 4.dp)) {
                                        Surface(
                                            color = SurfaceCard,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, HairlineBorder),
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { drawerScope.launch { drawerState.open() } }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Menu,
                                                    contentDescription = null,
                                                    tint = TextPrimary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        TeslaBlueDot(
                                            visible = showDrawerDot,
                                            size = 6.dp,
                                            modifier = Modifier.align(Alignment.TopEnd)
                                        )
                                    }
                                },
                                title = {
                                    val showSwitchDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_FLEET_SWITCH)
                                    val headerTitle = when (effectiveDestination) {
                                        TeslaKeyDestination.OVERVIEW -> stringResource(R.string.app_name)
                                        TeslaKeyDestination.CLIMATE -> stringResource(R.string.nav_climate)
                                        TeslaKeyDestination.CHARGING -> stringResource(R.string.nav_charging)
                                        TeslaKeyDestination.LOCATION_CHARGERS -> stringResource(R.string.nav_location_chargers)
                                        TeslaKeyDestination.TELEMETRY -> stringResource(R.string.nav_telemetry)
                                        TeslaKeyDestination.DIAGNOSTICS -> "დიაგნოსტიკა"
                                        TeslaKeyDestination.TAXI_MODE -> "ტაქსისტებისთვის"
                                        TeslaKeyDestination.QR_PAIR -> stringResource(R.string.connect_teslamedia_title)
                                        TeslaKeyDestination.WEBSHELL -> stringResource(R.string.nav_webshell)
                                        TeslaKeyDestination.CONNECTION -> "Connect"
                                        TeslaKeyDestination.OBD2 -> "OBD2 სკანერი"
                                        TeslaKeyDestination.SETTINGS -> stringResource(R.string.nav_settings)
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable {
                                                FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_FLEET_SWITCH)
                                                showGarageDialog = true
                                            }
                                            .padding(vertical = 2.dp, horizontal = 2.dp)
                                    ) {
                                        TeslaMediaLogo(size = 26.dp, drawOuterBackground = false)
                                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                if (effectiveDestination == TeslaKeyDestination.OVERVIEW) {
                                                    S3xyDriveWordmark(fontSize = 14.sp)
                                                } else {
                                                    Text(
                                                        text = headerTitle,
                                                        fontSize = 14.sp,
                                                        lineHeight = 16.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Icon(
                                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                                    contentDescription = stringResource(R.string.switch_vehicle_title),
                                                    tint = TextSecondary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                TeslaBlueDot(visible = showSwitchDot, size = 6.dp)
                                            }
                                            val vinTag = config.vin.takeLast(4).ifBlank { "VIN" }
                                            val batteryText = (vehicleSnapshot.batteryLevel ?: bleTelemetry?.battery)?.let { "$it%" }
                                            val subtitleParts = listOfNotNull(
                                                modelPreset.displayName,
                                                vinTag,
                                                batteryText
                                            ).joinToString(" · ")
                                            Text(
                                                text = subtitleParts,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 9.5.sp,
                                                lineHeight = 11.sp,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                },
                                actions = {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(end = 10.dp)
                                    ) {
                                        Surface(
                                            color = SurfaceCard,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, HairlineBorder),
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onSelectDestination(TeslaKeyDestination.QR_PAIR) }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Rounded.QrCode2,
                                                    contentDescription = stringResource(R.string.nav_qr_pair),
                                                    tint = S3xyCyan,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        }
                                        if (isVehicleConfirmed) {
                                            val isBtConnectedReady = bleEnabled &&
                                                isBluetoothEnabled &&
                                                connectionState == BleConnectionState.CONNECTED &&
                                                sessionReady
                                            val isBtConnecting = bleEnabled && isBluetoothEnabled && (
                                                connectionState == BleConnectionState.CONNECTING ||
                                                connectionState == BleConnectionState.SCANNING ||
                                                (connectionState == BleConnectionState.CONNECTED && !sessionReady)
                                            )
                                            val btTint = when {
                                                !bleEnabled -> TextSecondary.copy(alpha = 0.55f)
                                                isBtConnectedReady -> EmeraldNominal
                                                isBtConnecting -> AmberWarning
                                                else -> TeslaCrimson
                                            }
                                            val btContainerColor = when {
                                                !bleEnabled -> SurfaceCard
                                                isBtConnectedReady -> EmeraldNominal.copy(alpha = 0.14f)
                                                isBtConnecting -> AmberWarning.copy(alpha = 0.14f)
                                                else -> TeslaCrimson.copy(alpha = 0.16f)
                                            }
                                            val btBorderColor = when {
                                                !bleEnabled -> HairlineBorder
                                                isBtConnectedReady -> EmeraldNominal.copy(alpha = 0.50f)
                                                isBtConnecting -> AmberWarning.copy(alpha = 0.50f)
                                                else -> TeslaCrimson.copy(alpha = 0.60f)
                                            }
                                            Surface(
                                                color = btContainerColor,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, btBorderColor),
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { onSelectDestination(TeslaKeyDestination.CONNECTION) }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = when {
                                                            !bleEnabled || !isBluetoothEnabled -> Icons.Rounded.BluetoothDisabled
                                                            connectionState == BleConnectionState.CONNECTED -> Icons.Rounded.BluetoothConnected
                                                            else -> Icons.Rounded.Bluetooth
                                                        },
                                                        contentDescription = stringResource(R.string.nav_connection),
                                                        tint = btTint,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                            val canRefreshNow = (bleEnabled || isOnlineRemoteMode) && !isSyncingTelemetry
                                            Surface(
                                                color = SurfaceCard,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, HairlineBorder),
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable(enabled = canRefreshNow) {
                                                        onSyncTelemetryNow(true)
                                                    }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (isSyncingTelemetry && (bleEnabled || isOnlineRemoteMode)) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(14.dp),
                                                            strokeWidth = 1.8.dp,
                                                            color = if (isOnlineRemoteMode) S3xyCyan else EmeraldNominal
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Refresh,
                                                            contentDescription = stringResource(R.string.poll_now),
                                                            tint = if (bleEnabled || isOnlineRemoteMode) TextPrimary else TextSecondary.copy(alpha = 0.45f),
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        // Master In-App BLE Power Switch (completely turns off & disconnects BLE until re-enabled)
                                        if (isVehicleConfirmed || !bleEnabled) {
                                            val powerContainerColor = if (bleEnabled) {
                                                SurfaceCard
                                            } else {
                                                TeslaCrimson.copy(alpha = 0.22f)
                                            }
                                            val powerBorderColor = if (bleEnabled) {
                                                HairlineBorder
                                            } else {
                                                TeslaCrimson.copy(alpha = 0.85f)
                                            }
                                            val powerTint = if (bleEnabled) {
                                                if (connectionState == BleConnectionState.CONNECTED) EmeraldNominal else TextPrimary
                                            } else {
                                                TeslaCrimson
                                            }
                                            Surface(
                                                color = powerContainerColor,
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, powerBorderColor),
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .clickable { onToggleBleEnabled(!bleEnabled) }
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.PowerSettingsNew,
                                                        contentDescription = stringResource(
                                                            if (bleEnabled) R.string.ble_power_turn_off else R.string.ble_power_turn_on
                                                        ),
                                                        tint = powerTint,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            )
                            if (!bleEnabled) {
                                Surface(
                                    color = TeslaCrimson.copy(alpha = 0.16f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onToggleBleEnabled(true) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PowerSettingsNew,
                                            contentDescription = null,
                                            tint = TeslaCrimson,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.ble_disabled_banner),
                                            color = TextPrimary,
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            } else if (isVehicleConfirmed && !VinUtils.isValidVin(config.vin)) {
                                Surface(
                                    color = AmberWarning.copy(alpha = 0.16f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { showQuickVinDialog = true }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = AmberWarning,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.ble_vin_telemetry_banner),
                                            color = TextPrimary,
                                            fontSize = 11.5.sp,
                                            lineHeight = 14.sp,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            } else if (isVehicleConfirmed && config.isCarGatewayMode) {
                                val remoteBleFresh = TeslaMediaServerClient.isActiveBleLinkFresh(activeBleLink)
                                val pausedByOtherBle = remoteBleFresh &&
                                    activeBleLink != null &&
                                    !activeBleLink.isCarGateway &&
                                    activeBleLink.deviceId != config.deviceId
                                val bannerColor = if (pausedByOtherBle) AmberWarning else S3xyCyan
                                Surface(
                                    color = bannerColor.copy(alpha = 0.14f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectDestination(TeslaKeyDestination.SETTINGS) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (pausedByOtherBle) Icons.Rounded.BluetoothConnected else Icons.Rounded.Cloud,
                                            contentDescription = null,
                                            tint = bannerColor,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (pausedByOtherBle && activeBleLink != null) {
                                                stringResource(R.string.car_gateway_banner_paused, activeBleLink.deviceLabel)
                                            } else {
                                                stringResource(R.string.car_gateway_banner_active)
                                            },
                                            color = bannerColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            } else if (isVehicleConfirmed && isOnlineRemoteMode) {
                                val remoteBleFresh = TeslaMediaServerClient.isActiveBleLinkFresh(activeBleLink)
                                val bannerText = when {
                                    onlineCommandStatus?.startsWith("sending:") == true ||
                                        onlineCommandStatus == "syncing" ->
                                        stringResource(R.string.online_mode_banner_sending)
                                    onlineCommandStatus?.startsWith("sent:") == true ->
                                        stringResource(R.string.online_mode_banner_sent)
                                    remoteBleFresh && activeBleLink != null && activeBleLink.deviceId != config.deviceId ->
                                        stringResource(R.string.online_mode_banner_active_ble, activeBleLink.deviceLabel)
                                    else ->
                                        stringResource(R.string.online_mode_banner)
                                }
                                Surface(
                                    color = S3xyCyan.copy(alpha = 0.13f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSyncTelemetryNow(false) }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cloud,
                                            contentDescription = null,
                                            tint = S3xyCyan,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = bannerText,
                                            color = S3xyCyan,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.7f), thickness = 1.dp)
                        }
                    },
                    bottomBar = {
                        if (isVehicleConfirmed) {
                            Surface(
                                color = ObsidianBackground,
                                tonalElevation = 0.dp
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                ) {
                                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.8f), thickness = 1.dp)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val bottomTabs = listOf(
                                            Triple(TeslaKeyDestination.OVERVIEW, Icons.Rounded.DirectionsCar, stringResource(R.string.nav_key)),
                                            Triple(TeslaKeyDestination.CLIMATE, Icons.Rounded.AcUnit, stringResource(R.string.nav_climate)),
                                            Triple(TeslaKeyDestination.CHARGING, Icons.Rounded.Bolt, stringResource(R.string.nav_charging)),
                                            Triple(TeslaKeyDestination.LOCATION_CHARGERS, Icons.Rounded.LocationOn, stringResource(R.string.nav_location_chargers)),
                                            Triple(TeslaKeyDestination.SETTINGS, Icons.Rounded.Settings, stringResource(R.string.nav_settings))
                                        )
                                        val showOverviewDot = rememberFeatureUnseen(
                                            FeatureHighlightStore.FEATURE_VEH_HEALTH,
                                            FeatureHighlightStore.FEATURE_ALERTS
                                        )
                                        val showClimateDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_SMART_CLIMATE)
                                        val showSettingsDot = rememberFeatureUnseen(
                                            FeatureHighlightStore.FEATURE_FLEET_OAUTH,
                                            FeatureHighlightStore.FEATURE_CHANGELOG
                                        )
                                        bottomTabs.forEach { (dest, icon, label) ->
                                            val selected = effectiveDestination == dest
                                            val hasDot = when (dest) {
                                                TeslaKeyDestination.OVERVIEW -> showOverviewDot
                                                TeslaKeyDestination.CLIMATE -> showClimateDot
                                                TeslaKeyDestination.SETTINGS -> showSettingsDot
                                                else -> false
                                            }
                                            Surface(
                                                color = if (selected) TeslaCrimson.copy(alpha = 0.14f) else ObsidianBackground,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .clickable { onSelectDestination(dest) }
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    Box {
                                                        Icon(
                                                            imageVector = icon,
                                                            contentDescription = label,
                                                            tint = if (selected) TeslaCrimson else TextSecondary,
                                                            modifier = Modifier.size(19.dp)
                                                        )
                                                        TeslaBlueDot(
                                                            visible = hasDot,
                                                            size = 6.dp,
                                                            modifier = Modifier.align(Alignment.TopEnd)
                                                        )
                                                    }
                                                    Text(
                                                        text = label,
                                                        fontSize = 9.sp,
                                                        lineHeight = 11.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (selected) TeslaCrimson else TextSecondary,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (effectiveDestination) {
                            TeslaKeyDestination.OVERVIEW -> VehicleOverviewScreen(
                                vin = config.vin,
                                modelId = config.vehicleModelId,
                                paintHex = config.vehiclePaintHex,
                                tpmsMinBar = config.tpmsMinBar,
                                hasRequiredPermissions = hasRequiredPermissions,
                                isBluetoothEnabled = isBluetoothEnabled,
                                isLocationRequiredAndOff = isLocationRequiredAndOff,
                                closureState = closureState,
                                activityStage = activityStage,
                                vehicleSnapshot = vehicleSnapshot,
                                telemetry = bleTelemetry,
                                lastUpdatedEpochMs = lastUpdatedEpochMs,
                                confirmationState = confirmationState,
                                headlightsLit = headlightsLit,
                                ventAutoCloseMinutes = config.ventAutoCloseMinutes,
                                ventAutoCloseDeadlineMs = ventAutoCloseDeadlineMs,
                                onSetVentAutoCloseMinutes = onSetVentAutoCloseMinutes,
                                onVentWithTimer = onVentWithTimer,
                                onCancelVentTimer = onCancelVentTimer,
                                remoteStartActive = remoteStartActive,
                                passivePhoneKeyEnabled = config.passivePhoneKeyEnabled,
                                quickControlsOrder = config.quickControlsOrder,
                                lastError = lastBleError,
                                currentRssi = currentRssi,
                                proximityStatus = proximityStatus,
                                vehicleLocation = vehicleLocation,
                                onSelectAppearance = onSelectAppearance,
                                onUpdateQuickControlsOrder = onUpdateQuickControlsOrder,
                                onRequestPermissions = onRequestPermissions,
                                onOpenAppSettings = onOpenAppSettings,
                                onOpenLocationSettings = onOpenLocationSettings,
                                onEnableBluetooth = onEnableBluetooth,
                                onLock = onLock,
                                onUnlockWithBiometric = onUnlockWithBiometric,
                                onTrunkWithBiometric = onTrunkWithBiometric,
                                onFrunkWithBiometric = onFrunkWithBiometric,
                                onRemoteStartWithBiometric = onRemoteStartWithBiometric,
                                onWakeVehicle = onWakeVehicle,
                                onExecuteBleCommand = onExecuteBleCommand,
                                onTogglePassivePhoneKey = onTogglePassivePhoneKey,
                                onOpenClimate = { onSelectDestination(TeslaKeyDestination.CLIMATE) },
                                onOpenCharging = { onSelectDestination(TeslaKeyDestination.CHARGING) },
                                onOpenLocationChargers = { onSelectDestination(TeslaKeyDestination.LOCATION_CHARGERS) }
                            )
                            TeslaKeyDestination.CLIMATE -> ClimateScreen(
                                vehicleSnapshot = vehicleSnapshot,
                                telemetry = bleTelemetry,
                                lastUpdatedEpochMs = lastUpdatedEpochMs,
                                confirmationState = confirmationState,
                                activityStage = activityStage,
                                onExecuteBleCommand = onExecuteBleCommand
                            )
                            TeslaKeyDestination.CHARGING -> ChargingScreen(
                                modelPreset = modelPreset,
                                paintHex = config.vehiclePaintHex,
                                vehicleSnapshot = vehicleSnapshot,
                                telemetry = bleTelemetry,
                                closureState = closureState,
                                lastUpdatedEpochMs = lastUpdatedEpochMs,
                                confirmationState = confirmationState,
                                activityStage = activityStage,
                                onExecuteBleCommand = onExecuteBleCommand,
                                onOpenGeorgiaChargers = { onSelectDestination(TeslaKeyDestination.LOCATION_CHARGERS) }
                            )
                            TeslaKeyDestination.LOCATION_CHARGERS -> LocationChargersScreen(
                                vehicleSnapshot = vehicleSnapshot,
                                telemetry = bleTelemetry,
                                currentRssi = currentRssi,
                                vehicleLocation = vehicleLocation,
                                isRefreshingLocation = isRefreshingLocation,
                                onRefreshLocation = onRefreshLocation,
                                onExecuteBleCommand = onExecuteBleCommand
                            )
                            TeslaKeyDestination.TELEMETRY -> TelemetryScreen(
                                vin = config.vin,
                                paintHex = config.vehiclePaintHex,
                                tpmsMinBar = config.tpmsMinBar,
                                telemetry = bleTelemetry,
                                snapshot = vehicleSnapshot,
                                closureState = closureState,
                                lastUpdatedEpochMs = lastUpdatedEpochMs,
                                isAsleep = effectiveAsleep,
                                isSyncing = isSyncingTelemetry,
                                errorMessage = telemetryError,
                                uploadState = uploadState,
                                onSyncNow = onSyncTelemetryNow
                            )
                            TeslaKeyDestination.DIAGNOSTICS -> DiagnosticsScreen(
                                config = config,
                                telemetry = bleTelemetry,
                                hasCameraPermission = hasCameraPermission,
                                onRequestCameraPermission = onRequestCameraPermission
                            )
                            TeslaKeyDestination.TAXI_MODE -> TaxiDriverScreen(
                                config = config,
                                onToggleAutoForwardNav = onToggleAutoForwardNav,
                                onSelectTaxiForwardTarget = onSelectTaxiForwardTarget
                            )
                            TeslaKeyDestination.QR_PAIR -> QrPairingScreen(
                                isLinked = config.isLinked,
                                userKey = config.userKey,
                                googleAccountEmail = config.googleAccountEmail,
                                isSigningInGoogle = isSigningInGoogle,
                                googleAuthError = googleAuthError,
                                hasCameraPermission = hasCameraPermission,
                                onRequestCameraPermission = onRequestCameraPermission,
                                onOpenAppSettings = onOpenAppSettings,
                                onLinkByQrOrCode = onLinkByQrOrCode,
                                onSignInWithGoogle = onSignInWithGoogle,
                                onSignOutAccount = onSignOutAccount,
                                onOpenSettings = { onSelectDestination(TeslaKeyDestination.SETTINGS) }
                            )
                            TeslaKeyDestination.WEBSHELL -> WebShellScreen(
                                targetUrl = webShellUrl,
                                isLinked = config.isLinked,
                                userKey = config.userKey,
                                userEmail = config.googleAccountEmail,
                                userDisplayName = config.googleAccountName,
                                coldStartShareText = coldStartShareText,
                                pendingShareEvent = pendingShareEvent,
                                onConsumePendingShare = onConsumePendingShare,
                                onRequestNativeGoogleSignIn = onSignInWithGoogle
                            )
                            TeslaKeyDestination.CONNECTION -> ConnectionScreen(
                                vin = config.vin,
                                onVinChange = onVinChange,
                                hasRequiredPermissions = hasRequiredPermissions,
                                hasCameraPermission = hasCameraPermission,
                                isBluetoothEnabled = isBluetoothEnabled,
                                isLocationRequiredAndOff = isLocationRequiredAndOff,
                                connectionState = connectionState,
                                discoveredCars = discoveredCars,
                                enrollmentState = enrollmentState,
                                lastError = lastBleError,
                                sessionReady = sessionReady,
                                isVehicleConfirmed = isVehicleConfirmed,
                                onRequestPermissions = onRequestPermissions,
                                onRequestCameraPermission = onRequestCameraPermission,
                                onOpenAppSettings = onOpenAppSettings,
                                onOpenLocationSettings = onOpenLocationSettings,
                                onEnableBluetooth = onEnableBluetooth,
                                onStartScan = onStartScan,
                                onStopScan = onStopScan,
                                onConnectCar = onConnectCar,
                                onConfirmAndPairCar = onConfirmAndPairCar,
                                onDisconnect = onDisconnect,
                                onRefreshSession = onRefreshSession,
                                onEnrollKey = onEnrollKey,
                                isScanning = isScanning,
                                isConnecting = isConnecting,
                                isPairing = isPairing,
                                isVerifyingKey = isVerifyingKey,
                                autoConnectStatus = autoConnectStatus,
                                bleKeyStatus = bleKeyStatus,
                                rememberedBleAddress = rememberedBleAddress,
                                onReconnectBle = onReconnectBle,
                                onForgetBle = onForgetBle,
                                onResetBleCache = onResetBleCache,
                                nearbyBleCount = nearbyBleCount,
                                nearbyBleDevices = nearbyBleDevices,
                                isAccountLinked = config.isLinked,
                                accountUserKey = config.userKey,
                                onLinkQrAndFetchVehicles = onLinkQrAndFetchVehicles,
                                onFetchCurrentAccountVehicles = onFetchCurrentAccountVehicles,
                                onSelectAccountVehicleAndConnect = onSelectAccountVehicleAndConnect,
                                isCarGatewayMode = config.isCarGatewayMode,
                                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                                onToggleCarGatewayMode = onToggleCarGatewayMode,
                                onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations,
                                nfcKeyCardState = nfcKeyCardState,
                                onToggleNfcKeyCard = onToggleNfcKeyCard,
                                onRegenerateNfcKey = onRegenerateNfcKey,
                                onOpenNfcSettings = onOpenNfcSettings,
                                onOpenQrPairing = { onSelectDestination(TeslaKeyDestination.QR_PAIR) },
                                onOpenObd2 = { onSelectDestination(TeslaKeyDestination.OBD2) },
                                activeBleLink = activeBleLink,
                                localDeviceId = config.deviceId,
                                isLocalBleConnected = connectionState == BleConnectionState.CONNECTED,
                                tokenVaultAuthRefreshKey = "${config.googleAccountEmail}:${config.userKey}:$isSigningInGoogle",
                                onSignInWithGoogle = onSignInWithGoogle,
                                onSelectFleetVehicle = selectOrAddFleetVehicle
                            )
                            TeslaKeyDestination.OBD2 -> com.teslakey.companion.ui.screens.Obd2ScannerScreen(
                                onOpenConnect = { onSelectDestination(TeslaKeyDestination.CONNECTION) }
                            )
                            TeslaKeyDestination.SETTINGS -> SettingsScreen(
                                config = config,
                                uploadState = uploadState,
                                currentLanguage = currentLanguage,
                                publicKeyPem = publicKeyPem,
                                onChangeLanguage = onChangeLanguage,
                                onSelectAppearance = onSelectAppearance,
                                onUpdateTpmsMinBar = onUpdateTpmsMinBar,
                                onChangePersonalTheme = onChangePersonalTheme,
                                isSigningInGoogle = isSigningInGoogle,
                                googleAuthError = googleAuthError,
                                onSignInWithGoogle = onSignInWithGoogle,
                                onSignOutAccount = onSignOutAccount,
                                onRefreshTrustedDevices = onRefreshTrustedDevices,
                                onDisconnectTrustedDevice = onDisconnectTrustedDevice,
                                onAdminWriteGlobalTheme = onAdminWriteGlobalTheme,
                                onToggleUploadTelemetry = onToggleUploadTelemetry,
                                isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
                                onToggleCarGatewayMode = onToggleCarGatewayMode,
                                onToggleAutoForwardNav = onToggleAutoForwardNav,
                                onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations,
                                activeBleLink = activeBleLink,
                                isLocalBleConnected = connectionState == BleConnectionState.CONNECTED,
                                isMirroring = isMirroring,
                                mirrorWidth = mirrorWidth,
                                mirrorHeight = mirrorHeight,
                                mirrorFramesSent = mirrorFramesSent,
                                isMirrorAccessibilityEnabled = isMirrorAccessibilityEnabled,
                                onToggleMirroring = onToggleMirroring,
                                onOpenMirrorAccessibilitySettings = onOpenMirrorAccessibilitySettings,
                                onOpenAppInfo = onOpenAppInfo,
                                onSendNow = onSendNow,
                                onOpenQrPairing = { onSelectDestination(TeslaKeyDestination.QR_PAIR) },
                                onClearWebCache = onClearWebCache,
                                updateUiState = updateUiState,
                                onCheckForUpdates = onCheckForUpdates,
                                onResetBleKey = onResetBleKey,
                                onSaveConfig = onSaveConfig,
                                onResetAll = onResetAll,
                                nfcKeyCardState = nfcKeyCardState,
                                onToggleNfcKeyCard = onToggleNfcKeyCard,
                                onRegenerateNfcKey = onRegenerateNfcKey,
                                onOpenNfcSettings = onOpenNfcSettings,
                                onSelectFleetVehicle = selectOrAddFleetVehicle
                            )
                        }
                    }
                }
            }
        }

        AppUpdateFloatingBanner(
            state = updateUiState,
            onReopenDialog = onReopenAppUpdate,
            onInstallNow = onStartAppUpdate,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = if (isVehicleConfirmed) 76.dp else 18.dp,
                    start = 16.dp,
                    end = 16.dp
                )
        )

        TeslaMediaSplashOverlay(visible = showSplash)
    }
}

@Composable
private fun MultiVehicleGarageDialog(
    vehicles: List<VehicleGarageEntry>,
    savedVins: Set<String>,
    activeVin: String,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onSelectVin: (String) -> Unit,
    onAddVehicle: (VehicleGarageEntry) -> Unit,
    onDeleteVehicle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var newVin by remember { mutableStateOf("") }
    var newNickname by remember { mutableStateOf("") }
    var showVinScanner by remember { mutableStateOf(false) }
    var pendingDeleteVehicle by remember { mutableStateOf<VehicleGarageEntry?>(null) }

    if (showVinScanner) {
        VinScannerDialog(
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = onRequestCameraPermission,
            onOpenAppSettings = onOpenAppSettings,
            onVinScanned = { scanned ->
                newVin = scanned
                showVinScanner = false
            },
            onDismiss = { showVinScanner = false }
        )
    }

    pendingDeleteVehicle?.let { target ->
        val targetName = target.nickname.ifBlank {
            VehicleModelPreset.resolve(target.modelId, target.vin).displayName
        }
        AlertDialog(
            onDismissRequest = { pendingDeleteVehicle = null },
            containerColor = SurfaceCard,
            title = {
                Text(
                    text = "მანქანის წაშლა",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "ნამდვილად გსურთ $targetName (${target.vin})-ის წაშლა ავტოფარეხიდან?",
                    color = TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 18.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val vinToDelete = target.vin
                        pendingDeleteVehicle = null
                        onDeleteVehicle(vinToDelete)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("წაშლა", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVehicle = null }) {
                    Text("გაუქმება", color = TextSecondary)
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
            Text(
                text = stringResource(R.string.switch_vehicle_title),
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                vehicles.forEach { vehicle ->
                    val selected = vehicle.vin.equals(activeVin, ignoreCase = true)
                    val isSavedLocally = vehicle.vin.uppercase() in savedVins
                    Surface(
                        color = if (selected) TeslaCrimson.copy(alpha = 0.16f) else SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (selected) TeslaCrimson else HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectVin(vehicle.vin) }
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Text(
                                    text = vehicle.nickname.ifBlank { VehicleModelPreset.resolve(vehicle.modelId, vehicle.vin).displayName },
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${vehicle.vin} · TPMS ${String.format(Locale.US, "%.1f", vehicle.tpmsMinBar)} bar",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = TeslaCrimson,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (isSavedLocally) {
                                    IconButton(
                                        onClick = { pendingDeleteVehicle = vehicle },
                                        modifier = Modifier.size(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "წაშლა",
                                            tint = TeslaCrimson.copy(alpha = 0.85f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = HairlineBorder)

                Text(
                    text = stringResource(R.string.add_vehicle_title),
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newVin,
                        onValueChange = { newVin = it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(17) },
                        placeholder = {
                            Text(
                                text = "VIN (17 სიმბოლო)",
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (!hasCameraPermission) {
                                    onRequestCameraPermission()
                                }
                                showVinScanner = true
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DocumentScanner,
                                contentDescription = stringResource(R.string.vin_scanner_button),
                                tint = TeslaCrimson,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = newNickname,
                    onValueChange = { newNickname = it },
                    placeholder = {
                        Text(
                            text = "სახელი (არასავალდებულო)",
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val clean = SecurePrefsRepository.sanitizeVinKey(newVin)
                        if (clean.length == 17) {
                            onAddVehicle(
                                VehicleGarageEntry(
                                    vin = clean,
                                    nickname = newNickname.trim(),
                                    modelId = VehicleModelPreset.resolve("", clean).id,
                                    paintHex = "#E4E4E7",
                                    tpmsMinBar = SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR
                                )
                            )
                        }
                    },
                    enabled = SecurePrefsRepository.sanitizeVinKey(newVin).length == 17,
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text(stringResource(R.string.add_vehicle_button), modifier = Modifier.padding(start = 6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done_action), color = TextPrimary)
            }
        }
    )
}

@Composable
private fun QuickVinDialog(
    initialVin: String,
    connectedBleLocalName: String?,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onSaveVin: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var vinInput by remember { mutableStateOf(initialVin.uppercase()) }
    var showVinScanner by remember { mutableStateOf(false) }
    val cleanVin = SecurePrefsRepository.sanitizeVinKey(vinInput)
    val isValid = VinUtils.isValidVin(cleanVin)
    val vinInfo = if (isValid) VinUtils.parseVinInfo(cleanVin) else null
    val matchesConnectedCar = if (isValid && connectedBleLocalName != null) {
        TeslaBle.localName(cleanVin).equals(connectedBleLocalName, ignoreCase = true)
    } else {
        null
    }

    if (showVinScanner) {
        VinScannerDialog(
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = onRequestCameraPermission,
            onOpenAppSettings = onOpenAppSettings,
            onVinScanned = { scanned ->
                vinInput = scanned
                showVinScanner = false
            },
            onDismiss = { showVinScanner = false }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
            Text(
                text = stringResource(R.string.ble_vin_dialog_title),
                color = TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.ble_vin_dialog_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = vinInput,
                        onValueChange = { vinInput = it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(17) },
                        label = { Text(stringResource(R.string.vin_label)) },
                        placeholder = { Text("7SAYGDEE5PF123456") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(50.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                if (!hasCameraPermission) {
                                    onRequestCameraPermission()
                                }
                                showVinScanner = true
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DocumentScanner,
                                contentDescription = stringResource(R.string.vin_scanner_button),
                                tint = TeslaCrimson,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                if (vinInfo != null) {
                    Text(
                        text = stringResource(R.string.vin_vehicle_detected, vinInfo.shortTitle),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldNominal
                    )
                    if (vinInfo.compactSpecs.isNotBlank()) {
                        Text(
                            text = vinInfo.compactSpecs,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
                if (matchesConnectedCar != null && connectedBleLocalName != null) {
                    Text(
                        text = stringResource(
                            if (matchesConnectedCar) R.string.ble_vin_matches_car else R.string.ble_vin_mismatch_car,
                            connectedBleLocalName
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (matchesConnectedCar) EmeraldNominal else AmberWarning
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSaveVin(cleanVin) },
                enabled = isValid && (vinInfo?.isBlePhoneKeySupported != false),
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.ble_vin_dialog_save), color = TextPrimary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done_action), color = TextSecondary)
            }
        }
    )
}

@Composable
private fun DrawerSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = TextSecondary,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
    )
}

@Composable
private fun drawerItemColors() = NavigationDrawerItemDefaults.colors(
    selectedContainerColor = TeslaCrimson.copy(alpha = 0.16f),
    selectedIconColor = TeslaCrimson,
    selectedTextColor = TextPrimary,
    unselectedIconColor = TextSecondary,
    unselectedTextColor = TextPrimary
)
