package com.teslakey.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBackground = Color(0xFF09090B)
val SurfaceCard = Color(0xFF121216)
val SurfaceElevated = Color(0xFF1A1A20)
val HairlineBorder = Color(0xFF26262E)
val TeslaCrimson = Color(0xFFDC2626)
val TeslaCrimsonDark = Color(0xFFBE123C)
val TextPrimary = Color(0xFFF4F4F5)
val TextSecondary = Color(0xFFA1A1AA)
val EmeraldNominal = Color(0xFF16A34A)
val AmberWarning = Color(0xFFD97706)

private val TeslaMediaDarkColorScheme = darkColorScheme(
    primary = TeslaCrimson,
    onPrimary = Color.White,
    primaryContainer = TeslaCrimsonDark,
    onPrimaryContainer = Color.White,
    secondary = SurfaceElevated,
    onSecondary = TextPrimary,
    background = ObsidianBackground,
    onBackground = TextPrimary,
    surface = SurfaceCard,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = HairlineBorder,
    error = TeslaCrimson,
    onError = Color.White
)

@Composable
fun TeslaMediaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TeslaMediaDarkColorScheme,
        content = content
    )
}
