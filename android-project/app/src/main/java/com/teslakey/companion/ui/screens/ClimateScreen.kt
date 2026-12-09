package com.teslakey.companion.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AirlineSeatReclineNormal
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Thermostat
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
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
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.CommandConfirmationBadge
import com.teslakey.companion.ui.components.TeslaGridIconTile
import com.teslakey.companion.ui.components.UpdatedAgoText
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
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ClimateScreen(
    vehicleSnapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    lastUpdatedEpochMs: Long?,
    confirmationState: CommandConfirmationState?,
    activityStage: Stage?,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit
) {
    val climate = vehicleSnapshot.climate
    val isClimateOn = vehicleSnapshot.isClimateOn == true
    val defrostOn = climate?.takeIf { it.hasIsFrontDefrosterOn() }?.isFrontDefrosterOn == true
    val bioweaponOn = climate?.takeIf { it.hasBioweaponModeOn() }?.bioweaponModeOn == true
    val wheelHeatOn = climate?.takeIf { it.hasSteeringWheelHeater() }?.steeringWheelHeater == true

    val frontLeftLvl = climate?.takeIf { it.hasSeatHeaterLeft() }?.seatHeaterLeft ?: 0
    val frontRightLvl = climate?.takeIf { it.hasSeatHeaterRight() }?.seatHeaterRight ?: 0
    val rearLeftLvl = climate?.takeIf { it.hasSeatHeaterRearLeft() }?.seatHeaterRearLeft ?: 0
    val rearCenterLvl = climate?.takeIf { it.hasSeatHeaterRearCenter() }?.seatHeaterRearCenter ?: 0
    val rearRightLvl = climate?.takeIf { it.hasSeatHeaterRearRight() }?.seatHeaterRearRight ?: 0

    val activeKeeper = climate?.takeIf { it.hasClimateKeeperMode() }?.climateKeeperMode?.typeCase
    val confirmedTemp = vehicleSnapshot.driverTempSetting ?: telemetry?.targetTemp?.toFloat()
    val initialTemp = ((confirmedTemp ?: 21.5f) * 2f).roundToInt() / 2f

    var previewTempC by rememberSaveable { mutableFloatStateOf(initialTemp.coerceIn(15f, 28f)) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var stepperPendingTemp by remember { mutableStateOf<Float?>(null) }
    var overheatMode by rememberSaveable { mutableStateOf("on") }

    LaunchedEffect(confirmedTemp, isDraggingSlider, stepperPendingTemp) {
        if (!isDraggingSlider && stepperPendingTemp == null && confirmedTemp != null) {
            previewTempC = ((confirmedTemp * 2f).roundToInt() / 2f).coerceIn(15f, 28f)
        }
    }

    // 600ms debounce for - / + stepper adjustments (no Set/Apply button)
    LaunchedEffect(stepperPendingTemp) {
        val pending = stepperPendingTemp ?: return@LaunchedEffect
        delay(600L)
        stepperPendingTemp = null
        val formatted = String.format(Locale.US, "%.1f", pending)
        onExecuteBleCommand(
            "climate-set-temp",
            mapOf("TEMP" to formatted, "PASSENGER_TEMP" to formatted)
        )
    }

    val insideStr = vehicleSnapshot.insideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: telemetry?.insideTemp?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: "—"
    val outsideStr = vehicleSnapshot.outsideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: telemetry?.outsideTemp?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: "—"

    val animatedSteeringDeg by animateFloatAsState(
        targetValue = (telemetry?.steeringAngleDeg ?: 0.0).toFloat(),
        animationSpec = tween(320),
        label = "steeringWheelAngle"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Cabin & Outside Temperatures + updated timestamp
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cabin_temp_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = insideStr,
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (isClimateOn) EmeraldNominal else TextPrimary
                    )
                    UpdatedAgoText(updatedAtEpochMs = lastUpdatedEpochMs)
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.outside_temp_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = outsideStr,
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    UpdatedAgoText(updatedAtEpochMs = lastUpdatedEpochMs)
                }
            }
        }

        // Auto-Send Target Temperature Card (NO Set/Apply button)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Thermostat,
                                contentDescription = null,
                                tint = if (isClimateOn) EmeraldNominal else TextSecondary
                            )
                            Text(
                                text = stringResource(R.string.target_temp_label),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            CommandConfirmationBadge(confirmationState, CommandDomainTag.CLIMATE_TEMP)
                        }
                        if (confirmedTemp != null && abs(confirmedTemp - previewTempC) >= 0.35f) {
                            Text(
                                text = "BLE: ${String.format(Locale.US, "%.1f°C", confirmedTemp)}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                val next = (previewTempC - 0.5f).coerceAtLeast(15.0f)
                                val rounded = ((next * 2f).roundToInt() / 2f)
                                previewTempC = rounded
                                stepperPendingTemp = rounded
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = null, tint = TextPrimary)
                        }
                        Text(
                            text = String.format(Locale.US, "%.1f°C", previewTempC),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        OutlinedButton(
                            onClick = {
                                val next = (previewTempC + 0.5f).coerceAtMost(28.0f)
                                val rounded = ((next * 2f).roundToInt() / 2f)
                                previewTempC = rounded
                                stepperPendingTemp = rounded
                            },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, tint = TextPrimary)
                        }
                    }
                }

                Slider(
                    value = previewTempC,
                    onValueChange = { raw ->
                        isDraggingSlider = true
                        previewTempC = ((raw * 2f).roundToInt() / 2f).coerceIn(15f, 28f)
                    },
                    onValueChangeFinished = {
                        isDraggingSlider = false
                        val formatted = String.format(Locale.US, "%.1f", previewTempC)
                        onExecuteBleCommand(
                            "climate-set-temp",
                            mapOf("TEMP" to formatted, "PASSENGER_TEMP" to formatted)
                        )
                    },
                    valueRange = 15f..28f,
                    steps = 25,
                    colors = SliderDefaults.colors(
                        thumbColor = TeslaCrimson,
                        activeTrackColor = TeslaCrimson,
                        inactiveTrackColor = HairlineBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Power On / Off row with confirmation badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { onExecuteBleCommand("climate-on", emptyMap()) },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isClimateOn) EmeraldNominal else SurfaceElevated
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AcUnit,
                            contentDescription = null,
                            tint = if (isClimateOn) ObsidianBackground else TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.state_on),
                            color = if (isClimateOn) ObsidianBackground else TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onExecuteBleCommand("climate-off", emptyMap()) },
                        enabled = activityStage == null,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.state_off),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UpdatedAgoText(updatedAtEpochMs = lastUpdatedEpochMs)
                    CommandConfirmationBadge(confirmationState, CommandDomainTag.CLIMATE)
                }
            }
        }

        // Interactive Top-Down 5-Seat & Steering Wheel Cabin Heatmap Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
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
                    Text(
                        text = stringResource(R.string.cabin_zones_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = insideStr,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = if (isClimateOn) EmeraldNominal else TextSecondary
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Aspect-locked 3:4 Cabin Cutaway (240dp x 320dp) so rings sit dead-on every seat
                    val stageW = 240.dp
                    val stageH = 320.dp
                    Box(
                        modifier = Modifier
                            .width(stageW)
                            .height(stageH)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.vehicle_climate_cabin),
                            contentDescription = stringResource(R.string.cabin_zones_title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isClimateOn) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val auraColor = if (previewTempC >= 22.5f) TeslaCrimson else Color(0xFF38BDF8)
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(auraColor.copy(alpha = 0.22f), Color.Transparent),
                                        center = Offset(size.width * 0.5f, size.height * 0.42f),
                                        radius = size.width * 0.52f
                                    )
                                )
                            }
                        }

                        // Steering Wheel Ring (x = 38.5%, y = 38.5%) with generous 38dp touch box
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .offset(x = stageW * 0.385f - 19.dp, y = stageH * 0.385f - 19.dp)
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable(enabled = activityStage == null) {
                                    onExecuteBleCommand(
                                        "steering-wheel-heater",
                                        mapOf("STATE" to if (wheelHeatOn) "off" else "on")
                                    )
                                }
                        ) {
                            Surface(
                                color = if (wheelHeatOn) TeslaCrimson.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.65f),
                                shape = CircleShape,
                                border = BorderStroke(
                                    width = 1.2.dp,
                                    color = if (wheelHeatOn) TeslaCrimson else Color.White.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier.size(30.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Whatshot,
                                        contentDescription = stringResource(R.string.wheel_heater),
                                        tint = if (wheelHeatOn) Color(0xFFFCA5A5) else TextPrimary,
                                        modifier = Modifier
                                            .size(15.dp)
                                            .graphicsLayer { rotationZ = animatedSteeringDeg }
                                    )
                                }
                            }
                        }

                        // Front-Left (Driver) Seat Ring
                        CabinSeatBadge(
                            label = stringResource(R.string.seat_driver),
                            level = frontLeftLvl,
                            enabled = activityStage == null,
                            modifier = Modifier.offset(x = stageW * 0.38f - 19.dp, y = stageH * 0.535f - 19.dp),
                            onClick = {
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "front-left", "LEVEL" to nextSeatLevel(frontLeftLvl))
                                )
                            }
                        )
                        // Front-Right (Passenger) Seat Ring
                        CabinSeatBadge(
                            label = stringResource(R.string.seat_passenger),
                            level = frontRightLvl,
                            enabled = activityStage == null,
                            modifier = Modifier.offset(x = stageW * 0.62f - 19.dp, y = stageH * 0.535f - 19.dp),
                            onClick = {
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "front-right", "LEVEL" to nextSeatLevel(frontRightLvl))
                                )
                            }
                        )
                        // Rear-Left Seat Ring (dead-center on rear leather cushion at y = 70.5%)
                        CabinSeatBadge(
                            label = stringResource(R.string.seat_rear_left),
                            level = rearLeftLvl,
                            enabled = activityStage == null,
                            modifier = Modifier.offset(x = stageW * 0.365f - 19.dp, y = stageH * 0.705f - 19.dp),
                            onClick = {
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "2nd-row-left", "LEVEL" to nextSeatLevel(rearLeftLvl))
                                )
                            }
                        )
                        // Rear-Center Seat Ring (dead-center on rear middle cushion at y = 70.5%)
                        CabinSeatBadge(
                            label = stringResource(R.string.seat_rear_center),
                            level = rearCenterLvl,
                            enabled = activityStage == null,
                            modifier = Modifier.offset(x = stageW * 0.50f - 19.dp, y = stageH * 0.705f - 19.dp),
                            onClick = {
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "2nd-row-center", "LEVEL" to nextSeatLevel(rearCenterLvl))
                                )
                            }
                        )
                        // Rear-Right Seat Ring (dead-center on rear right cushion at y = 70.5%)
                        CabinSeatBadge(
                            label = stringResource(R.string.seat_rear_right),
                            level = rearRightLvl,
                            enabled = activityStage == null,
                            modifier = Modifier.offset(x = stageW * 0.635f - 19.dp, y = stageH * 0.705f - 19.dp),
                            onClick = {
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "2nd-row-right", "LEVEL" to nextSeatLevel(rearRightLvl))
                                )
                            }
                        )
                    }
                }
            }
        }

        // Defrost, Steering Wheel Heater & Bioweapon Defense
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TeslaGridIconTile(
                    label = stringResource(R.string.defrost_max),
                    active = defrostOn,
                    enabled = activityStage == null,
                    activeColor = TeslaCrimson,
                    onClick = {
                        onExecuteBleCommand(
                            "preconditioning-max",
                            mapOf("STATE" to if (defrostOn) "off" else "on")
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { tint ->
                    Icon(Icons.Rounded.Whatshot, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                }
                TeslaGridIconTile(
                    label = stringResource(R.string.wheel_heater),
                    active = wheelHeatOn,
                    enabled = activityStage == null,
                    activeColor = TeslaCrimson,
                    onClick = {
                        onExecuteBleCommand(
                            "steering-wheel-heater",
                            mapOf("STATE" to if (wheelHeatOn) "off" else "on")
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { tint ->
                    Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                }
                TeslaGridIconTile(
                    label = stringResource(R.string.bioweapon_defense),
                    active = bioweaponOn,
                    enabled = activityStage == null,
                    activeColor = EmeraldNominal,
                    onClick = {
                        onExecuteBleCommand(
                            "bioweapon-mode",
                            mapOf("STATE" to if (bioweaponOn) "off" else "on")
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { tint ->
                    Icon(Icons.Rounded.Air, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                }
            }
        }

        // Climate Keeper Modes (2x2 Icon Grid)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.climate_keeper_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                val modes = listOf(
                    KeeperSpec("off", R.string.keeper_off, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.OFF, Icons.Rounded.PowerSettingsNew),
                    KeeperSpec("on", R.string.keeper_keep, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.ON, Icons.Rounded.AcUnit),
                    KeeperSpec("dog", R.string.keeper_dog, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.DOG, Icons.Rounded.Pets),
                    KeeperSpec("camp", R.string.keeper_camp, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.PARTY, Icons.Rounded.NightsStay)
                )
                modes.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { spec ->
                            val selected = activeKeeper == spec.protoCase
                            TeslaGridIconTile(
                                label = stringResource(spec.labelRes),
                                active = selected,
                                enabled = activityStage == null,
                                activeColor = EmeraldNominal,
                                onClick = {
                                    onExecuteBleCommand("climate-keeper", mapOf("MODE" to spec.cmdMode))
                                },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                Icon(spec.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
        }

        // Cabin Overheat Protection Segmented Control (Off / No A/C / On)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.overheat_protection_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ObsidianBackground)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val options = listOf(
                        "off" to R.string.overheat_off,
                        "no_ac" to R.string.overheat_no_ac,
                        "on" to R.string.overheat_on
                    )
                    options.forEach { (key, labelRes) ->
                        val active = overheatMode == key
                        Surface(
                            color = if (active) SurfaceElevated else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            border = if (active) BorderStroke(1.dp, HairlineBorder) else null,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = activityStage == null) {
                                    overheatMode = key
                                    onExecuteBleCommand("cabin-overheat-protection", mapOf("MODE" to key))
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = stringResource(labelRes),
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) TextPrimary else TextSecondary,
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

private data class KeeperSpec(
    val cmdMode: String,
    val labelRes: Int,
    val protoCase: Vehicle.ClimateState.ClimateKeeperMode.TypeCase,
    val icon: ImageVector
)

@Composable
private fun CabinSeatBadge(
    label: String,
    level: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = level > 0
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Surface(
            color = if (active) TeslaCrimson.copy(alpha = 0.42f) else Color.Black.copy(alpha = 0.64f),
            shape = CircleShape,
            border = BorderStroke(
                width = 1.2.dp,
                color = if (active) TeslaCrimson else Color.White.copy(alpha = 0.28f)
            ),
            modifier = Modifier.size(30.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Whatshot,
                    contentDescription = label,
                    tint = if (active) Color(0xFFFCA5A5) else TextPrimary,
                    modifier = Modifier.size(13.dp)
                )
                if (active) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        repeat(3) { idx ->
                            Box(
                                modifier = Modifier
                                    .size(3.dp)
                                    .clip(CircleShape)
                                    .background(if (level > idx) Color(0xFFFCA5A5) else Color.White.copy(alpha = 0.25f))
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun nextSeatLevel(current: Int): String = when (current) {
    0 -> "low"
    1 -> "medium"
    2 -> "high"
    else -> "off"
}
