package com.teslakey.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.teslakey.companion.data.SecurePrefsRepository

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

private val ClassicBackground = Color(0xFF111317)
private val ClassicSurface = Color(0xFF181B21)
private val ClassicElevated = Color(0xFF22262E)
private val ClassicAccent = Color(0xFFE4E4E7)

private val S3xyDarkColorScheme = darkColorScheme(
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

private val ClassicDarkColorScheme = darkColorScheme(
    primary = ClassicAccent,
    onPrimary = Color(0xFF111317),
    primaryContainer = ClassicElevated,
    onPrimaryContainer = TextPrimary,
    secondary = ClassicElevated,
    onSecondary = TextPrimary,
    background = ClassicBackground,
    onBackground = TextPrimary,
    surface = ClassicSurface,
    onSurface = TextPrimary,
    surfaceVariant = ClassicElevated,
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF333944),
    error = TeslaCrimson,
    onError = Color.White
)

@Composable
fun TeslaMediaTheme(
    themeMode: String = SecurePrefsRepository.THEME_S3XY,
    content: @Composable () -> Unit
) {
    val scheme = if (themeMode == SecurePrefsRepository.THEME_CLASSIC) {
        ClassicDarkColorScheme
    } else {
        S3xyDarkColorScheme
    }
    val currentDensity = LocalDensity.current
    val clampedDensity = Density(
        density = currentDensity.density,
        fontScale = currentDensity.fontScale.coerceIn(0.85f, 1.05f)
    )
    CompositionLocalProvider(LocalDensity provides clampedDensity) {
        MaterialTheme(
            colorScheme = scheme,
            content = content
        )
    }
}
