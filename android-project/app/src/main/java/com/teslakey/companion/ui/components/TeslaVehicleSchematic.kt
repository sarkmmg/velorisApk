package com.teslakey.companion.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.CommandDomainTag
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.VehicleSnapshot
import java.util.Locale

/**
 * Commander-inspired 3/4 Hero Vehicle Card with custom model + paint color, animated charging halo
 * and cable, illuminated headlights/taillights when active, battery + range + "updated Xs ago".
 */
@Composable
fun TeslaHeroVehicleCard(
    vin: String,
    modelPreset: VehicleModelPreset,
    paintHex: String,
    snapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    locked: Boolean,
    chargePortOpen: Boolean,
    headlightsLit: Boolean,
    isAsleep: Boolean,
    lastUpdatedEpochMs: Long?,
    confirmationState: CommandConfirmationState?,
    onOpenCustomize: (() -> Unit)? = null,
    onOpenCharging: () -> Unit,
    modifier: Modifier = Modifier
) {
    val batteryPct = snapshot.batteryLevel ?: telemetry?.battery
    val rangeKm = telemetry?.rangeKm
    val isCharging = snapshot.isCharging == true ||
        telemetry?.charging?.state.equals("Charging", ignoreCase = true) ||
        (telemetry?.charging?.powerKw ?: 0.0) > 0.0
    val batteryTint = resolveBatteryLevelColor(batteryPct, isCharging)
    val vinInfo = remember(vin) { VinUtils.parseVinInfo(vin) }
    var showVinDetailsDialog by remember { mutableStateOf(false) }
    val showHealthBlueDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_VEH_HEALTH)

    if (showVinDetailsDialog && vinInfo != null) {
        VehicleVinDetailsDialog(
            vinInfo = vinInfo,
            telemetry = telemetry,
            onDismiss = { showVinDetailsDialog = false }
        )
    }
    val gear = if (isCharging) "P" else (telemetry?.gear?.takeIf { it.isNotBlank() } ?: "P")
    val headlightsActive = headlightsLit || telemetry?.headlightsOn == true
    val fogLightsActive = telemetry?.fogLightsOn == true
    val taillightsActive = telemetry?.taillightsOn == true || headlightsActive
    val brakeActive = telemetry?.brakePressed == true
    val hazardsActive = telemetry?.hazardsOn == true
    val frunkOpen = snapshot.isFrunkOpen == true || telemetry?.frunkOpen == true
    val trunkOpen = snapshot.isTrunkOpen == true || telemetry?.trunkOpen == true
    val mirrorsFolded = telemetry?.mirrorsFolded == true
    val windowPct = (telemetry?.windowPositionPct ?: if (snapshot.areWindowsOpen == true) 25 else 0).coerceIn(0, 100)

    val animatedWindowFrac by animateFloatAsState(
        targetValue = windowPct / 100f,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "windowDrop"
    )
    val animatedFrunkLift by animateFloatAsState(
        targetValue = if (frunkOpen) 1f else 0f,
        animationSpec = tween(460, easing = FastOutSlowInEasing),
        label = "frunkLift"
    )
    val animatedTrunkLift by animateFloatAsState(
        targetValue = if (trunkOpen) 1f else 0f,
        animationSpec = tween(460, easing = FastOutSlowInEasing),
        label = "trunkLift"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "chargingHalo")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "haloPulse"
    )
    val hazardPulse by infiniteTransition.animateFloat(
        initialValue = 0.15f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(460, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "hazardPulse"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: Battery/Range + Inline Status on left; prominent Model title on top-right (VIN-detected, editable in Settings)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1.15f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.BatteryStd,
                            contentDescription = null,
                            tint = batteryTint,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = buildString {
                                append(if (batteryPct != null) "$batteryPct%" else "—%")
                                if (rangeKm != null) append(" · $rangeKm km")
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                            letterSpacing = (-0.2).sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible
                        )
                    }

                    val healthPct = telemetry?.batteryHealth?.healthPct
                    val activeAlerts = telemetry?.vehicleAlerts.orEmpty()
                    val showAlertsBlueDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_ALERTS)
                    if (healthPct != null || activeAlerts.isNotEmpty() || telemetry != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (healthPct != null) {
                                Surface(
                                    onClick = {
                                        FeatureHighlightStore.markSeen(
                                            FeatureHighlightStore.FEATURE_VEH_HEALTH,
                                            FeatureHighlightStore.FEATURE_ALERTS
                                        )
                                        if (vinInfo != null) showVinDetailsDialog = true
                                    },
                                    color = EmeraldNominal.copy(alpha = 0.13f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.35f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = "💚 ~$healthPct%",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = EmeraldNominal,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        TeslaBlueDot(visible = showHealthBlueDot, size = 5.dp)
                                    }
                                }
                            }
                            if (activeAlerts.isNotEmpty() || showAlertsBlueDot) {
                                val hasCrit = activeAlerts.any { it.severity == "critical" }
                                val alertTint = when {
                                    hasCrit -> TeslaCrimson
                                    activeAlerts.isNotEmpty() -> AmberWarning
                                    else -> S3xyCyan
                                }
                                Surface(
                                    onClick = {
                                        FeatureHighlightStore.markSeen(
                                            FeatureHighlightStore.FEATURE_VEH_HEALTH,
                                            FeatureHighlightStore.FEATURE_ALERTS
                                        )
                                        if (vinInfo != null) showVinDetailsDialog = true
                                    },
                                    color = alertTint.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, alertTint.copy(alpha = 0.40f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = if (activeAlerts.isNotEmpty()) "⚠️ ${activeAlerts.size}" else "⚠️ 0",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = alertTint,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                        TeslaBlueDot(visible = showAlertsBlueDot, size = 5.dp)
                                    }
                                }
                            }
                        }
                    }

                    // Dedicated inline status row (Gear · Lock · Wake) — decoupled so lock/unlock never shifts header text
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val gearColor = when (gear) {
                            "D" -> S3xyCyan
                            "R" -> TeslaCrimson
                            "N" -> AmberWarning
                            else -> TextSecondary
                        }
                        val lockColor = if (locked) TextSecondary else TeslaCrimson
                        val statusColor = if (isAsleep) AmberWarning else EmeraldNominal
                        Text(
                            text = gear,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.sp,
                            color = gearColor,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text("·", fontSize = 11.sp, color = TextSecondary)
                        Text(
                            text = stringResource(if (locked) R.string.lock_state_locked else R.string.lock_state_unlocked),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = lockColor,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text("·", fontSize = 11.sp, color = TextSecondary)
                        Text(
                            text = stringResource(if (isAsleep) R.string.state_asleep else R.string.state_awake),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = statusColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier
                        .weight(0.85f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = vinInfo != null) {
                            FeatureHighlightStore.markSeen(
                                FeatureHighlightStore.FEATURE_VEH_HEALTH,
                                FeatureHighlightStore.FEATURE_ALERTS
                            )
                            showVinDetailsDialog = true
                        }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        TeslaBlueDot(visible = showHealthBlueDot && telemetry?.batteryHealth?.healthPct == null, size = 7.dp)
                        Text(
                            text = modelPreset.displayName,
                            fontSize = 18.sp,
                            lineHeight = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (vinInfo != null) {
                        val subtitle = listOfNotNull(
                            vinInfo.modelYear?.toString(),
                            vinInfo.driveUnit?.substringBefore(" (")
                        ).joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = subtitle,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    color = S3xyCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = stringResource(R.string.vin_specs_title),
                                    tint = S3xyCyan.copy(alpha = 0.85f),
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Hero 3/4 Photorealistic Studio Vehicle Render with Body-Only Clearcoat Paint Shader
            val paintedHero = rememberPaintedVehicleBitmap(
                drawableRes = modelPreset.heroDrawableRes,
                paintHex = paintHex,
                modelPreset = modelPreset,
                profile = VehiclePaintViewProfile.HERO_34
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(198.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
            ) {
                if (paintedHero != null) {
                    Image(
                        bitmap = paintedHero,
                        contentDescription = modelPreset.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (isAsleep) 0.72f else 1f)
                    )
                } else {
                    Image(
                        painter = painterResource(id = modelPreset.heroDrawableRes),
                        contentDescription = modelPreset.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (isAsleep) 0.72f else 1f)
                    )
                }

                // Interactive Visual Effects Canvas (Charging Halo, Energy Cable, Headlight Beams, Port Glow)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height

                    // Seamless obsidian edge vignette
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.Transparent, ObsidianBackground.copy(alpha = 0.82f)),
                            center = Offset(w * 0.5f, h * 0.52f),
                            radius = w * 0.62f
                        )
                    )

                    // Ground charging orbital energy rings + glowing plugged cable
                    if (isCharging) {
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    EmeraldNominal.copy(alpha = 0.24f * pulse),
                                    Color.Transparent
                                ),
                                center = Offset(w * 0.50f, h * 0.84f),
                                radius = w * 0.45f
                            ),
                            topLeft = Offset(w * 0.05f, h * 0.68f),
                            size = Size(w * 0.90f, h * 0.28f)
                        )
                        drawOval(
                            color = EmeraldNominal.copy(alpha = 0.78f * pulse),
                            topLeft = Offset(w * 0.06f, h * 0.72f),
                            size = Size(w * 0.88f, h * 0.22f),
                            style = Stroke(width = 3.2f)
                        )
                        val portCenter = Offset(w * 0.87f, h * 0.46f)
                        val cable = Path().apply {
                            moveTo(portCenter.x, portCenter.y)
                            cubicTo(
                                w * 0.94f, h * 0.62f,
                                w * 0.90f, h * 0.86f,
                                w * 0.66f, h * 0.92f
                            )
                        }
                        drawPath(
                            path = cable,
                            color = EmeraldNominal.copy(alpha = 0.9f * pulse),
                            style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                        )
                        drawCircle(
                            color = EmeraldNominal,
                            radius = 8f * pulse,
                            center = portCenter
                        )
                    } else if (chargePortOpen) {
                        drawCircle(
                            color = AmberWarning.copy(alpha = 0.85f * pulse),
                            radius = 7f * pulse,
                            center = Offset(w * 0.87f, h * 0.46f)
                        )
                    }

                    // Volumetric dual-projector headlights + road reflection wash
                    if (headlightsActive) {
                        val leftBeam = Path().apply {
                            moveTo(w * 0.28f, h * 0.50f)
                            lineTo(0f, h * 0.24f)
                            lineTo(0f, h * 0.78f)
                            close()
                        }
                        drawPath(
                            path = leftBeam,
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color(0xFFF0F9FF).copy(alpha = 0.72f), Color(0xFFBAE6FD).copy(alpha = 0.24f), Color.Transparent),
                                startX = w * 0.28f,
                                endX = 0f
                            )
                        )
                        val rightBeam = Path().apply {
                            moveTo(w * 0.36f, h * 0.54f)
                            lineTo(w * 0.04f, h * 0.42f)
                            lineTo(w * 0.04f, h * 0.88f)
                            close()
                        }
                        drawPath(
                            path = rightBeam,
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.White.copy(alpha = 0.54f), Color.Transparent),
                                startX = w * 0.36f,
                                endX = w * 0.04f
                            )
                        )
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(Color(0xFFE0F2FE).copy(alpha = 0.28f), Color.Transparent),
                                center = Offset(w * 0.15f, h * 0.84f),
                                radius = w * 0.26f
                            ),
                            topLeft = Offset(0f, h * 0.70f),
                            size = Size(w * 0.42f, h * 0.24f)
                        )
                        drawCircle(Color.White.copy(alpha = 0.95f), radius = 6.5f, center = Offset(w * 0.28f, h * 0.50f))
                        drawCircle(Color.White.copy(alpha = 0.85f), radius = 5.5f, center = Offset(w * 0.36f, h * 0.54f))
                    }

                    // Wide front fog lights
                    if (fogLightsActive) {
                        val fogCone = Path().apply {
                            moveTo(w * 0.26f, h * 0.62f)
                            lineTo(0f, h * 0.58f)
                            lineTo(0f, h * 0.94f)
                            lineTo(w * 0.34f, h * 0.90f)
                            close()
                        }
                        drawPath(
                            path = fogCone,
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color(0xFFFDE68A).copy(alpha = 0.46f), Color.Transparent),
                                startX = w * 0.32f,
                                endX = 0f
                            )
                        )
                        drawCircle(Color(0xFFFEF08A), radius = 4.5f, center = Offset(w * 0.26f, h * 0.62f))
                        drawCircle(Color(0xFFFEF08A), radius = 4.5f, center = Offset(w * 0.35f, h * 0.65f))
                    }

                    // Taillight crimson LED blades & high-intensity brake lights + CHMSL + ground spill
                    if (taillightsActive || brakeActive) {
                        val tailAlpha = if (brakeActive) 0.96f else 0.58f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(TeslaCrimson.copy(alpha = tailAlpha), Color.Transparent),
                                center = Offset(w * 0.86f, h * 0.48f),
                                radius = if (brakeActive) 34f else 20f
                            ),
                            radius = if (brakeActive) 34f else 20f,
                            center = Offset(w * 0.86f, h * 0.48f)
                        )
                        if (brakeActive) {
                            // High-mount CHMSL center stop bar
                            drawLine(
                                color = Color(0xFFFF3B3F),
                                start = Offset(w * 0.68f, h * 0.33f),
                                end = Offset(w * 0.78f, h * 0.35f),
                                strokeWidth = 5.5f,
                                cap = StrokeCap.Round
                            )
                            // Red brake ground spill behind rear bumper
                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(TeslaCrimson.copy(alpha = 0.42f), Color.Transparent),
                                    center = Offset(w * 0.86f, h * 0.80f),
                                    radius = w * 0.22f
                                ),
                                topLeft = Offset(w * 0.66f, h * 0.68f),
                                size = Size(w * 0.32f, h * 0.22f)
                            )
                        }
                    }

                    // Pulsing amber hazards
                    if (hazardsActive) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(AmberWarning.copy(alpha = 0.92f * hazardPulse), Color.Transparent),
                                center = Offset(w * 0.27f, h * 0.52f),
                                radius = 24f
                            ),
                            radius = 24f,
                            center = Offset(w * 0.27f, h * 0.52f)
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(AmberWarning.copy(alpha = 0.92f * hazardPulse), Color.Transparent),
                                center = Offset(w * 0.85f, h * 0.49f),
                                radius = 22f
                            ),
                            radius = 22f,
                            center = Offset(w * 0.85f, h * 0.49f)
                        )
                    }

                    // Animated window glass lowering strip + subtle cyan glass edge
                    if (animatedWindowFrac > 0.02f) {
                        val dropH = h * 0.14f * animatedWindowFrac
                        drawRoundRect(
                            color = S3xyCyan.copy(alpha = 0.24f),
                            topLeft = Offset(w * 0.45f, h * 0.34f),
                            size = Size(w * 0.24f, dropH),
                            cornerRadius = CornerRadius(6f, 6f)
                        )
                        drawLine(
                            color = S3xyCyan.copy(alpha = 0.85f),
                            start = Offset(w * 0.45f, h * 0.34f + dropH),
                            end = Offset(w * 0.69f, h * 0.34f + dropH),
                            strokeWidth = 2.4f,
                            cap = StrokeCap.Round
                        )
                    }

                    // Frunk & Trunk hinged lift glow
                    if (animatedFrunkLift > 0.02f) {
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(AmberWarning.copy(alpha = 0.44f * animatedFrunkLift), Color.Transparent),
                                center = Offset(w * 0.31f, h * 0.45f),
                                radius = w * 0.16f
                            ),
                            topLeft = Offset(w * 0.16f, h * 0.36f - (8f * animatedFrunkLift)),
                            size = Size(w * 0.30f, h * 0.16f)
                        )
                    }
                    if (animatedTrunkLift > 0.02f) {
                        drawOval(
                            brush = Brush.radialGradient(
                                colors = listOf(TeslaCrimson.copy(alpha = 0.48f * animatedTrunkLift), Color.Transparent),
                                center = Offset(w * 0.82f, h * 0.40f),
                                radius = w * 0.16f
                            ),
                            topLeft = Offset(w * 0.68f, h * 0.30f - (10f * animatedTrunkLift)),
                            size = Size(w * 0.28f, h * 0.18f)
                        )
                    }

                    // Folded side mirror visual cue
                    if (mirrorsFolded) {
                        drawCircle(
                            color = S3xyCyan.copy(alpha = 0.78f),
                            radius = 5f,
                            center = Offset(w * 0.43f, h * 0.44f)
                        )
                    }
                }

                // Window drop % badge when lowered
                if (windowPct > 0) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = "${stringResource(R.string.windows_label)} $windowPct%",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = S3xyCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

            }

            // Live Charging Pill (clickable -> Charging Screen)
            if (isCharging) {
                val kw = telemetry?.charging?.powerKw ?: 0.0
                val etaMins = telemetry?.charging?.minutesToFull ?: 0
                val etaStr = when {
                    etaMins >= 60 && etaMins % 60 > 0 -> stringResource(R.string.eta_hours_minutes, etaMins / 60, etaMins % 60)
                    etaMins >= 60 -> stringResource(R.string.eta_hours_only, etaMins / 60)
                    etaMins > 0 -> stringResource(R.string.eta_minutes_only, etaMins)
                    else -> ""
                }
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(onClick = onOpenCharging)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = EmeraldNominal, modifier = Modifier.size(14.dp))
                        Text(
                            text = listOfNotNull(
                                batteryPct?.let { "$it%" },
                                String.format(Locale.US, "%.1f kW", kw),
                                etaStr.takeIf { it.isNotEmpty() }
                            ).joinToString(" · "),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Charge Port Open status banner pill (shown only when NOT actively charging, e.g. parked unplugged or in Drive)
            if (chargePortOpen && !isCharging) {
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenCharging)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(shape = CircleShape, color = AmberWarning, modifier = Modifier.size(7.dp)) {}
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(13.dp))
                        Text(
                            text = stringResource(R.string.charge_port_open_banner),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Show command confirmation badge only while confirming/confirmed (no "updated Xs ago" clutter)
            if (confirmationState != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CommandConfirmationBadge(
                        confirmation = confirmationState,
                        domain = CommandDomainTag.LOCKS
                    )
                }
            }
        }
    }
}

