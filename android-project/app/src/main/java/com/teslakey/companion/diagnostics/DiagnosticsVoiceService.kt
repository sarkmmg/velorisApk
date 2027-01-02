package com.teslakey.companion.diagnostics

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

private const val VOICE_TAG = "DiagnosticsVoice"
private val TTS_JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
const val VOICE_SERVER_UNAVAILABLE_KA = "ხმოვანი სერვერი დროებით მიუწვდომელია"

/**
 * Georgian Neural TTS player supporting Eko and Giuu endpoints with adjustable playback speed (0.75x - 1.75x).
 * Strips Markdown symbols before speech synthesis so English Tesla codes and Georgian text read cleanly.
 */
class DiagnosticsVoiceService(
    context: Context,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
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

    suspend fun speak(
        itemId: String,
        rawText: String,
        provider: TtsProviderOption = TtsProviderOption.EKO,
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
        return try {
            val audioFile = fetchTtsAudio(provider.endpointUrl, cleaned)
            if (_speakingItemId.value != itemId) {
                audioFile.delete()
                return Result.success(Unit)
            }
            playAudioFile(itemId, audioFile, clampedSpeed)
            Result.success(Unit)
        } catch (e: CancellationException) {
            stopSpeaking()
            throw e
        } catch (e: Exception) {
            Log.w(VOICE_TAG, "TTS request failed (${provider.label}): ${e.message}")
            stopSpeaking()
            Result.failure(IllegalStateException(VOICE_SERVER_UNAVAILABLE_KA, e))
        }
    }

    fun updatePlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.75f, 1.75f)
        val player = mediaPlayer ?: return
        runCatching {
            if (player.isPlaying) {
                player.playbackParams = player.playbackParams.setSpeed(clamped)
            }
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

        val tempFile = activeTempFile
        activeTempFile = null
        runCatching { tempFile?.delete() }
    }

    private suspend fun fetchTtsAudio(endpointUrl: String, text: String): File =
        withContext(Dispatchers.IO) {
            val payload = JSONObject().put("text", text).toString()
            val request = Request.Builder()
                .url(endpointUrl)
                .header("Content-Type", "application/json")
                .post(payload.toRequestBody(TTS_JSON_MEDIA_TYPE))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("TTS HTTP ${response.code}")
                }
                val bytes = response.body?.bytes()
                    ?: error("TTS სერვერმა ცარიელი აუდიო დააბრუნა")
                if (bytes.isEmpty()) error("TTS აუდიო ფაილი ცარიელია")

                val dir = File(appContext.cacheDir, "tscanner_tts").apply { mkdirs() }
                val outFile = File(dir, "tts_${UUID.randomUUID()}.mp3")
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
}
