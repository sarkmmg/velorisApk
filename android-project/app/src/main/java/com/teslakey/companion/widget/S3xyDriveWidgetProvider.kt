package com.teslakey.companion.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R
import com.teslakey.companion.TeslaMediaApplication
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.ui.components.VehicleModelPreset
import com.teslakey.companion.ui.components.VehiclePaintProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Tesla-inspired 4x2 Home Screen Widget for S3XY Drive.
 * Shows live vehicle name, battery %, Sentry red eye dot, painted vehicle render, last sync time,
 * and 5 direct BLE quick actions: Lock/Unlock, Climate, Charge Port/Charging, Frunk, and Remote Start.
 */
class S3xyDriveWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        if (appWidgetIds.isEmpty()) return
        val appCtx = context.applicationContext
        val container = (appCtx as? TeslaMediaApplication)?.container
        if (container != null) {
            persistLiveSnapshot(appCtx, container.bleEngine)
            container.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                renderWidgets(appCtx, appWidgetManager, appWidgetIds)
            }
        } else {
            renderWidgets(appCtx, appWidgetManager, appWidgetIds)
        }
    }

    private data class WidgetSnapshot(
        val batteryPct: Int? = null,
        val locked: Boolean = true,
        val climateOn: Boolean = false,
        val charging: Boolean = false,
        val chargePortOpen: Boolean = false,
        val frunkOpen: Boolean = false,
        val sentryOn: Boolean = false,
        val remoteStartActive: Boolean = false,
        val bleConnected: Boolean = false,
        val lastUpdatedMs: Long = 0L
    )

    companion object {
        const val ACTION_TOGGLE_LOCK = "com.teslakey.companion.widget.ACTION_TOGGLE_LOCK"
        const val ACTION_TOGGLE_CLIMATE = "com.teslakey.companion.widget.ACTION_TOGGLE_CLIMATE"
        const val ACTION_TOGGLE_CHARGE = "com.teslakey.companion.widget.ACTION_TOGGLE_CHARGE"
        const val ACTION_OPEN_FRUNK = "com.teslakey.companion.widget.ACTION_OPEN_FRUNK"
        const val ACTION_REMOTE_START = "com.teslakey.companion.widget.ACTION_REMOTE_START"
        const val ACTION_REFRESH = "com.teslakey.companion.widget.ACTION_REFRESH"

        private val WIDGET_ACTIONS = setOf(
            ACTION_TOGGLE_LOCK,
            ACTION_TOGGLE_CLIMATE,
            ACTION_TOGGLE_CHARGE,
            ACTION_OPEN_FRUNK,
            ACTION_REMOTE_START,
            ACTION_REFRESH
        )

        private const val COMMAND_TIMEOUT_MS = 7_500L
        private const val POST_REFRESH_TIMEOUT_MS = 1_500L
        private const val PREFS_NAME = "s3xy_drive_widget_cache"
        private const val KEY_BATTERY = "battery_pct"
        private const val KEY_LOCKED = "locked"
        private const val KEY_CLIMATE_ON = "climate_on"
        private const val KEY_CHARGING = "charging"
        private const val KEY_PORT_OPEN = "charge_port_open"
        private const val KEY_FRUNK_OPEN = "frunk_open"
        private const val KEY_SENTRY_ON = "sentry_on"
        private const val KEY_REMOTE_START_UNTIL = "remote_start_until_ms"
        private const val KEY_BLE_CONNECTED = "ble_connected"
        private const val KEY_LAST_UPDATED = "last_updated_ms"

        internal fun isSupportedAction(action: String): Boolean = action in WIDGET_ACTIONS

        internal fun handleWidgetAction(
            appCtx: Context,
            action: String,
            pendingResult: android.content.BroadcastReceiver.PendingResult
        ) {
            val localizedCtx = LocaleHelper.wrapContext(appCtx)
            val container = (appCtx as? TeslaMediaApplication)?.container
            if (container == null) {
                pendingResult.finish()
                return
            }
            val cfg = container.prefsRepository.loadBridgeConfig()

            if (cfg.effectiveBleKey.isBlank()) {
                showToast(localizedCtx, localizedCtx.getString(R.string.widget_no_vehicle_toast))
                container.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                    try { renderAllWidgets(appCtx) } finally { pendingResult.finish() }
                }
                return
            }
            if (!container.bleEngine.bleEnabled.value) {
                showToast(localizedCtx, localizedCtx.getString(R.string.widget_ble_off))
                container.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                    try { renderAllWidgets(appCtx) } finally { pendingResult.finish() }
                }
                return
            }

            val busyLabel = if (action == ACTION_REFRESH) {
                localizedCtx.getString(R.string.widget_refreshing)
            } else {
                localizedCtx.getString(R.string.widget_sending_command)
            }

            container.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                var postStatus: String? = null
                try {
                    renderAllWidgets(appCtx, transientStatus = busyLabel)
                    val engine = container.bleEngine
                    val cached = loadSnapshot(appCtx)
                    val snap = engine.controllerState.value.snapshot
                    val closure = engine.closureState.value
                    val telemetry = engine.bleTelemetry.value

                    val isLocked = snap.isLocked ?: if (engine.hasLiveBleTelemetry.value) closure.locked else cached.locked
                    val isClimateOn = snap.isClimateOn ?: cached.climateOn
                    val isCharging = snap.isCharging ?: (
                        telemetry?.charging?.state.equals("Charging", ignoreCase = true) ||
                            cached.charging
                        )
                    val isChargePortOpen = snap.isChargePortOpen ?: if (engine.hasLiveBleTelemetry.value) {
                        closure.chargePortOpen
                    } else {
                        cached.chargePortOpen
                    }

                    when (action) {
                        ACTION_REFRESH -> {
                            withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                                engine.refreshTelemetryNow(wake = false)
                            }
                        }
                        ACTION_TOGGLE_LOCK -> {
                            val cmd = if (isLocked) "unlock" else "lock"
                            val ok = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                                engine.executeCommandAwait(cmd)
                            } == true
                            if (ok) {
                                withTimeoutOrNull(POST_REFRESH_TIMEOUT_MS) { engine.refreshAfterRemoteCommand(cmd) }
                            } else {
                                postStatus = localizedCtx.getString(R.string.widget_cmd_failed)
                            }
                        }
                        ACTION_TOGGLE_CLIMATE -> {
                            val cmd = if (isClimateOn) "climate-off" else "climate-on"
                            val ok = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                                engine.executeCommandAwait(cmd)
                            } == true
                            if (ok) {
                                withTimeoutOrNull(POST_REFRESH_TIMEOUT_MS) { engine.refreshAfterRemoteCommand(cmd) }
                            } else {
                                postStatus = localizedCtx.getString(R.string.widget_cmd_failed)
                            }
                        }
                        ACTION_TOGGLE_CHARGE -> {
                            val cmd = when {
                                isCharging -> "charging-stop"
                                isChargePortOpen -> "charge-port-close"
                                else -> "charge-port-open"
                            }
                            val ok = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                                engine.executeCommandAwait(cmd)
                            } == true
                            if (ok) {
                                withTimeoutOrNull(POST_REFRESH_TIMEOUT_MS) { engine.refreshAfterRemoteCommand(cmd) }
                            } else {
                                postStatus = localizedCtx.getString(R.string.widget_cmd_failed)
                            }
                        }
                        ACTION_OPEN_FRUNK -> {
                            val ok = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                                engine.executeCommandAwait("frunk-open")
                            } == true
                            if (ok) {
                                withTimeoutOrNull(POST_REFRESH_TIMEOUT_MS) { engine.refreshAfterRemoteCommand("frunk-open") }
                            } else {
                                postStatus = localizedCtx.getString(R.string.widget_cmd_failed)
                            }
                        }
                        ACTION_REMOTE_START -> {
                            val ok = withTimeoutOrNull(COMMAND_TIMEOUT_MS) {
                                engine.executeCommandAwait("drive")
                            } == true
                            if (ok) {
                                postStatus = localizedCtx.getString(R.string.widget_remote_start_ready)
                                showToast(localizedCtx, localizedCtx.getString(R.string.remote_start_active_notice))
                            } else {
                                postStatus = localizedCtx.getString(R.string.widget_cmd_failed)
                            }
                        }
                    }
                    persistLiveSnapshot(appCtx, engine)
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    postStatus = localizedCtx.getString(R.string.widget_cmd_failed)
                } finally {
                    renderAllWidgets(appCtx, transientStatus = postStatus)
                    pendingResult.finish()
                }
            }
        }

        fun hasActiveWidgets(context: Context): Boolean {
            return getWidgetIds(context).isNotEmpty()
        }

        fun syncFromEngine(context: Context, engine: TeslaBleEngine) {
            val appCtx = context.applicationContext
            persistLiveSnapshot(appCtx, engine)
            if (hasActiveWidgets(appCtx)) {
                val container = (appCtx as? TeslaMediaApplication)?.container
                if (container != null) {
                    container.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                        renderAllWidgets(appCtx)
                    }
                } else {
                    renderAllWidgets(appCtx)
                }
            }
        }

        fun requestUpdateAll(context: Context) {
            val appCtx = context.applicationContext
            if (hasActiveWidgets(appCtx)) {
                val container = (appCtx as? TeslaMediaApplication)?.container
                if (container != null) {
                    container.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
                        renderAllWidgets(appCtx)
                    }
                } else {
                    renderAllWidgets(appCtx)
                }
            }
        }

        private fun getWidgetIds(context: Context): IntArray {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, S3xyDriveWidgetProvider::class.java)
            return runCatching { manager.getAppWidgetIds(component) }.getOrDefault(IntArray(0))
        }

        private fun persistLiveSnapshot(context: Context, engine: TeslaBleEngine) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = loadSnapshot(context)
            val snap = engine.controllerState.value.snapshot
            val closure = engine.closureState.value
            val telemetry = engine.bleTelemetry.value
            val hasLive = engine.hasLiveBleTelemetry.value

            val batteryPct = (snap.batteryLevel ?: telemetry?.battery)?.takeIf { it in 0..100 }
                ?: existing.batteryPct
            val locked = snap.isLocked ?: if (hasLive) closure.locked else existing.locked
            val climateOn = snap.isClimateOn ?: existing.climateOn
            val charging = snap.isCharging ?: if (hasLive) {
                telemetry?.charging?.state.equals("Charging", ignoreCase = true) ||
                    (telemetry?.charging?.powerKw ?: 0.0) > 0.0
            } else {
                existing.charging
            }
            val chargePortOpen = snap.isChargePortOpen ?: if (hasLive) {
                closure.chargePortOpen || telemetry?.chargePortOpen == true
            } else {
                existing.chargePortOpen
            }
            val frunkOpen = snap.isFrunkOpen ?: if (hasLive) {
                closure.frunkOpen || telemetry?.frunkOpen == true
            } else {
                existing.frunkOpen
            }
            val sentryOn = snap.isSentryOn ?: if (hasLive) {
                telemetry?.sentry == true
            } else {
                existing.sentryOn
            }
            val connected = engine.connectionState.value == BleConnectionState.CONNECTED &&
                engine.sessionReady.value
            val updatedMs = engine.lastUpdatedEpochMs.value?.takeIf { it > 0L }
                ?: existing.lastUpdatedMs
            val nowMs = System.currentTimeMillis()
            val prevUntil = prefs.getLong(KEY_REMOTE_START_UNTIL, 0L)
            val remoteStartUntil = if (engine.remoteStartActive.value) {
                if (prevUntil > nowMs) prevUntil else nowMs + 120_000L
            } else {
                0L
            }

            prefs.edit()
                .putInt(KEY_BATTERY, batteryPct ?: -1)
                .putBoolean(KEY_LOCKED, locked)
                .putBoolean(KEY_CLIMATE_ON, climateOn)
                .putBoolean(KEY_CHARGING, charging)
                .putBoolean(KEY_PORT_OPEN, chargePortOpen)
                .putBoolean(KEY_FRUNK_OPEN, frunkOpen)
                .putBoolean(KEY_SENTRY_ON, sentryOn)
                .putLong(KEY_REMOTE_START_UNTIL, remoteStartUntil)
                .putBoolean(KEY_BLE_CONNECTED, connected)
                .putLong(KEY_LAST_UPDATED, updatedMs)
                .apply()
        }

        private fun loadSnapshot(context: Context): WidgetSnapshot {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val rawBatt = prefs.getInt(KEY_BATTERY, -1)
            val remoteStartUntil = prefs.getLong(KEY_REMOTE_START_UNTIL, 0L)
            return WidgetSnapshot(
                batteryPct = rawBatt.takeIf { it in 0..100 },
                locked = prefs.getBoolean(KEY_LOCKED, true),
                climateOn = prefs.getBoolean(KEY_CLIMATE_ON, false),
                charging = prefs.getBoolean(KEY_CHARGING, false),
                chargePortOpen = prefs.getBoolean(KEY_PORT_OPEN, false),
                frunkOpen = prefs.getBoolean(KEY_FRUNK_OPEN, false),
                sentryOn = prefs.getBoolean(KEY_SENTRY_ON, false),
                remoteStartActive = remoteStartUntil > System.currentTimeMillis(),
                bleConnected = prefs.getBoolean(KEY_BLE_CONNECTED, false),
                lastUpdatedMs = prefs.getLong(KEY_LAST_UPDATED, 0L)
            )
        }

        private fun renderAllWidgets(context: Context, transientStatus: String? = null) {
            val ids = getWidgetIds(context)
            if (ids.isEmpty()) return
            renderWidgets(context, AppWidgetManager.getInstance(context), ids, transientStatus)
        }

        private fun renderWidgets(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray,
            transientStatus: String? = null
        ) {
            val localizedCtx = LocaleHelper.wrapContext(context)
            val container = (context.applicationContext as? TeslaMediaApplication)?.container
            val prefsRepo = container?.prefsRepository ?: SecurePrefsRepository(context.applicationContext)
            val cfg: BridgeConfig = prefsRepo.loadBridgeConfig()
            val snap = loadSnapshot(context)
            val isBleEnabled = container?.bleEngine?.bleEnabled?.value ?: cfg.bleEnabled

            val modelPreset = VehicleModelPreset.resolve(cfg.vehicleModelId, cfg.vin)
            val activeGarageEntry = cfg.vehicles.firstOrNull {
                it.vin.equals(cfg.vin, ignoreCase = true)
            }
            val displayName = activeGarageEntry?.nickname?.trim()?.takeIf { it.isNotEmpty() }
                ?: modelPreset.displayName

            val views = RemoteViews(context.packageName, R.layout.widget_s3xy_drive)

            // Header: Vehicle Name
            views.setTextViewText(R.id.widget_vehicle_name, displayName)

            // Battery %
            val batteryText = snap.batteryPct?.let { "$it %" } ?: "— %"
            views.setTextViewText(R.id.widget_battery_text, batteryText)
            val batteryColor = when {
                snap.batteryPct == null -> Color.parseColor("#8E95A3")
                snap.batteryPct < 20 -> Color.parseColor("#EF4444")
                snap.batteryPct < 30 -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#22C55E")
            }
            views.setTextColor(R.id.widget_battery_text, batteryColor)

            // Sentry glowing red dot
            views.setViewVisibility(
                R.id.widget_sentry_icon,
                if (snap.sentryOn) View.VISIBLE else View.GONE
            )

            // BLE / Status row
            views.setImageViewResource(
                R.id.widget_ble_dot,
                if (snap.bleConnected && isBleEnabled) R.drawable.widget_ble_dot_green else R.drawable.widget_ble_dot_gray
            )
            val statusLabel = when {
                !transientStatus.isNullOrBlank() -> transientStatus
                cfg.effectiveBleKey.isBlank() -> localizedCtx.getString(R.string.widget_not_configured)
                !isBleEnabled -> localizedCtx.getString(R.string.widget_ble_off)
                snap.remoteStartActive -> localizedCtx.getString(R.string.widget_remote_start_ready)
                snap.locked -> localizedCtx.getString(R.string.lock_state_locked)
                else -> localizedCtx.getString(R.string.lock_state_unlocked)
            }
            views.setTextViewText(R.id.widget_status_text, statusLabel)
            views.setTextColor(
                R.id.widget_status_text,
                when {
                    snap.remoteStartActive -> Color.parseColor("#22C55E")
                    !snap.locked && transientStatus.isNullOrBlank() && cfg.effectiveBleKey.isNotBlank() -> Color.parseColor("#F87171")
                    else -> Color.parseColor("#8E95A3")
                }
            )

            // Painted Tesla Vehicle Render (scaled for RemoteViews Binder safety)
            val vehicleBitmap = runCatching {
                VehiclePaintProcessor.getOrRenderWidgetBitmap(
                    context = context,
                    drawableRes = modelPreset.heroDrawableRes,
                    paintHex = cfg.vehiclePaintHex,
                    modelPreset = modelPreset,
                    maxWidthPx = 320
                )
            }.getOrNull()
            if (vehicleBitmap != null) {
                views.setImageViewBitmap(R.id.widget_vehicle_image, vehicleBitmap)
            } else {
                views.setImageViewResource(R.id.widget_vehicle_image, modelPreset.heroDrawableRes)
            }

            // Relative Sync Timestamp
            views.setTextViewText(
                R.id.widget_updated_text,
                formatRelativeUpdated(localizedCtx, snap.lastUpdatedMs)
            )

            // 1. Lock / Unlock segment
            val lockIcon = if (snap.locked) R.drawable.ic_widget_lock else R.drawable.ic_widget_unlock
            views.setImageViewResource(R.id.widget_icon_lock, lockIcon)
            views.setInt(
                R.id.widget_btn_lock,
                "setBackgroundResource",
                if (!snap.locked) R.drawable.widget_btn_active_bg else 0
            )

            // 2. Climate segment
            views.setImageViewResource(
                R.id.widget_icon_climate,
                if (snap.climateOn) R.drawable.ic_widget_climate_active else R.drawable.ic_widget_climate
            )
            views.setInt(
                R.id.widget_btn_climate,
                "setBackgroundResource",
                if (snap.climateOn) R.drawable.widget_btn_active_bg else 0
            )

            // 3. Charge Port / Charging segment
            val chargeHighlight = snap.charging || snap.chargePortOpen
            views.setImageViewResource(
                R.id.widget_icon_charge,
                if (snap.charging) R.drawable.ic_widget_charge_active else R.drawable.ic_widget_charge
            )
            views.setInt(
                R.id.widget_btn_charge,
                "setBackgroundResource",
                if (chargeHighlight) R.drawable.widget_btn_active_bg else 0
            )

            // 4. Frunk segment
            views.setImageViewResource(
                R.id.widget_icon_frunk,
                if (snap.frunkOpen) R.drawable.ic_widget_frunk_active else R.drawable.ic_widget_frunk
            )
            views.setInt(
                R.id.widget_btn_frunk,
                "setBackgroundResource",
                if (snap.frunkOpen) R.drawable.widget_btn_active_bg else 0
            )

            // 5. Remote Start (დაქოქვა) segment
            views.setImageViewResource(
                R.id.widget_icon_remote_start,
                if (snap.remoteStartActive) R.drawable.ic_widget_remote_start_active else R.drawable.ic_widget_remote_start
            )
            views.setInt(
                R.id.widget_btn_remote_start,
                "setBackgroundResource",
                if (snap.remoteStartActive) R.drawable.widget_btn_active_bg else 0
            )

            // Click PendingIntents: Open app on header/car image
            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                100,
                openAppIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_open_app_area, openAppPending)
            views.setOnClickPendingIntent(R.id.widget_vehicle_image, openAppPending)

            // Direct BLE Action PendingIntents
            views.setOnClickPendingIntent(R.id.widget_btn_lock, actionPendingIntent(context, ACTION_TOGGLE_LOCK, 101))
            views.setOnClickPendingIntent(R.id.widget_btn_climate, actionPendingIntent(context, ACTION_TOGGLE_CLIMATE, 102))
            views.setOnClickPendingIntent(R.id.widget_btn_charge, actionPendingIntent(context, ACTION_TOGGLE_CHARGE, 103))
            views.setOnClickPendingIntent(R.id.widget_btn_frunk, actionPendingIntent(context, ACTION_OPEN_FRUNK, 104))
            views.setOnClickPendingIntent(R.id.widget_btn_remote_start, actionPendingIntent(context, ACTION_REMOTE_START, 105))
            views.setOnClickPendingIntent(R.id.widget_refresh_row, actionPendingIntent(context, ACTION_REFRESH, 106))

            for (appWidgetId in appWidgetIds) {
                runCatching { manager.updateAppWidget(appWidgetId, views) }
            }
        }

        private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, WidgetActionReceiver::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        private fun formatRelativeUpdated(localizedCtx: Context, lastUpdatedMs: Long): String {
            if (lastUpdatedMs <= 0L) {
                return localizedCtx.getString(R.string.widget_never_updated)
            }
            val elapsedSec = ((System.currentTimeMillis() - lastUpdatedMs) / 1000L).coerceAtLeast(0L)
            return when {
                elapsedSec < 10L -> localizedCtx.getString(R.string.widget_just_now)
                elapsedSec < 60L -> localizedCtx.getString(R.string.widget_ago_s, elapsedSec.toInt())
                elapsedSec < 3600L -> {
                    val m = (elapsedSec / 60L).toInt()
                    val s = (elapsedSec % 60L).toInt()
                    localizedCtx.getString(R.string.widget_ago_ms, m, s)
                }
                else -> {
                    val h = (elapsedSec / 3600L).toInt()
                    val m = ((elapsedSec % 3600L) / 60L).toInt()
                    val s = (elapsedSec % 60L).toInt()
                    localizedCtx.getString(R.string.widget_ago_hms, h, m, s)
                }
            }
        }

        private fun showToast(context: Context, message: String) {
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
