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
        !enabled -> if (active) activeColor.copy(alpha = 0.82f) else TextPrimary.copy(alpha = 0.78f)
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
        !enabled -> if (active) activeColor.copy(alpha = 0.82f) else TextPrimary.copy(alpha = 0.78f)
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

/** Sleek Tesla fastback side-profile car silhouette with open front hood (Frunk). */
@Composable
fun FrunkIcon(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val mainStroke = Stroke(width = w * 0.072f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val detailStroke = Stroke(width = w * 0.056f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Open front hood hinged upward from the windshield cowl
        val openHood = Path().apply {
            moveTo(w * 0.37f, h * 0.46f)
            lineTo(w * 0.13f, h * 0.25f)
        }
        drawPath(openHood, color = tint, style = mainStroke)

        // Small upward accent chevron above open hood tip
        val openCue = Path().apply {
            moveTo(w * 0.15f, h * 0.18f)
            lineTo(w * 0.21f, h * 0.14f)
            lineTo(w * 0.25f, h * 0.20f)
        }
        drawPath(openCue, color = tint.copy(alpha = 0.72f), style = detailStroke)

        // Sleek Tesla fastback body outline (left-facing)
        val body = Path().apply {
            // Front bumper & open frunk sill
            moveTo(w * 0.16f, h * 0.67f)
            lineTo(w * 0.09f, h * 0.67f)
            quadraticBezierTo(w * 0.07f, h * 0.56f, w * 0.14f, h * 0.50f)
            lineTo(w * 0.37f, h * 0.46f)
            // Sweeping windshield -> fastback roof -> rear deck -> rear bumper
            cubicTo(w * 0.46f, h * 0.31f, w * 0.56f, h * 0.27f, w * 0.69f, h * 0.28f)
            cubicTo(w * 0.79f, h * 0.29f, w * 0.87f, h * 0.39f, w * 0.93f, h * 0.48f)
            quadraticBezierTo(w * 0.95f, h * 0.59f, w * 0.90f, h * 0.67f)
            lineTo(w * 0.84f, h * 0.67f)
            // Rocker sill between wheels
            moveTo(w * 0.36f, h * 0.67f)
            lineTo(w * 0.64f, h * 0.67f)
        }
        drawPath(body, color = tint, style = mainStroke)

        // Side window beltline for unmistakable car silhouette
        val windowLine = Path().apply {
            moveTo(w * 0.43f, h * 0.46f)
            lineTo(w * 0.82f, h * 0.46f)
        }
        drawPath(windowLine, color = tint.copy(alpha = 0.65f), style = detailStroke)

        // Hollow sporty wheels with subtle hub center
        val wheelRadius = w * 0.095f
        val wheelY = h * 0.67f
        drawCircle(tint, radius = wheelRadius, center = Offset(w * 0.26f, wheelY), style = mainStroke)
        drawCircle(tint, radius = wheelRadius, center = Offset(w * 0.74f, wheelY), style = mainStroke)
        drawCircle(tint, radius = w * 0.025f, center = Offset(w * 0.26f, wheelY))
        drawCircle(tint, radius = w * 0.025f, center = Offset(w * 0.74f, wheelY))
    }
}

/** Sleek Tesla fastback side-profile car silhouette with open rear liftgate (Trunk). */
@Composable
fun TrunkIcon(tint: Color, closedMode: Boolean = false, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val mainStroke = Stroke(width = w * 0.072f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val detailStroke = Stroke(width = w * 0.056f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Sleek Tesla fastback body outline (left-facing)
        val body = Path().apply {
            // Front bumper -> smooth closed aerodynamic hood -> windshield -> roof
            moveTo(w * 0.16f, h * 0.67f)
            lineTo(w * 0.09f, h * 0.67f)
            quadraticBezierTo(w * 0.06f, h * 0.56f, w * 0.14f, h * 0.49f)
            quadraticBezierTo(w * 0.25f, h * 0.46f, w * 0.36f, h * 0.45f)
            cubicTo(w * 0.45f, h * 0.31f, w * 0.55f, h * 0.27f, w * 0.67f, h * 0.28f)
            if (closedMode) {
                cubicTo(w * 0.78f, h * 0.29f, w * 0.87f, h * 0.39f, w * 0.93f, h * 0.48f)
            } else {
                // Rear cargo sill when liftgate is raised
                moveTo(w * 0.75f, h * 0.47f)
                lineTo(w * 0.91f, h * 0.49f)
            }
            quadraticBezierTo(w * 0.94f, h * 0.59f, w * 0.90f, h * 0.67f)
            lineTo(w * 0.84f, h * 0.67f)
            // Rocker sill between wheels
            moveTo(w * 0.36f, h * 0.67f)
            lineTo(w * 0.64f, h * 0.67f)
        }
        drawPath(body, color = tint, style = mainStroke)

        if (!closedMode) {
            // Open rear liftgate hinged cleanly upward from the rear roofline
            val openHatch = Path().apply {
                moveTo(w * 0.67f, h * 0.28f)
                lineTo(w * 0.92f, h * 0.17f)
            }
            drawPath(openHatch, color = tint, style = mainStroke)

            // Small upward accent chevron near open tailgate
            val openCue = Path().apply {
                moveTo(w * 0.78f, h * 0.14f)
                lineTo(w * 0.85f, h * 0.11f)
                lineTo(w * 0.88f, h * 0.17f)
            }
            drawPath(openCue, color = tint.copy(alpha = 0.72f), style = detailStroke)
        }

        // Side window beltline
        val windowLine = Path().apply {
            moveTo(w * 0.42f, h * 0.46f)
            lineTo(w * 0.73f, h * 0.46f)
        }
        drawPath(windowLine, color = tint.copy(alpha = 0.65f), style = detailStroke)

        // Hollow sporty wheels with subtle hub center
        val wheelRadius = w * 0.095f
        val wheelY = h * 0.67f
        drawCircle(tint, radius = wheelRadius, center = Offset(w * 0.26f, wheelY), style = mainStroke)
        drawCircle(tint, radius = wheelRadius, center = Offset(w * 0.74f, wheelY), style = mainStroke)
        drawCircle(tint, radius = w * 0.025f, center = Offset(w * 0.26f, wheelY))
        drawCircle(tint, radius = w * 0.025f, center = Offset(w * 0.74f, wheelY))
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

/** Wireless key-fob / keyless driving glyph for Remote Start (დაქოქვა). */
@Composable
fun RemoteStartIcon(tint: Color, modifier: Modifier = Modifier.size(24.dp)) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val waveStroke = Stroke(width = w * 0.072f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Outer wireless arc above key fob
        drawArc(
            color = tint,
            startAngle = -140f,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(w * 0.21f, h * 0.08f),
            size = Size(w * 0.58f, h * 0.28f),
            style = waveStroke
        )
        // Inner wireless arc
        drawArc(
            color = tint,
            startAngle = -135f,
            sweepAngle = 90f,
            useCenter = false,
            topLeft = Offset(w * 0.31f, h * 0.19f),
            size = Size(w * 0.38f, h * 0.18f),
            style = waveStroke
        )
        // Rounded Tesla key fob / start transponder body
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.30f, h * 0.36f),
            size = Size(w * 0.40f, h * 0.54f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = waveStroke
        )
        // Center indicator dot on fob
        drawCircle(
            color = tint,
            radius = w * 0.055f,
            center = Offset(w * 0.50f, h * 0.56f)
        )
    }
}
