package com.teslakey.companion.ui.components

import android.os.Build
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.teslakey.companion.R
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun VinScannerDialog(
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onVinScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val rootView = LocalView.current
    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var liveCandidate by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(torchEnabled, boundCamera) {
        runCatching {
            boundCamera?.cameraControl?.enableTorch(torchEnabled)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (hasCameraPermission) {
                VinCameraAnalyzerPreview(
                    onCameraBound = { camera ->
                        boundCamera = camera
                        hasFlashUnit = camera.cameraInfo.hasFlashUnit()
                    },
                    onCandidateSeen = { candidate ->
                        liveCandidate = candidate
                    },
                    onVinConfirmed = { confirmedVin ->
                        liveCandidate = confirmedVin
                        runCatching {
                            val haptic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                HapticFeedbackConstants.CONFIRM
                            } else {
                                HapticFeedbackConstants.LONG_PRESS
                            }
                            rootView.performHapticFeedback(haptic)
                        }
                        onVinScanned(confirmedVin)
                    }
                )

                // Darkened framing overlay with wide VIN strip cutout
                VinViewfinderOverlay(
                    isLocked = liveCandidate != null,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                // Camera permission prompt inside dialog
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ObsidianBackground)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(18.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CameraAlt,
                                contentDescription = null,
                                tint = TeslaCrimson,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(R.string.vin_scanner_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = stringResource(R.string.vin_scanner_camera_permission_needed),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )
                            Button(
                                onClick = onRequestCameraPermission,
                                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text(stringResource(R.string.allow_permission), color = TextPrimary)
                            }
                            OutlinedButton(
                                onClick = onOpenAppSettings,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text(stringResource(R.string.open_app_settings), color = TextPrimary)
                            }
                        }
                    }
                }
            }

            // Top bar overlay: title + torch toggle + close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Text(
                        text = stringResource(R.string.vin_scanner_title),
                        color = TextPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasCameraPermission && hasFlashUnit) {
                        Surface(
                            color = if (torchEnabled) EmeraldNominal.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.65f),
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                if (torchEnabled) EmeraldNominal else Color.White.copy(alpha = 0.22f)
                            )
                        ) {
                            IconButton(
                                onClick = { torchEnabled = !torchEnabled },
                                modifier = Modifier.size(42.dp)
                            ) {
                                Icon(
                                    imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                    contentDescription = stringResource(R.string.vin_scanner_torch),
                                    tint = if (torchEnabled) EmeraldNominal else TextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.done_action),
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Bottom guidance & live detected VIN card
            if (hasCameraPermission) {
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        if (liveCandidate != null) EmeraldNominal.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.16f)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 22.dp)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (liveCandidate != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldNominal,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = liveCandidate.orEmpty(),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = EmeraldNominal
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.vin_scanner_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                textAlign = TextAlign.Center,
                                lineHeight = 18.sp
                            )
                            Text(
                                text = stringResource(R.string.vin_scanner_subhint),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VinViewfinderOverlay(
    isLocked: Boolean,
    modifier: Modifier = Modifier
) {
    val accent = if (isLocked) EmeraldNominal else TeslaCrimson
    Canvas(modifier = modifier) {
        val boxWidth = size.width * 0.88f
        val boxHeight = (boxWidth * 0.28f).coerceIn(110.dp.toPx(), 170.dp.toPx())
        val left = (size.width - boxWidth) / 2f
        val top = (size.height - boxHeight) / 2f
        val right = left + boxWidth
        val bottom = top + boxHeight
        val cornerLen = 26.dp.toPx()
        val strokeWidth = 3.5.dp.toPx()

        // Dim areas outside the horizontal VIN strip frame
        val scrim = Color.Black.copy(alpha = 0.52f)
        drawRect(color = scrim, topLeft = Offset.Zero, size = androidx.compose.ui.geometry.Size(size.width, top))
        drawRect(color = scrim, topLeft = Offset(0f, bottom), size = androidx.compose.ui.geometry.Size(size.width, size.height - bottom))
        drawRect(color = scrim, topLeft = Offset(0f, top), size = androidx.compose.ui.geometry.Size(left, boxHeight))
        drawRect(color = scrim, topLeft = Offset(right, top), size = androidx.compose.ui.geometry.Size(size.width - right, boxHeight))

        // Subtle inner guide outline
        drawRoundRect(
            color = Color.White.copy(alpha = 0.28f),
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(boxWidth, boxHeight),
            cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
            style = Stroke(width = 1.dp.toPx())
        )

        // Four bold corner brackets
        val cornersPath = Path().apply {
            // Top-left
            moveTo(left, top + cornerLen)
            lineTo(left, top)
            lineTo(left + cornerLen, top)
            // Top-right
            moveTo(right - cornerLen, top)
            lineTo(right, top)
            lineTo(right, top + cornerLen)
            // Bottom-left
            moveTo(left, bottom - cornerLen)
            lineTo(left, bottom)
            lineTo(left + cornerLen, bottom)
            // Bottom-right
            moveTo(right - cornerLen, bottom)
            lineTo(right, bottom)
            lineTo(right, bottom - cornerLen)
        }
        drawPath(
            path = cornersPath,
            color = accent,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
        )
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun VinCameraAnalyzerPreview(
    onCameraBound: (Camera) -> Unit,
    onCandidateSeen: (String) -> Unit,
    onVinConfirmed: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val hasDelivered = remember { AtomicBoolean(false) }

    val barcodeScanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_CODE_39,
                    Barcode.FORMAT_CODE_128,
                    Barcode.FORMAT_QR_CODE,
                    Barcode.FORMAT_DATA_MATRIX,
                    Barcode.FORMAT_PDF417,
                    Barcode.FORMAT_ITF
                )
                .build()
        )
    }
    val textRecognizer = remember {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    var lastOcrCandidate by remember { mutableStateOf<String?>(null) }
    var ocrConsecutiveHits by remember { mutableStateOf(0) }

    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { cameraProviderRef?.unbindAll() }
            cameraProviderRef = null
            runCatching { barcodeScanner.close() }
            runCatching { textRecognizer.close() }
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

            var activeCamera: Camera? = null
            previewView.setOnTouchListener { v, event ->
                if (event.action == MotionEvent.ACTION_UP) {
                    val point = previewView.meteringPointFactory.createPoint(event.x, event.y)
                    val action = FocusMeteringAction.Builder(point).build()
                    runCatching { activeCamera?.cameraControl?.startFocusAndMetering(action) }
                    v.performClick()
                }
                true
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

                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()

                    val imageAnalysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy: ImageProxy ->
                        if (hasDelivered.get()) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }

                        val inputImage = try {
                            InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                        } catch (_: Exception) {
                            imageProxy.close()
                            return@setAnalyzer
                        }

                        // Step 1: Fast barcode detection (100% exact on door-jamb / windshield barcodes)
                        try {
                            barcodeScanner.process(inputImage)
                                .addOnSuccessListener { barcodes ->
                                    var barcodeVin: String? = null
                                    for (barcode in barcodes) {
                                        val raw = barcode.rawValue ?: continue
                                        val extracted = VinUtils.extractVinFromBarcode(raw)
                                        if (extracted != null) {
                                            barcodeVin = extracted
                                            break
                                        }
                                    }
                                    if (barcodeVin != null) {
                                        if (hasDelivered.compareAndSet(false, true)) {
                                            onVinConfirmed(barcodeVin)
                                        }
                                        imageProxy.close()
                                    } else {
                                        // Step 2: OCR fallback on the same frame (Tesla screen, windshield, sticker text)
                                        try {
                                            textRecognizer.process(inputImage)
                                                .addOnSuccessListener { visionText ->
                                                    val ocrVin = VinUtils.extractVinFromOcrText(visionText.text)
                                                    if (ocrVin != null && !hasDelivered.get()) {
                                                        onCandidateSeen(ocrVin)
                                                        if (ocrVin == lastOcrCandidate) {
                                                            ocrConsecutiveHits += 1
                                                        } else {
                                                            lastOcrCandidate = ocrVin
                                                            ocrConsecutiveHits = 1
                                                        }
                                                        if (ocrConsecutiveHits >= 2 && hasDelivered.compareAndSet(false, true)) {
                                                            onVinConfirmed(ocrVin)
                                                        }
                                                    }
                                                }
                                                .addOnCompleteListener {
                                                    imageProxy.close()
                                                }
                                        } catch (_: Exception) {
                                            imageProxy.close()
                                        }
                                    }
                                }
                                .addOnFailureListener {
                                    // If barcode scanner fails for any reason, still try OCR before closing frame
                                    try {
                                        textRecognizer.process(inputImage)
                                            .addOnSuccessListener { visionText ->
                                                val ocrVin = VinUtils.extractVinFromOcrText(visionText.text)
                                                if (ocrVin != null && !hasDelivered.get()) {
                                                    onCandidateSeen(ocrVin)
                                                    if (ocrVin == lastOcrCandidate) {
                                                        ocrConsecutiveHits += 1
                                                    } else {
                                                        lastOcrCandidate = ocrVin
                                                        ocrConsecutiveHits = 1
                                                    }
                                                    if (ocrConsecutiveHits >= 2 && hasDelivered.compareAndSet(false, true)) {
                                                        onVinConfirmed(ocrVin)
                                                    }
                                                }
                                            }
                                            .addOnCompleteListener {
                                                imageProxy.close()
                                            }
                                    } catch (_: Exception) {
                                        imageProxy.close()
                                    }
                                }
                        } catch (_: Exception) {
                            imageProxy.close()
                        }
                    }

                    runCatching {
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalysis
                        )
                        activeCamera = camera
                        onCameraBound(camera)
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
            previewView
        }
    )
}
