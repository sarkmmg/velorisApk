package com.teslakey.companion.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.BuildConfig
import com.teslakey.companion.R
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.data.TrustedDeviceRecord
import com.teslakey.companion.nfc.NfcKeyCardUiState
import com.teslakey.companion.server.ActiveBleLinkRecord
import com.teslakey.companion.server.RtdbWriteResult
import com.teslakey.companion.server.TeslaMediaUploadState
import com.teslakey.companion.ui.components.CarGatewayModeCard
import com.teslakey.companion.ui.components.NfcKeyCardCard
import com.teslakey.companion.ui.components.TeslaTokenVaultCard
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.components.S3xyMirrorCard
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
import com.teslakey.companion.update.AppUpdater
import com.teslakey.companion.update.ManualUpdateCheckStatus
import com.teslakey.companion.update.ReleaseHistoryItem
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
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
    activeBleLink: ActiveBleLinkRecord? = null,
    isLocalBleConnected: Boolean = false,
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
    onOpenNfcSettings: () -> Unit = {},
    onSelectFleetVehicle: ((vin: String, displayName: String) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var vin by remember(config.vin) { mutableStateOf(config.vin) }
    var serverBaseUrl by remember(config.serverBaseUrl) { mutableStateOf(config.serverBaseUrl) }
    var requireBiometric by remember(config.requireBiometricConfirmation) {
        mutableStateOf(config.requireBiometricConfirmation)
    }
    var tpmsSliderBar by remember(config.tpmsMinBar) {
        mutableFloatStateOf(config.tpmsMinBar.toFloat())
    }
    var savedBanner by remember { mutableStateOf(false) }
    var copiedBanner by remember { mutableStateOf(false) }
    var cacheBanner by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }
    var showTrustedDevicesDialog by remember { mutableStateOf(false) }
    var showAdvancedSection by rememberSaveable { mutableStateOf(false) }
    var showAdminDialog by remember { mutableStateOf(false) }
    var adminStatusText by remember { mutableStateOf<String?>(null) }
    var busyDeviceId by remember { mutableStateOf<String?>(null) }

    val modelPreset = VehicleModelPreset.resolve(config.vehicleModelId, config.vin)
    val paintSwatchColor = VehiclePaints.colorForHex(config.vehiclePaintHex)
    val isAdmin = SecurePrefsRepository.isAdminUserKey(config.userKey)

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

    if (showTrustedDevicesDialog) {
        TrustedDevicesDialog(
            devices = uploadState.trustedDevices,
            localDeviceId = config.deviceId,
            busyDeviceId = busyDeviceId,
            onRefresh = { scope.launch { onRefreshTrustedDevices() } },
            onDisconnectDevice = { deviceId ->
                scope.launch {
                    busyDeviceId = deviceId
                    onDisconnectTrustedDevice(deviceId)
                    busyDeviceId = null
                }
            },
            onDismiss = { showTrustedDevicesDialog = false }
        )
    }

    if (showAdminDialog && isAdmin) {
        AlertDialog(
            onDismissRequest = { showAdminDialog = false },
            containerColor = SurfaceCard,
            title = {
                Text(
                    text = stringResource(R.string.admin_panel_button),
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.admin_global_theme_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "/teslamedia/_globalConfig/defaultTheme = \"${config.globalDefaultTheme}\"",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = S3xyCyan
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    adminStatusText = when (val res = onAdminWriteGlobalTheme(SecurePrefsRepository.THEME_S3XY)) {
                                        is RtdbWriteResult.Success -> "Saved global defaultTheme = \"s3xy\""
                                        is RtdbWriteResult.Error -> res.message
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("s3xy", color = TextPrimary, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    adminStatusText = when (val res = onAdminWriteGlobalTheme(SecurePrefsRepository.THEME_CLASSIC)) {
                                        is RtdbWriteResult.Success -> "Saved global defaultTheme = \"classic\""
                                        is RtdbWriteResult.Error -> res.message
                                    }
                                }
                            },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("classic", color = TextPrimary, maxLines = 1)
                        }
                    }
                    adminStatusText?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldNominal
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAdminDialog = false }) {
                    Text(stringResource(R.string.done_action), color = TextPrimary)
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ============================================================
        // SECTION 1: BRIDGE, NFC KEY & SCREEN MIRRORING
        // ============================================================
        SettingsSectionHeader(stringResource(R.string.settings_section_bridge))

        CarGatewayModeCard(
            isCarGatewayMode = config.isCarGatewayMode,
            isIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations,
            onToggleCarGatewayMode = onToggleCarGatewayMode,
            onRequestIgnoreBatteryOptimizations = onRequestIgnoreBatteryOptimizations,
            activeBleLink = activeBleLink,
            localDeviceId = config.deviceId,
            isLocalBleConnected = isLocalBleConnected
        )

        NfcKeyCardCard(
            state = nfcKeyCardState,
            onToggleEnabled = onToggleNfcKeyCard,
            onRegenerateKey = onRegenerateNfcKey,
            onOpenNfcSettings = onOpenNfcSettings
        )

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

        // ============================================================
        // SECTION 2: ACCOUNT, CLOUD SYNC & TRUSTED DEVICES (DIALOG)
        // ============================================================
        SettingsSectionHeader(stringResource(R.string.settings_section_account))

        TeslaTokenVaultCard(
            vin = config.vin,
            authRefreshKey = "${config.googleAccountEmail}:${config.userKey}:$isSigningInGoogle",
            onSignInWithGoogle = onSignInWithGoogle,
            onSelectFleetVehicle = onSelectFleetVehicle
        )

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = if (config.isLinked) EmeraldNominal else S3xyCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = config.googleAccountEmail.ifBlank {
                                    if (config.isLinked) config.userKey else stringResource(R.string.rtdb_namespace_title)
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "/teslamedia/${config.userKey}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                color = S3xyCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        color = if (config.isLinked) EmeraldNominal.copy(alpha = 0.16f) else AmberWarning.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (config.isLinked) {
                                stringResource(R.string.status_connected)
                            } else {
                                stringResource(R.string.status_not_connected)
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (config.isLinked) EmeraldNominal else AmberWarning,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                if (config.isLinked) {
                    val pairCode = remember(config.userKey) {
                        SecurePrefsRepository.computePairCode(config.userKey)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stringResource(R.string.pair_code_label)}: $pairCode",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                        val lastSyncText = if (uploadState.lastSuccessEpochMs > 0L) {
                            SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(uploadState.lastSuccessEpochMs))
                        } else {
                            stringResource(R.string.last_upload_never)
                        }
                        Text(
                            text = lastSyncText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                }

                googleAuthError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaCrimson
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (config.googleAccountEmail.isBlank()) {
                        Button(
                            onClick = onSignInWithGoogle,
                            enabled = !isSigningInGoogle,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            if (isSigningInGoogle) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = TextPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AccountCircle,
                                    contentDescription = null,
                                    tint = TextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.google_signin_btn),
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSignInWithGoogle,
                            enabled = !isSigningInGoogle,
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.google_switch_account_btn),
                                color = TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onSignOutAccount,
                            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.google_signout_btn),
                                color = TeslaCrimson,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                HorizontalDivider(color = HairlineBorder)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = stringResource(R.string.upload_telemetry_toggle),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.upload_telemetry_desc),
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenQrPairing,
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = S3xyCyan,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.link_new_device_btn),
                            color = S3xyCyan,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 5.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = onSendNow,
                        enabled = !uploadState.isUploading,
                        border = BorderStroke(1.dp, HairlineBorder),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.send_now),
                            color = TextPrimary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 5.dp)
                        )
                    }
                }

                uploadState.lastError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = TeslaCrimson
                    )
                }
            }
        }

        // Compact clickable Trusted Devices card — opens clean scrollable Dialog instead of long inline list
        val trustedCount = uploadState.trustedDevices.size
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable {
                    scope.launch { onRefreshTrustedDevices() }
                    showTrustedDevicesDialog = true
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = S3xyCyan.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Devices,
                                contentDescription = null,
                                tint = S3xyCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.trusted_devices_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (trustedCount > 0) {
                                stringResource(R.string.trusted_devices_count_subtitle, trustedCount)
                            } else {
                                stringResource(R.string.trusted_devices_empty_subtitle)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontSize = 11.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (trustedCount > 0) {
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, HairlineBorder)
                        ) {
                            Text(
                                text = trustedCount.toString(),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = S3xyCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // ============================================================
        // SECTION 3: VEHICLE (APPEARANCE, TPMS, VIN)
        // ============================================================
        SettingsSectionHeader(stringResource(R.string.settings_section_vehicle))

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showAppearanceSheet = true }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.customize_vehicle),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = modelPreset.displayName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(paintSwatchColor)
                                    .border(1.dp, Color.White.copy(alpha = 0.5f), CircleShape)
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

                // TPMS Low-Pressure Alert Slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                            text = String.format(Locale.US, "%.1f bar", tpmsSliderBar),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = S3xyCyan
                        )
                    }
                    Slider(
                        value = tpmsSliderBar,
                        onValueChange = { raw ->
                            tpmsSliderBar = ((raw * 10f).roundToInt() / 10f).coerceIn(2.0f, 3.2f)
                        },
                        onValueChangeFinished = {
                            onUpdateTpmsMinBar(tpmsSliderBar.toDouble())
                        },
                        valueRange = 2.0f..3.2f,
                        steps = 11,
                        colors = SliderDefaults.colors(
                            thumbColor = S3xyCyan,
                            activeTrackColor = S3xyCyan,
                            inactiveTrackColor = SurfaceElevated
                        )
                    )
                }

                HorizontalDivider(color = HairlineBorder)

                OutlinedTextField(
                    value = vin,
                    onValueChange = {
                        vin = it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(17)
                        savedBanner = false
                    },
                    label = { Text(stringResource(R.string.vin_label)) },
                    placeholder = { Text(stringResource(R.string.vin_hint)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth()
                )

                val decodedVinInfo = remember(vin) { VinUtils.parseVinInfo(vin) }
                if (decodedVinInfo != null) {
                    VehicleVinDetailsCard(vinInfo = decodedVinInfo)
                }

                Button(
                    onClick = {
                        onSaveConfig(
                            config.copy(
                                vin = vin.trim().uppercase(),
                                serverBaseUrl = SecurePrefsRepository.normalizeServerBaseUrl(serverBaseUrl),
                                requireBiometricConfirmation = requireBiometric
                            )
                        )
                        savedBanner = true
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.save_settings),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                if (savedBanner) {
                    Text(
                        text = stringResource(R.string.settings_saved_banner),
                        style = MaterialTheme.typography.labelLarge,
                        color = EmeraldNominal
                    )
                }
            }
        }

        // ============================================================
        // SECTION 4: APP & SECURITY (THEME, LANGUAGE, BIOMETRIC)
        // ============================================================
        SettingsSectionHeader(stringResource(R.string.settings_section_app))

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = config.effectiveTheme == SecurePrefsRepository.THEME_S3XY,
                        onClick = { onChangePersonalTheme(SecurePrefsRepository.THEME_S3XY) },
                        label = { Text(stringResource(R.string.theme_s3xy_label), maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                    FilterChip(
                        selected = config.effectiveTheme == SecurePrefsRepository.THEME_CLASSIC,
                        onClick = { onChangePersonalTheme(SecurePrefsRepository.THEME_CLASSIC) },
                        label = { Text(stringResource(R.string.theme_classic_label), maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                }

                HorizontalDivider(color = HairlineBorder)

                Text(
                    text = stringResource(R.string.language_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = currentLanguage == LocaleHelper.LANG_KA,
                        onClick = { onChangeLanguage(LocaleHelper.LANG_KA) },
                        label = { Text("ქართული", maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                    FilterChip(
                        selected = currentLanguage == LocaleHelper.LANG_EN,
                        onClick = { onChangeLanguage(LocaleHelper.LANG_EN) },
                        label = { Text("English", maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                            selectedLabelColor = TextPrimary
                        )
                    )
                }

                HorizontalDivider(color = HairlineBorder)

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
                        onCheckedChange = { checked ->
                            requireBiometric = checked
                            onSaveConfig(
                                config.copy(
                                    vin = vin.trim().uppercase(),
                                    serverBaseUrl = SecurePrefsRepository.normalizeServerBaseUrl(serverBaseUrl),
                                    requireBiometricConfirmation = checked
                                )
                            )
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                    )
                }
            }
        }

        // ============================================================
        // SECTION 5: ADVANCED & TECHNICAL (COLLAPSED BY DEFAULT)
        // ============================================================
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { showAdvancedSection = !showAdvancedSection }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_section_advanced),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.settings_section_advanced_sub),
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = if (showAdvancedSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                AnimatedVisibility(visible = showAdvancedSection) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HorizontalDivider(color = HairlineBorder)

                        OutlinedTextField(
                            value = serverBaseUrl,
                            onValueChange = {
                                serverBaseUrl = it.trim()
                                savedBanner = false
                            },
                            label = { Text(stringResource(R.string.server_base_url_label)) },
                            placeholder = { Text(stringResource(R.string.server_base_url_hint)) },
                            singleLine = true,
                            trailingIcon = {
                                TextButton(
                                    onClick = {
                                        serverBaseUrl = SecurePrefsRepository.DEFAULT_SERVER_BASE_URL
                                        savedBanner = false
                                    }
                                ) {
                                    Text(
                                        text = stringResource(R.string.server_base_url_reset),
                                        color = S3xyCyan,
                                        fontSize = 11.sp,
                                        maxLines = 1
                                    )
                                }
                            },
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                onSaveConfig(
                                    config.copy(
                                        vin = vin.trim().uppercase(),
                                        serverBaseUrl = SecurePrefsRepository.normalizeServerBaseUrl(serverBaseUrl),
                                        requireBiometricConfirmation = requireBiometric
                                    )
                                )
                                savedBanner = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(
                                text = stringResource(R.string.save_settings),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }

                        if (!publicKeyPem.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("S3XY Drive BLE Public Key", publicKeyPem))
                                    copiedBanner = true
                                },
                                border = BorderStroke(1.dp, HairlineBorder),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(42.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                                Text(
                                    text = stringResource(R.string.copy_public_key_pem),
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                            }
                            if (copiedBanner) {
                                Text(
                                    text = stringResource(R.string.public_key_copied),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldNominal
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = onResetBleKey,
                            border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Icon(Icons.Rounded.Key, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(16.dp))
                            Text(
                                text = stringResource(R.string.reset_ble_key),
                                color = AmberWarning,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                onClearWebCache()
                                cacheBanner = true
                            },
                            border = BorderStroke(1.dp, HairlineBorder),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                            Text(
                                text = stringResource(R.string.clear_cache_button),
                                color = TextPrimary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                        if (cacheBanner) {
                            Text(
                                text = stringResource(R.string.cache_cleared_notice),
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldNominal
                            )
                        }
                    }
                }
            }
        }

        // Strict Admin-only panel (visible ONLY when userKey == "sarkmmg")
        if (isAdmin) {
            OutlinedButton(
                onClick = {
                    adminStatusText = null
                    showAdminDialog = true
                },
                border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.7f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.AdminPanelSettings, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.admin_panel_button),
                    color = S3xyCyan,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }

        // About & In-App Update Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.about_section_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.app_version_label, BuildConfig.VERSION_NAME),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = TextSecondary
                    )
                }

                val isCheckingUpdate = updateUiState.manualCheckStatus == ManualUpdateCheckStatus.CHECKING
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !isCheckingUpdate && !updateUiState.isDownloading,
                    border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.65f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    if (isCheckingUpdate) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = S3xyCyan
                        )
                        Text(
                            text = stringResource(R.string.update_checking_label),
                            color = S3xyCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.update_check_button),
                            color = S3xyCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                when (updateUiState.manualCheckStatus) {
                    ManualUpdateCheckStatus.UP_TO_DATE -> {
                        Text(
                            text = stringResource(R.string.update_up_to_date, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldNominal
                        )
                    }
                    ManualUpdateCheckStatus.ERROR -> {
                        Text(
                            text = updateUiState.manualCheckError ?: stringResource(R.string.update_check_failed),
                            style = MaterialTheme.typography.bodySmall,
                            color = TeslaCrimson
                        )
                    }
                    else -> Unit
                }

                var showHistoryDialog by remember { mutableStateOf(false) }
                var loadingHistory by remember { mutableStateOf(false) }
                var historyItems by remember { mutableStateOf<List<ReleaseHistoryItem>>(emptyList()) }
                val historyUpdater = remember(context) { AppUpdater(context.applicationContext) }

                val showChangelogDot = com.teslakey.companion.ui.components.rememberFeatureUnseen(
                    com.teslakey.companion.ui.components.FeatureHighlightStore.FEATURE_CHANGELOG
                )

                OutlinedButton(
                    onClick = {
                        com.teslakey.companion.ui.components.FeatureHighlightStore.markSeen(
                            com.teslakey.companion.ui.components.FeatureHighlightStore.FEATURE_CHANGELOG
                        )
                        showHistoryDialog = true
                        if (historyItems.isEmpty() && !loadingHistory) {
                            loadingHistory = true
                            scope.launch {
                                try {
                                    historyItems = historyUpdater.fetchReleaseHistory(10)
                                } finally {
                                    loadingHistory = false
                                }
                            }
                        }
                    },
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.update_history_button),
                        color = TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                    com.teslakey.companion.ui.components.TeslaBlueDot(
                        visible = showChangelogDot,
                        size = 7.dp,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }

                if (showHistoryDialog) {
                    AlertDialog(
                        onDismissRequest = { showHistoryDialog = false },
                        containerColor = SurfaceCard,
                        shape = RoundedCornerShape(20.dp),
                        title = {
                            Text(
                                text = stringResource(R.string.update_history_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        },
                        text = {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 360.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                when {
                                    loadingHistory -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = S3xyCyan
                                            )
                                            Text(
                                                text = stringResource(R.string.update_history_loading),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    historyItems.isEmpty() -> {
                                        Text(
                                            text = stringResource(R.string.update_history_empty),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    else -> {
                                        historyItems.forEach { item ->
                                            Surface(
                                                color = SurfaceElevated,
                                                shape = RoundedCornerShape(12.dp),
                                                border = BorderStroke(1.dp, HairlineBorder),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(10.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = item.versionLabel,
                                                            fontFamily = FontFamily.Monospace,
                                                            fontSize = 12.sp,
                                                            fontWeight = FontWeight.Bold,
                                                            color = S3xyCyan
                                                        )
                                                        if (item.publishedDate.isNotBlank()) {
                                                            Text(
                                                                text = item.publishedDate,
                                                                fontFamily = FontFamily.Monospace,
                                                                fontSize = 10.5.sp,
                                                                color = TextSecondary
                                                            )
                                                        }
                                                    }
                                                    if (item.notes.isNotBlank()) {
                                                        Text(
                                                            text = item.notes,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = TextPrimary,
                                                            lineHeight = 16.sp
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showHistoryDialog = false }) {
                                Text(
                                    text = stringResource(R.string.update_history_close),
                                    color = S3xyCyan,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    )
                }

                Text(
                    text = stringResource(R.string.about_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }

        // Wipe Data & Reset
        OutlinedButton(
            onClick = onResetAll,
            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp)
        ) {
            Text(
                text = stringResource(R.string.sign_out),
                color = TeslaCrimson,
                fontWeight = FontWeight.SemiBold
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.9.sp,
        color = TextSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
    )
}

@Composable
private fun TrustedDevicesDialog(
    devices: List<TrustedDeviceRecord>,
    localDeviceId: String,
    busyDeviceId: String?,
    onRefresh: () -> Unit,
    onDisconnectDevice: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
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
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = null,
                        tint = S3xyCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "${stringResource(R.string.trusted_devices_title)} (${devices.size})",
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.send_now),
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.trusted_devices_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                if (devices.isEmpty()) {
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.trusted_devices_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    devices.forEach { device ->
                        val isCurrentDevice = device.deviceId == localDeviceId
                        val seenStr = if (device.lastSeen > 0L) {
                            SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(device.lastSeen))
                        } else {
                            "—"
                        }
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (isCurrentDevice) EmeraldNominal.copy(alpha = 0.55f) else HairlineBorder
                            ),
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
                                        text = if (isCurrentDevice) {
                                            "${device.label} · ${stringResource(R.string.this_device_tag)}"
                                        } else {
                                            device.label
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isCurrentDevice) EmeraldNominal else TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${device.deviceId.take(10)} · $seenStr",
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onDisconnectDevice(device.deviceId) },
                                    enabled = busyDeviceId == null,
                                    border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.65f)),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LinkOff,
                                        contentDescription = null,
                                        tint = TeslaCrimson,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.disconnect_server),
                                        color = TeslaCrimson,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        modifier = Modifier.padding(start = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done_action), color = TextPrimary)
            }
        }
    )
}
