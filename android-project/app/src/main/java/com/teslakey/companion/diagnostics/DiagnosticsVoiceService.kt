package com.teslakey.companion.diagnostics

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val VOICE_TAG = "DiagnosticsVoice"
private val TTS_JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
const val VOICE_SERVER_UNAVAILABLE_KA = "ხმოვანი წაკითხვა დროებით მიუწვდომელია"

/**
 * Georgian Neural TTS player with a reliable 3-tier fallback chain:
 * 1. Primary selected cloud provider (Giuu or Eko)
 * 2. Automatic retry with the alternate cloud provider (Eko <-> Giuu) if #1 fails/returns 401/times out
 * 3. Automatic fallback to Android built-in TextToSpeech (ka-GE / system default) if both cloud endpoints fail
 *
 * Strips Markdown symbols before speech synthesis and supports live playback speed (0.75x - 1.75x).
 */
class DiagnosticsVoiceService(
    context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {
    private val appContext = context.applicationContext

    private val _speakingItemId = MutableStateFlow<String?>(null)
    val speakingItemId: StateFlow<String?> = _speakingItemId.asStateFlow()

    private val _isTtsLoading = MutableStateFlow(false)
    val isTtsLoading: StateFlow<Boolean> = _isTtsLoading.asStateFlow()

    @Volatile
    private var mediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeTempFile: File? = null

    @Volatile
    private var nativeTts: TextToSpeech? = null

    @Volatile
    private var nativeTtsReady: Boolean = false

    private var nativeTtsInitDeferred: CompletableDeferred<Boolean>? = null

    suspend fun speak(
        itemId: String,
        rawText: String,
        provider: TtsProviderOption = TtsProviderOption.GIUU,
        speechSpeed: Float = 1.25f
    ): Result<Unit> {
        val cleaned = DiagnosticTextCleaner.cleanForSpeech(rawText)
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("წასაკითხი ტექსტი ცარიელია."))
        }

        // Toggle off if already playing this exact item
        if (_speakingItemId.value == itemId) {
            stopSpeaking()
            return Result.success(Unit)
        }

        stopSpeaking()
        _speakingItemId.value = itemId
        _isTtsLoading.value = true

        val clampedSpeed = speechSpeed.coerceIn(0.75f, 1.75f)
        val fallbackProvider = if (provider == TtsProviderOption.EKO) {
            TtsProviderOption.GIUU
        } else {
            TtsProviderOption.EKO
        }
        val providerOrder = listOf(provider, fallbackProvider)

        var lastCloudError: Throwable? = null

        // Tier 1 & Tier 2: Primary cloud provider -> Alternate cloud provider
        for (candidate in providerOrder) {
            if (_speakingItemId.value != itemId) return Result.success(Unit)
            val audioResult = runCatching { fetchTtsAudio(candidate.endpointUrl, cleaned) }
            val audioFile = audioResult.getOrNull()
            if (audioFile != null) {
                if (_speakingItemId.value != itemId) {
                    runCatching { audioFile.delete() }
                    return Result.success(Unit)
                }
                val playResult = runCatching { playAudioFile(itemId, audioFile, clampedSpeed) }
                if (playResult.isSuccess) {
                    return Result.success(Unit)
                } else {
                    lastCloudError = playResult.exceptionOrNull()
                    Log.w(VOICE_TAG, "MediaPlayer failed for ${candidate.label}: ${lastCloudError?.message}")
                    runCatching { audioFile.delete() }
                }
            } else {
                val err = audioResult.exceptionOrNull()
                if (err is CancellationException) {
                    stopSpeaking()
                    throw err
                }
                lastCloudError = err
                Log.w(VOICE_TAG, "Cloud TTS failed (${candidate.label}): ${err?.message}")
            }
        }

        // Tier 3: Automatic fallback to Android built-in TextToSpeech
        if (_speakingItemId.value != itemId) return Result.success(Unit)
        val nativeOk = runCatching { speakWithAndroidTts(itemId, cleaned, clampedSpeed) }.getOrDefault(false)
        if (nativeOk) {
            return Result.success(Unit)
        }

        stopSpeaking()
        return Result.failure(IllegalStateException(VOICE_SERVER_UNAVAILABLE_KA, lastCloudError))
    }

    fun updatePlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.75f)
        val player = mediaPlayer
        if (player != null) {
            runCatching {
                if (player.isPlaying) {
                    player.playbackParams = player.playbackParams.setSpeed(clamped)
                }
            }
        }
        runCatching {
            nativeTts?.setSpeechRate(clamped)
        }
    }

    fun stopSpeaking() {
        _isTtsLoading.value = false
        _speakingItemId.value = null

        val player = mediaPlayer
        mediaPlayer = null
        runCatching {
            if (player != null) {
                if (player.isPlaying) player.stop()
                player.reset()
                player.release()
            }
        }

        runCatching {
            if (nativeTtsReady) {
                nativeTts?.stop()
            }
        }

        val tempFile = activeTempFile
        activeTempFile = null
        runCatching { tempFile?.delete() }
    }

    fun shutdown() {
        stopSpeaking()
        val tts = nativeTts
        nativeTts = null
        nativeTtsReady = false
        nativeTtsInitDeferred = null
        runCatching { tts?.shutdown() }
    }

    private suspend fun fetchTtsAudio(endpointUrl: String, text: String): File =
        withContext(Dispatchers.IO) {
            val payload = JSONObject()
                .put("text", text)
                .put("lang", "ka-GE")
                .toString()

            val request = Request.Builder()
                .url(endpointUrl)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "audio/mpeg, audio/*;q=0.9, */*;q=0.5")
                .header("User-Agent", "S3XY-Drive-Android/1.0")
                .post(payload.toRequestBody(TTS_JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("TTS HTTP ${response.code}")
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase(Locale.US)
                if (contentType.contains("application/json") || contentType.contains("text/html") || contentType.contains("text/plain")) {
                    error("TTS returned non-audio content-type: $contentType")
                }
                val bytes = response.body?.bytes()
                    ?: error("TTS სერვერმა ცარიელი აუდიო დააბრუნა")
                if (bytes.size < 128) {
                    error("TTS აუდიო ფაილი არასაკმარისია (${bytes.size} bytes)")
                }

                val ext = when {
                    contentType.contains("wav") -> "wav"
                    contentType.contains("ogg") -> "ogg"
                    contentType.contains("mp4") || contentType.contains("m4a") -> "m4a"
                    else -> "mp3"
                }
                val dir = File(appContext.cacheDir, "tscanner_tts").apply { mkdirs() }
                val outFile = File(dir, "tts_${UUID.randomUUID()}.$ext")
                outFile.writeBytes(bytes)
                outFile
            }
        }

    private suspend fun playAudioFile(itemId: String, audioFile: File, speechSpeed: Float) =
        withContext(Dispatchers.Main) {
            activeTempFile = audioFile
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(audioFile.absolutePath)
                setOnCompletionListener {
                    if (_speakingItemId.value == itemId) stopSpeaking()
                    else runCatching { audioFile.delete() }
                }
                setOnErrorListener { _, _, _ ->
                    if (_speakingItemId.value == itemId) stopSpeaking()
                    else runCatching { audioFile.delete() }
                    true
                }
                prepare()
                runCatching {
                    playbackParams = playbackParams.setSpeed(speechSpeed)
                }
                if (!isPlaying) start()
            }
            mediaPlayer = player
            _isTtsLoading.value = false
        }

    private suspend fun ensureAndroidTtsInitialized(): Boolean {
        if (nativeTtsReady && nativeTts != null) return true
        val existingDeferred = nativeTtsInitDeferred
        if (existingDeferred != null && !existingDeferred.isCompleted) {
            return withTimeoutOrNull(4_000L) { existingDeferred.await() } ?: false
        }

        val deferred = CompletableDeferred<Boolean>()
        nativeTtsInitDeferred = deferred

        withContext(Dispatchers.Main) {
            runCatching {
                nativeTts = TextToSpeech(appContext) { status ->
                    val ok = status == TextToSpeech.SUCCESS
                    nativeTtsReady = ok
                    if (ok) {
                        val tts = nativeTts
                        val georgian = Locale("ka", "GE")
                        val kaRes = tts?.isLanguageAvailable(georgian) ?: TextToSpeech.LANG_NOT_SUPPORTED
                        when {
                            kaRes >= TextToSpeech.LANG_AVAILABLE -> tts?.language = georgian
                            else -> {
                                val defRes = tts?.isLanguageAvailable(Locale.getDefault()) ?: TextToSpeech.LANG_NOT_SUPPORTED
                                if (defRes >= TextToSpeech.LANG_AVAILABLE) {
                                    tts?.language = Locale.getDefault()
                                } else {
                                    tts?.language = Locale.US
                                }
                            }
                        }
                    }
                    deferred.complete(ok)
                }
            }.onFailure {
                deferred.complete(false)
            }
        }
        return withTimeoutOrNull(4_000L) { deferred.await() } ?: false
    }

    private suspend fun speakWithAndroidTts(itemId: String, text: String, speechSpeed: Float): Boolean {
        val ready = ensureAndroidTtsInitialized()
        val tts = nativeTts
        if (!ready || tts == null) return false
        if (_speakingItemId.value != itemId) return true

        return withContext(Dispatchers.Main) {
            val utteranceId = "tscanner_${itemId}_${System.currentTimeMillis()}"
            tts.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts.setSpeechRate(speechSpeed)
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {
                    _isTtsLoading.value = false
                }

                override fun onDone(id: String?) {
                    if (_speakingItemId.value == itemId) {
                        _isTtsLoading.value = false
                        _speakingItemId.value = null
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) {
                    if (_speakingItemId.value == itemId) {
                        _isTtsLoading.value = false
                        _speakingItemId.value = null
                    }
                }

                override fun onError(id: String?, errorCode: Int) {
                    if (_speakingItemId.value == itemId) {
                        _isTtsLoading.value = false
                        _speakingItemId.value = null
                    }
                }
            })

            // Split long diagnostic text safely under Android TTS maxSpeechInputLength
            val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3500)
            val chunks = text.chunked(maxLen).ifEmpty { listOf(text) }
            var spokeAny = false
            chunks.forEachIndexed { idx, chunk ->
                val queueMode = if (idx == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                val uId = if (idx == chunks.lastIndex) utteranceId else "${utteranceId}_$idx"
                val rc = tts.speak(chunk, queueMode, null, uId)
                if (rc == TextToSpeech.SUCCESS) spokeAny = true
            }
            if (spokeAny) {
                _isTtsLoading.value = false
            }
            spokeAny
        }
    }
}
