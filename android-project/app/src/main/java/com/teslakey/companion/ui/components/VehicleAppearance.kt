package com.teslakey.companion.ui.components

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.DrawableRes
import com.teslakey.companion.R
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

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
        fun resolve(savedModelId: String, vin: String): VehicleModelPreset {
            entries.firstOrNull { it.id == savedModelId }?.let { return it }
            val info = VinUtils.parseVinInfo(vin)
            return when (info?.modelCode) {
                'Y' -> if ((info.modelYear ?: 0) >= 2025) MODEL_Y_JUNIPER else MODEL_Y
                '3' -> MODEL_3
                'S' -> MODEL_S
                'X' -> MODEL_X
                'C' -> CYBERTRUCK
                'R' -> ROADSTER
                else -> MODEL_Y
            }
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
    selectedModel: VehicleModelPreset,
    selectedPaintHex: String,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onDismiss: () -> Unit
) {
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

            Text(
                text = stringResource(R.string.vehicle_model_label),
                style = MaterialTheme.typography.labelLarge,
                color = TextSecondary
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VehicleModelPreset.entries.forEach { preset ->
                    val active = preset == selectedModel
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
                            .clickable { onSelectAppearance(selectedModel.id, paint.hex) }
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
