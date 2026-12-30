package com.teslakey.companion.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.teslablecontrol.ble.BlePermissions
import io.github.teslablecontrol.protocol.transport.TeslaBle

/**
 * Detects whether the official Tesla mobile app (`com.teslamotors.tesla`) is installed on this
 * phone or currently holds an active OS-level BLE GATT connection to the vehicle.
 *
 * Tesla's VCSEC only allows 3 simultaneous BLE links and relies on stable RSSI/session state for
 * Phone Key authentication. When Passive Phone Key is OFF in S3XY Drive, yielding background and
 * automatic BLE links to the official Tesla app prevents GATT slot starvation, broken Walk-Away
 * Lock, and false car alarm triggers.
 */
object OfficialTeslaCoexistence {
    const val OFFICIAL_TESLA_PACKAGE = "com.teslamotors.tesla"

    fun isOfficialTeslaAppInstalled(context: Context): Boolean {
        return runCatching {
            val pm = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(OFFICIAL_TESLA_PACKAGE, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(OFFICIAL_TESLA_PACKAGE, 0)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Returns true when Android's Bluetooth stack reports an active GATT connection to the
     * vehicle (matching [targetAddress] or Tesla `S...C` local name) while S3XY Drive itself is
     * NOT connected — indicating another app (typically the official Tesla app) owns the link.
     */
    @SuppressLint("MissingPermission")
    fun isVehicleConnectedByAnotherApp(
        context: Context,
        targetAddress: String?,
        expectedLocalName: String?,
        ourGattConnected: Boolean
    ): Boolean {
        if (ourGattConnected) return false
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return false
        return runCatching {
            val btManager = context.getSystemService(BluetoothManager::class.java) ?: return false
            val connected = btManager.getConnectedDevices(BluetoothProfile.GATT).orEmpty()
            connected.any { dev ->
                val addrMatch = !targetAddress.isNullOrBlank() &&
                    dev.address.equals(targetAddress, ignoreCase = true)
                val name = dev.name?.trim().orEmpty()
                val expectedMatch = !expectedLocalName.isNullOrBlank() &&
                    name.equals(expectedLocalName, ignoreCase = true)
                val teslaAdvMatch = name.isNotBlank() && TeslaBle.isVehicleLocalName(name)
                addrMatch || expectedMatch || teslaAdvMatch
            }
        }.getOrDefault(false)
    }

    /**
     * Pure coexistence policy:
     * - Door-lock / proximity automation (`Passive Phone Key`) stays strictly disabled unless the
     *   user explicitly enables it.
     * - Read-only telemetry sync (`backgroundTelemetrySyncEnabled == true`) IS allowed alongside
     *   the official Tesla app because `GattClient` uses `CONNECTION_PRIORITY_BALANCED` and skips
     *   OS-wide `refreshGattCache()` whenever `com.teslamotors.tesla` is installed.
     * - If BOTH Passive Phone Key and Background Telemetry Sync are OFF, yield automatic BLE to
     *   the official Tesla app completely.
     */
    fun shouldYieldAutoBleToOfficialApp(
        passivePhoneKeyEnabled: Boolean,
        officialTeslaInstalled: Boolean,
        anotherAppHoldsVehicleGatt: Boolean,
        backgroundTelemetrySyncEnabled: Boolean = false
    ): Boolean {
        if (passivePhoneKeyEnabled || backgroundTelemetrySyncEnabled) return false
        return officialTeslaInstalled || anotherAppHoldsVehicleGatt
    }
}
