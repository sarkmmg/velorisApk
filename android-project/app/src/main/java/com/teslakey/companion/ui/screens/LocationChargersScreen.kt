package com.teslakey.companion.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.EvStation
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Whatshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.teslakey.companion.R
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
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

private data class GeorgiaRegionLauncher(
    val labelRes: Int,
    val queryCity: String,
    val lat: Double,
    val lng: Double
)

private val GEORGIA_REGIONS = listOf(
    GeorgiaRegionLauncher(R.string.city_tbilisi, "Tbilisi, Georgia", 41.7151, 44.8271),
    GeorgiaRegionLauncher(R.string.city_tskneti, "Tskneti, Georgia", 41.6962, 44.7003),
    GeorgiaRegionLauncher(R.string.city_batumi, "Batumi, Georgia", 41.6168, 41.6367),
    GeorgiaRegionLauncher(R.string.city_kutaisi, "Kutaisi, Georgia", 42.2679, 42.6946),
    GeorgiaRegionLauncher(R.string.city_gori, "Gori, Georgia", 41.9842, 44.1158),
    GeorgiaRegionLauncher(R.string.city_gudauri, "Gudauri, Georgia", 42.4779, 44.4762),
    GeorgiaRegionLauncher(R.string.city_telavi, "Telavi, Georgia", 41.9198, 45.4731)
)

@Composable
fun LocationChargersScreen(
    vehicleSnapshot: VehicleSnapshot,
    telemetry: VehicleTelemetryPayload?,
    currentRssi: Int?,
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

    fun launchMapsQuery(uriString: String) {
        showHeaterPrompt = true
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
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

        // Vehicle & Driver Location Overview Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder),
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
                    Surface(
                        shape = CircleShape,
                        color = TeslaCrimson.copy(alpha = 0.18f),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.DirectionsCar,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.parked_location_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.parked_location_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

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
                        launchMapsQuery("geo:0,0?q=$q")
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

        // Connector Type & Power (kW) Filter Chips + Georgia EV Chargers Launchers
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

                GEORGIA_REGIONS.forEach { region ->
                    val encodedQuery = Uri.encode(buildChargerQuery(region.queryCity))
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                launchMapsQuery("geo:${region.lat},${region.lng}?q=$encodedQuery")
                            }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = EmeraldNominal.copy(alpha = 0.16f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = EmeraldNominal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(region.labelRes),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = stringResource(R.string.open_in_maps_action),
                                    fontSize = 11.sp,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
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
