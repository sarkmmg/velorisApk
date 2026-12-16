package io.github.teslablecontrol.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import io.github.teslablecontrol.core.LinkException
import io.github.teslablecontrol.core.LinkFailure
import io.github.teslablecontrol.data.DiagnosticsLog
import io.github.teslablecontrol.protocol.transport.TeslaBle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration

/**
 * Finds Tesla vehicles reliably across Android 8–15 (including Samsung Galaxy S8/S9 Broadcom/Exynos BLE chips):
 * 1. Immediately inspects system Bluetooth bonded devices (`bondedDevices`) and active GATT connections
 *    (`BluetoothProfile.GATT` & `GATT_SERVER`) so already-paired or connected vehicles appear instantly.
 * 2. Runs an unfiltered low-latency BLE scan (`emptyList()` filters + `SCAN_MODE_LOW_LATENCY` +
 *    `setLegacy(true)` on API >= 26) so Samsung Galaxy S9 reliably requests `SCAN_RSP` packets.
 * 3. Identifies Tesla in `onScanResult` using 4 simultaneous methods:
 *    (a) Universal 128-bit Tesla BLE Service UUID `00000211-b2d1-43f0-9b88-960cebf8b91e` (and `0x1122`),
 *        both in `scanRecord?.serviceUuids` and in raw AD bytes;
 *    (b) Sanitized `scanRecord?.deviceName` / `device?.name` (`replace("\u0000", "").trim()`) matching
 *        `expectedBleName` or `^S[0-9a-fA-F]{16}C$`;
 *    (c) Raw `scanRecord?.bytes` converted to ASCII and AD `0x08`/`0x09` parsing across `ADV_IND` + `SCAN_RSP`;
 *    (d) Parallel 4-second `BluetoothAdapter.startDiscovery()` listening to `BluetoothDevice.ACTION_FOUND`,
 *        cancelling discovery as soon as Tesla is found and handing the `BluetoothDevice` to BLE GATT.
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

    data class ScanMatchEvaluation(
        val isTesla: Boolean,
        val bestName: String?,
        val matchedByUuid: Boolean,
        val matchedByName: Boolean,
        val matchedByRawBytes: Boolean,
        val matchedByRememberedAddress: Boolean
    )

    private fun bluetoothManager(): BluetoothManager =
        context.getSystemService(BluetoothManager::class.java)
            ?: throw LinkException(LinkFailure.BLUETOOTH_OFF, "Bluetooth is unavailable")

    private fun adapter(): BluetoothAdapter =
        bluetoothManager().adapter?.takeIf { it.isEnabled }
            ?: throw LinkException(LinkFailure.BLUETOOTH_OFF, "Bluetooth is off")

    private fun scanner() = adapter().bluetoothLeScanner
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
        val btAdapter = mgr.adapter?.takeIf { it.isEnabled } ?: return emptyList()
        val rememberedUpper = rememberedAddresses.map { it.uppercase(Locale.US) }.toSet()

        val seen = LinkedHashMap<String, Sighting>()

        fun consider(device: BluetoothDevice, fromActiveGatt: Boolean) {
            val addr = runCatching { device.address }.getOrNull() ?: return
            val devName = runCatching { TeslaBle.sanitizeAdvName(device.name).takeIf { it.isNotEmpty() } }.getOrNull()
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

        runCatching { btAdapter.bondedDevices }
            .getOrDefault(emptySet())
            .forEach { consider(it, fromActiveGatt = false) }

        return seen.values.toList()
    }

    /**
     * Car advertisements as they arrive. Immediately emits any already-connected GATT or bonded Tesla
     * device, starts an unfiltered `SCAN_MODE_LOW_LATENCY` + `setLegacy(true)` BLE scan (`emptyList()`
     * filters), and runs a parallel 4-second `BluetoothAdapter.startDiscovery()` (`ACTION_FOUND`) probe
     * so Samsung Galaxy S9 (Android 9/10) reliably finds `S...C` even when `device.name` is null in BLE.
     */
    fun sightings(
        name: String? = null,
        includeAllNearby: Boolean = false,
        rememberedAddresses: Set<String> = emptySet(),
        enableClassicDiscoveryFallback: Boolean = true,
        onRawPacket: ((address: String) -> Unit)? = null,
        onNearbyDevice: ((Sighting) -> Unit)? = null
    ): Flow<Sighting> = callbackFlow {
        checkReady()
        val btAdapter = adapter()
        val scanner = scanner()
        val rememberedUpper = rememberedAddresses.map { it.uppercase(Locale.US) }.toSet()

        // Step 0: Immediately surface any already-connected GATT or bonded Tesla BLE vehicle
        val bondedMatches = connectedOrBondedTeslas(name, rememberedUpper)
        val bondedMatchAddrs = bondedMatches.map { it.device.address.uppercase(Locale.US) }.toSet()
        bondedMatches.forEach { sighting ->
            log.info("Found already-connected/bonded Tesla ${sighting.name} (${sighting.device.address})")
            trySend(sighting)
        }
        // Also surface other bonded Bluetooth devices in the clickable manual fallback list
        runCatching { btAdapter.bondedDevices }
            .getOrDefault(emptySet())
            .forEach { bondedDev ->
                val addr = runCatching { bondedDev.address }.getOrNull() ?: return@forEach
                if (addr.uppercase(Locale.US) in bondedMatchAddrs) return@forEach
                val cleanName = runCatching { TeslaBle.sanitizeAdvName(bondedDev.name) }.getOrDefault("")
                onNearbyDevice?.invoke(
                    Sighting(
                        device = bondedDev,
                        name = cleanName.ifEmpty { addr },
                        rssi = DEFAULT_DISCOVERY_RSSI.toInt(),
                        connectable = true,
                        isTeslaMatch = false,
                        alreadyConnected = false
                    )
                )
            }

        fun cancelClassicDiscoverySafely() {
            runCatching {
                if (btAdapter.isDiscovering) {
                    btAdapter.cancelDiscovery()
                }
            }
        }

        fun handleResult(result: ScanResult) {
            val device = result.device
            val address = runCatching { device.address }.getOrNull() ?: return
            onRawPacket?.invoke(address)

            val record = result.scanRecord
            val cachedName = runCatching { device.name }.getOrNull()
            val evaluation = evaluateScanMatch(
                expectedBleName = name,
                address = address,
                scanRecordName = record?.deviceName,
                deviceName = cachedName,
                serviceUuids = record?.serviceUuids?.map { it.uuid },
                serviceDataUuids = record?.serviceData?.keys?.map { it.uuid },
                rawBytes = record?.bytes,
                rememberedAddressesUpper = rememberedUpper
            )

            val isConnectable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                result.isConnectable
            } else {
                true
            }

            if (evaluation.isTesla) {
                cancelClassicDiscoverySafely()
                val displayName = evaluation.bestName
                    ?: name?.takeIf { evaluation.matchedByUuid && it.isNotBlank() }
                    ?: "Tesla BLE (${address.takeLast(5)})"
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
            } else {
                val nearbySighting = Sighting(
                    device = device,
                    name = evaluation.bestName ?: address,
                    rssi = result.rssi,
                    connectable = isConnectable,
                    isTeslaMatch = false,
                    alreadyConnected = false
                )
                onNearbyDevice?.invoke(nearbySighting)
                if (includeAllNearby && (evaluation.bestName != null || isConnectable)) {
                    trySend(
                        nearbySighting.copy(
                            name = evaluation.bestName ?: "BLE ${address.takeLast(8)}"
                        )
                    )
                }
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

        // Method 4: Parallel 4-second BluetoothAdapter.startDiscovery() (ACTION_FOUND) fallback
        var discoveryReceiverRegistered = false
        val discoveryReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != BluetoothDevice.ACTION_FOUND) return
                val device: BluetoothDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                } ?: return

                val address = runCatching { device.address }.getOrNull() ?: return
                onRawPacket?.invoke(address)

                val extraName = TeslaBle.sanitizeAdvName(intent.getStringExtra(BluetoothDevice.EXTRA_NAME))
                val cachedName = runCatching { TeslaBle.sanitizeAdvName(device.name) }.getOrDefault("")
                val bestName = TeslaBle.pickBestVehicleAdvName(name, extraName, cachedName)
                val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, DEFAULT_DISCOVERY_RSSI).toInt()

                val isTesla = matchesDiscoveryName(bestName, name) ||
                    matchesDiscoveryName(extraName, name) ||
                    matchesDiscoveryName(cachedName, name) ||
                    address.uppercase(Locale.US) in rememberedUpper

                if (isTesla) {
                    // Immediately stop classic discovery so BLE connectGatt(..., TRANSPORT_LE) runs cleanly
                    cancelClassicDiscoverySafely()
                    val displayName = bestName ?: name ?: "Tesla BLE (${address.takeLast(5)})"
                    log.info("Found Tesla via ACTION_FOUND discovery: $displayName ($address, $rssi dBm)")
                    trySend(
                        Sighting(
                            device = device,
                            name = displayName,
                            rssi = rssi,
                            connectable = true,
                            isTeslaMatch = true,
                            alreadyConnected = false
                        )
                    )
                } else {
                    val nearbySighting = Sighting(
                        device = device,
                        name = bestName ?: address,
                        rssi = rssi,
                        connectable = true,
                        isTeslaMatch = false,
                        alreadyConnected = false
                    )
                    onNearbyDevice?.invoke(nearbySighting)
                    if (includeAllNearby && bestName != null) {
                        trySend(nearbySighting)
                    }
                }
            }
        }

        val discoveryWindowJob = if (enableClassicDiscoveryFallback) {
            runCatching {
                ContextCompat.registerReceiver(
                    context,
                    discoveryReceiver,
                    IntentFilter(BluetoothDevice.ACTION_FOUND),
                    ContextCompat.RECEIVER_EXPORTED
                )
                discoveryReceiverRegistered = true
            }
            launch {
                val startedDiscovery = runCatching {
                    if (btAdapter.isDiscovering) btAdapter.cancelDiscovery()
                    btAdapter.startDiscovery()
                }.getOrDefault(false)
                if (startedDiscovery) {
                    log.info("Started concurrent BluetoothAdapter.startDiscovery() (ACTION_FOUND) alongside BLE scan")
                    delay(CLASSIC_DISCOVERY_WINDOW_MS)
                    cancelClassicDiscoverySafely()
                }
            }
        } else {
            null
        }

        val primarySettings = buildCompatibleLowLatencySettings()
        val fallbackSettings = buildMinimalLowLatencySettings()

        // Unfiltered BLE scan with null filters: avoids Samsung Galaxy S9 Exynos/Android 10 hardware filter drops
        val started = runCatching {
            scanner.startScan(null, primarySettings, scanCallback)
            true
        }.getOrElse {
            runCatching {
                scanner.startScan(null, fallbackSettings, scanCallback)
                true
            }.getOrDefault(false)
        }

        if (!started) {
            close(LinkException(LinkFailure.CONNECTION_FAILED, "Could not start Bluetooth LE scanner"))
        }

        awaitClose {
            discoveryWindowJob?.cancel()
            cancelClassicDiscoverySafely()
            if (discoveryReceiverRegistered) {
                runCatching { context.unregisterReceiver(discoveryReceiver) }
            }
            if (started) runCatching { scanner.stopScan(scanCallback) }
        }
    }

    /**
     * Looks for the car matching [vin] (which may be a 17-character VIN, a Tesla BLE local name
     * like `S<16hex>C`, or a synthetic VIN-less BLE identifier). Checks already-connected/bonded
     * GATT devices first, then runs an unfiltered low-latency BLE scan + 4s discovery fallback.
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
     * Low-latency unfiltered settings (`SCAN_MODE_LOW_LATENCY` + `CALLBACK_TYPE_ALL_MATCHES`)
     * so Samsung Galaxy S9 (Exynos / Android 10) receives every advertisement and SCAN_RSP packet.
     */
    private fun buildCompatibleLowLatencySettings(): ScanSettings =
        ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
            .build()

    private fun buildMinimalLowLatencySettings(): ScanSettings {
        val builder = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setLegacy(true)
        }
        return builder.build()
    }

    companion object {
        private const val CLASSIC_DISCOVERY_WINDOW_MS = 12_000L
        private const val DEFAULT_DISCOVERY_RSSI: Short = -68

        /**
         * Pure, unit-testable evaluator implementing Tesla BLE detection Methods 1, 2, and 3:
         * 1. Tesla universal 128-bit Service UUID `00000211-b2d1-43f0-9b88-960cebf8b91e` (or `0x1122`)
         *    in `serviceUuids`, `serviceDataUuids`, or raw AD bytes;
         * 2. Sanitized `scanRecord?.deviceName` / `device?.name` (`replace("\u0000", "").trim()`)
         *    matching `expectedBleName` or `^S[0-9a-fA-F]{16}C$`;
         * 3. Raw `scanRecord?.bytes` parsed both via AD types `0x08`/`0x09` (skipping `0x00` padding
         *    between `ADV_IND` and `SCAN_RSP`) and direct ASCII substring matching for `expectedBleName`
         *    or `S[0-9a-fA-F]{16}C`.
         */
        fun evaluateScanMatch(
            expectedBleName: String?,
            address: String,
            scanRecordName: String?,
            deviceName: String?,
            serviceUuids: Collection<UUID>?,
            serviceDataUuids: Collection<UUID>?,
            rawBytes: ByteArray?,
            rememberedAddressesUpper: Set<String> = emptySet()
        ): ScanMatchEvaluation {
            val expectedClean = TeslaBle.sanitizeAdvName(expectedBleName).takeIf { it.isNotEmpty() }

            // Method 1: Tesla 128-bit Service UUID (00000211-...) and 16-bit advertised UUID (0x1122)
            val matchedByUuid = TeslaBle.hasTeslaServiceUuid(serviceUuids) ||
                TeslaBle.hasTeslaServiceUuid(serviceDataUuids) ||
                TeslaBle.containsTesla128BitServiceInRawBytes(rawBytes) ||
                containsTesla1122ServiceInRawBytes(rawBytes)

            // Method 2: Sanitized device.name / scanRecord.deviceName (strips \u0000 NUL bytes)
            val cleanRecordName = TeslaBle.sanitizeAdvName(scanRecordName).takeIf { it.isNotEmpty() }
            val cleanDeviceName = TeslaBle.sanitizeAdvName(deviceName).takeIf { it.isNotEmpty() }
            val primaryName = cleanRecordName ?: cleanDeviceName
            val matchedByName = matchesDiscoveryName(primaryName, expectedClean) ||
                matchesDiscoveryName(cleanRecordName, expectedClean) ||
                matchesDiscoveryName(cleanDeviceName, expectedClean)

            // Method 3: Raw scanRecord.bytes — structured AD 0x08/0x09 (across ADV+SCAN_RSP) + raw ASCII check
            val rawAdName = extractLocalNameFromRawBytes(rawBytes)
            val rawAsciiTeslaName = TeslaBle.extractTeslaNameFromRawAscii(rawBytes, expectedClean)
            val matchedByRawBytes = rawAsciiTeslaName != null ||
                matchesDiscoveryName(rawAdName, expectedClean)

            val matchedByRemembered = address.uppercase(Locale.US) in rememberedAddressesUpper

            val bestName = TeslaBle.pickBestVehicleAdvName(
                expectedClean,
                cleanRecordName,
                rawAdName,
                rawAsciiTeslaName,
                cleanDeviceName
            )

            val isTesla = matchedByUuid || matchedByName || matchedByRawBytes || matchedByRemembered
            return ScanMatchEvaluation(
                isTesla = isTesla,
                bestName = bestName,
                matchedByUuid = matchedByUuid,
                matchedByName = matchedByName,
                matchedByRawBytes = matchedByRawBytes,
                matchedByRememberedAddress = matchedByRemembered
            )
        }

        /** Checks whether a sanitized device name matches `expectedBleName` or `^S[0-9a-fA-F]{16}C$` (or Tesla local name). */
        fun matchesDiscoveryName(candidate: String?, expectedBleName: String?): Boolean {
            val cleaned = TeslaBle.sanitizeAdvName(candidate)
            if (cleaned.isEmpty()) return false
            val expectedClean = TeslaBle.sanitizeAdvName(expectedBleName)
            if (expectedClean.isNotEmpty() && cleaned.equals(expectedClean, ignoreCase = true)) {
                return true
            }
            return TeslaBle.CENTER_BEACON_REGEX.matches(cleaned) || TeslaBle.isVehicleLocalName(cleaned)
        }

        /**
         * Parses raw BLE AD structures for Complete Local Name (0x09) or Shortened Local Name (0x08).
         * Continues past `0x00` zero-padding bytes between the 31-byte `ADV_IND` and the 31-byte
         * `SCAN_RSP` segment (crucial on Samsung Galaxy S9 where Tesla places `S...C` in `SCAN_RSP`).
         */
        fun extractLocalNameFromRawBytes(bytes: ByteArray?): String? {
            if (bytes == null || bytes.size < 3) return null
            var idx = 0
            var shortenedFallback: String? = null
            while (idx < bytes.size) {
                val length = bytes[idx].toInt() and 0xFF
                if (length == 0) {
                    // Zero-padding between ADV_IND (bytes 0..30) and SCAN_RSP (bytes 31..61): keep scanning!
                    idx += 1
                    continue
                }
                if (idx + length >= bytes.size) break
                val adType = bytes[idx + 1].toInt() and 0xFF
                val dataStart = idx + 2
                val dataEnd = idx + 1 + length
                if ((adType == 0x09 || adType == 0x08) && dataEnd > dataStart) {
                    val parsed = runCatching {
                        TeslaBle.sanitizeAdvName(String(bytes, dataStart, dataEnd - dataStart, Charsets.UTF_8))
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
         * Parses raw BLE AD structures (across both `ADV_IND` and `SCAN_RSP`) to detect 16-bit
         * Service UUID `0x1122` (bytes `0x22, 0x11` little-endian).
         */
        fun containsTesla1122ServiceInRawBytes(bytes: ByteArray?): Boolean {
            if (bytes == null || bytes.size < 4) return false
            var idx = 0
            while (idx < bytes.size) {
                val length = bytes[idx].toInt() and 0xFF
                if (length == 0) {
                    idx += 1
                    continue
                }
                if (idx + length >= bytes.size) break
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
