package com.teslakey.companion.server

import android.content.Context
import android.util.Base64
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.telemetry.TelemetryMapper
import com.teslakey.companion.telemetry.VehicleAlertRecord
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import com.teslakey.companion.telemetry.WallConnectorSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class FleetVehicleItem(
    val vin: String,
    val displayName: String,
    val state: String
)

object TeslaFleetTelemetryCache {
    private val _telemetry = MutableStateFlow<VehicleTelemetryPayload?>(null)
    val telemetry: StateFlow<VehicleTelemetryPayload?> = _telemetry.asStateFlow()

    private val _wallConnector = MutableStateFlow<WallConnectorSummary?>(null)
    val wallConnector: StateFlow<WallConnectorSummary?> = _wallConnector.asStateFlow()

    private val _vehicles = MutableStateFlow<List<FleetVehicleItem>>(emptyList())
    val vehicles: StateFlow<List<FleetVehicleItem>> = _vehicles.asStateFlow()

    fun updateTelemetry(payload: VehicleTelemetryPayload) {
        _telemetry.value = payload
    }

    fun updateWallConnector(wc: WallConnectorSummary?) {
        _wallConnector.value = wc
    }

    fun updateVehicles(list: List<FleetVehicleItem>) {
        _vehicles.value = list
    }

    fun clear() {
        _telemetry.value = null
        _wallConnector.value = null
        _vehicles.value = emptyList()
    }
}

data class TeslaFleetCallbackPayload(
    val code: String = "",
    val state: String = "",
    val error: String = "",
    val receivedAtMs: Long = System.currentTimeMillis()
)

object TeslaFleetOAuthHolder {
    private val _pending = MutableStateFlow<TeslaFleetCallbackPayload?>(null)
    val pending: StateFlow<TeslaFleetCallbackPayload?> = _pending.asStateFlow()

    @Volatile
    var expectedState: String = ""

    fun emit(code: String, state: String, error: String) {
        _pending.value = TeslaFleetCallbackPayload(code = code, state = state, error = error)
    }

    fun consume() {
        _pending.value = null
    }
}

data class TeslaFleetOAuthConfig(
    val configured: Boolean = false,
    val clientId: String = "",
    val domain: String = "",
    val redirectUri: String = "",
    val authorizeUrl: String = "https://auth.tesla.com/oauth2/v3/authorize",
    val scopes: String = "openid offline_access user_data vehicle_device_data vehicle_location vehicle_cmds vehicle_charging_cmds"
)

data class TeslaVaultStatus(
    val configured: Boolean = false,
    val provider: String = "tesla_fleet",
    val region: String = "eu",
    val vin: String = "",
    val updatedAt: Long = 0L
)

sealed class TeslaVaultStatusResult {
    data class Success(val status: TeslaVaultStatus) : TeslaVaultStatusResult()
    data class Error(val code: String, val detail: String = "") : TeslaVaultStatusResult()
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
    val syncedToSite: Boolean = false,
    val payload: VehicleTelemetryPayload? = null
)

sealed class TeslaVaultTelemetryResult {
    data class Success(val summary: TeslaVaultTelemetrySummary) : TeslaVaultTelemetryResult()
    data class Error(val code: String, val detail: String = "") : TeslaVaultTelemetryResult()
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
        .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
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

