package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.obd2.Obd2ScannerManager
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

/**
 * OBD2 / CAN-bus Bluetooth Scanner pairing & quick-connect card shown inside the unified Connect screen.
 * Once connected, the "OBD2 სკანერი" item automatically appears in the side navigation Drawer.
 */
@Composable
fun Obd2ConnectCard(
    onOpenObd2Screen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by Obd2ScannerManager.state.collectAsState()
    var showDevicePicker by remember { mutableStateOf(false) }
    val showDot = rememberFeatureUnseen(FeatureHighlightStore.FEATURE_OBD2)

    LaunchedEffect(Unit) {
        Obd2ScannerManager.init(context)
    }

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (state.isConnected) EmeraldNominal.copy(alpha = 0.55f) else HairlineBorder
        ),
        modifier = modifier.fillMaxWidth()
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
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = null,
                    tint = if (state.isConnected) EmeraldNominal else S3xyCyan,
                    modifier = Modifier.size(20.dp)
                )
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "OBD2 სკანერი (CAN-Bus)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    TeslaBlueDot(visible = showDot, size = 7.dp)
                }
                Surface(
                    color = if (state.isConnected) EmeraldNominal.copy(alpha = 0.16f) else SurfaceElevated,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = if (state.isConnected) "● დაკავშ." else "არაა მიბმული",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (state.isConnected) EmeraldNominal else TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = "მიაბი ELM327 / OBDLink MX+ / vLinker Bluetooth სკანერი ბატარეის რეალური სიცოცხლის (SoH %, Buffer kWh), უჯრედების ბალანსის და მუდმივი დიაგნოსტიკისთვის. დაკავშირებისას გვერდითა მენიუში დაემატება „OBD2 სკანერი“.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                lineHeight = 16.5.sp
            )

            if (state.isConnected) {
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = EmeraldNominal, modifier = Modifier.size(16.dp))
                            Text(
                                text = state.adapterName,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        state.adapterVoltageV?.let { v ->
                            Text(
                                text = "${String.format(java.util.Locale.US, "%.1f", v)}V",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldNominal
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenObd2Screen,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                        Text(" OBD2 გახსნა", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { Obd2ScannerManager.disconnect() },
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(40.dp)
                    ) {
                        Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = TeslaCrimson, modifier = Modifier.size(15.dp))
                        Text(" გათიშვა", fontSize = 11.5.sp, color = TeslaCrimson)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.savedAdapterAddress.isNotBlank()) {
                        Button(
                            onClick = {
                                FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_OBD2)
                                Obd2ScannerManager.connect(state.savedAdapterAddress, state.savedAdapterName, context)
                            },
                            enabled = !state.isConnecting,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            if (state.isConnecting) {
                                CircularProgressIndicator(color = TextPrimary, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Text(
                                    text = "მიბმა: ${state.savedAdapterName.take(14)}",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            FeatureHighlightStore.markSeen(FeatureHighlightStore.FEATURE_OBD2)
                            Obd2ScannerManager.refreshBondedDevices(context)
                            showDevicePicker = true
                        },
                        enabled = !state.isConnecting,
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.55f)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(15.dp))
                        Text(" სკანერის არჩევა", fontSize = 11.5.sp, color = TextPrimary, maxLines = 1)
                    }
                }

                if (showDevicePicker) {
                    if (state.bondedDevices.isEmpty()) {
                        Text(
                            text = "დაწყვილებული Bluetooth სკანერი ვერ მოიძებნა — ჯერ დააწყვილე ტელეფონის Bluetooth პარამეტრებში.",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.bondedDevices.take(8).forEach { dev ->
                                Surface(
                                    color = SurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(
                                        1.dp,
                                        if (dev.looksLikeObd) S3xyCyan.copy(alpha = 0.45f) else HairlineBorder
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showDevicePicker = false
                                            Obd2ScannerManager.connect(dev.address, dev.name, context)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Bluetooth,
                                                contentDescription = null,
                                                tint = if (dev.looksLikeObd) S3xyCyan else TextSecondary,
                                                modifier = Modifier.size(15.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = dev.name,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = TextPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = dev.address,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 10.sp,
                                                    color = TextSecondary
                                                )
                                            }
                                        }
                                        Text(
                                            text = if (dev.looksLikeObd) "OBD2 · მიბმა" else "მიბმა",
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = S3xyCyan
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.isConnected || state.savedAdapterAddress.isNotBlank()) {
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "ავტო-დაკავშირება + ბანკების კონტროლი",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (state.standbyForCarSleep) {
                                    "😴 ძილის დაცვა: ჩაკეტილზე პაუზაშია, გაღებაზე მიებმება"
                                } else {
                                    "გაღებაზე/მგზავრობაზე თავისით ებმება და აკონტროლებს ანომალიებს"
                                },
                                fontSize = 10.sp,
                                color = if (state.standbyForCarSleep) S3xyCyan else TextSecondary,
                                lineHeight = 13.5.sp
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = state.autoConnectEnabled,
                            onCheckedChange = { Obd2ScannerManager.setAutoConnectEnabled(it) },
                            colors = androidx.compose.material3.SwitchDefaults.colors(
                                checkedThumbColor = TextPrimary,
                                checkedTrackColor = EmeraldNominal
                            )
                        )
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
}
