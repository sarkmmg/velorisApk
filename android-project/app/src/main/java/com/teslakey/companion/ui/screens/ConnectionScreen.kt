package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

@Composable
fun ConnectionScreen(
    vin: String,
    onVinChange: (String) -> Unit,
    hasRequiredPermissions: Boolean,
    isBluetoothEnabled: Boolean,
    isLocationRequiredAndOff: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    enrollmentState: EnrollmentState,
    lastError: String?,
    sessionReady: Boolean,
    isVehicleConfirmed: Boolean,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onStartScan: (useVinFilter: Boolean) -> Unit,
    onStopScan: () -> Unit,
    onConnectCar: (DiscoveredTesla) -> Unit,
    onConfirmAndPairCar: (DiscoveredTesla) -> Unit,
    onDisconnect: () -> Unit,
    onRefreshSession: () -> Unit,
    onEnrollKey: () -> Unit,
    isScanning: Boolean = false,
    isConnecting: Boolean = false,
    isPairing: Boolean = false,
    rememberedBleAddress: String? = null,
    onReconnectBle: () -> Unit = {},
    onForgetBle: () -> Unit = {},
    nearbyBleCount: Int = 0,
    showAllBleDevices: Boolean = false,
    onToggleShowAllBle: (Boolean) -> Unit = {}
) {
    var useVinMode by rememberSaveable { mutableStateOf(false) }
    val vinInfo = if (useVinMode) VinUtils.parseVinInfo(vin) else null
    val isBleSupported = vinInfo?.isBlePhoneKeySupported != false
    val usesWirelessChargerNfc = VinUtils.parseVinInfo(vin)?.usesWirelessChargerNfc == true
    val expectedBleName = if (useVinMode && VinUtils.isValidVin(vin) && isBleSupported) {
        VinUtils.vinToBleLocalName(vin)
    } else {
        null
    }
    val hasMatchedDiscoveredCar = expectedBleName != null &&
        discoveredCars.any { it.localName.equals(expectedBleName, ignoreCase = true) }
    var selectedDeviceAddress by rememberSaveable { mutableStateOf<String?>(null) }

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

        if (connectionState == BleConnectionState.CONNECTED) {
            val badgeAccent = if (sessionReady) EmeraldNominal else TextSecondary
            Surface(
                color = if (sessionReady) EmeraldNominal.copy(alpha = 0.14f) else SurfaceCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, badgeAccent.copy(alpha = if (sessionReady) 0.6f else 0.35f)),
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
                        Icon(
                            imageVector = Icons.Rounded.BluetoothConnected,
                            contentDescription = null,
                            tint = if (sessionReady) EmeraldNominal else TextSecondary
                        )
                        Text(
                            text = stringResource(
                                if (sessionReady) R.string.session_status_ready else R.string.session_status_waiting
                            ),
                            color = if (sessionReady) TextPrimary else TextSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (!sessionReady && enrollmentState != EnrollmentState.REQUEST_SENT_TAP_KEYCARD) {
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

        // Remembered / Active Vehicle Recovery Card — ALWAYS enabled even if a BLE job is busy
        val hasSavedBleCar = !rememberedBleAddress.isNullOrBlank() ||
            connectionState == BleConnectionState.CONNECTED ||
            isVehicleConfirmed ||
            enrollmentState != EnrollmentState.NOT_ENROLLED
        if (hasSavedBleCar) {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onReconnectBle,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ble_reconnect_button),
                                color = EmeraldNominal,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                selectedDeviceAddress = null
                                onForgetBle()
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ble_forget_reset_button),
                                color = TeslaCrimson,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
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

        if ((connectionState == BleConnectionState.CONNECTED || enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) && !isVehicleConfirmed) {
            KeyEnrollmentCard(
                connectionState = connectionState,
                enrollmentState = enrollmentState,
                usesWirelessChargerNfc = usesWirelessChargerNfc,
                onEnrollKey = onEnrollKey,
                onRefreshSession = onRefreshSession
            )
        }

        // Connection Mode & Scan Card (BLE Scan default vs Optional By VIN)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 2-option segmented selector: BLE Scan (default, no VIN needed) | By VIN (optional)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = if (!useVinMode) TeslaCrimson.copy(alpha = 0.20f) else SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            width = if (!useVinMode) 1.5.dp else 1.dp,
                            color = if (!useVinMode) TeslaCrimson else HairlineBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clickable { useVinMode = false }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BluetoothSearching,
                                contentDescription = null,
                                tint = if (!useVinMode) TeslaCrimson else TextSecondary,
                                modifier = Modifier.size(16.dp).padding(end = 4.dp)
                            )
                            Text(
                                text = stringResource(R.string.ble_mode_scan),
                                color = if (!useVinMode) TextPrimary else TextSecondary,
                                fontWeight = if (!useVinMode) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        color = if (useVinMode) TeslaCrimson.copy(alpha = 0.20f) else SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            width = if (useVinMode) 1.5.dp else 1.dp,
                            color = if (useVinMode) TeslaCrimson else HairlineBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clickable { useVinMode = true }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsCar,
                                contentDescription = null,
                                tint = if (useVinMode) TeslaCrimson else TextSecondary,
                                modifier = Modifier.size(16.dp).padding(end = 4.dp)
                            )
                            Text(
                                text = stringResource(R.string.ble_mode_vin),
                                color = if (useVinMode) TextPrimary else TextSecondary,
                                fontWeight = if (useVinMode) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(if (useVinMode) R.string.ble_vin_mode_desc else R.string.ble_scan_mode_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    lineHeight = 16.sp
                )

                if (useVinMode) {
                    OutlinedTextField(
                        value = vin,
                        onValueChange = { onVinChange(it.uppercase().take(17)) },
                        label = { Text(stringResource(R.string.vin_label)) },
                        placeholder = { Text(stringResource(R.string.vin_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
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
                            val vehicleDesc = listOfNotNull(vinInfo.modelYear?.toString(), vinInfo.modelName).joinToString(" ")
                            Text(
                                text = stringResource(R.string.vin_vehicle_detected, vehicleDesc),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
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
                }

                val canStartScan = hasRequiredPermissions &&
                    isBluetoothEnabled &&
                    (!useVinMode || (VinUtils.isValidVin(vin) && isBleSupported))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (isScanning || connectionState == BleConnectionState.SCANNING) {
                                onStopScan()
                            } else {
                                onStartScan(useVinMode)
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

                if (!useVinMode && connectionState != BleConnectionState.CONNECTED) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.show_all_ble_devices),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Switch(
                            checked = showAllBleDevices,
                            onCheckedChange = onToggleShowAllBle,
                            colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                        )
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
                            val connectedOnPhoneLabel = stringResource(R.string.ble_already_connected_phone)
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
                                    if (isVinMatch || isSelected) {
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
                                    text = stringResource(
                                        when {
                                            isBusyAction && highlighted -> R.string.ble_connecting_progress
                                            highlighted -> R.string.confirm_and_request_key
                                            else -> R.string.connect_device
                                        }
                                    ),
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
                                            selectedDeviceAddress = null
                                            onForgetBle()
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.ble_forget_reset_button),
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
                colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Text(
                    text = stringResource(R.string.enroll_key),
                    color = TextPrimary,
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
