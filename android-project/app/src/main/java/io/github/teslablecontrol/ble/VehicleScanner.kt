package io.github.teslablecontrol.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import io.github.teslablecontrol.core.LinkException
import io.github.teslablecontrol.core.LinkFailure
import io.github.teslablecontrol.data.DiagnosticsLog
import io.github.teslablecontrol.protocol.transport.TeslaBle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.time.Duration

/**
 * Finds Tesla vehicles by:
 * 1. Already-connected GATT devices / bonded LE devices (crucial when the official Tesla app
 *    already holds an active BLE Phone Key connection on this phone).
 * 2. Hardware-filtered BLE scan for Tesla Service UUIDs (0x1122 & 0x0211) + expected VIN local name.
 * 3. Wide low-latency BLE scan (legacy + BLE 5 extended advertisements) with batch callback support.
 */
@SuppressLint("MissingPermission") // Callers check BlePermissions first.
class VehicleScanner(private val context: Context, private val log: DiagnosticsLog) {

    data class Sighting(
        val device: BluetoothDevice,
        val name: String,
        val rssi: Int,
        val connectable: Boolean,
        val isTeslaMatch: Boolean = true,
        val alreadyConnected: Boolean = false
    )

    private fun bluetoothManager(): BluetoothManager =
        context.getSystemService(BluetoothManager::class.java)
            ?: throw LinkException(LinkFailure.BLUETOOTH_OFF, "Bluetooth is unavailable")

    private fun scanner() = bluetoothManager().adapter
        ?.takeIf { it.isEnabled }?.bluetoothLeScanner
        ?: throw LinkException(LinkFailure.BLUETOOTH_OFF, "Bluetooth is off")

