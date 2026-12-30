package com.teslakey.companion.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.BatteryColorTier
import com.teslakey.companion.ble.VehicleVinInfo
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

/**
 * Resolves battery indicator color consistently across the entire app:
 * - 30..100% -> EmeraldNominal (Green)
 * - 20..29%  -> AmberWarning (Orange)
 * - 0..19%   -> TeslaCrimson (Red, always)
 */
fun resolveBatteryLevelColor(batteryPct: Int?, isCharging: Boolean = false): Color {
    return when (VinUtils.classifyBatteryColorTier(batteryPct)) {
        BatteryColorTier.CRITICAL_RED -> TeslaCrimson
        BatteryColorTier.LOW_AMBER -> AmberWarning
        BatteryColorTier.HEALTHY_GREEN -> EmeraldNominal
        BatteryColorTier.UNKNOWN -> if (isCharging) EmeraldNominal else TextSecondary
    }
}

enum class VehicleModelPreset(
    val id: String,
    val displayName: String,
    @DrawableRes val heroDrawableRes: Int,
    @DrawableRes val chargingDrawableRes: Int
) {
    MODEL_Y("modely", "Model Y", R.drawable.vehicle_model_y, R.drawable.vehicle_charging_hero),
    MODEL_Y_JUNIPER("modely_juniper", "Model Y Juniper", R.drawable.vehicle_model_y, R.drawable.vehicle_charging_hero),
    MODEL_3("model3", "Model 3", R.drawable.vehicle_model_3, R.drawable.vehicle_charging_model_3),
    MODEL_S("models", "Model S", R.drawable.vehicle_model_s, R.drawable.vehicle_charging_model_s),
    MODEL_X("modelx", "Model X", R.drawable.vehicle_model_x, R.drawable.vehicle_charging_model_x),
    CYBERTRUCK("cybertruck", "Cybertruck", R.drawable.vehicle_cybertruck, R.drawable.vehicle_charging_cybertruck),
    ROADSTER("roadster", "Roadster", R.drawable.vehicle_roadster, R.drawable.vehicle_charging_roadster);

    companion object {
        fun normalizeModelId(raw: String): String {
            return when (raw.trim().lowercase()) {
                "model_y", "modely" -> MODEL_Y.id
                "model_y_juniper", "modely_juniper" -> MODEL_Y_JUNIPER.id
                "model_3", "model3" -> MODEL_3.id
                "model_s", "models" -> MODEL_S.id
                "model_x", "modelx" -> MODEL_X.id
                "cybertruck" -> CYBERTRUCK.id
                "roadster" -> ROADSTER.id
                else -> raw.trim().lowercase()
            }
        }

        /**
         * Automatically detects the Tesla model from a valid 17-character Tesla VIN.
         * Returns `null` if the VIN is empty, invalid, or not a recognized Tesla model
         * (allowing manual model selection as a fallback).
         */
        fun fromVin(vin: String): VehicleModelPreset? {
            val info = VinUtils.parseVinInfo(vin) ?: return null
            if (!info.isKnownTeslaModel) return null
            return when (info.modelCode) {
                'Y' -> if ((info.modelYear ?: 0) >= 2025) MODEL_Y_JUNIPER else MODEL_Y
                '3' -> MODEL_3
                'S' -> MODEL_S
                'X' -> MODEL_X
                'C' -> CYBERTRUCK
                'R' -> ROADSTER
                else -> null
            }
        }

        /**
         * Resolves the vehicle model preset:
         * 1. Automatic VIN detection always takes priority when VIN is recognized.
         * 2. Falls back to the manually selected `savedModelId` only if VIN cannot be decoded.
         */
        fun resolve(savedModelId: String, vin: String): VehicleModelPreset {
            fromVin(vin)?.let { return it }
            val normalized = normalizeModelId(savedModelId)
            entries.firstOrNull { it.id == normalized }?.let { return it }
            return MODEL_Y
        }
    }
}

data class VehiclePaintPreset(val hex: String, val label: String, val color: Color)

