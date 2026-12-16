package com.teslakey.companion.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.teslakey.companion.R
import com.teslakey.companion.TeslaMediaApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Transparent trampoline Activity launched from Quick Settings Tile (MirrorTileService)
 * or from the in-app S3XY Mirror switch to request MediaProjection screen capture permission
 * and start [ScreenMirrorForegroundService].
 *
 * Android 14/15 (Samsung One UI 6/7) safeguards:
 * 1. Requests default-display capture via MediaProjectionConfig.createConfigForDefaultDisplay() on API 34+
 *    so One UI captures the entire screen cleanly.
 * 2. Keeps this transparent Activity alive until ScreenMirrorForegroundService completes
 *    startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) + getMediaProjection()
 *    (bounded by a 1500ms timeout) so One UI never rejects the FGS start or invalidates the token.
 */
class MirrorPermissionActivity : ComponentActivity() {

    private var launchedPrompt = false

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val startSeqBefore = MirrorStateHolder.serviceStartSeq.value
            val serviceIntent = Intent(this, ScreenMirrorForegroundService::class.java).apply {
                action = ScreenMirrorForegroundService.ACTION_START
                putExtra(ScreenMirrorForegroundService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenMirrorForegroundService.EXTRA_RESULT_DATA, data)
            }
            val started = runCatching {
                ContextCompat.startForegroundService(this, serviceIntent)
                true
            }.getOrElse {
                MirrorStateHolder.setMirroring(false)
                MirrorStateHolder.requestTileSync(this)
                Toast.makeText(this, getString(R.string.mirror_start_failed), Toast.LENGTH_SHORT).show()
                false
            }
            if (started) {
                lifecycleScope.launch {
                    withTimeoutOrNull(1_500L) {
                        MirrorStateHolder.serviceStartSeq.first { it > startSeqBefore }
                    }
                    if (!MirrorStateHolder.isMirroring.value) {
                        val err = MirrorStateHolder.lastError.value
                        if (!err.isNullOrBlank()) {
                            Toast.makeText(
                                this@MirrorPermissionActivity,
                                "${getString(R.string.mirror_start_failed)}: $err",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                    finish()
                }
            } else {
                finish()
            }
        } else {
            MirrorStateHolder.setMirroring(false)
            MirrorStateHolder.requestTileSync(this)
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (MirrorStateHolder.isMirroring.value) {
            finish()
            return
        }

        val container = (application as? TeslaMediaApplication)?.container
        val userKey = container?.prefsRepository?.loadBridgeConfig()?.userKey?.trim().orEmpty()
        if (userKey.isEmpty()) {
            Toast.makeText(this, getString(R.string.mirror_login_required), Toast.LENGTH_SHORT).show()
            MirrorStateHolder.setMirroring(false)
            MirrorStateHolder.requestTileSync(this)
            finish()
            return
        }

        if (!launchedPrompt) {
            launchedPrompt = true
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            if (manager == null) {
                Toast.makeText(this, getString(R.string.mirror_start_failed), Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching {
                    manager.createScreenCaptureIntent(
                        MediaProjectionConfig.createConfigForDefaultDisplay()
                    )
                }.getOrElse {
                    manager.createScreenCaptureIntent()
                }
            } else {
                manager.createScreenCaptureIntent()
            }
            runCatching {
                captureLauncher.launch(captureIntent)
            }.onFailure {
                MirrorStateHolder.setMirroring(false)
                MirrorStateHolder.requestTileSync(this)
                finish()
            }
        }
    }
}
