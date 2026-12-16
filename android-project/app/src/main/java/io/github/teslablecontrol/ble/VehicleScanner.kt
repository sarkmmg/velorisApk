package io.github.teslablecontrol.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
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
 * Finds Tesla vehicles reliably across Android 8–15 (including Samsung Galaxy S8/S9 Broadcom/Exynos BLE chips):
 * 1. Immediately inspects system Bluetooth bonded devices (`bondedDevices`) and active GATT connections
 *    (`BluetoothProfile.GATT` & `GATT_SERVER`) so already-paired or connected vehicles appear instantly.
 * 2. Runs a single unfiltered low-latency BLE scan (`emptyList()` filters + `SCAN_MODE_LOW_LATENCY`) without
 *    hardware `ScanFilter`s or `setLegacy(false)` / `PHY_LE_ALL_SUPPORTED` (which drop Tesla legacy packets on
 *    Samsung Galaxy S9 and similar controllers).
 * 3. Reads device names from ALL three sources (`scanRecord?.deviceName`, raw AD Local Name 0x09/0x08 bytes,
 *    and `device.name`) and matches `expectedName`, `^S[0-9a-fA-F]{16}C$`, or Tesla service UUIDs (0x1122/0x0211).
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
     * Checks devices already connected via GATT (`BluetoothProfile.GATT` / `GATT_SERVER`) or bonded in
     * system Bluetooth (`adapter.bondedDevices`). Evaluates Tesla local name (`expectedName` or
     * `^S[0-9a-fA-F]{16}C$`) BEFORE filtering by `device.type`, because Samsung Galaxy S9 and older
     * Android Bluetooth stacks can cache bonded Tesla LE devices with `DEVICE_TYPE_UNKNOWN` or `CLASSIC`.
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
            val addr = runCatching { device.address }.getOrNull() ?: return
            val devName = runCatching { device.name?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
            val matchesExpected = !expectedName.isNullOrBlank() &&
                devName != null &&
                devName.equals(expectedName.trim(), ignoreCase = true)
            val matchesTeslaName = TeslaBle.matchesVehicleAdvName(devName, expectedName)
            val matchesRemembered = addr.uppercase(Locale.US) in rememberedUpper

            // Only skip DEVICE_TYPE_CLASSIC when the name does NOT explicitly match a Tesla BLE beacon
            if (!matchesExpected && !matchesTeslaName) {
                val type = runCatching { device.type }.getOrDefault(BluetoothDevice.DEVICE_TYPE_UNKNOWN)
                if (type == BluetoothDevice.DEVICE_TYPE_CLASSIC) return
            }

            if (matchesExpected || matchesTeslaName || matchesRemembered) {
                val label = devName ?: expectedName ?: "Tesla BLE (${addr.takeLast(5)})"
                val key = addr.uppercase(Locale.US)
                val existing = seen[key]
                if (existing == null || fromActiveGatt) {
                    seen[key] = Sighting(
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
     * Car advertisements as they arrive. Immediately emits any already-connected GATT or bonded Tesla
     * device, then starts a single unfiltered `SCAN_MODE_LOW_LATENCY` BLE scan (`emptyList()` filters)
     * so Samsung Galaxy S9 and all Android 8–15 chipsets receive Tesla `S...C` advertisements cleanly.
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
            val rawAdName = extractLocalNameFromRawBytes(record?.bytes)?.trim()?.takeIf { it.isNotEmpty() }
            val cachedName = runCatching { device.name?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull()
            val advertised = TeslaBle.pickBestVehicleAdvName(name, recordName, rawAdName, cachedName)

            val serviceUuids = record?.serviceUuids?.map { it.uuid }
            val serviceDataUuids = record?.serviceData?.keys?.map { it.uuid }
            val hasTeslaUuid = TeslaBle.hasTeslaServiceUuid(serviceUuids) ||
                TeslaBle.hasTeslaServiceUuid(serviceDataUuids) ||
                containsTesla1122ServiceInRawBytes(record?.bytes)

            val matchesExpected = !name.isNullOrBlank() &&
                advertised != null &&
                advertised.equals(name.trim(), ignoreCase = true)
            val matchesTeslaName = TeslaBle.matchesVehicleAdvName(advertised, name)
            val matchesRemembered = address.uppercase(Locale.US) in rememberedUpper
            val isTesla = matchesExpected || matchesTeslaName || hasTeslaUuid || matchesRemembered

            val isConnectable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                result.isConnectable
            } else {
                true
            }

            if (isTesla) {
                val displayName = advertised ?: "Tesla BLE (${address.takeLast(5)})"
                trySend(
                    Sighting(
                        device = device,
                        name = displayName,
                        rssi = result.rssi,
                        connectable = isConnectable,
                        isTeslaMatch = true,
                        alreadyConnected = false
                    )
                )
            } else if (includeAllNearby && (advertised != null || isConnectable)) {
                val displayName = advertised ?: "BLE ${address.takeLast(8)}"
                trySend(
                    Sighting(
                        device = device,
                        name = displayName,
                        rssi = result.rssi,
                        connectable = isConnectable,
                        isTeslaMatch = false,
                        alreadyConnected = false
                    )
                )
            }
        }

        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                handleResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { handleResult(it) }
            }

            override fun onScanFailed(errorCode: Int) {
                log.warn("Unfiltered BLE scan failed (code $errorCode)")
                close(LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth scan failed (code $errorCode)"))
            }
        }

        val primarySettings = buildCompatibleLowLatencySettings()
        val minimalSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        // Single unfiltered scan with emptyList(): avoids Samsung Galaxy S9 hardware ScanFilter drops
        val started = runCatching {
            scanner.startScan(emptyList(), primarySettings, scanCallback)
            true
        }.getOrElse {
            runCatching {
                scanner.startScan(emptyList(), minimalSettings, scanCallback)
                true
            }.getOrDefault(false)
        }

        if (!started) {
            close(LinkException(LinkFailure.CONNECTION_FAILED, "Could not start Bluetooth LE scanner"))
        }

        awaitClose {
            if (started) runCatching { scanner.stopScan(scanCallback) }
        }
    }

    /**
     * Looks for the car matching [vin] (which may be a 17-character VIN, a Tesla BLE local name
     * like `S<16hex>C`, or a synthetic VIN-less BLE identifier). Checks already-connected/bonded
     * GATT devices first, then runs an unfiltered low-latency BLE scan.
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

    /**
     * Legacy-compatible low-latency settings. Intentionally does NOT call `setLegacy(false)` or
     * `setPhy(PHY_LE_ALL_SUPPORTED)`, which cause Samsung Galaxy S9 (Android 9/10 Broadcom/Exynos)
     * controllers to drop Tesla's legacy 1M ADV_IND / SCAN_RSP advertisements.
     */
    private fun buildCompatibleLowLatencySettings(): ScanSettings {
        return ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
            .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            .setReportDelay(0L)
            .build()
    }

    companion object {
        /**
         * Parses raw BLE AD structures for Complete Local Name (0x09) or Shortened Local Name (0x08).
         * Acts as a fallback when Android's `ScanRecord.deviceName` parser returns null on Scan Responses.
         */
        fun extractLocalNameFromRawBytes(bytes: ByteArray?): String? {
            if (bytes == null || bytes.size < 3) return null
            var idx = 0
            var shortenedFallback: String? = null
            while (idx < bytes.size) {
                val length = bytes[idx].toInt() and 0xFF
                if (length == 0 || idx + length >= bytes.size) break
                val adType = bytes[idx + 1].toInt() and 0xFF
                val dataStart = idx + 2
                val dataEnd = idx + 1 + length
                if ((adType == 0x09 || adType == 0x08) && dataEnd > dataStart) {
                    val parsed = runCatching {
                        String(bytes, dataStart, dataEnd - dataStart, Charsets.UTF_8)
                            .trim('\u0000', ' ', '\t', '\r', '\n')
                    }.getOrNull()?.takeIf { it.isNotEmpty() }
                    if (parsed != null) {
                        if (adType == 0x09) return parsed
                        if (shortenedFallback == null) shortenedFallback = parsed
                    }
                }
                idx += length + 1
            }
            return shortenedFallback
        }

        /**
         * Parses raw BLE AD structures to detect 16-bit Service UUID 0x1122 (bytes 0x22, 0x11 little-endian)
         * in case a chipset omits it from ScanRecord.serviceUuids.
         */
        fun containsTesla1122ServiceInRawBytes(bytes: ByteArray?): Boolean {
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
}