object VehiclePaints {
    val ALL = listOf(
        VehiclePaintPreset("#E4E4E7", "Pearl White", Color(0xFFE4E4E7)),
        VehiclePaintPreset("#B8C0CA", "Quicksilver", Color(0xFFB8C0CA)),
        VehiclePaintPreset("#525866", "Stealth Grey", Color(0xFF525866)),
        VehiclePaintPreset("#1E2028", "Solid Black", Color(0xFF1E2028)),
        VehiclePaintPreset("#1D4ED8", "Deep Blue", Color(0xFF1D4ED8)),
        VehiclePaintPreset("#B91C1C", "Ultra Red", Color(0xFFB91C1C))
    )

    fun colorFromHex(hex: String): Color {
        return ALL.firstOrNull { it.hex.equals(hex, ignoreCase = true) }?.color
            ?: runCatching { Color(android.graphics.Color.parseColor(hex)) }
                .getOrElse { Color(0xFFE4E4E7) }
    }

    fun colorForHex(hex: String): Color = colorFromHex(hex)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VehicleAppearanceSheet(
    vin: String = "",
    selectedModel: VehicleModelPreset,
    selectedPaintHex: String,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onDismiss: () -> Unit
) {
    val vinInfo = VinUtils.parseVinInfo(vin)
    val autoDetectedModel = VehicleModelPreset.fromVin(vin)
    val effectiveModel = autoDetectedModel ?: selectedModel

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.customize_vehicle),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            if (autoDetectedModel != null && vinInfo != null) {
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = EmeraldNominal,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(R.string.vin_specs_auto_detected),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldNominal
                            )
                        }
                        Text(
                            text = vinInfo.shortTitle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (vinInfo.compactSpecs.isNotBlank()) {
                            Text(
                                text = vinInfo.compactSpecs,
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.vin_specs_manual_fallback),
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        VehicleModelPreset.entries.forEach { preset ->
                            val active = preset == effectiveModel
                            Surface(
                                color = if (active) TeslaCrimson.copy(alpha = 0.2f) else SurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, if (active) TeslaCrimson else HairlineBorder),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectAppearance(preset.id, selectedPaintHex) }
                            ) {
                                Text(
                                    text = preset.displayName,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = TextPrimary,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = stringResource(R.string.vehicle_paint_label),
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                VehiclePaints.ALL.forEach { paint ->
                    val selected = paint.hex.equals(selectedPaintHex, ignoreCase = true)
                    Surface(
                        shape = CircleShape,
                        border = BorderStroke(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) TeslaCrimson else HairlineBorder
                        ),
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .clickable { onSelectAppearance(effectiveModel.id, paint.hex) }
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(4.dp)
                                .clip(CircleShape)
                                .background(paint.color)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text(stringResource(R.string.done_action), fontWeight = FontWeight.SemiBold)
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

/**
 * Full Decoded Vehicle Specification Card built directly from the 17-character Tesla VIN.
 * Shown in Telemetry & Settings screens (and inside [VehicleVinDetailsDialog] when tapping the hero title).
 */
fun humanizeTeslaModel(carType: String?, trim: String?): String {
    val ct = carType.orEmpty().lowercase()
    val tr = trim.orEmpty().lowercase()
    val model = when {
        "modely" in ct -> "Tesla Model Y"
        "model3" in ct -> "Tesla Model 3"
        "models" in ct -> "Tesla Model S"
        "modelx" in ct -> "Tesla Model X"
        "cybertruck" in ct -> "Tesla Cybertruck"
        !carType.isNullOrBlank() -> carType
        else -> "Tesla"
    }
    val trimLabel = when {
        "plaid" in tr -> "Plaid (Tri Motor AWD)"
        tr.startsWith("p") || "perf" in tr -> "Performance (Dual Motor AWD)"
        tr.endsWith("d") || "awd" in tr || "74" in tr -> "Long Range (Dual Motor AWD)"
        "50" in tr || "rwd" in tr -> "Standard Range (RWD)"
        else -> ""
    }
    return if (trimLabel.isNotBlank()) "$model $trimLabel" else model
}

fun humanizeTeslaWheel(raw: String?): String {
    val s = raw.orEmpty().trim()
    if (s.isBlank()) return ""
    val l = s.lowercase()
    val isDark = "black" in l || "dark" in l || "satin" in l || "matte" in l || "uber" in l || "induction" in l || "arachnid" in l
    val finish = if (isDark) " (შავი)" else ""
    return when {
        "uberturbine" in l -> if ("20" in l) "20\" Überturbine$finish" else "21\" Überturbine$finish"
        "induction" in l -> "20\" Induction$finish"
        "apollo" in l || "gemini" in l -> "19\" Gemini$finish"
        "photon" in l -> "18\" Photon$finish"
        "nova" in l -> "19\" Nova$finish"
        "pinwheel" in l || "aero" in l -> "18\" Aero$finish"
        "stiletto" in l || "sport" in l -> "19\" Sport$finish"
        "arachnid" in l -> "21\" Arachnid$finish"
        "tempest" in l -> "19\" Tempest$finish"
        "turbine" in l -> "21\" Turbine$finish"
        else -> s.replace(Regex("([a-z])([A-Z])"), "$1 $2")
    }
}

fun humanizeAutopilot(raw: String?): String {
    val l = raw.orEmpty().lowercase()
    return when {
        l.isBlank() -> ""
        "ap4" in l || "hw4" in l || "ai4" in l -> "Autopilot HW4 (მე-4 თაობა · FSD)"
        "ap3" in l || "hw3" in l -> "Autopilot HW3 (მე-3 თაობა · FSD კომპიუტერი)"
        "ap25" in l || "ap2.5" in l -> "Autopilot HW2.5"
        "ap2" in l -> "Autopilot HW2"
        "ap1" in l -> "Autopilot HW1"
        else -> raw.orEmpty()
    }
}

fun humanizeInterior(raw: String?): String {
    val l = raw.orEmpty().lowercase()
    return when {
        l.isBlank() -> ""
        "black" in l && "white" in l -> "შავ-თეთრი პრემიუმ სალონი"
        "white" in l -> "თეთრი პრემიუმ სალონი"
        "cream" in l || "tan" in l -> "კრემისფერი პრემიუმ სალონი"
        "black" in l -> "შავი პრემიუმ სალონი"
        else -> raw.orEmpty()
    }
}

fun humanizePaintName(raw: String?): String = when (raw?.trim()) {
    "PearlWhite", "PearlWhiteMultiCoat" -> "Pearl White (მარგალიტის თეთრი)"
    "SolidBlack" -> "Solid Black (შავი)"
    "MidnightSilver", "MidnightSilverMetallic" -> "Midnight Silver (მუქი ვერცხლისფერი)"
    "StealthGrey" -> "Stealth Grey (ნაცრისფერი)"
    "DeepBlue", "DeepBlueMetallic" -> "Deep Blue (მუქი ლურჯი)"
    "RedMultiCoat" -> "Red Multi-Coat (წითელი)"
    "UltraRed" -> "Ultra Red (ულტრა წითელი)"
    "Quicksilver" -> "Quicksilver (ვერცხლისფერი)"
    "MidnightCherryRed" -> "Midnight Cherry (ალუბლისფერი)"
    null, "" -> ""
    else -> raw.trim()
}

@Composable
fun VehicleVinDetailsCard(
    vinInfo: VehicleVinInfo,
    telemetry: VehicleTelemetryPayload? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier.fillMaxWidth()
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DirectionsCar,
                        contentDescription = null,
                        tint = S3xyCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.vin_specs_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (vinInfo.isKnownTeslaModel) {
                    Surface(
                        color = EmeraldNominal.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = vinInfo.shortTitle,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldNominal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            VehicleVinSpecsRows(vinInfo = vinInfo, telemetry = telemetry)
        }
    }
}

@Composable
fun VehicleVinDetailsDialog(
    vinInfo: VehicleVinInfo,
    telemetry: VehicleTelemetryPayload? = null,
    onDismiss: () -> Unit
) {
    val prettyTitle = rememberPrettyVehicleTitle(vinInfo, telemetry)
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.92f),
        shape = RoundedCornerShape(22.dp),
        containerColor = SurfaceCard,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = prettyTitle,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.vin_specs_title),
                    fontSize = 11.sp,
                    color = S3xyCyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VehicleVinSpecsRows(vinInfo = vinInfo, telemetry = telemetry)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done_action), color = TextPrimary, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun rememberPrettyVehicleTitle(
    vinInfo: VehicleVinInfo,
    telemetry: VehicleTelemetryPayload?
): String {
    val cfg = telemetry?.config
    if (!cfg?.carType.isNullOrBlank()) {
        val yr = vinInfo.modelYear?.toString()?.let { "$it " } ?: ""
        val cleanModel = humanizeTeslaModel(cfg?.carType, cfg?.trim)
            .removePrefix("Tesla ")
            .substringBefore(" (")
            .trim()
        return "$yr$cleanModel"
    }
    return vinInfo.shortTitle
}

@Composable
private fun VehicleVinSpecsRows(
    vinInfo: VehicleVinInfo,
    telemetry: VehicleTelemetryPayload? = null
) {
    val unknown = stringResource(R.string.vin_spec_unknown)
    val health = telemetry?.batteryHealth
    val cfg = telemetry?.config

    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        // Dedicated Battery Health meter right inside the Vehicle Info modal
        if (health?.healthPct != null) {
            Surface(
                color = EmeraldNominal.copy(alpha = 0.10f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "💚 ბატარეის სიცოცხლე",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldNominal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = EmeraldNominal.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "~${health.healthPct}%",
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(SurfaceElevated)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((health.healthPct.coerceIn(0, 100)) / 100f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(EmeraldNominal)
                        )
                    }
                    if (health.estFullKm != null) {
                        val basePart = health.ratedBaselineKm?.let { " / ეტალონი $it კმ" } ?: ""
                        val coldPart = health.coldBufferPct?.takeIf { it > 0 }?.let { " · ❄️ $it% ცივი რეზერვი" } ?: ""
                        Text(
                            text = "100% ≈ ${health.estFullKm} კმ$basePart · BMS შეფასება (რეზერვის გარეშე)$coldPart",
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        if (vinInfo.vin.isNotBlank()) {
            Surface(
                color = SurfaceElevated.copy(alpha = 0.7f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "VIN",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        softWrap = false,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = vinInfo.vin,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = S3xyCyan,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        val prettyModel = if (!cfg?.carType.isNullOrBlank()) {
            humanizeTeslaModel(cfg?.carType, cfg?.trim)
        } else {
            "Tesla ${vinInfo.modelName}".replace("Tesla Tesla", "Tesla")
        }
        VinSpecRow(label = stringResource(R.string.vin_spec_model), value = prettyModel)
        VinSpecRow(
            label = stringResource(R.string.vin_spec_year),
            value = vinInfo.modelYear?.toString() ?: unknown,
            monospace = true
        )
        vinInfo.driveUnit?.let {
            VinSpecRow(label = stringResource(R.string.vin_spec_drive), value = it)
        }
        vinInfo.batteryType?.let {
            VinSpecRow(label = stringResource(R.string.vin_spec_battery), value = it)
        }
        vinInfo.bodyType?.let {
            VinSpecRow(label = stringResource(R.string.vin_spec_body), value = it)
        }
        vinInfo.plantLocation?.let {
            VinSpecRow(label = stringResource(R.string.vin_spec_plant), value = it)
        }
        vinInfo.manufacturer?.let {
            VinSpecRow(label = stringResource(R.string.vin_spec_manufacturer), value = it)
        }
        vinInfo.serialNumber?.let {
            VinSpecRow(label = stringResource(R.string.vin_spec_serial), value = "#$it", monospace = true)
        }

        // Live Fleet Specs (humanized Georgian, never raw API codes; no Air Suspension unless true)
        val fleetRows = buildList {
            val paint = humanizePaintName(cfg?.exteriorColor)
            if (paint.isNotBlank()) add("ფერი" to paint)
            val wheels = humanizeTeslaWheel(cfg?.wheelType)
            if (wheels.isNotBlank()) add("დისკები" to wheels)
            val ap = humanizeAutopilot(cfg?.driverAssist)
            if (ap.isNotBlank()) add("ავტოპილოტი" to ap)
            val interior = humanizeInterior(cfg?.interior)
            if (interior.isNotBlank()) add("სალონი" to interior)
            if (cfg?.airSuspension == true) add("პადვესკა" to "ადაპტური პნევმოპადვესკა")
            telemetry?.odometerKm?.let { add("გარბენი" to "%,d კმ".format(it)) }
            telemetry?.software?.takeIf { it.isNotBlank() }?.let { add("სოფტი" to it) }
        }
        if (fleetRows.isNotEmpty()) {
            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
            fleetRows.forEach { (k, v) ->
                VinSpecRow(label = k, value = v)
            }
        }

        if (telemetry != null) {
            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
            VehicleAlertsSection(alerts = telemetry.vehicleAlerts.orEmpty())
        }
    }
}

data class DecodedTeslaAlert(
    val title: String,
    val detail: String,
    val icon: String,
    val severity: String
)

fun decodeTeslaAlertKa(code: String, rawSeverity: String = "info"): DecodedTeslaAlert {
    val c = code.trim()
    val u = c.uppercase()
    val sev = when {
        rawSeverity == "critical" || "_F" in u || "_A" in u || "HARD" in u || "FAULT" in u -> "critical"
        rawSeverity == "warning" || "_W" in u || "SOFT" in u || "WARN" in u -> "warning"
        else -> "info"
    }
    return when {
        u == "TPMS_FL_HARD" -> DecodedTeslaAlert("წინა მარცხენა საბურავი", "კრიტიკულად დაბალი წნევა ან სენსორის გაუმართაობა", "🛞", "critical")
        u == "TPMS_FR_HARD" -> DecodedTeslaAlert("წინა მარჯვენა საბურავი", "კრიტიკულად დაბალი წნევა ან სენსორის გაუმართაობა", "🛞", "critical")
        u == "TPMS_RL_HARD" -> DecodedTeslaAlert("უკანა მარცხენა საბურავი", "კრიტიკულად დაბალი წნევა ან სენსორის გაუმართაობა", "🛞", "critical")
        u == "TPMS_RR_HARD" -> DecodedTeslaAlert("უკანა მარჯვენა საბურავი", "კრიტიკულად დაბალი წნევა ან სენსორის გაუმართაობა", "🛞", "critical")
        u == "TPMS_FL_SOFT" -> DecodedTeslaAlert("წინა მარცხენა საბურავი", "წნევა შემცირებულია — გადაამოწმე დაბერვა", "🛞", "warning")
        u == "TPMS_FR_SOFT" -> DecodedTeslaAlert("წინა მარჯვენა საბურავი", "წნევა შემცირებულია — გადაამოწმე დაბერვა", "🛞", "warning")
        u == "TPMS_RL_SOFT" -> DecodedTeslaAlert("უკანა მარცხენა საბურავი", "წნევა შემცირებულია — გადაამოწმე დაბერვა", "🛞", "warning")
        u == "TPMS_RR_SOFT" -> DecodedTeslaAlert("უკანა მარჯვენა საბურავი", "წნევა შემცირებულია — გადაამოწმე დაბერვა", "🛞", "warning")
        u == "SERVICE_MODE_ACTIVE" -> DecodedTeslaAlert("სერვისის რეჟიმი ჩართულია", "ავტომობილი იმყოფება Tesla Service რეჟიმში", "🔧", "warning")
        u == "CP_LATCH_FAULT" -> DecodedTeslaAlert("დამტენის პორტის საკეტი", "დატენვის პორტის ფიქსატორის გაფრთხილება", "🔌", "warning")
        u.startsWith("TPMS_") -> DecodedTeslaAlert("საბურავის სენსორი (TPMS)", "საბურავის წნევის სენსორის გაფრთხილება ან კავშირის დაკარგვა", "🛞", sev)
        u.startsWith("BMS_") -> DecodedTeslaAlert("ბატარეის სისტემა (BMS)", "მაღალი ვოლტაჟის ბატარეის მართვის გაფრთხილება", "🔋", sev)
        u.startsWith("DI_") -> DecodedTeslaAlert("ძრავი / ინვერტორი", "ამძრავი სისტემის ან ინვერტორის შეტყობინება", "⚙️", sev)
        u.startsWith("APP_") || u.startsWith("DAS_") -> DecodedTeslaAlert("Autopilot / კამერები", "ავტოპილოტის, რადარის ან კამერის დროებითი შეზღუდვა", "🤖", sev)
        u.startsWith("CP_") || u.startsWith("CC_") || u.startsWith("PCS_") -> DecodedTeslaAlert("დატენვის სისტემა", "დამტენის პორტის, კაბელის ან კვების ბლოკის გაფრთხილება", "⚡", sev)
        u.startsWith("VCFRONT_") -> DecodedTeslaAlert("წინა კონტროლერი / 12V", "დაბალი ვოლტაჟის აკუმულატორი, გაგრილება ან წინა სისტემა", "🔌", sev)
        u.startsWith("VCLEFT_") || u.startsWith("VCRIGHT_") -> DecodedTeslaAlert("კარები / ფანჯრები / სალონი", "გვერდითი კონტროლერის შეტყობინება", "🚪", sev)
        u.startsWith("VCSEC_") -> DecodedTeslaAlert("უსაფრთხოება / გასაღები", "Bluetooth გასაღების ან საკეტის კონტროლერის შეტყობინება", "🔑", sev)
        u.startsWith("THC_") || u.startsWith("HVAC_") -> DecodedTeslaAlert("კლიმატი / გაგრილება", "თერმული სისტემის ან Heat Pump-ის შეტყობინება", "❄️", sev)
        u.startsWith("ESP_") || u.startsWith("IBST_") || u.startsWith("EPAS_") -> DecodedTeslaAlert("მუხრუჭი / სტაბილიზაცია", "სამუხრუჭე, ABS ან საჭის გამაძლიერებლის შეტყობინება", "🛑", sev)
        u.startsWith("RCM_") -> DecodedTeslaAlert("უსაფრთხოების ბალიშები", "SRS / Airbag სისტემის შეტყობინება", "🛡️", sev)
        u.startsWith("GTW_") || u.startsWith("UI_") || u.startsWith("MCU_") -> DecodedTeslaAlert("კომპიუტერი / კავშირი", "ცენტრალური ეკრანის ან ქსელის შეტყობინება", "🖥️", sev)
        else -> DecodedTeslaAlert("მანქანის შეტყობინება", "Tesla-ს სისტემური გაფრთხილება", "⚠️", sev)
    }
}

@Composable
fun VehicleAlertsSection(
    alerts: List<com.teslakey.companion.telemetry.VehicleAlertRecord>,
    modifier: Modifier = Modifier
) {
    val showAlertsDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_ALERTS)
    val fmt = java.text.SimpleDateFormat("dd.MM · HH:mm", java.util.Locale.getDefault())

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "⚠️ მანქანის შეცდომები (Alerts)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (alerts.isNotEmpty()) AmberWarning else EmeraldNominal
                )
                TeslaBlueDot(visible = showAlertsDot, size = 6.dp)
            }
            Text(
                text = if (alerts.isEmpty()) "0" else "${alerts.size}",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (alerts.isNotEmpty()) AmberWarning else EmeraldNominal
            )
        }

        if (alerts.isEmpty()) {
            Surface(
                color = EmeraldNominal.copy(alpha = 0.08f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "✅ აქტიური შეცდომები არ ფიქსირდება",
                    fontSize = 11.sp,
                    color = EmeraldNominal,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        } else {
            alerts.take(8).forEach { alert ->
                val dec = decodeTeslaAlertKa(alert.code, alert.severity)
                val accent = when (dec.severity) {
                    "critical" -> TeslaCrimson
                    "warning" -> AmberWarning
                    else -> S3xyCyan
                }
                Surface(
                    color = accent.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${dec.icon} ${dec.title}",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            alert.time?.takeIf { it > 0L }?.let { ts ->
                                Text(
                                    text = fmt.format(java.util.Date(ts)),
                                    fontSize = 9.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = TextSecondary,
                                    softWrap = false,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                            }
                        }
                        Text(
                            text = dec.detail,
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            color = TextSecondary
                        )
                        Text(
                            text = alert.code,
                            fontSize = 9.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VinSpecRow(
    label: String,
    value: String,
    monospace: Boolean = false,
    accent: Color = TextPrimary
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            color = TextSecondary,
            modifier = Modifier.weight(0.36f)
        )
        Text(
            text = value,
            fontSize = 11.5.sp,
            lineHeight = 16.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            textAlign = TextAlign.End,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.64f)
        )
    }
}
