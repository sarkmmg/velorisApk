package com.teslakey.companion.server

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.teslakey.companion.data.SecurePrefsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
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
    val vaultReady: Boolean = true,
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
    val chargingState: String
)

sealed class TeslaVaultTelemetryResult {
    data class Success(val summary: TeslaVaultTelemetrySummary) : TeslaVaultTelemetryResult()
    data class Error(val code: String) : TeslaVaultTelemetryResult()
}

/**
 * Zero-leak HTTPS client for TeslaMedia's server-side AES-256-GCM Tesla Token Vault.
 *
 * Security invariants:
 * - Authenticates with the signed-in Firebase Auth ID token (verified cryptographically on server).
 * - Never persists the raw Tesla token on device disk or SharedPreferences.
 * - Never logs tokens, headers, or request/response bodies.
 * - Server encrypts with AES-256-GCM + HKDF-SHA256 and never returns the token back.
 */
class TeslaTokenVaultClient(
    private val baseUrl: String = SecurePrefsRepository.DEFAULT_SERVER_BASE_URL,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private fun getFirebaseIdToken(forceRefresh: Boolean = false): String? {
        return runCatching {
            val user = FirebaseAuth.getInstance().currentUser ?: return null
            Tasks.await(user.getIdToken(forceRefresh), 8, TimeUnit.SECONDS)?.token?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun parseObj(raw: String?): JsonObject? {
        if (raw.isNullOrBlank()) return null
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun parseStatus(obj: JsonObject): TeslaVaultStatus {
        return TeslaVaultStatus(
            configured = obj["configured"]?.jsonPrimitive?.booleanOrNull == true,
            vaultReady = obj["vaultReady"]?.jsonPrimitive?.booleanOrNull != false,
            provider = obj["provider"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "tesla_refresh" },
            region = obj["region"]?.jsonPrimitive?.contentOrNull.orEmpty().ifBlank { "eu" },
            vin = obj["vin"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            updatedAt = obj["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L
        )
    }

    private fun executeAuthed(buildReq: (idToken: String) -> Request): Pair<Int, JsonObject?>? {
        val firstToken = getFirebaseIdToken(false) ?: return null
        val first = runCatching {
            httpClient.newCall(buildReq(firstToken)).execute().use { resp ->
                resp.code to parseObj(resp.body?.string())
            }
        }.getOrNull() ?: return 0 to null
        if (first.first == 401) {
            val errCode = first.second?.get("error")?.jsonPrimitive?.contentOrNull
            if (errCode == "unauthorized" || errCode.isNullOrBlank()) {
                val refreshed = getFirebaseIdToken(true)
                if (!refreshed.isNullOrBlank() && refreshed != firstToken) {
                    return runCatching {
                        httpClient.newCall(buildReq(refreshed)).execute().use { resp ->
                            resp.code to parseObj(resp.body?.string())
                        }
                    }.getOrElse { 0 to null }
                }
            }
        }
        return first
    }

    suspend fun getStatus(): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        val result = executeAuthed { idToken ->
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/me/tesla-token")
                .header("Authorization", "Bearer $idToken")
                .header("Cache-Control", "no-store")
                .get()
                .build()
        } ?: return@withContext TeslaVaultStatusResult.Error("auth_required")
        val (code, obj) = result
        if (code == 0) return@withContext TeslaVaultStatusResult.Error("network")
        if (code in 200..299 && obj != null && obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
            TeslaVaultStatusResult.Success(parseStatus(obj))
        } else {
            val err = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: "http_$code"
            TeslaVaultStatusResult.Error(err)
        }
    }

    suspend fun saveToken(
        rawToken: String,
        provider: String,
        region: String,
        vin: String
    ): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        val trimmed = rawToken.trim()
        if (trimmed.length < 16) return@withContext TeslaVaultStatusResult.Error("bad_token")
        val payload = buildJsonObject {
            put("token", trimmed)
            put("provider", provider)
            put("region", region)
            if (vin.isNotBlank()) put("vin", vin.trim().uppercase())
            put("verify", true)
        }.toString()
        val result = executeAuthed { idToken ->
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/me/tesla-token")
                .header("Authorization", "Bearer $idToken")
                .header("Cache-Control", "no-store")
                .post(payload.toRequestBody(jsonMediaType))
                .build()
        } ?: return@withContext TeslaVaultStatusResult.Error("auth_required")
        val (code, obj) = result
        if (code == 0) return@withContext TeslaVaultStatusResult.Error("network")
        if (code in 200..299 && obj != null && obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
            TeslaVaultStatusResult.Success(parseStatus(obj))
        } else {
            val err = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: "http_$code"
            TeslaVaultStatusResult.Error(err)
        }
    }

    suspend fun deleteToken(): TeslaVaultStatusResult = withContext(Dispatchers.IO) {
        val result = executeAuthed { idToken ->
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/me/tesla-token")
                .header("Authorization", "Bearer $idToken")
                .header("Cache-Control", "no-store")
                .delete()
                .build()
        } ?: return@withContext TeslaVaultStatusResult.Error("auth_required")
        val (code, obj) = result
        if (code == 0) return@withContext TeslaVaultStatusResult.Error("network")
        if (code in 200..299 && obj != null && obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
            TeslaVaultStatusResult.Success(parseStatus(obj))
        } else {
            val err = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: "http_$code"
            TeslaVaultStatusResult.Error(err)
        }
    }

    suspend fun fetchLiveTelemetry(): TeslaVaultTelemetryResult = withContext(Dispatchers.IO) {
        val result = executeAuthed { idToken ->
            Request.Builder()
                .url("${baseUrl.trimEnd('/')}/api/me/tesla-token/data")
                .header("Authorization", "Bearer $idToken")
                .header("Cache-Control", "no-store")
                .get()
                .build()
        } ?: return@withContext TeslaVaultTelemetryResult.Error("auth_required")
        val (code, obj) = result
        if (code == 0) return@withContext TeslaVaultTelemetryResult.Error("network")
        if (code in 200..299 && obj != null && obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
            val data = obj["data"]?.jsonObject
            val rangeMi = data?.get("range_mi")?.jsonPrimitive?.doubleOrNull
            val chargingObj = runCatching { data?.get("charging")?.jsonObject }.getOrNull()
            val summary = TeslaVaultTelemetrySummary(
                vin = obj["vin"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                provider = obj["provider"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                batteryPct = data?.get("battery_level")?.jsonPrimitive?.doubleOrNull?.toInt(),
                rangeKm = rangeMi?.let { kotlin.math.round(it * 1.609344).toInt() },
                insideTempC = data?.get("inside_temp")?.jsonPrimitive?.doubleOrNull,
                outsideTempC = data?.get("outside_temp")?.jsonPrimitive?.doubleOrNull,
                locked = data?.get("locked")?.jsonPrimitive?.booleanOrNull,
                chargingState = chargingObj?.get("state")?.jsonPrimitive?.contentOrNull.orEmpty()
            )
            TeslaVaultTelemetryResult.Success(summary)
        } else {
            val err = obj?.get("error")?.jsonPrimitive?.contentOrNull ?: "http_$code"
            TeslaVaultTelemetryResult.Error(err)
        }
    }
}
