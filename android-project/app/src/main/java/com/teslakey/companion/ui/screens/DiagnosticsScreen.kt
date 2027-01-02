package com.teslakey.companion.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.teslakey.companion.TeslaMediaApplication
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.diagnostics.DiagnosticAnalysisResult
import com.teslakey.companion.diagnostics.DiagnosticHistoryRecord
import com.teslakey.companion.diagnostics.DiagnosticsHistoryRepository
import com.teslakey.companion.diagnostics.DiagnosticHistoryStatus
import com.teslakey.companion.diagnostics.DiagnosticJsonCodec
import com.teslakey.companion.diagnostics.DiagnosticTextCleaner
import com.teslakey.companion.diagnostics.DiagnosticVehicleContext
import com.teslakey.companion.diagnostics.DiagnosticsGeminiClient
import com.teslakey.companion.diagnostics.DiagnosticsVoiceService
import com.teslakey.companion.diagnostics.DriveabilityLevel
import com.teslakey.companion.diagnostics.FollowUpEntry
import com.teslakey.companion.diagnostics.OfflineCodeMatch
import com.teslakey.companion.diagnostics.OfflineLookupBundle
import com.teslakey.companion.diagnostics.TeslaAlertSeverity
import com.teslakey.companion.diagnostics.TeslaAlertsKnowledgeBase
import com.teslakey.companion.diagnostics.TtsProviderOption
import com.teslakey.companion.diagnostics.VisualGuideEntry
import com.teslakey.companion.obd2.Obd2ScannerManager
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.ui.components.DiagnosticsVisualGuideModal
import com.teslakey.companion.ui.components.S3xyCyan
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private data class AttachedScanPhoto(
    val id: String,
    val jpegBytes: ByteArray,
    val thumbnail: ImageBitmap?
)

