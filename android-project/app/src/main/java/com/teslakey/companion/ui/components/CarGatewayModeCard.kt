package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.server.ActiveBleLinkRecord
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

/**
 * Car Gateway Mode (24/7 in-car phone bridge) toggle card with live Active BLE Device
 * status, Car Bridge arbitration status, and Battery Optimization exemption button.
 */
@Composable
fun CarGatewayModeCard(
    isCarGatewayMode: Boolean,
    isIgnoringBatteryOptimizations: Boolean,
    onToggleCarGatewayMode: (Boolean) -> Unit,
    onRequestIgnoreBatteryOptimizations: () -> Unit,
    activeBleLink: ActiveBleLinkRecord? = null,
    localDeviceId: String = "",
    isLocalBleConnected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isRemoteLinkFresh = TeslaMediaServerClient.isActiveBleLinkFresh(activeBleLink)
    val otherNonBridgeBleActive = isRemoteLinkFresh &&
        activeBleLink != null &&
        !activeBleLink.isCarGateway &&
        activeBleLink.deviceId.isNotBlank() &&
        activeBleLink.deviceId != localDeviceId

    val activeBleStatusText = when {
        isLocalBleConnected -> stringResource(R.string.active_ble_this_phone)
        isRemoteLinkFresh && activeBleLink != null -> activeBleLink.deviceLabel
        else -> stringResource(R.string.active_ble_none)
    }
    val hasAnyActiveBle = isLocalBleConnected || isRemoteLinkFresh

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (isCarGatewayMode) S3xyCyan.copy(alpha = 0.65f) else HairlineBorder
        ),
        modifier = modifier.fillMaxWidth()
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
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = stringResource(R.string.car_gateway_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isCarGatewayMode) S3xyCyan else TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.car_gateway_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                Switch(
                    checked = isCarGatewayMode,
                    onCheckedChange = onToggleCarGatewayMode,
                    colors = SwitchDefaults.colors(checkedTrackColor = S3xyCyan)
                )
            }

            // Live Active BLE Device Status
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (hasAnyActiveBle) EmeraldNominal.copy(alpha = 0.4f) else HairlineBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BluetoothConnected,
                        contentDescription = null,
                        tint = if (hasAnyActiveBle) EmeraldNominal else TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.active_ble_device_label),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                        Text(
                            text = activeBleStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasAnyActiveBle) EmeraldNominal else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = if (hasAnyActiveBle) EmeraldNominal else TextSecondary.copy(alpha = 0.4f),
                        shape = CircleShape,
                        modifier = Modifier.size(8.dp)
                    ) {}
                }
            }

            if (isCarGatewayMode) {
                val statusColor = if (otherNonBridgeBleActive) AmberWarning else S3xyCyan
                Surface(
                    color = statusColor.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (otherNonBridgeBleActive && activeBleLink != null) {
                                stringResource(R.string.car_gateway_yield_status, activeBleLink.deviceLabel)
                            } else {
                                stringResource(R.string.car_gateway_ready_online_status)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor
                        )
                        Text(
                            text = stringResource(R.string.car_gateway_active_summary),
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 10.5.sp,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.car_gateway_off_online_hint),
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }

            if (isIgnoringBatteryOptimizations) {
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldNominal,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.battery_opt_disabled_status),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldNominal
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onRequestIgnoreBatteryOptimizations,
                    border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BatteryChargingFull,
                        contentDescription = null,
                        tint = AmberWarning,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.battery_opt_disable_btn),
                        color = AmberWarning,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        }
    }
}
