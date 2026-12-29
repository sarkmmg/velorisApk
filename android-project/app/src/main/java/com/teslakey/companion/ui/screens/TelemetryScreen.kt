package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.TeslaMediaUploadState
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.TeslaVehicleSchematicCard
import com.teslakey.companion.ui.components.VehicleVinDetailsCard
import com.teslakey.companion.ui.components.resolveBatteryLevelColor
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.VehicleSnapshot
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TelemetryScreen(
    vin: String,
    paintHex: String,
    tpmsMinBar: Double = SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR,
    telemetry: VehicleTelemetryPayload?,
    snapshot: VehicleSnapshot,
    closureState: VehicleClosureState,
    lastUpdatedEpochMs: Long?,
    isAsleep: Boolean,
    isSyncing: Boolean,
    errorMessage: String?,
    uploadState: TeslaMediaUploadState,
    onSyncNow: (wake: Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(R.string.telemetry_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val badgeText = when {
                    uploadState.lastSuccessEpochMs > 0L ->
                        stringResource(R.string.teslamedia_upload_ok)
                    else -> stringResource(R.string.ble_live_badge)
                }
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldNominal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Button(
                onClick = { onSyncNow(false) },
                enabled = !isSyncing,
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(40.dp)
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = TextPrimary
                    )
                } else {
                    Text(
                        text = stringResource(R.string.poll_now),
                        maxLines = 1,
                        softWrap = false,
                        fontSize = 13.sp
                    )
                }
            }
        }

        val decodedVinInfo = remember(vin) { VinUtils.parseVinInfo(vin) }

        // Visual Car Schematic right at top of Telemetry
        TeslaVehicleSchematicCard(
            vin = vin,
            paintHex = paintHex,
            snapshot = snapshot,
            telemetry = telemetry,
            locked = telemetry?.locked ?: closureState.locked,
            frunkOpen = snapshot.isFrunkOpen ?: closureState.frunkOpen,
            trunkOpen = snapshot.isTrunkOpen ?: closureState.trunkOpen,
            chargePortOpen = snapshot.isChargePortOpen ?: closureState.chargePortOpen,
            isAsleep = isAsleep,
            tpmsMinBar = tpmsMinBar,
            lastUpdatedEpochMs = lastUpdatedEpochMs,
            interactive = false
        )

        androidx.compose.runtime.LaunchedEffect(Unit) {
            com.teslakey.companion.ui.components.FeatureHighlightStore.markSeen(
                com.teslakey.companion.ui.components.FeatureHighlightStore.FEATURE_TELEMETRY_DECK
            )
        }

        if (decodedVinInfo != null) {
            VehicleVinDetailsCard(vinInfo = decodedVinInfo, telemetry = telemetry)
        }

        if (isAsleep) {
            Surface(
                color = AmberWarning.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.sleep_backoff_notice),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = { onSyncNow(true) },
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.fillMaxWidth().height(38.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.wake_and_sync),
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorMessage,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (telemetry != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.battery_label),
                    value = telemetry.battery?.let { "$it%" } ?: "—",
                    valueColor = resolveBatteryLevelColor(
                        batteryPct = telemetry.battery,
                        isCharging = snapshot.isCharging == true ||
                            telemetry.charging?.state.equals("Charging", ignoreCase = true)
                    ),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = stringResource(R.string.range_label),
                    value = telemetry.rangeKm?.let { "$it km" } ?: "—",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.cabin_temp_label),
                    value = telemetry.insideTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = stringResource(R.string.outside_temp_label),
                    value = telemetry.outsideTemp?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—",
                    modifier = Modifier.weight(1f)
                )
            }

            // Detailed Climate Telemetry
            val climate = snapshot.climate
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val climateOn = snapshot.isClimateOn ?: telemetry.climateOn ?: false
                    val targetC = snapshot.driverTempSetting?.roundToInt() ?: telemetry.targetTemp?.roundToInt()
                    val stateStr = stringResource(if (climateOn) R.string.state_on else R.string.state_off)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.climate_status_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (targetC != null) "$stateStr · $targetC°C" else stateStr,
                            fontFamily = FontFamily.Monospace,
                            color = if (climateOn) EmeraldNominal else TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (climate != null) {
                        val onStr = stringResource(R.string.state_on)
                        val offStr = stringResource(R.string.state_off)
                        val defrostText = "${stringResource(R.string.defrost_max)}: ${
                            if (climate.hasIsFrontDefrosterOn() && climate.isFrontDefrosterOn) onStr else offStr
                        }"
                        val wheelText = "${stringResource(R.string.wheel_heater)}: ${
                            if (climate.hasSteeringWheelHeater() && climate.steeringWheelHeater) onStr else offStr
                        }"
                        val fanText = if (climate.hasFanStatus()) " · ${climate.fanStatus}" else ""
                        Text(
                            text = "$defrostText · $wheelText$fanText",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Detailed Charging Telemetry
            val charge = snapshot.charge
            val ch = telemetry.charging
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.charging_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    val summary = listOfNotNull(
                        ch?.state,
                        ch?.powerKw?.let { "$it kW" },
                        ch?.minutesToFull?.let { "${it}m" },
                        ch?.limit?.let { "$it%" }
                    ).joinToString(" · ").ifEmpty { "—" }
                    Text(
                        text = summary,
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (charge != null) {
                        val volts = if (charge.hasChargerVoltage()) "${charge.chargerVoltage}V" else "—V"
                        val amps = if (charge.hasChargerActualCurrent()) "${charge.chargerActualCurrent}A"
                        else if (charge.hasChargeCurrentRequest()) "${charge.chargeCurrentRequest}A" else "—A"
                        val addedKwh = if (charge.hasChargeEnergyAdded()) String.format(Locale.US, "+%.1f kWh", charge.chargeEnergyAdded) else ""
                        val schedStr = if (charge.hasScheduledChargingStartTimeMinutes() && charge.hasScheduledChargingPending() && charge.scheduledChargingPending) {
                            val m = charge.scheduledChargingStartTimeMinutes
                            " · ${String.format(Locale.US, "%02d:%02d", m / 60, m % 60)}"
                        } else ""
                        Text(
                            text = "$volts · $amps ${if (addedKwh.isNotEmpty()) "· $addedKwh" else ""}$schedStr",
                            fontFamily = FontFamily.Monospace,
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Security & Closures
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.closures_status_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    val isLocked = telemetry.locked ?: closureState.locked
                    val lockText = stringResource(
                        if (isLocked) R.string.lock_state_locked else R.string.lock_state_unlocked
                    )
                    val frunkText = stringResource(
                        if (snapshot.isFrunkOpen == true || telemetry.frunkOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val trunkText = stringResource(
                        if (snapshot.isTrunkOpen == true || telemetry.trunkOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val chargePortText = stringResource(
                        if (snapshot.isChargePortOpen == true || telemetry.chargePortOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val windowsText = stringResource(
                        if (snapshot.areWindowsOpen == true || telemetry.windowsOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val sentryText = stringResource(
                        if (telemetry.sentry == true) R.string.state_on else R.string.state_off
                    )
                    Text(
                        text = "$lockText · ${stringResource(R.string.sentry_label)}: $sentryText",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${stringResource(R.string.frunk_label)}: $frunkText · ${stringResource(R.string.trunk_label)}: $trunkText",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "${stringResource(R.string.charge_port_label)}: $chargePortText · ${stringResource(R.string.windows_label)}: $windowsText",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${stringResource(R.string.odometer_label)}: ${telemetry.odometerKm?.let { "$it km" } ?: "—"}",
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Text(
                        text = "${stringResource(R.string.software_label)}: ${telemetry.software ?: "—"}",
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                    telemetry.softwareUpdate?.let { swu ->
                        val swVer = swu.version.orEmpty().trim()
                        val isNewVersion = swVer.isNotBlank() && swVer != telemetry.software.orEmpty().trim()
                        val pct = swu.installPct?.takeIf { it > 0 } ?: swu.downloadPct ?: 0
                        if (isNewVersion || pct > 0) {
                            Text(
                                text = "⬇️ განახლება ${swVer.ifBlank { "ახალი ვერსია" }}: $pct%",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldNominal
                            )
                        }
                    }
                    telemetry.batteryHealth?.let { bh ->
                        if (bh.healthPct != null) {
                            Text(
                                text = "💚 ბატარეის სიცოცხლე: ~${bh.healthPct}% (100% ≈ ${bh.estFullKm ?: "--"} კმ)",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = EmeraldNominal
                            )
                        }
                    }
                    if (telemetry.charging?.batteryHeaterOn == true || telemetry.charging?.preconditioning == true) {
                        Text(
                            text = "🔥 ბატარეის გათბობა / Preconditioning აქტიურია",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberWarning
                        )
                    }
                    telemetry.charging?.let { ch ->
                        if (ch.fastChargerPresent == true || (ch.powerKw ?: 0.0) > 0.2) {
                            val kind = if (ch.fastChargerPresent == true || (ch.powerKw ?: 0.0) >= 22.0) {
                                "⚡ ჩქარი DC${ch.fastChargerType?.let { " ($it)" } ?: ""}"
                            } else {
                                "🔌 ნელი AC${ch.chargerPhases?.let { " · ${it}P" } ?: ""}"
                            }
                            Text(
                                text = "$kind${ch.energyAddedKwh?.let { " · +${it} kWh" } ?: ""}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Fleet Extended Status Card (4 windows, seats/steering, modes, config, active route)
            val hasFleetDetails = telemetry.windows != null || telemetry.seats != null ||
                telemetry.modes != null || telemetry.config != null || telemetry.route != null
            if (hasFleetDetails) {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Fleet API · სრული სტატუსი და კომპლექტაცია",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        telemetry.windows?.let { w ->
                            fun wStr(b: Boolean?) = when (b) { true -> "ღია"; false -> "დახ."; null -> "—" }
                            Text(
                                text = "🪟 ფანჯრები: FL ${wStr(w.fl)} · FR ${wStr(w.fr)} · RL ${wStr(w.rl)} · RR ${wStr(w.rr)}",
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        telemetry.seats?.let { s ->
                            val parts = buildList {
                                s.fl?.takeIf { it > 0 }?.let { add("მძღ.$it") }
                                s.fr?.takeIf { it > 0 }?.let { add("მგზ.$it") }
                                s.rl?.takeIf { it > 0 }?.let { add("უ.მარცხ.$it") }
                                s.rc?.takeIf { it > 0 }?.let { add("უ.შუა$it") }
                                s.rr?.takeIf { it > 0 }?.let { add("უ.მარჯვ.$it") }
                                if (s.steeringWheel == true) add("საჭე🔥")
                            }
                            Text(
                                text = "🔥 გათბობა: ${if (parts.isEmpty()) "გამორთული" else parts.joinToString(" · ")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (parts.isEmpty()) TextSecondary else AmberWarning
                            )
                        }
                        telemetry.modes?.let { m ->
                            val mParts = buildList {
                                m.pinToDrive?.let { add("PIN: ${if (it) "ჩართ." else "გამორთ."}") }
                                m.valet?.let { add("Valet: ${if (it) "ჩართ." else "გამორთ."}") }
                                m.speedLimitActive?.let { add("ლიმიტი: ${if (it) "${m.speedLimitKmh ?: ""} კმ/სთ" else "გამორთ."}") }
                                m.climateKeeper?.takeIf { it.isNotBlank() && it != "off" }?.let { add("კლიმატი: $it") }
                                m.cabinOverheat?.takeIf { it.isNotBlank() }?.let { add("გადახურება: ${if (it == "Off") "გამორთ." else "ჩართ."}") }
                                m.dashcam?.takeIf { it.isNotBlank() }?.let { add("Dashcam: $it") }
                                if (m.inService == true) add("🔧 სერვისშია")
                            }
                            if (mParts.isNotEmpty()) {
                                Text(
                                    text = "🛡️ ${mParts.joinToString(" · ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        telemetry.config?.let { c ->
                            val modelPretty = if (!c.carType.isNullOrBlank()) com.teslakey.companion.ui.components.humanizeTeslaModel(c.carType, c.trim) else ""
                            val paintPretty = com.teslakey.companion.ui.components.humanizePaintName(c.exteriorColor)
                            val wheelPretty = com.teslakey.companion.ui.components.humanizeTeslaWheel(c.wheelType)
                            val apPretty = com.teslakey.companion.ui.components.humanizeAutopilot(c.driverAssist)
                            val cParts = buildList {
                                if (modelPretty.isNotBlank()) add(modelPretty)
                                if (paintPretty.isNotBlank()) add("ფერი: $paintPretty")
                                if (wheelPretty.isNotBlank()) add("დისკები: $wheelPretty")
                                if (apPretty.isNotBlank()) add(apPretty)
                            }
                            if (cParts.isNotEmpty()) {
                                Text(
                                    text = "🎨 ${cParts.joinToString(" · ")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        telemetry.route?.let { r ->
                            val rParts = buildList {
                                r.destination?.let { add("🧭 $it") }
                                r.kmToArrival?.let { add("${it.roundToInt()} km") }
                                r.minToArrival?.let { add("${it} წთ") }
                                r.energyAtArrival?.let { add("🔋 ჩასვლისას $it%") }
                                r.powerKw?.let { add("⚡ ${it} kW") }
                            }
                            if (rParts.isNotEmpty()) {
                                Text(
                                    text = rParts.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldNominal
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TextPrimary
) {
    Surface(
        modifier = modifier,
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = valueColor
            )
        }
    }
}
