package com.teslakey.companion.ui.components

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.teslakey.companion.R
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.server.AccountVehicleRecord
import com.teslakey.companion.server.PairInputResult
import com.teslakey.companion.server.QrAccountVehiclesResult
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private sealed class AccountQrStep {
    data object ScanOrEnterCode : AccountQrStep()
    data class ConfirmDetected(
        val rawInput: String,
        val parsed: PairInputResult
    ) : AccountQrStep()
    data object CheckingServer : AccountQrStep()
    data class ChooseVehicle(
        val userKey: String,
        val vehicles: List<AccountVehicleRecord>
    ) : AccountQrStep()
}

/**
 * Dialog for linking a S3XY Drive website QR (`?pairKey=...`) or 6-digit code during BLE setup,
 * confirming the account, checking saved VINs in `/teslamedia/{userKey}/vehicles`, and either:
 * - Returning to VIN entry with a clear notice if 0 VINs exist
 * - Auto-selecting and connecting if 1 VIN exists
 * - Presenting a vehicle picker if 2+ VINs exist
 */
@Composable
fun AccountQrLinkDialog(
    hasCameraPermission: Boolean,
    checkExistingAccountImmediately: Boolean = false,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onLinkQrAndFetchVehicles: suspend (String) -> QrAccountVehiclesResult,
    onFetchCurrentAccountVehicles: suspend () -> QrAccountVehiclesResult,
    onVehicleSelected: (userKey: String, allVehicles: List<AccountVehicleRecord>, selected: AccountVehicleRecord) -> Unit,
    onNoVinFound: (userKey: String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var step by remember {
        mutableStateOf<AccountQrStep>(
            if (checkExistingAccountImmediately) AccountQrStep.CheckingServer else AccountQrStep.ScanOrEnterCode
        )
    }
    var sixDigitCode by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var torchEnabled by remember { mutableStateOf(false) }
    val scanLock = remember { AtomicBoolean(false) }
    val invalidQrText = stringResource(R.string.ble_qr_invalid_code)

    fun handleServerResult(result: QrAccountVehiclesResult) {
        when (result) {
            is QrAccountVehiclesResult.Error -> {
                errorMessage = result.message
                scanLock.set(false)
                step = AccountQrStep.ScanOrEnterCode
            }
            is QrAccountVehiclesResult.Success -> {
                errorMessage = null
                when (result.vehicles.size) {
                    0 -> onNoVinFound(result.userKey)
                    1 -> onVehicleSelected(result.userKey, result.vehicles, result.vehicles.first())
                    else -> step = AccountQrStep.ChooseVehicle(
                        userKey = result.userKey,
                        vehicles = result.vehicles
                    )
                }
            }
        }
    }

    LaunchedEffect(checkExistingAccountImmediately) {
        if (checkExistingAccountImmediately) {
            step = AccountQrStep.CheckingServer
            errorMessage = null
            handleServerResult(onFetchCurrentAccountVehicles())
        }
    }

    Dialog(
        onDismissRequest = {
            if (step !is AccountQrStep.CheckingServer) onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = S3xyCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = when (val s = step) {
                                is AccountQrStep.ChooseVehicle -> stringResource(R.string.ble_qr_choose_vehicle_title, s.vehicles.size)
                                is AccountQrStep.ConfirmDetected -> stringResource(R.string.ble_qr_confirm_title)
                                else -> stringResource(R.string.ble_qr_dialog_title)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (step !is AccountQrStep.CheckingServer) {
                        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.ble_qr_close_button),
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                when (val currentStep = step) {
                    is AccountQrStep.ScanOrEnterCode -> {
                        Text(
                            text = stringResource(R.string.ble_qr_dialog_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            lineHeight = 17.sp
                        )

                        // Camera QR Scanner Box
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (!hasCameraPermission) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CameraAlt,
                                        contentDescription = null,
                                        tint = TeslaCrimson,
                                        modifier = Modifier.size(32.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.camera_permission_needed_qr),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                    Button(
                                        onClick = onRequestCameraPermission,
                                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(42.dp)
                                    ) {
                                        Text(stringResource(R.string.allow_permission), fontWeight = FontWeight.SemiBold)
                                    }
                                    OutlinedButton(
                                        onClick = onOpenAppSettings,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(40.dp)
                                    ) {
                                        Text(stringResource(R.string.open_app_settings), color = TextPrimary, fontSize = 12.sp)
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(230.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                ) {
                                    AccountQrCameraView(
                                        torchEnabled = torchEnabled,
                                        onQrScanned = { raw ->
                                            if (scanLock.compareAndSet(false, true)) {
                                                val parsed = TeslaMediaServerClient.parsePairingInput(raw)
                                                if (parsed is PairInputResult.Invalid) {
                                                    errorMessage = invalidQrText
                                                    scanLock.set(false)
                                                } else {
                                                    errorMessage = null
                                                    step = AccountQrStep.ConfirmDetected(rawInput = raw, parsed = parsed)
                                                }
                                            }
                                        }
                                    )

                                    // Torch toggle button
                                    Surface(
                                        color = ObsidianBackground.copy(alpha = 0.72f),
                                        shape = CircleShape,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(10.dp)
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable { torchEnabled = !torchEnabled }
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                                contentDescription = stringResource(R.string.vin_scanner_torch),
                                                tint = if (torchEnabled) EmeraldNominal else TextPrimary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Manual 6-digit site code fallback
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = sixDigitCode,
                                onValueChange = { input ->
                                    sixDigitCode = input.filter { it.isDigit() }.take(6)
                                    if (errorMessage != null) errorMessage = null
                                },
                                label = { Text(stringResource(R.string.pairing_manual_hint)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val parsed = TeslaMediaServerClient.parsePairingInput(sixDigitCode)
                                    if (parsed is PairInputResult.SixDigitCode) {
                                        errorMessage = null
                                        step = AccountQrStep.ConfirmDetected(rawInput = sixDigitCode, parsed = parsed)
                                    } else {
                                        errorMessage = invalidQrText
                                    }
                                },
                                enabled = sixDigitCode.length == 6,
                                colors = ButtonDefaults.buttonColors(containerColor = S3xyCyan),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.padding(top = 6.dp).height(52.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.continue_action),
                                    color = ObsidianBackground,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    is AccountQrStep.ConfirmDetected -> {
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = EmeraldNominal,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = when (val p = currentStep.parsed) {
                                            is PairInputResult.PairKey -> "/teslamedia/${p.userKey}"
                                            is PairInputResult.SixDigitCode -> p.code
                                            else -> currentStep.rawInput
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = S3xyCyan,
                                        fontSize = 14.sp
                                    )
                                }
                                Text(
                                    text = when (val p = currentStep.parsed) {
                                        is PairInputResult.PairKey -> stringResource(R.string.ble_qr_confirm_account, p.userKey)
                                        is PairInputResult.SixDigitCode -> stringResource(R.string.ble_qr_confirm_code, p.code)
                                        else -> ""
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary,
                                    lineHeight = 18.sp
                                )
                            }
                        }

                        Button(
                            onClick = {
                                step = AccountQrStep.CheckingServer
                                errorMessage = null
                                scope.launch {
                                    handleServerResult(onLinkQrAndFetchVehicles(currentStep.rawInput))
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ble_qr_confirm_button),
                                color = ObsidianBackground,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                scanLock.set(false)
                                errorMessage = null
                                step = AccountQrStep.ScanOrEnterCode
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.ble_qr_rescan_button),
                                color = TextPrimary
                            )
                        }
                    }

                    is AccountQrStep.CheckingServer -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = S3xyCyan,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(32.dp)
                            )
                            Text(
                                text = stringResource(R.string.ble_qr_checking_vehicles),
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                        }
                    }

                    is AccountQrStep.ChooseVehicle -> {
                        Text(
                            text = stringResource(R.string.ble_qr_choose_vehicle_desc, currentStep.userKey),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            lineHeight = 17.sp
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            currentStep.vehicles.forEach { record ->
                                val vinInfo = VinUtils.parseVinInfo(record.vin)
                                val preset = VehicleModelPreset.resolve(record.modelId, record.vin)
                                val title = record.nickname.ifBlank {
                                    listOfNotNull(vinInfo?.modelYear?.toString(), preset.displayName)
                                        .joinToString(" ")
                                        .ifBlank { preset.displayName }
                                }
                                val paintColor = VehiclePaints.colorFromHex(record.paintHex)

                                Surface(
                                    color = SurfaceElevated,
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.dp, HairlineBorder),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable {
                                            onVehicleSelected(currentStep.userKey, currentStep.vehicles, record)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(paintColor)
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = record.vin,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.5.sp,
                                                color = S3xyCyan,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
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
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun AccountQrCameraView(
    torchEnabled: Boolean,
    onQrScanned: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    LaunchedEffect(torchEnabled, boundCamera) {
        runCatching { boundCamera?.cameraControl?.enableTorch(torchEnabled) }
    }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { cameraProviderRef?.unbindAll() }
            cameraProviderRef = null
            runCatching { scanner.close() }
            cameraExecutor.shutdown()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener(
                {
                    val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull()
                        ?: return@addListener
                    cameraProviderRef = cameraProvider
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy: ImageProxy ->
                        val mediaImage = imageProxy.image
                        if (mediaImage != null) {
                            val inputImage = InputImage.fromMediaImage(
                                mediaImage,
                                imageProxy.imageInfo.rotationDegrees
                            )
                            scanner.process(inputImage)
                                .addOnSuccessListener { barcodes ->
                                    for (barcode in barcodes) {
                                        val raw = barcode.rawValue?.trim().orEmpty()
                                        if (raw.isNotBlank()) {
                                            onQrScanned(raw)
                                            break
                                        }
                                    }
                                }
                                .addOnCompleteListener {
                                    imageProxy.close()
                                }
                        } else {
                            imageProxy.close()
                        }
                    }

                    runCatching {
                        cameraProvider.unbindAll()
                        boundCamera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalysis
                        )
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
            previewView
        }
    )
}
