package com.teslakey.companion.data

import android.content.Context
import android.os.Build
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

@Serializable
data class VehicleGarageEntry(
    val vin: String,
    val nickname: String = "",
    val modelId: String = "modely",
    val paintHex: String = "#E4E4E7",
    val tpmsMinBar: Double = SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR
)

@Serializable
data class TrustedDeviceRecord(
    val deviceId: String,
    val label: String,
    val trusted: Boolean = true,
    val lastSeen: Long = System.currentTimeMillis()
)

@Serializable
data class MediaHistoryRecord(
    val id: String,
    val title: String,
    val artist: String = "",
    val source: String = "S3XY Drive",
    val playedAt: Long = System.currentTimeMillis()
)

/**
 * Stores permanent Firebase RTDB user namespace, Multi-VIN garage (with per-VIN tpmsMinBar),
 * theme preferences, and BLE Phone Key settings inside EncryptedSharedPreferences.
 */
class SecurePrefsRepository(context: Context) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val prefs = createEncryptedPrefsSafely(context.applicationContext)

    private fun createEncryptedPrefsSafely(appContext: Context): android.content.SharedPreferences {
        fun build(): android.content.SharedPreferences {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }
        return try {
            build()
        } catch (_: Exception) {
            // Recover from corrupted EncryptedSharedPreferences or invalidated AndroidKeyStore alias
            runCatching { appContext.deleteSharedPreferences(PREFS_NAME) }
            runCatching {
                val ks = java.security.KeyStore.getInstance("AndroidKeyStore")
                ks.load(null)
                ks.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
            build()
        }
    }

    init {
        // Clean up any deprecated temporary pairing keys
        if (prefs.contains(LEGACY_PAIR_CODE) || prefs.contains(LEGACY_PAIR_TOKEN)) {
            prefs.edit()
                .remove(LEGACY_PAIR_CODE)
                .remove(LEGACY_PAIR_TOKEN)
                .remove(LEGACY_PAIR_STATUS)
                .apply()
        }
        if (!prefs.getBoolean(KEY_PROXIMITY_V3_SAFE_DEFAULT, false)) {
            prefs.edit()
                .putBoolean(KEY_PASSIVE_PHONE_KEY, false)
                .putBoolean(KEY_PROXIMITY_V3_SAFE_DEFAULT, true)
                .apply()
        }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim()
        if (!existing.isNullOrBlank()) return existing
        val generated = "and_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    fun defaultDeviceLabel(): String {
        val brand = Build.MANUFACTURER?.trim().orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL?.trim().orEmpty()
        return listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Android Phone" }
    }

    fun saveBridgeConfig(config: BridgeConfig) {
        val normalizedUrl = normalizeServerBaseUrl(config.serverBaseUrl)
        val sanitizedOrder = sanitizeQuickControlsOrder(config.quickControlsOrder)
        val sanitizedVehicles = normalizeGarage(config.vehicles, config.vin, config.vehicleModelId, config.vehiclePaintHex)
        val activeVin = config.vin.trim().uppercase().ifBlank { sanitizedVehicles.firstOrNull()?.vin.orEmpty() }
        val activeVehicle = sanitizedVehicles.firstOrNull { it.vin.equals(activeVin, ignoreCase = true) }

        prefs.edit()
            .putString(KEY_VEHICLE_ID, config.vehicleId.trim())
            .putString(KEY_VIN, activeVin)
            .putString(KEY_BLE_VEHICLE_KEY, config.bleVehicleKey.trim())
            .putBoolean(KEY_PASSIVE_PHONE_KEY, config.passivePhoneKeyEnabled)
            .putBoolean(KEY_CAR_GATEWAY_MODE, config.isCarGatewayMode)
            .putBoolean(KEY_BLE_ENABLED, config.bleEnabled)
            .putBoolean(KEY_ENROLLED, config.isKeyEnrolled)
            .putString(
                KEY_LOCAL_ENROLLED_VINS,
                config.enrolledLocalVins
                    .map { sanitizeVinKey(it) }
                    .filter { it.length == 17 }
                    .distinct()
                    .joinToString(",")
            )
            .putBoolean(KEY_REQUIRE_BIOMETRIC, config.requireBiometricConfirmation)
            .putBoolean(KEY_UPLOAD_TELEMETRY, config.uploadTelemetryEnabled)
            .putBoolean(KEY_AUTO_FORWARD_NAV, config.autoForwardNavEnabled)
            .putLong(KEY_LAST_UPLOAD_MS, config.lastUploadEpochMs)
            .putString(KEY_LAST_UPLOAD_ERROR, config.lastUploadError)
            .putBoolean(KEY_ONBOARDING_DONE, config.onboardingCompleted)
            .putString(KEY_VEHICLE_MODEL_ID, activeVehicle?.modelId ?: config.vehicleModelId)
            .putString(KEY_VEHICLE_PAINT_HEX, activeVehicle?.paintHex ?: config.vehiclePaintHex)
            .putString(KEY_SERVER_BASE_URL, normalizedUrl)
            .putString(KEY_QUICK_CONTROLS_ORDER, sanitizedOrder.joinToString(","))
            .putString(KEY_GOOGLE_EMAIL, config.googleAccountEmail.trim())
            .putString(KEY_GOOGLE_NAME, config.googleAccountName.trim())
            .putString(KEY_LINKED_USER_KEY, config.linkedUserKey.trim())
            .putString(KEY_PERSONAL_THEME, normalizePersonalTheme(config.personalTheme))
            .putString(KEY_GLOBAL_DEFAULT_THEME, normalizeThemeMode(config.globalDefaultTheme))
            .putString(KEY_VEHICLES_JSON, json.encodeToString(ListSerializer(VehicleGarageEntry.serializer()), sanitizedVehicles))
            .apply()
    }

    fun loadBridgeConfig(): BridgeConfig {
        val deviceId = getOrCreateDeviceId()
        val rawOrder = prefs.getString(KEY_QUICK_CONTROLS_ORDER, null)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: DEFAULT_QUICK_CONTROLS_ORDER

        val savedVin = (prefs.getString(KEY_VIN, "") ?: "").trim().uppercase()
        val savedModelId = prefs.getString(KEY_VEHICLE_MODEL_ID, "") ?: ""
        val savedPaintHex = prefs.getString(KEY_VEHICLE_PAINT_HEX, "#E4E4E7") ?: "#E4E4E7"

        val parsedVehicles = runCatching {
            val rawJson = prefs.getString(KEY_VEHICLES_JSON, null)
            if (!rawJson.isNullOrBlank()) {
                json.decodeFromString(ListSerializer(VehicleGarageEntry.serializer()), rawJson)
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())

        val vehicles = normalizeGarage(parsedVehicles, savedVin, savedModelId, savedPaintHex)
        val activeVin = savedVin.ifBlank { vehicles.firstOrNull()?.vin.orEmpty() }
        val activeVehicle = vehicles.firstOrNull { it.vin.equals(activeVin, ignoreCase = true) }

        val email = (prefs.getString(KEY_GOOGLE_EMAIL, "") ?: "").trim()
        val linkedKey = (prefs.getString(KEY_LINKED_USER_KEY, "") ?: "").trim()
        val resolvedUserKey = resolveUserKey(email = email, linkedUserKey = linkedKey, deviceId = deviceId)

        val legacyGlobalEnrolled = prefs.getBoolean(KEY_ENROLLED, false)
        val hasLocalEnrolledVinsKey = prefs.contains(KEY_LOCAL_ENROLLED_VINS)
        val parsedLocalEnrolledVins = (prefs.getString(KEY_LOCAL_ENROLLED_VINS, null) ?: "")
            .split(",")
            .map { sanitizeVinKey(it) }
            .filter { it.length == 17 }
            .toSet()
        val localEnrolledVins = if (!hasLocalEnrolledVinsKey && legacyGlobalEnrolled && activeVin.length == 17) {
            prefs.edit().putString(KEY_LOCAL_ENROLLED_VINS, activeVin).apply()
            setOf(activeVin)
        } else {
            parsedLocalEnrolledVins
        }

        return BridgeConfig(
            vehicleId = prefs.getString(KEY_VEHICLE_ID, "") ?: "",
            vin = activeVin,
            bleVehicleKey = (prefs.getString(KEY_BLE_VEHICLE_KEY, "") ?: "").trim(),
            passivePhoneKeyEnabled = prefs.getBoolean(KEY_PASSIVE_PHONE_KEY, false),
            isCarGatewayMode = prefs.getBoolean(KEY_CAR_GATEWAY_MODE, false),
            bleEnabled = prefs.getBoolean(KEY_BLE_ENABLED, true),
            isKeyEnrolled = legacyGlobalEnrolled,
            enrolledLocalVins = localEnrolledVins,
            requireBiometricConfirmation = prefs.getBoolean(KEY_REQUIRE_BIOMETRIC, false),
            deviceId = deviceId,
            uploadTelemetryEnabled = prefs.getBoolean(KEY_UPLOAD_TELEMETRY, true),
            autoForwardNavEnabled = prefs.getBoolean(KEY_AUTO_FORWARD_NAV, true),
            lastUploadEpochMs = prefs.getLong(KEY_LAST_UPLOAD_MS, 0L),
            lastUploadError = prefs.getString(KEY_LAST_UPLOAD_ERROR, "") ?: "",
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            vehicleModelId = activeVehicle?.modelId ?: savedModelId,
            vehiclePaintHex = activeVehicle?.paintHex ?: savedPaintHex,
            tpmsMinBar = activeVehicle?.tpmsMinBar ?: DEFAULT_TPMS_MIN_BAR,
            vehicles = vehicles,
            serverBaseUrl = normalizeServerBaseUrl(
                prefs.getString(KEY_SERVER_BASE_URL, DEFAULT_SERVER_BASE_URL) ?: DEFAULT_SERVER_BASE_URL
            ),
            quickControlsOrder = sanitizeQuickControlsOrder(rawOrder),
            googleAccountEmail = email,
            googleAccountName = prefs.getString(KEY_GOOGLE_NAME, "") ?: "",
            linkedUserKey = linkedKey,
            userKey = resolvedUserKey,
            personalTheme = normalizePersonalTheme(prefs.getString(KEY_PERSONAL_THEME, "") ?: ""),
            globalDefaultTheme = normalizeThemeMode(prefs.getString(KEY_GLOBAL_DEFAULT_THEME, THEME_S3XY) ?: THEME_S3XY),
            ventAutoCloseMinutes = prefs.getInt(KEY_VENT_AUTO_CLOSE_MINUTES, 0).coerceIn(0, 240),
            taxiNavForwardTarget = getTaxiNavForwardTarget()
        )
    }

    fun upsertVehicle(entry: VehicleGarageEntry, makeActive: Boolean = true): BridgeConfig {
        val current = loadBridgeConfig()
        val cleanVin = sanitizeVinKey(entry.vin)
        if (cleanVin.isEmpty()) return current
        val normalizedEntry = entry.copy(
            vin = cleanVin,
            tpmsMinBar = clampTpmsMinBar(entry.tpmsMinBar)
        )
        val existingIdx = current.vehicles.indexOfFirst { it.vin.equals(cleanVin, ignoreCase = true) }
        val updatedList = current.vehicles.toMutableList()
        if (existingIdx >= 0) {
            updatedList[existingIdx] = normalizedEntry
        } else {
            updatedList.add(normalizedEntry)
        }
        val next = if (makeActive) {
            current.copy(
                vin = cleanVin,
                vehicleModelId = normalizedEntry.modelId,
                vehiclePaintHex = normalizedEntry.paintHex,
                tpmsMinBar = normalizedEntry.tpmsMinBar,
                vehicles = updatedList
            )
        } else {
            current.copy(vehicles = updatedList)
        }
        saveBridgeConfig(next)
        return loadBridgeConfig()
    }

    fun selectActiveVehicle(vin: String): BridgeConfig {
        val current = loadBridgeConfig()
        val cleanVin = sanitizeVinKey(vin)
        val match = current.vehicles.firstOrNull { it.vin.equals(cleanVin, ignoreCase = true) }
            ?: return current
        val next = current.copy(
            vin = match.vin,
            vehicleModelId = match.modelId,
            vehiclePaintHex = match.paintHex,
            tpmsMinBar = match.tpmsMinBar
        )
        saveBridgeConfig(next)
        return loadBridgeConfig()
    }

    fun deleteVehicle(vin: String): BridgeConfig {
        val current = loadBridgeConfig()
        val cleanVin = sanitizeVinKey(vin)
        if (cleanVin.isEmpty()) return current
        val remaining = current.vehicles.filterNot { it.vin.equals(cleanVin, ignoreCase = true) }
        val updatedEnrolled = current.enrolledLocalVins.filterNot { sanitizeVinKey(it) == cleanVin }.toSet()
        clearBleHandshake(cleanVin)
        val deletingActive = current.vin.equals(cleanVin, ignoreCase = true)
        val nextActive = if (deletingActive) remaining.firstOrNull() else remaining.firstOrNull {
            it.vin.equals(current.vin, ignoreCase = true)
        }
        val nextVin = if (deletingActive) nextActive?.vin.orEmpty() else current.vin
        val nextEnrolledFlag = if (nextVin.length == 17) nextVin in updatedEnrolled else false
        val next = current.copy(
            vin = nextVin,
            vehicleModelId = nextActive?.modelId ?: if (deletingActive) "" else current.vehicleModelId,
            vehiclePaintHex = nextActive?.paintHex ?: current.vehiclePaintHex,
            tpmsMinBar = nextActive?.tpmsMinBar ?: DEFAULT_TPMS_MIN_BAR,
            vehicles = remaining,
            enrolledLocalVins = updatedEnrolled,
            isKeyEnrolled = nextEnrolledFlag
        )
        saveBridgeConfig(next)
        return loadBridgeConfig()
    }

    fun updateActiveVehicleTpmsMinBar(minBar: Double): BridgeConfig {
        val current = loadBridgeConfig()
        val clamped = clampTpmsMinBar(minBar)
        val activeVin = sanitizeVinKey(current.vin)
        val updatedList = if (activeVin.isNotEmpty()) {
            val found = current.vehicles.any { it.vin.equals(activeVin, ignoreCase = true) }
            if (found) {
                current.vehicles.map {
                    if (it.vin.equals(activeVin, ignoreCase = true)) it.copy(tpmsMinBar = clamped) else it
                }
            } else {
                current.vehicles + VehicleGarageEntry(
                    vin = activeVin,
                    modelId = current.vehicleModelId.ifBlank { "modely" },
                    paintHex = current.vehiclePaintHex,
                    tpmsMinBar = clamped
                )
            }
        } else {
            current.vehicles
        }
        saveBridgeConfig(current.copy(tpmsMinBar = clamped, vehicles = updatedList))
        return loadBridgeConfig()
    }

    fun saveVehicleAppearance(modelId: String, paintHex: String): BridgeConfig {
        val current = loadBridgeConfig()
        val activeVin = sanitizeVinKey(current.vin)
        val updatedList = if (activeVin.isNotEmpty()) {
            val found = current.vehicles.any { it.vin.equals(activeVin, ignoreCase = true) }
            if (found) {
                current.vehicles.map {
                    if (it.vin.equals(activeVin, ignoreCase = true)) {
                        it.copy(modelId = modelId, paintHex = paintHex)
                    } else it
                }
            } else {
                current.vehicles + VehicleGarageEntry(
                    vin = activeVin,
                    modelId = modelId,
                    paintHex = paintHex,
                    tpmsMinBar = current.tpmsMinBar
                )
            }
        } else {
            current.vehicles
        }
        saveBridgeConfig(
            current.copy(
                vehicleModelId = modelId,
                vehiclePaintHex = paintHex,
                vehicles = updatedList
            )
        )
        return loadBridgeConfig()
    }

    fun saveQuickControlsOrder(order: List<String>) {
        val sanitized = sanitizeQuickControlsOrder(order)
        prefs.edit().putString(KEY_QUICK_CONTROLS_ORDER, sanitized.joinToString(",")).apply()
    }

    fun saveGoogleAccount(email: String, displayName: String = ""): BridgeConfig {
        val cleanEmail = email.trim()
        prefs.edit()
            .putString(KEY_GOOGLE_EMAIL, cleanEmail)
            .putString(KEY_GOOGLE_NAME, displayName.trim())
            .putString(KEY_LINKED_USER_KEY, "")
            .apply()
        return loadBridgeConfig()
    }

    fun saveLinkedUserKey(userKey: String, email: String = ""): BridgeConfig {
        val cleanKey = userKey.trim().lowercase(java.util.Locale.US).replace(Regex("[^a-z0-9_-]"), "_")
        val editor = prefs.edit().putString(KEY_LINKED_USER_KEY, cleanKey)
        if (email.trim().contains("@")) {
            editor.putString(KEY_GOOGLE_EMAIL, email.trim())
        }
        editor.apply()
        return loadBridgeConfig()
    }

    fun saveFirebaseIdToken(idToken: String?) {
        val clean = idToken?.trim().orEmpty()
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_FIREBASE_ID_TOKEN).apply()
        } else {
            prefs.edit().putString(KEY_FIREBASE_ID_TOKEN, clean).apply()
        }
    }

    fun getFirebaseIdToken(): String? {
        return prefs.getString(KEY_FIREBASE_ID_TOKEN, null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun signOutAccount(): BridgeConfig {
        prefs.edit()
            .putString(KEY_GOOGLE_EMAIL, "")
            .putString(KEY_GOOGLE_NAME, "")
            .putString(KEY_LINKED_USER_KEY, "")
            .remove(KEY_FIREBASE_ID_TOKEN)
            .apply()
        return loadBridgeConfig()
    }

    fun savePersonalTheme(theme: String): BridgeConfig {
        prefs.edit().putString(KEY_PERSONAL_THEME, normalizePersonalTheme(theme)).apply()
        return loadBridgeConfig()
    }

    fun saveGlobalDefaultTheme(theme: String): BridgeConfig {
        prefs.edit().putString(KEY_GLOBAL_DEFAULT_THEME, normalizeThemeMode(theme)).apply()
        return loadBridgeConfig()
    }

    fun saveVentAutoCloseMinutes(minutes: Int): BridgeConfig {
        val clamped = minutes.coerceIn(0, 240)
        prefs.edit().putInt(KEY_VENT_AUTO_CLOSE_MINUTES, clamped).apply()
        return loadBridgeConfig()
    }

    fun setUploadTelemetryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_UPLOAD_TELEMETRY, enabled).apply()
    }

    fun setAutoForwardNavEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_FORWARD_NAV, enabled).apply()
    }

    fun recordUploadSuccess(epochMs: Long) {
        prefs.edit()
            .putLong(KEY_LAST_UPLOAD_MS, epochMs)
            .putString(KEY_LAST_UPLOAD_ERROR, "")
            .apply()
    }

    fun recordUploadError(message: String) {
        prefs.edit().putString(KEY_LAST_UPLOAD_ERROR, message).apply()
    }

    fun setKeyEnrolled(enrolled: Boolean) {
        val current = loadBridgeConfig()
        markVinKeyEnrolledLocally(current.vin, enrolled)
    }

    /**
     * Marks BLE key enrollment strictly locally on THIS phone for [vin].
     * Never synced to or from Firebase RTDB so each phone maintains its own independent ECDSA key.
     */
    fun markVinKeyEnrolledLocally(vin: String, enrolled: Boolean): BridgeConfig {
        val current = loadBridgeConfig()
        val cleanVin = sanitizeVinKey(vin)
        val updatedSet = current.enrolledLocalVins.toMutableSet()
        if (cleanVin.length == 17) {
            if (enrolled) updatedSet.add(cleanVin) else updatedSet.remove(cleanVin)
        } else if (!enrolled) {
            updatedSet.clear()
        }
        val activeVin = sanitizeVinKey(current.vin)
        val activeEnrolled = if (activeVin.length == 17) activeVin in updatedSet else enrolled
        prefs.edit()
            .putString(KEY_LOCAL_ENROLLED_VINS, updatedSet.joinToString(","))
            .putBoolean(KEY_ENROLLED, activeEnrolled)
            .apply()
        return loadBridgeConfig()
    }

    fun setPassivePhoneKey(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PASSIVE_PHONE_KEY, enabled).apply()
    }

    fun setCarGatewayMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CAR_GATEWAY_MODE, enabled).apply()
    }

    fun setBleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BLE_ENABLED, enabled).apply()
    }

    fun setBleVehicleKey(key: String) {
        prefs.edit().putString(KEY_BLE_VEHICLE_KEY, key.trim()).apply()
    }

    fun getLastBleHandshakeMs(vinOrKey: String): Long? {
        val cleanKey = vinOrKey.trim().uppercase()
        if (cleanKey.isBlank()) return null
        val map = parseHandshakeMap()
        return map[cleanKey]
    }

    fun recordBleHandshakeSuccess(vinOrKey: String, epochMs: Long = System.currentTimeMillis()) {
        val cleanKey = vinOrKey.trim().uppercase()
        if (cleanKey.isBlank() || epochMs <= 0L) return
        val map = parseHandshakeMap().toMutableMap()
        map[cleanKey] = epochMs
        saveHandshakeMap(map)
    }

    fun clearBleHandshake(vinOrKey: String) {
        val cleanKey = vinOrKey.trim().uppercase()
        val map = parseHandshakeMap().toMutableMap()
        if (cleanKey.isBlank()) {
            map.clear()
        } else {
            map.remove(cleanKey)
        }
        saveHandshakeMap(map)
    }

    private fun parseHandshakeMap(): Map<String, Long> {
        val raw = prefs.getString(KEY_LAST_BLE_HANDSHAKE_MAP, null) ?: return emptyMap()
        return raw.split(",")
            .mapNotNull { entry ->
                val parts = entry.split("=", limit = 2)
                if (parts.size != 2) return@mapNotNull null
                val k = parts[0].trim().uppercase()
                val v = parts[1].trim().toLongOrNull()
                if (k.isNotBlank() && v != null && v > 0L) k to v else null
            }
            .toMap()
    }

    private fun saveHandshakeMap(map: Map<String, Long>) {
        val serialized = map.entries
            .filter { it.key.isNotBlank() && it.value > 0L }
            .joinToString(",") { "${it.key}=${it.value}" }
        prefs.edit().putString(KEY_LAST_BLE_HANDSHAKE_MAP, serialized).apply()
    }

    fun getGeminiApiKey(): String =
        (prefs.getString(KEY_GEMINI_API_KEY, "") ?: "").trim()

    fun saveGeminiApiKey(apiKey: String) {
        val clean = apiKey.trim()
        if (clean.isEmpty()) {
            prefs.edit().remove(KEY_GEMINI_API_KEY).apply()
        } else {
            prefs.edit().putString(KEY_GEMINI_API_KEY, clean).apply()
        }
    }

    fun getDiagnosticsTtsProvider(): String =
        (prefs.getString(KEY_DIAG_TTS_PROVIDER, "giuu") ?: "giuu").trim().lowercase()

    fun saveDiagnosticsTtsProvider(providerId: String) {
        val clean = if (providerId.equals("giuu", ignoreCase = true)) "giuu" else "eko"
        prefs.edit().putString(KEY_DIAG_TTS_PROVIDER, clean).apply()
    }

    fun getDiagnosticsTtsSpeed(): Float =
        prefs.getFloat(KEY_DIAG_TTS_SPEED, 1.25f).coerceIn(0.75f, 1.75f)

    fun saveDiagnosticsTtsSpeed(speed: Float) {
        prefs.edit().putFloat(KEY_DIAG_TTS_SPEED, speed.coerceIn(0.75f, 1.75f)).apply()
    }

    fun isDiagnosticsCloudSyncEnabled(): Boolean =
        prefs.getBoolean(KEY_DIAG_CLOUD_SYNC, true)

    fun setDiagnosticsCloudSyncEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DIAG_CLOUD_SYNC, enabled).apply()
    }

    fun getTaxiNavForwardTarget(): String =
        TaxiNavForwardTarget.fromId(prefs.getString(KEY_TAXI_NAV_FORWARD_TARGET, TaxiNavForwardTarget.NONE.id)).id

    fun setTaxiNavForwardTarget(targetId: String) {
        val clean = TaxiNavForwardTarget.fromId(targetId).id
        prefs.edit().putString(KEY_TAXI_NAV_FORWARD_TARGET, clean).apply()
    }

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    fun clearAll() {
        val stableDeviceId = getOrCreateDeviceId()
        prefs.edit().clear().putString(KEY_DEVICE_ID, stableDeviceId).apply()
    }

    private fun normalizeGarage(
        existing: List<VehicleGarageEntry>,
        activeVin: String,
        modelId: String,
        paintHex: String
    ): List<VehicleGarageEntry> {
        val cleaned = existing
            .map { it.copy(vin = sanitizeVinKey(it.vin), tpmsMinBar = clampTpmsMinBar(it.tpmsMinBar)) }
            .filter { it.vin.isNotEmpty() }
            .distinctBy { it.vin }
            .toMutableList()
        val cleanActive = sanitizeVinKey(activeVin)
        if (cleanActive.isNotEmpty() && cleaned.none { it.vin.equals(cleanActive, ignoreCase = true) }) {
            cleaned.add(
                0,
                VehicleGarageEntry(
                    vin = cleanActive,
                    modelId = modelId.ifBlank { "modely" },
                    paintHex = paintHex.ifBlank { "#E4E4E7" },
                    tpmsMinBar = DEFAULT_TPMS_MIN_BAR
                )
            )
        }
        return cleaned
    }

    fun saveTeslaApiToken(
        rawToken: String,
        provider: String,
        region: String,
        vin: String
    ) {
        val cleanToken = rawToken.trim()
        if (cleanToken.isEmpty()) return
        prefs.edit()
            .putString(KEY_TESLA_API_TOKEN, cleanToken)
            .putString(KEY_TESLA_API_PROVIDER, provider.trim().lowercase().ifBlank { "tesla_refresh" })
            .putString(KEY_TESLA_API_REGION, region.trim().lowercase().ifBlank { "eu" })
            .putString(KEY_TESLA_API_VIN, sanitizeVinKey(vin))
            .putLong(KEY_TESLA_API_UPDATED_AT, System.currentTimeMillis())
            .apply()
    }

    /** Returns the stored Tesla API token from AES-256-GCM EncryptedSharedPreferences (never log or expose to UI). */
    fun getTeslaApiToken(): String = prefs.getString(KEY_TESLA_API_TOKEN, "")?.trim().orEmpty()

    fun hasTeslaApiToken(): Boolean = getTeslaApiToken().length >= 16

    fun getTeslaApiProvider(): String =
        prefs.getString(KEY_TESLA_API_PROVIDER, "tesla_refresh")?.trim()?.lowercase().orEmpty().ifBlank { "tesla_refresh" }

    fun getTeslaApiRegion(): String =
        prefs.getString(KEY_TESLA_API_REGION, "eu")?.trim()?.lowercase().orEmpty().ifBlank { "eu" }

    fun getTeslaApiVin(): String =
        sanitizeVinKey(prefs.getString(KEY_TESLA_API_VIN, "") ?: "")

    fun getTeslaApiUpdatedAt(): Long = prefs.getLong(KEY_TESLA_API_UPDATED_AT, 0L)

    fun clearTeslaApiToken() {
        prefs.edit()
            .remove(KEY_TESLA_API_TOKEN)
            .remove(KEY_TESLA_API_PROVIDER)
            .remove(KEY_TESLA_API_REGION)
            .remove(KEY_TESLA_API_VIN)
            .remove(KEY_TESLA_API_UPDATED_AT)
            .apply()
    }

    companion object {
        const val DEFAULT_SERVER_BASE_URL = "https://teslamedia.onrender.com"
        const val RTDB_BASE_URL = "https://t-you-8ea41-default-rtdb.europe-west1.firebasedatabase.app/teslamedia"
        const val ADMIN_USER_KEY = "sarkmmg"
        const val DEFAULT_TPMS_MIN_BAR = 2.6
        const val THEME_S3XY = "s3xy"
        const val THEME_CLASSIC = "classic"

        val DEFAULT_QUICK_CONTROLS_ORDER: List<String> = listOf(
            "doors",
            "climate",
            "frunk",
            "trunk",
            "port",
            "remote_start",
            "windows",
            "hazards",
            "lights",
            "fog_lights",
            "mirrors",
            "wake",
            "honk",
            "sentry"
        )

        fun deriveUserKey(email: String?, deviceId: String): String {
            val trimmedEmail = email?.trim().orEmpty()
            if (trimmedEmail.contains("@")) {
                val sanitized = trimmedEmail
                    .lowercase(java.util.Locale.US)
                    .substringBefore("@")
                    .replace(Regex("[^a-z0-9_-]"), "_")
                if (sanitized.isNotEmpty()) return sanitized
            }
            val cleanDev = deviceId.trim().lowercase(java.util.Locale.US).replace(Regex("[^a-z0-9_-]"), "").ifEmpty { "device" }
            return "guest_$cleanDev"
        }

        fun resolveUserKey(email: String?, linkedUserKey: String?, deviceId: String): String {
            if (!email.isNullOrBlank() && email.contains("@")) {
                return deriveUserKey(email, deviceId)
            }
            val cleanLinked = linkedUserKey?.trim()?.lowercase(java.util.Locale.US)
                ?.replace(Regex("[^a-z0-9_-]"), "_")
                .orEmpty()
            if (cleanLinked.isNotEmpty() && !cleanLinked.startsWith("guest_")) return cleanLinked
            return deriveUserKey(null, deviceId)
        }

        fun computePairCode(userKey: String): String {
            var h = 0x811c9dc5L
            for (ch in userKey) {
                h = h xor ch.code.toLong()
                h = (h * 0x01000193L) and 0xFFFFFFFFL
            }
            return (100000L + (h % 900000L)).toString()
        }

        fun buildPermanentPairQrUrl(userKey: String): String {
            val clean = userKey.trim().lowercase(java.util.Locale.US).replace(Regex("[^a-z0-9_-]"), "_")
            return "$DEFAULT_SERVER_BASE_URL/?pairKey=$clean"
        }

        fun guestUserKey(deviceId: String): String = deriveUserKey(null, deviceId)

        fun isAdminUserKey(userKey: String?): Boolean {
            return userKey?.trim()?.lowercase() == ADMIN_USER_KEY
        }

        fun sanitizeVinKey(rawVin: String?): String {
            return rawVin?.trim()?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")?.take(17).orEmpty()
        }

        /**
         * Returns true only for a valid 17-character live VIN (never empty, never DEFAULT_VEHICLE,
         * and never known simulator/demo placeholder VINs like ...000001 / ...8001).
         */
        fun isAllowedLiveVin(rawVin: String?): Boolean {
            val clean = sanitizeVinKey(rawVin)
            if (clean.length != 17) return false
            if (!LIVE_VIN_REGEX.matches(clean)) return false
            if (clean in DEMO_PLACEHOLDER_VINS) return false
            if (clean.endsWith("008001") || clean.endsWith("000001")) return false
            return true
        }

        private val LIVE_VIN_REGEX = Regex("^[A-HJ-NPR-Z0-9]{17}$")
        private val DEMO_PLACEHOLDER_VINS = setOf(
            "5YJ3E1EA1NF000001",
            "7SAYGDEE5PF123456",
            "5YJYGDEE5PF008001",
            "7SAYGDEE5PF008001"
        )

        fun clampTpmsMinBar(raw: Double): Double {
            val clamped = raw.coerceIn(1.8, 3.5)
            return kotlin.math.round(clamped * 10.0) / 10.0
        }

        fun normalizeThemeMode(raw: String?): String {
            return if (raw?.trim()?.lowercase() == THEME_CLASSIC) THEME_CLASSIC else THEME_S3XY
        }

        fun normalizePersonalTheme(raw: String?): String {
            return when (raw?.trim()?.lowercase()) {
                THEME_S3XY -> THEME_S3XY
                THEME_CLASSIC -> THEME_CLASSIC
                else -> ""
            }
        }

        fun sanitizeQuickControlsOrder(raw: List<String>): List<String> {
            val allowed = DEFAULT_QUICK_CONTROLS_ORDER.toSet()
            val deduped = raw.filter { it in allowed }.distinct()
            val missing = DEFAULT_QUICK_CONTROLS_ORDER.filter { it !in deduped }
            return deduped + missing
        }

        fun normalizeServerBaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return DEFAULT_SERVER_BASE_URL
            val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "https://$trimmed"
            }
            val parsed = runCatching { java.net.URI(withScheme) }.getOrNull()
            val scheme = parsed?.scheme?.lowercase()
            val host = parsed?.host?.lowercase()
            return if (
                (scheme == "https" && !host.isNullOrBlank()) ||
                (scheme == "http" && (host == "localhost" || host == "127.0.0.1"))
            ) {
                withScheme
            } else {
                DEFAULT_SERVER_BASE_URL
            }
        }

        private const val PREFS_NAME = "teslamedia_secure_prefs"
        private const val KEY_VEHICLE_ID = "vehicle_id"
        private const val KEY_VIN = "vehicle_vin"
        private const val KEY_BLE_VEHICLE_KEY = "s3xy_ble_vehicle_key"
        private const val KEY_PASSIVE_PHONE_KEY = "passive_phone_key"
        private const val KEY_CAR_GATEWAY_MODE = "s3xy_car_gateway_mode"
        private const val KEY_PROXIMITY_V3_SAFE_DEFAULT = "passive_phone_key_v3_safe_default"
        private const val KEY_BLE_ENABLED = "s3xy_ble_enabled"
        private const val KEY_ENROLLED = "key_enrolled"
        private const val KEY_LOCAL_ENROLLED_VINS = "s3xy_local_enrolled_vins"
        private const val KEY_REQUIRE_BIOMETRIC = "require_biometric"

        /**
         * Determines whether THIS specific phone has locally enrolled a BLE key for [vin].
         * Account/QR sync only loads the vehicle VIN; it never populates [enrolledLocalVins] or
         * creates a local ECDSA keypair.
         */
        fun isLocallyEnrolledForVin(
            vin: String,
            enrolledLocalVins: Set<String>,
            legacyGlobalEnrolled: Boolean,
            hasLocalKeyPair: Boolean = true,
            bleVehicleKey: String = ""
        ): Boolean {
            if (!hasLocalKeyPair) return false
            val cleanVin = sanitizeVinKey(vin)
            if (cleanVin.length == 17) {
                return enrolledLocalVins.any { sanitizeVinKey(it) == cleanVin }
            }
            return legacyGlobalEnrolled && bleVehicleKey.isNotBlank()
        }
        private const val KEY_DEVICE_ID = "teslamedia_device_id"
        private const val KEY_UPLOAD_TELEMETRY = "teslamedia_upload_telemetry"
        private const val KEY_LAST_UPLOAD_MS = "teslamedia_last_upload_ms"
        private const val KEY_LAST_UPLOAD_ERROR = "teslamedia_last_upload_error"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_VEHICLE_MODEL_ID = "vehicle_model_id"
        private const val KEY_VEHICLE_PAINT_HEX = "vehicle_paint_hex"
        private const val KEY_SERVER_BASE_URL = "s3xy_server_base_url"
        private const val KEY_QUICK_CONTROLS_ORDER = "s3xy_quick_controls_order"
        private const val KEY_GOOGLE_EMAIL = "s3xy_google_email"
        private const val KEY_GOOGLE_NAME = "s3xy_google_name"
        private const val KEY_LINKED_USER_KEY = "s3xy_linked_user_key"
        private const val KEY_PERSONAL_THEME = "s3xy_personal_theme"
        private const val KEY_GLOBAL_DEFAULT_THEME = "s3xy_global_default_theme"
        private const val KEY_VENT_AUTO_CLOSE_MINUTES = "s3xy_vent_auto_close_minutes"
        private const val KEY_VEHICLES_JSON = "s3xy_vehicles_garage_json"
        private const val KEY_FIREBASE_ID_TOKEN = "s3xy_firebase_id_token"
        private const val KEY_TESLA_API_TOKEN = "s3xy_tesla_api_token_enc"
        private const val KEY_TESLA_API_PROVIDER = "s3xy_tesla_api_provider"
        private const val KEY_TESLA_API_REGION = "s3xy_tesla_api_region"
        private const val KEY_TESLA_API_VIN = "s3xy_tesla_api_vin"
        private const val KEY_TESLA_API_UPDATED_AT = "s3xy_tesla_api_updated_at"
        private const val KEY_AUTO_FORWARD_NAV = "s3xy_auto_forward_nav_intents"
        private const val KEY_LAST_BLE_HANDSHAKE_MAP = "s3xy_last_ble_handshake_map"
        private const val KEY_GEMINI_API_KEY = "s3xy_tscanner_gemini_api_key_enc"
        private const val KEY_DIAG_TTS_PROVIDER = "s3xy_tscanner_tts_provider"
        private const val KEY_DIAG_TTS_SPEED = "s3xy_tscanner_tts_speed"
        private const val KEY_DIAG_CLOUD_SYNC = "s3xy_tscanner_cloud_sync"
        private const val KEY_TAXI_NAV_FORWARD_TARGET = "s3xy_taxi_nav_forward_target"

        private const val LEGACY_PAIR_CODE = "teslamedia_pair_code"
        private const val LEGACY_PAIR_TOKEN = "teslamedia_pair_token"
        private const val LEGACY_PAIR_STATUS = "teslamedia_pair_status"
    }
}