    private fun decodeJwtPayload(token: String): JsonObject? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        return runCatching {
            val decoded = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            json.parseToJsonElement(String(decoded, Charsets.UTF_8)).jsonObject
        }.getOrNull()
    }

    private fun looksLikeTeslaAccessJwt(token: String): Boolean {
        val p = decodeJwtPayload(token) ?: return false
        val hasScp = p["scp"] != null
        val audStr = p["aud"]?.toString().orEmpty()
        return hasScp || audStr.contains("tesla", ignoreCase = true)
    }

    private fun isFleetScopedJwt(token: String): Boolean {
        val p = decodeJwtPayload(token) ?: return false
        val audStr = p["aud"]?.toString().orEmpty()
        return audStr.contains("fleet-api", ignoreCase = true)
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

    private fun serverBaseUrl(): String {
        val raw = prefs.loadBridgeConfig().serverBaseUrl.trim().trimEnd('/')
        return raw.ifBlank { TeslaMediaServerClient.SERVER_BASE.trimEnd('/') }
    }

    suspend fun fetchFleetOAuthConfig(): Result<TeslaFleetOAuthConfig> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("${serverBaseUrl()}/api/tesla-fleet/config")
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val obj = parseObj(resp.body?.string())
                if (!resp.isSuccessful || obj == null) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
                TeslaFleetOAuthConfig(
                    configured = obj["configured"]?.jsonPrimitive?.booleanOrNull == true,
                    clientId = obj["clientId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    domain = obj["domain"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    redirectUri = obj["redirectUri"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    authorizeUrl = obj["authorizeUrl"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it.startsWith("https://") }
                        ?: "https://auth.tesla.com/oauth2/v3/authorize",
                    scopes = obj["scopes"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        .ifBlank { "openid offline_access user_data vehicle_device_data vehicle_location" }
                )
            }
        }
    }

    suspend fun exchangeFleetOAuthCode(
        code: String,
        region: String,
        vin: String
    ): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        val cleanCode = code.trim()
        if (cleanCode.length < 8) return@withContext TeslaVaultStatusResult.Error("bad_token")
        val cleanRegion = region.trim().lowercase().takeIf { it in FLEET_REGIONS } ?: "eu"
        var resolvedVin = SecurePrefsRepository.sanitizeVinKey(vin)

        val body = buildJsonObject {
            put("code", cleanCode)
            put("region", cleanRegion)
        }.toString()
        val req = Request.Builder()
            .url("${serverBaseUrl()}/api/tesla-fleet/exchange")
            .header("Accept", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        val exObj = runCatching {
            httpClient.newCall(req).execute().use { resp ->
                resp.code to parseObj(resp.body?.string())
            }
        }.getOrNull() ?: return@withContext TeslaVaultStatusResult.Error("network", "server unreachable")

        val (httpCode, obj) = exObj
        if (httpCode !in 200..299 || obj?.get("ok")?.jsonPrimitive?.booleanOrNull != true) {
            val errCode = obj?.get("error")?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "exchange_failed" }
            val detail = obj?.get("detail")?.jsonPrimitive?.contentOrNull.orEmpty()
            return@withContext TeslaVaultStatusResult.Error(errCode, detail)
        }

        val accessToken = obj["access_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val expiresSec = (obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 28800L).coerceIn(300L, 28800L)
        if (accessToken.length < 16) return@withContext TeslaVaultStatusResult.Error("exchange_failed")

        val tokenToStore = if (refreshToken.length >= 16) refreshToken else accessToken
        synchronized(accessCacheLock) {
            cachedRefreshHash = tokenToStore.hashCode()
            cachedAccessToken = accessToken
            cachedAccessExpMs = System.currentTimeMillis() + expiresSec * 1000L
        }

        when (val check = tryFleetRegions(accessToken, cleanRegion, resolvedVin, rotatedRefresh = tokenToStore)) {
            is RawFetchResult.Ok -> {
                if (resolvedVin.isBlank() && check.vin.length == 17) resolvedVin = check.vin
                val finalRegion = check.resolvedRegion.ifBlank { cleanRegion }
                prefs.saveTeslaApiToken(tokenToStore, "tesla_fleet", finalRegion, resolvedVin)
                pushTelemetryToSiteIfLinked(check.rawJson, resolvedVin)
                TeslaVaultStatusResult.Success(currentStatus())
            }
            is RawFetchResult.Asleep -> {
                if (resolvedVin.isBlank() && check.vin.length == 17) resolvedVin = check.vin
                val finalRegion = check.resolvedRegion.ifBlank { cleanRegion }
                prefs.saveTeslaApiToken(tokenToStore, "tesla_fleet", finalRegion, resolvedVin)
                TeslaVaultStatusResult.Success(currentStatus())
            }
            is RawFetchResult.Err -> TeslaVaultStatusResult.Error(check.code, check.detail)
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
        // Strip invisible whitespace / newlines from clipboard paste
        val trimmed = rawToken.replace(Regex("\\s+"), "")
        if (trimmed.length < 16) return@withContext TeslaVaultStatusResult.Error("bad_token")
        var cleanProvider = provider.trim().lowercase().ifBlank { "tesla_refresh" }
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
                if (check.resolvedProvider.isNotBlank()) cleanProvider = check.resolvedProvider
                val tokenToStore = check.rotatedRefreshToken?.takeIf { it.length >= 16 } ?: trimmed
                val finalRegion = check.resolvedRegion.ifBlank { cleanRegion }
                prefs.saveTeslaApiToken(tokenToStore, cleanProvider, finalRegion, resolvedVin)
                pushTelemetryToSiteIfLinked(check.rawJson, resolvedVin)
                TeslaVaultStatusResult.Success(currentStatus())
            }
            is RawFetchResult.Asleep -> {
                if (resolvedVin.isBlank() && check.vin.length == 17) {
                    resolvedVin = check.vin
                }
                if (check.resolvedProvider.isNotBlank()) cleanProvider = check.resolvedProvider
                val tokenToStore = check.rotatedRefreshToken?.takeIf { it.length >= 16 } ?: trimmed
                val finalRegion = check.resolvedRegion.ifBlank { cleanRegion }
                prefs.saveTeslaApiToken(tokenToStore, cleanProvider, finalRegion, resolvedVin)
                TeslaVaultStatusResult.Success(currentStatus())
            }
            is RawFetchResult.Err -> TeslaVaultStatusResult.Error(check.code, check.detail)
        }
    }

    suspend fun deleteToken(): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        clearAccessCache()
        TeslaFleetTelemetryCache.clear()
        prefs.clearTeslaApiToken()
        TeslaVaultStatusResult.Success(TeslaVaultStatus(configured = false))
    }

    suspend fun fetchLiveTelemetry(): TeslaVaultTelemetryResult = withContext(Dispatchers.IO) {
        val rawToken = prefs.getTeslaApiToken()
        if (rawToken.length < 16) return@withContext TeslaVaultTelemetryResult.Error("not_configured")
        val provider = prefs.getTeslaApiProvider()
        val region = prefs.getTeslaApiRegion()
        val savedVin = prefs.loadBridgeConfig().vin.ifBlank { prefs.getTeslaApiVin() }

        when (val res = fetchRawFromProvider(rawToken, provider, region, savedVin)) {
            is RawFetchResult.Ok -> {
                val finalRegion = res.resolvedRegion.ifBlank { region }
                if (!res.rotatedRefreshToken.isNullOrBlank() && (provider == "tesla_refresh" || provider == "tesla_fleet")) {
                    prefs.saveTeslaApiToken(res.rotatedRefreshToken, provider, finalRegion, res.vin.ifBlank { savedVin })
                } else if (finalRegion != region) {
                    prefs.saveTeslaApiToken(rawToken, provider, finalRegion, res.vin.ifBlank { savedVin })
                }
                val finalVin = res.vin.ifBlank { savedVin }
                val basePayload = TelemetryMapper.mapToVehiclePayload(res.rawJson).copy(vin = finalVin.ifBlank { null })
                val mergedAlerts = buildList {
                    val seenCodes = LinkedHashSet<String>()
                    (basePayload.vehicleAlerts.orEmpty() + res.recentAlerts).forEach { a ->
                        val norm = a.code.trim()
                        if (norm.isNotBlank() && seenCodes.add(norm.uppercase())) {
                            add(a.copy(code = norm))
                        }
                    }
                }.sortedByDescending { it.time ?: 0L }.take(15).takeIf { it.isNotEmpty() }
                val payload = basePayload.copy(vehicleAlerts = mergedAlerts)
                TeslaFleetTelemetryCache.updateTelemetry(payload)
                val synced = pushTelemetryToSiteIfLinked(res.rawJson, finalVin, payload)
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
                        syncedToSite = synced,
                        payload = payload
                    )
                )
            }
            is RawFetchResult.Asleep -> TeslaVaultTelemetryResult.Error("asleep")
            is RawFetchResult.Err -> TeslaVaultTelemetryResult.Error(res.code, res.detail)
        }
    }

    private fun resolveActiveFleetBearer(): Pair<String, String>? {
        val rawToken = prefs.getTeslaApiToken()
        if (rawToken.length < 16) return null
        val provider = prefs.getTeslaApiProvider()
        val region = prefs.getTeslaApiRegion().ifBlank { "eu" }
        val base = FLEET_REGIONS[region] ?: FLEET_REGIONS.getValue("eu")
        if (provider == "tesla_fleet") {
            val ex = exchangeFleetRefreshToken(rawToken, region)
            val tok = ex.accessToken ?: rawToken.takeIf { looksLikeTeslaAccessJwt(it) } ?: return null
            if (!ex.rotatedRefreshToken.isNullOrBlank()) {
                prefs.saveTeslaApiToken(ex.rotatedRefreshToken, provider, region, prefs.getTeslaApiVin())
            }
            return tok to base
        }
        if (provider == "tesla_access" && looksLikeTeslaAccessJwt(rawToken)) {
            return rawToken to base
        }
        return null
    }

    suspend fun fetchFleetVehicles(): Result<List<FleetVehicleItem>> = withContext(Dispatchers.IO) {
        val (bearer, base) = resolveActiveFleetBearer()
            ?: return@withContext Result.failure(IllegalStateException("not_configured"))
        val req = Request.Builder()
            .url("$base/api/1/vehicles")
            .header("Authorization", "Bearer $bearer")
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                val arr = parseObj(resp.body?.string())?.get("response")?.jsonArray ?: return@use emptyList()
                val items = arr.mapNotNull { el ->
                    val o = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
                    val v = o["vin"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase().orEmpty()
                    if (v.length != 17) return@mapNotNull null
                    val name = o["display_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        .ifBlank { "Tesla …${v.takeLast(6)}" }
                    val st = o["state"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "unknown" }
                    FleetVehicleItem(vin = v, displayName = name, state = st)
                }
                TeslaFleetTelemetryCache.updateVehicles(items)
                items
            }
        }
    }

    suspend fun fetchWallConnector(): Result<WallConnectorSummary?> = withContext(Dispatchers.IO) {
        val (bearer, base) = resolveActiveFleetBearer()
            ?: return@withContext Result.failure(IllegalStateException("not_configured"))
        runCatching {
            val prodReq = Request.Builder()
                .url("$base/api/1/products")
                .header("Authorization", "Bearer $bearer")
                .header("Accept", "application/json")
                .get()
                .build()
            val products = httpClient.newCall(prodReq).execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                parseObj(resp.body?.string())?.get("response")?.jsonArray ?: return@use emptyList<JsonObject>()
            }.mapNotNull { runCatching { it.jsonObject }.getOrNull() }

            val site = products.firstOrNull { p ->
                p["energy_site_id"] != null ||
                    p["resource_type"]?.jsonPrimitive?.contentOrNull?.contains("wall", ignoreCase = true) == true ||
                    p["components"]?.toString()?.contains("wall_connectors", ignoreCase = true) == true
            } ?: return@runCatching null

            val siteId = site["energy_site_id"]?.jsonPrimitive?.contentOrNull
                ?: site["id"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
            val siteName = site["site_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                .ifBlank { "Gen3 Wall Connector" }

            var powerKw: Double? = null
            var state = "მზადაა"
            val liveReq = Request.Builder()
                .url("$base/api/1/energy_sites/$siteId/live_status")
                .header("Authorization", "Bearer $bearer")
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                httpClient.newCall(liveReq).execute().use { r ->
                    if (r.isSuccessful) {
                        val live = parseObj(r.body?.string())?.get("response")?.jsonObject
                        val wcs = live?.get("wall_connectors")?.let { runCatching { it.jsonArray }.getOrNull() }
                        val firstWc = wcs?.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() }
                        val watts = firstWc?.get("wall_connector_power")?.jsonPrimitive?.doubleOrNull
                            ?: live?.get("wall_connector_power")?.jsonPrimitive?.doubleOrNull
                            ?: live?.get("load_power")?.jsonPrimitive?.doubleOrNull
                        if (watts != null) {
                            powerKw = ((watts / 1000.0) * 10.0).toInt() / 10.0
                            if (watts > 200.0) state = "⚡ იტენება"
                        }
                    }
                }
            }

            var dayKwh: Double? = null
            var monthKwh: Double? = null
            val histReq = Request.Builder()
                .url("$base/api/1/energy_sites/$siteId/calendar_history?kind=energy&period=month")
                .header("Authorization", "Bearer $bearer")
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                httpClient.newCall(histReq).execute().use { r ->
                    if (r.isSuccessful) {
                        val series = parseObj(r.body?.string())
                            ?.get("response")?.jsonObject
                            ?.get("time_series")?.let { runCatching { it.jsonArray }.getOrNull() }
                        if (series != null && series.isNotEmpty()) {
                            var monthWh = 0.0
                            var lastDayWh = 0.0
                            series.forEach { entry ->
                                val o = runCatching { entry.jsonObject }.getOrNull() ?: return@forEach
                                val wh = o["consumer_energy_imported_from_grid"]?.jsonPrimitive?.doubleOrNull
                                    ?: o["grid_energy_imported"]?.jsonPrimitive?.doubleOrNull
                                    ?: o["total_home_usage"]?.jsonPrimitive?.doubleOrNull
                                    ?: 0.0
                                monthWh += wh
                                lastDayWh = wh
                            }
                            if (monthWh > 0.0) monthKwh = ((monthWh / 1000.0) * 10.0).toInt() / 10.0
                            if (lastDayWh > 0.0) dayKwh = ((lastDayWh / 1000.0) * 10.0).toInt() / 10.0
                        }
                    }
                }
            }

            val summary = WallConnectorSummary(
                siteId = siteId,
                name = siteName,
                state = state,
                powerKw = powerKw,
                dayKwh = dayKwh,
                monthKwh = monthKwh,
                updatedAt = System.currentTimeMillis()
            )
            TeslaFleetTelemetryCache.updateWallConnector(summary)
            val cfg = prefs.loadBridgeConfig()
            if (cfg.isLinked && cfg.userKey.isNotBlank()) {
                siteUploader.uploadWallConnector(cfg.userKey, summary)
            }
            summary
        }
    }

    suspend fun sendFleetCommand(
        commandId: String,
        args: Map<String, String> = emptyMap(),
        vinOverride: String = ""
    ): Result<String> = withContext(Dispatchers.IO) {
        val (bearer, base) = resolveActiveFleetBearer()
            ?: return@withContext Result.failure(IllegalStateException("not_configured"))
        val vin = SecurePrefsRepository.sanitizeVinKey(
            vinOverride.ifBlank { prefs.loadBridgeConfig().vin.ifBlank { prefs.getTeslaApiVin() } }
        )
        if (vin.length != 17) return@withContext Result.failure(IllegalStateException("no_vehicle"))

        val (endpoint, payloadJson) = when (commandId.lowercase()) {
            "wake" -> "$base/api/1/vehicles/$vin/wake_up" to "{}"
            "lock" -> "$base/api/1/vehicles/$vin/command/door_lock" to "{}"
            "unlock" -> "$base/api/1/vehicles/$vin/command/door_unlock" to "{}"
            "climate-on" -> "$base/api/1/vehicles/$vin/command/auto_conditioning_start" to "{}"
            "climate-off" -> "$base/api/1/vehicles/$vin/command/auto_conditioning_stop" to "{}"
            "climate-set-temp" -> {
                val t = args["TEMP"]?.toDoubleOrNull() ?: args["temp"]?.toDoubleOrNull() ?: 21.0
                "$base/api/1/vehicles/$vin/command/set_temps" to buildJsonObject {
                    put("driver_temp", t)
                    put("passenger_temp", t)
                }.toString()
            }
            "seat-heater" -> {
                val seatStr = (args["SEAT"] ?: args["seat"] ?: "0").lowercase()
                val heaterId = when (seatStr) {
                    "0", "front-left", "fl", "driver" -> 0
                    "1", "front-right", "fr", "passenger" -> 1
                    "2", "2nd-row-left", "rl", "rear-left" -> 2
                    "4", "2nd-row-center", "rc", "rear-center" -> 4
                    "5", "2nd-row-right", "rr", "rear-right" -> 5
                    else -> seatStr.toIntOrNull() ?: 0
                }
                val level = (args["LEVEL"] ?: args["level"])?.toIntOrNull()?.coerceIn(0, 3) ?: 1
                "$base/api/1/vehicles/$vin/command/remote_seat_heater_request" to buildJsonObject {
                    put("heater", heaterId)
                    put("level", level)
                }.toString()
            }
            "steering-wheel-heater" -> {
                val on = (args["ON"] ?: args["on"])?.equals("true", ignoreCase = true) ?: true
                "$base/api/1/vehicles/$vin/command/remote_steering_wheel_heater_request" to buildJsonObject {
                    put("on", on)
                }.toString()
            }
            "climate-defrost" -> {
                val on = (args["ON"] ?: args["on"])?.equals("true", ignoreCase = true) ?: true
                "$base/api/1/vehicles/$vin/command/set_preconditioning_max" to buildJsonObject {
                    put("on", on)
                }.toString()
            }
            "windows-vent" -> "$base/api/1/vehicles/$vin/command/window_control" to buildJsonObject {
                put("command", "vent"); put("lat", 0.0); put("lon", 0.0)
            }.toString()
            "windows-close" -> "$base/api/1/vehicles/$vin/command/window_control" to buildJsonObject {
                put("command", "close"); put("lat", 0.0); put("lon", 0.0)
            }.toString()
            "charging-start" -> "$base/api/1/vehicles/$vin/command/charge_start" to "{}"
            "charging-stop" -> "$base/api/1/vehicles/$vin/command/charge_stop" to "{}"
            "charging-set-limit" -> {
                val pct = args["PERCENT"]?.toIntOrNull() ?: args["limit"]?.toIntOrNull() ?: 80
                "$base/api/1/vehicles/$vin/command/set_charge_limit" to buildJsonObject {
                    put("percent", pct.coerceIn(50, 100))
                }.toString()
            }
            "charging-set-amps" -> {
                val amps = args["AMPS"]?.toIntOrNull() ?: args["amps"]?.toIntOrNull() ?: 16
                "$base/api/1/vehicles/$vin/command/set_charging_amps" to buildJsonObject {
                    put("charging_amps", amps.coerceIn(5, 48))
                }.toString()
            }
            "trunk-open" -> "$base/api/1/vehicles/$vin/command/actuate_trunk" to buildJsonObject { put("which_trunk", "rear") }.toString()
            "frunk-open" -> "$base/api/1/vehicles/$vin/command/actuate_trunk" to buildJsonObject { put("which_trunk", "front") }.toString()
            "honk" -> "$base/api/1/vehicles/$vin/command/honk_horn" to "{}"
            "flash-lights" -> "$base/api/1/vehicles/$vin/command/flash_lights" to "{}"
            "sentry-mode" -> {
                val on = args["ON"]?.equals("true", ignoreCase = true) ?: true
                "$base/api/1/vehicles/$vin/command/set_sentry_mode" to buildJsonObject { put("on", on) }.toString()
            }
            "share-nav", "navigation-request" -> {
                val addr = args["ADDRESS"] ?: args["address"] ?: args["text"] ?: ""
                "$base/api/1/vehicles/$vin/command/navigation_request" to buildJsonObject {
                    put("type", "share_ext_content_raw")
                    put("locale", "ka-GE")
                    put("timestamp_ms", System.currentTimeMillis().toString())
                    put("value", buildJsonObject { put("android.intent.extra.TEXT", addr) })
                }.toString()
            }
            else -> return@withContext Result.failure(IllegalArgumentException("unsupported:$commandId"))
        }

        val req = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $bearer")
            .header("Accept", "application/json")
            .post(payloadJson.toRequestBody(jsonMediaType))
            .build()
        runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 403 || resp.code == 406) {
                    if (raw.contains("vehicle command protocol", ignoreCase = true) ||
                        raw.contains("virtual key", ignoreCase = true) ||
                        raw.contains("signed", ignoreCase = true)
                    ) {
                        throw IllegalStateException("virtual_key_required")
                    }
                }
                if (!resp.isSuccessful) {
                    val hint = extractErrorHint(raw)
                    throw IllegalStateException("HTTP ${resp.code}${if (hint.isNotBlank()) " · $hint" else ""}")
                }
                "ok"
            }
        }
    }

    private suspend fun publishFleetStatusIfLinked(
        connected: Boolean,
        provider: String = "",
        vin: String = "",
        region: String = ""
    ) {
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isLinked || cfg.userKey.isBlank()) return
        runCatching {
            siteUploader.uploadFleetStatus(cfg.userKey, connected, provider, vin, region)
        }
    }

    private suspend fun pushTelemetryToSiteIfLinked(
        rawJson: String,
        vin: String,
        preMapped: VehicleTelemetryPayload? = null
    ): Boolean {
        val cfg = prefs.loadBridgeConfig()
        val targetVin = SecurePrefsRepository.sanitizeVinKey(vin.ifBlank { cfg.vin })
        if (!cfg.isLinked || cfg.userKey.isBlank() || targetVin.length != 17) return false
        return runCatching {
            val payload = preMapped ?: TelemetryMapper.mapToVehiclePayload(rawJson)
            val writeRes = siteUploader.uploadVehicleTelemetry(cfg.userKey, targetVin, payload)
            val rt = payload.route
            if (rt?.lat != null && rt.lng != null) {
                runCatching {
                    siteUploader.uploadVehicleLocation(
                        userKey = cfg.userKey,
                        vin = targetVin,
                        location = VehicleLocationRecord(
                            lat = rt.lat,
                            lng = rt.lng,
                            heading = rt.heading?.toDouble(),
                            accuracy = 10.0,
                            speedKmh = payload.speed,
                            updatedAt = System.currentTimeMillis(),
                            source = "tesla_fleet"
                        )
                    )
                }
            }
            publishFleetStatusIfLinked(
                connected = true,
                provider = prefs.getTeslaApiProvider(),
                vin = targetVin,
                region = prefs.getTeslaApiRegion()
            )
            writeRes is RtdbWriteResult.Success
        }.getOrDefault(false)
    }

    private sealed class RawFetchResult {
        data class Ok(
            val vin: String,
            val rawJson: String,
            val resolvedProvider: String = "",
            val rotatedRefreshToken: String? = null,
            val resolvedRegion: String = "",
            val recentAlerts: List<VehicleAlertRecord> = emptyList()
        ) : RawFetchResult()

        data class Asleep(
            val vin: String,
            val resolvedProvider: String = "",
            val rotatedRefreshToken: String? = null,
            val resolvedRegion: String = ""
        ) : RawFetchResult()

        data class Err(val code: String, val detail: String = "") : RawFetchResult()
    }

    private data class RefreshExchangeResult(
        val accessToken: String? = null,
        val rotatedRefreshToken: String? = null,
        val httpCode: Int = 0,
        val errorSummary: String = ""
    )

    private fun exchangeRefreshToken(refreshToken: String): RefreshExchangeResult {
        val now = System.currentTimeMillis()
        synchronized(accessCacheLock) {
            if (cachedRefreshHash == refreshToken.hashCode() && cachedAccessToken != null && cachedAccessExpMs - 60_000L > now) {
                return RefreshExchangeResult(accessToken = cachedAccessToken, httpCode = 200)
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
            .header("User-Agent", TESLA_USER_AGENT)
            .header("X-Tesla-User-Agent", TESLA_USER_AGENT)
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val obj = parseObj(raw)
                if (!resp.isSuccessful) {
                    val err = obj?.get("error")?.jsonPrimitive?.contentOrNull.orEmpty()
                    return@use RefreshExchangeResult(
                        httpCode = resp.code,
                        errorSummary = "auth.tesla.com HTTP ${resp.code}${if (err.isNotBlank()) " ($err)" else ""}"
                    )
                }
                val tok = obj?.get("access_token")?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val rotated = obj?.get("refresh_token")?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.length >= 16 }
                if (tok.isEmpty()) {
                    return@use RefreshExchangeResult(httpCode = resp.code, errorSummary = "empty access_token")
                }
                val expiresSec = (obj?.get("expires_in")?.jsonPrimitive?.longOrNull ?: 28800L).coerceIn(300L, 28800L)
                synchronized(accessCacheLock) {
                    cachedRefreshHash = (rotated ?: refreshToken).hashCode()
                    cachedAccessToken = tok
                    cachedAccessExpMs = System.currentTimeMillis() + expiresSec * 1000L
                }
                RefreshExchangeResult(accessToken = tok, rotatedRefreshToken = rotated, httpCode = 200)
            }
        }.getOrElse {
            RefreshExchangeResult(httpCode = 0, errorSummary = "auth.tesla.com network error")
        }
    }

    private fun extractErrorHint(bodyStr: String): String {
        val obj = parseObj(bodyStr)
        val err = obj?.get("error")?.jsonPrimitive?.contentOrNull.orEmpty()
        return err.take(90)
    }

    private fun fetchFromTeslaHost(
        base: String,
        bearerToken: String,
        vin: String,
        useNumericId: Boolean
    ): RawFetchResult {
        var resolvedVin = SecurePrefsRepository.sanitizeVinKey(vin)
        var targetId = resolvedVin
        if (targetId.isBlank() || useNumericId) {
            val listReq = Request.Builder()
                .url("$base/api/1/vehicles")
                .header("Authorization", "Bearer $bearerToken")
                .header("Accept", "application/json")
                .header("User-Agent", TESLA_USER_AGENT)
                .header("X-Tesla-User-Agent", TESLA_USER_AGENT)
                .get()
                .build()
            val listRes = runCatching {
                httpClient.newCall(listReq).execute().use { resp ->
                    resp.code to (resp.body?.string() ?: "")
                }
            }.getOrNull() ?: return RawFetchResult.Err("network", "$base unreachable")
            val (code, bodyStr) = listRes
            val hint = extractErrorHint(bodyStr)
            if (code == 403 && hint.contains("fleet-api", ignoreCase = true)) {
                return RawFetchResult.Err("owner_api_blocked", "HTTP 403 ($hint)")
            }
            if (code == 401 || code == 403) {
                return RawFetchResult.Err("bad_token", "${base.removePrefix("https://")} HTTP $code${if (hint.isNotBlank()) " · $hint" else ""}")
            }
            if (code !in 200..299) {
                return RawFetchResult.Err("upstream", "${base.removePrefix("https://")} HTTP $code")
            }
            val obj = parseObj(bodyStr)
            val list: JsonArray = runCatching { obj?.get("response")?.jsonArray }.getOrNull()
                ?: return RawFetchResult.Err("no_vehicle")
            val match = list.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
                .firstOrNull { v ->
                    val vVin = v["vin"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    vVin.length == 17 && (resolvedVin.isBlank() || vVin.equals(resolvedVin, ignoreCase = true))
                } ?: return RawFetchResult.Err("no_vehicle")
            resolvedVin = SecurePrefsRepository.sanitizeVinKey(match["vin"]?.jsonPrimitive?.contentOrNull ?: resolvedVin)
            val stateStr = match["state"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
            if (stateStr == "asleep" || stateStr == "offline") {
                return RawFetchResult.Asleep(resolvedVin)
            }
            targetId = if (useNumericId) {
                match["id_s"]?.jsonPrimitive?.contentOrNull
                    ?: match["id"]?.jsonPrimitive?.contentOrNull
                    ?: resolvedVin
            } else {
                resolvedVin
            }
        }
        val dataUrl = if (base.contains("fleet-api", ignoreCase = true)) {
            "$base/api/1/vehicles/$targetId/vehicle_data?endpoints=charge_state%3Bclimate_state%3Bdrive_state%3Blocation_data%3Bvehicle_config%3Bvehicle_state"
        } else {
            "$base/api/1/vehicles/$targetId/vehicle_data"
        }
        val dataReq = Request.Builder()
            .url(dataUrl)
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "application/json")
            .header("User-Agent", TESLA_USER_AGENT)
            .header("X-Tesla-User-Agent", TESLA_USER_AGENT)
            .get()
            .build()
        val dataRes = runCatching {
            httpClient.newCall(dataReq).execute().use { resp ->
                resp.code to (resp.body?.string() ?: "")
            }
        }.getOrNull() ?: return RawFetchResult.Err("network", "$base unreachable")
        val (dCode, dBody) = dataRes
        val dHint = extractErrorHint(dBody)
        if (dCode == 403 && dHint.contains("fleet-api", ignoreCase = true)) {
            return RawFetchResult.Err("owner_api_blocked", "HTTP 403 ($dHint)")
        }
        if (dCode == 401 || dCode == 403) {
            return RawFetchResult.Err("bad_token", "${base.removePrefix("https://")} HTTP $dCode${if (dHint.isNotBlank()) " · $dHint" else ""}")
        }
        if (dCode == 408) return RawFetchResult.Asleep(resolvedVin)
        if (dCode !in 200..299) {
            return RawFetchResult.Err("upstream", "${base.removePrefix("https://")} HTTP $dCode")
        }
        val alerts = if (base.contains("fleet-api", ignoreCase = true)) {
            fetchRecentAlertsCached(base, bearerToken, targetId)
        } else {
            emptyList()
        }
        return RawFetchResult.Ok(resolvedVin, dBody, recentAlerts = alerts)
    }

    private fun fetchRecentAlertsCached(
        base: String,
        bearerToken: String,
        targetId: String
    ): List<VehicleAlertRecord> {
        val cacheKey = targetId.uppercase()
        val now = System.currentTimeMillis()
        synchronized(recentAlertsCache) {
            val cached = recentAlertsCache[cacheKey]
            if (cached != null && (now - cached.first) < RECENT_ALERTS_TTL_MS) {
                return cached.second
            }
        }
        val req = Request.Builder()
            .url("$base/api/1/vehicles/$targetId/recent_alerts")
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "application/json")
            .header("User-Agent", TESLA_USER_AGENT)
            .header("X-Tesla-User-Agent", TESLA_USER_AGENT)
            .get()
            .build()
        val parsed = runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = parseObj(resp.body?.string()) ?: return@use emptyList()
                val respEl = root["response"]
                val arr = runCatching { respEl?.jsonArray }.getOrNull()
                    ?: runCatching { respEl?.jsonObject?.get("alerts")?.jsonArray }.getOrNull()
                    ?: return@use emptyList()
                arr.mapNotNull { el ->
                    val obj = runCatching { el.jsonObject }.getOrNull()
                    val code = obj?.get("name")?.jsonPrimitive?.contentOrNull?.trim()
                        ?: obj?.get("code")?.jsonPrimitive?.contentOrNull?.trim()
                        ?: runCatching { el.jsonPrimitive.contentOrNull?.trim() }.getOrNull()
                        ?: return@mapNotNull null
                    if (code.isBlank()) return@mapNotNull null
                    val rawTime = obj?.get("time")?.jsonPrimitive?.longOrNull
                        ?: obj?.get("timestamp")?.jsonPrimitive?.longOrNull
                        ?: obj?.get("started_at")?.jsonPrimitive?.longOrNull
                    val epochMs = rawTime?.let { if (it in 1L..9_999_999_999L) it * 1000L else it }
                    val lower = code.lowercase()
                    val sev = when {
                        "_f" in lower || "_a" in lower || "hard" in lower || "fault" in lower -> "critical"
                        "_w" in lower || "warn" in lower || "soft" in lower -> "warning"
                        else -> "info"
                    }
                    VehicleAlertRecord(code = code, time = epochMs, severity = sev, source = "fleet")
                }.take(15)
            }
        }.getOrDefault(emptyList())
        synchronized(recentAlertsCache) {
            recentAlertsCache[cacheKey] = now to parsed
        }
        return parsed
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
            if (res.first == 401 || res.first == 403) return RawFetchResult.Err("bad_token", "Tessie HTTP ${res.first}")
            if (res.first !in 200..299) return RawFetchResult.Err("upstream", "Tessie HTTP ${res.first}")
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
        if (dRes.first == 401 || dRes.first == 403) return RawFetchResult.Err("bad_token", "Tessie HTTP ${dRes.first}")
        if (dRes.first == 408) return RawFetchResult.Asleep(resolvedVin)
        if (dRes.first !in 200..299) return RawFetchResult.Err("upstream", "Tessie HTTP ${dRes.first}")
        return RawFetchResult.Ok(resolvedVin, dRes.second)
    }

    private fun tryTeslaHosts(
        bearerToken: String,
        region: String,
        vin: String,
        resolvedProvider: String,
        rotatedRefresh: String?
    ): RawFetchResult {
        val fleetBase = FLEET_REGIONS[region] ?: FLEET_REGIONS.getValue("eu")
        val hosts = if (isFleetScopedJwt(bearerToken)) {
            listOf(
                Triple(fleetBase, false, "fleet"),
                Triple(TESLA_OWNER_VN_BASE, true, "owner-vn"),
                Triple(TESLA_OWNER_BASE, true, "owner")
            )
        } else {
            listOf(
                Triple(TESLA_OWNER_VN_BASE, true, "owner-vn"),
                Triple(TESLA_OWNER_BASE, true, "owner"),
                Triple(fleetBase, false, "fleet")
            )
        }

        var lastErr: RawFetchResult.Err? = null
        var sawOwnerBlocked: RawFetchResult.Err? = null
        for ((host, useId, _) in hosts) {
            when (val r = fetchFromTeslaHost(host, bearerToken, vin, useNumericId = useId)) {
                is RawFetchResult.Ok -> return r.copy(resolvedProvider = resolvedProvider, rotatedRefreshToken = rotatedRefresh)
                is RawFetchResult.Asleep -> return r.copy(resolvedProvider = resolvedProvider, rotatedRefreshToken = rotatedRefresh)
                is RawFetchResult.Err -> {
                    if (r.code == "no_vehicle") return r
                    if (r.code == "owner_api_blocked") sawOwnerBlocked = r
                    lastErr = r
                }
            }
        }
        return sawOwnerBlocked ?: lastErr ?: RawFetchResult.Err("bad_token")
    }

    private fun exchangeFleetRefreshToken(refreshToken: String, region: String): RefreshExchangeResult {
        val now = System.currentTimeMillis()
        synchronized(accessCacheLock) {
            if (cachedRefreshHash == refreshToken.hashCode() && cachedAccessToken != null && cachedAccessExpMs - 60_000L > now) {
                return RefreshExchangeResult(accessToken = cachedAccessToken, httpCode = 200)
            }
        }
        val body = buildJsonObject {
            put("refresh_token", refreshToken)
            put("region", region)
        }.toString()
        val req = Request.Builder()
            .url("${serverBaseUrl()}/api/tesla-fleet/refresh")
            .header("Accept", "application/json")
            .post(body.toRequestBody(jsonMediaType))
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                val obj = parseObj(resp.body?.string())
                if (!resp.isSuccessful || obj?.get("ok")?.jsonPrimitive?.booleanOrNull != true) {
                    val err = obj?.get("error")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val detail = obj?.get("detail")?.jsonPrimitive?.contentOrNull.orEmpty()
                    return@use RefreshExchangeResult(
                        httpCode = resp.code,
                        errorSummary = listOf("Fleet HTTP ${resp.code}", err, detail).filter { it.isNotBlank() }.joinToString(" · ")
                    )
                }
                val tok = obj["access_token"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val rotated = obj["refresh_token"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.length >= 16 }
                if (tok.length < 16) {
                    return@use RefreshExchangeResult(httpCode = resp.code, errorSummary = "empty access_token")
                }
                val expiresSec = (obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 28800L).coerceIn(300L, 28800L)
                synchronized(accessCacheLock) {
                    cachedRefreshHash = (rotated ?: refreshToken).hashCode()
                    cachedAccessToken = tok
                    cachedAccessExpMs = System.currentTimeMillis() + expiresSec * 1000L
                }
                RefreshExchangeResult(accessToken = tok, rotatedRefreshToken = rotated, httpCode = 200)
            }
        }.getOrElse {
            RefreshExchangeResult(httpCode = 0, errorSummary = "Fleet refresh network error")
        }
    }

    private fun tryFleetRegions(
        bearerToken: String,
        preferredRegion: String,
        vin: String,
        rotatedRefresh: String? = null
    ): RawFetchResult {
        val ordered = listOf(preferredRegion.lowercase(), "eu", "na", "ap")
            .filter { it in FLEET_REGIONS }
            .distinct()
        var lastErr: RawFetchResult.Err? = null
        for (reg in ordered) {
            val host = FLEET_REGIONS.getValue(reg)
            when (val r = fetchFromTeslaHost(host, bearerToken, vin, useNumericId = false)) {
                is RawFetchResult.Ok -> return r.copy(
                    resolvedProvider = "tesla_fleet",
                    rotatedRefreshToken = rotatedRefresh,
                    resolvedRegion = reg
                )
                is RawFetchResult.Asleep -> return r.copy(
                    resolvedProvider = "tesla_fleet",
                    rotatedRefreshToken = rotatedRefresh,
                    resolvedRegion = reg
                )
                is RawFetchResult.Err -> {
                    if (r.code == "no_vehicle") return r
                    lastErr = r
                }
            }
        }
        return lastErr ?: RawFetchResult.Err("bad_token")
    }

    private fun fetchRawFromProvider(
        rawToken: String,
        provider: String,
        region: String,
        vin: String
    ): RawFetchResult {
        if (provider == "teslemetry") return fetchFromTeslaHost(TESLEMETRY_BASE, rawToken, vin, useNumericId = false)
        if (provider == "tessie") return fetchFromTessie(rawToken, vin)

        if (provider == "tesla_fleet") {
            val ex = exchangeFleetRefreshToken(rawToken, region)
            if (ex.accessToken != null) {
                val res = tryFleetRegions(ex.accessToken, region, vin, ex.rotatedRefreshToken)
                if (res is RawFetchResult.Err && res.code == "bad_token") clearAccessCache()
                return res
            }
            if (looksLikeTeslaAccessJwt(rawToken)) {
                return tryFleetRegions(rawToken, region, vin, null)
            }
            return RawFetchResult.Err("bad_token", ex.errorSummary)
        }

        if (provider == "tesla_refresh") {
            val ex = exchangeRefreshToken(rawToken)
            if (ex.accessToken != null) {
                val res = tryTeslaHosts(ex.accessToken, region, vin, "tesla_refresh", ex.rotatedRefreshToken)
                if (res is RawFetchResult.Err && (res.code == "bad_token" || res.code == "owner_api_blocked")) {
                    clearAccessCache()
                }
                return res
            }
            // If user accidentally pasted SSO Access Token while "Tesla Refresh" was selected, try it directly as Access Token!
            if (looksLikeTeslaAccessJwt(rawToken)) {
                val direct = tryTeslaHosts(rawToken, region, vin, "tesla_access", null)
                if (direct is RawFetchResult.Ok || direct is RawFetchResult.Asleep) return direct
            }
            return RawFetchResult.Err("bad_token", ex.errorSummary)
        }

        // Direct Tesla Access Token
        return tryTeslaHosts(rawToken, region, vin, "tesla_access", null)
    }

    companion object {
        private const val TESLA_TOKEN_URL = "https://auth.tesla.com/oauth2/v3/token"
        private const val TESLA_OWNER_VN_BASE = "https://owner-api.vn.teslamotors.com"
        private const val TESLA_OWNER_BASE = "https://owner-api.teslamotors.com"
        private const val TESLEMETRY_BASE = "https://api.teslemetry.com"
        private const val TESSIE_BASE = "https://api.tessie.com"
        private const val TESLA_USER_AGENT = "TeslaApp/4.39.5"
        private val FLEET_REGIONS = mapOf(
            "eu" to "https://fleet-api.prd.eu.vn.cloud.tesla.com",
            "na" to "https://fleet-api.prd.na.vn.cloud.tesla.com",
            "ap" to "https://fleet-api.prd.ap.vn.cloud.tesla.com"
        )

        private const val RECENT_ALERTS_TTL_MS = 180_000L
        private val recentAlertsCache = mutableMapOf<String, Pair<Long, List<VehicleAlertRecord>>>()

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
            synchronized(recentAlertsCache) {
                recentAlertsCache.clear()
            }
        }
    }
}
