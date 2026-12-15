package com.teslakey.companion.ble

import java.security.MessageDigest

enum class BatteryColorTier {
    UNKNOWN,
    CRITICAL_RED,   // < 20% (0..19%)
    LOW_AMBER,      // 20..29%
    HEALTHY_GREEN   // >= 30% (30..100%)
}

data class VehicleVinInfo(
    val modelCode: Char,
    val modelName: String,
    val modelYear: Int?,
    val isBlePhoneKeySupported: Boolean,
    val usesWirelessChargerNfc: Boolean,
    val vin: String = "",
    val wmi: String = "",
    val isKnownTeslaModel: Boolean = false,
    val manufacturer: String? = null,
    val bodyType: String? = null,
    val batteryType: String? = null,
    val driveUnit: String? = null,
    val plantLocation: String? = null,
    val serialNumber: String? = null
) {
    /** Compact title such as "2023 Model Y" or "Model 3". */
    val shortTitle: String
        get() = listOfNotNull(modelYear?.toString(), modelName).joinToString(" ")

    /** Compact one-line technical summary such as "Dual Motor AWD (Long Range) · Fremont, CA (USA)". */
    val compactSpecs: String
        get() = listOfNotNull(driveUnit, batteryType, plantLocation).joinToString(" · ")
}

/**
 * Computes Tesla's BLE advertisement local name from a 17-character VIN
 * and decodes full vehicle specifications (model, year, body, battery, drive unit, plant, NFC location).
 *
 * Verified against github.com/teslamotors/vehicle-command (pkg/protocol/protocol.md):
 * Tesla vehicles advertise: "S" + lowercase hex of first 8 bytes of SHA1(VIN) + "C".
 */
object VinUtils {
    private val VIN_REGEX = Regex("^[A-HJ-NPR-Z0-9]{17}$")
    val BLE_NAME_REGEX = Regex("^S[0-9a-fA-F]{16}[A-Z]$")
    val MODERN_BLE_NAME_REGEX = Regex("^Tesla\\s+[A-Z0-9]{6}$", RegexOption.IGNORE_CASE)

    /**
     * Classifies battery percentage into display color tiers:
     * - 30..100% -> HEALTHY_GREEN
     * - 20..29%  -> LOW_AMBER (orange)
     * - 0..19%   -> CRITICAL_RED (red in all cases)
     */
    fun classifyBatteryColorTier(batteryPct: Int?): BatteryColorTier = when {
        batteryPct == null -> BatteryColorTier.UNKNOWN
        batteryPct < 20 -> BatteryColorTier.CRITICAL_RED
        batteryPct < 30 -> BatteryColorTier.LOW_AMBER
        else -> BatteryColorTier.HEALTHY_GREEN
    }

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

        val wmi = normalized.take(3)
        val modelCode = normalized[3]
        val bodyCode = normalized[4]
        val batteryCode = normalized[6]
        val driveCode = normalized[7]
        val yearCode = normalized[9]
        val plantCode = normalized[10]
        val serialNumber = normalized.substring(11, 17)
        val year = YEAR_CODES[yearCode]
        val isKnownTesla = wmi in TESLA_WMIS && modelCode in TESLA_MODEL_CODES

        val modelName = when {
            !isKnownTesla -> "Tesla"
            modelCode == '3' -> "Model 3"
            modelCode == 'Y' -> if ((year ?: 0) >= 2025) "Model Y Juniper" else "Model Y"
            modelCode == 'S' -> "Model S"
            modelCode == 'X' -> "Model X"
            modelCode == 'C' -> "Cybertruck"
            modelCode == 'R' -> "Roadster"
            else -> "Tesla"
        }

        val manufacturer = when (wmi) {
            "5YJ" -> "Tesla, Inc. (USA)"
            "7SA" -> "Tesla, Inc. (USA · MPV)"
            "7G2" -> "Tesla, Inc. (USA · Truck)"
            "LRW" -> "Tesla China (Giga Shanghai)"
            "XP7" -> "Tesla Europe (Giga Berlin)"
            "SFZ" -> "Tesla Motors UK"
            else -> null
        }

        val bodyType = if (!isKnownTesla) null else when {
            modelCode == 'C' && bodyCode == 'E' -> "Crew Cab Pickup 4-Door (LHD)"
            bodyCode == 'A' -> "Hatchback 5-Door (LHD)"
            bodyCode == 'B' -> "Hatchback 5-Door (RHD)"
            bodyCode == 'C' -> "SUV / MPV 5-Door (LHD)"
            bodyCode == 'D' -> "SUV / MPV 5-Door (RHD)"
            bodyCode == 'E' -> "Sedan 4-Door (LHD)"
            bodyCode == 'F' -> "Sedan 4-Door (RHD)"
            bodyCode == 'G' -> "SUV / Crossover 5-Door (LHD)"
            bodyCode == 'H' -> "SUV / Crossover 5-Door (RHD)"
            else -> null
        }