@Composable
fun DiagnosticsScreen(
    config: BridgeConfig,
    telemetry: VehicleTelemetryPayload?,
    hasCameraPermission: Boolean,
    onRequestCameraPermission: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val container = remember(context) {
        (context.applicationContext as? TeslaMediaApplication)?.container
    }
    val prefs = remember(container) { container?.prefsRepository }
    val knowledgeBase = remember(context) { TeslaAlertsKnowledgeBase(context.applicationContext) }
    val geminiClient = remember { DiagnosticsGeminiClient() }
    val voiceService = remember(context) { DiagnosticsVoiceService(context.applicationContext) }
    val historyRepo = remember(context, container) {
        if (container != null) {
            DiagnosticsHistoryRepository(context.applicationContext, container.prefsRepository, container.serverClient)
        } else {
            null
        }
    }

    DisposableEffect(voiceService) {
        onDispose { voiceService.shutdown() }
    }

    val vehicleCtx = remember(config.vin, config.vehicleModelId, config.vehicles) {
        DiagnosticVehicleContext.fromBridgeConfig(config)
    }
    val obdState by Obd2ScannerManager.state.collectAsState()
    val speakingItemId by voiceService.speakingItemId.collectAsState()
    val isTtsLoading by voiceService.isTtsLoading.collectAsState()

    var activeTab by rememberSaveable { mutableIntStateOf(0) } // 0 = სკანერი, 1 = ისტორია
    var inputText by rememberSaveable { mutableStateOf("") }
    var attachedPhotos by remember { mutableStateOf<List<AttachedScanPhoto>>(emptyList()) }
    var offlineBundle by remember { mutableStateOf(OfflineLookupBundle()) }
    var totalDbCodes by remember { mutableIntStateOf(272) }

    var isAnalyzing by remember { mutableStateOf(false) }
    var aiError by remember { mutableStateOf<String?>(null) }
    var activeRecord by remember { mutableStateOf<DiagnosticHistoryRecord?>(null) }
    var activeAnalysis by remember { mutableStateOf<DiagnosticAnalysisResult?>(null) }

    var historyList by remember { mutableStateOf<List<DiagnosticHistoryRecord>>(emptyList()) }
    var ignoredCodes by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showAiVoiceSettings by rememberSaveable { mutableStateOf(false) }
    var geminiApiKey by remember { mutableStateOf(prefs?.getGeminiApiKey().orEmpty()) }
    var ttsProvider by remember { mutableStateOf(TtsProviderOption.fromId(prefs?.getDiagnosticsTtsProvider())) }
    var ttsSpeed by remember { mutableFloatStateOf(prefs?.getDiagnosticsTtsSpeed() ?: 1.25f) }
    var cloudSyncEnabled by remember { mutableStateOf(prefs?.isDiagnosticsCloudSyncEnabled() ?: true) }

    var activeVisualGuide by remember { mutableStateOf<VisualGuideEntry?>(null) }
    var resolveDialogRecord by remember { mutableStateOf<DiagnosticHistoryRecord?>(null) }
    var resolveNoteInput by remember { mutableStateOf("") }

    var followUpInput by rememberSaveable { mutableStateOf("") }
    var isAskingFollowUp by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    // Load KB, history (with optional cloud merge), and ignored codes whenever active VIN changes
    LaunchedEffect(vehicleCtx.vin) {
        knowledgeBase.ensureLoaded()
        totalDbCodes = knowledgeBase.totalCodesCount().takeIf { it > 0 } ?: 272
        if (historyRepo != null) {
            historyList = historyRepo.loadHistory(vehicleCtx.vin, pullCloudIfEnabled = true)
            ignoredCodes = historyRepo.loadIgnoredCodes(vehicleCtx.vin)
        }
    }

    // Instant offline lookup as user types/imports codes
    LaunchedEffect(inputText, vehicleCtx.vin, vehicleCtx.platformKey) {
        offlineBundle = knowledgeBase.lookupFromRawText(inputText, vehicleCtx)
    }

    // Audio permission launcher for Georgian STT
    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()?.trim().orEmpty()
            if (spoken.isNotBlank()) {
                inputText = if (inputText.isBlank()) spoken else "$inputText\n$spoken"
            }
        }
    }

    fun startGeorgianStt() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ka-GE")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ka-GE")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "ისაუბრეთ ქართულად ან უკარნახეთ შეცდომის კოდი...")
        }
        val launched = runCatching { speechLauncher.launch(intent); true }.getOrDefault(false)
        if (!launched) {
            Toast.makeText(context, "ხმოვანი შეყვანა (STT) ამ მოწყობილობაზე მიუწვდომელია", Toast.LENGTH_SHORT).show()
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startGeorgianStt()
        else Toast.makeText(context, "მიკროფონის ნებართვა აუცილებელია ხმოვანი შეყვანისთვის", Toast.LENGTH_SHORT).show()
    }

    // Camera capture launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { ok ->
        val f = pendingCameraFile
        pendingCameraFile = null
        if (ok && f != null && f.exists()) {
            scope.launch {
                val attached = decodeAndCompressFile(f)
                runCatching { f.delete() }
                if (attached != null) {
                    attachedPhotos = (attachedPhotos + attached).take(6)
                }
            }
        }
    }

    fun launchCameraCapture() {
        if (!hasCameraPermission) {
            onRequestCameraPermission()
            Toast.makeText(context, "მიანიჭეთ კამერის ნებართვა და სცადეთ ხელახლა", Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val dir = File(context.cacheDir, "tscanner_captures").apply { mkdirs() }
            val outFile = File(dir, "scan_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = outFile
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            Toast.makeText(context, "კამერის გახსნა ვერ მოხერხდა: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // Multi-screenshot gallery picker
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val loaded = uris.take(6).mapNotNull { uri -> decodeAndCompressUri(context, uri) }
                if (loaded.isNotEmpty()) {
                    attachedPhotos = (attachedPhotos + loaded).take(6)
                }
            }
        }
    }

    fun copyText(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("TScanner", DiagnosticTextCleaner.cleanForDisplay(text)))
        Toast.makeText(context, "დაკოპირდა ✓", Toast.LENGTH_SHORT).show()
    }

    fun speakText(itemId: String, text: String) {
        scope.launch {
            val result = voiceService.speak(
                itemId = itemId,
                rawText = text,
                provider = ttsProvider,
                speechSpeed = ttsSpeed
            )
            result.onFailure { err ->
                Toast.makeText(context, err.message ?: "ხმოვანი სერვერი მიუწვდომელია", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun importActiveVehicleErrors() {
        val fleetAlerts = telemetry?.vehicleAlerts.orEmpty()
        val obdDtcs = obdState.liveData.dtcCodes
        val obdAnomalies = obdState.activeAnomalies

        if (fleetAlerts.isEmpty() && obdDtcs.isEmpty() && obdAnomalies.isEmpty()) {
            Toast.makeText(context, "აქტიური შეცდომები Fleet-დან ან OBD2-დან არ მოიძებნა", Toast.LENGTH_SHORT).show()
            return
        }

        val lines = mutableListOf<String>()
        if (fleetAlerts.isNotEmpty()) {
            lines.add("Fleet/ტელემეტრიის ალერტები:")
            fleetAlerts.forEach { a ->
                val sev = a.severity.takeIf { it.isNotBlank() }?.let { " [$it]" }.orEmpty()
                val src = a.source.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                lines.add("- ${a.code}$sev$src")
            }
        }
        if (obdDtcs.isNotEmpty()) {
            lines.add("OBD2/CAN DTC კოდები: ${obdDtcs.joinToString(", ")}")
        }
        if (obdAnomalies.isNotEmpty()) {
            lines.add("OBD2 ანომალიები:")
            obdAnomalies.forEach { an ->
                lines.add("- ${an.titleKa}: ${an.detailKa}")
            }
        }
        val importedBlock = lines.joinToString("\n")
        inputText = if (inputText.isBlank()) importedBlock else "$inputText\n\n$importedBlock"
        Toast.makeText(
            context,
            "ჩაიტვირთა ${fleetAlerts.size + obdDtcs.size + obdAnomalies.size} აქტიური შეცდომა ✓",
            Toast.LENGTH_SHORT
        ).show()
    }

    fun runGeminiAnalysis() {
        if (inputText.isBlank() && attachedPhotos.isEmpty()) {
            Toast.makeText(context, "შეიყვანეთ კოდები, ჩატვირთეთ აქტიური შეცდომები ან ატვირთეთ ფოტო", Toast.LENGTH_SHORT).show()
            return
        }
        if (geminiApiKey.isBlank()) {
            showAiVoiceSettings = true
            aiError = "Gemini AI ანალიზისთვის შეიყვანეთ Gemini API გასაღები ზემოთ („AI და ხმის პარამეტრები“). ოფლაინ ბაზის შედეგები ქვემოთ უკვე ხელმისაწვდომია."
            return
        }

        scope.launch {
            isAnalyzing = true
            aiError = null
            try {
                val bundle = knowledgeBase.lookupFromRawText(inputText, vehicleCtx)
                offlineBundle = bundle
                val offlineCtx = TeslaAlertsKnowledgeBase.buildCompactGeminiContext(bundle, vehicleCtx)
                val historySummary = DiagnosticsHistoryRepository.buildCompactHistoryForAi(historyList)

                val result = geminiClient.analyzeDiagnostics(
                    apiKey = geminiApiKey,
                    vehicle = vehicleCtx,
                    imageJpegs = attachedPhotos.map { it.jpegBytes },
                    codesAndNotes = inputText,
                    offlineContext = offlineCtx,
                    compactHistorySummary = historySummary,
                    ignoredCodes = ignoredCodes
                )
                activeAnalysis = result

                // Refresh offline lookup with any additional codes Gemini read from screenshots
                val allDetected = (result.detectedCodes + TeslaAlertsKnowledgeBase.extractDiagnosticCodes(inputText))
                    .map { it.trim() }.filter { it.isNotBlank() }.distinct()
                if (allDetected.isNotEmpty()) {
                    offlineBundle = knowledgeBase.lookupCodes(allDetected, vehicleCtx)
                }

                val newRec = DiagnosticHistoryRecord(
                    id = "scan_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}",
                    vin = vehicleCtx.vin.ifBlank { "DEFAULT_TESLA" },
                    timestamp = System.currentTimeMillis(),
                    codes = allDetected,
                    summaryKa = result.summary,
                    rootCause = buildString {
                        if (result.rootCause.primaryCodes.isNotEmpty()) {
                            append(result.rootCause.primaryCodes.joinToString(", "))
                            append(" · ")
                        }
                        append(result.rootCause.title)
                    },
                    status = DiagnosticHistoryStatus.ACTIVE,
                    analysisJson = DiagnosticJsonCodec.encodeAnalysis(result)
                )
                activeRecord = newRec
                if (historyRepo != null) {
                    historyList = historyRepo.upsertRecord(newRec)
                }
            } catch (e: Exception) {
                aiError = e.message ?: "AI ანალიზი ვერ შესრულდა"
            } finally {
                isAnalyzing = false
            }
        }
    }

    // Visual Guide Modal
    activeVisualGuide?.let { guide ->
        DiagnosticsVisualGuideModal(
            guide = guide,
            onDismiss = { activeVisualGuide = null }
        )
    }

    // Resolve Issue Dialog
    resolveDialogRecord?.let { rec ->
        AlertDialog(
            onDismissRequest = { resolveDialogRecord = null },
            containerColor = SurfaceCard,
            title = { Text("პრობლემის მოგვარება", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "ჩაწერეთ მოკლე შენიშვნა რა გააკეთეთ (AI შემდეგ სკანირებებზე გაითვალისწინებს):",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    OutlinedTextField(
                        value = resolveNoteInput,
                        onValueChange = { resolveNoteInput = it },
                        placeholder = { Text("მაგ: შევცვალე 12V აკუმულატორი / გადავტვირთე ეკრანი", fontSize = 12.sp) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val note = resolveNoteInput.trim().ifBlank { "მოგვარებულია მომხმარებლის მიერ" }
                        resolveDialogRecord = null
                        resolveNoteInput = ""
                        scope.launch {
                            if (historyRepo != null) {
                                historyList = historyRepo.updateRecordStatus(
                                    vin = rec.vin,
                                    recordId = rec.id,
                                    status = DiagnosticHistoryStatus.RESOLVED,
                                    actionTaken = note
                                )
                                if (activeRecord?.id == rec.id) {
                                    activeRecord = activeRecord?.copy(
                                        status = DiagnosticHistoryStatus.RESOLVED,
                                        actionTaken = note
                                    )
                                }
                            }
                            Toast.makeText(context, "მონიშნულია როგორც მოგვარებული ✓", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("შენახვა", color = ObsidianBackground, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { resolveDialogRecord = null }) {
                    Text("გაუქმება", color = TextSecondary)
                }
            }
        )
    }

    val fleetAlertCount = telemetry?.vehicleAlerts?.size ?: 0
    val obdErrorCount = obdState.liveData.dtcCodes.size + obdState.activeAnomalies.size
    var showAttachMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Active Vehicle Context Banner (auto-reused from active garage car)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = S3xyCyan.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsCar,
                            contentDescription = null,
                            tint = S3xyCyan,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${vehicleCtx.displayName} · ${vehicleCtx.voltageArchitecture}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            if (vehicleCtx.vin.isNotBlank()) append(vehicleCtx.vin) else append("VIN არ არის მითითებული")
                            append(" · ოფლაინ ბაზა: $totalDbCodes კოდი")
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { showAiVoiceSettings = !showAiVoiceSettings }) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "AI და ხმის პარამეტრები",
                        tint = if (showAiVoiceSettings) S3xyCyan else TextSecondary
                    )
                }
            }
        }

        // Collapsible AI & Voice (Eko / Giuu TTS + Speed + Cloud Sync) Panel
        AnimatedVisibility(visible = showAiVoiceSettings) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "TScanner AI და ხმის (TTS) პარამეტრები",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = S3xyCyan
                    )
                    OutlinedTextField(
                        value = geminiApiKey,
                        onValueChange = {
                            geminiApiKey = it
                            prefs?.saveGeminiApiKey(it)
                        },
                        label = { Text("Gemini API Key (Keystore AES-256)", fontSize = 11.sp) },
                        placeholder = { Text("AIza...", fontSize = 12.sp) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("ხმოვანი პროვაიდერი (TTS)", fontSize = 12.sp, color = TextSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TtsProviderOption.entries.forEach { opt ->
                                FilterChip(
                                    selected = ttsProvider == opt,
                                    onClick = {
                                        ttsProvider = opt
                                        prefs?.saveDiagnosticsTtsProvider(opt.id)
                                    },
                                    label = { Text(opt.label, fontSize = 12.sp, maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = S3xyCyan.copy(alpha = 0.22f),
                                        selectedLabelColor = S3xyCyan
                                    )
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("ხმის სიჩქარე", fontSize = 12.sp, color = TextSecondary)
                            Text(
                                text = String.format(Locale.US, "%.2fx", ttsSpeed),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = S3xyCyan
                            )
                        }
                        Slider(
                            value = ttsSpeed,
                            onValueChange = { raw ->
                                val stepped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.75f, 1.75f)
                                ttsSpeed = stepped
                                voiceService.updatePlaybackSpeed(stepped)
                            },
                            onValueChangeFinished = { prefs?.saveDiagnosticsTtsSpeed(ttsSpeed) },
                            valueRange = 0.75f..1.75f,
                            colors = SliderDefaults.colors(
                                thumbColor = S3xyCyan,
                                activeTrackColor = S3xyCyan,
                                inactiveTrackColor = SurfaceElevated
                            )
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Firebase ისტორიის სინქრონიზაცია", fontSize = 12.5.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                            Text(
                                text = "/teslamedia/{userKey}/vehicles/{VIN}/diagnosticsHistory.json",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 9.5.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Switch(
                            checked = cloudSyncEnabled,
                            onCheckedChange = {
                                cloudSyncEnabled = it
                                prefs?.setDiagnosticsCloudSyncEnabled(it)
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = EmeraldNominal)
                        )
                    }
                }
            }
        }

        // 2. Mode Switcher: სკანერი / ისტორია
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("სკანერი", fontWeight = FontWeight.SemiBold) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                    selectedLabelColor = TextPrimary,
                    selectedLeadingIconColor = TeslaCrimson
                ),
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("ისტორია (${historyList.size})", fontWeight = FontWeight.SemiBold) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = S3xyCyan.copy(alpha = 0.20f),
                    selectedLabelColor = TextPrimary,
                    selectedLeadingIconColor = S3xyCyan
                ),
                modifier = Modifier.weight(1f)
            )
        }

        if (activeTab == 1) {
            // ================= HISTORY TAB =================
            if (historyList.isEmpty()) {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(30.dp))
                        Text("ამ VIN-ზე დიაგნოსტიკის ისტორია ჯერ ცარიელია", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            } else {
                val fmt = remember { SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault()) }
                historyList.forEach { rec ->
                    val statusColor = when (rec.status) {
                        DiagnosticHistoryStatus.RESOLVED -> EmeraldNominal
                        DiagnosticHistoryStatus.IGNORED -> TextSecondary
                        DiagnosticHistoryStatus.ACTIVE -> AmberWarning
                    }
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                activeRecord = rec
                                activeAnalysis = rec.analysisJson.takeIf { it.isNotBlank() }?.let { raw ->
                                    runCatching { DiagnosticJsonCodec.decodeAnalysis(raw) }.getOrNull()
                                }
                                activeTab = 0
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = fmt.format(Date(rec.timestamp)),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                                Surface(
                                    color = statusColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = rec.status.georgianLabel,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            if (rec.codes.isNotEmpty()) {
                                Text(
                                    text = rec.codes.joinToString(" · "),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = S3xyCyan
                                )
                            }
                            if (rec.rootCause.isNotBlank()) {
                                Text(
                                    text = rec.rootCause,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                            if (rec.summaryKa.isNotBlank()) {
                                Text(
                                    text = rec.summaryKa,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (rec.actionTaken.isNotBlank()) {
                                Text(
                                    text = "გაკეთდა: ${rec.actionTaken}",
                                    fontSize = 11.5.sp,
                                    color = EmeraldNominal
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (rec.status != DiagnosticHistoryStatus.RESOLVED) {
                                    TextButton(onClick = {
                                        resolveNoteInput = rec.actionTaken
                                        resolveDialogRecord = rec
                                    }) {
                                        Text("✓ მოგვარდა", color = EmeraldNominal, fontSize = 12.sp)
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            if (historyRepo != null) {
                                                historyList = historyRepo.deleteRecord(rec.vin, rec.id)
                                                if (activeRecord?.id == rec.id) {
                                                    activeRecord = null
                                                    activeAnalysis = null
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "წაშლა",
                                        tint = TeslaCrimson,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // ================= SCANNER TAB =================

            // Dual-Source Auto-Import Card (Fleet Telemetry + OBD2/CAN)
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (fleetAlertCount + obdErrorCount > 0) AmberWarning.copy(alpha = 0.6f) else HairlineBorder
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ცოცხალი წყაროები (Fleet + OBD2)",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            color = if (fleetAlertCount + obdErrorCount > 0) AmberWarning.copy(alpha = 0.14f) else SurfaceElevated,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "Fleet: $fleetAlertCount · OBD2: $obdErrorCount",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false,
                                color = if (fleetAlertCount + obdErrorCount > 0) AmberWarning else TextSecondary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { importActiveVehicleErrors() },
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.65f)),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(17.dp))
                        Text(
                            text = "აქტიური შეცდომების ჩატვირთვა",
                            color = S3xyCyan,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }

            if (isAnalyzing) {
                Surface(
                    color = S3xyCyan.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = S3xyCyan
                        )
                        Text(
                            text = "Gemini AI აანალიზებს მონაცემებს...",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (!aiError.isNullOrBlank()) {
                Surface(
                    color = TeslaCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = aiError.orEmpty(),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // ================= INSTANT OFFLINE LOOKUP CARDS =================
            if (!offlineBundle.isEmpty) {
                Text(
                    text = "ოფლაინ ცოდნის ბაზა (${offlineBundle.matches.size} დამთხვევა · ${offlineBundle.voltageArchitecture})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = S3xyCyan
                )
                offlineBundle.matches.forEach { match ->
                    OfflineAlertMatchCard(
                        match = match,
                        speakingItemId = speakingItemId,
                        isTtsLoading = isTtsLoading,
                        onCopy = ::copyText,
                        onSpeak = ::speakText,
                        onOpenVisualGuide = { activeVisualGuide = it }
                    )
                }
                offlineBundle.matchedPatterns.forEach { pattern ->
                    Surface(
                        color = AmberWarning.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "ჯვარედინი პატერნი: ${DiagnosticTextCleaner.cleanForDisplay(pattern.titleKa)}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = AmberWarning
                            )
                            Text(
                                text = DiagnosticTextCleaner.cleanForDisplay(pattern.analysisKa),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                            if (pattern.recommendedStepsKa.isNotEmpty()) {
                                pattern.recommendedStepsKa.forEachIndexed { idx, step ->
                                    Text(
                                        text = "${idx + 1}. ${DiagnosticTextCleaner.cleanForDisplay(step)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ================= COLOR-CODED AI RESULT CARDS =================
            activeAnalysis?.let { analysis ->
                val driveColor = when (analysis.driveability) {
                    DriveabilityLevel.SAFE -> EmeraldNominal
                    DriveabilityLevel.CAUTION -> AmberWarning
                    DriveabilityLevel.DO_NOT_DRIVE -> TeslaCrimson
                }

                // Summary & Driveability Banner
                Surface(
                    color = driveColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, driveColor.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = analysis.driveability.georgianLabel,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = driveColor
                            )
                            CardVoiceCopyActions(
                                itemId = "ai_summary",
                                textToShare = "${analysis.driveability.georgianLabel}. ${analysis.summary}",
                                speakingItemId = speakingItemId,
                                isTtsLoading = isTtsLoading,
                                onCopy = ::copyText,
                                onSpeak = ::speakText
                            )
                        }
                        Text(
                            text = DiagnosticTextCleaner.cleanForDisplay(analysis.summary),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            lineHeight = 18.sp
                        )
                    }
                }

                // Previous History Correlation Card
                if (analysis.previousComparison.hasPreviousScan && analysis.previousComparison.summary.isNotBlank()) {
                    Surface(
                        color = S3xyCyan.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "წინა ისტორიასთან კორელაცია",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = S3xyCyan
                                )
                                CardVoiceCopyActions(
                                    itemId = "ai_history_corr",
                                    textToShare = analysis.previousComparison.summary,
                                    speakingItemId = speakingItemId,
                                    isTtsLoading = isTtsLoading,
                                    onCopy = ::copyText,
                                    onSpeak = ::speakText
                                )
                            }
                            Text(
                                text = DiagnosticTextCleaner.cleanForDisplay(analysis.previousComparison.summary),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }

                // 1. RED CARD — Root Cause (პირველადი მიზეზი)
                val rootCauseGuide = remember(analysis.rootCause.primaryCodes, analysis.detectedCodes) {
                    knowledgeBase.resolveVisualGuideCached(
                        analysis.rootCause.primaryCodes.ifEmpty { analysis.detectedCodes }
                    )
                }
                val rootCauseSpeech = buildString {
                    append("პირველადი მიზეზი: ")
                    if (analysis.rootCause.primaryCodes.isNotEmpty()) {
                        append(analysis.rootCause.primaryCodes.joinToString(", "))
                        append(". ")
                    }
                    append(analysis.rootCause.title).append(". ")
                    append(analysis.rootCause.explanation)
                    if (analysis.rootCause.crossCorrelationReason.isNotBlank()) {
                        append(" ").append(analysis.rootCause.crossCorrelationReason)
                    }
                }
                Surface(
                    color = TeslaCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.2.dp, TeslaCrimson.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = TeslaCrimson, modifier = Modifier.size(19.dp))
                                Text("პირველადი მიზეზი", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TeslaCrimson)
                            }
                            CardVoiceCopyActions(
                                itemId = "ai_root_cause",
                                textToShare = rootCauseSpeech,
                                speakingItemId = speakingItemId,
                                isTtsLoading = isTtsLoading,
                                onCopy = ::copyText,
                                onSpeak = ::speakText
                            )
                        }
                        if (analysis.rootCause.primaryCodes.isNotEmpty()) {
                            Text(
                                text = analysis.rootCause.primaryCodes.joinToString(" · "),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = DiagnosticTextCleaner.cleanForDisplay(analysis.rootCause.title),
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "სისტემა: ${analysis.rootCause.affectedSystem} · სანდოობა: ${analysis.rootCause.confidence}",
                            fontSize = 11.5.sp,
                            color = TextSecondary
                        )
                        Text(
                            text = DiagnosticTextCleaner.cleanForDisplay(analysis.rootCause.explanation),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            lineHeight = 18.sp
                        )
                        if (analysis.rootCause.crossCorrelationReason.isNotBlank()) {
                            Surface(
                                color = ObsidianBackground.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "კავშირი: ${DiagnosticTextCleaner.cleanForDisplay(analysis.rootCause.crossCorrelationReason)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (rootCauseGuide != null) {
                            OutlinedButton(
                                onClick = { activeVisualGuide = rootCauseGuide },
                                border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(16.dp))
                                Text(
                                    text = "სერვისის სქემის ნახვა",
                                    color = S3xyCyan,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp,
                                    modifier = Modifier.padding(start = 6.dp)
                                )
                            }
                        }
                    }
                }

                // 2. YELLOW CARD — Domino Effect (თანმდევი შეცდომები)
                if (analysis.dominoEffects.isNotEmpty()) {
                    val dominoSpeech = analysis.dominoEffects.joinToString(". ") {
                        "${it.code}: ${it.title}. ${it.linkedExplanation}"
                    }
                    Surface(
                        color = AmberWarning.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(19.dp))
                                    Text("თანმდევი შეცდომები", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = AmberWarning)
                                }
                                CardVoiceCopyActions(
                                    itemId = "ai_domino",
                                    textToShare = "თანმდევი შეცდომები: $dominoSpeech",
                                    speakingItemId = speakingItemId,
                                    isTtsLoading = isTtsLoading,
                                    onCopy = ::copyText,
                                    onSpeak = ::speakText
                                )
                            }
                            analysis.dominoEffects.forEach { item ->
                                Surface(
                                    color = ObsidianBackground.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = "${item.code} · ${DiagnosticTextCleaner.cleanForDisplay(item.title)}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AmberWarning
                                        )
                                        Text(
                                            text = DiagnosticTextCleaner.cleanForDisplay(item.linkedExplanation),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. GREEN CARD — Info / Harmless (უვნებელი / საინფორმაციო) with "იგნორირება"
                val visibleBenign = analysis.benignInfo.filterNot { it.code.uppercase() in ignoredCodes }
                if (visibleBenign.isNotEmpty()) {
                    val benignSpeech = visibleBenign.joinToString(". ") {
                        "${it.code}: ${it.title}. ${it.explanation}"
                    }
                    Surface(
                        color = EmeraldNominal.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Info, contentDescription = null, tint = EmeraldNominal, modifier = Modifier.size(19.dp))
                                    Text("უვნებელი / საინფორმაციო", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = EmeraldNominal)
                                }
                                CardVoiceCopyActions(
                                    itemId = "ai_benign",
                                    textToShare = "უვნებელი შეტყობინებები: $benignSpeech",
                                    speakingItemId = speakingItemId,
                                    isTtsLoading = isTtsLoading,
                                    onCopy = ::copyText,
                                    onSpeak = ::speakText
                                )
                            }
                            visibleBenign.forEach { item ->
                                Surface(
                                    color = ObsidianBackground.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp),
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
                                                text = "${item.code} · ${DiagnosticTextCleaner.cleanForDisplay(item.title)}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = EmeraldNominal,
                                                modifier = Modifier.weight(1f)
                                            )
                                            TextButton(
                                                onClick = {
                                                    scope.launch {
                                                        if (historyRepo != null) {
                                                            ignoredCodes = historyRepo.addIgnoredCode(vehicleCtx.vin, item.code)
                                                        } else {
                                                            ignoredCodes = ignoredCodes + item.code.uppercase()
                                                        }
                                                        Toast.makeText(context, "${item.code} დაიგნორირდა", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Rounded.VisibilityOff, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
                                                Text("იგნორირება", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp))
                                            }
                                        }
                                        Text(
                                            text = DiagnosticTextCleaner.cleanForDisplay(item.explanation),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. ACTION PLAN (მოქმედების გეგმა) + "მოგვარდა"
                if (analysis.actionPlan.isNotEmpty()) {
                    val planSpeech = analysis.actionPlan.joinToString(". ") {
                        "ნაბიჯი ${it.stepNumber}: ${it.title}. ${it.detail}"
                    }
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("მოქმედების გეგმა", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = S3xyCyan)
                                CardVoiceCopyActions(
                                    itemId = "ai_action_plan",
                                    textToShare = "მოქმედების გეგმა: $planSpeech",
                                    speakingItemId = speakingItemId,
                                    isTtsLoading = isTtsLoading,
                                    onCopy = ::copyText,
                                    onSpeak = ::speakText
                                )
                            }
                            analysis.actionPlan.forEach { step ->
                                Surface(
                                    color = SurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "${step.stepNumber}. ${DiagnosticTextCleaner.cleanForDisplay(step.title)}",
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.5.sp,
                                                color = TextPrimary,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                text = step.priority,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = S3xyCyan
                                            )
                                        }
                                        Text(
                                            text = DiagnosticTextCleaner.cleanForDisplay(step.detail),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }

                            activeRecord?.let { rec ->
                                if (rec.status == DiagnosticHistoryStatus.RESOLVED) {
                                    Surface(
                                        color = EmeraldNominal.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = "✓ მოგვარდა: ${rec.actionTaken.ifBlank { "დადასტურებულია" }}",
                                            color = EmeraldNominal,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                } else {
                                    Button(
                                        onClick = {
                                            resolveNoteInput = ""
                                            resolveDialogRecord = rec
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldNominal),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth().height(44.dp)
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = ObsidianBackground, modifier = Modifier.size(17.dp))
                                        Text("მოგვარდა", color = ObsidianBackground, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. FOLLOW-UP CHAT (მეორე აზრი)
                activeRecord?.let { rec ->
                    Surface(
                        color = SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("მეორე აზრი (AI კონსულტაცია)", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = TextPrimary)

                            rec.followUps.forEach { fu ->
                                Surface(
                                    color = SurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            text = "კითხვა: ${fu.question}",
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = S3xyCyan
                                        )
                                        Text(
                                            text = DiagnosticTextCleaner.cleanForDisplay(fu.answer),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary,
                                            lineHeight = 18.sp
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            CardVoiceCopyActions(
                                                itemId = "fu_${fu.id}",
                                                textToShare = fu.answer,
                                                speakingItemId = speakingItemId,
                                                isTtsLoading = isTtsLoading,
                                                onCopy = ::copyText,
                                                onSpeak = ::speakText
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = followUpInput,
                                    onValueChange = { followUpInput = it },
                                    placeholder = { Text("დასვით დამატებითი კითხვა...", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val q = followUpInput.trim()
                                        if (q.isEmpty() || isAskingFollowUp) return@Button
                                        if (geminiApiKey.isBlank()) {
                                            showAiVoiceSettings = true
                                            return@Button
                                        }
                                        scope.launch {
                                            isAskingFollowUp = true
                                            try {
                                                val histSummary = DiagnosticsHistoryRepository.buildCompactHistoryForAi(historyList)
                                                val ans = geminiClient.askSecondOpinion(
                                                    apiKey = geminiApiKey,
                                                    vehicle = vehicleCtx,
                                                    record = rec,
                                                    compactHistorySummary = histSummary,
                                                    userQuestion = q
                                                )
                                                val entry = FollowUpEntry(
                                                    id = UUID.randomUUID().toString().take(8),
                                                    question = q,
                                                    answer = ans,
                                                    timestamp = System.currentTimeMillis()
                                                )
                                                followUpInput = ""
                                                activeRecord = rec.copy(followUps = rec.followUps + entry)
                                                if (historyRepo != null) {
                                                    historyList = historyRepo.appendFollowUp(rec.vin, rec.id, entry)
                                                }
                                            } catch (e: Exception) {
                                                Toast.makeText(context, e.message ?: "პასუხის მიღება ვერ მოხერხდა", Toast.LENGTH_SHORT).show()
                                            } finally {
                                                isAskingFollowUp = false
                                            }
                                        }
                                    },
                                    enabled = followUpInput.isNotBlank() && !isAskingFollowUp,
                                    colors = ButtonDefaults.buttonColors(containerColor = S3xyCyan),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier.height(50.dp)
                                ) {
                                    if (isAskingFollowUp) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianBackground)
                                    } else {
                                        Icon(Icons.Rounded.Send, contentDescription = "გაგზავნა", tint = ObsidianBackground, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }

    // Fixed Gemini/ChatGPT-style Bottom Composer Bar (Scanner Tab)
    if (activeTab == 0) {
        val canSend = inputText.isNotBlank() || attachedPhotos.isNotEmpty()
        Surface(
            color = ObsidianBackground,
            tonalElevation = 2.dp,
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = HairlineBorder)

                // Selected image thumbnails strip directly above the bottom bar
                if (attachedPhotos.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        attachedPhotos.forEach { photo ->
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(SurfaceElevated)
                            ) {
                                if (photo.thumbnail != null) {
                                    Image(
                                        bitmap = photo.thumbnail,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Surface(
                                    color = ObsidianBackground.copy(alpha = 0.85f),
                                    shape = CircleShape,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .size(18.dp)
                                        .clickable {
                                            attachedPhotos = attachedPhotos.filterNot { it.id == photo.id }
                                        }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "წაშლა",
                                            tint = TextPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Compact auto-expanding pill input bar
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(26.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (canSend) S3xyCyan.copy(alpha = 0.55f) else HairlineBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Left: "+" popup menu for Camera & Gallery
                        Box {
                            Surface(
                                color = SurfaceElevated,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .clickable { showAttachMenu = true }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "ფოტოს დამატება",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showAttachMenu,
                                onDismissRequest = { showAttachMenu = false },
                                containerColor = SurfaceCard
                            ) {
                                DropdownMenuItem(
                                    text = { Text("კამერა", color = TextPrimary, fontSize = 13.5.sp) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.CameraAlt,
                                            contentDescription = null,
                                            tint = S3xyCyan,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        launchCameraCapture()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("გალერეა", color = TextPrimary, fontSize = 13.5.sp) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.PhotoLibrary,
                                            contentDescription = null,
                                            tint = EmeraldNominal,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    },
                                    onClick = {
                                        showAttachMenu = false
                                        galleryLauncher.launch("image/*")
                                    }
                                )
                            }
                        }

                        // Middle: single-line text input that auto-expands up to 5 lines
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 38.dp)
                                .padding(horizontal = 6.dp, vertical = 9.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (inputText.isEmpty()) {
                                Text(
                                    text = "ჩაწერეთ კოდი ან სიმპტომი...",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = inputText,
                                onValueChange = { inputText = it },
                                textStyle = TextStyle(
                                    color = TextPrimary,
                                    fontSize = 14.sp,
                                    lineHeight = 19.sp
                                ),
                                cursorBrush = SolidColor(S3xyCyan),
                                minLines = 1,
                                maxLines = 5,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Right: Microphone (ka-GE voice input)
                        Surface(
                            color = SurfaceElevated,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.RECORD_AUDIO
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) startGeorgianStt()
                                    else audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = "ხმოვანი შეყვანა",
                                    tint = if (canSend) TextSecondary else S3xyCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        // Right: Send / Analyze button when text or images are attached
                        if (canSend || isAnalyzing) {
                            Surface(
                                color = TeslaCrimson,
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isAnalyzing) { runGeminiAnalysis() }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (isAnalyzing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = TextPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Send,
                                            contentDescription = "AI ანალიზი",
                                            tint = TextPrimary,
                                            modifier = Modifier.size(18.dp)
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
}

@Composable
private fun OfflineAlertMatchCard(
    match: OfflineCodeMatch,
    speakingItemId: String?,
    isTtsLoading: Boolean,
    onCopy: (String) -> Unit,
    onSpeak: (String, String) -> Unit,
    onOpenVisualGuide: (VisualGuideEntry) -> Unit
) {
    var expanded by remember(match.entry.code) { mutableStateOf(true) }
    val sevColor = when (match.effectiveSeverity) {
        TeslaAlertSeverity.STOP_IMMEDIATELY, TeslaAlertSeverity.CRITICAL -> TeslaCrimson
        TeslaAlertSeverity.WARNING -> AmberWarning
        TeslaAlertSeverity.INFO -> EmeraldNominal
    }
    val fullText = buildString {
        append("${match.entry.code}: ${match.effectiveTitleKa}. ")
        if (match.entry.descriptionKa.isNotBlank()) append(match.entry.descriptionKa).append(" ")
        if (match.entry.fixStepsKa.isNotBlank()) append("გამოსწორება: ").append(match.entry.fixStepsKa)
    }

    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, sevColor.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = match.entry.code,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = sevColor
                        )
                        Surface(
                            color = sevColor.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = match.effectiveSeverity.georgianLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = sevColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = DiagnosticTextCleaner.cleanForDisplay(match.effectiveTitleKa),
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        color = TextPrimary
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary
                )
            }

            if (expanded) {
                val ecuName = match.ecuInfo?.nameKa?.takeIf { it.isNotBlank() } ?: match.entry.ecu
                Text(
                    text = "ბლოკი: ${match.entry.ecu} ($ecuName)",
                    fontSize = 11.sp,
                    color = S3xyCyan
                )
                if (match.entry.descriptionKa.isNotBlank()) {
                    Text(
                        text = DiagnosticTextCleaner.cleanForDisplay(match.entry.descriptionKa),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        lineHeight = 17.sp
                    )
                }
                if (match.entry.fixStepsKa.isNotBlank()) {
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "გამოსწორება: ${DiagnosticTextCleaner.cleanForDisplay(match.entry.fixStepsKa)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = EmeraldNominal,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(9.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (match.visualGuide != null) {
                        OutlinedButton(
                            onClick = { onOpenVisualGuide(match.visualGuide) },
                            border = BorderStroke(1.dp, S3xyCyan.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.heightIn(min = 34.dp)
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null, tint = S3xyCyan, modifier = Modifier.size(14.dp))
                            Text("სერვისის სქემის ნახვა", color = S3xyCyan, fontSize = 11.sp, modifier = Modifier.padding(start = 5.dp))
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    CardVoiceCopyActions(
                        itemId = "kb_${match.entry.code}",
                        textToShare = fullText,
                        speakingItemId = speakingItemId,
                        isTtsLoading = isTtsLoading,
                        onCopy = onCopy,
                        onSpeak = onSpeak
                    )
                }
            }
        }
    }
}

@Composable
private fun CardVoiceCopyActions(
    itemId: String,
    textToShare: String,
    speakingItemId: String?,
    isTtsLoading: Boolean,
    onCopy: (String) -> Unit,
    onSpeak: (String, String) -> Unit
) {
    val context = LocalContext.current
    val isThisSpeaking = speakingItemId == itemId
    Row(
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Listen / Stop icon
        Surface(
            color = if (isThisSpeaking) TeslaCrimson.copy(alpha = 0.18f) else Color.Transparent,
            shape = CircleShape,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { onSpeak(itemId, textToShare) }
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isThisSpeaking && isTtsLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 1.6.dp,
                        color = S3xyCyan
                    )
                } else {
                    Icon(
                        imageVector = if (isThisSpeaking) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                        contentDescription = if (isThisSpeaking) "გაჩერება" else "მოსმენა",
                        tint = if (isThisSpeaking) TeslaCrimson else TextSecondary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        // 2. Copy icon
        Surface(
            color = Color.Transparent,
            shape = CircleShape,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { onCopy(textToShare) }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "კოპირება",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // 3. Share icon (Android ACTION_SEND text/plain with cleaned Georgian text)
        Surface(
            color = Color.Transparent,
            shape = CircleShape,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable {
                    val cleaned = DiagnosticTextCleaner.cleanForDisplay(textToShare)
                    if (cleaned.isNotBlank()) {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Tesla დიაგნოსტიკა (TScanner)")
                            putExtra(Intent.EXTRA_TEXT, cleaned)
                        }
                        val chooser = Intent.createChooser(sendIntent, "გაზიარება").apply {
                            if (context !is Activity) {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        }
                        runCatching { context.startActivity(chooser) }
                    }
                }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "გაზიარება",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private suspend fun decodeAndCompressFile(file: File): AttachedScanPhoto? = withContext(Dispatchers.IO) {
    runCatching {
        val raw = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext null
        compressBitmap(raw)
    }.getOrNull()
}

private suspend fun decodeAndCompressUri(context: Context, uri: Uri): AttachedScanPhoto? = withContext(Dispatchers.IO) {
    runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val raw = BitmapFactory.decodeStream(stream) ?: return@withContext null
            compressBitmap(raw)
        }
    }.getOrNull()
}

private fun compressBitmap(source: Bitmap): AttachedScanPhoto {
    val maxDim = 1600
    val scaled = if (source.width > maxDim || source.height > maxDim) {
        val ratio = maxDim.toFloat() / maxOf(source.width, source.height).toFloat()
        Bitmap.createScaledBitmap(
            source,
            (source.width * ratio).roundToInt().coerceAtLeast(1),
            (source.height * ratio).roundToInt().coerceAtLeast(1),
            true
        )
    } else {
        source
    }
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
    val thumb = Bitmap.createScaledBitmap(
        scaled,
        (scaled.width.coerceAtMost(180)).coerceAtLeast(1),
        (scaled.height.coerceAtMost(180)).coerceAtLeast(1),
        true
    )
    return AttachedScanPhoto(
        id = UUID.randomUUID().toString().take(8),
        jpegBytes = out.toByteArray(),
        thumbnail = thumb.asImageBitmap()
    )
}
