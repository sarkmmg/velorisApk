package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.obd2.Obd2ScannerManager
import com.teslakey.companion.ui.components.FeatureHighlightStore
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun Obd2ScannerScreen(
    onOpenConnect: () -> Unit
) {
    val state by Obd2ScannerManager.state.collectAsState()
    val live = state.liveData

    LaunchedEffect(Unit) {
        FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_OBD2)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Status Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(
                1.dp,
                if (state.isConnected) EmeraldNominal.copy(alpha = 0.55f) else HairlineBorder
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = if (state.isConnected) EmeraldNominal else S3xyCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Text(
                                text = "OBD2 / CAN-Bus სკანერი",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (state.isConnected) {
                                    "● დაკავშირებულია: ${state.adapterName}"
                                } else {
                                    "გათიშულია — დააკავშირე Connect მენიუდან"
                                },
                                fontSize = 11.sp,
                                color = if (state.isConnected) EmeraldNominal else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    state.adapterVoltageV?.let { v ->
                        Surface(
                            color = S3xyCyan.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.4f))
                        ) {
                            Text(
                                text = "${String.format(Locale.US, "%.1f", v)}V",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = S3xyCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                // Continuous Monitor Toggle
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "მუდმივი ლაივ კონტროლი",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "ავტომატური CAN წაკითხვა ყოველ 3.5 წამში",
                                fontSize = 10.5.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = state.continuousMonitor,
                            onCheckedChange = { Obd2ScannerManager.setContinuousMonitor(it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = TextPrimary,
                                checkedTrackColor = EmeraldNominal
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.isConnected) {
                        Button(
                            onClick = { Obd2ScannerManager.pollOnceNow() },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" წაკითხვა", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { Obd2ScannerManager.disconnect() },
                            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = TeslaCrimson, modifier = Modifier.size(16.dp))
                            Text(" გათიშვა", fontSize = 12.sp, color = TeslaCrimson, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = onOpenConnect,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text("Connect-იდან სკანერის მიბმა", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (!state.lastError.isNullOrBlank()) {
                    Text(
                        text = "⚠️ ${state.lastError}",
                        fontSize = 11.sp,
                        color = AmberWarning
                    )
                }
            }
        }

        // Real CAN-bus Battery Health (SoH + Nominal Full Pack + Energy Buffer)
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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null, tint = EmeraldNominal, modifier = Modifier.size(18.dp))
                        Text(
                            text = "ბატარეის რეალური სიცოცხლე (CAN)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = live.realSohPct?.let { "${String.format(Locale.US, "%.1f", it)}%" } ?: "—",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = EmeraldNominal
                    )
                }

                val pctFrac = ((live.realSohPct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(SurfaceElevated)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(pctFrac)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(EmeraldNominal)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ObdMetricBox(
                        label = "სრული ტევადობა",
                        value = live.nominalFullPackKwh?.let { "$it kWh" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    ObdMetricBox(
                        label = "დარჩენილი",
                        value = live.nominalRemainingKwh?.let { "$it kWh" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    ObdMetricBox(
                        label = "რეზერვი (Buffer)",
                        value = live.energyBufferKwh?.let { "$it kWh" } ?: "—",
                        accent = S3xyCyan,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Cell Balance & HV Pack
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = "უჯრედების ბალანსი და ძაბვა",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ObdMetricBox(
                        label = "Min უჯრედი",
                        value = live.cellMinV?.let { "${String.format(Locale.US, "%.3f", it)} V" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    ObdMetricBox(
                        label = "Max უჯრედი",
                        value = live.cellMaxV?.let { "${String.format(Locale.US, "%.3f", it)} V" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    ObdMetricBox(
                        label = "დისბალანსი Δ",
                        value = live.cellImbalanceMv?.let { "$it mV" } ?: "—",
                        accent = if ((live.cellImbalanceMv ?: 0) > 25) AmberWarning else EmeraldNominal,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ObdMetricBox(
                        label = "HV ძაბვა",
                        value = live.packVoltageV?.let { "$it V" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    ObdMetricBox(
                        label = "დენი",
                        value = live.packCurrentA?.let { "$it A" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    ObdMetricBox(
                        label = "უჯრედის ტემპ.",
                        value = if (live.cellMinTempC != null && live.cellMaxTempC != null) {
                            "${live.cellMinTempC.toInt()}..${live.cellMaxTempC.toInt()}°C"
                        } else "—",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // DTC Fault Scanner
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.BugReport, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(18.dp))
                        Text(
                            text = "დიაგნოსტიკური კოდები (DTC)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }
                    OutlinedButton(
                        onClick = { Obd2ScannerManager.scanDtcNow() },
                        enabled = state.isConnected,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("სკანირება", fontSize = 11.sp, color = TextPrimary)
                    }
                }

                if (live.dtcCodes.isEmpty()) {
                    Text(
                        text = "✅ OBD2 შეცდომის კოდები არ არის ნაპოვნი",
                        fontSize = 11.5.sp,
                        color = EmeraldNominal
                    )
                } else {
                    live.dtcCodes.forEach { code ->
                        Surface(
                            color = TeslaCrimson.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "⚠️ $code",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TeslaCrimson,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                val tsText = if (live.lastUpdatedMs > 0L) {
                    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(live.lastUpdatedMs))
                } else "—"
                Text(
                    text = "CAN ფრეიმები: ${live.rawFramesRead} · ბოლო წაკითხვა: $tsText · ${state.protocolLabel}",
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun ObdMetricBox(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color = TextPrimary
) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                fontSize = 9.5.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
