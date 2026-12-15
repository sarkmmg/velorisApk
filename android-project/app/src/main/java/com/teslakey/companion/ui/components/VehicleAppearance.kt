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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.BatteryColorTier
import com.teslakey.companion.ble.VehicleVinInfo
import com.teslakey.companion.ble.VinUtils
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
@Composable
fun VehicleVinDetailsCard(
    vinInfo: VehicleVinInfo,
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

            VehicleVinSpecsRows(vinInfo = vinInfo)
        }
    }
}

@Composable
fun VehicleVinDetailsDialog(
    vinInfo: VehicleVinInfo,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = vinInfo.shortTitle,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = stringResource(R.string.vin_specs_title),
                    style = MaterialTheme.typography.labelSmall,
                    color = S3xyCyan
                )
            }
        },
        text = {
            VehicleVinSpecsRows(vinInfo = vinInfo)
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done_action), color = TextPrimary)
            }
        }
    )
}

@Composable
private fun VehicleVinSpecsRows(vinInfo: VehicleVinInfo) {
    val unknown = stringResource(R.string.vin_spec_unknown)
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        if (vinInfo.vin.isNotBlank()) {
            VinSpecRow(label = "VIN", value = vinInfo.vin, monospace = true, accent = S3xyCyan)
            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
        }
        VinSpecRow(
            label = stringResource(R.string.vin_spec_model),
            value = "Tesla ${vinInfo.modelName}".replace("Tesla Tesla", "Tesla")
        )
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
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = TextSecondary,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
