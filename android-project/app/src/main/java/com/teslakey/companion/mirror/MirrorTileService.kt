package com.teslakey.companion.mirror

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.teslakey.companion.R

/**
 * Quick Settings Tile ("S3XY Mirror"):
 * - Single tap when inactive -> opens transparent [MirrorPermissionActivity] to request MediaProjection
 *   and start [ScreenMirrorForegroundService] (Tile -> STATE_ACTIVE).
 * - Single tap when active -> stops mirroring, notifies backend /mirror/stop and Firebase
 *   `/teslamedia/{userKey}/mirrorState -> { active: false }` (Tile -> STATE_INACTIVE).
 * - Long press -> opens S3XY Drive Settings screen via QS_TILE_PREFERENCES.
 */
class MirrorTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        if (MirrorStateHolder.isMirroring.value) {
            MirrorStateHolder.requestStopMirroring(this)
            updateTileState(active = false)
            return
        }

        val permissionIntent = Intent(this, MirrorPermissionActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    2121,
                    permissionIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(permissionIntent)
            }
        }
    }

    private fun syncTileUi() {
        updateTileState(active = MirrorStateHolder.isMirroring.value)
    }

    private fun updateTileState(active: Boolean) {
        val tile = qsTile ?: return
        tile.label = getString(R.string.mirror_tile_label)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = getString(
                if (active) R.string.mirror_tile_subtitle_on else R.string.mirror_tile_subtitle_off
            )
        }
        runCatching { tile.updateTile() }
    }
}
