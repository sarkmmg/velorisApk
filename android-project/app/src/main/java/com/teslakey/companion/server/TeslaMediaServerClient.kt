package com.teslakey.companion.server

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.data.TrustedDeviceRecord
import com.teslakey.companion.mirror.MirrorCommand
import com.teslakey.companion.mirror.MirrorProtocol
import com.teslakey.companion.telemetry.TelemetryMapper
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

sealed class PairInputResult {
    data class PairKey(val userKey: String) : PairInputResult()
    data class SixDigitCode(val code: String) : PairInputResult()
    data object Invalid : PairInputResult()
}

sealed class PairLinkResult {
    data class Success(val userKey: String, val email: String = "") : PairLinkResult()
    data class Error(val message: String) : PairLinkResult()
}

sealed class RtdbWriteResult {
    data object Success : RtdbWriteResult()
    data class Error(val message: String) : RtdbWriteResult()
}

data class AccountVehicleRecord(
    val vin: String,
    val modelId: String = "modely",
    val paintHex: String = "#E4E4E7",
    val tpmsMinBar: Double = SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR,
    val nickname: String = "",
    val updatedAt: Long = 0L
)

@Serializable
data class VehicleLocationRecord(
    val lat: Double,
    val lng: Double,
    val heading: Double? = null,
    val accuracy: Double? = null,
    val speedKmh: Double? = null,
    val updatedAt: Long = 0L,
    val source: String = "cloud"
)

@Serializable
private data class RtdbVehicleLocationBody(
    val lat: Double,
    val lng: Double,
    val heading: Int = 0,
    val accuracy: Int = 0,
    val speedKmh: Double = 0.0,
    val updatedAt: Long
)

data class TelemetryRequestRecord(
    val requestedAt: Long,
    val vin: String = "",
    val reason: String = ""
)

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

data class PendingVehicleCommand(
    val id: String,
    val command: String,
    val status: String,
    val createdAt: Long
)

data class ParsedVehicleCommands(
    val pendingFresh: List<PendingVehicleCommand>,
    val staleOrExpiredIds: List<String>
)

data class ResolvedRemoteBleCommand(
    val commandId: String,
    val args: Map<String, String> = emptyMap()
)

@Serializable
private data class RtdbCommandErrorPatchBody(
    val status: String = "error",
    val error: String,
    val updatedAt: Long
)

@Serializable
private data class RtdbEnqueueCommandBody(
    val command: String,
    val status: String = "pending",
    val sourceDeviceId: String = "",
    val createdAt: Long
)

@Serializable
private data class RtdbTelemetryRequestBody(
    val requestedAt: Long,
    val vin: String,
    val reason: String = "online_remote"
)

data class ActiveBleLinkRecord(
    val deviceId: String,
    val deviceLabel: String,
    val connected: Boolean,
    val isCarGateway: Boolean,
    val updatedAt: Long
)

@Serializable
private data class RtdbActiveBleLinkBody(
    val deviceId: String,
    val deviceLabel: String,
    val connected: Boolean,
    val isCarGateway: Boolean,
    val updatedAt: Long
)

@Serializable
private data class RtdbPairIndexBody(
    val userKey: String,
    val email: String,
    val updatedAt: Long
)

/**
 * Direct Firebase Realtime Database REST client for S3XY Drive.
 *
 * Clean strict schema under Base URL: https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia
 * - /teslamedia/_globalConfig/defaultTheme
 * - /teslamedia/_pairIndex/{6-digit-code} -> { userKey, email, updatedAt }
 * - /teslamedia/{userKey}/account/pairCode
 * - /teslamedia/{userKey}/profile -> { userKey, email, updatedAt }
 * - /teslamedia/{userKey}/settings -> { language, theme, quickControlsOrder, updatedAt }
 * - /teslamedia/{userKey}/devices/{deviceId} -> { deviceId, label, trusted, lastSeen }
 * - /teslamedia/{userKey}/vehicles/{VIN}/settings -> { model, paintColor, tpmsMinBar, updatedAt }
 * - /teslamedia/{userKey}/vehicles/{VIN}/telemetry -> real BLE telemetry via PATCH only
 * - /teslamedia/{userKey}/vehicles/{VIN}/commands -> temporary remote command queue (deleted after execution/expiry)
 */
class TeslaMediaServerClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val authTokenProvider: (forceRefresh: Boolean) -> String? = { forceRefresh ->
        fetchFirebaseAuthIdToken(forceRefresh)
    }
) {
    private val mirrorHttpClient: OkHttpClient by lazy {
        httpClient.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    internal fun rtdbUrl(path: String, authToken: String? = null): String {
        val cleanPath = path.trimStart('/')
        val base = "$RTDB_BASE_URL/$cleanPath.json"
        val token = authToken?.trim().orEmpty()
        return if (token.isNotEmpty()) {
            "$base?auth=${URLEncoder.encode(token, StandardCharsets.UTF_8.name())}"
        } else {
            base
        }
    }

    private fun resolveAuthToken(forceRefresh: Boolean): String? {
        return runCatching { authTokenProvider(forceRefresh) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun putJson(path: String, bodyJson: String): RtdbWriteResult {
        return executeWriteWithAuthRetry(path) { url ->
            Request.Builder()
                .url(url)
                .put(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build()
        }
    }

    private fun patchJson(path: String, bodyJson: String): RtdbWriteResult {
        return executeWriteWithAuthRetry(path) { url ->
            Request.Builder()
                .url(url)
                .patch(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build()
        }
    }

    private fun deletePath(path: String): RtdbWriteResult {
        return executeWriteWithAuthRetry(path) { url ->
            Request.Builder()
                .url(url)
                .delete()
                .header("Accept", "application/json")
                .build()
        }
    }

    private fun getRaw(path: String): String? {
        val initialToken = resolveAuthToken(forceRefresh = false)
        val initialRequest = Request.Builder()
            .url(rtdbUrl(path, initialToken))
            .get()
            .header("Accept", "application/json")
            .build()
        return try {
            var retryWithFreshToken = false
            val firstBody = httpClient.newCall(initialRequest).execute().use { resp ->
                if (resp.isSuccessful) {
                    return resp.body?.string()
                }
                if (resp.code == 401) {
                    retryWithFreshToken = true
                }
                null
            }
            if (retryWithFreshToken) {
                val refreshedToken = resolveAuthToken(forceRefresh = true)
                if (!refreshedToken.isNullOrEmpty() && refreshedToken != initialToken) {
                    val retryRequest = Request.Builder()
                        .url(rtdbUrl(path, refreshedToken))
                        .get()
                        .header("Accept", "application/json")
                        .build()
                    return httpClient.newCall(retryRequest).execute().use { resp ->
                        if (!resp.isSuccessful) return null
                        resp.body?.string()
                    }
                }
            }
            firstBody
        } catch (_: IOException) {
            null
        }
    }

    private fun executeWriteWithAuthRetry(
        path: String,
        requestFactory: (url: String) -> Request
    ): RtdbWriteResult {
        val initialToken = resolveAuthToken(forceRefresh = false)
        return try {
            var shouldRetry401 = false
            val firstResult = httpClient.newCall(requestFactory(rtdbUrl(path, initialToken))).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    RtdbWriteResult.Success
                } else {
                    if (response.code == 401) {
                        shouldRetry401 = true
                    }
                    RtdbWriteResult.Error(extractErrorMessage(rawBody) ?: "HTTP ${response.code}")
                }
            }
            if (shouldRetry401) {
                val refreshedToken = resolveAuthToken(forceRefresh = true)
                if (!refreshedToken.isNullOrEmpty() && refreshedToken != initialToken) {
                    return httpClient.newCall(requestFactory(rtdbUrl(path, refreshedToken))).execute().use { response ->
                        val rawBody = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            RtdbWriteResult.Success
                        } else {
                            RtdbWriteResult.Error(extractErrorMessage(rawBody) ?: "HTTP ${response.code}")
                        }
                    }
                }
            }
            firstResult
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

    suspend fun deleteGuestNamespace(guestUserKey: String): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = guestUserKey.trim()
        if (!cleanKey.startsWith("guest_") || cleanKey.length <= "guest_".length) {
            return@withContext RtdbWriteResult.Error("Refusing to delete non-guest namespace")
        }
        deletePath(encodeSegment(cleanKey))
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

    suspend fun sendCarInboxLink(userKey: String, url: String, type: String): RtdbWriteResult =
        withContext(Dispatchers.IO) {
            val cleanKey = userKey.trim()
            val cleanUrl = url.trim()
            if (cleanKey.isEmpty() || cleanKey.startsWith("guest_", ignoreCase = true) || cleanUrl.isEmpty()) {
                return@withContext RtdbWriteResult.Error("Account not linked")
            }
            val payload = kotlinx.serialization.json.buildJsonObject {
                put("url", kotlinx.serialization.json.JsonPrimitive(cleanUrl))
                put("type", kotlinx.serialization.json.JsonPrimitive(type.lowercase()))
                put("ts", kotlinx.serialization.json.JsonPrimitive(System.currentTimeMillis()))
                put("from", kotlinx.serialization.json.JsonPrimitive("S3XY Android APK"))
            }.toString()
            putJson("${encodeSegment(cleanKey)}/carInbox", payload)
        }

    suspend fun uploadVehicleTelemetry(
        userKey: String,
        vin: String,
        payload: VehicleTelemetryPayload
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Blocked telemetry upload without a valid live VIN")
        }
        if (TelemetryMapper.isPlaceholderTelemetry(payload)) {
            return@withContext RtdbWriteResult.Error("Blocked default/placeholder telemetry upload")
        }
        val bodyJson = TelemetryMapper.encodeCleanRtdbTelemetryPatchJson(payload, cleanVin)
        patchJson("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/telemetry", bodyJson)
    }

    suspend fun uploadObd2Summary(
        userKey: String,
        vin: String,
        live: com.teslakey.companion.obd2.Obd2LiveTelemetry,
        anomalies: List<com.teslakey.companion.obd2.Obd2AnomalyAlert>
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Blocked OBD2 upload without a valid live VIN")
        }
        val bodyJson = encodeObd2SummaryJson(live, anomalies)
        patchJson("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/telemetry/obd2", bodyJson)
    }

    suspend fun uploadWallConnector(
        userKey: String,
        summary: com.teslakey.companion.telemetry.WallConnectorSummary
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext RtdbWriteResult.Error("Missing userKey")
        val bodyJson = json.encodeToString(
            com.teslakey.companion.telemetry.WallConnectorSummary.serializer(),
            summary
        )
        putJson("${encodeSegment(cleanKey)}/wallConnector", bodyJson)
    }

    suspend fun uploadFleetStatus(
        userKey: String,
        connected: Boolean,
        provider: String,
        vin: String,
        region: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext RtdbWriteResult.Error("Missing userKey")
        val bodyJson = kotlinx.serialization.json.buildJsonObject {
            put("connected", kotlinx.serialization.json.JsonPrimitive(connected))
            put("provider", kotlinx.serialization.json.JsonPrimitive(provider))
            put("vin", kotlinx.serialization.json.JsonPrimitive(vin))
            put("region", kotlinx.serialization.json.JsonPrimitive(region))
            put("updatedAt", kotlinx.serialization.json.JsonPrimitive(System.currentTimeMillis()))
        }.toString()
        putJson("${encodeSegment(cleanKey)}/fleetStatus", bodyJson)
    }

    suspend fun syncVehicleSettings(
        userKey: String,
        vin: String,
        model: String,
        paintColor: String,
        tpmsMinBar: Double
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Blocked vehicle settings sync without a valid live VIN")
        }
        val body = json.encodeToString(
            RtdbVehicleSettingsBody.serializer(),
            RtdbVehicleSettingsBody(
                model = model.ifBlank { "model_y" },
                paintColor = paintColor.ifBlank { "#E4E4E7" },
                tpmsMinBar = SecurePrefsRepository.clampTpmsMinBar(tpmsMinBar),
                updatedAt = System.currentTimeMillis()
            )
        )
        putJson("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/settings", body)
    }

    suspend fun fetchAccountVehicles(userKey: String): List<AccountVehicleRecord> = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty() || cleanKey.startsWith("guest_")) {
            return@withContext emptyList()
        }
        val raw = getRaw("${encodeSegment(cleanKey)}/vehicles")
        parseAccountVehiclesJson(raw)
    }

    suspend fun uploadVehicleLocation(
        userKey: String,
        vin: String,
        location: VehicleLocationRecord
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Blocked location upload without a valid live VIN")
        }
        if (!isValidCoordinates(location.lat, location.lng)) {
            return@withContext RtdbWriteResult.Error("Blocked invalid GPS coordinates")
        }
        val body = json.encodeToString(
            RtdbVehicleLocationBody.serializer(),
            RtdbVehicleLocationBody(
                lat = location.lat,
                lng = location.lng,
                heading = location.heading?.let { kotlin.math.round(it).toInt().mod(360) } ?: 0,
                accuracy = location.accuracy?.let { kotlin.math.round(it).toInt().coerceAtLeast(1) } ?: 10,
                speedKmh = location.speedKmh?.takeIf { it.isFinite() && it >= 0.0 }?.let { kotlin.math.round(it * 10.0) / 10.0 } ?: 0.0,
                updatedAt = location.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        )
        putJson("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/location", body)
    }

    /**
     * Uploads Car Gateway GPS coordinates (lat, lng, heading, speedKmh, accuracy, updatedAt)
     * to BOTH `/teslamedia/{userKey}/vehicles/{VIN}/location` and `/teslamedia/{userKey}/location`.
     */
    suspend fun uploadGatewayLocation(
        userKey: String,
        vin: String,
        location: VehicleLocationRecord
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing userKey for gateway location upload")
        }
        if (!isValidCoordinates(location.lat, location.lng)) {
            return@withContext RtdbWriteResult.Error("Blocked invalid GPS coordinates")
        }
        val body = json.encodeToString(
            RtdbVehicleLocationBody.serializer(),
            RtdbVehicleLocationBody(
                lat = location.lat,
                lng = location.lng,
                heading = location.heading?.let { kotlin.math.round(it).toInt().mod(360) } ?: 0,
                accuracy = location.accuracy?.let { kotlin.math.round(it).toInt().coerceAtLeast(1) } ?: 10,
                speedKmh = location.speedKmh?.takeIf { it.isFinite() && it >= 0.0 }?.let { kotlin.math.round(it * 10.0) / 10.0 } ?: 0.0,
                updatedAt = location.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
            )
        )
        val rootResult = putJson("${encodeSegment(cleanKey)}/location", body)
        val vehicleResult = if (SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            putJson("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/location", body)
        } else {
            RtdbWriteResult.Success
        }
        when {
            vehicleResult is RtdbWriteResult.Error -> vehicleResult
            rootResult is RtdbWriteResult.Error -> rootResult
            else -> RtdbWriteResult.Success
        }
    }

    suspend fun fetchTelemetryRequest(userKey: String): TelemetryRequestRecord? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext null
        val raw = getRaw("${encodeSegment(cleanKey)}/telemetryRequest")
        parseTelemetryRequestJson(raw)
    }

    suspend fun deleteTelemetryRequest(userKey: String): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing userKey for telemetryRequest delete")
        }
        deletePath("${encodeSegment(cleanKey)}/telemetryRequest")
    }

    /**
     * Reads live vehicle GPS from primary `/teslamedia/{userKey}/vehicles/{VIN}/location`
     * and falls back to `/teslamedia/{userKey}/location` when primary is missing or stale.
     */
    suspend fun fetchVehicleLocation(
        userKey: String,
        vin: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VehicleLocationRecord? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext null

        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        val primary = if (SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            parseVehicleLocationJson(
                getRaw("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/location"),
                defaultSource = "cloud"
            )
        } else {
            null
        }

        if (primary != null && primary.updatedAt > 0L && (nowEpochMs - primary.updatedAt) <= PRIMARY_LOCATION_FRESH_MS) {
            return@withContext primary
        }

        val fallback = parseVehicleLocationJson(
            getRaw("${encodeSegment(cleanKey)}/location"),
            defaultSource = "cloud"
        )

        when {
            primary == null -> fallback
            fallback == null -> primary
            fallback.updatedAt > primary.updatedAt -> fallback
            else -> primary
        }
    }

    suspend fun fetchVehicleCommands(
        userKey: String,
        vin: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): ParsedVehicleCommands = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (userKey.isBlank() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext ParsedVehicleCommands(emptyList(), emptyList())
        }
        val raw = getRaw("${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/commands")
        parseVehicleCommandsJson(raw, nowEpochMs = nowEpochMs)
    }

    suspend fun fetchPendingVehicleCommands(
        userKey: String,
        vin: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<PendingVehicleCommand> = fetchVehicleCommands(userKey, vin, nowEpochMs).pendingFresh

    suspend fun deleteVehicleCommand(
        userKey: String,
        vin: String,
        commandId: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        val cleanCmdId = commandId.trim()
        if (userKey.isBlank() || cleanVin.isEmpty() || cleanCmdId.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing command path parameters")
        }
        deletePath("${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/commands/${encodeSegment(cleanCmdId)}")
    }

    suspend fun markVehicleCommandError(
        userKey: String,
        vin: String,
        commandId: String,
        errorMessage: String,
        updatedAt: Long = System.currentTimeMillis()
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        val cleanCmdId = commandId.trim()
        if (userKey.isBlank() || cleanVin.isEmpty() || cleanCmdId.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing command path parameters")
        }
        val body = json.encodeToString(
            RtdbCommandErrorPatchBody.serializer(),
            RtdbCommandErrorPatchBody(
                status = "error",
                error = errorMessage.take(200),
                updatedAt = updatedAt
            )
        )
        patchJson(
            "${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/commands/${encodeSegment(cleanCmdId)}",
            body
        )
    }

    suspend fun fetchActiveBleLink(
        userKey: String,
        vin: String
    ): ActiveBleLinkRecord? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext null
        }
        val raw = getRaw("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/activeBleLink")
        parseActiveBleLinkJson(raw)
    }

    suspend fun publishActiveBleLink(
        userKey: String,
        vin: String,
        deviceId: String,
        deviceLabel: String,
        connected: Boolean,
        isCarGateway: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Missing userKey or valid VIN for activeBleLink")
        }
        val body = json.encodeToString(
            RtdbActiveBleLinkBody.serializer(),
            RtdbActiveBleLinkBody(
                deviceId = deviceId.trim(),
                deviceLabel = deviceLabel.trim().ifBlank { "Android" },
                connected = connected,
                isCarGateway = isCarGateway,
                updatedAt = updatedAt
            )
        )
        putJson("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/activeBleLink", body)
    }

    suspend fun fetchVehicleTelemetry(
        userKey: String,
        vin: String
    ): VehicleTelemetryPayload? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext null
        }
        val raw = getRaw("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/telemetry")
        parseVehicleTelemetryJson(raw, fallbackVin = cleanVin)
    }

    suspend fun saveDiagnosticsHistory(
        userKey: String,
        vin: String,
        historyJson: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Missing userKey or valid VIN")
        }
        putJson(
            "${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/diagnosticsHistory",
            historyJson
        )
    }

    suspend fun fetchDiagnosticsHistory(
        userKey: String,
        vin: String
    ): String? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext null
        }
        getRaw("${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/diagnosticsHistory")
    }

    suspend fun publishWebRtcOffer(
        userKey: String,
        offerJson: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext RtdbWriteResult.Error("Missing userKey")
        putJson("${encodeSegment(cleanKey)}/webrtcLive/offer", offerJson)
    }

    suspend fun fetchWebRtcAnswer(
        userKey: String
    ): String? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext null
        getRaw("${encodeSegment(cleanKey)}/webrtcLive/answer")
    }

    suspend fun clearWebRtcPhoneIce(
        userKey: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext RtdbWriteResult.Error("Missing userKey")
        deletePath("${encodeSegment(cleanKey)}/webrtcLive/ice/phone")
    }

    suspend fun publishWebRtcPhoneIce(
        userKey: String,
        candidateKey: String,
        candidateJson: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanCand = candidateKey.trim()
        if (cleanKey.isEmpty() || cleanCand.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing userKey or candidateKey")
        }
        putJson("${encodeSegment(cleanKey)}/webrtcLive/ice/phone/${encodeSegment(cleanCand)}", candidateJson)
    }

    suspend fun fetchWebRtcCarIce(
        userKey: String
    ): String? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext null
        getRaw("${encodeSegment(cleanKey)}/webrtcLive/ice/car")
    }

    suspend fun enqueueVehicleCommand(
        userKey: String,
        vin: String,
        command: String,
        sourceDeviceId: String,
        createdAt: Long = System.currentTimeMillis()
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        val cleanCmd = command.trim()
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin) || cleanCmd.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing userKey, valid VIN, or command")
        }
        val randSuffix = java.util.UUID.randomUUID().toString().replace("-", "").take(6)
        val entryId = "app_${createdAt}_$randSuffix"
        val body = json.encodeToString(
            RtdbEnqueueCommandBody.serializer(),
            RtdbEnqueueCommandBody(
                command = cleanCmd,
                status = "pending",
                sourceDeviceId = sourceDeviceId.trim(),
                createdAt = createdAt
            )
        )
        putJson(
            "${encodeSegment(cleanKey)}/vehicles/${encodeSegment(cleanVin)}/commands/${encodeSegment(entryId)}",
            body
        )
    }

    suspend fun sendTelemetryRequest(
        userKey: String,
        vin: String,
        reason: String = "online_remote",
        requestedAt: Long = System.currentTimeMillis()
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (cleanKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) {
            return@withContext RtdbWriteResult.Error("Missing userKey or valid VIN for telemetryRequest")
        }
        val body = json.encodeToString(
            RtdbTelemetryRequestBody.serializer(),
            RtdbTelemetryRequestBody(
                requestedAt = requestedAt,
                vin = cleanVin,
                reason = reason
            )
        )
        putJson("${encodeSegment(cleanKey)}/telemetryRequest", body)
    }

    suspend fun updateMirrorState(
        userKey: String,
        active: Boolean,
        width: Int? = null,
        height: Int? = null,
        updatedAt: Long = System.currentTimeMillis(),
        deviceId: String? = null,
        token: String? = null
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing userKey for mirrorState update")
        }
        val body = MirrorProtocol.encodeMirrorStateJson(
            active = active,
            width = width,
            height = height,
            updatedAt = updatedAt,
            deviceId = deviceId,
            token = if (active) token else null
        )
        putJson("${encodeSegment(cleanKey)}/mirrorState", body)
    }

    suspend fun fetchMirrorCommand(userKey: String): MirrorCommand? = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext null
        val raw = getRaw("${encodeSegment(cleanKey)}/mirrorCommand")
        MirrorProtocol.parseMirrorCommandJson(raw)
    }

    suspend fun deleteMirrorCommand(userKey: String): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing userKey for mirrorCommand delete")
        }
        deletePath("${encodeSegment(cleanKey)}/mirrorCommand")
    }

    suspend fun postMirrorFrame(
        userKey: String,
        width: Int,
        height: Int,
        jpegBytes: ByteArray,
        serverBase: String = SERVER_BASE,
        mirrorToken: String = ""
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty() || width <= 0 || height <= 0 || jpegBytes.isEmpty()) return@withContext false
        val url = MirrorProtocol.buildMirrorFrameUrl(cleanKey, width, height, serverBase)
        val reqBuilder = Request.Builder()
            .url(url)
            .post(jpegBytes.toRequestBody(JPEG_MEDIA_TYPE))
            .header("Content-Type", "image/jpeg")
        val cleanToken = mirrorToken.trim()
        if (cleanToken.isNotEmpty()) {
            reqBuilder.header("X-Mirror-Token", cleanToken)
        }
        runCatching {
            mirrorHttpClient.newCall(reqBuilder.build()).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun postMirrorStop(
        userKey: String,
        serverBase: String = SERVER_BASE,
        mirrorToken: String = ""
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty()) return@withContext false
        val url = MirrorProtocol.buildMirrorStopUrl(cleanKey, serverBase)
        val reqBuilder = Request.Builder()
            .url(url)
            .post(ByteArray(0).toRequestBody(null))
        val cleanToken = mirrorToken.trim()
        if (cleanToken.isNotEmpty()) {
            reqBuilder.header("X-Mirror-Token", cleanToken)
        }
        runCatching {
            mirrorHttpClient.newCall(reqBuilder.build()).execute().use { resp -> resp.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun syncPairIndexAndAccountCode(
        userKey: String,
        email: String
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanKey = userKey.trim()
        if (cleanKey.isEmpty() || cleanKey.startsWith("guest_")) {
            return@withContext RtdbWriteResult.Error("Guest namespace cannot publish pair code")
        }
        val pairCode = computePairCode(cleanKey)
        val now = System.currentTimeMillis()
        val indexBody = json.encodeToString(
            RtdbPairIndexBody.serializer(),
            RtdbPairIndexBody(
                userKey = cleanKey,
                email = email.trim(),
                updatedAt = now
            )
        )
        val indexRes = putJson("_pairIndex/$pairCode", indexBody)
        val accountRes = putJson("${encodeSegment(cleanKey)}/account/pairCode", "\"$pairCode\"")
        when {
            indexRes is RtdbWriteResult.Error -> indexRes
            accountRes is RtdbWriteResult.Error -> accountRes
            else -> RtdbWriteResult.Success
        }
    }

    suspend fun lookupPairCode(code: String): PairLinkResult = withContext(Dispatchers.IO) {
        val cleanCode = code.trim()
        if (!SIX_DIGIT_CODE_REGEX.matches(cleanCode)) {
            return@withContext PairLinkResult.Error("Enter a valid 6-digit code")
        }
        val raw = getRaw("_pairIndex/$cleanCode")
        if (raw.isNullOrBlank() || raw.trim() == "null") {
            return@withContext PairLinkResult.Error("Code $cleanCode was not found")
        }
        val obj: JsonObject = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return@withContext PairLinkResult.Error("Invalid pair index record")
        val targetUserKey = obj["userKey"]?.jsonPrimitive?.content?.trim().orEmpty()
        val targetEmail = obj["email"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (targetUserKey.isBlank() || targetUserKey.startsWith("guest_")) {
            return@withContext PairLinkResult.Error("Code $cleanCode does not map to an account")
        }
        PairLinkResult.Success(userKey = targetUserKey, email = targetEmail)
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
        const val PENDING_COMMAND_MAX_AGE_MS = 60_000L
        const val ACTIVE_BLE_LINK_FRESH_MS = 45_000L
        private const val MAX_FUTURE_CLOCK_SKEW_MS = 60_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()
        private val SIX_DIGIT_CODE_REGEX = Regex("^\\d{6}$")
        private val parserJson = Json { ignoreUnknownKeys = true }

        fun encodeObd2SummaryJson(
            live: com.teslakey.companion.obd2.Obd2LiveTelemetry,
            anomalies: List<com.teslakey.companion.obd2.Obd2AnomalyAlert>,
            nowMs: Long = System.currentTimeMillis()
        ): String {
            return buildJsonObject {
                live.realSohPct?.let { put("realSohPct", kotlin.math.round(it * 10.0) / 10.0) }
                live.nominalFullPackKwh?.let { put("nominalFullPackKwh", kotlin.math.round(it * 10.0) / 10.0) }
                live.nominalRemainingKwh?.let { put("nominalRemainingKwh", kotlin.math.round(it * 10.0) / 10.0) }
                live.energyBufferKwh?.let { put("energyBufferKwh", kotlin.math.round(it * 10.0) / 10.0) }
                live.packVoltageV?.let { put("packVoltageV", kotlin.math.round(it * 10.0) / 10.0) }
                live.packCurrentA?.let { put("packCurrentA", kotlin.math.round(it * 10.0) / 10.0) }
                if (live.packVoltageV != null && live.packCurrentA != null) {
                    val hvPowerKw = (live.packVoltageV * live.packCurrentA) / 1000.0
                    put("hvPowerKw", kotlin.math.round(hvPowerKw * 10.0) / 10.0)
                }
                live.cellMinV?.let { put("cellMinV", kotlin.math.round(it * 1000.0) / 1000.0) }
                live.cellMaxV?.let { put("cellMaxV", kotlin.math.round(it * 1000.0) / 1000.0) }
                live.cellImbalanceMv?.let { put("cellImbalanceMv", it) }
                live.minVoltageBrick?.let { put("minVoltageBrick", it) }
                live.maxVoltageBrick?.let { put("maxVoltageBrick", it) }
                live.cellMinTempC?.let { put("cellMinTempC", kotlin.math.round(it * 10.0) / 10.0) }
                live.cellMaxTempC?.let { put("cellMaxTempC", kotlin.math.round(it * 10.0) / 10.0) }
                live.aux12vVoltage?.let { put("aux12vVoltage", kotlin.math.round(it * 100.0) / 100.0) }
                if (live.brickVoltages.isNotEmpty()) put("brickCount", live.brickVoltages.size)
                put("anomalyCount", anomalies.size)
                anomalies.firstOrNull()?.let { put("topAnomaly", it.titleKa) }
                put("updatedAt", nowMs)
            }.toString()
        }

        fun parseActiveBleLinkJson(rawJson: String?): ActiveBleLinkRecord? {
            if (rawJson.isNullOrBlank() || rawJson.trim() == "null") return null
            val obj = runCatching { parserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val deviceId = obj["deviceId"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (deviceId.isEmpty()) return null
            val deviceLabel = obj["deviceLabel"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotEmpty() } ?: deviceId
            val connected = obj["connected"]?.jsonPrimitive?.booleanOrNull ?: false
            val isCarGateway = obj["isCarGateway"]?.jsonPrimitive?.booleanOrNull ?: false
            val updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L
            return ActiveBleLinkRecord(
                deviceId = deviceId,
                deviceLabel = deviceLabel,
                connected = connected,
                isCarGateway = isCarGateway,
                updatedAt = updatedAt
            )
        }

        /**
         * Car Bridge arbitration rule:
         * A Car Bridge phone executes online commands / periodic telemetry ONLY when no other
         * non-bridge device currently holds a fresh active BLE connection to the vehicle.
         */
        fun shouldCarBridgeExecuteOnlineCommands(
            activeLink: ActiveBleLinkRecord?,
            localDeviceId: String,
            nowEpochMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = ACTIVE_BLE_LINK_FRESH_MS
        ): Boolean {
            if (activeLink == null || !activeLink.connected) return true
            if (activeLink.isCarGateway) return true
            if (activeLink.deviceId.isBlank() || activeLink.deviceId == localDeviceId) return true
            if (activeLink.updatedAt <= 0L) return true
            val ageMs = nowEpochMs - activeLink.updatedAt
            if (ageMs > maxAgeMs || ageMs < -MAX_FUTURE_CLOCK_SKEW_MS) return true
            return false
        }

        fun isActiveBleLinkFresh(
            activeLink: ActiveBleLinkRecord?,
            nowEpochMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = ACTIVE_BLE_LINK_FRESH_MS
        ): Boolean {
            if (activeLink == null || !activeLink.connected || activeLink.updatedAt <= 0L) return false
            val ageMs = nowEpochMs - activeLink.updatedAt
            return ageMs in -MAX_FUTURE_CLOCK_SKEW_MS..maxAgeMs
        }

        fun parseVehicleTelemetryJson(
            rawJson: String?,
            fallbackVin: String = ""
        ): VehicleTelemetryPayload? {
            if (rawJson.isNullOrBlank() || rawJson.trim() == "null") return null
            val obj = runCatching { parserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val chargingObj = obj["charging"]?.let { runCatching { it.jsonObject }.getOrNull() }
            val tiresObj = obj["tires"]?.let { runCatching { it.jsonObject }.getOrNull() }
            val charging = chargingObj?.let { ch ->
                com.teslakey.companion.telemetry.ChargingTelemetry(
                    state = ch["state"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" },
                    powerKw = ch["powerKw"]?.jsonPrimitive?.doubleOrNull,
                    minutesToFull = ch["minutesToFull"]?.jsonPrimitive?.longOrNull?.toInt(),
                    limit = ch["limit"]?.jsonPrimitive?.longOrNull?.toInt(),
                    amps = ch["amps"]?.jsonPrimitive?.longOrNull?.toInt(),
                    voltage = ch["voltage"]?.jsonPrimitive?.longOrNull?.toInt(),
                    energyAddedKwh = ch["energyAddedKwh"]?.jsonPrimitive?.doubleOrNull
                )
            }
            val tires = tiresObj?.let { t ->
                val fl = t["fl"]?.jsonPrimitive?.doubleOrNull
                val fr = t["fr"]?.jsonPrimitive?.doubleOrNull
                val rl = t["rl"]?.jsonPrimitive?.doubleOrNull
                val rr = t["rr"]?.jsonPrimitive?.doubleOrNull
                if (fl != null || fr != null || rl != null || rr != null) {
                    com.teslakey.companion.telemetry.TirePressuresBar(fl = fl, fr = fr, rl = rl, rr = rr)
                } else {
                    null
                }
            }
            val vin = obj["vin"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotEmpty() && it != "null" }
                ?: fallbackVin.takeIf { it.isNotBlank() }
            val payload = VehicleTelemetryPayload(
                vin = vin,
                gear = obj["gear"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" } ?: "P",
                speed = obj["speed"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                battery = obj["battery"]?.jsonPrimitive?.longOrNull?.toInt(),
                rangeKm = obj["rangeKm"]?.jsonPrimitive?.longOrNull?.toInt(),
                odometerKm = obj["odometerKm"]?.jsonPrimitive?.longOrNull?.toInt(),
                charging = charging,
                insideTemp = obj["insideTemp"]?.jsonPrimitive?.doubleOrNull,
                outsideTemp = obj["outsideTemp"]?.jsonPrimitive?.doubleOrNull,
                targetTemp = obj["targetTemp"]?.jsonPrimitive?.doubleOrNull,
                climateOn = obj["climateOn"]?.jsonPrimitive?.booleanOrNull,
                locked = obj["locked"]?.jsonPrimitive?.booleanOrNull,
                sentry = obj["sentry"]?.jsonPrimitive?.booleanOrNull,
                frunkOpen = obj["frunkOpen"]?.jsonPrimitive?.booleanOrNull,
                trunkOpen = obj["trunkOpen"]?.jsonPrimitive?.booleanOrNull,
                chargePortOpen = obj["chargePortOpen"]?.jsonPrimitive?.booleanOrNull,
                windowsOpen = obj["windowsOpen"]?.jsonPrimitive?.booleanOrNull,
                asleep = obj["asleep"]?.jsonPrimitive?.booleanOrNull,
                tires = tires,
                software = obj["software"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() && it != "null" },
                updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull
                    ?: obj["timestamp"]?.jsonPrimitive?.longOrNull
            )
            return if (TelemetryMapper.isPlaceholderTelemetry(payload)) null else payload
        }

        fun parseVehicleCommandsJson(
            rawJson: String?,
            nowEpochMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = PENDING_COMMAND_MAX_AGE_MS
        ): ParsedVehicleCommands {
            if (rawJson.isNullOrBlank() || rawJson.trim() == "null") {
                return ParsedVehicleCommands(emptyList(), emptyList())
            }
            val rootObj = runCatching { parserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return ParsedVehicleCommands(emptyList(), emptyList())

            val pendingFresh = mutableListOf<PendingVehicleCommand>()
            val staleOrExpiredIds = mutableListOf<String>()

            for ((entryKey, element) in rootObj.entries) {
                val obj = runCatching { element.jsonObject }.getOrNull()
                if (obj == null) {
                    staleOrExpiredIds += entryKey
                    continue
                }
                val status = obj["status"]?.jsonPrimitive?.content?.trim().orEmpty()
                val command = obj["command"]?.jsonPrimitive?.content?.trim().orEmpty()
                val createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: 0L
                val updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: createdAt
                val ageMs = if (createdAt > 0L) nowEpochMs - createdAt else Long.MAX_VALUE

                if (status.equals("pending", ignoreCase = true)) {
                    if (command.isEmpty() || createdAt <= 0L || ageMs > maxAgeMs) {
                        staleOrExpiredIds += entryKey
                    } else if (ageMs >= -MAX_FUTURE_CLOCK_SKEW_MS) {
                        pendingFresh += PendingVehicleCommand(
                            id = entryKey,
                            command = command,
                            status = status,
                            createdAt = createdAt
                        )
                    }
                } else {
                    // Clean up completed, legacy "sent", or aged-out "error" entries (> 60s)
                    val finishedAgeMs = if (updatedAt > 0L) nowEpochMs - updatedAt else Long.MAX_VALUE
                    if (status.equals("executed", ignoreCase = true) ||
                        status.equals("sent", ignoreCase = true) ||
                        finishedAgeMs > maxAgeMs
                    ) {
                        staleOrExpiredIds += entryKey
                    }
                }
            }

            return ParsedVehicleCommands(
                pendingFresh = pendingFresh.sortedBy { it.createdAt },
                staleOrExpiredIds = staleOrExpiredIds
            )
        }

        fun parsePendingCommandsJson(
            rawJson: String?,
            nowEpochMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = PENDING_COMMAND_MAX_AGE_MS
        ): List<PendingVehicleCommand> = parseVehicleCommandsJson(rawJson, nowEpochMs, maxAgeMs).pendingFresh

        fun parseAccountVehiclesJson(rawJson: String?): List<AccountVehicleRecord> {
            if (rawJson.isNullOrBlank() || rawJson.trim() == "null") {
                return emptyList()
            }
            val rootObj = runCatching { parserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return emptyList()

            val vehicles = mutableListOf<AccountVehicleRecord>()
            for ((rawVinKey, element) in rootObj.entries) {
                val cleanVin = SecurePrefsRepository.sanitizeVinKey(rawVinKey)
                if (!SecurePrefsRepository.isAllowedLiveVin(cleanVin)) continue

                val vehicleObj = runCatching { element.jsonObject }.getOrNull()
                val settingsObj = vehicleObj?.get("settings")?.let {
                    runCatching { it.jsonObject }.getOrNull()
                }
                val telemetryObj = vehicleObj?.get("telemetry")?.let {
                    runCatching { it.jsonObject }.getOrNull()
                }

                val rawModel = settingsObj?.get("model")?.jsonPrimitive?.content?.trim().orEmpty()
                val normalizedModel = normalizeModelId(rawModel)
                val paintHex = settingsObj?.get("paintColor")?.jsonPrimitive?.content?.trim()
                    ?.takeIf { it.startsWith("#") && it.length in 4..9 }
                    ?: "#E4E4E7"
                val tpmsMinBar = settingsObj?.get("tpmsMinBar")?.jsonPrimitive?.doubleOrNull
                    ?.let { SecurePrefsRepository.clampTpmsMinBar(it) }
                    ?: SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR
                val nickname = settingsObj?.get("nickname")?.jsonPrimitive?.content?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: settingsObj?.get("name")?.jsonPrimitive?.content?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    ?: vehicleObj?.get("nickname")?.jsonPrimitive?.content?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    ?: ""
                val updatedAt = maxOf(
                    settingsObj?.get("updatedAt")?.jsonPrimitive?.longOrNull ?: 0L,
                    telemetryObj?.get("timestamp")?.jsonPrimitive?.longOrNull ?: 0L
                )

                vehicles += AccountVehicleRecord(
                    vin = cleanVin,
                    modelId = normalizedModel,
                    paintHex = paintHex,
                    tpmsMinBar = tpmsMinBar,
                    nickname = nickname,
                    updatedAt = updatedAt
                )
            }
            return vehicles
                .distinctBy { it.vin }
                .sortedByDescending { it.updatedAt }
        }

        private const val PRIMARY_LOCATION_FRESH_MS = 60_000L

        fun isValidCoordinates(lat: Double, lng: Double): Boolean {
            if (!lat.isFinite() || !lng.isFinite()) return false
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return false
            if (kotlin.math.abs(lat) < 0.0001 && kotlin.math.abs(lng) < 0.0001) return false
            return true
        }

        fun parseVehicleLocationJson(
            rawJson: String?,
            defaultSource: String = "cloud"
        ): VehicleLocationRecord? {
            if (rawJson.isNullOrBlank() || rawJson.trim() == "null") return null
            val obj = runCatching { parserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return null
            val lat = obj["lat"]?.jsonPrimitive?.doubleOrNull
                ?: obj["latitude"]?.jsonPrimitive?.doubleOrNull
                ?: return null
            val lng = obj["lng"]?.jsonPrimitive?.doubleOrNull
                ?: obj["lon"]?.jsonPrimitive?.doubleOrNull
                ?: obj["longitude"]?.jsonPrimitive?.doubleOrNull
                ?: return null
            if (!isValidCoordinates(lat, lng)) return null

            val heading = obj["heading"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() }
            val accuracy = obj["accuracy"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 }
            val speedKmh = obj["speedKmh"]?.jsonPrimitive?.doubleOrNull?.takeIf { it.isFinite() && it >= 0.0 }
            val updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull
                ?: obj["timestamp"]?.jsonPrimitive?.longOrNull
                ?: 0L
            val source = obj["source"]?.jsonPrimitive?.content?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: defaultSource

            return VehicleLocationRecord(
                lat = lat,
                lng = lng,
                heading = heading,
                accuracy = accuracy,
                speedKmh = speedKmh,
                updatedAt = updatedAt,
                source = source
            )
        }

        fun parseTelemetryRequestJson(rawJson: String?): TelemetryRequestRecord? {
            if (rawJson.isNullOrBlank()) return null
            val trimmed = rawJson.trim()
            if (trimmed == "null" || trimmed == "false") return null
            // Support direct epoch timestamp number written to /telemetryRequest
            trimmed.toLongOrNull()?.let { ts ->
                return if (ts > 0L) TelemetryRequestRecord(requestedAt = ts) else null
            }
            if (trimmed == "true") {
                return TelemetryRequestRecord(requestedAt = System.currentTimeMillis())
            }
            val obj = runCatching { parserJson.parseToJsonElement(trimmed).jsonObject }.getOrNull()
                ?: return null
            val requestedAt = obj["requestedAt"]?.jsonPrimitive?.longOrNull
                ?: obj["timestamp"]?.jsonPrimitive?.longOrNull
                ?: obj["createdAt"]?.jsonPrimitive?.longOrNull
                ?: 0L
            val vin = obj["vin"]?.jsonPrimitive?.content?.trim().orEmpty()
            val reason = obj["reason"]?.jsonPrimitive?.content?.trim().orEmpty()
            if (requestedAt <= 0L && vin.isEmpty() && reason.isEmpty()) return null
            return TelemetryRequestRecord(
                requestedAt = requestedAt,
                vin = vin,
                reason = reason
            )
        }

        private fun normalizeModelId(raw: String): String = when (raw.lowercase(java.util.Locale.US).replace("-", "_")) {
            "model_y", "modely" -> "modely"
            "model_y_juniper", "modely_juniper", "juniper" -> "modely_juniper"
            "model_3", "model3" -> "model3"
            "model_s", "models" -> "models"
            "model_x", "modelx" -> "modelx"
            "cybertruck" -> "cybertruck"
            "roadster" -> "roadster"
            else -> ""
        }

        fun bleCommandToRemoteCommand(
            commandId: String,
            args: Map<String, String> = emptyMap()
        ): String? {
            val clean = commandId.trim().lowercase(java.util.Locale.US)
            if (clean.isEmpty()) return null
            return when (clean) {
                "lock" -> "lock"
                "unlock" -> "unlock"
                "trunk-open" -> "trunk_open"
                "trunk-close" -> "trunk_close"
                "frunk-open" -> "open_frunk"
                "climate-on" -> "climate_on"
                "climate-off" -> "climate_off"
                "climate-set-temp" -> {
                    val temp = args["TEMP"] ?: args["DRIVER_TEMP"] ?: "21.0"
                    "climate_set_temp:$temp"
                }
                "preconditioning-max", "climate-defrost" -> "climate_defrost:${args["STATE"] ?: "on"}"
                "climate-keeper" -> "climate_keeper:${args["MODE"] ?: "on"}"
                "bioweapon-mode" -> "bioweapon:${args["STATE"] ?: "on"}"
                "steering-wheel-heater" -> "wheel_heater:${args["STATE"] ?: "on"}"
                "seat-heater" -> "seat_heater:${args["SEAT"] ?: "front-left"}:${args["LEVEL"] ?: "low"}"
                "charge-port-open" -> "charge_port_open"
                "charge-port-close" -> "charge_port_close"
                "charge-port-heater" -> "port_heater:${args["STATE"] ?: "on"}"
                "charging-start" -> "charging_start"
                "charging-stop" -> "charging_stop"
                "charging-set-limit" -> {
                    val pct = args["PERCENT"] ?: args["LIMIT"] ?: "80"
                    "charging_set_limit:$pct"
                }
                "charging-set-amps" -> {
                    val amps = args["AMPS"] ?: "16"
                    "charging_set_amps:$amps"
                }
                "sentry-mode" -> "sentry:${args["STATE"] ?: "on"}"
                "windows-vent" -> "windows_vent"
                "windows-close" -> "windows_close"
                "mirrors-fold" -> "mirrors_fold"
                "mirrors-unfold" -> "mirrors_unfold"
                "wake" -> "wake"
                "flash-lights" -> "flash_lights"
                "honk", "honk-horn" -> "honk"
                "drive", "remote-start" -> "remote_start"
                "refresh_telemetry" -> "refresh_telemetry"
                else -> {
                    if (args.isEmpty()) {
                        "ble:$clean"
                    } else {
                        val qs = args.entries.joinToString("&") { (k, v) ->
                            "${URLEncoder.encode(k, StandardCharsets.UTF_8.name())}=${URLEncoder.encode(v, StandardCharsets.UTF_8.name())}"
                        }
                        "ble:$clean?$qs"
                    }
                }
            }
        }

        fun resolveRemoteBleCommand(
            remoteCommand: String,
            isLocked: Boolean,
            isClimateOn: Boolean,
            isTrunkOpen: Boolean,
            isChargePortOpen: Boolean,
            isSentryOn: Boolean = false
        ): ResolvedRemoteBleCommand? {
            val rawTrimmed = remoteCommand.trim()
            val normalized = rawTrimmed.lowercase(java.util.Locale.US)
            if (normalized.isEmpty()) return null
            if (normalized.startsWith("climate_set_temp:")) {
                val temp = normalized.substringAfter(':').trim()
                if (temp.isNotEmpty()) {
                    return ResolvedRemoteBleCommand(
                        commandId = "climate-set-temp",
                        args = mapOf("TEMP" to temp, "PASSENGER_TEMP" to temp)
                    )
                }
            }
            if (normalized.startsWith("climate_defrost:")) {
                return ResolvedRemoteBleCommand("preconditioning-max", mapOf("STATE" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("climate_keeper:")) {
                val mode = normalized.substringAfter(':').let { if (it == "keep") "on" else it }
                return ResolvedRemoteBleCommand("climate-keeper", mapOf("MODE" to mode))
            }
            if (normalized.startsWith("bioweapon:")) {
                return ResolvedRemoteBleCommand("bioweapon-mode", mapOf("STATE" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("wheel_heater:")) {
                return ResolvedRemoteBleCommand("steering-wheel-heater", mapOf("STATE" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("seat_heater:")) {
                val parts = normalized.split(':')
                if (parts.size >= 3) {
                    val lvl = when (parts[2]) {
                        "0" -> "off"
                        "1" -> "low"
                        "2" -> "medium"
                        "3" -> "high"
                        else -> parts[2]
                    }
                    return ResolvedRemoteBleCommand("seat-heater", mapOf("SEAT" to parts[1], "LEVEL" to lvl))
                }
            }
            if (normalized.startsWith("port_heater:")) {
                return ResolvedRemoteBleCommand("charge-port-heater", mapOf("STATE" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("charging_set_limit:")) {
                return ResolvedRemoteBleCommand("charging-set-limit", mapOf("PERCENT" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("charging_set_amps:")) {
                return ResolvedRemoteBleCommand("charging-set-amps", mapOf("AMPS" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("sentry:")) {
                return ResolvedRemoteBleCommand("sentry-mode", mapOf("STATE" to normalized.substringAfter(':')))
            }
            if (normalized.startsWith("ble:")) {
                val rawBlePayload = rawTrimmed.substringAfter(':').trim()
                if (rawBlePayload.isNotEmpty()) {
                    val qIdx = rawBlePayload.indexOf('?')
                    if (qIdx < 0) {
                        return ResolvedRemoteBleCommand(rawBlePayload.lowercase(java.util.Locale.US))
                    }
                    val cmdId = rawBlePayload.substring(0, qIdx).trim().lowercase(java.util.Locale.US)
                    val query = rawBlePayload.substring(qIdx + 1)
                    val parsedArgs = linkedMapOf<String, String>()
                    query.split('&').forEach { pair ->
                        val eq = pair.indexOf('=')
                        if (eq > 0) {
                            val k = runCatching { java.net.URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8.name()) }.getOrDefault("")
                            val v = runCatching { java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name()) }.getOrDefault("")
                            if (k.isNotBlank()) parsedArgs[k] = v
                        }
                    }
                    if (cmdId.isNotEmpty()) return ResolvedRemoteBleCommand(cmdId, parsedArgs)
                }
            }
            return when (normalized) {
                "toggle_lock" -> ResolvedRemoteBleCommand(if (isLocked) "unlock" else "lock")
                "lock" -> ResolvedRemoteBleCommand("lock")
                "unlock" -> ResolvedRemoteBleCommand("unlock")
                "toggle_climate" -> ResolvedRemoteBleCommand(if (isClimateOn) "climate-off" else "climate-on")
                "climate_on" -> ResolvedRemoteBleCommand("climate-on")
                "climate_off" -> ResolvedRemoteBleCommand("climate-off")
                "open_frunk" -> ResolvedRemoteBleCommand("frunk-open")
                "trunk_open" -> ResolvedRemoteBleCommand("trunk-open")
                "trunk_close" -> ResolvedRemoteBleCommand("trunk-close")
                "toggle_trunk" -> ResolvedRemoteBleCommand(if (isTrunkOpen) "trunk-close" else "trunk-open")
                "charge_port_open" -> ResolvedRemoteBleCommand("charge-port-open")
                "charge_port_close" -> ResolvedRemoteBleCommand("charge-port-close")
                "toggle_charge_port" -> ResolvedRemoteBleCommand(if (isChargePortOpen) "charge-port-close" else "charge-port-open")
                "charging_start" -> ResolvedRemoteBleCommand("charging-start")
                "charging_stop" -> ResolvedRemoteBleCommand("charging-stop")
                "windows_vent" -> ResolvedRemoteBleCommand("windows-vent")
                "windows_close" -> ResolvedRemoteBleCommand("windows-close")
                "mirrors_fold" -> ResolvedRemoteBleCommand("mirrors-fold")
                "mirrors_unfold" -> ResolvedRemoteBleCommand("mirrors-unfold")
                "toggle_sentry" -> ResolvedRemoteBleCommand(
                    commandId = "sentry-mode",
                    args = mapOf("STATE" to if (isSentryOn) "off" else "on")
                )
                "wake" -> ResolvedRemoteBleCommand("wake")
                "refresh_telemetry", "telemetry", "refresh" -> ResolvedRemoteBleCommand("refresh_telemetry")
                "flash_lights" -> ResolvedRemoteBleCommand("flash-lights")
                "honk" -> ResolvedRemoteBleCommand("honk")
                "remote_start", "drive", "start" -> ResolvedRemoteBleCommand("drive")
                else -> null
            }
        }

        fun resolveRemoteBleCommandId(
            remoteCommand: String,
            isLocked: Boolean,
            isClimateOn: Boolean,
            isTrunkOpen: Boolean,
            isChargePortOpen: Boolean,
            isSentryOn: Boolean = false
        ): String? = resolveRemoteBleCommand(
            remoteCommand = remoteCommand,
            isLocked = isLocked,
            isClimateOn = isClimateOn,
            isTrunkOpen = isTrunkOpen,
            isChargePortOpen = isChargePortOpen,
            isSentryOn = isSentryOn
        )?.commandId

        /**
         * Resolves the current Firebase Auth ID token (`FirebaseAuth.getInstance().currentUser.getIdToken(...)`)
         * when Firebase Auth is initialized and signed in.
         */
        fun fetchFirebaseAuthIdToken(forceRefresh: Boolean = false): String? {
            return runCatching {
                val currentUser = FirebaseAuth.getInstance().currentUser ?: return null
                val tokenResult = Tasks.await(currentUser.getIdToken(forceRefresh), 5L, TimeUnit.SECONDS)
                tokenResult?.token?.trim()?.takeIf { it.isNotEmpty() }
            }.getOrNull()
        }

        fun computePairCode(userKey: String): String =
            SecurePrefsRepository.computePairCode(userKey)

        fun buildPermanentPairQrUrl(userKey: String): String =
            SecurePrefsRepository.buildPermanentPairQrUrl(userKey)

        fun parsePairingInput(raw: String): PairInputResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return PairInputResult.Invalid
            if (SIX_DIGIT_CODE_REGEX.matches(trimmed)) {
                return PairInputResult.SixDigitCode(trimmed)
            }

            val queryString = runCatching {
                URI(trimmed).rawQuery
            }.getOrNull() ?: trimmed.substringAfter('?', missingDelimiterValue = "")

            if (queryString.isBlank()) return PairInputResult.Invalid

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
                if (name.equals("pairKey", ignoreCase = true) && value.isNotEmpty()) {
                    val sanitized = value
                        .lowercase(java.util.Locale.US)
                        .replace(Regex("[^a-z0-9_-]"), "_")
                    if (sanitized.isNotEmpty() && !sanitized.startsWith("guest_")) {
                        return PairInputResult.PairKey(sanitized)
                    }
                }
            }
            return PairInputResult.Invalid
        }
    }
}
