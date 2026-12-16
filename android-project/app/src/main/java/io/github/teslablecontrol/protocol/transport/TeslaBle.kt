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

    /** Matches S<16 hex chars><beacon role letter> (C=Center, R/L/F/P=pillars/front/rear) case-insensitively. */
    private val LOCAL_NAME = Regex("^S[0-9a-fA-F]{16}[A-Za-z]$")

    /** Newer Tesla firmware can also advertise "Tesla XXXXXX". */
    private val MODERN_LOCAL_NAME = Regex("^Tesla\\s+[A-Z0-9]{4,10}$", RegexOption.IGNORE_CASE)

    /** Advertised local name: `"S" + hex(sha1(normalizedVIN)[0:8]) + "C"`. */
    fun localName(vin: String): String {
        val normalized = vin.trim().uppercase(Locale.US)
        val digest = MessageDigest.getInstance("SHA-1").digest(normalized.toByteArray(Charsets.US_ASCII))
        return "S" + digest.copyOf(8).toHex() + "C"
    }

    fun isCenterBeaconName(name: String?): Boolean {
        val trimmed = name?.trim() ?: return false
        return CENTER_BEACON_REGEX.matches(trimmed)
    }

    fun isVehicleLocalName(name: String?): Boolean {
        val trimmed = name?.trim() ?: return false
        return LOCAL_NAME.matches(trimmed) || MODERN_LOCAL_NAME.matches(trimmed)
    }

    /**
     * Returns true if [advName] matches [expectedBleName] (case-insensitively),
     * the canonical 18-char Tesla VCSEC pattern (`^S[0-9a-fA-F]{16}C$`), or any Tesla vehicle local name.
     */
    fun matchesVehicleAdvName(advName: String?, expectedBleName: String? = null): Boolean {
        val trimmed = advName?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (!expectedBleName.isNullOrBlank() && trimmed.equals(expectedBleName.trim(), ignoreCase = true)) {
            return true
        }
        return isCenterBeaconName(trimmed) || isVehicleLocalName(trimmed)
    }

    /**
     * Selects the highest-priority device name across multiple BLE sources (e.g. scanRecord.deviceName,
     * raw AD local name bytes, and BluetoothDevice.name), preferring an exact [expectedBleName] match,
     * then `S<16hex>C`, then any Tesla vehicle name, then the first non-blank candidate.
     */
    fun pickBestVehicleAdvName(expectedBleName: String?, vararg candidates: String?): String? {
        val clean = candidates.mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
        if (clean.isEmpty()) return null
        if (!expectedBleName.isNullOrBlank()) {
            clean.firstOrNull { it.equals(expectedBleName.trim(), ignoreCase = true) }?.let { return it }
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
