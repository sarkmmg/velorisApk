package com.teslakey.companion.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.view.MotionEvent
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.teslakey.companion.R
import com.teslakey.companion.server.VehicleLocationRecord
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.VehicleSnapshot
import kotlinx.coroutines.delay
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal data class GeorgiaRegionLauncher(
    val labelRes: Int,
    val queryCity: String,
    val lat: Double,
    val lng: Double
)

internal val GEORGIA_REGIONS = listOf(
    GeorgiaRegionLauncher(R.string.city_tbilisi, "Tbilisi, Georgia", 41.7151, 44.8271),
    GeorgiaRegionLauncher(R.string.city_tskneti, "Tskneti, Georgia", 41.6962, 44.7003),
    GeorgiaRegionLauncher(R.string.city_batumi, "Batumi, Georgia", 41.6168, 41.6367),
    GeorgiaRegionLauncher(R.string.city_kutaisi, "Kutaisi, Georgia", 42.2679, 42.6946),
    GeorgiaRegionLauncher(R.string.city_gori, "Gori, Georgia", 41.9842, 44.1158),
    GeorgiaRegionLauncher(R.string.city_gudauri, "Gudauri, Georgia", 42.4779, 44.4762),
    GeorgiaRegionLauncher(R.string.city_telavi, "Telavi, Georgia", 41.9198, 45.4731)
)

/**
 * Great-circle Haversine distance in kilometers between two WGS84 points.
 */
internal fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusKm = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2.0).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
        sin(dLon / 2.0).pow(2)
    val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
    return earthRadiusKm * c
}

internal fun findNearestGeorgiaRegion(lat: Double, lng: Double): Pair<GeorgiaRegionLauncher, Double> {
    return GEORGIA_REGIONS
        .map { it to haversineKm(lat, lng, it.lat, it.lng) }
        .minBy { it.second }
}

internal fun buildNavigateToCarUrl(carLat: Double, carLng: Double): String {
    val latStr = String.format(Locale.US, "%.6f", carLat)
    val lngStr = String.format(Locale.US, "%.6f", carLng)
    return "https://www.google.com/maps/dir/?api=1&destination=$latStr,$lngStr&travelmode=driving"
}

internal fun buildCarToChargerRouteUrl(
    carLat: Double,
    carLng: Double,
    destLat: Double,
    destLng: Double
): String {
    val oLat = String.format(Locale.US, "%.6f", carLat)
    val oLng = String.format(Locale.US, "%.6f", carLng)
    val dLat = String.format(Locale.US, "%.6f", destLat)
    val dLng = String.format(Locale.US, "%.6f", destLng)
    return "https://www.google.com/maps/dir/?api=1&origin=$oLat,$oLng&destination=$dLat,$dLng&travelmode=driving"
}

internal fun buildChargersNearCarMapsUri(carLat: Double, carLng: Double, query: String): String {
    val latStr = String.format(Locale.US, "%.6f", carLat)
    val lngStr = String.format(Locale.US, "%.6f", carLng)
    val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
    return "geo:$latStr,$lngStr?q=$encoded"
}

internal fun buildChargersNearCarWebUrl(carLat: Double, carLng: Double, query: String): String {
    val latStr = String.format(Locale.US, "%.6f", carLat)
    val lngStr = String.format(Locale.US, "%.6f", carLng)
    val encoded = URLEncoder.encode("$query near $latStr,$lngStr", "UTF-8").replace("+", "%20")
    return "https://www.google.com/maps/search/?api=1&query=$encoded"
}

