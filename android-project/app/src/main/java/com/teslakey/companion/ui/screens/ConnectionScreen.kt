package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.BleKeyPairedState
import com.teslakey.companion.ble.BleKeyStatusInfo
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.nfc.NfcKeyCardUiState
import com.teslakey.companion.server.AccountVehicleRecord
import com.teslakey.companion.server.QrAccountVehiclesResult
import com.teslakey.companion.ui.components.AccountQrLinkDialog
import com.teslakey.companion.ui.components.CarGatewayModeCard
import com.teslakey.companion.ui.components.NfcKeyCardCard
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.components.TeslaTokenVaultCard
import com.teslakey.companion.ui.components.VinScannerDialog
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ConnectionScreen(
    vin: String,
    onVinChange: (String) -> Unit,
    hasRequiredPermissions: Boolean,
    hasCameraPermission: Boolean,
    isBluetoothEnabled: Boolean,
    isLocationRequiredAndOff: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    enrollmentState: EnrollmentState,
    lastError: String?,
    sessionReady: Boolean,
    isVehicleConfirmed: Boolean,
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
    nearbyBleCount: Int = 0,
    nearbyBleDevices: List<DiscoveredTesla> = emptyList(),
    isAccountLinked: Boolean = false,
    accountUserKey: String = "",
    onLinkQrAndFetchVehicles: suspend (String) -> QrAccountVehiclesResult = {
        QrAccountVehiclesResult.Error("Unavailable")
    },
    onFetchCurrentAccountVehicles: suspend () -> QrAccountVehiclesResult = {
        QrAccountVehiclesResult.Error("Unavailable")
    },
    onSelectAccountVehicleAndConnect: (allVehicles: List<AccountVehicleRecord>, selected: AccountVehicleRecord) -> Unit = { _, _ -> },
    isCarGatewayMode: Boolean = false,
    isIgnoringBatteryOptimizations: Boolean = false,
    onToggleCarGatewayMode: (Boolean) -> Unit = {},
    onRequestIgnoreBatteryOptimizations: () -> Unit = {},
    nfcKeyCardState: NfcKeyCardUiState = NfcKeyCardUiState(),
    onToggleNfcKeyCard: (Boolean) -> Unit = {},
    onRegenerateNfcKey: () -> Unit = {},
    onOpenNfcSettings: () -> Unit = {},
    onOpenQrPairing: () -> Unit = {},
    onOpenObd2: () -> Unit = {},
    activeBleLink: com.teslakey.companion.server.ActiveBleLinkRecord? = null,
    localDeviceId: String = "",
    isLocalBleConnected: Boolean = false,
    tokenVaultAuthRefreshKey: String = "",
    onSignInWithGoogle: () -> Unit = {},
    onSelectFleetVehicle: ((vin: String, displayName: String) -> Unit)? = null
) {
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.teslakey.companion.ui.components.FeatureHighlightStore.markSeen(
            com.teslakey.companion.ui.components.FeatureHighlightStore.FEATURE_CONNECT_HUB
        )
    }
    var showVinScanner by rememberSaveable { mutableStateOf(false) }
    var showAccountQrDialog by rememberSaveable { mutableStateOf(false) }
    var checkExistingAccountInDialog by rememberSaveable { mutableStateOf(false) }
    var qrNoticeMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var qrNoticeIsWarning by rememberSaveable { mutableStateOf(false) }
    var showResetKeyDialog by rememberSaveable { mutableStateOf(false) }
    var regenerateKeypairChecked by rememberSaveable { mutableStateOf(false) }
    val vinInfo = VinUtils.parseVinInfo(vin)
    val isBleSupported = vinInfo?.isBlePhoneKeySupported != false
    val usesWirelessChargerNfc = vinInfo?.usesWirelessChargerNfc == true
    val expectedBleName = if (VinUtils.isValidVin(vin) && isBleSupported) {
        VinUtils.vinToBleLocalName(vin)
    } else {
        null
    }
    val hasMatchedDiscoveredCar = expectedBleName != null &&
        discoveredCars.any { it.localName.equals(expectedBleName, ignoreCase = true) }
    var selectedDeviceAddress by rememberSaveable { mutableStateOf<String?>(null) }

    if (showResetKeyDialog) {
        AlertDialog(
            onDismissRequest = { showResetKeyDialog = false },
            containerColor = SurfaceCard,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = {
                Text(
                    text = "ძველი გასაღების წაშლა (Reset)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "გაითიშება აქტიური BLE კავშირი და წაიშლება დამახსოვრებული MAC მისამართი, სესიის კეში და ძველი გასაღების სტატუსი ამ VIN-ისთვის (აპის ქეშის გასუფთავების გარეშე).",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        lineHeight = 18.sp
                    )
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { regenerateKeypairChecked = !regenerateKeypairChecked }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Checkbox(
                                checked = regenerateKeypairChecked,
                                onCheckedChange = { regenerateKeypairChecked = it },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = TeslaCrimson,
                                    uncheckedColor = TextSecondary
                                )
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "ტელეფონის EC გასაღების ხელახლა გენერაცია",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "შექმნის ახალ P-256 წყვილს (საჭირო გახდება NFC ბარათით თავიდან დამატება)",
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val regen = regenerateKeypairChecked
                        showResetKeyDialog = false
                        regenerateKeypairChecked = false
                        selectedDeviceAddress = null
                        onResetBleCache(regen)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "წაშლა (Reset)",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetKeyDialog = false }) {
                    Text("გაუქმება", color = TextSecondary)
                }
            }
        )
    }

    if (showVinScanner) {
        VinScannerDialog(
            hasCameraPermission = hasCameraPermission,
            onRequestCameraPermission = onRequestCameraPermission,
            onOpenAppSettings = onOpenAppSettings,
            onVinScanned = { scannedVin ->
                qrNoticeMessage = null
                onVinChange(scannedVin)
                showVinScanner = false
            },
            onDismiss = { showVinScanner = false }
        )
    }

    if (showAccountQrDialog) {
        AccountQrLinkDialog(
            hasCameraPermission = hasCameraPermission,
            checkExistingAccountImmediately = checkExistingAccountInDialog,
            onRequestCameraPermission = onRequestCameraPermission,
            onOpenAppSettings = onOpenAppSettings,
            onLinkQrAndFetchVehicles = onLinkQrAndFetchVehicles,
            onFetchCurrentAccountVehicles = onFetchCurrentAccountVehicles,
            onVehicleSelected = { userKey, allVehicles, selected ->
                val selectedInfo = VinUtils.parseVinInfo(selected.vin)
                val vehicleTitle = selected.nickname.ifBlank {
                    listOfNotNull(selectedInfo?.modelYear?.toString(), selectedInfo?.modelName)
                        .joinToString(" ")
                        .ifBlank { selected.vin }
                }
                val summary = if (vehicleTitle.equals(selected.vin, ignoreCase = true)) {
                    selected.vin
                } else {
                    "$vehicleTitle (${selected.vin})"
                }
                qrNoticeMessage = context.getString(R.string.ble_qr_single_vin_loaded, summary, userKey)
                qrNoticeIsWarning = false
                showAccountQrDialog = false
                checkExistingAccountInDialog = false
                onSelectAccountVehicleAndConnect(allVehicles, selected)
            },
            onNoVinFound = { userKey ->
                qrNoticeMessage = context.getString(R.string.ble_qr_no_vin_notice, userKey)
                qrNoticeIsWarning = true
                showAccountQrDialog = false
                checkExistingAccountInDialog = false
            },
            onDismiss = {
                showAccountQrDialog = false
                checkExistingAccountInDialog = false
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!hasRequiredPermissions) {
            PermissionRationaleCard(
                onGrantClick = onRequestPermissions,
                onOpenSettingsClick = onOpenAppSettings
            )
        } else if (!isBluetoothEnabled) {
            BluetoothOffBanner(onEnableBluetoothClick = onEnableBluetooth)
        } else if (isLocationRequiredAndOff) {
            LocationOffBanner(onEnableLocationClick = onOpenLocationSettings)
        }

        if (!autoConnectStatus.isNullOrBlank() && connectionState != BleConnectionState.CONNECTED) {
            Surface(
                color = EmeraldNominal.copy(alpha = 0.14f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = EmeraldNominal
                    )
                    Text(
                        text = autoConnectStatus,
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        if (connectionState == BleConnectionState.CONNECTED) {
            val badgeAccent = when {
                sessionReady -> EmeraldNominal
                isVerifyingKey -> S3xyCyan
                else -> AmberWarning
            }
            Surface(
                color = badgeAccent.copy(alpha = 0.13f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, badgeAccent.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isVerifyingKey && !sessionReady) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = S3xyCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.BluetoothConnected,
                                contentDescription = null,
                                tint = badgeAccent
                            )
                        }
                        Text(
                            text = when {
                                sessionReady -> stringResource(R.string.session_status_ready)
                                isVerifyingKey -> "BLE დაკავშირებულია — სესია მოწმდება..."
                                else -> stringResource(R.string.session_status_waiting)
                            },
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!sessionReady && !isVerifyingKey && enrollmentState != EnrollmentState.REQUEST_SENT_TAP_KEYCARD) {
                        OutlinedButton(
                            onClick = onRefreshSession,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.verify_key_status),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        CarGatewayModeCard(
            isCarGatewayMode = isCarGatewayMode,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            onToggleCarGatewayMode = onToggleCarGatewayMode,
            onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations,
            activeBleLink = activeBleLink,
            localDeviceId = localDeviceId,
            isLocalBleConnected = isLocalBleConnected
        )

        NfcKeyCardCard(
            state = nfcKeyCardState,
            onToggleEnabled = onToggleNfcKeyCard,
            onRegenerateKey = onRegenerateNfcKey,
            onOpenNfcSettings = onOpenNfcSettings
        )

        // Remembered / Active Vehicle & BLE Key Management Card — ALWAYS accessible for key inspection & reset
        val hasSavedBleCar = !rememberedBleAddress.isNullOrBlank() ||
            connectionState == BleConnectionState.CONNECTED ||
            isVehicleConfirmed ||
            enrollmentState != EnrollmentState.NOT_ENROLLED ||
            bleKeyStatus.hasLocalKeyPair ||
            bleKeyStatus.keyUnusable
        if (hasSavedBleCar) {
            val pairedStatusLabel: String
            val pairedStatusColor = when {
                sessionReady || bleKeyStatus.pairedState == BleKeyPairedState.VERIFIED -> {
                    pairedStatusLabel = "✓ დადასტურებულია (ავტორიზებული)"
                    EmeraldNominal
                }
                isVerifyingKey || bleKeyStatus.pairedState == BleKeyPairedState.VERIFYING -> {
                    pairedStatusLabel = "⏳ სესია მოწმდება..."
                    S3xyCyan
                }
                enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD ||
                    bleKeyStatus.pairedState == BleKeyPairedState.PENDING_APPROVAL -> {
                    pairedStatusLabel = "⏳ ელოდება NFC ბარათის დადასტურებას"
                    AmberWarning
                }
                bleKeyStatus.pairedState == BleKeyPairedState.UNAUTHORIZED -> {
                    pairedStatusLabel = "✕ მანქანამ უარყო (არ არის დამატებული)"
                    TeslaCrimson
                }
                isVehicleConfirmed && bleKeyStatus.hasLocalKeyPair -> {
                    pairedStatusLabel = "● დამახსოვრებულია (დაწყვილებული)"
                    EmeraldNominal
                }
                else -> {
                    pairedStatusLabel = "არ არის დაწყვილებული"
                    TextSecondary
                }
            }
            val lastHandshakeText = bleKeyStatus.lastHandshakeEpochMs?.takeIf { it > 0L }?.let { ts ->
                runCatching {
                    SimpleDateFormat("dd MMM · HH:mm", Locale.getDefault()).format(Date(ts))
                }.getOrNull()
            } ?: "ჯერ არ ყოფილა"

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.ble_remembered_vehicle_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        if (!rememberedBleAddress.isNullOrBlank()) {
                            Text(
                                text = rememberedBleAddress,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = EmeraldNominal
                            )
                        }
                    }

                    // Current BLE Key Status details (Fingerprint + Paired State + Last Handshake)
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "EC გასაღები",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = when {
                                        bleKeyStatus.keyUnusable -> "დაზიანებულია (საჭიროა Reset)"
                                        !bleKeyStatus.publicKeyFingerprint.isNullOrBlank() -> bleKeyStatus.publicKeyFingerprint
                                        else -> "არ არის შექმნილი"
                                    },
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        bleKeyStatus.keyUnusable -> TeslaCrimson
                                        bleKeyStatus.hasLocalKeyPair -> S3xyCyan
                                        else -> TextSecondary
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "სტატუსი",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = pairedStatusLabel,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pairedStatusColor
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "ბოლო Handshake",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                                Text(
                                    text = lastHandshakeText,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = TextPrimary
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!rememberedBleAddress.isNullOrBlank() || VinUtils.isValidVin(vin)) {
                            OutlinedButton(
                                onClick = onReconnectBle,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(0.9f).height(44.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.ble_reconnect_button),
                                    color = EmeraldNominal,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                regenerateKeypairChecked = bleKeyStatus.keyUnusable
                                showResetKeyDialog = true
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.7f)),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1.1f).height(44.dp)
                        ) {
                            Text(
                                text = "ძველი გასაღების წაშლა (Reset)",
                                color = TeslaCrimson,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (!lastError.isNullOrBlank()) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = lastError,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Only prompt "Add Key with NFC Card" when pairing is actively awaiting card tap OR
        // when the car genuinely reported an unauthorized/unpaired key over VCSEC (never after handshake confirmation!)
        val showKeyEnrollmentPrompt = !sessionReady &&
            enrollmentState != EnrollmentState.ENROLLED &&
            (
                enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD ||
                    (
                        connectionState == BleConnectionState.CONNECTED &&
                            !isVerifyingKey &&
                            (bleKeyStatus.pairedState == BleKeyPairedState.UNAUTHORIZED || !bleKeyStatus.hasLocalKeyPair)
                        )
                )
        if (showKeyEnrollmentPrompt) {
            KeyEnrollmentCard(
                connectionState = connectionState,
                enrollmentState = enrollmentState,
                usesWirelessChargerNfc = usesWirelessChargerNfc,
                onEnrollKey = onEnrollKey,
                onRefreshSession = onRefreshSession
            )
        }

        // Site QR Connection Card (Auto-load saved VIN from /teslamedia/{userKey}/vehicles)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.42f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = S3xyCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.ble_qr_dialog_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                Text(
                    text = stringResource(R.string.ble_qr_connect_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    lineHeight = 17.sp
                )

                Button(
                    onClick = {
                        if (!hasCameraPermission) {
                            onRequestCameraPermission()
                        }
                        checkExistingAccountInDialog = false
                        showAccountQrDialog = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = S3xyCyan),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = ObsidianBackground,
                        modifier = Modifier.size(18.dp).padding(end = 6.dp)
                    )
                    Text(
                        text = stringResource(R.string.ble_qr_connect_button),
                        color = ObsidianBackground,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isAccountLinked && accountUserKey.isNotBlank() && !accountUserKey.startsWith("guest_")) {
                    if (!isVehicleConfirmed) {
                        Surface(
                            color = S3xyCyan.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.38f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.ble_account_synced_need_local_key, accountUserKey),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            checkExistingAccountInDialog = true
                            showAccountQrDialog = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            tint = S3xyCyan,
                            modifier = Modifier.size(18.dp).padding(end = 6.dp)
                        )
                        Text(
                            text = stringResource(R.string.ble_qr_load_account_button, accountUserKey),
                            color = S3xyCyan,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 1. Official Tesla Fleet API (Online OAuth + Virtual Key + Multi-Car)
        TeslaTokenVaultCard(
            vin = vin,
            authRefreshKey = tokenVaultAuthRefreshKey,
            onSignInWithGoogle = onSignInWithGoogle,
            onSelectFleetVehicle = onSelectFleetVehicle
        )

        // 2. OBD2 / CAN-Bus Bluetooth Scanner (real SoH%, Buffer kWh, Cell Balance, Live Monitor)
        com.teslakey.companion.ui.components.Obd2ConnectCard(
            onOpenObd2Screen = onOpenObd2
        )

        // 3. TeslaMedia Website / Browser Pairing (QR + 6-digit code)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.dp,
                if (isAccountLinked) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenQrPairing)
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = if (isAccountLinked) EmeraldNominal else S3xyCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "TeslaMedia ბრაუზერთან დაკავშირება",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (isAccountLinked && accountUserKey.isNotBlank()) {
                                "✅ დაწყვილებულია · კოდი $accountUserKey"
                            } else {
                                "6-ნიშნა კოდით ან QR-ით მანქანის ბრაუზერზე მიბმა"
                            },
                            fontSize = 11.sp,
                            color = if (isAccountLinked) EmeraldNominal else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Text(
                    text = "გახსნა →",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = S3xyCyan
                )
            }
        }

        // Mandatory VIN Entry (Manual or Camera Scanner) & BLE Scan Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!qrNoticeMessage.isNullOrBlank()) {
                    val noticeAccent = if (qrNoticeIsWarning) AmberWarning else EmeraldNominal
                    Surface(
                        color = noticeAccent.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, noticeAccent.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = if (qrNoticeIsWarning) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = noticeAccent,
                                modifier = Modifier.size(18.dp).padding(top = 1.dp)
                            )
                            Text(
                                text = qrNoticeMessage.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                lineHeight = 17.sp,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.ble_vin_mode_desc),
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
                        value = vin,
                        onValueChange = {
                            if (qrNoticeIsWarning && it.isNotBlank()) {
                                qrNoticeMessage = null
                            }
                            onVinChange(it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(17))
                        },
                        label = { Text(stringResource(R.string.vin_label)) },
                        placeholder = { Text(stringResource(R.string.vin_hint)) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(54.dp)
                            .clip(RoundedCornerShape(12.dp))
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
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                if (vinInfo != null && !vinInfo.isBlePhoneKeySupported) {
                    val vehicleDesc = listOfNotNull(vinInfo.modelYear?.toString(), vinInfo.modelName).joinToString(" ")
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.legacy_sx_unsupported, vehicleDesc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else if (expectedBleName != null) {
                    if (vinInfo != null) {
                        val vehicleDesc = vinInfo.shortTitle
                        Text(
                            text = stringResource(R.string.vin_vehicle_detected, vehicleDesc),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldNominal
                        )
                        if (vinInfo.compactSpecs.isNotBlank()) {
                            Text(
                                text = vinInfo.compactSpecs,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasMatchedDiscoveredCar) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldNominal,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.ble_expected_name, expectedBleName),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (hasMatchedDiscoveredCar) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (hasMatchedDiscoveredCar) EmeraldNominal else TextSecondary
                        )
                    }
                }

                val canStartScan = hasRequiredPermissions &&
                    isBluetoothEnabled &&
                    isBleSupported

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (isScanning || connectionState == BleConnectionState.SCANNING) {
                                onStopScan()
                            } else {
                                onStartScan()
                            }
                        },
                        enabled = (isScanning || connectionState == BleConnectionState.SCANNING) || canStartScan,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BluetoothSearching,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).padding(end = 4.dp)
                        )
                        Text(
                            text = stringResource(
                                if (isScanning || connectionState == BleConnectionState.SCANNING) R.string.stop_scan else R.string.scan_vehicles
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (connectionState == BleConnectionState.CONNECTED) {
                        OutlinedButton(
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.LinkOff,
                                contentDescription = stringResource(R.string.disconnect_device),
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (connectionState == BleConnectionState.SCANNING && discoveredCars.isEmpty()) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = TeslaCrimson
                        )
                        Text(
                            text = if (nearbyBleCount > 0) {
                                stringResource(R.string.scanning_nearby_count, nearbyBleCount)
                            } else {
                                stringResource(R.string.scanning_status)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = stringResource(R.string.scanning_tip_tesla_app),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }

        if (nearbyBleDevices.isNotEmpty() && connectionState != BleConnectionState.CONNECTED) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.nearby_ble_fallback_title, nearbyBleDevices.size),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.nearby_ble_fallback_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                    val isBusyAction = isConnecting || isPairing
                    nearbyBleDevices.forEach { device ->
                        val hasDistinctName = device.localName.isNotBlank() &&
                            !device.localName.equals(device.address, ignoreCase = true)
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isBusyAction) { onConnectCar(device) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = if (hasDistinctName) device.localName else device.address,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (hasDistinctName) {
                                            "${device.address} · ${device.rssi} dBm"
                                        } else {
                                            "${device.rssi} dBm"
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onConnectCar(device) },
                                    enabled = !isBusyAction,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.65f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.connect_device),
                                        color = S3xyCyan,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (discoveredCars.isNotEmpty() && connectionState != BleConnectionState.CONNECTED) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                discoveredCars.forEach { car ->
                    val isVinMatch = expectedBleName != null &&
                        car.localName.equals(expectedBleName, ignoreCase = true)
                    val isSelected = selectedDeviceAddress == car.address ||
                        (selectedDeviceAddress == null && isVinMatch)
                    val highlighted = isVinMatch || isSelected

                    Surface(
                        color = if (highlighted) EmeraldNominal.copy(alpha = 0.14f) else SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            width = if (highlighted) 1.5.dp else 1.dp,
                            color = if (highlighted) EmeraldNominal else HairlineBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedDeviceAddress = car.address }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = car.localName,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.Bold,
                                    color = if (highlighted) EmeraldNominal else TextPrimary,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                if (highlighted) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = EmeraldNominal,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(
                                                if (isVinMatch) R.string.ble_vin_matched else R.string.ble_selected_badge
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = EmeraldNominal,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                } else if (car.isTeslaMatch) {
                                    Text(
                                        text = stringResource(R.string.ble_tesla_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            val connectedOnPhoneLabel = stringResource(
                                if (isVehicleConfirmed) R.string.ble_already_connected_phone else R.string.ble_system_bt_needs_key
                            )
                            Text(
                                text = if (car.alreadyConnected) {
                                    "${car.address} · ${car.rssi} dBm · $connectedOnPhoneLabel"
                                } else {
                                    "${car.address} · ${car.rssi} dBm"
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = if (highlighted || car.alreadyConnected) TextPrimary else TextSecondary
                            )
                            val isBusyAction = isConnecting || isPairing
                            Button(
                                onClick = {
                                    selectedDeviceAddress = car.address
                                    if (isVinMatch || isVehicleConfirmed) {
                                        onConnectCar(car)
                                    } else if (isSelected) {
                                        onConfirmAndPairCar(car)
                                    } else {
                                        onConnectCar(car)
                                    }
                                },
                                enabled = !isBusyAction,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (highlighted) EmeraldNominal else SurfaceElevated
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                if (isBusyAction && highlighted) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = ObsidianBackground,
                                        modifier = Modifier.size(16.dp).padding(end = 6.dp)
                                    )
                                }
                                Text(
                                    text = when {
                                        isBusyAction && isVinMatch -> "ნაპოვნია 100% დამთხვევით — უკავშირდება..."
                                        isBusyAction && highlighted -> stringResource(R.string.ble_connecting_progress)
                                        isVinMatch -> stringResource(R.string.connect_device)
                                        highlighted && !isVehicleConfirmed -> stringResource(R.string.confirm_and_request_key)
                                        else -> stringResource(R.string.connect_device)
                                    },
                                    color = if (highlighted) ObsidianBackground else TextPrimary,
                                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp
                                )
                            }
                            if (highlighted) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            selectedDeviceAddress = car.address
                                            onConnectCar(car)
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.65f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.ble_reconnect_button),
                                            color = EmeraldNominal,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            regenerateKeypairChecked = bleKeyStatus.keyUnusable
                                            showResetKeyDialog = true
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) {
                                        Text(
                                            text = "ძველი გასაღების წაშლა (Reset)",
                                            color = TeslaCrimson,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 11.5.sp,
                                            maxLines = 1,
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
    }
}

@Composable
private fun KeyEnrollmentCard(
    connectionState: BleConnectionState,
    enrollmentState: EnrollmentState,
    usesWirelessChargerNfc: Boolean,
    onEnrollKey: () -> Unit,
    onRefreshSession: () -> Unit
) {
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) 1.5.dp else 1.dp,
            color = when (enrollmentState) {
                EnrollmentState.REQUEST_SENT_TAP_KEYCARD -> TeslaCrimson
                EnrollmentState.ENROLLED -> EmeraldNominal.copy(alpha = 0.7f)
                else -> HairlineBorder
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = if (enrollmentState == EnrollmentState.ENROLLED) EmeraldNominal else TeslaCrimson
                )
                Text(
                    text = stringResource(R.string.enroll_key),
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) {
                Surface(
                    color = TeslaCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (usesWirelessChargerNfc) R.string.enroll_instruction_charger else R.string.enroll_instruction
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        OutlinedButton(
                            onClick = onRefreshSession,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.verify_key_status),
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            } else if (enrollmentState == EnrollmentState.ENROLLED) {
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.enroll_success),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Button(
                onClick = onEnrollKey,
                enabled = connectionState != BleConnectionState.SCANNING,
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Text(
                    text = stringResource(R.string.enroll_key),
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.ble_key_rename_tip),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
    }
}
