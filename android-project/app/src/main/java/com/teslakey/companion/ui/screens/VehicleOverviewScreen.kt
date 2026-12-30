package com.teslakey.companion.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LocationOn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.CommandDomainTag
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.server.VehicleLocationRecord
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.ChargePortIcon
import com.teslakey.companion.ui.components.CommandConfirmationBadge
import com.teslakey.companion.ui.components.FrunkIcon
import com.teslakey.companion.ui.components.RemoteStartIcon
import com.teslakey.companion.ui.components.TeslaGridIconTile
import com.teslakey.companion.ui.components.TeslaHeroVehicleCard
import com.teslakey.companion.ui.components.TeslaVehicleSchematicCard
import com.teslakey.companion.ui.components.TrunkIcon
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

import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.theme.AmberWarning

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VehicleOverviewScreen(
    vin: String,
    modelId: String,
    paintHex: String,
    tpmsMinBar: Double = SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR,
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
    ventAutoCloseMinutes: Int = 0,
    ventAutoCloseDeadlineMs: Long? = null,
    onSetVentAutoCloseMinutes: (Int) -> Unit = {},
    onVentWithTimer: (Int) -> Unit = {},
    onCancelVentTimer: () -> Unit = {},
    remoteStartActive: Boolean = false,
    passivePhoneKeyEnabled: Boolean,
    quickControlsOrder: List<String> = SecurePrefsRepository.DEFAULT_QUICK_CONTROLS_ORDER,
    lastError: String?,
    currentRssi: Int?,
    proximityStatus: String?,
    vehicleLocation: VehicleLocationRecord? = null,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onUpdateQuickControlsOrder: (List<String>) -> Unit = {},
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onLock: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onTrunkWithBiometric: () -> Unit,
    onFrunkWithBiometric: () -> Unit,
    onRemoteStartWithBiometric: () -> Unit = {},
    onWakeVehicle: () -> Unit,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit,
    onTogglePassivePhoneKey: (Boolean) -> Unit,
    onOpenClimate: () -> Unit,
    onOpenCharging: () -> Unit,
    onOpenLocationChargers: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    val isLocked = closureState.locked
    val batteryPct = vehicleSnapshot.batteryLevel ?: telemetry?.battery
    val lowBattery = batteryPct != null && batteryPct < 20
    val isClimateOn = vehicleSnapshot.isClimateOn == true
    val isCharging = vehicleSnapshot.isCharging ?: (
        telemetry?.charging?.state.equals("Charging", ignoreCase = true) ||
            (telemetry?.charging?.powerKw ?: 0.0) > 0.0
    )
    val sentryOn = vehicleSnapshot.isSentryOn ?: telemetry?.sentry ?: false
    val gear = if (isCharging) "P" else (telemetry?.gear?.takeIf { it.isNotBlank() } ?: "P")
    val speedKmh = if (isCharging) 0.0 else (telemetry?.speed ?: 0.0)
    // Strictly monitor frunk, trunk, and charge port only (ignore windowsOpen); never alert while charging
    val openClosures = buildList {
        if (closureState.frunkOpen || telemetry?.frunkOpen == true) add(stringResource(R.string.short_frunk))
        if (closureState.trunkOpen || telemetry?.trunkOpen == true) add(stringResource(R.string.short_trunk))
        if (closureState.chargePortOpen || telemetry?.chargePortOpen == true) add(stringResource(R.string.short_port))
    }
    val showDriveSafetyAlert = !isCharging && (gear == "D" || speedKmh >= 3.0) && openClosures.isNotEmpty()
    val charge = vehicleSnapshot.charge
    val liveAmps = when {
        charge != null && charge.hasChargingAmps() && charge.chargingAmps > 0 -> charge.chargingAmps
        charge != null && charge.hasChargeCurrentRequest() && charge.chargeCurrentRequest > 0 -> charge.chargeCurrentRequest
        charge != null && charge.hasChargerActualCurrent() && charge.chargerActualCurrent > 0 -> charge.chargerActualCurrent
        else -> null
    }
    val modelPreset = VehicleModelPreset.resolve(modelId, vin)
    var quickControlsExpanded by rememberSaveable { mutableStateOf(false) }
    var isReorderMode by rememberSaveable { mutableStateOf(false) }
    var showVentTimerDialog by rememberSaveable { mutableStateOf(false) }
    var nowTickMs by androidx.compose.runtime.remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(ventAutoCloseDeadlineMs) {
        if (ventAutoCloseDeadlineMs == null) return@LaunchedEffect
        while (true) {
            nowTickMs = System.currentTimeMillis()
            if (nowTickMs >= ventAutoCloseDeadlineMs) break
            kotlinx.coroutines.delay(15_000L)
        }
    }
    val ventRemainingMin = ventAutoCloseDeadlineMs?.let { dl ->
        val remMs = (dl - nowTickMs).coerceAtLeast(0L)
        if (remMs <= 0L) null else ((remMs + 59_999L) / 60_000L).toInt()
    }
    val ventRemainingLabel = ventRemainingMin?.let { m ->
        if (m >= 60) {
            val h = m / 60
            val r = m % 60
            if (r > 0) "${h}სთ ${r}წთ" else "${h}სთ"
        } else {
            "${m}წთ"
        }
    }
    val orderedControlIds = SecurePrefsRepository.sanitizeQuickControlsOrder(quickControlsOrder)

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
            onOpenCharging = onOpenCharging
        )

        if (remoteStartActive) {
            Surface(
                color = EmeraldNominal.copy(alpha = 0.16f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RemoteStartIcon(tint = EmeraldNominal, modifier = Modifier.size(20.dp))
                    Text(
                        text = stringResource(R.string.remote_start_active_notice),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
            }
        }

        // Single-Slot Priority Alert Banner: Drive Safety Alert takes priority over Low Battery
        if (showDriveSafetyAlert) {
            val triggerLabel = if (gear == "D") "D" else "${speedKmh.toInt()} km/h"
            Surface(
                color = AmberWarning.copy(alpha = 0.16f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = AmberWarning,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.drive_safety_alert, triggerLabel, openClosures.joinToString(", ")),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
            }
        } else if (lowBattery) {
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

        // Tesla-Style Quick Controls: 5 pure icons collapsed; unclipped 3-column grid expanded; long-press reorder
        fun swapControl(fromIdx: Int, toIdx: Int) {
            if (fromIdx !in orderedControlIds.indices || toIdx !in orderedControlIds.indices) return
            val mutable = orderedControlIds.toMutableList()
            val item = mutable.removeAt(fromIdx)
            mutable.add(toIdx, item)
            onUpdateQuickControlsOrder(mutable)
        }

        @Composable
        fun QuickControlIconContent(id: String, tint: Color, sizeDp: Int) {
            val iconSize = sizeDp.dp
            when (id) {
                "doors" -> Icon(if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, tint = tint, modifier = Modifier.size(iconSize))
                "climate" -> Icon(Icons.Rounded.AcUnit, null, tint = tint, modifier = Modifier.size(iconSize))
                "frunk" -> FrunkIcon(tint = tint, modifier = Modifier.size(iconSize))
                "trunk" -> TrunkIcon(tint = tint, closedMode = false, modifier = Modifier.size(iconSize))
                "port" -> ChargePortIcon(tint = tint, modifier = Modifier.size(iconSize))
                "remote_start" -> RemoteStartIcon(tint = tint, modifier = Modifier.size(iconSize))
                "windows" -> WindowIcon(tint = tint, vented = vehicleSnapshot.areWindowsOpen == true, modifier = Modifier.size(iconSize))
                "mirrors" -> Icon(Icons.Rounded.Flip, null, tint = tint, modifier = Modifier.size(iconSize))
                "lights" -> Icon(Icons.Rounded.LightMode, null, tint = tint, modifier = Modifier.size(iconSize))
                "fog_lights" -> Icon(Icons.Rounded.Flare, null, tint = tint, modifier = Modifier.size(iconSize))
                "hazards" -> Icon(Icons.Rounded.WarningAmber, null, tint = tint, modifier = Modifier.size(iconSize))
                "sentry" -> Icon(Icons.Rounded.Shield, null, tint = tint, modifier = Modifier.size(iconSize))
                "honk" -> Icon(Icons.Rounded.VolumeUp, null, tint = tint, modifier = Modifier.size(iconSize))
                else -> Icon(Icons.Rounded.PowerSettingsNew, null, tint = tint, modifier = Modifier.size(iconSize))
            }
        }

        @Composable
        fun quickControlLabel(id: String): String = when (id) {
            "doors" -> stringResource(R.string.short_doors)
            "climate" -> stringResource(R.string.short_climate)
            "frunk" -> stringResource(R.string.short_frunk)
            "trunk" -> stringResource(R.string.short_trunk)
            "port" -> stringResource(R.string.short_port)
            "remote_start" -> stringResource(R.string.short_remote_start)
            "windows" -> if (ventRemainingLabel != null) "განიავ. · $ventRemainingLabel" else if (vehicleSnapshot.areWindowsOpen == true || (telemetry?.windowPositionPct ?: 0) > 0) "აწევა" else stringResource(R.string.short_vent)
            "mirrors" -> stringResource(R.string.short_mirrors)
            "lights" -> stringResource(R.string.short_flash)
            "fog_lights" -> stringResource(R.string.short_fog_lights)
            "hazards" -> stringResource(R.string.short_hazard)
            "sentry" -> stringResource(R.string.short_sentry)
            "honk" -> stringResource(R.string.short_honk)
            else -> stringResource(R.string.short_wake)
        }

        fun isControlActive(id: String): Boolean = when (id) {
            "doors" -> !isLocked
            "climate" -> isClimateOn
            "frunk" -> closureState.frunkOpen || telemetry?.frunkOpen == true
            "trunk" -> closureState.trunkOpen || telemetry?.trunkOpen == true
            "port" -> closureState.chargePortOpen || isCharging
            "remote_start" -> remoteStartActive
            "windows" -> vehicleSnapshot.areWindowsOpen == true || (telemetry?.windowPositionPct ?: 0) > 0 || ventRemainingLabel != null
            "mirrors" -> telemetry?.mirrorsFolded == true
            "lights" -> headlightsLit || telemetry?.headlightsOn == true
            "fog_lights" -> telemetry?.fogLightsOn == true
            "hazards" -> telemetry?.hazardsOn == true
            "sentry" -> sentryOn
            "wake" -> closureState.isAwake
            else -> false
        }

        fun activeAccent(id: String): Color = when (id) {
            "climate", "wake", "remote_start" -> EmeraldNominal
            "windows" -> S3xyCyan
            "port" -> if (isCharging) EmeraldNominal else TeslaCrimson
            "mirrors" -> S3xyCyan
            "hazards", "fog_lights" -> AmberWarning
            else -> TeslaCrimson
        }

        fun triggerControl(id: String) {
            if (activityStage != null) return
            when (id) {
                "doors" -> if (isLocked) onUnlockWithBiometric() else onLock()
                "climate" -> onExecuteBleCommand(if (isClimateOn) "climate-off" else "climate-on", emptyMap())
                "frunk" -> onFrunkWithBiometric()
                "trunk" -> if (closureState.trunkOpen) onExecuteBleCommand("trunk-close", emptyMap()) else onTrunkWithBiometric()
                "port" -> onExecuteBleCommand(if (closureState.chargePortOpen) "charge-port-close" else "charge-port-open", emptyMap())
                "remote_start" -> onRemoteStartWithBiometric()
                "windows" -> {
                    val windowsOpenNow = vehicleSnapshot.areWindowsOpen == true || (telemetry?.windowPositionPct ?: 0) > 0 || ventRemainingLabel != null
                    if (windowsOpenNow) {
                        onCancelVentTimer()
                        onExecuteBleCommand("windows-close", emptyMap())
                    } else {
                        onVentWithTimer(ventAutoCloseMinutes)
                    }
                }
                "mirrors" -> onExecuteBleCommand(if (telemetry?.mirrorsFolded == true) "mirrors-unfold" else "mirrors-fold", emptyMap())
                "lights" -> onExecuteBleCommand("flash-lights", emptyMap())
                "fog_lights" -> onExecuteBleCommand("fog-lights-toggle", emptyMap())
                "hazards" -> onExecuteBleCommand("hazards-toggle", emptyMap())
                "sentry" -> onExecuteBleCommand("sentry-mode", mapOf("STATE" to if (sentryOn) "off" else "on"))
                "honk" -> onExecuteBleCommand("honk", emptyMap())
                "wake" -> onWakeVehicle()
            }
        }

        // Preview-Matching Sleek Quick Controls (unboxed 5 crisp icon tiles collapsed; 3-column grid expanded; long-press reorder)
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isReorderMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.reorder_hint),
                        fontSize = 11.sp,
                        color = S3xyCyan,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Surface(
                        color = S3xyCyan.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { isReorderMode = false }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = S3xyCyan, modifier = Modifier.size(14.dp))
                            Text(stringResource(R.string.reorder_done), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = S3xyCyan)
                        }
                    }
                }
            }

            // Collapsed Mode: 5 Pure Icons directly on canvas matching Preview
            if (!quickControlsExpanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    orderedControlIds.take(5).forEachIndexed { idx, id ->
                        val active = isControlActive(id)
                        val accent = activeAccent(id)
                        Surface(
                            color = if (active) accent.copy(alpha = 0.16f) else SurfaceElevated,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(
                                width = 1.dp,
                                color = when {
                                    isReorderMode -> S3xyCyan.copy(alpha = 0.55f)
                                    active -> accent.copy(alpha = 0.65f)
                                    else -> HairlineBorder
                                }
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (isReorderMode) {
                                            swapControl(idx, (idx + 1) % orderedControlIds.size)
                                        } else {
                                            triggerControl(id)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (id == "windows" && !isReorderMode) {
                                            showVentTimerDialog = true
                                        } else {
                                            quickControlsExpanded = true
                                            isReorderMode = true
                                        }
                                    }
                                )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                QuickControlIconContent(
                                    id = id,
                                    tint = if (active) accent else TextPrimary,
                                    sizeDp = 21
                                )
                                if (id == "windows" && ventRemainingLabel != null) {
                                    Text(
                                        text = ventRemainingLabel,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = S3xyCyan,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(bottom = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Expanded Mode: 3-column grid with icons + FULL unclipped Georgian/English labels + reorder controls
            AnimatedVisibility(visible = quickControlsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    orderedControlIds.chunked(3).forEachIndexed { rowIdx, rowIds ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowIds.forEachIndexed { colIdx, id ->
                                val globalIdx = rowIdx * 3 + colIdx
                                val active = isControlActive(id)
                                val accent = activeAccent(id)
                                val inPrimaryFive = globalIdx < 5
                                Surface(
                                    color = if (active) accent.copy(alpha = 0.16f) else SurfaceElevated,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = when {
                                            isReorderMode && inPrimaryFive -> S3xyCyan.copy(alpha = 0.65f)
                                            isReorderMode -> HairlineBorder
                                            active -> accent.copy(alpha = 0.65f)
                                            else -> HairlineBorder
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .combinedClickable(
                                            onClick = {
                                                if (!isReorderMode) triggerControl(id)
                                            },
                                            onLongClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                if (id == "windows" && !isReorderMode) {
                                                    showVentTimerDialog = true
                                                } else {
                                                    isReorderMode = !isReorderMode
                                                }
                                            }
                                        )
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        QuickControlIconContent(
                                            id = id,
                                            tint = if (active) accent else TextPrimary,
                                            sizeDp = 20
                                        )
                                        Text(
                                            text = quickControlLabel(id),
                                            fontSize = 11.sp,
                                            lineHeight = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (active) accent else TextPrimary,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2
                                        )
                                        if (isReorderMode) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                IconButton(
                                                    onClick = { swapControl(globalIdx, globalIdx - 1) },
                                                    enabled = globalIdx > 0,
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(Icons.Rounded.ArrowBack, null, tint = if (globalIdx > 0) S3xyCyan else TextSecondary.copy(alpha = 0.3f), modifier = Modifier.size(14.dp))
                                                }
                                                Text(
                                                    text = "${globalIdx + 1}",
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp,
                                                    color = if (inPrimaryFive) S3xyCyan else TextSecondary
                                                )
                                                IconButton(
                                                    onClick = { swapControl(globalIdx, globalIdx + 1) },
                                                    enabled = globalIdx < orderedControlIds.lastIndex,
                                                    modifier = Modifier.size(24.dp)
                                                ) {
                                                    Icon(Icons.Rounded.ArrowForward, null, tint = if (globalIdx < orderedControlIds.lastIndex) S3xyCyan else TextSecondary.copy(alpha = 0.3f), modifier = Modifier.size(14.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            repeat(3 - rowIds.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            // Expand / Collapse Handle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        quickControlsExpanded = !quickControlsExpanded
                        if (!quickControlsExpanded) isReorderMode = false
                    }
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(if (quickControlsExpanded) R.string.hide_commands else R.string.more_commands),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(end = 4.dp)
                )
                Icon(
                    imageVector = if (quickControlsExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // Preview-Matching 2x2 Summary Grid — Row 1: Climate & Charging
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val insideStr = vehicleSnapshot.insideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—"
            val targetStr = vehicleSnapshot.driverTempSetting?.let { String.format(Locale.US, "%.1f°C", it) }
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.5f) else HairlineBorder),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenClimate)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.nav_climate),
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.AcUnit,
                            contentDescription = null,
                            tint = if (isClimateOn) EmeraldNominal else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = insideStr,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = if (isClimateOn && targetStr != null) "→ $targetStr" else stringResource(R.string.cabin_temp_label),
                        fontSize = 10.sp,
                        color = if (isClimateOn) EmeraldNominal else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val limit = vehicleSnapshot.chargeLimit ?: telemetry?.charging?.limit
            val kw = telemetry?.charging?.powerKw
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (isCharging) EmeraldNominal.copy(alpha = 0.5f) else HairlineBorder),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenCharging)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.nav_charging),
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = if (isCharging) EmeraldNominal else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = buildString {
                            append(if (limit != null) "$limit%" else (if (batteryPct != null) "$batteryPct%" else "—%"))
                            if (liveAmps != null) append(" / ${liveAmps}A")
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isCharging && kw != null && kw > 0.0) {
                            String.format(Locale.US, "%.1f kW", kw)
                        } else {
                            telemetry?.charging?.state?.takeIf { it.isNotBlank() } ?: stringResource(R.string.charging_control_title)
                        },
                        fontSize = 10.sp,
                        color = if (isCharging) EmeraldNominal else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Preview-Matching 2x2 Summary Grid — Row 2: Location & Georgia EV Chargers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val locAccent = when {
                vehicleLocation == null -> HairlineBorder
                vehicleLocation.source == "ble" -> EmeraldNominal.copy(alpha = 0.45f)
                else -> S3xyCyan.copy(alpha = 0.45f)
            }
            val locIconTint = when {
                vehicleLocation == null -> S3xyCyan
                vehicleLocation.source == "ble" -> EmeraldNominal
                else -> S3xyCyan
            }
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, locAccent),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenLocationChargers)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.nav_location_chargers),
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = locIconTint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = if (vehicleLocation != null) {
                            val nearest = findNearestGeorgiaRegion(vehicleLocation.lat, vehicleLocation.lng)
                            stringResource(nearest.first.labelRes)
                        } else {
                            stringResource(R.string.parked_location_title)
                        },
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (vehicleLocation != null) {
                            val src = stringResource(
                                if (vehicleLocation.source == "ble") {
                                    R.string.live_location_source_ble
                                } else {
                                    R.string.live_location_source_cloud
                                }
                            )
                            String.format(Locale.US, "%s · %.3f, %.3f", src, vehicleLocation.lat, vehicleLocation.lng)
                        } else {
                            "GPS · BLE"
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = if (vehicleLocation != null) locIconTint else TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                color = EmeraldNominal.copy(alpha = 0.08f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.35f)),
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(onClick = onOpenLocationChargers)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.georgia_chargers_title),
                            fontSize = 11.sp,
                            color = EmeraldNominal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = Icons.Rounded.EvStation,
                            contentDescription = null,
                            tint = EmeraldNominal,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Google Maps",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "CCS2 · Type 2",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
            tpmsMinBar = tpmsMinBar,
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

        // Passive Phone-Key Proximity Card
        val ctxForCoexist = androidx.compose.ui.platform.LocalContext.current
        val officialTeslaInstalled = androidx.compose.runtime.remember(ctxForCoexist) {
            com.teslakey.companion.ble.OfficialTeslaCoexistence.isOfficialTeslaAppInstalled(ctxForCoexist)
        }
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(
                1.dp,
                if (officialTeslaInstalled && passivePhoneKeyEnabled) AmberWarning.copy(alpha = 0.65f) else HairlineBorder
            )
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
                if (officialTeslaInstalled) {
                    Spacer(modifier = Modifier.height(8.dp))
                    val badgeColor = if (passivePhoneKeyEnabled) AmberWarning else EmeraldNominal
                    Surface(
                        color = badgeColor.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (passivePhoneKeyEnabled) {
                                "⚠️ ოფიციალური Tesla აპი დაყენებულია — ორივე BLE გასაღების ერთდროულმა მუშაობამ შეიძლება სიგნალიზაცია ჩართოს."
                            } else {
                                "🛡️ ოფიციალური Tesla აპი დაფიქსირდა — კარების ავტო-გაღება/ჩაკეტვა გათიშულია, ფონური ტელემეტრია მუშაობს უსაფრთხოდ."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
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

    if (showVentTimerDialog) {
        VentTimerSettingsDialog(
            selectedMinutes = ventAutoCloseMinutes,
            activeRemainingLabel = ventRemainingLabel,
            onSelectMinutes = { mins -> onSetVentAutoCloseMinutes(mins) },
            onVentNow = { mins ->
                onSetVentAutoCloseMinutes(mins)
                onVentWithTimer(mins)
                showVentTimerDialog = false
            },
            onCloseWindowsNow = {
                onCancelVentTimer()
                onExecuteBleCommand("windows-close", emptyMap())
                showVentTimerDialog = false
            },
            onDismiss = { showVentTimerDialog = false }
        )
    }
}

@Composable
private fun VentTimerSettingsDialog(
    selectedMinutes: Int,
    activeRemainingLabel: String?,
    onSelectMinutes: (Int) -> Unit,
    onVentNow: (Int) -> Unit,
    onCloseWindowsNow: () -> Unit,
    onDismiss: () -> Unit
) {
    val options = listOf(
        0 to "ხელით",
        5 to "5 წთ",
        10 to "10 წთ",
        15 to "15 წთ",
        20 to "20 წთ",
        30 to "30 წთ",
        60 to "1 სთ",
        120 to "2 სთ",
        180 to "3 სთ",
        240 to "4 სთ"
    )
    var picked by androidx.compose.runtime.remember(selectedMinutes) { mutableStateOf(selectedMinutes) }

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "🌬️ განიავების ტაიმერი",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                if (activeRemainingLabel != null) {
                    Text(
                        text = "აქტიური ტაიმერი: შუშები აიწევა $activeRemainingLabel-ში",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = S3xyCyan
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "აირჩიე დრო — განიავების შემდეგ 4-ვე შუშა ავტომატურად აიწევა უკან:",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                options.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        row.forEach { (mins, label) ->
                            val isSel = picked == mins
                            Surface(
                                color = if (isSel) S3xyCyan.copy(alpha = 0.22f) else SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (isSel) S3xyCyan else HairlineBorder),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        picked = mins
                                        onSelectMinutes(mins)
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) S3xyCyan else TextPrimary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        repeat(3 - row.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.material3.TextButton(onClick = onCloseWindowsNow) {
                    Text("⬆️ აწევა", color = TextPrimary, fontWeight = FontWeight.Bold)
                }
                androidx.compose.material3.Button(
                    onClick = { onVentNow(picked) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = S3xyCyan)
                ) {
                    Text("🌬️ განიავება", color = Color(0xFF05080D), fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) {
                Text("დახურვა", color = TextSecondary)
            }
        }
    )
}

