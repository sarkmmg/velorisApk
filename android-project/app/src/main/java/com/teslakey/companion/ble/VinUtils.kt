package com.teslakey.companion.ble

import java.security.MessageDigest

data class VehicleVinInfo(
    val modelCode: Char,
    val modelName: String,
    val modelYear: Int?,
    val isBlePhoneKeySupported: Boolean,
    val usesWirelessChargerNfc: Boolean
)

/**
 * Computes Tesla's BLE advertisement local name from a 17-character VIN
 * and decodes model / year compatibility & NFC reader location.
 *
 * Verified against github.com/teslamotors/vehicle-command (pkg/protocol/protocol.md):
 * Tesla vehicles advertise: "S" + lowercase hex of first 8 bytes of SHA1(VIN) + "C".
 */
object VinUtils {
    private val VIN_REGEX = Regex("^[A-HJ-NPR-Z0-9]{17}$")
    val BLE_NAME_REGEX = Regex("^S[0-9a-fA-F]{16}[A-Z]$")
    val MODERN_BLE_NAME_REGEX = Regex("^Tesla\\s+[A-Z0-9]{6}$", RegexOption.IGNORE_CASE)

    private val YEAR_CODES = mapOf(
        'A' to 2010, 'B' to 2011, 'C' to 2012, 'D' to 2013, 'E' to 2014,
        'F' to 2015, 'G' to 2016, 'H' to 2017, 'J' to 2018, 'K' to 2019,
        'L' to 2020, 'M' to 2021, 'N' to 2022, 'P' to 2023, 'R' to 2024,
        'S' to 2025, 'T' to 2026, 'V' to 2027, 'W' to 2028, 'X' to 2029,
        'Y' to 2030, '1' to 2031, '2' to 2032, '3' to 2033, '4' to 2034
    )

    fun isValidVin(vin: String): Boolean {
        return VIN_REGEX.matches(vin.trim().uppercase())
    }

    fun isTeslaBleName(localName: String?): Boolean {
        if (localName.isNullOrBlank()) return false
        val trimmed = localName.trim()
        return BLE_NAME_REGEX.matches(trimmed) || MODERN_BLE_NAME_REGEX.matches(trimmed)
    }

    fun vinToBleLocalName(vin: String): String {
        val normalized = vin.trim().uppercase()
        require(isValidVin(normalized)) {
            "Invalid VIN: must be 17 alphanumeric characters (excluding I, O, Q)."
        }
        val sha1Bytes = MessageDigest.getInstance("SHA-1")
            .digest(normalized.toByteArray(Charsets.US_ASCII))
        val hexPrefix = sha1Bytes.take(8)
            .joinToString(separator = "") { byte -> "%02x".format(byte) }
        return "S${hexPrefix}C"
    }

    fun parseVinInfo(vin: String): VehicleVinInfo? {
        val normalized = vin.trim().uppercase()
        if (!isValidVin(normalized)) return null

        val modelCode = normalized[3]
        val yearCode = normalized[9]
        val year = YEAR_CODES[yearCode]
        val modelName = when (modelCode) {
            '3' -> "Model 3"
            'Y' -> "Model Y"
            'S' -> "Model S"
            'X' -> "Model X"
            'C' -> "Cybertruck"
            else -> "Tesla"
        }

        // Pre-2021 Model S and Model X do not support Tesla BLE Vehicle Command protocol.
        val isPre2021LegacySX = (modelCode == 'S' || modelCode == 'X') && (year != null && year < 2021)
        val isBleSupported = !isPre2021LegacySX

        // Legacy Model 3 (<2024) and legacy Model Y (<2025) read NFC cards behind the cupholders;
        // 2024+ Model 3, 2025+ Model Y, 2021+ Model S/X, and Cybertruck use the wireless charger pad.
        val usesWirelessChargerNfc = when (modelCode) {
            'S', 'X', 'C' -> true
            '3' -> year != null && year >= 2024
            'Y' -> year != null && year >= 2025
            else -> false
        }

        return VehicleVinInfo(
            modelCode = modelCode,
            modelName = modelName,
            modelYear = year,
            isBlePhoneKeySupported = isBleSupported,
            usesWirelessChargerNfc = usesWirelessChargerNfc
        )
    }
}
