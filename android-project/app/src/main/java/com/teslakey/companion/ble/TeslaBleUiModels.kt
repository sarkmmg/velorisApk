package com.teslakey.companion.ble

import android.bluetooth.BluetoothDevice

enum class BleConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED
}

enum class EnrollmentState {
    NOT_ENROLLED,
    REQUEST_SENT_TAP_KEYCARD,
    ENROLLED
}

data class DiscoveredTesla(
    val device: BluetoothDevice?,
    val localName: String,
    val address: String,
    val rssi: Int,
    val isExpectedVinMatch: Boolean,
    val isConnectable: Boolean = true,
    val isTeslaMatch: Boolean = true,
    val alreadyConnected: Boolean = false
)

data class VehicleClosureState(
    val locked: Boolean = true,
    val frunkOpen: Boolean = false,
    val trunkOpen: Boolean = false,
    val chargePortOpen: Boolean = false,
    val isAwake: Boolean = false
)