enum class TaxiNavForwardTarget(
    val id: String,
    val labelKa: String,
    val shortLabelKa: String,
    val subtitleKa: String,
    val packageName: String?
) {
    NONE(
        id = "none",
        labelKa = "არაფერი (დარჩეს იქვე)",
        shortLabelKa = "ფონური",
        subtitleKa = "არ გახსნის სხვა აპს — რჩებით იქვე, Bolt Driver-ში ან Yandex Pro-ში",
        packageName = null
    ),
    YANDEX_NAVI(
        id = "yandex_navi",
        labelKa = "Yandex Navigator",
        shortLabelKa = "Yandex",
        subtitleKa = "მანქანაში გაგზავნისთანავე გახსნის Yandex Navigator-ს (ან Yandex Maps-ს)",
        packageName = "ru.yandex.yandexnavi"
    ),
    GOOGLE_MAPS(
        id = "google_maps",
        labelKa = "Google Maps",
        shortLabelKa = "Maps",
        subtitleKa = "მანქანაში გაგზავნისთანავე გახსნის Google Maps ნავიგაციას",
        packageName = "com.google.android.apps.maps"
    ),
    WAZE(
        id = "waze",
        labelKa = "Waze",
        shortLabelKa = "Waze",
        subtitleKa = "მანქანაში გაგზავნისთანავე გახსნის Waze ნავიგაციას",
        packageName = "com.waze"
    );

    companion object {
        fun fromId(id: String?): TaxiNavForwardTarget =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: NONE
    }
}

