package com.teslakey.companion.climate

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.teslakey.companion.R
import com.teslakey.companion.server.TeslaTokenVaultClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Background BroadcastReceiver for Smart Climate schedules.
 * Wakes the car if needed and applies target temperature, seat heaters, steering wheel heater, and defrost
 * over Tesla Fleet API (works from anywhere even while the app is closed).
 */
class ClimateScheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ClimateScheduleStore.init(context.applicationContext)
            return
        }
        if (action != ACTION_RUN_CLIMATE_SCHEDULE) return
        val ruleId = intent.getStringExtra(EXTRA_RULE_ID).orEmpty()
        if (ruleId.isBlank()) return

        val pending = goAsync()
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val rule = ClimateScheduleStore.getById(appCtx, ruleId) ?: return@launch
                // Schedule next occurrence right away
                ClimateScheduleStore.rescheduleAll(appCtx)
                if (!rule.enabled) return@launch

                val client = TeslaTokenVaultClient(appCtx)
                // Wake car first (harmless if already awake), then turn on climate & apply settings
                client.sendFleetCommand("wake")
                delay(2500L)

                val onRes = client.sendFleetCommand("climate-on")
                if (onRes.isFailure) {
                    delay(4000L)
                    client.sendFleetCommand("climate-on")
                }
                client.sendFleetCommand("climate-set-temp", mapOf("TEMP" to rule.targetTempC.toString()))

                val seats = listOf(
                    "front-left" to rule.seatFl,
                    "front-right" to rule.seatFr,
                    "2nd-row-left" to rule.seatRl,
                    "2nd-row-center" to rule.seatRc,
                    "2nd-row-right" to rule.seatRr
                )
                seats.forEach { (key, lvl) ->
                    if (lvl > 0) {
                        client.sendFleetCommand("seat-heater", mapOf("SEAT" to key, "LEVEL" to lvl.toString()))
                    }
                }
                if (rule.steeringWheel) {
                    client.sendFleetCommand("steering-wheel-heater", mapOf("ON" to "true"))
                }
                if (rule.defrost) {
                    client.sendFleetCommand("climate-defrost", mapOf("ON" to "true"))
                }

                val summary = buildString {
                    append("${rule.targetTempC.toInt()}°C")
                    val heated = seats.count { it.second > 0 }
                    if (heated > 0) append(" · $heated სავარძელი🔥")
                    if (rule.steeringWheel) append(" · საჭე🔥")
                    if (rule.defrost) append(" · Defrost")
                }
                postNotification(
                    appCtx,
                    "❄️ ჭკვიანი კლიმატი: ${rule.label}",
                    "ჩაირთო დაგეგმილი კლიმატი ($summary)"
                )
            } finally {
                pending.finish()
            }
        }
    }

    private fun postNotification(context: Context, title: String, text: String) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "ჭკვიანი კლიმატის დაგეგმვა",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            mgr.createNotificationChannel(ch)
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        runCatching { mgr.notify(NOTIF_ID, notif) }
    }

    companion object {
        const val ACTION_RUN_CLIMATE_SCHEDULE = "com.teslakey.companion.ACTION_RUN_CLIMATE_SCHEDULE"
        const val EXTRA_RULE_ID = "rule_id"
        private const val CHANNEL_ID = "s3xy_smart_climate"
        private const val NOTIF_ID = 4401
    }
}
