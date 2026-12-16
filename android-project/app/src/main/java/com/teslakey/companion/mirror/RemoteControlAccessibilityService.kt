package com.teslakey.companion.mirror

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.teslakey.companion.TeslaMediaApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AccessibilityService enabling remote touch, swipe, navigation keys (back/home/recents),
 * and app launches from the Tesla browser by polling `/teslamedia/{userKey}/mirrorCommand.json`.
 */
class RemoteControlAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    @Volatile
    private var lastHandledTs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        MirrorStateHolder.setAccessibilityRunning(true)
        startCommandPolling()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Remote commands are driven via Firebase RTDB polling
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopCommandPolling()
        MirrorStateHolder.setAccessibilityRunning(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopCommandPolling()
        MirrorStateHolder.setAccessibilityRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startCommandPolling() {
        pollJob?.cancel()
        pollJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive) {
                try {
                    pollOnce()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Keep accessibility command listener resilient to transient network errors
                }
                delay(COMMAND_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopCommandPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun pollOnce() {
        // Ignore all mirrorCommand events immediately if screen mirroring is OFF on this device
        if (!MirrorStateHolder.isMirrorProjectionRunning) return

        val container = (applicationContext as? TeslaMediaApplication)?.container ?: return
        val cfg = container.prefsRepository.loadBridgeConfig()
        val userKey = cfg.userKey.trim()
        val localDeviceId = cfg.deviceId.trim()
        if (userKey.isEmpty()) return

        val cmd = container.serverClient.fetchMirrorCommand(userKey) ?: return

        // Re-check local projection state and targetDeviceId before acting on or deleting the command
        if (!MirrorProtocol.shouldExecuteMirrorCommand(
                isMirrorProjectionRunning = MirrorStateHolder.isMirrorProjectionRunning,
                targetDeviceId = cmd.targetDeviceId,
                localDeviceId = localDeviceId
            )
        ) {
            return
        }

        val nowMs = System.currentTimeMillis()
        if (!MirrorProtocol.isMirrorCommandFresh(cmd.ts, nowMs)) {
            container.serverClient.deleteMirrorCommand(userKey)
            return
        }
        if (cmd.ts <= lastHandledTs) {
            container.serverClient.deleteMirrorCommand(userKey)
            return
        }

        lastHandledTs = cmd.ts
        executeCommand(cmd)
        container.serverClient.deleteMirrorCommand(userKey)
    }

    private suspend fun executeCommand(cmd: MirrorCommand) {
        if (!MirrorStateHolder.isMirrorProjectionRunning) return
        val (screenW, screenH) = getRealScreenSize()
        withContext(Dispatchers.Main) {
            if (!MirrorStateHolder.isMirrorProjectionRunning) return@withContext
            when (cmd.type) {
                "tap" -> {
                    val px = MirrorProtocol.normalizedToPixel(cmd.x, screenW)
                    val py = MirrorProtocol.normalizedToPixel(cmd.y, screenH)
                    val path = Path().apply { moveTo(px, py) }
                    val stroke = GestureDescription.StrokeDescription(path, 0L, TAP_DURATION_MS)
                    val gesture = GestureDescription.Builder().addStroke(stroke).build()
                    runCatching { dispatchGesture(gesture, null, null) }
                }

                "swipe" -> {
                    val startX = MirrorProtocol.normalizedToPixel(cmd.x1, screenW)
                    val startY = MirrorProtocol.normalizedToPixel(cmd.y1, screenH)
                    val endX = MirrorProtocol.normalizedToPixel(cmd.x2, screenW)
                    val endY = MirrorProtocol.normalizedToPixel(cmd.y2, screenH)
                    val duration = cmd.durationMs.coerceIn(
                        MirrorProtocol.MIN_SWIPE_DURATION_MS,
                        MirrorProtocol.MAX_SWIPE_DURATION_MS
                    )
                    val path = Path().apply {
                        moveTo(startX, startY)
                        lineTo(endX, endY)
                    }
                    val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
                    val gesture = GestureDescription.Builder().addStroke(stroke).build()
                    runCatching { dispatchGesture(gesture, null, null) }
                }

                "back" -> runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                "home" -> runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                "recents" -> runCatching { performGlobalAction(GLOBAL_ACTION_RECENTS) }

                "launch_app" -> {
                    val pkg = cmd.pkg.trim()
                    if (MirrorProtocol.isValidPackageName(pkg)) {
                        runCatching {
                            val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                            if (launchIntent != null) {
                                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(launchIntent)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun getRealScreenSize(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Pair(bounds.width().coerceAtLeast(2), bounds.height().coerceAtLeast(2))
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay?.getRealMetrics(dm)
            val w = if (dm.widthPixels > 0) dm.widthPixels else resources.displayMetrics.widthPixels
            val h = if (dm.heightPixels > 0) dm.heightPixels else resources.displayMetrics.heightPixels
            Pair(w.coerceAtLeast(2), h.coerceAtLeast(2))
        }
    }

    companion object {
        private const val COMMAND_POLL_INTERVAL_MS = 250L
        private const val TAP_DURATION_MS = 50L
    }
}
