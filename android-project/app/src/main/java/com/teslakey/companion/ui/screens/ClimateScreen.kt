package com.teslakey.companion.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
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
    val isClimateOn = vehicleSnapshot.isClimateOn ?: (telemetry?.climateOn == true)
    val defrostOn = vehicleSnapshot.isFrontDefrosterOn == true
    val bioweaponOn = vehicleSnapshot.isBioweaponOn == true
    val wheelHeatOn = vehicleSnapshot.isSteeringWheelHeaterOn == true

    val frontLeftLvl = vehicleSnapshot.seatHeaterLevel("front-left")
    val frontRightLvl = vehicleSnapshot.seatHeaterLevel("front-right")
    val rearLeftLvl = vehicleSnapshot.seatHeaterLevel("2nd-row-left")
    val rearCenterLvl = vehicleSnapshot.seatHeaterLevel("2nd-row-center")
    val rearRightLvl = vehicleSnapshot.seatHeaterLevel("2nd-row-right")

    val activeKeeper = vehicleSnapshot.climateKeeperType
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

    val insideTempValue = vehicleSnapshot.insideTempCelsius ?: telemetry?.insideTemp?.toFloat()
    val insideStr = insideTempValue?.let { String.format(Locale.US, "%.1f°C", it) } ?: "—"
    val outsideStr = vehicleSnapshot.outsideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: telemetry?.outsideTemp?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: "—"
    val isAirflowActive = isClimateOn || defrostOn
    val isHeatingFlow = defrostOn ||
        (insideTempValue != null && previewTempC > insideTempValue + 0.5f) ||
        (insideTempValue == null && previewTempC >= 21.5f)

    val animatedSteeringDeg by animateFloatAsState(
        targetValue = (telemetry?.steeringAngleDeg ?: 0.0).toFloat(),
        animationSpec = tween(320),
        label = "steeringWheelAngle"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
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
                // Header row: icon + title on left, confirmation pill on right (never collides with stepper)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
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
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    CommandConfirmationBadge(confirmationState, CommandDomainTag.CLIMATE_TEMP)
                }

                // Dedicated full-width stepper row so temperature & +/- buttons never wrap or clip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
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
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = null, tint = TextPrimary)
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f°C", previewTempC),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (confirmedTemp != null && abs(confirmedTemp - previewTempC) >= 0.35f) {
                            Text(
                                text = "BLE: ${String.format(Locale.US, "%.1f°C", confirmedTemp)}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val next = (previewTempC + 0.5f).coerceAtMost(28.0f)
                            val rounded = ((next * 2f).roundToInt() / 2f)
                            previewTempC = rounded
                            stepperPendingTemp = rounded
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = TextPrimary)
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

                // Power On / Off row with compact padding so Georgian labels fit cleanly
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
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AcUnit,
                            contentDescription = null,
                            tint = if (isClimateOn) ObsidianBackground else TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.state_on),
                            color = if (isClimateOn) ObsidianBackground else TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 5.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onExecuteBleCommand("climate-off", emptyMap()) },
                        enabled = activityStage == null,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (!isClimateOn) TeslaCrimson.copy(alpha = 0.7f) else HairlineBorder
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (!isClimateOn) TeslaCrimson.copy(alpha = 0.16f) else Color.Transparent
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            tint = if (!isClimateOn) TeslaCrimson else TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.state_off),
                            color = if (!isClimateOn) TextPrimary else TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (!isClimateOn) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 5.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                    Text(
                        text = insideStr,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            isAirflowActive && isHeatingFlow -> Color(0xFFFB923C)
                            isAirflowActive -> Color(0xFF38BDF8)
                            else -> TextSecondary
                        },
                        maxLines = 1,
                        softWrap = false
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
                        if (isAirflowActive) {
                            val airflowTransition = rememberInfiniteTransition(label = "cabinAirflow")
                            val flowPhase by airflowTransition.animateFloat(
                                initialValue = 0f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(durationMillis = 2200, easing = LinearEasing),
                                    repeatMode = RepeatMode.Restart
                                ),
                                label = "airflowDashPhase"
                            )
                            val thermalBreath by airflowTransition.animateFloat(
                                initialValue = 0.65f,
                                targetValue = 1f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "thermalBreath"
                            )

                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val w = size.width
                                val h = size.height
                                val glowPrimary = if (isHeatingFlow) Color(0xFFFF6B35) else Color(0xFF38BDF8)
                                val glowCore = if (isHeatingFlow) Color(0xFFFDE047) else Color(0xFFBAE6FD)
                                val auraTint = if (isHeatingFlow) TeslaCrimson else Color(0xFF0EA5E9)

                                // Soft atmospheric thermal cabin wash
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            auraTint.copy(alpha = 0.24f * thermalBreath),
                                            glowPrimary.copy(alpha = 0.08f * thermalBreath),
                                            Color.Transparent
                                        ),
                                        center = Offset(w * 0.5f, h * 0.48f),
                                        radius = w * 0.54f
                                    )
                                )

                                // Dashboard vent emitter bar glow
                                drawOval(
                                    brush = Brush.radialGradient(
                                        colors = listOf(
                                            glowPrimary.copy(alpha = 0.45f * thermalBreath),
                                            Color.Transparent
                                        ),
                                        center = Offset(w * 0.5f, h * 0.34f),
                                        radius = w * 0.28f
                                    ),
                                    topLeft = Offset(w * 0.24f, h * 0.29f),
                                    size = Size(w * 0.52f, h * 0.11f)
                                )

                                val dashLen = h * 0.095f
                                val gapLen = h * 0.065f
                                val cycleLen = dashLen + gapLen

                                fun drawAnimatedStream(
                                    path: Path,
                                    phaseShift: Float,
                                    alphaScale: Float = 1f
                                ) {
                                    val phase = -((flowPhase + phaseShift) % 1f) * cycleLen
                                    val effect = PathEffect.dashPathEffect(floatArrayOf(dashLen, gapLen), phase)
                                    val streamBrush = Brush.verticalGradient(
                                        colors = listOf(
                                            glowPrimary.copy(alpha = 0.15f * alphaScale),
                                            glowPrimary.copy(alpha = 0.72f * alphaScale),
                                            glowCore.copy(alpha = 0.88f * alphaScale),
                                            glowPrimary.copy(alpha = 0.10f * alphaScale)
                                        ),
                                        startY = h * 0.31f,
                                        endY = h * 0.77f
                                    )
                                    drawPath(
                                        path = path,
                                        brush = streamBrush,
                                        style = Stroke(
                                            width = 7.5f,
                                            cap = StrokeCap.Round,
                                            pathEffect = effect
                                        )
                                    )
                                    drawPath(
                                        path = path,
                                        color = glowCore.copy(alpha = 0.78f * alphaScale),
                                        style = Stroke(
                                            width = 2.4f,
                                            cap = StrokeCap.Round,
                                            pathEffect = effect
                                        )
                                    )
                                }

                                // 6 Symmetric curved HVAC airflow ribbons from front dashboard vents across front & rear seats
                                val streamSpecs = listOf(
                                    // Outer Left vent -> Driver side -> Rear left
                                    Triple(
                                        Path().apply {
                                            moveTo(w * 0.36f, h * 0.34f)
                                            cubicTo(w * 0.28f, h * 0.46f, w * 0.30f, h * 0.60f, w * 0.36f, h * 0.74f)
                                        },
                                        0.0f,
                                        0.92f
                                    ),
                                    // Inner Left vent -> Driver chest -> Rear left/center
                                    Triple(
                                        Path().apply {
                                            moveTo(w * 0.43f, h * 0.34f)
                                            cubicTo(w * 0.38f, h * 0.48f, w * 0.40f, h * 0.62f, w * 0.43f, h * 0.76f)
                                        },
                                        0.33f,
                                        1.0f
                                    ),
                                    // Center Left -> Center console -> Rear middle
                                    Triple(
                                        Path().apply {
                                            moveTo(w * 0.48f, h * 0.34f)
                                            cubicTo(w * 0.47f, h * 0.50f, w * 0.47f, h * 0.62f, w * 0.485f, h * 0.77f)
                                        },
                                        0.62f,
                                        0.78f
                                    ),
                                    // Center Right -> Center console -> Rear middle
                                    Triple(
                                        Path().apply {
                                            moveTo(w * 0.52f, h * 0.34f)
                                            cubicTo(w * 0.53f, h * 0.50f, w * 0.53f, h * 0.62f, w * 0.515f, h * 0.77f)
                                        },
                                        0.18f,
                                        0.78f
                                    ),
                                    // Inner Right vent -> Passenger -> Rear right
                                    Triple(
                                        Path().apply {
                                            moveTo(w * 0.57f, h * 0.34f)
                                            cubicTo(w * 0.62f, h * 0.48f, w * 0.60f, h * 0.62f, w * 0.57f, h * 0.76f)
                                        },
                                        0.48f,
                                        1.0f
                                    ),
                                    // Outer Right vent -> Passenger side -> Rear right
                                    Triple(
                                        Path().apply {
                                            moveTo(w * 0.64f, h * 0.34f)
                                            cubicTo(w * 0.72f, h * 0.46f, w * 0.70f, h * 0.60f, w * 0.64f, h * 0.74f)
                                        },
                                        0.78f,
                                        0.92f
                                    )
                                )
                                streamSpecs.forEach { (p, offsetPhase, alphaScale) ->
                                    drawAnimatedStream(p, offsetPhase, alphaScale)
                                }

                                // Front Windshield Max Defrost upward warm heat waves
                                if (defrostOn) {
                                    drawOval(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                Color(0xFFFF7A2F).copy(alpha = 0.42f * thermalBreath),
                                                Color.Transparent
                                            ),
                                            center = Offset(w * 0.5f, h * 0.27f),
                                            radius = w * 0.30f
                                        ),
                                        topLeft = Offset(w * 0.22f, h * 0.20f),
                                        size = Size(w * 0.56f, h * 0.14f)
                                    )
                                    val defDash = h * 0.045f
                                    val defGap = h * 0.035f
                                    val defPhase = -(flowPhase * (defDash + defGap))
                                    val defEffect = PathEffect.dashPathEffect(floatArrayOf(defDash, defGap), defPhase)
                                    listOf(0.38f, 0.46f, 0.54f, 0.62f).forEach { xFrac ->
                                        val wave = Path().apply {
                                            moveTo(w * xFrac, h * 0.33f)
                                            quadraticBezierTo(w * (xFrac + 0.015f), h * 0.28f, w * xFrac, h * 0.22f)
                                        }
                                        drawPath(
                                            path = wave,
                                            color = Color(0xFFFED7AA).copy(alpha = 0.85f),
                                            style = Stroke(width = 3.2f, cap = StrokeCap.Round, pathEffect = defEffect)
                                        )
                                    }
                                }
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
                                    val copArgs = when (key) {
                                        "off" -> mapOf("STATE" to "off", "FAN_ONLY" to "off")
                                        "no_ac" -> mapOf("STATE" to "on", "FAN_ONLY" to "on")
                                        else -> mapOf("STATE" to "on", "FAN_ONLY" to "off")
                                    }
                                    onExecuteBleCommand("cabin-overheat-protection", copArgs)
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

        // Smart Weekday & Time Climate Scheduler (temp + per-seat heaters + steering wheel + defrost)
        com.teslakey.companion.ui.components.SmartClimateScheduleCard()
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
