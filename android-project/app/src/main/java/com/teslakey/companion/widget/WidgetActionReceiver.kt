package com.teslakey.companion.widget

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Non-exported BroadcastReceiver (`android:exported="false"`) that handles sensitive widget
 * quick-action PendingIntents (Lock/Unlock, Climate, Charge, Frunk, Remote Start, Refresh).
 * Keeping action execution out of the exported AppWidgetProvider prevents third-party apps
 * from triggering vehicle unlock, frunk open, or remote start via spoofed broadcasts.
 */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (!S3xyDriveWidgetProvider.isSupportedAction(action)) return
        val pendingResult = goAsync()
        S3xyDriveWidgetProvider.handleWidgetAction(context.applicationContext, action, pendingResult)
    }
}
