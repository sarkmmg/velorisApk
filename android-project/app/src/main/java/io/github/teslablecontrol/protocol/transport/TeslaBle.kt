package io.github.teslablecontrol.protocol.transport

import io.github.teslablecontrol.protocol.toHex
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/** BLE identifiers from the protocol specification. */
object TeslaBle {
    /** 16-bit Vehicle Service UUID advertised in primary BLE ADV packets (0x1122). */
    const val ADVERTISED_SERVICE_UUID = "00001122-0000-1000-8000-00805f9b34fb"

    /** 128-bit GATT Vehicle Service UUID exposed after connection. */
    const val SERVICE_UUID = "00000211-b2d1-43f0-9b88-960cebf8b91e"

    /** Vehicle write characteristic; use write *with* response. */
    const val TO_VEHICLE_UUID = "00000212-b2d1-43f0-9b88-960cebf8b91e"

    /** Vehicle read characteristic (indications). */
    const val FROM_VEHICLE_UUID = "00000213-b2d1-43f0-9b88-960cebf8b91e"

    const val CLIENT_CHARACTERISTIC_CONFIG_UUID = "00002902-0000-1000-8000-00805f9b34fb"

    /** VCSEC can only reliably hold this many simultaneous BLE connections (key fobs + phone keys). */
    const val MAX_CONNECTIONS = 3

    private val ADVERTISED_UUID_OBJ: UUID = UUID.fromString(ADVERTISED_SERVICE_UUID)
    private val GATT_SERVICE_UUID_OBJ: UUID = UUID.fromString(SERVICE_UUID)

    /** Matches S<16 hex chars>C (Tesla VCSEC center beacon, 18 chars). */
    val CENTER_BEACON_REGEX = Regex("^S[0-9a-fA-F]{16}C$")

    /** Unanchored regex for locating Tesla center beacon names inside raw ASCII scan records. */
    val CENTER_BEACON_FIND_REGEX = Regex("S[0-9a-fA-F]{16}C")

    /** Matches S<16 hex chars><beacon role letter> (C=Center, R/L/F/P=pillars/front/rear) case-insensitively. */
    private val LOCAL_NAME = Regex("^S[0-9a-fA-F]{16}[A-Za-z]$")

    /** Newer Tesla firmware can also advertise "Tesla XXXXXX". */
    private val MODERN_LOCAL_NAME = Regex("^Tesla\\s+[A-Z0-9]{4,10}$", RegexOption.IGNORE_CASE)

    /**
     * Little-endian 16-byte wire representation of Tesla's universal 128-bit BLE Service UUID
     * (`00000211-b2d1-43f0-9b88-960cebf8b91e`) as broadcast in BLE AD structures (types 0x06/0x07).
     */
    val SERVICE_UUID_128_LE: ByteArray = byteArrayOf(
        0x1E, 0xB9.toByte(), 0xF8.toByte(), 0xEB.toByte(),
        0x0C, 0x96.toByte(), 0x88.toByte(), 0x9B.toByte(),
        0xF0.toByte(), 0x43, 0xD1.toByte(), 0xB2.toByte(),
        0x11, 0x02, 0x00, 0x00
    )

    /** Removes NUL padding bytes (`\u0000`) and trims whitespace from Android/Samsung BLE device names. */
    fun sanitizeAdvName(raw: String?): String =
        raw?.replace("\u0000", "")?.trim().orEmpty()

    /** Advertised local name: `"S" + hex(sha1(normalizedVIN)[0:8]) + "C"`. */
    fun localName(vin: String): String {
        val normalized = vin.trim().uppercase(Locale.US)
        val digest = MessageDigest.getInstance("SHA-1").digest(normalized.toByteArray(Charsets.US_ASCII))
        return "S" + digest.copyOf(8).toHex() + "C"
    }

    fun isCenterBeaconName(name: String?): Boolean {
        val cleaned = sanitizeAdvName(name)
        if (cleaned.isEmpty()) return false
        return CENTER_BEACON_REGEX.matches(cleaned)
    }

