package com.teslakey.companion.ble

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Lightweight PCM synthesized lock/unlock confirmation chime player.
 * Uses USAGE_ASSISTANCE_SONIFICATION and respects Android's Silent ringer mode.
 */
class LockSoundPlayer(private val context: Context) {

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "s3xy-lock-chime").apply { isDaemon = true }
    }

    fun playLockChime() {
        executor.execute {
            playTwoTone(
                firstHz = 880.0,
                firstMs = 75,
                gapMs = 40,
                secondHz = 660.0,
                secondMs = 115
            )
        }
    }

    fun playUnlockChime() {
        executor.execute {
            playTwoTone(
                firstHz = 660.0,
                firstMs = 70,
                gapMs = 35,
                secondHz = 990.0,
                secondMs = 110
            )
        }
    }

    private fun playTwoTone(
        firstHz: Double,
        firstMs: Int,
        gapMs: Int,
        secondHz: Double,
        secondMs: Int
    ) {
        runCatching {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager?.ringerMode == AudioManager.RINGER_MODE_SILENT) {
                return
            }

            val pcm = buildTwoTonePcm(firstHz, firstMs, gapMs, secondHz, secondMs)
            val bufferBytes = pcm.size * 2
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val track = AudioTrack(
                attrs,
                format,
                bufferBytes,
                AudioTrack.MODE_STATIC,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
            try {
                track.write(pcm, 0, pcm.size)
                track.play()
                val durationMs = (firstMs + gapMs + secondMs + 45).toLong()
                Thread.sleep(durationMs)
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    private fun buildTwoTonePcm(
        firstHz: Double,
        firstMs: Int,
        gapMs: Int,
        secondHz: Double,
        secondMs: Int
    ): ShortArray {
        val firstSamples = (SAMPLE_RATE_HZ * firstMs) / 1000
        val gapSamples = (SAMPLE_RATE_HZ * gapMs) / 1000
        val secondSamples = (SAMPLE_RATE_HZ * secondMs) / 1000
        val out = ShortArray(firstSamples + gapSamples + secondSamples)

        writeSineTone(out, 0, firstSamples, firstHz)
        writeSineTone(out, firstSamples + gapSamples, secondSamples, secondHz)
        return out
    }

    private fun writeSineTone(out: ShortArray, offset: Int, count: Int, freqHz: Double) {
        val fadeSamples = min(count / 5, (SAMPLE_RATE_HZ * 12) / 1000).coerceAtLeast(1)
        val amplitude = 0.42 * Short.MAX_VALUE
        for (i in 0 until count) {
            val env = when {
                i < fadeSamples -> i.toDouble() / fadeSamples
                i > count - fadeSamples -> (count - i).toDouble() / fadeSamples
                else -> 1.0
            }.coerceIn(0.0, 1.0)
            val angle = 2.0 * PI * freqHz * i / SAMPLE_RATE_HZ
            out[offset + i] = (sin(angle) * amplitude * env).toInt().toShort()
        }
    }

    companion object {
        private const val SAMPLE_RATE_HZ = 24_000
    }
}
