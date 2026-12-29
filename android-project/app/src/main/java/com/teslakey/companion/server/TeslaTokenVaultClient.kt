package com.teslakey.companion.server

import android.content.Context
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.telemetry.TelemetryMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class TeslaVaultStatus(
    val configured: Boolean = false,
    val provider: String = "tesla_refresh",
    val region: String = "eu",
    val vin: String = "",
    val updatedAt: Long = 0L
)

sealed class TeslaVaultStatusResult {
    data class Success(val status: TeslaVaultStatus) : TeslaVaultStatusResult()
    data class Error(val code: String) : TeslaVaultStatusResult()
}

data class TeslaVaultTelemetrySummary(
    val vin: String,
    val provider: String,
    val batteryPct: Int?,
    val rangeKm: Int?,
    val insideTempC: Double?,
    val outsideTempC: Double?,
    val locked: Boolean?,
    val chargingState: String,
    val syncedToSite: Boolean = false
)

sealed class TeslaVaultTelemetryResult {
    data class Success(val summary: TeslaVaultTelemetrySummary) : TeslaVaultTelemetryResult()
    data class Error(val code: String) : TeslaVaultTelemetryResult()
}

/**
 * Direct-on-device Tesla API client backed by Android Keystore AES-256-GCM EncryptedSharedPreferences.
 *
 * Security invariants:
 * - Token NEVER leaves the user's phone to Render or Firebase/Firestore.
 * - Stored strictly in hardware-backed Android Keystore EncryptedSharedPreferences (`allowBackup=false`).
 * - Short-lived OAuth access tokens exchanged from a Refresh Token are cached in RAM only.
 * - Only normalized vehicle telemetry (battery, range, temps, TPMS, charging) is pushed to
 *   `/teslamedia/{userKey}/vehicles/{VIN}/telemetry` so the website updates live without ever seeing a token.
 */