    fun isVehicleLocalName(name: String?): Boolean {
        val cleaned = sanitizeAdvName(name)
        if (cleaned.isEmpty()) return false
        return LOCAL_NAME.matches(cleaned) || MODERN_LOCAL_NAME.matches(cleaned)
    }

    /**
     * Returns true if [advName] matches [expectedBleName] (case-insensitively),
     * the canonical 18-char Tesla VCSEC pattern (`^S[0-9a-fA-F]{16}C$`), or any Tesla vehicle local name.
     */
    fun matchesVehicleAdvName(advName: String?, expectedBleName: String? = null): Boolean {
        val cleaned = sanitizeAdvName(advName)
        if (cleaned.isEmpty()) return false
        val expectedClean = sanitizeAdvName(expectedBleName)
        if (expectedClean.isNotEmpty() && cleaned.equals(expectedClean, ignoreCase = true)) {
            return true
        }
        return isCenterBeaconName(cleaned) || isVehicleLocalName(cleaned)
    }

    /**
     * Converts raw `ScanRecord.bytes` into an ASCII string and checks for [expectedBleName]
     * (case-insensitive) or any `S[0-9a-fA-F]{16}C` Tesla beacon name embedded in ADV/SCAN_RSP bytes.
     */
    fun extractTeslaNameFromRawAscii(bytes: ByteArray?, expectedBleName: String? = null): String? {
        if (bytes == null || bytes.isEmpty()) return null
        val ascii = String(bytes, Charsets.US_ASCII)
        val expectedClean = sanitizeAdvName(expectedBleName)
        if (expectedClean.isNotEmpty() && ascii.contains(expectedClean, ignoreCase = true)) {
            return expectedClean
        }
        return CENTER_BEACON_FIND_REGEX.find(ascii)?.value
    }

    /** Checks whether raw `ScanRecord.bytes` contains the 128-bit little-endian Tesla Service UUID `00000211-...`. */
    fun containsTesla128BitServiceInRawBytes(bytes: ByteArray?): Boolean {
        if (bytes == null || bytes.size < SERVICE_UUID_128_LE.size) return false
        val lastStart = bytes.size - SERVICE_UUID_128_LE.size
        for (start in 0..lastStart) {
            var match = true
            for (i in SERVICE_UUID_128_LE.indices) {
                if (bytes[start + i] != SERVICE_UUID_128_LE[i]) {
                    match = false
                    break
                }
            }
            if (match) return true
        }
        return false
    }

    /**
     * Selects the highest-priority device name across multiple BLE sources (e.g. scanRecord.deviceName,
     * raw AD local name bytes, raw ASCII scan bytes, and BluetoothDevice.name), preferring an exact
     * [expectedBleName] match, then `S<16hex>C`, then any Tesla vehicle name, then the first non-blank candidate.
     */
    fun pickBestVehicleAdvName(expectedBleName: String?, vararg candidates: String?): String? {
        val clean = candidates.mapNotNull { sanitizeAdvName(it).takeIf { s -> s.isNotEmpty() } }
        if (clean.isEmpty()) return null
        val expectedClean = sanitizeAdvName(expectedBleName)
        if (expectedClean.isNotEmpty()) {
            clean.firstOrNull { it.equals(expectedClean, ignoreCase = true) }?.let { return it }
        }
        clean.firstOrNull { isCenterBeaconName(it) }?.let { return it }
        clean.firstOrNull { isVehicleLocalName(it) }?.let { return it }
        return clean.first()
    }

    fun isTeslaServiceUuid(uuid: UUID?): Boolean {
        return uuid != null && (uuid == ADVERTISED_UUID_OBJ || uuid == GATT_SERVICE_UUID_OBJ)
    }

    fun hasTeslaServiceUuid(uuids: Collection<UUID>?): Boolean {
        if (uuids.isNullOrEmpty()) return false
        return uuids.any { isTeslaServiceUuid(it) }
    }
}