data class BridgeConfig(
    val vehicleId: String = "",
    val vin: String = "",
    val bleVehicleKey: String = "",
    val passivePhoneKeyEnabled: Boolean = false,
    val isCarGatewayMode: Boolean = false,
    val bleEnabled: Boolean = true,
    val isKeyEnrolled: Boolean = false,
    val enrolledLocalVins: Set<String> = emptySet(),
    val requireBiometricConfirmation: Boolean = false,
    val deviceId: String = "",
    val uploadTelemetryEnabled: Boolean = true,
    val autoForwardNavEnabled: Boolean = true,
    val lastUploadEpochMs: Long = 0L,
    val lastUploadError: String = "",
    val onboardingCompleted: Boolean = false,
    val vehicleModelId: String = "",
    val vehiclePaintHex: String = "#E4E4E7",
    val tpmsMinBar: Double = SecurePrefsRepository.DEFAULT_TPMS_MIN_BAR,
    val vehicles: List<VehicleGarageEntry> = emptyList(),
    val serverBaseUrl: String = SecurePrefsRepository.DEFAULT_SERVER_BASE_URL,
    val quickControlsOrder: List<String> = SecurePrefsRepository.DEFAULT_QUICK_CONTROLS_ORDER,
    val googleAccountEmail: String = "",
    val googleAccountName: String = "",
    val linkedUserKey: String = "",
    val userKey: String = "",
    val personalTheme: String = "",
    val globalDefaultTheme: String = SecurePrefsRepository.THEME_S3XY,
    val ventAutoCloseMinutes: Int = 0,
    val taxiNavForwardTarget: String = TaxiNavForwardTarget.NONE.id
) {
    val effectiveBleKey: String
        get() = vin.trim().uppercase().takeIf { it.length == 17 } ?: bleVehicleKey.trim()

    fun isKeyEnrolledForVin(targetVin: String = vin, hasLocalKeyPair: Boolean = true): Boolean =
        SecurePrefsRepository.isLocallyEnrolledForVin(
            vin = targetVin,
            enrolledLocalVins = enrolledLocalVins,
            legacyGlobalEnrolled = isKeyEnrolled,
            hasLocalKeyPair = hasLocalKeyPair,
            bleVehicleKey = bleVehicleKey
        )

    val effectiveTheme: String
        get() = personalTheme.ifBlank { globalDefaultTheme }.ifBlank { SecurePrefsRepository.THEME_S3XY }

    val isLinked: Boolean
        get() = (googleAccountEmail.isNotBlank() || linkedUserKey.isNotBlank()) &&
            userKey.isNotBlank() &&
            !userKey.startsWith("guest_")

    val isAdmin: Boolean
        get() = SecurePrefsRepository.isAdminUserKey(userKey)
}