    private fun checkReady() {
        if (!BlePermissions.canScan(context)) throw LinkException(LinkFailure.PERMISSION_MISSING, "Bluetooth permission missing")
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R && !BlePermissions.isLocationOn(context)) {
            throw LinkException(LinkFailure.LOCATION_OFF, "Location is off")
        }
    }

    /**
     * Checks devices already connected via GATT or bonded over LE.
     * When the official Tesla app is running on the same phone, the car is often already in
     * BluetoothProfile.GATT even if it is not advertising on a free connectable slot.
     */
    fun connectedOrBondedTeslas(
        expectedName: String? = null,
        rememberedAddresses: Set<String> = emptySet()
    ): List<Sighting> {
        if (!BlePermissions.canConnect(context)) return emptyList()
        val mgr = runCatching { bluetoothManager() }.getOrNull() ?: return emptyList()
        val adapter = mgr.adapter?.takeIf { it.isEnabled } ?: return emptyList()
        val rememberedUpper = rememberedAddresses.map { it.uppercase(Locale.US) }.toSet()

        val seen = LinkedHashMap<String, Sighting>()

        fun consider(device: BluetoothDevice, fromActiveGatt: Boolean) {
            val type = runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
            if (type == BluetoothDevice.DEVICE_TYPE_CLASSIC) return
            val addr = runCatching { device.address }.getOrNull() ?: return
            val devName = runCatching { device.name?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
            val matchesExpected = expectedName != null && devName != null && devName.equals(expectedName, ignoreCase = true)
            val matchesTeslaName = TeslaBle.isVehicleLocalName(devName)
            val matchesRemembered = addr.uppercase(Locale.US) in rememberedUpper

            if (matchesExpected || matchesTeslaName || matchesRemembered) {
                val label = devName ?: expectedName ?: "Tesla BLE (${addr.takeLast(5)})"
                val existing = seen[addr.uppercase(Locale.US)]
                if (existing == null || fromActiveGatt) {
                    seen[addr.uppercase(Locale.US)] = Sighting(
                        device = device,
                        name = label,
                        rssi = if (fromActiveGatt) -52 else -65,
                        connectable = true,
                        isTeslaMatch = true,
                        alreadyConnected = fromActiveGatt
                    )
                }
            }
        }

        runCatching { mgr.getConnectedDevices(BluetoothProfile.GATT) }
            .getOrDefault(emptyList())
            .forEach { consider(it, fromActiveGatt = true) }

        runCatching { mgr.getConnectedDevices(BluetoothProfile.GATT_SERVER) }
            .getOrDefault(emptyList())
            .forEach { consider(it, fromActiveGatt = true) }

        runCatching { adapter.bondedDevices }
            .getOrDefault(emptySet())
            .forEach { consider(it, fromActiveGatt = false) }

        return seen.values.toList()
    }

    /**
     * Car advertisements as they arrive. Combines instant connected/bonded lookup with both
     * hardware-filtered (0x1122 / 0x0211 / VIN name) and wide low-latency BLE scans.
     */
    fun sightings(
        name: String? = null,
        includeAllNearby: Boolean = false,
        rememberedAddresses: Set<String> = emptySet(),
        onRawPacket: ((address: String) -> Unit)? = null
    ): Flow<Sighting> = callbackFlow {
        checkReady()
        val scanner = scanner()
        val rememberedUpper = rememberedAddresses.map { it.uppercase(Locale.US) }.toSet()

        // Step 0: Immediately surface any already-connected GATT or bonded Tesla BLE vehicle
        connectedOrBondedTeslas(name, rememberedUpper).forEach { sighting ->
            log.info("Found already-connected/bonded Tesla ${sighting.name} (${sighting.device.address})")
            trySend(sighting)
        }

        fun handleResult(result: ScanResult) {
            val device = result.device
            val address = runCatching { device.address }.getOrNull() ?: return
            onRawPacket?.invoke(address)

            val record = result.scanRecord
            val recordName = record?.deviceName?.trim()?.takeIf { it.isNotEmpty() }
            val cachedName = runCatching { device.name?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
            val advertised = recordName ?: cachedName

            val serviceUuids = record?.serviceUuids?.map { it.uuid }
            val serviceDataUuids = record?.serviceData?.keys?.map { it.uuid }
            val hasTeslaUuid = TeslaBle.hasTeslaServiceUuid(serviceUuids) ||
                TeslaBle.hasTeslaServiceUuid(serviceDataUuids) ||
                containsTesla1122ServiceInRawBytes(record?.bytes)

            val matchesExpected = name != null && advertised != null && advertised.equals(name, ignoreCase = true)
            val matchesTeslaName = TeslaBle.isVehicleLocalName(advertised)
            val matchesRemembered = address.uppercase(Locale.US) in rememberedUpper
            val isTesla = matchesExpected || matchesTeslaName || hasTeslaUuid || matchesRemembered

            if (isTesla) {
                val displayName = advertised ?: "Tesla BLE (${address.takeLast(5)})"
                trySend(
                    Sighting(
                        device = device,
                        name = displayName,
                        rssi = result.rssi,
                        connectable = result.isConnectable,
                        isTeslaMatch = true,
                        alreadyConnected = false
                    )
                )
            } else if (includeAllNearby && (advertised != null || result.isConnectable)) {
                val displayName = advertised ?: "BLE ${address.takeLast(8)}"
                trySend(
                    Sighting(
                        device = device,
                        name = displayName,
                        rssi = result.rssi,
                        connectable = result.isConnectable,
                        isTeslaMatch = false,
                        alreadyConnected = false
                    )
                )
            }
        }

        fun makeCallback(label: String): ScanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleResult(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                log.warn("BLE $label scan failed (code $errorCode)")
                if (label == "wide") {
                    close(LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth scan failed (code $errorCode)"))
                }
            }
        }

        val settings = buildAggressiveSettings()
        val legacyFallbackSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .build()

        // Callback A: Hardware-filtered scan for Tesla BLE service UUIDs (0x1122 & 0x0211) + VIN local name
        val teslaFilters = buildList {
            add(ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(TeslaBle.ADVERTISED_SERVICE_UUID)).build())
            add(ScanFilter.Builder().setServiceUuid(ParcelUuid.fromString(TeslaBle.SERVICE_UUID)).build())
            if (!name.isNullOrBlank()) {
                add(ScanFilter.Builder().setDeviceName(name).build())
            }
        }
        val filteredCallback = makeCallback("filtered")
        val filteredStarted = runCatching {
            scanner.startScan(teslaFilters, settings, filteredCallback)
            true
        }.getOrElse {
            runCatching {
                scanner.startScan(teslaFilters, legacyFallbackSettings, filteredCallback)
                true
            }.getOrDefault(false)
        }

        // Callback B: Unfiltered wide scan to catch name-only / Scan Response advertisements & nearby devices
        val wideCallback = makeCallback("wide")
        val wideStarted = runCatching {
            scanner.startScan(emptyList(), settings, wideCallback)
            true
        }.getOrElse {
            runCatching {
                scanner.startScan(emptyList(), legacyFallbackSettings, wideCallback)
                true
            }.getOrDefault(false)
        }

        if (!filteredStarted && !wideStarted) {
            close(LinkException(LinkFailure.CONNECTION_FAILED, "Could not start Bluetooth LE scanner"))
        }

        awaitClose {
            if (filteredStarted) runCatching { scanner.stopScan(filteredCallback) }
            if (wideStarted) runCatching { scanner.stopScan(wideCallback) }
        }
    }

    /**
     * Looks for the car matching [vin] (which may be a 17-character VIN, a Tesla BLE local name
     * like `S<16hex>C`, or a synthetic VIN-less BLE identifier). Checks already-connected/bonded
     * GATT devices first, then runs combined hardware-filtered + wide BLE scanning.
     */
    suspend fun find(vin: String, timeout: Duration): Sighting? {
        val trimmed = vin.trim()
        val targetName: String? = when {
            TeslaBle.isVehicleLocalName(trimmed) -> trimmed
            trimmed.length == 17 && !trimmed.startsWith("BLE_", ignoreCase = true) && trimmed.all { it.isLetterOrDigit() } ->
                TeslaBle.localName(trimmed)
            else -> null
        }
        log.info(if (targetName != null) "Scanning for $targetName" else "Scanning for nearby Tesla BLE vehicle")

        if (targetName != null) {
            connectedOrBondedTeslas(targetName).firstOrNull { it.name.equals(targetName, ignoreCase = true) }?.let {
                log.info("Using already-connected/bonded car ${it.name} (${it.device.address})")
                return it
            }
            val exact = withTimeoutOrNull(timeout * 3 / 4) {
                sightings(targetName).first { it.name.equals(targetName, ignoreCase = true) }
            }
            val found = exact ?: withTimeoutOrNull(timeout / 4) {
                sightings(targetName).first { it.isTeslaMatch }
            }
            log.info(if (found != null) "Found car ${found.name} at ${found.rssi} dBm" else "Car not found in scan")
            return found
        }

        connectedOrBondedTeslas(null).firstOrNull()?.let {
            log.info("Using already-connected/bonded car ${it.name} (${it.device.address})")
            return it
        }
        val found = withTimeoutOrNull(timeout) {
            sightings(null).first { it.isTeslaMatch }
        }
        log.info(if (found != null) "Found car ${found.name} at ${found.rssi} dBm" else "Car not found in scan")
        return found
    }

    private fun buildAggressiveSettings(): ScanSettings {
        val builder = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setLegacy(false)
            builder.setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED)
        }
        return builder.build()
    }

    /**
     * Parses raw BLE AD structures to detect 16-bit Service UUID 0x1122 (bytes 0x22, 0x11 little-endian)
     * in case a chipset omits it from ScanRecord.serviceUuids.
     */
    private fun containsTesla1122ServiceInRawBytes(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < 4) return false
        var idx = 0
        while (idx < bytes.size) {
            val length = bytes[idx].toInt() and 0xFF
            if (length == 0 || idx + length >= bytes.size) break
            val adType = bytes[idx + 1].toInt() and 0xFF
            val dataStart = idx + 2
            val dataEnd = idx + 1 + length
            // 0x02 = Incomplete 16-bit UUIDs, 0x03 = Complete 16-bit UUIDs, 0x16 = Service Data 16-bit UUID
            if (adType == 0x02 || adType == 0x03) {
                var pos = dataStart
                while (pos + 1 < dataEnd) {
                    if ((bytes[pos].toInt() and 0xFF) == 0x22 && (bytes[pos + 1].toInt() and 0xFF) == 0x11) {
                        return true
                    }
                    pos += 2
                }
            } else if (adType == 0x16 && dataStart + 1 < dataEnd) {
                if ((bytes[dataStart].toInt() and 0xFF) == 0x22 && (bytes[dataStart + 1].toInt() and 0xFF) == 0x11) {
                    return true
                }
            }
            idx += length + 1
        }
        return false
    }
}
