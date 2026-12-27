package io.github.teslablecontrol.ble

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** What Android needs before the app can find, talk to the car, scan QR, and run background sync. */
object BlePermissions {
    /**
     * Runtime permissions for BLE scanning & connecting.
     * API 31+ uses BLUETOOTH_SCAN (neverForLocation) + BLUETOOTH_CONNECT without forcing Location.
     * API 30 and below require ACCESS_FINE_LOCATION for BLE scan callbacks.
     */
    val required: List<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    /** Connecting to a remembered car needs no location access. */
    val connectOnly: List<String>
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            emptyList()
        }

    val notifications: String?
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.POST_NOTIFICATIONS
        } else {
            null
        }

    fun isLocationRequiredForBle(): Boolean = Build.VERSION.SDK_INT <= Build.VERSION_CODES.R

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun missing(context: Context, permissions: List<String> = required): List<String> =
        permissions.filterNot { granted(context, it) }

    fun canScan(context: Context): Boolean = missing(context).isEmpty()

    fun canConnect(context: Context): Boolean = missing(context, connectOnly).isEmpty()

    fun hasCamera(context: Context): Boolean = granted(context, Manifest.permission.CAMERA)

    fun hasNotifications(context: Context): Boolean {
        val perm = notifications ?: return true
        return granted(context, perm)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun missingOnboardingStepsCount(context: Context): Int {
        var count = 0
        if (!canScan(context)) count++
        if (!hasCamera(context)) count++
        if (!hasNotifications(context)) count++
        if (!isIgnoringBatteryOptimizations(context)) count++
        return count
    }

    /**
     * Asks Android to turn Bluetooth on. On Android 12+ the prompt needs the connect permission;
     * without it the Bluetooth settings screen opens instead.
     */
    fun requestEnableBluetooth(context: Context) {
        val allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        fun prepare(intent: Intent): Intent = intent.apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val intent = prepare(Intent(if (allowed) BluetoothAdapter.ACTION_REQUEST_ENABLE else Settings.ACTION_BLUETOOTH_SETTINGS))
        try {
            context.startActivity(intent)
        } catch (_: SecurityException) {
            runCatching { context.startActivity(prepare(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) }
        } catch (_: ActivityNotFoundException) {
            // No Bluetooth UI on this device
        }
    }

    fun isBluetoothOn(context: Context): Boolean =
        context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true

    fun isLocationOn(context: Context): Boolean {
        if (!isLocationRequiredForBle()) return true
        return context.getSystemService(LocationManager::class.java)?.let {
            LocationManagerCompat.isLocationEnabled(it)
        } == true
    }
}