        val batteryType = if (!isKnownTesla) null else when (batteryCode) {
            'E' -> "Electric (Lithium-Ion NMC / NCA)"
            'F' -> "Electric (LFP · Lithium Iron Phosphate)"
            'H' -> "High Capacity Lithium-Ion"
            'S' -> "Standard Capacity Lithium-Ion"
            'V' -> "Ultra Capacity Lithium-Ion"
            else -> null
        }

        val driveUnit = if (!isKnownTesla) null else when (modelCode) {
            '3', 'Y' -> when (driveCode) {
                'A' -> "Single Motor RWD (Standard)"
                'B' -> "Dual Motor AWD (Long Range)"
                'C' -> "Dual Motor AWD (Performance)"
                'D' -> "Single Motor RWD"
                'E' -> "Dual Motor AWD (Long Range)"
                'F' -> "Dual Motor AWD (Performance)"
                'J' -> "Single Motor RWD (Standard)"
                'K' -> "Dual Motor AWD (Long Range)"
                'L' -> "Dual Motor AWD (Performance)"
                'R' -> "Single Motor RWD (Hairpin)"
                'S' -> "Single Motor RWD"
                'T' -> "Dual Motor AWD (Performance)"
                else -> null
            }
            'S', 'X' -> when (driveCode) {
                '1' -> "Single Motor RWD"
                '2' -> "Dual Motor AWD"
                '3', '4' -> "Dual Motor AWD (Performance)"
                '5' -> "Dual Motor AWD (Long Range)"
                '6' -> "Tri Motor AWD (Plaid)"
                'C' -> "Dual Motor AWD"
                'G' -> "Single Motor RWD"
                'N' -> "Single Motor RWD"
                'P' -> "Single Motor RWD (Performance)"
                else -> null
            }
            'C' -> when (driveCode) {
                'D' -> "Dual Motor AWD"
                'E' -> "Tri Motor AWD (Cyberbeast)"
                else -> null
            }
            else -> null
        }

        val plantLocation = if (!isKnownTesla) null else when (plantCode) {
            'F' -> "Fremont, CA (USA)"
            'A' -> "Austin, TX (Giga Texas, USA)"
            'C' -> "Shanghai (Giga Shanghai, China)"
            'B' -> "Berlin-Brandenburg (Giga Berlin, Germany)"
            'P' -> "Palo Alto, CA (USA)"
            'R' -> "Reno, NV (Giga Nevada, USA)"
            '1' -> "Menlo Park, CA (USA)"
            '3' -> "Hethel (UK)"
            else -> null
        }

