package com.teslakey.companion.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.CommandDomainTag
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TeslaCrimsonDark
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.delay

/**
 * Exact Compose vector/canvas rendering of the original TeslaMedia 512x512 SVG logo:
 * dark #09090b rounded frame, crimson-to-rose linear gradient inner rounded square, white triangle.
 */
@Composable
fun TeslaMediaLogo(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    drawOuterBackground: Boolean = false
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        if (drawOuterBackground) {
            drawRoundRect(
                color = ObsidianBackground,
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(w * (112f / 512f), h * (112f / 512f))
            )
        }

        val insetRatio = if (drawOuterBackground) 96f / 512f else 0f
        val innerSizeRatio = if (drawOuterBackground) 320f / 512f else 1f
        val cornerRatio = if (drawOuterBackground) 80f / 512f else 112f / 512f

        val left = w * insetRatio
        val top = h * insetRatio
        val rectSize = Size(w * innerSizeRatio, h * innerSizeRatio)

        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(TeslaCrimson, TeslaCrimsonDark),
                start = Offset(left, top),
                end = Offset(left + rectSize.width, top + rectSize.height)
            ),
            topLeft = Offset(left, top),
            size = rectSize,
            cornerRadius = CornerRadius(w * cornerRatio, h * cornerRatio)
        )

        // Normalized triangle mapped cleanly from viewBox (96..416 inner square)
        val scale = if (drawOuterBackground) 1f else 512f / 320f
        val shift = if (drawOuterBackground) 0f else -96f / 512f

        fun tx(svgX: Float): Float = w * (((svgX / 512f) + shift) * scale)
        fun ty(svgY: Float): Float = h * (((svgY / 512f) + shift) * scale)

        val tri = Path().apply {
            moveTo(tx(170f), ty(192f))
            lineTo(tx(342f), ty(192f))
            cubicTo(tx(352f), ty(192f), tx(357f), ty(203f), tx(351f), ty(211f))
            lineTo(tx(265f), ty(340f))
            cubicTo(tx(260f), ty(348f), tx(248f), ty(348f), tx(243f), ty(340f))
            lineTo(tx(161f), ty(211f))
            cubicTo(tx(155f), ty(203f), tx(160f), ty(192f), tx(170f), ty(192f))
            close()
        }
        drawPath(tri, color = Color.White)
    }
}

@Composable
fun TeslaMediaSplashOverlay(visible: Boolean) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBackground),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                TeslaMediaLogo(size = 96.dp, drawOuterBackground = true)
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    letterSpacing = 0.5.sp
                )
            }
        }
    }
}

@Composable
fun UpdatedAgoText(
    updatedAtEpochMs: Long?,
    modifier: Modifier = Modifier,
    color: Color = TextSecondary
) {
    if (updatedAtEpochMs == null || updatedAtEpochMs <= 0L) return
    var nowMs by remember(updatedAtEpochMs) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(updatedAtEpochMs) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val diffSeconds = ((nowMs - updatedAtEpochMs) / 1000L).coerceAtLeast(0L)
    val label = when {
        diffSeconds < 2L -> stringResource(R.string.updated_just_now)
        diffSeconds < 60L -> stringResource(R.string.updated_seconds_ago, diffSeconds.toInt())
        else -> stringResource(R.string.updated_minutes_ago, (diffSeconds / 60L).toInt())
    }
    Text(
        text = label,
        fontFamily = FontFamily.Monospace,
        fontSize = 10.sp,
        color = color,
        maxLines = 1,
        modifier = modifier
    )
}

@Composable
fun CommandConfirmationBadge(
    confirmation: CommandConfirmationState?,
    domain: CommandDomainTag,
    modifier: Modifier = Modifier
) {
    if (confirmation == null || confirmation.domain != domain) return
    if (!confirmation.unconfirmed && !confirmation.retrying) {
        Surface(
            color = TextSecondary.copy(alpha = 0.14f),
            shape = RoundedCornerShape(6.dp),
            modifier = modifier
        ) {
            Text(
                text = stringResource(R.string.confirming_command),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        return
    }
    if (confirmation.unconfirmed) {
        Surface(
            color = AmberWarning.copy(alpha = 0.18f),
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.6f)),
            modifier = modifier
        ) {
            Text(
                text = stringResource(R.string.not_confirmed_label),
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = AmberWarning,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
