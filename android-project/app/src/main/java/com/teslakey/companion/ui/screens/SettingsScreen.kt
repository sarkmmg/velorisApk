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
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.nfc.NfcKeyCardUiState
import com.teslakey.companion.server.RtdbWriteResult
import com.teslakey.companion.server.TeslaMediaUploadState
import com.teslakey.companion.ui.components.CarGatewayModeCard
import com.teslakey.companion.ui.components.NfcKeyCardCard
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.components.S3xyDriveWordmark
import com.teslakey.companion.ui.components.S3xyMirrorCard
import com.teslakey.companion.ui.components.TeslaMediaLogo
import com.teslakey.companion.ui.components.VehicleAppearanceSheet
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.components.VehiclePaints
import com.teslakey.companion.ui.components.VehicleVinDetailsCard
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import com.teslakey.companion.update.AppUpdateUiState
import com.teslakey.companion.update.ManualUpdateCheckStatus
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    config: BridgeConfig,
    uploadState: TeslaMediaUploadState,
    currentLanguage: String,
    publicKeyPem: String?,
    onChangeLanguage: (String) -> Unit,
    onSelectAppearance: (modelId: String, paintHex: String) -> Unit,
    onUpdateTpmsMinBar: (Double) -> Unit,
    onChangePersonalTheme: (String) -> Unit,
    isSigningInGoogle: Boolean = false,
    googleAuthError: String? = null,
    onSignInWithGoogle: () -> Unit,
    onSignOutAccount: () -> Unit,
    onRefreshTrustedDevices: suspend () -> Unit,
    onDisconnectTrustedDevice: suspend (String) -> RtdbWriteResult,
    onAdminWriteGlobalTheme: suspend (String) -> RtdbWriteResult,
    onToggleUploadTelemetry: (Boolean) -> Unit,
    isIgnoringBatteryOptimizations: Boolean = false,
    onToggleCarGatewayMode: (Boolean) -> Unit = {},
    onRequestIgnoreBatteryOptimizations: () -> Unit = {},
    isMirroring: Boolean = false,
    mirrorWidth: Int = 0,
    mirrorHeight: Int = 0,
    mirrorFramesSent: Long = 0L,
    isMirrorAccessibilityEnabled: Boolean = false,
    onToggleMirroring: (Boolean) -> Unit = {},
    onOpenMirrorAccessibilitySettings: () -> Unit = {},
    onOpenAppInfo: () -> Unit = {},
    onSendNow: () -> Unit,
    onOpenQrPairing: () -> Unit,
    onClearWebCache: () -> Unit,
    updateUiState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForUpdates: () -> Unit = {},
    onResetBleKey: () -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onResetAll: () -> Unit,
    nfcKeyCardState: NfcKeyCardUiState = NfcKeyCardUiState(),
    onToggleNfcKeyCard: (Boolean) -> Unit = {},
    onRegenerateNfcKey: () -> Unit = {},
    onOpenNfcSettings: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current
    var vehicleId by remember(config.vehicleId) { mutableStateOf(config.vehicleId) }
    var vin by remember(config.vin) { mutableStateOf(config.vin) }
    var serverBaseUrl by remember(config.serverBaseUrl) { mutableStateOf(config.serverBaseUrl) }
    var tpmsSliderValue by remember(config.vin, config.tpmsMinBar) { mutableFloatStateOf(config.tpmsMinBar.toFloat()) }
    var requireBiometric by remember(config.requireBiometricConfirmation) { mutableStateOf(config.requireBiometricConfirmation) }
    var cacheCleared by remember { mutableStateOf(false) }
    var keyCopied by remember { mutableStateOf(false) }
    var savedBanner by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var adminExpanded by remember { mutableStateOf(false) }
    var adminStatusMsg by remember { mutableStateOf<String?>(null) }

    val modelPreset = VehicleModelPreset.resolve(config.vehicleModelId, config.vin)
    val decodedVinInfo = remember(vin) { VinUtils.parseVinInfo(vin) }

    LaunchedEffect(config.userKey) {
        onRefreshTrustedDevices()
    }

    if (showAppearanceSheet) {
        VehicleAppearanceSheet(
            vin = config.vin,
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

        // Permanent Firebase RTDB Namespace & Google Sign-In Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f))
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
                        text = stringResource(R.string.rtdb_namespace_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Surface(
                        color = EmeraldNominal.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = stringResource(R.string.status_connected),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldNominal,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Text(
                    text = "/teslamedia/${config.userKey}",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = S3xyCyan
                )

                if (config.googleAccountEmail.isNotBlank()) {
                    Text(
                        text = config.googleAccountEmail,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    Text(
                        text = stringResource(R.string.rtdb_guest_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                if (!googleAuthError.isNullOrBlank()) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = googleAuthError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSignInWithGoogle,
                        enabled = !isSigningInGoogle,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(42.dp)
                    ) {
                        if (isSigningInGoogle) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Login,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    if (config.googleAccountEmail.isNotBlank()) R.string.google_switch_account_btn
                                    else R.string.google_signin_btn
                                ),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                    if (config.googleAccountEmail.isNotBlank() || config.linkedUserKey.isNotBlank()) {
                        OutlinedButton(
                            onClick = onSignOutAccount,
                            enabled = !isSigningInGoogle,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Text(stringResource(R.string.google_signout_btn), color = TextSecondary, fontSize = 12.sp)
                        }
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
                    Text(
                        text = stringResource(
                            if (uploadState.lastSuccessEpochMs > 0L) R.string.status_connected
                            else R.string.last_upload_never
                        ),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = if (uploadState.lastSuccessEpochMs > 0L) EmeraldNominal else TextSecondary
                    )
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
                        onClick = onOpenQrPairing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextPrimary)
                        Text(stringResource(R.string.link_new_device_btn), color = TextPrimary, modifier = Modifier.padding(start = 6.dp), fontSize = 12.sp)
                    }
                }
            }
        }

        // Car Gateway Mode (24/7 In-Car Phone Bridge — Galaxy S8 Android 9+)
        CarGatewayModeCard(
            isCarGatewayMode = config.isCarGatewayMode,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            onToggleCarGatewayMode = onToggleCarGatewayMode,
            onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations
        )

        // S3XY Mirror (Screen Mirroring + Remote Touch Control)
        S3xyMirrorCard(
            isMirroring = isMirroring,
            mirrorWidth = mirrorWidth,
            mirrorHeight = mirrorHeight,
            framesSent = mirrorFramesSent,
            isAccessibilityEnabled = isMirrorAccessibilityEnabled,
            onToggleMirroring = onToggleMirroring,
            onOpenAccessibilitySettings = onOpenMirrorAccessibilitySettings,
            onOpenAppInfo = onOpenAppInfo
        )

        // Tesla NFC Key Card (HCE — Host Card Emulation)
        NfcKeyCardCard(
            state = nfcKeyCardState,
            onToggleEnabled = onToggleNfcKeyCard,
            onRegenerateKey = onRegenerateNfcKey,
            onOpenNfcSettings = onOpenNfcSettings
        )

        // Trusted Devices Card (/teslamedia/{userKey}/devices/{deviceId})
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
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Devices, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.trusted_devices_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
                Text(
                    text = stringResource(R.string.trusted_devices_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                if (uploadState.trustedDevices.isEmpty()) {
                    Text(
                        text = stringResource(R.string.trusted_devices_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    uploadState.trustedDevices.forEach { device ->
                        val isThisPhone = device.deviceId == config.deviceId
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isThisPhone) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = if (isThisPhone) "${device.label} (${stringResource(R.string.this_device_tag)})" else device.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = device.deviceId,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.sp,
                                        color = TextSecondary
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch { onDisconnectTrustedDevice(device.deviceId) }
                                    },
                                    border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.7f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(Icons.Rounded.LinkOff, contentDescription = null, tint = TeslaCrimson, modifier = Modifier.size(14.dp))
                                    Text(
                                        text = stringResource(R.string.disconnect_server),
                                        color = TeslaCrimson,
                                        fontSize = 11.sp,
                                        modifier = Modifier.padding(start = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Personal Theme, Per-VIN TPMS Threshold, Language, VIN & BLE Key Settings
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
                    text = stringResource(R.string.theme_personal_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = config.effectiveTheme == SecurePrefsRepository.THEME_S3XY,
                        onClick = { onChangePersonalTheme(SecurePrefsRepository.THEME_S3XY) },
                        label = { Text(stringResource(R.string.theme_s3xy_label)) }
                    )
                    FilterChip(
                        selected = config.effectiveTheme == SecurePrefsRepository.THEME_CLASSIC,
                        onClick = { onChangePersonalTheme(SecurePrefsRepository.THEME_CLASSIC) },
                        label = { Text(stringResource(R.string.theme_classic_label)) }
                    )
                }

                HorizontalDivider(color = HairlineBorder)

                // Per-VIN TPMS Threshold (stored strictly under /vehicles/{VIN}/settings)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.tpms_min_bar_label),
                            style = MaterialTheme.typography.labelLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = String.format(Locale.US, "%.1f bar", tpmsSliderValue),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = S3xyCyan
                        )
                    }
                    Text(
                        text = stringResource(
                            R.string.tpms_per_vin_scope,
                            config.vin.ifBlank { "DEFAULT_VEHICLE" }
                        ),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                    Slider(
                        value = tpmsSliderValue,
                        onValueChange = { raw ->
                            val rounded = (raw * 10f).roundToInt() / 10f
                            tpmsSliderValue = rounded
                        },
                        onValueChangeFinished = {
                            onUpdateTpmsMinBar(tpmsSliderValue.toDouble())
                        },
                        valueRange = 1.8f..3.5f,
                        steps = 16,
                        colors = SliderDefaults.colors(
                            thumbColor = S3xyCyan,
                            activeTrackColor = S3xyCyan
                        )
                    )
                }

                HorizontalDivider(color = HairlineBorder)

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
                            Text(
                                text = decodedVinInfo?.shortTitle?.takeIf { it.isNotBlank() } ?: modelPreset.displayName,
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = vin,
                    onValueChange = {
                        vin = it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(17)
                        savedBanner = false
                    },
                    label = { Text(stringResource(R.string.vin_label)) },
                    placeholder = { Text(stringResource(R.string.vin_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (decodedVinInfo != null) {
                    VehicleVinDetailsCard(vinInfo = decodedVinInfo)
                }

                // Editable Car Browser Base URL (default https://teslamedia.onrender.com)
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

        // Admin Section — STRICTLY visible ONLY when userKey == "sarkmmg"
        if (config.isAdmin) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { adminExpanded = !adminExpanded },
                        colors = ButtonDefaults.buttonColors(containerColor = AmberWarning.copy(alpha = 0.22f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.admin_panel_button),
                            color = AmberWarning,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }

                    if (adminExpanded) {
                        Text(
                            text = stringResource(R.string.admin_global_theme_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = uploadState.globalDefaultTheme == SecurePrefsRepository.THEME_S3XY,
                                onClick = {
                                    scope.launch {
                                        val res = onAdminWriteGlobalTheme(SecurePrefsRepository.THEME_S3XY)
                                        adminStatusMsg = if (res is RtdbWriteResult.Success) "defaultTheme = s3xy" else (res as RtdbWriteResult.Error).message
                                    }
                                },
                                label = { Text("Global: S3XY") }
                            )
                            FilterChip(
                                selected = uploadState.globalDefaultTheme == SecurePrefsRepository.THEME_CLASSIC,
                                onClick = {
                                    scope.launch {
                                        val res = onAdminWriteGlobalTheme(SecurePrefsRepository.THEME_CLASSIC)
                                        adminStatusMsg = if (res is RtdbWriteResult.Success) "defaultTheme = classic" else (res as RtdbWriteResult.Error).message
                                    }
                                },
                                label = { Text("Global: Classic") }
                            )
                        }
                        if (!adminStatusMsg.isNullOrBlank()) {
                            Text(
                                text = adminStatusMsg.orEmpty(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = EmeraldNominal
                            )
                        }
                    }
                }
            }
        }

        // About & App Updates Section with Disclaimer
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
                            text = stringResource(
                                R.string.app_version_label,
                                BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
                            ),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                val isCheckingUpdates = updateUiState.manualCheckStatus == ManualUpdateCheckStatus.CHECKING
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !isCheckingUpdates && !updateUiState.isDownloading,
                    border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    if (isCheckingUpdates) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = S3xyCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.update_checking_label),
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.update_check_button),
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (updateUiState.manualCheckStatus == ManualUpdateCheckStatus.UP_TO_DATE) {
                    Surface(
                        color = EmeraldNominal.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(
                                R.string.update_up_to_date,
                                BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldNominal,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                } else if (updateUiState.manualCheckStatus == ManualUpdateCheckStatus.ERROR && !updateUiState.manualCheckError.isNullOrBlank()) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = updateUiState.manualCheckError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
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