class TeslaTokenVaultClient(
    context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build(),
    private val siteUploader: TeslaMediaServerClient = TeslaMediaServerClient()
) {
    private val prefs = SecurePrefsRepository(context.applicationContext)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun parseObj(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun currentStatus(): TeslaVaultStatus {
        val configured = prefs.hasTeslaApiToken()
        return if (!configured) {
            TeslaVaultStatus(configured = false)
        } else {
            TeslaVaultStatus(
                configured = true,
                provider = prefs.getTeslaApiProvider(),
                region = prefs.getTeslaApiRegion(),
                vin = prefs.getTeslaApiVin(),
                updatedAt = prefs.getTeslaApiUpdatedAt()
            )
        }
    }

    suspend fun getStatus(): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        TeslaVaultStatusResult.Success(currentStatus())
    }

    suspend fun saveToken(
        rawToken: String,
        provider: String,
        region: String,
        vin: String
    ): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        val trimmed = rawToken.trim()
        if (trimmed.length < 16) return@withContext TeslaVaultStatusResult.Error("bad_token")
        val cleanProvider = provider.trim().lowercase().ifBlank { "tesla_refresh" }
        val cleanRegion = region.trim().lowercase().takeIf { it in FLEET_REGIONS } ?: "eu"
        var resolvedVin = SecurePrefsRepository.sanitizeVinKey(vin)

        // Verify directly against Tesla / provider API before storing locally
        val check = fetchRawFromProvider(
            rawToken = trimmed,
            provider = cleanProvider,
            region = cleanRegion,
            vin = resolvedVin
        )
        when (check) {
            is RawFetchResult.Ok -> {
                if (resolvedVin.isBlank() && check.vin.length == 17) {
                    resolvedVin = check.vin
                }
                prefs.saveTeslaApiToken(trimmed, cleanProvider, cleanRegion, resolvedVin)
                pushTelemetryToSiteIfLinked(check.rawJson, resolvedVin)
                TeslaVaultStatusResult.Success(currentStatus())
            }
            is RawFetchResult.Asleep -> {
                if (resolvedVin.isBlank() && check.vin.length == 17) {
                    resolvedVin = check.vin
                }
                prefs.saveTeslaApiToken(trimmed, cleanProvider, cleanRegion, resolvedVin)
                TeslaVaultStatusResult.Success(currentStatus())
            }
            is RawFetchResult.Err -> TeslaVaultStatusResult.Error(check.code)
        }
    }

    suspend fun deleteToken(): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        clearAccessCache()
        prefs.clearTeslaApiToken()
        TeslaVaultStatusResult.Success(TeslaVaultStatus(configured = false))
    }

    suspend fun fetchLiveTelemetry(): TeslaVaultTelemetryResult = withContext(Dispatchers.IO) {
        val rawToken = prefs.getTeslaApiToken()
        if (rawToken.length < 16) return@withContext TeslaVaultTelemetryResult.Error("not_configured")
        val provider = prefs.getTeslaApiProvider()
        val region = prefs.getTeslaApiRegion()
        val savedVin = prefs.getTeslaApiVin().ifBlank { prefs.loadBridgeConfig().vin }

        when (val res = fetchRawFromProvider(rawToken, provider, region, savedVin)) {
            is RawFetchResult.Ok -> {
                val payload = TelemetryMapper.mapToVehiclePayload(res.rawJson)
                val finalVin = res.vin.ifBlank { savedVin }
                val synced = pushTelemetryToSiteIfLinked(res.rawJson, finalVin)
                TeslaVaultTelemetryResult.Success(
                    TeslaVaultTelemetrySummary(
                        vin = finalVin,
                        provider = provider,
                        batteryPct = payload.battery,
                        rangeKm = payload.rangeKm,
                        insideTempC = payload.insideTemp,
                        outsideTempC = payload.outsideTemp,
                        locked = payload.locked,
                        chargingState = payload.charging?.state.orEmpty(),
                        syncedToSite = synced
                    )
                )
            }
            is RawFetchResult.Asleep -> TeslaVaultTelemetryResult.Error("asleep")
            is RawFetchResult.Err -> TeslaVaultTelemetryResult.Error(res.code)
        }
    }

    private suspend fun pushTelemetryToSiteIfLinked(rawJson: String, vin: String): Boolean {
        val cfg = prefs.loadBridgeConfig()
        val targetVin = SecurePrefsRepository.sanitizeVinKey(vin.ifBlank { cfg.vin })
        if (!cfg.isLinked || cfg.userKey.isBlank() || targetVin.length != 17) return false
        return runCatching {
            val payload = TelemetryMapper.mapToVehiclePayload(rawJson)
            val writeRes = siteUploader.uploadVehicleTelemetry(cfg.userKey, targetVin, payload)
            writeRes is RtdbWriteResult.Success
        }.getOrDefault(false)
    }

    private sealed class RawFetchResult {
        data class Ok(val vin: String, val rawJson: String) : RawFetchResult()
        data class Asleep(val vin: String) : RawFetchResult()
        data class Err(val code: String) : RawFetchResult()
    }

    private fun exchangeRefreshToken(refreshToken: String): String? {
        val now = System.currentTimeMillis()
        synchronized(accessCacheLock) {
            if (cachedRefreshHash == refreshToken.hashCode() && cachedAccessToken != null && cachedAccessExpMs - 60_000L > now) {
                return cachedAccessToken
            }
        }
        val body = buildJsonObject {
            put("grant_type", "refresh_token")
            put("client_id", "ownerapi")
            put("refresh_token", refreshToken)
            put("scope", "openid email offline_access")
        }.toString()
        val req = Request.Builder()
            .url(TESLA_TOKEN_URL)
            .header("Accept", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = parseObj(resp.body?.string()) ?: return@use null
                val tok = obj["access_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (tok.isEmpty()) return@use null
                val expiresSec = (obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 28800L).coerceIn(300L, 28800L)
                synchronized(accessCacheLock) {
                    cachedRefreshHash = refreshToken.hashCode()
                    cachedAccessToken = tok
                    cachedAccessExpMs = System.currentTimeMillis() + expiresSec * 1000L
                }
                tok
            }
        }.getOrNull()
    }

    private fun fetchFromTeslaHost(base: String, bearerToken: String, vin: String): RawFetchResult {
        var resolvedVin = SecurePrefsRepository.sanitizeVinKey(vin)
        var targetId = resolvedVin
        if (targetId.isBlank() || base == TESLA_OWNER_BASE) {
            val listReq = Request.Builder()
                .url("$base/api/1/vehicles")
                .header("Authorization", "Bearer $bearerToken")
                .header("Accept", "application/json")
                .get()
                .build()
            val listRes = runCatching {
                httpClient.newCall(listReq).execute().use { resp ->
                    resp.code to (resp.body?.string() ?: "")
                }
            }.getOrNull() ?: return RawFetchResult.Err("network")
            val (code, bodyStr) = listRes
            if (code == 401 || code == 403) return RawFetchResult.Err("bad_token")
            if (code !in 200..299) return RawFetchResult.Err("upstream")
            val obj = parseObj(bodyStr)
            val list: JsonArray = runCatching { obj?.get("response")?.jsonArray }.getOrNull()
                ?: return RawFetchResult.Err("no_vehicle")
            val match = list.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                .firstOrNull { v ->
                    resolvedVin.isBlank() ||
                        v["vin"]?.jsonPrimitive?.contentOrNull.orEmpty().equals(resolvedVin, ignoreCase = true)
                } ?: return RawFetchResult.Err("no_vehicle")
            resolvedVin = SecurePrefsRepository.sanitizeVinKey(match["vin"]?.jsonPrimitive?.contentOrNull ?: resolvedVin)
            val stateStr = match["state"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
            if (stateStr == "asleep" || stateStr == "offline") {
                return RawFetchResult.Asleep(resolvedVin)
            }
            targetId = if (base == TESLA_OWNER_BASE) {
                match["id_s"]?.jsonPrimitive?.contentOrNull
                    ?: match["id"]?.jsonPrimitive?.contentOrNull
                    ?: resolvedVin
            } else {
                resolvedVin
            }
        }
        val dataReq = Request.Builder()
            .url("$base/api/1/vehicles/$targetId/vehicle_data")
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "application/json")
            .get()
            .build()
        val dataRes = runCatching {
            httpClient.newCall(dataReq).execute().use { resp ->
                resp.code to (resp.body?.string() ?: "")
            }
        }.getOrNull() ?: return RawFetchResult.Err("network")
        val (dCode, dBody) = dataRes
        if (dCode == 401 || dCode == 403) return RawFetchResult.Err("bad_token")
        if (dCode == 408) return RawFetchResult.Asleep(resolvedVin)
        if (dCode !in 200..299) return RawFetchResult.Err("upstream")
        return RawFetchResult.Ok(resolvedVin, dBody)
    }

    private fun fetchFromTessie(bearerToken: String, vin: String): RawFetchResult {
        var resolvedVin = SecurePrefsRepository.sanitizeVinKey(vin)
        if (resolvedVin.isBlank()) {
            val req = Request.Builder()
                .url("$TESSIE_BASE/vehicles?only_active=true")
                .header("Authorization", "Bearer $bearerToken")
                .header("Accept", "application/json")
                .get()
                .build()
            val res = runCatching {
                httpClient.newCall(req).execute().use { r -> r.code to (r.body?.string() ?: "") }
            }.getOrNull() ?: return RawFetchResult.Err("network")
            if (res.first == 401 || res.first == 403) return RawFetchResult.Err("bad_token")
            if (res.first !in 200..299) return RawFetchResult.Err("upstream")
            val arr = runCatching { parseObj(res.second)?.get("results")?.jsonArray }.getOrNull()
            val firstVin = arr?.firstOrNull()?.let { runCatching { it.jsonObject["vin"]?.jsonPrimitive?.contentOrNull }.getOrNull() }
            resolvedVin = SecurePrefsRepository.sanitizeVinKey(firstVin ?: "")
            if (resolvedVin.isBlank()) return RawFetchResult.Err("no_vehicle")
        }
        val dReq = Request.Builder()
            .url("$TESSIE_BASE/$resolvedVin/state")
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "application/json")
            .get()
            .build()
        val dRes = runCatching {
            httpClient.newCall(dReq).execute().use { r -> r.code to (r.body?.string() ?: "") }
        }.getOrNull() ?: return RawFetchResult.Err("network")
        if (dRes.first == 401 || dRes.first == 403) return RawFetchResult.Err("bad_token")
        if (dRes.first == 408) return RawFetchResult.Asleep(resolvedVin)
        if (dRes.first !in 200..299) return RawFetchResult.Err("upstream")
        return RawFetchResult.Ok(resolvedVin, dRes.second)
    }

    private fun fetchRawFromProvider(
        rawToken: String,
        provider: String,
        region: String,
        vin: String
    ): RawFetchResult {
        if (provider == "teslemetry") return fetchFromTeslaHost(TESLEMETRY_BASE, rawToken, vin)
        if (provider == "tessie") return fetchFromTessie(rawToken, vin)
        val bearerToken = if (provider == "tesla_refresh") {
            exchangeRefreshToken(rawToken) ?: return RawFetchResult.Err("bad_token")
        } else {
            rawToken
        }
        val fleetBase = FLEET_REGIONS[region] ?: FLEET_REGIONS.getValue("eu")
        val primary = fetchFromTeslaHost(fleetBase, bearerToken, vin)
        if (primary is RawFetchResult.Ok || primary is RawFetchResult.Asleep || (primary is RawFetchResult.Err && primary.code == "no_vehicle")) {
            return primary
        }
        if (provider == "tesla_refresh" && primary is RawFetchResult.Err && primary.code == "bad_token") {
            clearAccessCache()
        }
        val fallback = fetchFromTeslaHost(TESLA_OWNER_BASE, bearerToken, vin)
        if (fallback is RawFetchResult.Ok || fallback is RawFetchResult.Asleep || (fallback is RawFetchResult.Err && fallback.code == "no_vehicle")) {
            return fallback
        }
        return primary
    }

    companion object {
        private const val TESLA_TOKEN_URL = "https://auth.tesla.com/oauth2/v3/token"
        private const val TESLA_OWNER_BASE = "https://owner-api.teslamotors.com"
        private const val TESLEMETRY_BASE = "https://api.teslemetry.com"
        private const val TESSIE_BASE = "https://api.tessie.com"
        private val FLEET_REGIONS = mapOf(
            "eu" to "https://fleet-api.prd.eu.vn.cloud.tesla.com",
            "na" to "https://fleet-api.prd.na.vn.cloud.tesla.com",
            "ap" to "https://fleet-api.prd.ap.vn.cloud.tesla.com"
        )

        private val accessCacheLock = Any()
        private var cachedRefreshHash: Int = 0
        private var cachedAccessToken: String? = null
        private var cachedAccessExpMs: Long = 0L

        private fun clearAccessCache() {
            synchronized(accessCacheLock) {
                cachedRefreshHash = 0
                cachedAccessToken = null
                cachedAccessExpMs = 0L
            }
        }
    }
}