        // Pre-2021 Model S and Model X do not support Tesla BLE Vehicle Command protocol.
        val isPre2021LegacySX = isKnownTesla && (modelCode == 'S' || modelCode == 'X') && (year != null && year < 2021)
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
            usesWirelessChargerNfc = usesWirelessChargerNfc,
            vin = normalized,
            wmi = wmi,
            isKnownTeslaModel = isKnownTesla,
            manufacturer = manufacturer,
            bodyType = bodyType,
            batteryType = batteryType,
            driveUnit = driveUnit,
            plantLocation = plantLocation,
            serialNumber = serialNumber
        )
    }

    private val TESLA_WMIS = setOf("5YJ", "7SA", "7G2", "LRW", "XP7", "SFZ")
    private val NORTH_AMERICAN_TESLA_WMIS = setOf("5YJ", "7SA", "7G2")
    private val TESLA_MODEL_CODES = setOf('3', 'Y', 'S', 'X', 'C', 'R')
    private val VIN_WEIGHTS = intArrayOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)
    private val VIN_TRANSLITERATION = mapOf(
        'A' to 1, 'B' to 2, 'C' to 3, 'D' to 4, 'E' to 5, 'F' to 6, 'G' to 7, 'H' to 8,
        'J' to 1, 'K' to 2, 'L' to 3, 'M' to 4, 'N' to 5, 'P' to 7, 'R' to 9,
        'S' to 2, 'T' to 3, 'U' to 4, 'V' to 5, 'W' to 6, 'X' to 7, 'Y' to 8, 'Z' to 9,
        '0' to 0, '1' to 1, '2' to 2, '3' to 3, '4' to 4, '5' to 5, '6' to 6, '7' to 7, '8' to 8, '9' to 9
    )

    fun isTeslaVin(vin: String): Boolean {
        val normalized = vin.trim().uppercase()
        return isValidVin(normalized) && normalized.take(3) in TESLA_WMIS
    }

    /**
     * Validates the North American / ISO 3779 check digit at position 9 (index 8).
     * Required for US-built Teslas (5YJ, 7SA, 7G2); optional for Giga Shanghai (LRW) & Berlin (XP7).
     */
    fun isValidCheckDigit(vin: String): Boolean {
        val normalized = vin.trim().uppercase()
        if (!isValidVin(normalized)) return false
        var sum = 0
        for (i in 0 until 17) {
            val value = VIN_TRANSLITERATION[normalized[i]] ?: return false
            sum += value * VIN_WEIGHTS[i]
        }
        val expected = when (val remainder = sum % 11) {
            10 -> 'X'
            else -> ('0'.code + remainder).toChar()
        }
        return normalized[8] == expected
    }

    /**
     * Extracts a 17-character VIN from a barcode payload (Code 39, Code 128, DataMatrix, PDF417, QR).
     * Handles automotive door-jamb barcodes that prepend a leading 'I' (18 chars total).
     */
    fun extractVinFromBarcode(raw: String): String? {
        val trimmed = raw.trim().uppercase()
        if (trimmed.length < 17) return null

        val alnumOnly = trimmed.replace(Regex("[^A-Z0-9]"), "")
        if (alnumOnly.length == 18 && alnumOnly[0] == 'I') {
            val stripped = alnumOnly.substring(1)
            if (isValidVin(stripped)) return stripped
        }
        if (alnumOnly.length == 17 && isValidVin(alnumOnly)) {
            return alnumOnly
        }

        val tokens = trimmed.split(Regex("[^A-Z0-9]+")).filter { it.length >= 17 }
        for (token in tokens) {
            if (token.length == 18 && token[0] == 'I') {
                val stripped = token.substring(1)
                if (isTeslaVin(stripped)) return stripped
            }
            findBestVinInStream(token, allowOcrFix = false)?.let { return it }
        }
        return findBestVinInStream(alnumOnly, allowOcrFix = false)
    }

    /**
     * Extracts a 17-character Tesla (or check-digit-validated) VIN from ML Kit OCR text
     * read from a windshield plate, door-jamb sticker, or Tesla touchscreen.
     */
    fun extractVinFromOcrText(rawText: String): String? {
        if (rawText.isBlank()) return null

        // 1. Check individual lines first (most reliable for screens, windshields, and stickers)
        val lines = rawText.lines().map { it.trim() }.filter { it.length >= 15 }
        for (line in lines) {
            val cleanedLine = line.uppercase().replace(Regex("[\\s\\-:.•]+"), "")
            findBestVinInStream(cleanedLine, allowOcrFix = true)?.let { return it }
        }

        // 2. Fallback: join adjacent lines in case OCR split a VIN across two elements on the same strip
        val collapsed = rawText.uppercase().replace(Regex("[^A-Z0-9]"), "")
        return findBestVinInStream(collapsed, allowOcrFix = true)
    }

    private fun findBestVinInStream(stream: String, allowOcrFix: Boolean): String? {
        if (stream.length < 17) return null
        val prepared = if (allowOcrFix) normalizeOcrChars(stream) else stream

        // Pass 1: Look specifically for known Tesla WMIs (highest precision)
        for (i in 0..(prepared.length - 17)) {
            var candidate = prepared.substring(i, i + 17)
            if (allowOcrFix && candidate.startsWith("SYJ")) {
                candidate = "5YJ" + candidate.substring(3)
            }
            if (!isValidVin(candidate)) continue
            val wmi = candidate.take(3)
            if (wmi !in TESLA_WMIS) continue

            val modelCode = candidate[3]
            val yearCode = candidate[9]
            if (modelCode !in TESLA_MODEL_CODES || yearCode !in YEAR_CODES) continue

            if (wmi in NORTH_AMERICAN_TESLA_WMIS) {
                if (isValidCheckDigit(candidate)) return candidate
            } else {
                // LRW (Shanghai) & XP7 (Berlin) do not always use US check digit; verify 6-digit serial tail
                val serialTail = candidate.substring(11, 17)
                if (serialTail.all { it.isDigit() } || isValidCheckDigit(candidate)) {
                    return candidate
                }
            }
        }

        // Pass 2: Any valid 17-char VIN passing strict ISO 3779 check digit (future WMIs)
        for (i in 0..(prepared.length - 17)) {
            val candidate = prepared.substring(i, i + 17)
            if (isValidVin(candidate) && candidate[9] in YEAR_CODES && isValidCheckDigit(candidate)) {
                return candidate
            }
        }
        return null
    }

    private fun normalizeOcrChars(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                'I', 'L' -> sb.append(if (ch == 'I') '1' else 'L') // Keep 'L' for LRW & year code L; I is never valid in VIN
                'O', 'Q' -> sb.append('0')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
