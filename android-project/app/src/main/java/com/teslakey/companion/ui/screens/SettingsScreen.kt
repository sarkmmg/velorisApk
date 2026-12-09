package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.BuildConfig
import com.teslakey.companion.R
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.PairStatus
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.TeslaMediaUploadState
import com.teslakey.companion.ui.components.S3xyDriveWordmark
import com.teslakey.companion.ui.components.TeslaMediaLogo
import com.teslakey.companion.ui.components.UpdatedAgoText
import com.teslakey.companion.ui.components.VehicleAppearanceSheet
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.components.VehiclePaints
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    config: BridgeConfig,
    uploadState: TeslaMediaUploadState,
    currentLanguage: String,
    publicKeyPem: String?,
    onChangeLanguage: (String) -> Unit,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onToggleUploadTelemetry: (Boolean) -> Unit,
    onSendNow: () -> Unit,
    onDisconnectServer: () -> Unit,
    onOpenQrPairing: () -> Unit,
    onClearWebCache: () -> Unit,
    onResetBleKey: () -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onResetAll: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var vehicleId by remember(config) { mutableStateOf(config.vehicleId) }
    var vin by remember(config) { mutableStateOf(config.vin) }
    var serverBaseUrl by remember(config) { mutableStateOf(config.serverBaseUrl) }
    var requireBiometric by remember(config) { mutableStateOf(config.requireBiometricConfirmation) }
    var cacheCleared by remember { mutableStateOf(false) }
    var keyCopied by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }

    val modelPreset = VehicleModelPreset.resolve(config.vehicleModelId, config.vin)

    if (showAppearanceSheet) {
        VehicleAppearanceSheet(
            selectedModel = modelPreset,
            selectedPaintHex = config.vehiclePaintHex,
            onSelectAppearance = onSelectAppearance,
            onDismiss = { showAppearanceSheet = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        // TeslaMedia Server Connection & Telemetry Upload Card
        val statusColor = when (uploadState.pairStatus) {
            PairStatus.CONNECTED -> EmeraldNominal
            PairStatus.EXPIRED -> AmberWarning
            PairStatus.NOT_CONNECTED -> TextSecondary
        }
        val statusLabelRes = when (uploadState.pairStatus) {
            PairStatus.CONNECTED -> R.string.status_connected
            PairStatus.EXPIRED -> R.string.status_expired
            PairStatus.NOT_CONNECTED -> R.string.status_not_connected
        }

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, if (uploadState.pairStatus == PairStatus.CONNECTED) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.connect_teslamedia_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Surface(
                        color = statusColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = stringResource(statusLabelRes),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                if (uploadState.pairCode.isNotBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pair_code_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            text = uploadState.pairCode,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.last_upload_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    if (uploadState.lastSuccessEpochMs > 0L) {
                        UpdatedAgoText(updatedAtEpochMs = uploadState.lastSuccessEpochMs, color = EmeraldNominal)
                    } else {
                        Text(
                            text = stringResource(R.string.last_upload_never),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }

                if (!uploadState.lastError.isNullOrBlank()) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = uploadState.lastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.upload_telemetry_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.upload_telemetry_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = uploadState.uploadEnabled,
                        onCheckedChange = onToggleUploadTelemetry,
                        colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uploadState.pairStatus == PairStatus.CONNECTED) {
                        Button(
                            onClick = onSendNow,
                            enabled = !uploadState.isUploading,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(stringResource(R.string.send_now), fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onDisconnectServer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(stringResource(R.string.disconnect_server), color = TextPrimary)
                        }
                    } else {
                        Button(
                            onClick = onOpenQrPairing,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Rounded.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.scan_qr_again),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Vehicle Preferences, Language, VIN & BLE Key Settings
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.language_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = currentLanguage == LocaleHelper.LANG_KA,
                        onClick = { onChangeLanguage(LocaleHelper.LANG_KA) },
                        label = { Text("ქართული (KA)") }
                    )
                    FilterChip(
                        selected = currentLanguage == LocaleHelper.LANG_EN,
                        onClick = { onChangeLanguage(LocaleHelper.LANG_EN) },
                        label = { Text("English (EN)") }
                    )
                }

                // Vehicle Appearance selector row
                OutlinedButton(
                    onClick = { showAppearanceSheet = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.customize_vehicle), color = TextPrimary)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = VehiclePaints.colorForHex(config.vehiclePaintHex),
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier.size(14.dp)
                            ) {}
                            Text(modelPreset.displayName, color = TextSecondary, fontSize = 12.sp)
                        }
                    }
                }

                OutlinedTextField(
                    value = vin,
                    onValueChange = {
                        vin = it.uppercase().take(17)
                        savedBanner = false
                    },
                    label = { Text(stringResource(R.string.vin_label)) },
                    placeholder = { Text(stringResource(R.string.vin_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Editable Server Base URL (default https://teslamedia.onrender.com)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = serverBaseUrl,
                        onValueChange = {
                            serverBaseUrl = it
                            savedBanner = false
                        },
                        label = { Text(stringResource(R.string.server_base_url_label)) },
                        placeholder = { Text(stringResource(R.string.server_base_url_hint)) },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (serverBaseUrl.trim() != SecurePrefsRepository.DEFAULT_SERVER_BASE_URL) {
                        OutlinedButton(
                            onClick = {
                                serverBaseUrl = SecurePrefsRepository.DEFAULT_SERVER_BASE_URL
                                savedBanner = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.server_base_url_reset),
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                    }
                }

                // Google Sync Identity Info
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (config.googleAccountEmail.isNotBlank()) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.google_sync_title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (config.googleAccountEmail.isNotBlank()) config.googleAccountEmail else stringResource(R.string.google_sync_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (config.googleAccountEmail.isNotBlank()) EmeraldNominal else TextSecondary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.require_biometric_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    Switch(
                        checked = requireBiometric,
                        onCheckedChange = {
                            requireBiometric = it
                            savedBanner = false
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                    )
                }

                Button(
                    onClick = {
                        val normalized = SecurePrefsRepository.normalizeServerBaseUrl(serverBaseUrl)
                        serverBaseUrl = normalized
                        onSaveConfig(
                            config.copy(
                                vehicleId = vehicleId.trim(),
                                vin = vin.trim().uppercase(),
                                serverBaseUrl = normalized,
                                requireBiometricConfirmation = requireBiometric
                            )
                        )
                        savedBanner = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(
                        text = if (savedBanner) stringResource(R.string.settings_saved_banner)
                        else stringResource(R.string.save_settings),
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }

                if (!publicKeyPem.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(publicKeyPem))
                            keyCopied = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Text(
                            text = if (keyCopied) stringResource(R.string.public_key_copied)
                            else stringResource(R.string.copy_public_key_pem),
                            color = TextPrimary
                        )
                    }
                }

                OutlinedButton(
                    onClick = onResetBleKey,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text(stringResource(R.string.reset_ble_key), color = TextPrimary)
                }

                OutlinedButton(
                    onClick = {
                        onClearWebCache()
                        cacheCleared = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text(
                        text = if (cacheCleared) stringResource(R.string.cache_cleared_notice)
                        else stringResource(R.string.clear_cache_button),
                        color = TextPrimary
                    )
                }
            }
        }

        // About Section with Disclaimer
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TeslaMediaLogo(size = 32.dp, drawOuterBackground = true)
                    Column {
                        S3xyDriveWordmark(fontSize = 15.sp)
                        Text(
                            text = stringResource(R.string.app_version_label, BuildConfig.VERSION_NAME),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.app_description),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary
                )
                HorizontalDivider(color = HairlineBorder)
                Text(
                    text = stringResource(R.string.about_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        OutlinedButton(
            onClick = onResetAll,
            border = BorderStroke(1.dp, TeslaCrimson),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text(stringResource(R.string.sign_out), color = TeslaCrimson, fontWeight = FontWeight.SemiBold)
        }
    }
}
