package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

/**
 * Reusable circular quick-control button matching Tesla App's iconic row.
 */
@Composable
fun TeslaCircleIconButton(
    label: String,
    active: Boolean,
    enabled: Boolean,
    activeColor: Color = TeslaCrimson,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    icon: @Composable (Color) -> Unit
) {
    val tint = when {
        !enabled -> TextSecondary.copy(alpha = 0.4f)
        active -> activeColor
        else -> TextPrimary
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier.size(size),
            shape = CircleShape,
            color = if (active) activeColor.copy(alpha = 0.16f) else SurfaceElevated,
            border = BorderStroke(
                width = if (active) 1.5.dp else 1.dp,
                color = if (active) activeColor.copy(alpha = 0.7f) else HairlineBorder
            )
        ) {
            Box(contentAlignment = Alignment.Center) {
                icon(tint)
            }
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) TextPrimary else TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

/**
 * Spacious squircle icon tile for multi-column control grids (no cramped text inside buttons).
 */
@Composable
fun TeslaGridIconTile(
    label: String,
    active: Boolean,
    enabled: Boolean,
    activeColor: Color = TeslaCrimson,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit
) {
    val tint = when {
        !enabled -> TextSecondary.copy(alpha = 0.4f)
        active -> activeColor
        else -> TextPrimary
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (active) activeColor.copy(alpha = 0.14f) else SurfaceElevated,
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) activeColor.copy(alpha = 0.65f) else HairlineBorder
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            icon(tint)
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                color = if (active) TextPrimary else TextSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

/** Side-profile car silhouette with lifted front hood (Frunk). */
@Composable
fun FrunkIcon(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            // Raised front hood line
            moveTo(w * 0.08f, h * 0.46f)
            lineTo(w * 0.36f, h * 0.34f)
            // Windshield + roof + rear
            moveTo(w * 0.38f, h * 0.48f)
            lineTo(w * 0.56f, h * 0.34f)
            lineTo(w * 0.86f, h * 0.40f)
            lineTo(w * 0.92f, h * 0.62f)
            lineTo(w * 0.10f, h * 0.62f)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.27f, h * 0.70f))
        drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.75f, h * 0.70f))
    }
}

/** Side-profile car silhouette with lifted rear trunk hatch. */
@Composable
fun TrunkIcon(tint: Color, closedMode: Boolean = false, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val body = Path().apply {
            moveTo(w * 0.08f, h * 0.62f)
            lineTo(w * 0.14f, h * 0.45f)
            lineTo(w * 0.42f, h * 0.34f)
            lineTo(w * 0.66f, h * 0.34f)
            if (closedMode) {
                lineTo(w * 0.90f, h * 0.48f)
            } else {
                lineTo(w * 0.82f, h * 0.48f)
                // Raised hatch
                moveTo(w * 0.68f, h * 0.34f)
                lineTo(w * 0.93f, h * 0.22f)
            }
            moveTo(w * 0.90f, h * 0.48f)
            lineTo(w * 0.90f, h * 0.62f)
            lineTo(w * 0.08f, h * 0.62f)
        }
        drawPath(body, color = tint, style = stroke)
        drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.26f, h * 0.70f))
        drawCircle(tint, radius = w * 0.08f, center = Offset(w * 0.74f, h * 0.70f))
    }
}

/** Charge port flap + lightning bolt glyph. */
@Composable
fun ChargePortIcon(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.16f, h * 0.18f),
            size = Size(w * 0.68f, h * 0.64f),
            cornerRadius = CornerRadius(w * 0.16f, w * 0.16f),
            style = stroke
        )
        val bolt = Path().apply {
            moveTo(w * 0.54f, h * 0.29f)
            lineTo(w * 0.38f, h * 0.52f)
            lineTo(w * 0.51f, h * 0.52f)
            lineTo(w * 0.45f, h * 0.71f)
            lineTo(w * 0.63f, h * 0.47f)
            lineTo(w * 0.50f, h * 0.47f)
            close()
        }
        drawPath(bolt, color = tint)
    }
}

/** Car window frame glyph for Vent / Close Windows. */
@Composable
fun WindowIcon(tint: Color, vented: Boolean, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val frame = Path().apply {
            moveTo(w * 0.16f, h * 0.76f)
            lineTo(w * 0.16f, h * 0.46f)
            lineTo(w * 0.42f, h * 0.22f)
            lineTo(w * 0.84f, h * 0.22f)
            lineTo(w * 0.84f, h * 0.76f)
            close()
        }
        drawPath(frame, color = tint, style = stroke)
        // Window glass edge (slightly lowered when vented)
        val glassY = if (vented) h * 0.54f else h * 0.36f
        drawLine(
            color = tint,
            start = Offset(w * 0.24f, glassY),
            end = Offset(w * 0.76f, glassY),
            strokeWidth = w * 0.075f,
            cap = StrokeCap.Round
        )
    }
}
