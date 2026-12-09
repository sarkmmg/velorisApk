package com.teslakey.companion.server

import com.teslakey.companion.telemetry.TelemetryMapper
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

sealed class QrParseResult {
    data class Valid(val code: String, val key: String) : QrParseResult()
    data object MissingKey : QrParseResult()
    data object Invalid : QrParseResult()
}

sealed class PairJoinResult {
    data class Success(
        val code: String,
        val token: String,
        val syncedEmail: String? = null,
        val syncedName: String? = null
    ) : PairJoinResult()
    data class Error(val message: String) : PairJoinResult()
}

sealed class VehicleUploadResult {
    data object Success : VehicleUploadResult()
    data class Unauthorized(val message: String) : VehicleUploadResult()
    data class BadRequest(val message: String) : VehicleUploadResult()
    data class NetworkError(val message: String) : VehicleUploadResult()
}

@Serializable
private data class PairJoinBody(
    val code: String,
    val key: String,
    val deviceId: String,
    val accountEmail: String? = null,
    val accountName: String? = null
)

class TeslaMediaServerClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun joinPairing(
        code: String,
        key: String,
        deviceId: String,
        serverBaseUrl: String = SERVER_BASE,
        accountEmail: String? = null,
        accountName: String? = null
    ): PairJoinResult =
        withContext(Dispatchers.IO) {
            val base = serverBaseUrl.trim().trimEnd('/').ifEmpty { SERVER_BASE }
            val payloadJson = json.encodeToString(
                PairJoinBody.serializer(),
                PairJoinBody(
                    code = code,
                    key = key,
                    deviceId = deviceId,
                    accountEmail = accountEmail?.takeIf { it.isNotBlank() },
                    accountName = accountName?.takeIf { it.isNotBlank() }
                )
            )
            val request = Request.Builder()
                .url("$base/api/pair/join")
                .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build()

            try {
                httpClient.newCall(request).execute().use { response ->
                    val rawBody = response.body?.string().orEmpty()
                    val parsed = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                    if (response.isSuccessful) {
                        val ok = parsed?.get("ok")?.jsonPrimitive?.booleanOrNull == true
                        val token = parsed?.get("token")?.jsonPrimitive?.content?.trim().orEmpty()
                        val accountObj = runCatching { parsed?.get("account")?.jsonObject }.getOrNull()
                        val syncedEmail = accountObj?.get("email")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        val syncedName = accountObj?.get("displayName")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                        if (ok && token.isNotEmpty()) {
                            PairJoinResult.Success(
                                code = code,
                                token = token,
                                syncedEmail = syncedEmail,
                                syncedName = syncedName
                            )
                        } else {
                            val err = extractServerMessage(rawBody) ?: "Invalid pairing response"
                            PairJoinResult.Error(err)
                        }
                    } else {
                        val err = extractServerMessage(rawBody) ?: "HTTP ${response.code}"
                        PairJoinResult.Error(err)
                    }
                }
            } catch (e: IOException) {
                PairJoinResult.Error(e.message ?: "Network error while joining")
            }
        }

    suspend fun uploadVehicleTelemetry(
        code: String,
        token: String,
        payload: VehicleTelemetryPayload,
        serverBaseUrl: String = SERVER_BASE
    ): VehicleUploadResult = withContext(Dispatchers.IO) {
        val base = serverBaseUrl.trim().trimEnd('/').ifEmpty { SERVER_BASE }
        val bodyJson = TelemetryMapper.encodePayloadJson(payload)
        val request = Request.Builder()
            .url("$base/api/pair/vehicle")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("X-Pair-Token", token)
            .header("X-Pair-Code", code)
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> VehicleUploadResult.Success
                    response.code == 401 -> VehicleUploadResult.Unauthorized(PAIRING_EXPIRED_MESSAGE)
                    response.code == 400 -> VehicleUploadResult.BadRequest(
                        extractServerMessage(rawBody) ?: "HTTP 400"
                    )
                    else -> VehicleUploadResult.NetworkError(
                        extractServerMessage(rawBody) ?: "HTTP ${response.code}"
                    )
                }
            }
        } catch (e: IOException) {
            VehicleUploadResult.NetworkError(e.message ?: "Network error")
        }
    }

    private fun extractServerMessage(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
        return obj?.get("error")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: obj?.get("message")?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: rawBody.take(180).trim().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val SERVER_BASE = "https://teslamedia.onrender.com"
        const val PAIRING_EXPIRED_MESSAGE = "Pairing expired - scan the QR again"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HEX_KEY_REGEX = Regex("^[0-9a-fA-F]{16,}$")

        fun parsePairingQrUrl(raw: String): QrParseResult {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return QrParseResult.Invalid

            val queryString = runCatching {
                val uri = URI(trimmed)
                uri.rawQuery
            }.getOrNull() ?: trimmed.substringAfter('?', missingDelimiterValue = "")

            if (queryString.isBlank()) return QrParseResult.Invalid

            val params = mutableMapOf<String, String>()
            for (part in queryString.split('&')) {
                if (part.isBlank()) continue
                val eqIdx = part.indexOf('=')
                if (eqIdx <= 0) continue
                val name = URLDecoder.decode(part.substring(0, eqIdx), StandardCharsets.UTF_8.name())
                val value = URLDecoder.decode(part.substring(eqIdx + 1), StandardCharsets.UTF_8.name())
                params[name] = value
            }

            val pairCode = params["pair"]?.trim().orEmpty().uppercase()
            val key = params["k"]?.trim().orEmpty()

            if (pairCode.isBlank()) return QrParseResult.Invalid
            if (key.isBlank() || !HEX_KEY_REGEX.matches(key)) return QrParseResult.MissingKey
            return QrParseResult.Valid(code = pairCode, key = key)
        }
    }
}