/**
 * Interactive Top-Down Body Map Card inspired by Commander: shows painted top-down silhouette,
 * open door/frunk/trunk indicators, 4 tire pressures (bar), and floating tappable badges directly
 * on Frunk, Lock/Unlock center, Charge Port, and Trunk.
 */
@Composable
fun TeslaVehicleSchematicCard(
    vin: String,
    paintHex: String = "#E4E4E7",
    snapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    locked: Boolean,
    frunkOpen: Boolean,
    trunkOpen: Boolean,
    chargePortOpen: Boolean,
    isAsleep: Boolean,
    tpmsMinBar: Double = 2.6,
    lastUpdatedEpochMs: Long? = null,
    interactive: Boolean = false,
    onToggleLock: (() -> Unit)? = null,
    onToggleFrunk: (() -> Unit)? = null,
    onToggleTrunk: (() -> Unit)? = null,
    onToggleChargePort: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val paintColor = VehiclePaints.colorFromHex(paintHex)
    val isCharging = snapshot.isCharging == true ||
        telemetry?.charging?.state.equals("Charging", ignoreCase = true)

    val closures = snapshot.closures
    val driverFrontDoorOpen = closures?.takeIf { it.hasDoorOpenDriverFront() }?.doorOpenDriverFront == true
    val passFrontDoorOpen = closures?.takeIf { it.hasDoorOpenPassengerFront() }?.doorOpenPassengerFront == true
    val driverRearDoorOpen = closures?.takeIf { it.hasDoorOpenDriverRear() }?.doorOpenDriverRear == true
    val passRearDoorOpen = closures?.takeIf { it.hasDoorOpenPassengerRear() }?.doorOpenPassengerRear == true
    val tires = telemetry?.tires

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, if (locked) HairlineBorder else TeslaCrimson.copy(alpha = 0.55f))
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
                    text = stringResource(R.string.top_down_controls_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Text(
                    text = "min ${String.format(Locale.US, "%.1f", tpmsMinBar)} bar",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .padding(horizontal = 6.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Left TPMS Column (FL / RL)
                Column(
                    modifier = Modifier
                        .width(68.dp)
                        .height(228.dp)
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    TirePressureReadout(label = "FL", valueBar = tires?.fl, minBar = tpmsMinBar)
                    TirePressureReadout(label = "RL", valueBar = tires?.rl, minBar = tpmsMinBar)
                }

                // Centered Aspect-Locked Flush Overhead Vehicle Stage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(228.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    val paintedTopDown = rememberPaintedVehicleBitmap(
                        drawableRes = R.drawable.vehicle_topdown_exterior,
                        paintHex = paintHex,
                        modelPreset = VehicleModelPreset.MODEL_Y,
                        profile = VehiclePaintViewProfile.OVERHEAD_TOPDOWN
                    )
                    if (paintedTopDown != null) {
                        Image(
                            bitmap = paintedTopDown,
                            contentDescription = stringResource(R.string.top_down_controls_title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(if (isAsleep) 0.72f else 1f)
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.vehicle_topdown_exterior),
                            contentDescription = stringResource(R.string.top_down_controls_title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(if (isAsleep) 0.72f else 1f)
                        )
                    }

                    // Live Closure / Door / Charge Port Telemetry Glow Overlay
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val bodyLeft = w * 0.22f
                        val bodyW = w * 0.56f

                        if (frunkOpen) {
                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(TeslaCrimson.copy(alpha = 0.52f), Color.Transparent),
                                    center = Offset(w * 0.5f, h * 0.14f),
                                    radius = w * 0.26f
                                ),
                                topLeft = Offset(w * 0.24f, h * 0.05f),
                                size = Size(w * 0.52f, h * 0.18f)
                            )
                        }
                        if (trunkOpen) {
                            drawOval(
                                brush = Brush.radialGradient(
                                    colors = listOf(TeslaCrimson.copy(alpha = 0.52f), Color.Transparent),
                                    center = Offset(w * 0.5f, h * 0.86f),
                                    radius = w * 0.26f
                                ),
                                topLeft = Offset(w * 0.24f, h * 0.76f),
                                size = Size(w * 0.52f, h * 0.18f)
                            )
                        }

                        if (driverFrontDoorOpen) {
                            drawLine(TeslaCrimson, Offset(bodyLeft, h * 0.35f), Offset(bodyLeft - w * 0.12f, h * 0.46f), 4.5f, cap = StrokeCap.Round)
                        }
                        if (passFrontDoorOpen) {
                            drawLine(TeslaCrimson, Offset(bodyLeft + bodyW, h * 0.35f), Offset(bodyLeft + bodyW + w * 0.12f, h * 0.46f), 4.5f, cap = StrokeCap.Round)
                        }
                        if (driverRearDoorOpen) {
                            drawLine(TeslaCrimson, Offset(bodyLeft, h * 0.52f), Offset(bodyLeft - w * 0.12f, h * 0.63f), 4.5f, cap = StrokeCap.Round)
                        }
                        if (passRearDoorOpen) {
                            drawLine(TeslaCrimson, Offset(bodyLeft + bodyW, h * 0.52f), Offset(bodyLeft + bodyW + w * 0.12f, h * 0.63f), 4.5f, cap = StrokeCap.Round)
                        }

                        // Overhead headlights, brake strip, hazards & window drop strips
                        if (telemetry?.headlightsOn == true) {
                            val coneL = Path().apply {
                                moveTo(w * 0.30f, h * 0.10f)
                                lineTo(w * 0.14f, 0f)
                                lineTo(w * 0.44f, 0f)
                                close()
                            }
                            val coneR = Path().apply {
                                moveTo(w * 0.70f, h * 0.10f)
                                lineTo(w * 0.56f, 0f)
                                lineTo(w * 0.86f, 0f)
                                close()
                            }
                            val beamBrush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.52f)),
                                startY = 0f,
                                endY = h * 0.11f
                            )
                            drawPath(coneL, beamBrush)
                            drawPath(coneR, beamBrush)
                        }
                        if (telemetry?.brakePressed == true || telemetry?.taillightsOn == true) {
                            val alpha = if (telemetry.brakePressed == true) 0.92f else 0.50f
                            drawLine(
                                color = TeslaCrimson.copy(alpha = alpha),
                                start = Offset(w * 0.28f, h * 0.92f),
                                end = Offset(w * 0.72f, h * 0.92f),
                                strokeWidth = if (telemetry.brakePressed == true) 6f else 3.5f,
                                cap = StrokeCap.Round
                            )
                        }
                        if (telemetry?.hazardsOn == true) {
                            listOf(
                                Offset(w * 0.25f, h * 0.10f),
                                Offset(w * 0.75f, h * 0.10f),
                                Offset(w * 0.25f, h * 0.91f),
                                Offset(w * 0.75f, h * 0.91f)
                            ).forEach { pt ->
                                drawCircle(AmberWarning.copy(alpha = 0.9f), radius = 5f, center = pt)
                            }
                        }
                        if ((telemetry?.windowPositionPct ?: 0) > 0) {
                            drawLine(S3xyCyan.copy(alpha = 0.82f), Offset(bodyLeft, h * 0.34f), Offset(bodyLeft, h * 0.64f), 3f, cap = StrokeCap.Round)
                            drawLine(S3xyCyan.copy(alpha = 0.82f), Offset(bodyLeft + bodyW, h * 0.34f), Offset(bodyLeft + bodyW, h * 0.64f), 3f, cap = StrokeCap.Round)
                        }
                        val steerDeg = telemetry?.steeringAngleDeg ?: 0.0
                        if (kotlin.math.abs(steerDeg) > 2.0) {
                            val dx = (steerDeg.toFloat().coerceIn(-35f, 35f) / 35f) * 9f
                            drawLine(S3xyCyan, Offset(bodyLeft - 3f - dx, h * 0.22f), Offset(bodyLeft - 3f + dx, h * 0.30f), 3.5f, cap = StrokeCap.Round)
                            drawLine(S3xyCyan, Offset(bodyLeft + bodyW + 3f - dx, h * 0.22f), Offset(bodyLeft + bodyW + 3f + dx, h * 0.30f), 3.5f, cap = StrokeCap.Round)
                        }
                    }

                    if (interactive) {
                        // Frunk mini pill at front hood
                        OverlayActionChip(
                            label = stringResource(R.string.short_frunk),
                            active = frunkOpen,
                            onClick = { onToggleFrunk?.invoke() },
                            modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
                        )
                        // Sleek Lock/Unlock glass circle centered on roof
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.72f),
                            border = BorderStroke(1.25.dp, if (locked) EmeraldNominal else TeslaCrimson),
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable { onToggleLock?.invoke() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                    contentDescription = stringResource(if (locked) R.string.short_unlock else R.string.short_lock),
                                    tint = if (locked) EmeraldNominal else TeslaCrimson,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        // Compact Charge Port icon at rear-left fender port
                        val portColor = when {
                            isCharging -> EmeraldNominal
                            chargePortOpen -> AmberWarning
                            else -> TextPrimary
                        }
                        Surface(
                            shape = CircleShape,
                            color = if (isCharging || chargePortOpen) portColor.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.76f),
                            border = BorderStroke(1.dp, if (isCharging || chargePortOpen) portColor else HairlineBorder),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 18.dp, bottom = 38.dp)
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { onToggleChargePort?.invoke() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = stringResource(R.string.short_port),
                                    tint = portColor,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        // Trunk mini pill at rear deck
                        OverlayActionChip(
                            label = stringResource(R.string.short_trunk),
                            active = trunkOpen,
                            onClick = { onToggleTrunk?.invoke() },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                        )
                    }
                }

                // Right TPMS Column (FR / RR)
                Column(
                    modifier = Modifier
                        .width(68.dp)
                        .height(228.dp)
                        .padding(vertical = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start
                ) {
                    TirePressureReadout(label = "FR", valueBar = tires?.fr, minBar = tpmsMinBar)
                    TirePressureReadout(label = "RR", valueBar = tires?.rr, minBar = tpmsMinBar)
                }
            }
        }
    }
}

@Composable
private fun OverlayActionChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = TeslaCrimson
) {
    Surface(
        color = if (active) activeColor.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.76f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (active) activeColor else HairlineBorder),
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) Color.White else TextPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun TirePressureReadout(label: String, valueBar: Double?, minBar: Double = 2.6) {
    val text = if (valueBar != null && valueBar > 0.1) String.format(Locale.US, "%.1f", valueBar) else "—"
    val lowPressure = valueBar != null && valueBar > 0.1 && valueBar < minBar
    Surface(
        color = if (lowPressure) AmberWarning.copy(alpha = 0.16f) else SurfaceElevated.copy(alpha = 0.85f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (lowPressure) AmberWarning.copy(alpha = 0.65f) else HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                fontSize = 9.sp,
                color = TextSecondary,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = text,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = if (lowPressure) AmberWarning else TextPrimary,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "bar",
                fontSize = 8.sp,
                color = TextSecondary,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
