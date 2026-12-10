package com.teslakey.companion.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.PairStatus
import com.teslakey.companion.server.PairJoinResult
import com.teslakey.companion.server.TeslaMediaUploadState
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.S3xyDriveWordmark
import com.teslakey.companion.ui.components.TeslaMediaLogo
import com.teslakey.companion.ui.components.TeslaMediaSplashOverlay
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.screens.ChargingScreen
import com.teslakey.companion.ui.screens.ClimateScreen
import com.teslakey.companion.ui.screens.ConnectionScreen
import com.teslakey.companion.ui.screens.LocationChargersScreen
import com.teslakey.companion.ui.screens.OnboardingPermissionStep
import com.teslakey.companion.ui.screens.PermissionsOnboardingScreen
import com.teslakey.companion.ui.screens.QrPairingScreen
import com.teslakey.companion.ui.screens.SettingsScreen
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
import kotlinx.coroutines.launch
import java.util.Locale

enum class TeslaKeyDestination {
    OVERVIEW,
    CLIMATE,
    CHARGING,
    LOCATION_CHARGERS,
    TELEMETRY,
    QR_PAIR,
    WEBSHELL,
    CONNECTION,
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
    config: BridgeConfig,
    uploadState: TeslaMediaUploadState,
    hasRequiredPermissions: Boolean,
    hasCameraPermission: Boolean,
    isBluetoothEnabled: Boolean,
    isLocationRequiredAndOff: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    nearbyBleCount: Int = 0,
    showAllBleDevices: Boolean = false,
    onToggleShowAllBle: (Boolean) -> Unit = {},
    enrollmentState: EnrollmentState,
    closureState: VehicleClosureState,
    activityStage: Stage?,
    vehicleSnapshot: VehicleSnapshot,
    bleTelemetry: VehicleTelemetryPayload?,
    lastUpdatedEpochMs: Long?,
    confirmationState: CommandConfirmationState?,
    headlightsLit: Boolean,
    lastBleError: String?,
    currentRssi: Int?,
    proximityStatus: String?,
    sessionReady: Boolean,
    publicKeyPem: String?,
    currentLanguage: String,
    onChangeLanguage: (String) -> Unit,
    isVehicleAsleep: Boolean,
    isSyncingTelemetry: Boolean,
    telemetryError: String?,
    onVinChange: (String) -> Unit,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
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
    onConnectByMac: (String) -> Unit,
    onDisconnect: () -> Unit,
    onRefreshSession: () -> Unit,
    onEnrollKey: () -> Unit,
    onLock: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onTrunkWithBiometric: () -> Unit,
    onFrunkWithBiometric: () -> Unit,
    onWakeVehicle: () -> Unit,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit,
    onTogglePassivePhoneKey: (Boolean) -> Unit,
    onSyncTelemetryNow: (Boolean) -> Unit,
    onJoinQrUrl: suspend (String) -> PairJoinResult,
    onToggleUploadTelemetry: (Boolean) -> Unit,
    onSendNow: () -> Unit,
    onDisconnectServer: () -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onClearWebCache: () -> Unit,
    onResetBleKey: () -> Unit,
    onResetAll: () -> Unit
) {
    val isVehicleConfirmed = sessionReady || config.isKeyEnrolled
    val effectiveAsleep = vehicleSnapshot.isAsleep ?: isVehicleAsleep
    val modelPreset = VehicleModelPreset.resolve(config.vehicleModelId, config.vin)

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()

    var wasConfirmed by rememberSaveable { mutableStateOf(isVehicleConfirmed) }
    LaunchedEffect(isVehicleConfirmed) {
        if (isVehicleConfirmed && !wasConfirmed) {
            onSelectDestination(TeslaKeyDestination.OVERVIEW)
        } else if (
            !isVehicleConfirmed &&
            activeDestination != TeslaKeyDestination.SETTINGS &&
            activeDestination != TeslaKeyDestination.WEBSHELL &&
            activeDestination != TeslaKeyDestination.QR_PAIR
        ) {
            onSelectDestination(TeslaKeyDestination.CONNECTION)
        }
        wasConfirmed = isVehicleConfirmed
    }

    val effectiveDestination = when {
        isVehicleConfirmed -> activeDestination
        activeDestination == TeslaKeyDestination.SETTINGS ||
            activeDestination == TeslaKeyDestination.WEBSHELL ||
            activeDestination == TeslaKeyDestination.QR_PAIR -> activeDestination
        else -> TeslaKeyDestination.CONNECTION
    }

    val navigateFromDrawer: (TeslaKeyDestination) -> Unit = { dest ->
        onSelectDestination(dest)
        drawerScope.launch { drawerState.close() }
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
                                .padding(horizontal = 14.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Drawer Header with TeslaMedia Logo + Vehicle + Live Status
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
                                            text = buildString {
                                                append(
                                                    when (connectionState) {
                                                        BleConnectionState.CONNECTED -> stringResource(R.string.ble_connected_short)
                                                        BleConnectionState.CONNECTING, BleConnectionState.SCANNING -> stringResource(R.string.ble_connecting_short)
                                                        BleConnectionState.DISCONNECTED -> stringResource(R.string.ble_disconnected_short)
                                                    }
                                                )
                                                if (currentRssi != null) append(" · $currentRssi dBm")
                                            },
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = bleColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    // Server Pair badge
                                    val pairColor = when (uploadState.pairStatus) {
                                        PairStatus.CONNECTED -> EmeraldNominal
                                        PairStatus.EXPIRED -> AmberWarning
                                        PairStatus.NOT_CONNECTED -> TextSecondary
                                    }
                                    Text(
                                        text = when (uploadState.pairStatus) {
                                            PairStatus.CONNECTED -> "${stringResource(R.string.status_connected)} · ${uploadState.pairCode}"
                                            PairStatus.EXPIRED -> stringResource(R.string.status_expired)
                                            PairStatus.NOT_CONNECTED -> stringResource(R.string.status_not_connected)
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = pairColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )

                                    // Language switcher inside Drawer header
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        FilterChip(
                                            selected = currentLanguage == LocaleHelper.LANG_KA,
                                            onClick = { onChangeLanguage(LocaleHelper.LANG_KA) },
                                            label = { Text("ქარ", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = TeslaCrimson.copy(alpha = 0.24f),
                                                selectedLabelColor = TextPrimary
                                            )
                                        )
                                        FilterChip(
                                            selected = currentLanguage == LocaleHelper.LANG_EN,
                                            onClick = { onChangeLanguage(LocaleHelper.LANG_EN) },
                                            label = { Text("EN", fontSize = 11.sp, maxLines = 1, softWrap = false) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = TeslaCrimson.copy(alpha = 0.24f),
                                                selectedLabelColor = TextPrimary
                                            )
                                        )
                                    }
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

                                NavigationDrawerItem(
                                    selected = effectiveDestination == TeslaKeyDestination.TELEMETRY,
                                    onClick = { navigateFromDrawer(TeslaKeyDestination.TELEMETRY) },
                                    icon = { Icon(Icons.Rounded.Speed, contentDescription = null) },
                                    label = { Text(stringResource(R.string.nav_telemetry), maxLines = 1, overflow = TextOverflow.Ellipsis) },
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

                            DrawerSectionHeader(stringResource(R.string.drawer_section_services))
                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.QR_PAIR,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.QR_PAIR) },
                                icon = { Icon(Icons.Rounded.QrCodeScanner, contentDescription = null) },
                                label = { Text(stringResource(R.string.nav_qr_pair), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                badge = uploadState.pairCode.takeIf { it.isNotBlank() && uploadState.pairStatus == PairStatus.CONNECTED }?.let {
                                    { Text(it, fontFamily = FontFamily.Monospace, fontSize = 10.sp, color = EmeraldNominal) }
                                },
                                colors = drawerItemColors()
                            )
                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.WEBSHELL,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.WEBSHELL) },
                                icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                                label = { Text(stringResource(R.string.nav_webshell), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = drawerItemColors()
                            )

                            HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(vertical = 6.dp))
                            DrawerSectionHeader(stringResource(R.string.drawer_section_system))

                            NavigationDrawerItem(
                                selected = effectiveDestination == TeslaKeyDestination.CONNECTION,
                                onClick = { navigateFromDrawer(TeslaKeyDestination.CONNECTION) },
                                icon = {
                                    Icon(
                                        imageVector = if (connectionState == BleConnectionState.CONNECTED) {
                                            Icons.Rounded.BluetoothConnected
                                        } else {
                                            Icons.Rounded.Bluetooth
                                        },
                                        contentDescription = null
                                    )
                                },
                                label = { Text(stringResource(R.string.connection_setup_title), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                colors = drawerItemColors()
                            )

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
                    containerColor = ObsidianBackground,
                    topBar = {
                        Column {
                            TopAppBar(
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = ObsidianBackground,
                                    titleContentColor = TextPrimary,
                                    navigationIconContentColor = TextPrimary,
                                    actionIconContentColor = TextPrimary
                                ),
                                navigationIcon = {
                                    IconButton(
                                        onClick = { drawerScope.launch { drawerState.open() } }
                                    ) {
                                        Icon(Icons.Rounded.Menu, contentDescription = null)
                                    }
                                },
                                title = {
                                    val headerTitle = when (effectiveDestination) {
                                        TeslaKeyDestination.OVERVIEW -> stringResource(R.string.app_name)
                                        TeslaKeyDestination.CLIMATE -> stringResource(R.string.nav_climate)
                                        TeslaKeyDestination.CHARGING -> stringResource(R.string.nav_charging)
                                        TeslaKeyDestination.LOCATION_CHARGERS -> stringResource(R.string.nav_location_chargers)
                                        TeslaKeyDestination.TELEMETRY -> stringResource(R.string.nav_telemetry)
                                        TeslaKeyDestination.QR_PAIR -> stringResource(R.string.connect_teslamedia_title)
                                        TeslaKeyDestination.WEBSHELL -> stringResource(R.string.nav_webshell)
                                        TeslaKeyDestination.CONNECTION -> stringResource(R.string.connection_setup_title)
                                        TeslaKeyDestination.SETTINGS -> stringResource(R.string.nav_settings)
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        TeslaMediaLogo(size = 26.dp, drawOuterBackground = false)
                                        Column {
                                            if (effectiveDestination == TeslaKeyDestination.OVERVIEW) {
                                                S3xyDriveWordmark(fontSize = 17.sp)
                                            } else {
                                                Text(
                                                    text = headerTitle,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (isVehicleConfirmed) {
                                                val batteryText = (vehicleSnapshot.batteryLevel ?: bleTelemetry?.battery)?.let { "$it%" }
                                                val subtitleParts = listOfNotNull(
                                                    batteryText,
                                                    when (connectionState) {
                                                        BleConnectionState.CONNECTED -> stringResource(R.string.ble_connected_short)
                                                        BleConnectionState.CONNECTING, BleConnectionState.SCANNING -> stringResource(R.string.ble_connecting_short)
                                                        BleConnectionState.DISCONNECTED -> stringResource(R.string.ble_disconnected_short)
                                                    }
                                                ).joinToString(" · ")
                                                Text(
                                                    text = subtitleParts,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    color = if (connectionState == BleConnectionState.CONNECTED) EmeraldNominal else TextSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                },
                                actions = {
                                    IconButton(
                                        onClick = { onSelectDestination(TeslaKeyDestination.QR_PAIR) }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.QrCodeScanner,
                                            contentDescription = stringResource(R.string.nav_qr_pair),
                                            tint = when (uploadState.pairStatus) {
                                                PairStatus.CONNECTED -> EmeraldNominal
                                                PairStatus.EXPIRED -> AmberWarning
                                                PairStatus.NOT_CONNECTED -> TextPrimary
                                            }
                                        )
                                    }
                                    if (isVehicleConfirmed) {
                                        IconButton(
                                            onClick = { onSelectDestination(TeslaKeyDestination.CONNECTION) }
                                        ) {
                                            Icon(
                                                imageVector = when {
                                                    !isBluetoothEnabled -> Icons.Rounded.BluetoothDisabled
                                                    connectionState == BleConnectionState.CONNECTED -> Icons.Rounded.BluetoothConnected
                                                    else -> Icons.Rounded.Bluetooth
                                                },
                                                contentDescription = stringResource(R.string.nav_connection),
                                                tint = when (connectionState) {
                                                    BleConnectionState.CONNECTED -> EmeraldNominal
                                                    BleConnectionState.CONNECTING, BleConnectionState.SCANNING -> AmberWarning
                                                    BleConnectionState.DISCONNECTED -> TextSecondary
                                                }
                                            )
                                        }
                                        IconButton(
                                            onClick = { onSyncTelemetryNow(true) },
                                            enabled = !isSyncingTelemetry && activityStage == null
                                        ) {
                                            if (isSyncingTelemetry || activityStage != null) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = EmeraldNominal
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Refresh,
                                                    contentDescription = stringResource(R.string.poll_now),
                                                    tint = TextPrimary
                                                )
                                            }
                                        }
                                    }
                                }
                            )
                            if (activityStage != null) {
                                LinearProgressIndicator(
                                    color = EmeraldNominal,
                                    trackColor = SurfaceElevated,
                                    modifier = Modifier.fillMaxWidth().height(2.dp)
                                )
                            }
                        }
                    },
                    bottomBar = {
                        if (isVehicleConfirmed) {
                            NavigationBar(containerColor = SurfaceCard) {
                                NavigationBarItem(
                                    selected = effectiveDestination == TeslaKeyDestination.OVERVIEW,
                                    onClick = { onSelectDestination(TeslaKeyDestination.OVERVIEW) },
                                    icon = { Icon(Icons.Rounded.DirectionsCar, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.nav_key),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = navItemColors()
                                )
                                NavigationBarItem(
                                    selected = effectiveDestination == TeslaKeyDestination.CLIMATE,
                                    onClick = { onSelectDestination(TeslaKeyDestination.CLIMATE) },
                                    icon = { Icon(Icons.Rounded.AcUnit, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.nav_climate),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = navItemColors()
                                )
                                NavigationBarItem(
                                    selected = effectiveDestination == TeslaKeyDestination.CHARGING,
                                    onClick = { onSelectDestination(TeslaKeyDestination.CHARGING) },
                                    icon = { Icon(Icons.Rounded.Bolt, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.nav_charging),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = navItemColors()
                                )
                                NavigationBarItem(
                                    selected = effectiveDestination == TeslaKeyDestination.LOCATION_CHARGERS,
                                    onClick = { onSelectDestination(TeslaKeyDestination.LOCATION_CHARGERS) },
                                    icon = { Icon(Icons.Rounded.LocationOn, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.nav_location_chargers),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = navItemColors()
                                )
                                NavigationBarItem(
                                    selected = effectiveDestination == TeslaKeyDestination.WEBSHELL,
                                    onClick = { onSelectDestination(TeslaKeyDestination.WEBSHELL) },
                                    icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.nav_webshell),
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 10.sp
                                        )
                                    },
                                    colors = navItemColors()
                                )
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
                                passivePhoneKeyEnabled = config.passivePhoneKeyEnabled,
                                quickControlsOrder = config.quickControlsOrder,
                                lastError = lastBleError,
                                currentRssi = currentRssi,
                                proximityStatus = proximityStatus,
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
                                onExecuteBleCommand = onExecuteBleCommand
                            )
                            TeslaKeyDestination.TELEMETRY -> TelemetryScreen(
                                vin = config.vin,
                                paintHex = config.vehiclePaintHex,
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
                            TeslaKeyDestination.QR_PAIR -> QrPairingScreen(
                                uploadState = uploadState,
                                serverBaseUrl = config.serverBaseUrl,
                                googleAccountEmail = config.googleAccountEmail,
                                hasCameraPermission = hasCameraPermission,
                                onRequestCameraPermission = onRequestCameraPermission,
                                onOpenAppSettings = onOpenAppSettings,
                                onJoinQrUrl = onJoinQrUrl,
                                onDisconnectServer = onDisconnectServer,
                                onOpenSettings = { onSelectDestination(TeslaKeyDestination.SETTINGS) }
                            )
                            TeslaKeyDestination.WEBSHELL -> WebShellScreen(
                                targetUrl = webShellUrl
                            )
                            TeslaKeyDestination.CONNECTION -> ConnectionScreen(
                                vin = config.vin,
                                onVinChange = onVinChange,
                                hasRequiredPermissions = hasRequiredPermissions,
                                isBluetoothEnabled = isBluetoothEnabled,
                                isLocationRequiredAndOff = isLocationRequiredAndOff,
                                connectionState = connectionState,
                                discoveredCars = discoveredCars,
                                enrollmentState = enrollmentState,
                                lastError = lastBleError,
                                sessionReady = sessionReady,
                                isVehicleConfirmed = isVehicleConfirmed,
                                onRequestPermissions = onRequestPermissions,
                                onOpenAppSettings = onOpenAppSettings,
                                onOpenLocationSettings = onOpenLocationSettings,
                                onEnableBluetooth = onEnableBluetooth,
                                onStartScan = onStartScan,
                                onStopScan = onStopScan,
                                onConnectCar = onConnectCar,
                                onConfirmAndPairCar = onConfirmAndPairCar,
                                onConnectByMac = onConnectByMac,
                                onDisconnect = onDisconnect,
                                onRefreshSession = onRefreshSession,
                                onEnrollKey = onEnrollKey,
                                nearbyBleCount = nearbyBleCount,
                                showAllBleDevices = showAllBleDevices,
                                onToggleShowAllBle = onToggleShowAllBle
                            )
                            TeslaKeyDestination.SETTINGS -> SettingsScreen(
                                config = config,
                                uploadState = uploadState,
                                currentLanguage = currentLanguage,
                                publicKeyPem = publicKeyPem,
                                onChangeLanguage = onChangeLanguage,
                                onSelectAppearance = onSelectAppearance,
                                onToggleUploadTelemetry = onToggleUploadTelemetry,
                                onSendNow = onSendNow,
                                onDisconnectServer = onDisconnectServer,
                                onOpenQrPairing = { onSelectDestination(TeslaKeyDestination.QR_PAIR) },
                                onClearWebCache = onClearWebCache,
                                onResetBleKey = onResetBleKey,
                                onSaveConfig = onSaveConfig,
                                onResetAll = onResetAll
                            )
                        }
                    }
                }
            }
        }

        TeslaMediaSplashOverlay(visible = showSplash)
    }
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
private fun navItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = TeslaCrimson,
    selectedTextColor = TextPrimary,
    unselectedIconColor = TextSecondary,
    unselectedTextColor = TextSecondary,
    indicatorColor = TeslaCrimson.copy(alpha = 0.14f)
)

@Composable
private fun drawerItemColors() = NavigationDrawerItemDefaults.colors(
    selectedContainerColor = TeslaCrimson.copy(alpha = 0.16f),
    selectedIconColor = TeslaCrimson,
    selectedTextColor = TextPrimary,
    unselectedIconColor = TextSecondary,
    unselectedTextColor = TextPrimary
)
