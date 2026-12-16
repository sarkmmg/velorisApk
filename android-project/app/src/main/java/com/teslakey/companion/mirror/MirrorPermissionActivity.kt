package com.teslakey.companion.mirror

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.teslakey.companion.R
import com.teslakey.companion.TeslaMediaApplication

/**
 * Transparent trampoline Activity launched from Quick Settings Tile (MirrorTileService)
 * or from the in-app S3XY Mirror switch to request MediaProjection screen capture permission
 * and start [ScreenMirrorForegroundService].
 */
class MirrorPermissionActivity : ComponentActivity() {

    private var launchedPrompt = false

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenMirrorForegroundService::class.java).apply {
                action = ScreenMirrorForegroundService.ACTION_START
                putExtra(ScreenMirrorForegroundService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenMirrorForegroundService.EXTRA_RESULT_DATA, data)
            }
            runCatching {
                ContextCompat.startForegroundService(this, serviceIntent)
            }.onFailure {
                MirrorStateHolder.setMirroring(false)
                MirrorStateHolder.requestTileSync(this)
                Toast.makeText(this, getString(R.string.mirror_start_failed), Toast.LENGTH_SHORT).show()
            }
        } else {
            MirrorStateHolder.setMirroring(false)
            MirrorStateHolder.requestTileSync(this)
        }
        finish()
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
            runCatching {
                captureLauncher.launch(manager.createScreenCaptureIntent())
            }.onFailure {
                MirrorStateHolder.setMirroring(false)
                MirrorStateHolder.requestTileSync(this)
                finish()
            }
        }
    }
}
