package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tesla.generated.carserver.vehicle.Vehicle
import com.teslakey.companion.R
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.CommandDomainTag
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.ChargePortIcon
import com.teslakey.companion.ui.components.CommandConfirmationBadge
import com.teslakey.companion.ui.components.TeslaCircleIconButton
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.components.VehiclePaintViewProfile
import com.teslakey.companion.ui.components.rememberPaintedVehicleBitmap
import com.teslakey.companion.ui.components.resolveBatteryLevelColor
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
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ChargingScreen(
    modelPreset: VehicleModelPreset,
    paintHex: String = "#B8C0CA",
    vehicleSnapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    closureState: VehicleClosureState,
    lastUpdatedEpochMs: Long?,
    confirmationState: CommandConfirmationState?,
    activityStage: Stage?,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit,
    onOpenGeorgiaChargers: () -> Unit = {}
) {
    val charge = vehicleSnapshot.charge
    val isCharging = vehicleSnapshot.isCharging ?:
        telemetry?.charging?.state.equals("Charging", ignoreCase = true)
    val batteryPct = vehicleSnapshot.batteryLevel ?: telemetry?.battery
    val batteryColor = resolveBatteryLevelColor(batteryPct, isCharging)
    val lowBattery = batteryPct != null && batteryPct < 20
    val rangeKm = telemetry?.rangeKm
    val liveLimit = vehicleSnapshot.chargeLimit ?: telemetry?.charging?.limit ?: 80
    val maxAmps = charge?.takeIf { it.hasChargeCurrentRequestMax() && it.chargeCurrentRequestMax > 0 }
        ?.chargeCurrentRequestMax?.coerceIn(5, 80) ?: 48
    val liveAmps = when {
        charge != null && charge.hasChargingAmps() && charge.chargingAmps > 0 -> charge.chargingAmps
        charge != null && charge.hasChargeCurrentRequest() && charge.chargeCurrentRequest > 0 -> charge.chargeCurrentRequest
        charge != null && charge.hasChargerActualCurrent() && charge.chargerActualCurrent > 0 -> charge.chargerActualCurrent
        charge != null && charge.hasChargerPilotCurrent() && charge.chargerPilotCurrent > 0 -> charge.chargerPilotCurrent
        telemetry?.charging?.amps != null && telemetry.charging.amps > 0 -> telemetry.charging.amps
        else -> 16
    }.coerceIn(5, maxAmps)

    val liveSchedMins = charge?.takeIf { it.hasScheduledChargingStartTimeMinutes() }
        ?.scheduledChargingStartTimeMinutes ?: (23 * 60)
    val isScheduled = charge?.takeIf { it.hasScheduledChargingPending() }?.scheduledChargingPending == true ||
        (charge?.takeIf { it.hasScheduledChargingMode() }?.scheduledChargingMode ==
            Vehicle.ChargeState.ScheduledChargingMode.ScheduledChargingModeStartAt)

    var chargeLimitPct by rememberSaveable { mutableIntStateOf(liveLimit.coerceIn(50, 100)) }
    var chargeAmps by rememberSaveable { mutableIntStateOf(liveAmps) }
    var portHeaterOn by rememberSaveable { mutableStateOf(false) }
    var isDraggingLimit by remember { mutableStateOf(false) }
    var isDraggingAmps by remember { mutableStateOf(false) }
    var pendingAmpsStepper by remember { mutableStateOf<Int?>(null) }

    var scheduleHour by rememberSaveable { mutableIntStateOf((liveSchedMins / 60).coerceIn(0, 23)) }
    var scheduleMinute by rememberSaveable { mutableIntStateOf(((liveSchedMins % 60) / 15) * 15) }

    LaunchedEffect(charge, vehicleSnapshot.chargeLimit, telemetry?.charging?.limit, isDraggingLimit) {
        if (!isDraggingLimit) {
            (vehicleSnapshot.chargeLimit ?: telemetry?.charging?.limit)?.let {
                chargeLimitPct = it.coerceIn(50, 100)
            }
        }
    }
    LaunchedEffect(charge, telemetry?.charging?.amps, isDraggingAmps, pendingAmpsStepper) {
        if (!isDraggingAmps && pendingAmpsStepper == null) {
            val reported = when {
                charge != null && charge.hasChargingAmps() && charge.chargingAmps > 0 -> charge.chargingAmps
                charge != null && charge.hasChargeCurrentRequest() && charge.chargeCurrentRequest > 0 -> charge.chargeCurrentRequest
                charge != null && charge.hasChargerActualCurrent() && charge.chargerActualCurrent > 0 -> charge.chargerActualCurrent
                charge != null && charge.hasChargerPilotCurrent() && charge.chargerPilotCurrent > 0 -> charge.chargerPilotCurrent
                telemetry?.charging?.amps != null && telemetry.charging.amps > 0 -> telemetry.charging.amps
                else -> null
            }
            if (reported != null) {
                chargeAmps = reported.coerceIn(5, maxAmps)
            }
        }
        if (charge != null && charge.hasScheduledChargingStartTimeMinutes()) {
            val m = charge.scheduledChargingStartTimeMinutes
            scheduleHour = (m / 60).coerceIn(0, 23)
            scheduleMinute = ((m % 60) / 15) * 15
        }
    }

    LaunchedEffect(pendingAmpsStepper) {
        val target = pendingAmpsStepper ?: return@LaunchedEffect
        delay(600L)
        pendingAmpsStepper = null
        onExecuteBleCommand("charging-set-amps", mapOf("AMPS" to target.toString()))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Automatic Low Battery <= 20% Alert recommending Georgia EV Chargers
        if (lowBattery) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.16f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenGeorgiaChargers)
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

        // Model-Matched Studio Charging Hero + Directly Draggable White Charge-Limit Handle
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (isCharging) EmeraldNominal.copy(alpha = 0.5f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(172.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                ) {
                    val paintedCharging = rememberPaintedVehicleBitmap(
                        drawableRes = modelPreset.chargingDrawableRes,
                        paintHex = paintHex,
                        modelPreset = modelPreset,
                        profile = VehiclePaintViewProfile.CHARGING_REAR34
                    )
                    if (paintedCharging != null) {
                        Image(
                            bitmap = paintedCharging,
                            contentDescription = modelPreset.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Image(
                            painter = painterResource(id = modelPreset.chargingDrawableRes),
                            contentDescription = modelPreset.displayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
                    ) {
                        Text(
                            text = modelPreset.displayName,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (portHeaterOn) {
                        Surface(
                            color = AmberWarning.copy(alpha = 0.24f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.75f)),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Whatshot,
                                    contentDescription = null,
                                    tint = AmberWarning,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.port_heater_active),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AmberWarning
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = batteryColor,
                            modifier = Modifier.size(30.dp)
                        )
                        Column {
                            Text(
                                text = if (batteryPct != null) "$batteryPct%" else "—%",
                                style = MaterialTheme.typography.headlineMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (rangeKm != null && rangeKm > 0) "$rangeKm km" else "— km",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.charge_limit_label)}: $chargeLimitPct%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        val statusColor = if (isCharging) EmeraldNominal else TextSecondary
                        Surface(
                            color = statusColor.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = telemetry?.charging?.state ?: "—",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = statusColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        CommandConfirmationBadge(confirmationState, CommandDomainTag.CHARGING)
                    }
                }

                // Directly Draggable Battery Progress Bar with White Charge-Limit Handle (50%..100%)
                val fillFraction = ((batteryPct ?: 0) / 100f).coerceIn(0f, 1f)
                val limitFraction = (chargeLimitPct / 100f).coerceIn(0.5f, 1f)
                val density = LocalDensity.current

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val pct = ((offset.x / size.width.toFloat()) * 100f)
                                        .roundToInt()
                                        .coerceIn(50, 100)
                                    chargeLimitPct = pct
                                    onExecuteBleCommand(
                                        "charging-set-limit",
                                        mapOf("PERCENT" to pct.toString())
                                    )
                                }
                            }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { isDraggingLimit = true },
                                    onDragCancel = { isDraggingLimit = false },
                                    onDragEnd = {
                                        isDraggingLimit = false
                                        onExecuteBleCommand(
                                            "charging-set-limit",
                                            mapOf("PERCENT" to chargeLimitPct.toString())
                                        )
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val pct = ((change.position.x / size.width.toFloat()) * 100f)
                                            .roundToInt()
                                            .coerceIn(50, 100)
                                        chargeLimitPct = pct
                                    }
                                )
                            },
                        contentAlignment = Alignment.CenterStart
                    ) {
                        val barWidthPx = with(density) { maxWidth.toPx() }
                        val handleOffsetDp = with(density) {
                            ((barWidthPx * limitFraction) - 3.dp.toPx()).coerceAtLeast(0f).toDp()
                        }

                        // Base rail
                        Surface(
                            color = HairlineBorder,
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                        ) {}
                        // Soft target zone highlight
                        Surface(
                            color = Color.White.copy(alpha = 0.08f),
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier
                                .fillMaxWidth(limitFraction)
                                .height(14.dp)
                        ) {}
                        // Active battery fill
                        Surface(
                            color = batteryColor,
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier
                                .fillMaxWidth(fillFraction)
                                .height(14.dp)
                        ) {}
                        // Glowing Draggable White Limit Handle
                        Box(
                            modifier = Modifier
                                .offset(x = handleOffsetDp)
                                .width(6.dp)
                                .height(if (isDraggingLimit) 28.dp else 24.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.drag_limit_hint),
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "50% – 100%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                // 4 Electrical Telemetry Tiles
                val voltsStr = if (charge != null && charge.hasChargerVoltage()) "${charge.chargerVoltage}V" else "—V"
                val ampsReported = when {
                    charge != null && charge.hasChargerActualCurrent() -> "${charge.chargerActualCurrent}A"
                    charge != null && charge.hasChargingAmps() -> "${charge.chargingAmps}A"
                    charge != null && charge.hasChargeCurrentRequest() -> "${charge.chargeCurrentRequest}A"
                    else -> "—A"
                }
                val addedStr = if (charge != null && charge.hasChargeEnergyAdded()) {
                    String.format(Locale.US, "+%.1f kWh", charge.chargeEnergyAdded)
                } else "— kWh"
                val etaMins = telemetry?.charging?.minutesToFull ?: 0
                val etaStr = when {
                    etaMins >= 60 && etaMins % 60 > 0 -> stringResource(R.string.eta_hours_minutes, etaMins / 60, etaMins % 60)
                    etaMins >= 60 -> stringResource(R.string.eta_hours_only, etaMins / 60)
                    etaMins > 0 -> stringResource(R.string.eta_minutes_only, etaMins)
                    else -> "—"
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_voltage),
                        value = voltsStr,
                        modifier = Modifier.weight(1f)
                    )
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_current),
                        value = ampsReported,
                        modifier = Modifier.weight(1f)
                    )
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_added),
                        value = addedStr,
                        modifier = Modifier.weight(1f)
                    )
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_eta),
                        value = etaStr,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 4 Iconic Actions: Start / Stop / Charge Port / Charge Port Heater
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TeslaCircleIconButton(
                        label = stringResource(R.string.state_on),
                        active = isCharging,
                        enabled = activityStage == null,
                        activeColor = EmeraldNominal,
                        onClick = { onExecuteBleCommand("charging-start", emptyMap()) },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                    }
                    TeslaCircleIconButton(
                        label = stringResource(R.string.state_off),
                        active = false,
                        enabled = activityStage == null,
                        onClick = { onExecuteBleCommand("charging-stop", emptyMap()) },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.Stop, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                    }
                    TeslaCircleIconButton(
                        label = stringResource(R.string.short_port),
                        active = closureState.chargePortOpen,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = {
                            val cmd = if (closureState.chargePortOpen) "charge-port-close" else "charge-port-open"
                            onExecuteBleCommand(cmd, emptyMap())
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        ChargePortIcon(tint = tint, modifier = Modifier.size(22.dp))
                    }
                    TeslaCircleIconButton(
                        label = stringResource(R.string.short_port_heater),
                        active = portHeaterOn,
                        enabled = activityStage == null,
                        activeColor = AmberWarning,
                        onClick = {
                            val next = !portHeaterOn
                            portHeaterOn = next
                            onExecuteBleCommand(
                                "charge-port-heater",
                                mapOf("STATE" to if (next) "on" else "off")
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.Whatshot, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }

        // Georgia EV Chargers Quick-Access Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.4f)),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenGeorgiaChargers)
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
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.EvStation,
                            contentDescription = null,
                            tint = EmeraldNominal,
                            modifier = Modifier.size(20.dp)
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
                        text = stringResource(R.string.georgia_chargers_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = EmeraldNominal)
            }
        }

        // Charge Current (Amps) Slider Card (auto-send on release or 600ms stepper debounce)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.charge_amps_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val next = (chargeAmps - 1).coerceAtLeast(5)
                                chargeAmps = next
                                pendingAmpsStepper = next
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = null, tint = TextPrimary)
                        }
                        Text(
                            text = "${chargeAmps}A",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldNominal,
                            maxLines = 1,
                            softWrap = false
                        )
                        OutlinedButton(
                            onClick = {
                                val next = (chargeAmps + 1).coerceAtMost(maxAmps)
                                chargeAmps = next
                                pendingAmpsStepper = next
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = TextPrimary)
                        }
                    }
                }
                Slider(
                    value = chargeAmps.toFloat(),
                    onValueChange = {
                        isDraggingAmps = true
                        chargeAmps = it.roundToInt().coerceIn(5, maxAmps)
                    },
                    onValueChangeFinished = {
                        isDraggingAmps = false
                        onExecuteBleCommand("charging-set-amps", mapOf("AMPS" to chargeAmps.toString()))
                    },
                    valueRange = 5f..maxAmps.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = EmeraldNominal,
                        activeTrackColor = EmeraldNominal,
                        inactiveTrackColor = HairlineBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Scheduled Charging Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (isScheduled) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = if (isScheduled) EmeraldNominal else TextSecondary
                        )
                        Text(
                            text = stringResource(R.string.charge_schedule_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%02d:%02d", scheduleHour, scheduleMinute),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isScheduled) EmeraldNominal else TextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { scheduleHour = (scheduleHour + 23) % 24 },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("-1h", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { scheduleHour = (scheduleHour + 1) % 24 },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("+1h", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { scheduleMinute = (scheduleMinute + 15) % 60 },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("+15m", color = TextPrimary, fontSize = 12.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val timeStr = String.format(Locale.US, "%02d:%02d", scheduleHour, scheduleMinute)
                            onExecuteBleCommand("charging-schedule", mapOf("TIME" to timeStr))
                        },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = EmeraldNominal, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.charge_schedule_set),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onExecuteBleCommand("charging-schedule-cancel", emptyMap()) },
                        enabled = activityStage == null,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = TeslaCrimson, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.charge_schedule_cancel),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChargeMiniMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = ObsidianBackground,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                fontSize = 9.sp,
                color = TextSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
