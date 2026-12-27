package com.teslakey.companion.ui.screens

import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.teslakey.companion.R
import com.teslakey.companion.server.PairInputResult
import com.teslakey.companion.server.PairLinkResult
import com.teslakey.companion.server.TeslaMediaServerClient
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Strict Host vs. Guest pairing screen:
 *
 * State A (`isLinked == true`):
 * - Displays ONLY the permanent unified QR code (`https://teslamedia.onrender.com/?pairKey={userKey}`)
 *   and deterministic FNV-1a 6-digit code (`computePairCode(userKey)`).
 * - Hides and disables the QR scanner & 6-digit join input until Logout.
 *
 * State B (`isLinked == false`, Guest):
 * - NEVER generates or displays a Guest QR code.
 * - Shows ONLY: Camera QR scanner (`?pairKey=...`), 6-digit code join (`GET /_pairIndex/{code}`),
 *   and Google Sign-In.
 */
@Composable
fun QrPairingScreen(
    isLinked: Boolean,
    userKey: String,
    googleAccountEmail: String = "",
    isSigningInGoogle: Boolean = false,
    googleAuthError: String? = null,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onLinkByQrOrCode: suspend (String) -> PairLinkResult,
    onSignInWithGoogle: () -> Unit,
    onSignOutAccount: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var sixDigitCodeInput by rememberSaveable { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var copiedDirectUrl by remember { mutableStateOf(false) }
    var copiedPairCode by remember { mutableStateOf(false) }
    var lastScannedRaw by remember { mutableStateOf("") }
    val scanLock = remember { AtomicBoolean(false) }

    val invalidInputText = stringResource(R.string.pair_code_invalid_error)
    val linkingText = stringResource(R.string.pairing_joining)

    fun submitQrOrCode(raw: String) {
        if (isLinked || isBusy) return
        when (TeslaMediaServerClient.parsePairingInput(raw)) {
            is PairInputResult.Invalid -> {
                errorMessage = invalidInputText
                statusMessage = null
                scanLock.set(false)
            }
            is PairInputResult.PairKey,
            is PairInputResult.SixDigitCode -> {
                isBusy = true
                errorMessage = null
                statusMessage = linkingText
                scope.launch {
                    when (val res = onLinkByQrOrCode(raw)) {
                        is PairLinkResult.Success -> {
                            isBusy = false
                            statusMessage = res.userKey
                            errorMessage = null
                            sixDigitCodeInput = ""
                        }
                        is PairLinkResult.Error -> {
                            isBusy = false
                            statusMessage = null
                            errorMessage = res.message
                            scanLock.set(false)
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.connect_teslamedia_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        if (isLinked) {
            // STATE A (Host): Signed in with Google or linked to a permanent userKey.
            // Show ONLY permanent unified QR (?pairKey={userKey}) + deterministic 6-digit code.
            // QR scanner & join code input are completely hidden and disabled until Logout.
            val permanentQrUrl = remember(userKey) {
                TeslaMediaServerClient.buildPermanentPairQrUrl(userKey)
            }
            val permanentPairCode = remember(userKey) {
                TeslaMediaServerClient.computePairCode(userKey)
            }
            val formattedPairCode = remember(permanentPairCode) {
                if (permanentPairCode.length == 6) {
                    "${permanentPairCode.substring(0, 3)} ${permanentPairCode.substring(3)}"
                } else {
                    permanentPairCode
                }
            }
            val qrBitmap = remember(permanentQrUrl) {
                generateQrBitmap(permanentQrUrl, 520)
            }

            // Linked Account Card
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.45f)),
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
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldNominal,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.rtdb_namespace_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "/teslamedia/$userKey",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = S3xyCyan
                    )
                    if (googleAccountEmail.isNotBlank()) {
                        Text(
                            text = googleAccountEmail,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenSettings,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.manage_trusted_devices),
                                color = TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                statusMessage = null
                                errorMessage = null
                                lastScannedRaw = ""
                                scanLock.set(false)
                                onSignOutAccount()
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.6f)),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Logout,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = stringResource(R.string.google_signout_btn),
                                color = TeslaCrimson,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                }
            }

            // Permanent Unified QR + Deterministic 6-Digit Code Card
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.QrCode2, contentDescription = null, tint = S3xyCyan)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.pair_host_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.pair_host_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }

                    Text(
                        text = formattedPairCode,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 36.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 6.sp,
                        color = TextPrimary
                    )

                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .padding(12.dp)
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.pair_qr_content_desc),
                                modifier = Modifier.size(204.dp)
                            )
                        }
                    }

                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = permanentQrUrl,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = S3xyCyan,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(permanentPairCode))
                                copiedPairCode = true
                                copiedDirectUrl = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = if (copiedPairCode) stringResource(R.string.pair_code_copied) else stringResource(R.string.pair_copy_code),
                                color = TextPrimary,
                                fontSize = 12.sp
                            )
                        }
                        Button(
                            onClick = {
                                clipboard.setText(AnnotatedString(permanentQrUrl))
                                copiedDirectUrl = true
                                copiedPairCode = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = if (copiedDirectUrl) stringResource(R.string.pin_link_copied) else stringResource(R.string.pin_copy_link),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            // STATE B (Guest): Never generate or show a Guest QR code!
            // Show ONLY: Google Sign-In, 6-digit code join, and Camera QR Scanner (?pairKey=...).
            Text(
                text = stringResource(R.string.pair_guest_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            // Option 1: Sign in with Google
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.google_signin_btn),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.pair_guest_google_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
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
                    Button(
                        onClick = onSignInWithGoogle,
                        enabled = !isSigningInGoogle && !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        if (isSigningInGoogle) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = TextPrimary
                            )
                        } else {
                            Icon(Icons.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(R.string.google_signin_btn),
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    color = TeslaCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage ?: "",
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = EmeraldNominal
                            )
                        } else {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldNominal,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = if (isBusy) statusMessage.orEmpty() else stringResource(R.string.pairing_success, statusMessage.orEmpty()),
                            color = TextPrimary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            // Option 2: Join with 6-Digit Code (GET /teslamedia/_pairIndex/{code}.json)
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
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
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.pair_join_six_digit_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                    OutlinedTextField(
                        value = sixDigitCodeInput,
                        onValueChange = { updated ->
                            sixDigitCodeInput = updated.filter { it.isDigit() }.take(6)
                        },
                        label = { Text(stringResource(R.string.pairing_manual_hint)) },
                        placeholder = { Text("123456") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 4.sp
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { submitQrOrCode(sixDigitCodeInput) },
                        enabled = sixDigitCodeInput.length == 6 && !isBusy,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Text(stringResource(R.string.pairing_manual_connect), fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Option 3: CameraX QR Scanner (?pairKey={userKey})
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!hasCameraPermission) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = TeslaCrimson,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = stringResource(R.string.camera_permission_needed_qr),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        Button(
                            onClick = onRequestCameraPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Text(stringResource(R.string.allow_permission), fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onOpenAppSettings,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(stringResource(R.string.open_app_settings), color = TextPrimary)
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .clip(RoundedCornerShape(18.dp))
                    ) {
                        QrCameraPreview(
                            onQrDetected = { raw ->
                                if (raw != lastScannedRaw && scanLock.compareAndSet(false, true)) {
                                    lastScannedRaw = raw
                                    submitQrOrCode(raw)
                                }
                            }
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QrCodeScanner,
                                    contentDescription = null,
                                    tint = TeslaCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = stringResource(R.string.scan_qr_car_screen),
                                    fontSize = 11.sp,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
    return runCatching {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun QrCameraPreview(
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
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
                            val image = InputImage.fromMediaImage(
                                mediaImage,
                                imageProxy.imageInfo.rotationDegrees
                            )
                            scanner.process(image)
                                .addOnSuccessListener { barcodes ->
                                    for (barcode in barcodes) {
                                        val value = barcode.rawValue?.trim().orEmpty()
                                        if (value.isNotBlank()) {
                                            onQrDetected(value)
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
                        cameraProvider.bindToLifecycle(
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
