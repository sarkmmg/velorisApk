package com.teslakey.companion.server

import com.teslakey.companion.data.ActivePairingPin
import com.teslakey.companion.data.MediaHistoryRecord
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.data.TrustedDeviceRecord
import com.teslakey.companion.telemetry.TelemetryMapper
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

sealed class PinParseResult {
    data class Valid(val pin: String) : PinParseResult()
    data object Invalid : PinParseResult()
}

sealed class PinRedeemResult {
    data class Success(val userKey: String, val pin: String) : PinRedeemResult()
    data class Error(val message: String) : PinRedeemResult()
}

sealed class RtdbWriteResult {
    data object Success : RtdbWriteResult()
    data class Error(val message: String) : RtdbWriteResult()
}

@Serializable
private data class RtdbProfileBody(
    val email: String,
    val userKey: String,
    val updatedAt: Long
)

@Serializable
private data class RtdbUserSettingsBody(
    val theme: String,
    val language: String,
    val quickControlsOrder: List<String>,
    val updatedAt: Long
)

@Serializable
private data class RtdbVehicleSettingsBody(
    val model: String,
    val paintColor: String,
    val tpmsMinBar: Double,
    val updatedAt: Long
)

@Serializable
private data class RtdbVehicleCommandBody(
    val command: String,
    val deviceId: String,
    val createdAt: Long,
    val status: String = "sent"
)

@Serializable
private data class RtdbPairingPinBody(
    val userKey: String,
    val createdAt: Long,
    val expiresAt: Long
)

/**
 * Direct Firebase Realtime Database REST client for S3XY Drive.
 *
 * Base URL: https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia
 * - Account-wide data: /teslamedia/{userKey}/{profile, settings, history, devices/{deviceId}}
 * - Per-VIN isolation: /teslamedia/{userKey}/vehicles/{VIN}/{telemetry, settings, commands}
 * - One-time 4-digit PINs: /teslamedia/_pairingPins/{pin}
 * - Global admin config: /teslamedia/_globalConfig/defaultTheme
 */
class TeslaMediaServerClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun rtdbUrl(path: String): String {
        val cleanPath = path.trimStart('/')
        return "${RTDB_BASE_URL}/$cleanPath.json"
    }

    private fun putJson(path: String, bodyJson: String): RtdbWriteResult {
        val request = Request.Builder()
            .url(rtdbUrl(path))
            .put(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        return executeWrite(request)
    }

    private fun patchJson(path: String, bodyJson: String): RtdbWriteResult {
        val request = Request.Builder()
            .url(rtdbUrl(path))
            .patch(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .build()
        return executeWrite(request)
    }

    private fun deletePath(path: String): RtdbWriteResult {
        val request = Request.Builder()
            .url(rtdbUrl(path))
            .delete()
            .header("Accept", "application/json")
            .build()
        return executeWrite(request)
    }

    private fun getRaw(path: String): String? {
        val request = Request.Builder()
            .url(rtdbUrl(path))
            .get()
            .header("Accept", "application/json")
            .build()
        return try {
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (_: IOException) {
            null
        }
    }

    private fun executeWrite(request: Request): RtdbWriteResult {
        return try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    RtdbWriteResult.Success
                } else {
                    RtdbWriteResult.Error(extractErrorMessage(rawBody) ?: "HTTP ${response.code}")
                }
            }
        } catch (e: IOException) {
            RtdbWriteResult.Error(e.message ?: "Network error")
        }
    }

    suspend fun syncProfile(userKey: String, email: String): RtdbWriteResult = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            RtdbProfileBody.serializer(),
            RtdbProfileBody(
                email = email.trim(),
                userKey = userKey.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
        putJson("${encodeSegment(userKey)}/profile", body)
    }

    suspend fun syncUserSettings(
        userKey: String,
        theme: String,
        language: String,
        quickControlsOrder: List<String>
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val body = json.encodeToString(
            RtdbUserSettingsBody.serializer(),
            RtdbUserSettingsBody(
                theme = SecurePrefsRepository.normalizeThemeMode(theme),
                language = language.ifBlank { "ka" },
                quickControlsOrder = SecurePrefsRepository.sanitizeQuickControlsOrder(quickControlsOrder),
                updatedAt = System.currentTimeMillis()
            )
        )
        patchJson("${encodeSegment(userKey)}/settings", body)
    }

    suspend fun syncHistory(userKey: String, items: List<MediaHistoryRecord>): RtdbWriteResult =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(ListSerializer(MediaHistoryRecord.serializer()), items)
            putJson("${encodeSegment(userKey)}/history", body)
        }

    suspend fun registerTrustedDevice(userKey: String, device: TrustedDeviceRecord): RtdbWriteResult =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(TrustedDeviceRecord.serializer(), device)
            putJson("${encodeSegment(userKey)}/devices/${encodeSegment(device.deviceId)}", body)
        }

    suspend fun fetchTrustedDevices(userKey: String): List<TrustedDeviceRecord> = withContext(Dispatchers.IO) {
        val raw = getRaw("${encodeSegment(userKey)}/devices") ?: return@withContext emptyList()
        if (raw.isBlank() || raw.trim() == "null") return@withContext emptyList()
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return@withContext emptyList()
        obj.entries.mapNotNull { (key, el) ->
            val dev = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            TrustedDeviceRecord(
                deviceId = dev["deviceId"]?.jsonPrimitive?.content ?: key,
                label = dev["label"]?.jsonPrimitive?.content ?: key,
                trusted = dev["trusted"]?.jsonPrimitive?.booleanOrNull ?: true,
                lastSeen = dev["lastSeen"]?.jsonPrimitive?.longOrNull ?: 0L
            )
        }.sortedByDescending { it.lastSeen }
    }

    suspend fun removeTrustedDevice(userKey: String, deviceId: String): RtdbWriteResult =
        withContext(Dispatchers.IO) {
            deletePath("${encodeSegment(userKey)}/devices/${encodeSegment(deviceId)}")
        }

    suspend fun uploadVehicleTelemetry(
        userKey: String,
        vin: String,
        payload: VehicleTelemetryPayload
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin).ifEmpty { "DEFAULT_VEHICLE" }
        val bodyJson = TelemetryMapper.encodePayloadJson(payload.copy(vin = cleanVin))
        putJson("${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/telemetry", bodyJson)
    }

    suspend fun syncVehicleSettings(
        userKey: String,
        vin: String,
        model: String,
        paintColor: String,
        tpmsMinBar: Double
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin).ifEmpty { "DEFAULT_VEHICLE" }
        val body = json.encodeToString(
            RtdbVehicleSettingsBody.serializer(),
            RtdbVehicleSettingsBody(
                model = model.ifBlank { "model_y" },
                paintColor = paintColor.ifBlank { "#E4E4E7" },
                tpmsMinBar = SecurePrefsRepository.clampTpmsMinBar(tpmsMinBar),
                updatedAt = System.currentTimeMillis()
            )
        )
        putJson("${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/settings", body)
    }

    suspend fun pushVehicleCommand(
        userKey: String,
        vin: String,
        command: String,
        deviceId: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin).ifEmpty { "DEFAULT_VEHICLE" }
        val cmdId = "cmd_${System.currentTimeMillis()}"
        val body = json.encodeToString(
            RtdbVehicleCommandBody.serializer(),
            RtdbVehicleCommandBody(
                command = command,
                deviceId = deviceId,
                createdAt = System.currentTimeMillis()
            )
        )
        putJson("${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/commands/$cmdId", body)
    }

    suspend fun createPairingPin(
        userKey: String,
        carBrowserBaseUrl: String = SERVER_BASE
    ): Pair<ActivePairingPin?, String?> = withContext(Dispatchers.IO) {
        val pin = generatePairingPin()
        val now = System.currentTimeMillis()
        val expiresAt = now + PAIRING_PIN_TTL_MS
        val body = json.encodeToString(
            RtdbPairingPinBody.serializer(),
            RtdbPairingPinBody(
                userKey = userKey,
                createdAt = now,
                expiresAt = expiresAt
            )
        )
        when (val res = putJson("_pairingPins/$pin", body)) {
            is RtdbWriteResult.Success -> {
                ActivePairingPin(
                    pin = pin,
                    userKey = userKey,
                    expiresAt = expiresAt,
                    directUrl = buildPairPinUrl(carBrowserBaseUrl, pin)
                ) to null
            }
            is RtdbWriteResult.Error -> null to res.message
        }
    }

    suspend fun redeemPairingPin(rawInput: String): PinRedeemResult = withContext(Dispatchers.IO) {
        val parsed = parsePairPinInput(rawInput)
        if (parsed !is PinParseResult.Valid) {
            return@withContext PinRedeemResult.Error("Enter a valid 4-digit PIN or scan a ?pairPin QR code")
        }
        val pin = parsed.pin
        val raw = getRaw("_pairingPins/$pin")
        if (raw.isNullOrBlank() || raw.trim() == "null") {
            return@withContext PinRedeemResult.Error("PIN $pin not found or already used")
        }
        val obj: JsonObject = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return@withContext PinRedeemResult.Error("Invalid PIN record")
        val targetUserKey = obj["userKey"]?.jsonPrimitive?.content?.trim().orEmpty()
        val expiresAt = obj["expiresAt"]?.jsonPrimitive?.longOrNull ?: 0L
        if (targetUserKey.isBlank()) {
            return@withContext PinRedeemResult.Error("PIN record missing account namespace")
        }
        if (expiresAt > 0L && System.currentTimeMillis() > expiresAt) {
            deletePath("_pairingPins/$pin")
            return@withContext PinRedeemResult.Error("PIN $pin expired — generate a new 4-digit PIN")
        }
        // One-time use: consume PIN immediately after redeeming
        deletePath("_pairingPins/$pin")
        PinRedeemResult.Success(userKey = targetUserKey, pin = pin)
    }

    suspend fun fetchGlobalDefaultTheme(): String? = withContext(Dispatchers.IO) {
        val raw = getRaw("_globalConfig/defaultTheme")?.trim() ?: return@withContext null
        if (raw.isEmpty() || raw == "null") return@withContext null
        val cleaned = raw.trim('"').lowercase()
        if (cleaned == SecurePrefsRepository.THEME_CLASSIC) SecurePrefsRepository.THEME_CLASSIC
        else if (cleaned == SecurePrefsRepository.THEME_S3XY) SecurePrefsRepository.THEME_S3XY
        else null
    }

    suspend fun writeGlobalDefaultTheme(userKey: String, theme: String): RtdbWriteResult =
        withContext(Dispatchers.IO) {
            if (!SecurePrefsRepository.isAdminUserKey(userKey)) {
                return@withContext RtdbWriteResult.Error("Admin permission required (sarkmmg only)")
            }
            val normalized = SecurePrefsRepository.normalizeThemeMode(theme)
            putJson("_globalConfig/defaultTheme", "\"$normalized\"")
        }

    private fun extractErrorMessage(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
        return obj?.get("error")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: rawBody.take(160).trim().takeIf { it.isNotEmpty() }
    }

    private fun encodeSegment(segment: String): String {
        return URLEncoder.encode(segment.trim(), StandardCharsets.UTF_8.name())
    }

    companion object {
        const val SERVER_BASE = SecurePrefsRepository.DEFAULT_SERVER_BASE_URL
        const val RTDB_BASE_URL = SecurePrefsRepository.RTDB_BASE_URL
        const val PAIRING_PIN_TTL_MS = 5 * 60 * 1000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val PIN_REGEX = Regex("^\\d{4}$")
        private val secureRandom = SecureRandom()

        fun generatePairingPin(): String {
            val number = secureRandom.nextInt(10000)
            return String.format(java.util.Locale.US, "%04d", number)
        }

        fun buildPairPinUrl(baseUrl: String, pin: String): String {
            val normalizedBase = SecurePrefsRepository.normalizeServerBaseUrl(baseUrl)
            val separator = if (normalizedBase.contains("?")) "&" else "?"
            return "$normalizedBase${separator}pairPin=$pin"
        }

        fun parsePairPinInput(raw: String): PinParseResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return PinParseResult.Invalid
            if (PIN_REGEX.matches(trimmed)) {
                return PinParseResult.Valid(trimmed)
            }

            val queryString = runCatching {
                URI(trimmed).rawQuery
            }.getOrNull() ?: trimmed.substringAfter('?', missingDelimiterValue = "")

            if (queryString.isBlank()) return PinParseResult.Invalid

            for (part in queryString.split('&')) {
                if (part.isBlank()) continue
                val eqIdx = part.indexOf('=')
                if (eqIdx <= 0) continue
                val name = runCatching {
                    URLDecoder.decode(part.substring(0, eqIdx), StandardCharsets.UTF_8.name())
                }.getOrDefault("")
                val value = runCatching {
                    URLDecoder.decode(part.substring(eqIdx + 1), StandardCharsets.UTF_8.name())
                }.getOrDefault("").trim()
                if (name.equals("pairPin", ignoreCase = true) && PIN_REGEX.matches(value)) {
                    return PinParseResult.Valid(value)
                }
            }
            return PinParseResult.Invalid
        }
    }
}
