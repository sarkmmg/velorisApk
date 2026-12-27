package com.teslakey.companion.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.teslakey.companion.BuildConfig
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R
import com.teslakey.companion.data.LocaleHelper
import java.io.File

/**
 * Automatically relaunches [MainActivity] right after Android finishes replacing this APK
 * (`ACTION_MY_PACKAGE_REPLACED`).
 *
 * Android 12–15 compatibility:
 * - Registered in `AndroidManifest.xml` with `android:exported="false"` (system-protected
 *   broadcasts from `system_server` are still delivered while third-party apps cannot spoof it).
 * - Cleans up stale downloaded APKs in `cacheDir/updates`.
 * - Attempts direct relaunch via `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP`.
 * - On Android 14/15 (API 34+), where Background Activity Launch (BAL) restrictions may silently
 *   block `startActivity()` from a `BroadcastReceiver`, also posts a high-priority tap-to-open
 *   notification. [MainActivity.onResume] immediately cancels that notification if direct launch
 *   succeeded so no stale notification remains.
 */
class AppUpdateReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        cleanupCachedUpdates(context)

        val localizedContext = runCatching { LocaleHelper.wrapContext(context) }.getOrDefault(context)
        val launchIntent = buildRelaunchIntent(context)

        val directLaunchSucceeded = runCatching {
            context.startActivity(launchIntent)
        }.onFailure { err ->
            Log.w(TAG, "Direct relaunch after APK update blocked or failed: ${err.message}")
        }.isSuccess

        if (shouldPostFallbackNotification(Build.VERSION.SDK_INT, directLaunchSucceeded)) {
            postUpdateCompleteNotification(localizedContext, launchIntent)
        }
    }

    private fun cleanupCachedUpdates(context: Context) {
        runCatching {
            val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME)
            if (updatesDir.exists()) {
                updatesDir.deleteRecursively()
            }
        }
    }

    private fun postUpdateCompleteNotification(context: Context, launchIntent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        runCatching {
            val notificationManager = context.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && notificationManager != null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.update_complete_channel_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    setShowBadge(true)
                    enableVibration(true)
                }
                notificationManager.createNotificationChannel(channel)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val cleanVersion = BuildConfig.VERSION_NAME.removePrefix("v").removePrefix("V")
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.update_complete_notification_title, cleanVersion))
                .setContentText(context.getString(R.string.update_complete_notification_body))
                .setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(context.getString(R.string.update_complete_notification_body))
                )
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        }.onFailure { err ->
            Log.w(TAG, "Unable to post update-complete notification: ${err.message}")
        }
    }

    companion object {
        private const val TAG = "AppUpdateReplacedRcvr"
        private const val UPDATES_DIR_NAME = "updates"
        const val CHANNEL_ID = "s3xy_app_update_complete"
        const val NOTIFICATION_ID = 4208
        const val EXTRA_RELAUNCHED_AFTER_UPDATE = "extra_relaunched_after_update"

        internal fun buildRelaunchIntent(context: Context): Intent {
            return Intent(context, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
                putExtra(EXTRA_RELAUNCHED_AFTER_UPDATE, true)
            }
        }

        internal fun shouldPostFallbackNotification(
            sdkInt: Int,
            directLaunchSucceeded: Boolean
        ): Boolean {
            return !directLaunchSucceeded || sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        }

        fun cancelUpdateCompleteNotification(context: Context) {
            runCatching {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            }
        }
    }
}
