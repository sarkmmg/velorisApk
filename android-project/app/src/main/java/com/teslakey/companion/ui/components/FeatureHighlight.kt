package com.teslakey.companion.ui.components

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tesla-style "New Feature Blue Dot" highlight tracker.
 * Shows a subtle glowing blue dot next to newly introduced features & menus,
 * and clears automatically as soon as the user views/taps that feature.
 */
object FeatureHighlightStore {
    private const val PREFS_NAME = "s3xy_feature_highlights_v1"
    private const val KEY_SEEN_IDS = "seen_ids"

    const val FEATURE_VEH_HEALTH = "v2_veh_health"
    const val FEATURE_FLEET_SWITCH = "v2_fleet_switch"
    const val FEATURE_FLEET_OAUTH = "v2_fleet_oauth"
    const val FEATURE_CHANGELOG = "v2_changelog"
    const val FEATURE_TELEMETRY_DECK = "v2_telemetry_deck"
    const val FEATURE_ALERTS = "v3_veh_alerts"
    const val FEATURE_OBD2 = "v4_obd2_scanner"
    const val FEATURE_CONNECT_HUB = "v4_connect_hub"
    const val FEATURE_SMART_CLIMATE = "v4_smart_climate"

    private var prefs: SharedPreferences? = null
    private val _seenIds = MutableStateFlow<Set<String>>(emptySet())
    val seenIds: StateFlow<Set<String>> = _seenIds.asStateFlow()

    fun init(context: Context) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = sp
        val saved = sp.getStringSet(KEY_SEEN_IDS, emptySet())?.toSet() ?: emptySet()
        _seenIds.value = saved
    }

    fun isUnseen(id: String): Boolean = id !in _seenIds.value

    fun markSeen(vararg ids: String) {
        if (ids.isEmpty()) return
        val current = _seenIds.value
        val toAdd = ids.filter { it.isNotBlank() && it !in current }
        if (toAdd.isEmpty()) return
        val next = current + toAdd
        _seenIds.value = next
        prefs?.edit()?.putStringSet(KEY_SEEN_IDS, next)?.apply()
    }
}

@Composable
fun rememberFeatureUnseen(vararg ids: String): Boolean {
    val seen by FeatureHighlightStore.seenIds.collectAsState()
    return ids.any { it.isNotBlank() && it !in seen }
}

private val TeslaUpdateBlue = Color(0xFF3B82F6)
private val TeslaUpdateBlueGlow = Color(0xFF60A5FA)

@Composable
fun TeslaBlueDot(
    visible: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 8.dp
) {
    if (!visible) return
    val infinite = rememberInfiniteTransition(label = "teslaBlueDot")
    val haloAlpha by infinite.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "blueDotHalo"
    )
    Box(
        modifier = modifier.size(size + 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(size + 5.dp)
                .clip(CircleShape)
                .background(TeslaUpdateBlueGlow.copy(alpha = haloAlpha))
        )
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(TeslaUpdateBlue)
        )
    }
}
