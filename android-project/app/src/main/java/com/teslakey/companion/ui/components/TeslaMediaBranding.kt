package com.teslakey.companion.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.ble.CommandConfirmationState
import com.teslakey.companion.ble.CommandDomainTag
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.delay

val S3xyRed = Color(0xFFE82127)
val S3xyCyan = Color(0xFF00D1FF)
val S3xyWhite = Color(0xFFF4F6FA)
val S3xyIconBg = Color(0xFF07090D)

/**
 * S3XY Drive uploaded emblem rendered inside a #07090D squircle frame.
 */
@Composable
fun TeslaMediaLogo(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    drawOuterBackground: Boolean = false
) {
    val corner = (size.value * 0.24f).dp
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(corner),
        color = S3xyIconBg,
        border = BorderStroke(
            width = if (drawOuterBackground) 1.dp else 0.75.dp,
            color = Color.White.copy(alpha = 0.14f)
        )
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_s3xy_drive_logo),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(corner))
        )
    }
}

/**
 * Tri-tone S3XY Drive wordmark: "S3" (#E82127), "XY" (#00D1FF), " Drive" (#F4F6FA).
 */
@Composable
fun S3xyDriveWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 17.sp
) {
    val annotated = buildAnnotatedString {
        withStyle(SpanStyle(color = S3xyRed, fontWeight = FontWeight.ExtraBold)) {
            append("S3")
        }
        withStyle(SpanStyle(color = S3xyCyan, fontWeight = FontWeight.ExtraBold)) {
            append("XY")
        }
        withStyle(SpanStyle(color = S3xyWhite, fontWeight = FontWeight.Bold)) {
            append(" Drive")
        }
    }
    Text(
        text = annotated,
        fontSize = fontSize,
        letterSpacing = 0.3.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
    )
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
                S3xyDriveWordmark(fontSize = 24.sp)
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