@Composable
fun LocationChargersScreen(
    vehicleSnapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    currentRssi: Int?,
    vehicleLocation: VehicleLocationRecord? = null,
    isRefreshingLocation: Boolean = false,
    onRefreshLocation: () -> Unit = {},
    onExecuteBleCommand: (String, Map<String, String>) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val batteryPct = vehicleSnapshot.batteryLevel ?: telemetry?.battery
    val lowBattery = batteryPct != null && batteryPct <= 20

    var selectedNetwork by rememberSaveable { mutableStateOf("all") }
    var selectedConnector by rememberSaveable { mutableStateOf("all") }
    var selectedPower by rememberSaveable { mutableStateOf("all") }
    var portHeaterOn by rememberSaveable { mutableStateOf(false) }
    var showHeaterPrompt by rememberSaveable { mutableStateOf(false) }
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(vehicleLocation?.updatedAt) {
        nowEpochMs = System.currentTimeMillis()
        while (true) {
            delay(10_000L)
            nowEpochMs = System.currentTimeMillis()
        }
    }

    fun buildChargerQuery(baseLocation: String): String {
        val parts = mutableListOf<String>()
        when (selectedNetwork) {
            "espace" -> parts.add("E-Space")
            "datene" -> parts.add("Da-tene")
            "martev" -> parts.add("Martev")
            "chargerplus" -> parts.add("Charger+")
            "ecocars" -> parts.add("EcoCars")
            "electrify" -> parts.add("Electrify Georgia")
        }
        parts.add("EV charging station")
        when (selectedConnector) {
            "ccs2" -> parts.add("CCS2")
            "ccs1" -> parts.add("CCS1")
            "gbt" -> parts.add("GB/T")
            "type2" -> parts.add("Type 2")
            "type1" -> parts.add("Type 1 J1772")
            "tesla" -> parts.add("Tesla")
            "chademo" -> parts.add("CHAdeMO")
        }
        when (selectedPower) {
            "fast" -> parts.add("fast DC 50kW")
            "ultra" -> parts.add("ultra fast 100kW")
        }
        if (baseLocation.isNotBlank()) parts.add(baseLocation)
        return parts.joinToString(" ")
    }

    fun launchMapsUri(primaryUri: String, fallbackWebUrl: String? = null, markHeaterPrompt: Boolean = true) {
        if (markHeaterPrompt) showHeaterPrompt = true
        val primaryIntent = Intent(Intent.ACTION_VIEW, Uri.parse(primaryUri)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launched = runCatching { context.startActivity(primaryIntent); true }.getOrDefault(false)
        if (!launched && !fallbackWebUrl.isNullOrBlank()) {
            val fallbackIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackWebUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(fallbackIntent) }
        }
    }

    val sortedRegions = remember(vehicleLocation?.lat, vehicleLocation?.lng) {
        if (vehicleLocation != null) {
            GEORGIA_REGIONS
                .map { region ->
                    region to haversineKm(vehicleLocation.lat, vehicleLocation.lng, region.lat, region.lng)
                }
                .sortedBy { it.second }
        } else {
            GEORGIA_REGIONS.map { it to null }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Low Battery <= 20% Automatic Recommendation Banner
        if (lowBattery) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.16f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = TeslaCrimson.copy(alpha = 0.25f),
                        modifier = Modifier.size(40.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${stringResource(R.string.low_battery_title)} · ${batteryPct}%",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.low_battery_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Proactive Charge Port Heater Preconditioning Prompt when heading to a charger
        if (showHeaterPrompt || portHeaterOn) {
            Surface(
                color = AmberWarning.copy(alpha = 0.14f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = AmberWarning.copy(alpha = 0.22f),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Whatshot,
                                contentDescription = null,
                                tint = AmberWarning,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(
                                if (portHeaterOn) R.string.port_heater_active else R.string.port_heater_prompt_title
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.port_heater_prompt_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Button(
                        onClick = {
                            val next = !portHeaterOn
                            portHeaterOn = next
                            onExecuteBleCommand(
                                "charge-port-heater",
                                mapOf("STATE" to if (next) "on" else "off")
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (portHeaterOn) SurfaceElevated else AmberWarning
                        ),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        if (portHeaterOn) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = AmberWarning,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = stringResource(
                                if (portHeaterOn) R.string.state_on else R.string.port_heater_turn_on
                            ),
                            color = if (portHeaterOn) AmberWarning else ObsidianBackground,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // Live Tesla GPS Location & Embedded Interactive Map Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(
                1.dp,
                when {
                    vehicleLocation == null -> HairlineBorder
                    vehicleLocation.source == "ble" -> EmeraldNominal.copy(alpha = 0.45f)
                    else -> S3xyCyan.copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val badgeAccent = when {
                        vehicleLocation == null -> TeslaCrimson
                        vehicleLocation.source == "ble" -> EmeraldNominal
                        else -> S3xyCyan
                    }
                    Surface(
                        shape = CircleShape,
                        color = badgeAccent.copy(alpha = 0.18f),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsCar,
                                contentDescription = null,
                                tint = badgeAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.live_location_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (vehicleLocation != null) {
                            val nearest = remember(vehicleLocation.lat, vehicleLocation.lng) {
                                findNearestGeorgiaRegion(vehicleLocation.lat, vehicleLocation.lng)
                            }
                            val nearestLabel = stringResource(nearest.first.labelRes)
                            val ageLabel = formatLocationAgeLabel(vehicleLocation.updatedAt, nowEpochMs)
                            val sourceLabel = stringResource(
                                if (vehicleLocation.source == "ble") {
                                    R.string.live_location_source_ble
                                } else {
                                    R.string.live_location_source_cloud
                                }
                            )
                            Text(
                                text = "$sourceLabel · $nearestLabel · $ageLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = badgeAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.live_location_waiting_title),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    IconButton(
                        onClick = onRefreshLocation,
                        enabled = !isRefreshingLocation,
                        modifier = Modifier.size(36.dp)
                    ) {
                        if (isRefreshingLocation) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = S3xyCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.live_location_refresh),
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (vehicleLocation != null) {
                    LiveVehicleMapCard(
                        location = vehicleLocation,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(226.dp)
                    )

                    // Live GPS Coordinates, Accuracy, Heading & BLE RSSI strip
                    Surface(
                        color = ObsidianBackground,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "%.5f, %.5f",
                                    vehicleLocation.lat,
                                    vehicleLocation.lng
                                ),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val accuracyMeters = vehicleLocation.accuracy?.roundToInt()?.takeIf { it > 0 }
                                val headingDegrees = vehicleLocation.heading?.roundToInt()?.let { ((it % 360) + 360) % 360 }
                                if (accuracyMeters != null) {
                                    Text(
                                        text = stringResource(R.string.live_location_accuracy, accuracyMeters),
                                        fontFamily = FontFamily.Monospace,
                                        color = S3xyCyan,
                                        fontSize = 11.sp
                                    )
                                }
                                if (headingDegrees != null && headingDegrees > 0) {
                                    Text(
                                        text = stringResource(R.string.live_location_heading, headingDegrees),
                                        fontFamily = FontFamily.Monospace,
                                        color = TextSecondary,
                                        fontSize = 11.sp
                                    )
                                }
                                if (currentRssi != null) {
                                    Text(
                                        text = "$currentRssi dBm",
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        color = EmeraldNominal,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }

                    // Primary Live Actions: Navigate to Car + Chargers Near Car
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                launchMapsUri(
                                    primaryUri = buildNavigateToCarUrl(vehicleLocation.lat, vehicleLocation.lng),
                                    markHeaterPrompt = false
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = S3xyCyan),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Navigation,
                                contentDescription = null,
                                tint = ObsidianBackground,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.navigate_to_car),
                                color = ObsidianBackground,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Button(
                            onClick = {
                                val query = buildChargerQuery("")
                                launchMapsUri(
                                    primaryUri = buildChargersNearCarMapsUri(vehicleLocation.lat, vehicleLocation.lng, query),
                                    fallbackWebUrl = buildChargersNearCarWebUrl(vehicleLocation.lat, vehicleLocation.lng, query)
                                )
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EvStation,
                                contentDescription = null,
                                tint = ObsidianBackground,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.chargers_near_car),
                                color = ObsidianBackground,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 1-Tap Superchargers / Fast DC Near Car
                    OutlinedButton(
                        onClick = {
                            val fastQuery = "Tesla Supercharger fast DC EV charger"
                            launchMapsUri(
                                primaryUri = buildChargersNearCarMapsUri(vehicleLocation.lat, vehicleLocation.lng, fastQuery),
                                fallbackWebUrl = buildChargersNearCarWebUrl(vehicleLocation.lat, vehicleLocation.lng, fastQuery)
                            )
                        },
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = TeslaCrimson,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = stringResource(R.string.superchargers_near_car),
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Text(
                        text = stringResource(R.string.live_location_waiting_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    if (currentRssi != null) {
                        Surface(
                            color = ObsidianBackground,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "BLE Proximity",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Text(
                                    text = "$currentRssi dBm",
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldNominal,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            val q = Uri.encode(buildChargerQuery(""))
                            launchMapsUri("geo:0,0?q=$q")
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            tint = ObsidianBackground,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.nearby_gps_chargers),
                            color = ObsidianBackground,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Connector Type & Power (kW) Filter Chips + Georgia EV Chargers Launchers (Sorted by distance from car!)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EvStation,
                        contentDescription = null,
                        tint = EmeraldNominal,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.georgia_chargers_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.georgia_chargers_sub),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                // Georgian EV Network Filter Row (E-Space, Da-tene, Martev, Charger+, EcoCars, Electrify)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val networks = listOf(
                        "all" to stringResource(R.string.filter_all_networks),
                        "espace" to "E-Space",
                        "datene" to "Da-tene",
                        "martev" to "Martev",
                        "chargerplus" to "Charger+",
                        "ecocars" to "EcoCars",
                        "electrify" to "Electrify"
                    )
                    networks.forEach { (id, label) ->
                        FilterChip(
                            selected = selectedNetwork == id,
                            onClick = { selectedNetwork = id },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AmberWarning.copy(alpha = 0.22f),
                                selectedLabelColor = AmberWarning
                            )
                        )
                    }
                }

                // Connector Type Filter Row (CCS2, CCS1, GB/T, Type 2, Type 1, Tesla, CHAdeMO)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val connectors = listOf(
                        "all" to stringResource(R.string.filter_all),
                        "ccs2" to "CCS2",
                        "ccs1" to "CCS1",
                        "gbt" to "GB/T",
                        "type2" to "Type 2",
                        "type1" to "Type 1",
                        "tesla" to "Tesla",
                        "chademo" to "CHAdeMO"
                    )
                    connectors.forEach { (id, label) ->
                        FilterChip(
                            selected = selectedConnector == id,
                            onClick = { selectedConnector = id },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = EmeraldNominal.copy(alpha = 0.22f),
                                selectedLabelColor = EmeraldNominal
                            )
                        )
                    }
                }

                // Power Filter Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val powers = listOf(
                        "all" to stringResource(R.string.filter_all),
                        "fast" to stringResource(R.string.filter_fast),
                        "ultra" to stringResource(R.string.filter_ultra)
                    )
                    powers.forEach { (id, label) ->
                        FilterChip(
                            selected = selectedPower == id,
                            onClick = { selectedPower = id },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                                selectedLabelColor = TextPrimary
                            )
                        )
                    }
                }

                sortedRegions.forEach { (region, distanceKm) ->
                    val encodedQuery = Uri.encode(buildChargerQuery(region.queryCity))
                    val chargerSearchUri = "geo:${region.lat},${region.lng}?q=$encodedQuery"
                    val chargerSearchFallback = buildChargersNearCarWebUrl(
                        region.lat,
                        region.lng,
                        buildChargerQuery(region.queryCity)
                    )
                    val routeFromCarUrl = vehicleLocation?.let { loc ->
                        buildCarToChargerRouteUrl(loc.lat, loc.lng, region.lat, region.lng)
                    }

                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (routeFromCarUrl != null) {
                                    launchMapsUri(routeFromCarUrl)
                                } else {
                                    launchMapsUri(chargerSearchUri, chargerSearchFallback)
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = EmeraldNominal.copy(alpha = 0.16f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (routeFromCarUrl != null) Icons.Rounded.Directions else Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = EmeraldNominal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = stringResource(region.labelRes),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (distanceKm != null) {
                                        val distText = if (distanceKm < 1.0) {
                                            stringResource(R.string.distance_from_car_m, (distanceKm * 1000.0).roundToInt())
                                        } else {
                                            stringResource(R.string.distance_from_car_km, distanceKm)
                                        }
                                        Text(
                                            text = distText,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.5.sp,
                                            color = S3xyCyan,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Text(
                                    text = stringResource(
                                        if (routeFromCarUrl != null) {
                                            R.string.route_from_car_action
                                        } else {
                                            R.string.open_in_maps_action
                                        }
                                    ),
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (routeFromCarUrl != null) {
                                Surface(
                                    color = ObsidianBackground,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.35f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            launchMapsUri(chargerSearchUri, chargerSearchFallback)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Search,
                                            contentDescription = stringResource(R.string.search_chargers_here_action),
                                            tint = EmeraldNominal,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.search_chargers_here_action),
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = EmeraldNominal,
                                            maxLines = 1
                                        )
                                    }
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = EmeraldNominal.copy(alpha = 0.8f),
                                    modifier = Modifier.size(18.dp)
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = null,
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun formatLocationAgeLabel(updatedAtMs: Long, nowMs: Long): String {
    if (updatedAtMs <= 0L) return stringResource(R.string.live_location_updated_just_now)
    val deltaSec = ((nowMs - updatedAtMs).coerceAtLeast(0L) / 1000L).toInt()
    return when {
        deltaSec < 15 -> stringResource(R.string.live_location_updated_just_now)
        deltaSec < 60 -> stringResource(R.string.live_location_updated_sec, deltaSec)
        deltaSec < 3600 -> stringResource(R.string.live_location_updated_min, deltaSec / 60)
        else -> stringResource(R.string.live_location_updated_hr, (deltaSec / 3600).coerceAtLeast(1))
    }
}

@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
@Composable
private fun LiveVehicleMapCard(
    location: VehicleLocationRecord,
    modifier: Modifier = Modifier
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Surface(
        color = ObsidianBackground,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier.clip(RoundedCornerShape(14.dp))
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = android.view.ViewGroup.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(AndroidColor.parseColor("#0B0E14"))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.loadsImagesAutomatically = true
                    settings.blockNetworkImage = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    settings.userAgentString = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36 S3XYDrive/1.0"
                    setOnTouchListener { view, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                                view.parent?.requestDisallowInterceptTouchEvent(true)
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                view.parent?.requestDisallowInterceptTouchEvent(false)
                            }
                        }
                        false
                    }
                    webChromeClient = android.webkit.WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: android.webkit.WebResourceRequest?
                        ): Boolean = true

                        override fun onPageFinished(view: WebView?, url: String?) {
                            pageLoaded = true
                            view?.evaluateJavascript(
                                buildUpdateMarkerJs(location),
                                null
                            )
                        }
                    }
                    loadDataWithBaseURL(
                        "https://teslamedia.onrender.com/",
                        buildDarkLeafletMapHtml(location),
                        "text/html",
                        "UTF-8",
                        null
                    )
                    webViewRef = this
                }
            },
            update = { view ->
                if (pageLoaded) {
                    view.evaluateJavascript(buildUpdateMarkerJs(location), null)
                }
            }
        )
    }
}

private fun buildUpdateMarkerJs(location: VehicleLocationRecord): String {
    val lat = String.format(Locale.US, "%.6f", location.lat)
    val lng = String.format(Locale.US, "%.6f", location.lng)
    val heading = location.heading?.roundToInt()?.let { ((it % 360) + 360) % 360 } ?: 0
    val accuracy = location.accuracy?.roundToInt()?.coerceAtLeast(0) ?: 0
    return "if(window.updateCarMarker){window.updateCarMarker($lat,$lng,$heading,$accuracy);}"
}

private fun buildDarkLeafletMapHtml(initial: VehicleLocationRecord): String {
    val lat = String.format(Locale.US, "%.6f", initial.lat)
    val lng = String.format(Locale.US, "%.6f", initial.lng)
    val heading = initial.heading?.roundToInt()?.let { ((it % 360) + 360) % 360 } ?: 0
    val accuracy = initial.accuracy?.roundToInt()?.coerceAtLeast(0) ?: 0
    val chargerPointsJs = GEORGIA_REGIONS.joinToString(",") { r ->
        "[${String.format(Locale.US, "%.4f", r.lat)},${String.format(Locale.US, "%.4f", r.lng)}]"
    }
    return """
<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1.0,maximum-scale=1.0,user-scalable=no"/>
<style>
  html,body,#map{margin:0;padding:0;width:100%;height:100%;background:#0b0e14;overflow:hidden;font-family:sans-serif;touch-action:none;user-select:none;}
  #map{position:relative;background:radial-gradient(circle at 50% 50%,#141c2c 0%,#0b0e14 80%);}
  #tiles,#overlay{position:absolute;inset:0;overflow:hidden;pointer-events:none;}
  .tile{position:absolute;width:256px;height:256px;opacity:0;transition:opacity .18s ease-out;will-change:transform;}
  .tile.loaded{opacity:1;}
  .tile.osm-dark{filter:invert(92%) hue-rotate(180deg) brightness(92%) contrast(92%) saturate(75%);}
  .car-pin{position:absolute;width:40px;height:40px;margin-left:-20px;margin-top:-20px;z-index:20;}
  .car-pulse{position:absolute;inset:2px;border-radius:50%;background:rgba(0,229,255,0.28);animation:pulse 2s ease-out infinite;}
  .car-core{position:absolute;left:11px;top:11px;width:18px;height:18px;border-radius:50%;background:#e31937;border:2.5px solid #ffffff;box-shadow:0 0 14px rgba(227,25,55,0.9);}
  .car-heading{position:absolute;left:15px;top:-2px;width:0;height:0;border-left:5px solid transparent;border-right:5px solid transparent;border-bottom:9px solid #00e5ff;transform-origin:5px 22px;}
  .acc-ring{position:absolute;border-radius:50%;border:1px solid rgba(0,229,255,0.55);background:rgba(0,229,255,0.12);transform:translate(-50%,-50%);z-index:10;}
  .hub-dot{position:absolute;width:10px;height:10px;margin-left:-5px;margin-top:-5px;border-radius:50%;background:#10b981;border:2px solid #0b0e14;box-shadow:0 0 8px rgba(16,185,129,0.85);z-index:15;}
  .zoom-ctrls{position:absolute;right:10px;bottom:10px;z-index:30;display:flex;flex-direction:column;gap:6px;}
  .zbtn{width:30px;height:30px;border-radius:8px;border:1px solid rgba(255,255,255,0.18);background:rgba(15,20,30,0.86);color:#f4f4f5;font-size:17px;font-weight:700;display:flex;align-items:center;justify-content:center;cursor:pointer;}
  .attr{position:absolute;left:8px;bottom:6px;z-index:30;font-size:9px;color:#9ca3af;background:rgba(11,14,20,0.68);padding:2px 6px;border-radius:6px;}
  @keyframes pulse{0%{transform:scale(0.8);opacity:0.9;}100%{transform:scale(2.1);opacity:0;}}
</style>
</head>
<body>
<div id="map">
  <div id="tiles"></div>
  <div id="overlay"></div>
  <div class="zoom-ctrls">
    <button class="zbtn" id="zIn" type="button">+</button>
    <button class="zbtn" id="zOut" type="button">−</button>
  </div>
  <div class="attr" id="attr">© Carto / OSM</div>
</div>
<script>
(function(){
  var providers = [
    { name: '© Carto Dark', cls: '', url: function(z,x,y){ return 'https://a.basemaps.cartocdn.com/dark_all/' + z + '/' + x + '/' + y + '.png'; } },
    { name: '© OpenStreetMap', cls: 'osm-dark', url: function(z,x,y){ return 'https://tile.openstreetmap.org/' + z + '/' + x + '/' + y + '.png'; } },
    { name: '© Esri', cls: '', url: function(z,x,y){ return 'https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/' + z + '/' + y + '/' + x; } }
  ];
  var state = { lat: $lat, lng: $lng, carLat: $lat, carLng: $lng, hdg: $heading, acc: $accuracy, zoom: 15 };
  var hubs = [$chargerPointsJs];
  var mapEl = document.getElementById('map');
  var tilesEl = document.getElementById('tiles');
  var overlayEl = document.getElementById('overlay');
  var attrEl = document.getElementById('attr');

  function latLngToWorld(lat, lng, z){
    var scale = 256 * Math.pow(2, z);
    var x = ((lng + 180) / 360) * scale;
    var sinLat = Math.sin(lat * Math.PI / 180);
    sinLat = Math.max(-0.9999, Math.min(0.9999, sinLat));
    var y = (0.5 - Math.log((1 + sinLat) / (1 - sinLat)) / (4 * Math.PI)) * scale;
    return { x: x, y: y };
  }
  function worldToLatLng(x, y, z){
    var scale = 256 * Math.pow(2, z);
    var lng = (x / scale) * 360 - 180;
    var n = Math.PI - (2 * Math.PI * y) / scale;
    var lat = (180 / Math.PI) * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n)));
    return { lat: lat, lng: lng };
  }

  function loadTile(img, z, tx, ty, pIdx){
    if (pIdx >= providers.length) return;
    var p = providers[pIdx];
    img.className = 'tile' + (p.cls ? (' ' + p.cls) : '');
    img.onload = function(){ img.classList.add('loaded'); attrEl.textContent = p.name; };
    img.onerror = function(){ loadTile(img, z, tx, ty, pIdx + 1); };
    img.src = p.url(z, tx, ty);
  }

  function render(){
    var w = mapEl.clientWidth || window.innerWidth || 360;
    var h = mapEl.clientHeight || window.innerHeight || 226;
    var z = state.zoom;
    var center = latLngToWorld(state.lat, state.lng, z);
    var originX = center.x - w / 2;
    var originY = center.y - h / 2;
    var maxTile = Math.pow(2, z);

    var minTx = Math.floor(originX / 256) - 1;
    var maxTx = Math.floor((originX + w) / 256) + 1;
    var minTy = Math.floor(originY / 256) - 1;
    var maxTy = Math.floor((originY + h) / 256) + 1;

    tilesEl.innerHTML = '';
    for (var ty = minTy; ty <= maxTy; ty++) {
      if (ty < 0 || ty >= maxTile) continue;
      for (var tx = minTx; tx <= maxTx; tx++) {
        var wrapX = ((tx % maxTile) + maxTile) % maxTile;
        var img = document.createElement('img');
        img.style.left = Math.round(tx * 256 - originX) + 'px';
        img.style.top = Math.round(ty * 256 - originY) + 'px';
        img.referrerPolicy = 'no-referrer';
        tilesEl.appendChild(img);
        loadTile(img, z, wrapX, ty, 0);
      }
    }

    overlayEl.innerHTML = '';
    hubs.forEach(function(pt){
      var wp = latLngToWorld(pt[0], pt[1], z);
      var sx = wp.x - originX, sy = wp.y - originY;
      if (sx < -20 || sy < -20 || sx > w + 20 || sy > h + 20) return;
      var dot = document.createElement('div');
      dot.className = 'hub-dot';
      dot.style.left = Math.round(sx) + 'px';
      dot.style.top = Math.round(sy) + 'px';
      overlayEl.appendChild(dot);
    });

    var carWp = latLngToWorld(state.carLat, state.carLng, z);
    var cx = carWp.x - originX, cy = carWp.y - originY;

    var mpp = 156543.03392 * Math.cos(state.carLat * Math.PI / 180) / Math.pow(2, z);
    var accPx = Math.max(24, Math.min(110, (Math.max(state.acc || 12, 12) / mpp) * 2));
    var ring = document.createElement('div');
    ring.className = 'acc-ring';
    ring.style.left = Math.round(cx) + 'px';
    ring.style.top = Math.round(cy) + 'px';
    ring.style.width = Math.round(accPx) + 'px';
    ring.style.height = Math.round(accPx) + 'px';
    overlayEl.appendChild(ring);

    var pin = document.createElement('div');
    pin.className = 'car-pin';
    pin.style.left = Math.round(cx) + 'px';
    pin.style.top = Math.round(cy) + 'px';
    var arrow = state.hdg > 0 ? '<div class="car-heading" style="transform:rotate(' + state.hdg + 'deg)"></div>' : '';
    pin.innerHTML = '<div class="car-pulse"></div>' + arrow + '<div class="car-core"></div>';
    overlayEl.appendChild(pin);
  }

  var drag = null;
  mapEl.addEventListener('pointerdown', function(e){
    if (e.target && e.target.classList && e.target.classList.contains('zbtn')) return;
    drag = { x: e.clientX, y: e.clientY, c: latLngToWorld(state.lat, state.lng, state.zoom) };
  });
  mapEl.addEventListener('pointermove', function(e){
    if (!drag) return;
    var ll = worldToLatLng(drag.c.x - (e.clientX - drag.x), drag.c.y - (e.clientY - drag.y), state.zoom);
    state.lat = Math.max(-85, Math.min(85, ll.lat));
    state.lng = ll.lng;
    render();
  });
  function endDrag(){ drag = null; }
  mapEl.addEventListener('pointerup', endDrag);
  mapEl.addEventListener('pointercancel', endDrag);

  document.getElementById('zIn').onclick = function(){ state.zoom = Math.min(18, state.zoom + 1); render(); };
  document.getElementById('zOut').onclick = function(){ state.zoom = Math.max(10, state.zoom - 1); render(); };
  window.addEventListener('resize', render);

  window.updateCarMarker = function(lat, lng, hdg, acc){
    var moved = Math.abs(lat - state.carLat) > 0.00005 || Math.abs(lng - state.carLng) > 0.00005;
    state.carLat = lat; state.carLng = lng; state.hdg = hdg || 0; state.acc = acc || 12;
    if (moved) { state.lat = lat; state.lng = lng; }
    render();
  };

  setTimeout(render, 30);
})();
</script>
</body>
</html>
""".trimIndent()
}
