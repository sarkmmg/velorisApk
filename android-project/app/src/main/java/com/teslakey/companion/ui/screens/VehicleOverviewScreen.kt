package com.teslakey.companion.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.CommandDomainTag
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.ChargePortIcon
import com.teslakey.companion.ui.components.CommandConfirmationBadge
import com.teslakey.companion.ui.components.FrunkIcon
import com.teslakey.companion.ui.components.TeslaGridIconTile
import com.teslakey.companion.ui.components.TeslaHeroVehicleCard
import com.teslakey.companion.ui.components.TeslaVehicleSchematicCard
import com.teslakey.companion.ui.components.TrunkIcon
import com.teslakey.companion.ui.components.UpdatedAgoText
import com.teslakey.companion.ui.components.VehicleAppearanceSheet
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.components.WindowIcon
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.Stage
import io.github.teslablecontrol.core.VehicleSnapshot
import java.util.Locale

@Composable
fun VehicleOverviewScreen(
    vin: String,
    modelId: String,
    paintHex: String,
    hasRequiredPermissions: Boolean,
    isBluetoothEnabled: Boolean,
    isLocationRequiredAndOff: Boolean,
    closureState: VehicleClosureState,
    activityStage: Stage?,
    vehicleSnapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    lastUpdatedEpochMs: Long?,
    confirmationState: CommandConfirmationState?,
    headlightsLit: Boolean,
    passivePhoneKeyEnabled: Boolean,
    lastError: String?,
    currentRssi: Int?,
    proximityStatus: String?,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onLock: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onTrunkWithBiometric: () -> Unit,
    onFrunkWithBiometric: () -> Unit,
    onWakeVehicle: () -> Unit,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit,
    onTogglePassivePhoneKey: (Boolean) -> Unit,
    onOpenClimate: () -> Unit,
    onOpenCharging: () -> Unit,
    onOpenLocationChargers: () -> Unit = {}
) {
    val isLocked = closureState.locked
    val batteryPct = vehicleSnapshot.batteryLevel ?: telemetry?.battery
    val lowBattery = batteryPct != null && batteryPct <= 20
    val isClimateOn = vehicleSnapshot.isClimateOn == true
    val isCharging = vehicleSnapshot.isCharging == true ||
        telemetry?.charging?.state.equals("Charging", ignoreCase = true)
    val sentryOn = vehicleSnapshot.isSentryOn ?: telemetry?.sentry ?: false
    val charge = vehicleSnapshot.charge
    val liveAmps = when {
        charge != null && charge.hasChargingAmps() && charge.chargingAmps > 0 -> charge.chargingAmps
        charge != null && charge.hasChargeCurrentRequest() && charge.chargeCurrentRequest > 0 -> charge.chargeCurrentRequest
        charge != null && charge.hasChargerActualCurrent() && charge.chargerActualCurrent > 0 -> charge.chargerActualCurrent
        else -> null
    }
    val modelPreset = VehicleModelPreset.resolve(modelId, vin)
    var showCustomizeSheet by rememberSaveable { mutableStateOf(false) }
    var quickControlsExpanded by rememberSaveable { mutableStateOf(false) }

    if (showCustomizeSheet) {
        VehicleAppearanceSheet(
            selectedModel = modelPreset,
            selectedPaintHex = paintHex,
            onSelectAppearance = onSelectAppearance,
            onDismiss = { showCustomizeSheet = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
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

        // Commander 3/4 Painted Hero Render
        TeslaHeroVehicleCard(
            vin = vin,
            modelPreset = modelPreset,
            paintHex = paintHex,
            snapshot = vehicleSnapshot,
            telemetry = telemetry,
            locked = isLocked,
            chargePortOpen = closureState.chargePortOpen,
            headlightsLit = headlightsLit,
            isAsleep = vehicleSnapshot.isAsleep ?: !closureState.isAwake,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            confirmationState = confirmationState,
            onOpenCustomize = { showCustomizeSheet = true },
            onOpenCharging = onOpenCharging
        )

        // Automatic Low Battery <= 20% Alert recommending Georgia EV Chargers
        if (lowBattery) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.16f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenLocationChargers)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = TeslaCrimson.copy(alpha = 0.25f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${stringResource(R.string.low_battery_title)} · ${batteryPct}%",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.low_battery_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TeslaCrimson)
                }
            }
        }

        // Expandable 4-column Quick Actions Grid (no clipped or overlapping labels)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Primary row (always visible)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TeslaGridIconTile(
                        label = stringResource(R.string.short_doors),
                        active = !isLocked,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = { if (isLocked) onUnlockWithBiometric() else onLock() },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(
                            imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    TeslaGridIconTile(
                        label = stringResource(R.string.short_climate),
                        active = isClimateOn,
                        enabled = activityStage == null,
                        activeColor = EmeraldNominal,
                        onClick = {
                            onExecuteBleCommand(if (isClimateOn) "climate-off" else "climate-on", emptyMap())
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    }
                    TeslaGridIconTile(
                        label = stringResource(R.string.short_vent),
                        active = vehicleSnapshot.areWindowsOpen == true,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = {
                            val cmd = if (vehicleSnapshot.areWindowsOpen == true) "windows-close" else "windows-vent"
                            onExecuteBleCommand(cmd, emptyMap())
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        WindowIcon(tint = tint, vented = vehicleSnapshot.areWindowsOpen == true, modifier = Modifier.size(22.dp))
                    }
                    TeslaGridIconTile(
                        label = stringResource(R.string.short_flash),
                        active = headlightsLit,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = { onExecuteBleCommand("flash-lights", emptyMap()) },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.LightMode, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    }
                }

                // Expanded rows (Frunk, Trunk, Port, Wake / Windows Close, Honk, Sentry, Heating)
                AnimatedVisibility(visible = quickControlsExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_frunk),
                                active = closureState.frunkOpen,
                                enabled = activityStage == null,
                                activeColor = TeslaCrimson,
                                onClick = onFrunkWithBiometric,
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                FrunkIcon(tint = tint, modifier = Modifier.size(23.dp))
                            }
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_trunk),
                                active = closureState.trunkOpen,
                                enabled = activityStage == null,
                                activeColor = TeslaCrimson,
                                onClick = {
                                    if (closureState.trunkOpen) {
                                        onExecuteBleCommand("trunk-close", emptyMap())
                                    } else {
                                        onTrunkWithBiometric()
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                TrunkIcon(tint = tint, closedMode = false, modifier = Modifier.size(23.dp))
                            }
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_port),
                                active = closureState.chargePortOpen || isCharging,
                                enabled = activityStage == null,
                                activeColor = if (isCharging) EmeraldNominal else TeslaCrimson,
                                onClick = {
                                    val cmd = if (closureState.chargePortOpen) "charge-port-close" else "charge-port-open"
                                    onExecuteBleCommand(cmd, emptyMap())
                                },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                ChargePortIcon(tint = tint, modifier = Modifier.size(22.dp))
                            }
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_wake),
                                active = closureState.isAwake,
                                enabled = activityStage == null,
                                activeColor = EmeraldNominal,
                                onClick = onWakeVehicle,
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_win_close),
                                active = false,
                                enabled = activityStage == null,
                                onClick = { onExecuteBleCommand("windows-close", emptyMap()) },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                WindowIcon(tint = tint, vented = false, modifier = Modifier.size(22.dp))
                            }
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_honk),
                                active = false,
                                enabled = activityStage == null,
                                onClick = { onExecuteBleCommand("honk", emptyMap()) },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_sentry),
                                active = sentryOn,
                                enabled = activityStage == null,
                                activeColor = TeslaCrimson,
                                onClick = {
                                    onExecuteBleCommand("sentry-mode", mapOf("STATE" to if (sentryOn) "off" else "on"))
                                },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                Icon(Icons.Rounded.Shield, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                            TeslaGridIconTile(
                                label = stringResource(R.string.short_hazard),
                                active = false,
                                enabled = activityStage == null,
                                onClick = { onExecuteBleCommand("flash-lights", emptyMap()) },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }

                // Expand/Collapse handle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { quickControlsExpanded = !quickControlsExpanded }
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (quickControlsExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Interactive Top-Down Body Map (Frunk, Trunk, Lock, Charge Port & 4 TPMS wheels)
        TeslaVehicleSchematicCard(
            vin = vin,
            paintHex = paintHex,
            snapshot = vehicleSnapshot,
            telemetry = telemetry,
            locked = isLocked,
            frunkOpen = closureState.frunkOpen,
            trunkOpen = closureState.trunkOpen,
            chargePortOpen = closureState.chargePortOpen,
            isAsleep = vehicleSnapshot.isAsleep ?: !closureState.isAwake,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            interactive = true,
            onToggleLock = { if (isLocked) onUnlockWithBiometric() else onLock() },
            onToggleFrunk = onFrunkWithBiometric,
            onToggleTrunk = {
                if (closureState.trunkOpen) {
                    onExecuteBleCommand("trunk-close", emptyMap())
                } else {
                    onTrunkWithBiometric()
                }
            },
            onToggleChargePort = {
                val cmd = if (closureState.chargePortOpen) "charge-port-close" else "charge-port-open"
                onExecuteBleCommand(cmd, emptyMap())
            }
        )

        // Interactive Climate Quick Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.5f) else HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenClimate)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isClimateOn) EmeraldNominal.copy(alpha = 0.16f) else SurfaceElevated,
                    modifier = Modifier.size(44.dp)
                ) {
                    IconButton(
                        onClick = {
                            onExecuteBleCommand(if (isClimateOn) "climate-off" else "climate-on", emptyMap())
                        },
                        enabled = activityStage == null
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AcUnit,
                            contentDescription = null,
                            tint = if (isClimateOn) EmeraldNominal else TextPrimary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.climate_control_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        CommandConfirmationBadge(confirmationState, CommandDomainTag.CLIMATE)
                        CommandConfirmationBadge(confirmationState, CommandDomainTag.CLIMATE_TEMP)
                    }
                    val insideStr = vehicleSnapshot.insideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—"
                    val targetStr = vehicleSnapshot.driverTempSetting?.let { String.format(Locale.US, "%.1f°C", it) }
                    Text(
                        text = buildString {
                            append("${stringResource(R.string.cabin_temp_label)} $insideStr")
                            if (targetStr != null) append(" · → $targetStr")
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    UpdatedAgoText(updatedAtEpochMs = lastUpdatedEpochMs)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary)
            }
        }

        // Interactive Charging Quick Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, if (isCharging) EmeraldNominal.copy(alpha = 0.5f) else HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenCharging)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isCharging) EmeraldNominal.copy(alpha = 0.16f) else SurfaceElevated,
                    modifier = Modifier.size(44.dp)
                ) {
                    IconButton(
                        onClick = {
                            onExecuteBleCommand(if (isCharging) "charging-stop" else "charging-start", emptyMap())
                        },
                        enabled = activityStage == null
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = if (isCharging) EmeraldNominal else TextPrimary
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.charging_control_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        CommandConfirmationBadge(confirmationState, CommandDomainTag.CHARGING)
                    }
                    val pct = vehicleSnapshot.batteryLevel ?: telemetry?.battery
                    val limit = vehicleSnapshot.chargeLimit ?: telemetry?.charging?.limit
                    Text(
                        text = buildString {
                            append(if (pct != null) "$pct%" else "—%")
                            if (limit != null) append(" / $limit%")
                            if (liveAmps != null) append(" · ${liveAmps}A")
                            val kw = telemetry?.charging?.powerKw
                            if (kw != null && kw > 0.0) append(" · $kw kW")
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = if (isCharging) EmeraldNominal else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    UpdatedAgoText(updatedAtEpochMs = lastUpdatedEpochMs)
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = TextSecondary)
            }
        }

        // Location & Georgia EV Chargers Quick Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.35f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenLocationChargers)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = EmeraldNominal.copy(alpha = 0.16f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.EvStation,
                            contentDescription = null,
                            tint = EmeraldNominal,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.georgia_chargers_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.parked_location_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = EmeraldNominal)
            }
        }

        // Passive Phone-Key Proximity Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.passive_mode_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.passive_mode_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = passivePhoneKeyEnabled,
                        onCheckedChange = onTogglePassivePhoneKey,
                        colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                    )
                }
                if (currentRssi != null || !proximityStatus.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = listOfNotNull(
                            currentRssi?.let { "RSSI: $it dBm" },
                            proximityStatus
                        ).joinToString(" · "),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaCrimson
                    )
                }
            }
        }
    }
}
