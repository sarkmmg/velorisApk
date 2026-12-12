package com.teslakey.companion.server

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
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

@Serializable
private data class RtdbVehicleCommandBody(
    val command: String,
    val deviceId: String,
    val createdAt: Long,
    val status: String = "sent"
)

@Serializable
private data class RtdbCommandExecutedPatchBody(
    val status: String = "executed",
    val executedAt: Long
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
 * Base URL: https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia
 * - Account-wide data: /teslamedia/{userKey}/{profile, settings, history, account/pairCode, devices/{deviceId}}
 * - Per-VIN isolation: /teslamedia/{userKey}/vehicles/{VIN}/{telemetry, settings, commands}
 * - Deterministic 6-digit pair index: /teslamedia/_pairIndex/{pairCode}
 * - Global admin config: /teslamedia/_globalConfig/defaultTheme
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

    suspend fun fetchPendingVehicleCommands(
        userKey: String,
        vin: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): List<PendingVehicleCommand> = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (userKey.isBlank() || cleanVin.isEmpty()) return@withContext emptyList()
        val raw = getRaw("${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/commands")
        parsePendingCommandsJson(raw, nowEpochMs = nowEpochMs)
    }

    suspend fun markVehicleCommandExecuted(
        userKey: String,
        vin: String,
        commandId: String,
        executedAt: Long = System.currentTimeMillis()
    ): RtdbWriteResult = withContext(Dispatchers.IO) {
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(vin)
        val cleanCmdId = commandId.trim()
        if (userKey.isBlank() || cleanVin.isEmpty() || cleanCmdId.isEmpty()) {
            return@withContext RtdbWriteResult.Error("Missing command path parameters")
        }
        val body = json.encodeToString(
            RtdbCommandExecutedPatchBody.serializer(),
            RtdbCommandExecutedPatchBody(
                status = "executed",
                executedAt = executedAt
            )
        )
        patchJson(
            "${encodeSegment(userKey)}/vehicles/${encodeSegment(cleanVin)}/commands/${encodeSegment(cleanCmdId)}",
            body
        )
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
        const val PENDING_COMMAND_MAX_AGE_MS = 30_000L
        private const val MAX_FUTURE_CLOCK_SKEW_MS = 60_000L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val SIX_DIGIT_CODE_REGEX = Regex("^\\d{6}$")
        private val parserJson = Json { ignoreUnknownKeys = true }

        fun parsePendingCommandsJson(
            rawJson: String?,
            nowEpochMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = PENDING_COMMAND_MAX_AGE_MS
        ): List<PendingVehicleCommand> {
            if (rawJson.isNullOrBlank() || rawJson.trim() == "null") return emptyList()
            val rootObj = runCatching { parserJson.parseToJsonElement(rawJson).jsonObject }.getOrNull()
                ?: return emptyList()
            return rootObj.entries.mapNotNull { (entryKey, element) ->
                val obj = runCatching { element.jsonObject }.getOrNull() ?: return@mapNotNull null
                val status = obj["status"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (!status.equals("pending", ignoreCase = true)) return@mapNotNull null
                val command = obj["command"]?.jsonPrimitive?.content?.trim().orEmpty()
                if (command.isEmpty()) return@mapNotNull null
                val createdAt = obj["createdAt"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
                if (createdAt <= 0L) return@mapNotNull null
                val ageMs = nowEpochMs - createdAt
                if (ageMs > maxAgeMs || ageMs < -MAX_FUTURE_CLOCK_SKEW_MS) return@mapNotNull null
                PendingVehicleCommand(
                    id = entryKey,
                    command = command,
                    status = status,
                    createdAt = createdAt
                )
            }.sortedBy { it.createdAt }
        }

        fun resolveRemoteBleCommandId(
            remoteCommand: String,
            isLocked: Boolean,
            isClimateOn: Boolean,
            isTrunkOpen: Boolean,
            isChargePortOpen: Boolean
        ): String? = when (remoteCommand.trim().lowercase(java.util.Locale.US)) {
            "toggle_lock" -> if (isLocked) "unlock" else "lock"
            "lock" -> "lock"
            "unlock" -> "unlock"
            "toggle_climate" -> if (isClimateOn) "climate-off" else "climate-on"
            "open_frunk" -> "frunk-open"
            "toggle_trunk" -> if (isTrunkOpen) "trunk-close" else "trunk-open"
            "toggle_charge_port" -> if (isChargePortOpen) "charge-port-close" else "charge-port-open"
            else -> null
        }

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
