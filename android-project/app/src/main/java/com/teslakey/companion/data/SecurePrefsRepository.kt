package com.teslakey.companion.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

enum class PairStatus {
    NOT_CONNECTED,
    CONNECTED,
    EXPIRED
}

/**
 * Stores vehicle configuration, vehicle appearance preferences, and TeslaMedia pairing
 * credentials inside EncryptedSharedPreferences backed by Android Keystore AES-256-GCM MasterKey.
 *
 * Security rules:
 * - Zero Firebase URLs, keys, secrets, or Google Sign-In tokens.
 * - All TeslaMedia communication uses short-lived device pairing tokens obtained via QR pairing.
 */
class SecurePrefsRepository(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    init {
        // Purge any legacy Firebase / Google tokens if upgrading from an older version
        if (prefs.contains(LEGACY_FIREBASE_URL) ||
            prefs.contains(LEGACY_FIREBASE_AUTH) ||
            prefs.contains(LEGACY_KEY_GOOGLE_TOKEN)
        ) {
            prefs.edit()
                .remove(LEGACY_FIREBASE_URL)
                .remove(LEGACY_FIREBASE_AUTH)
                .remove(LEGACY_SERVER_URL)
                .remove(LEGACY_KEY_GOOGLE_TOKEN)
                .remove(LEGACY_KEY_GOOGLE_EXPIRES)
                .remove(LEGACY_KEY_GOOGLE_NAME)
                .remove(LEGACY_KEY_GOOGLE_EMAIL)
                .remove(LEGACY_KEY_GOOGLE_PICTURE)
                .apply()
        }
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim()
        if (!existing.isNullOrBlank()) return existing
        val generated = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
        return generated
    }

    fun saveBridgeConfig(config: BridgeConfig) {
        prefs.edit()
            .putString(KEY_VEHICLE_ID, config.vehicleId.trim())
            .putString(KEY_VIN, config.vin.trim().uppercase())
            .putBoolean(KEY_PASSIVE_PHONE_KEY, config.passivePhoneKeyEnabled)
            .putBoolean(KEY_ENROLLED, config.isKeyEnrolled)
            .putBoolean(KEY_REQUIRE_BIOMETRIC, config.requireBiometricConfirmation)
            .putString(KEY_PAIR_CODE, config.pairCode.trim().uppercase())
            .putString(KEY_PAIR_TOKEN, config.pairToken.trim())
            .putString(KEY_PAIR_STATUS, config.pairStatus.name)
            .putBoolean(KEY_UPLOAD_TELEMETRY, config.uploadTelemetryEnabled)
            .putLong(KEY_LAST_UPLOAD_MS, config.lastUploadEpochMs)
            .putString(KEY_LAST_UPLOAD_ERROR, config.lastUploadError)
            .putBoolean(KEY_ONBOARDING_DONE, config.onboardingCompleted)
            .putString(KEY_VEHICLE_MODEL_ID, config.vehicleModelId)
            .putString(KEY_VEHICLE_PAINT_HEX, config.vehiclePaintHex)
            .apply()
    }

    fun loadBridgeConfig(): BridgeConfig {
        val deviceId = getOrCreateDeviceId()
        val rawStatus = prefs.getString(KEY_PAIR_STATUS, null)
        val parsedStatus = runCatching { rawStatus?.let { PairStatus.valueOf(it) } }.getOrNull()
            ?: if (!prefs.getString(KEY_PAIR_TOKEN, "").isNullOrBlank()) PairStatus.CONNECTED else PairStatus.NOT_CONNECTED

        return BridgeConfig(
            vehicleId = prefs.getString(KEY_VEHICLE_ID, "") ?: "",
            vin = prefs.getString(KEY_VIN, "") ?: "",
            passivePhoneKeyEnabled = prefs.getBoolean(KEY_PASSIVE_PHONE_KEY, true),
            isKeyEnrolled = prefs.getBoolean(KEY_ENROLLED, false),
            requireBiometricConfirmation = prefs.getBoolean(KEY_REQUIRE_BIOMETRIC, false),
            deviceId = deviceId,
            pairCode = prefs.getString(KEY_PAIR_CODE, "") ?: "",
            pairToken = prefs.getString(KEY_PAIR_TOKEN, "") ?: "",
            pairStatus = parsedStatus,
            uploadTelemetryEnabled = prefs.getBoolean(KEY_UPLOAD_TELEMETRY, true),
            lastUploadEpochMs = prefs.getLong(KEY_LAST_UPLOAD_MS, 0L),
            lastUploadError = prefs.getString(KEY_LAST_UPLOAD_ERROR, "") ?: "",
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_DONE, false),
            vehicleModelId = prefs.getString(KEY_VEHICLE_MODEL_ID, "") ?: "",
            vehiclePaintHex = prefs.getString(KEY_VEHICLE_PAINT_HEX, "#E4E4E7") ?: "#E4E4E7"
        )
    }

    fun savePairing(code: String, token: String) {
        prefs.edit()
            .putString(KEY_PAIR_CODE, code.trim().uppercase())
            .putString(KEY_PAIR_TOKEN, token.trim())
            .putString(KEY_PAIR_STATUS, PairStatus.CONNECTED.name)
            .putBoolean(KEY_UPLOAD_TELEMETRY, true)
            .putString(KEY_LAST_UPLOAD_ERROR, "")
            .apply()
    }

    fun clearPairing(expired: Boolean = false, errorMessage: String = "") {
        prefs.edit()
            .putString(KEY_PAIR_TOKEN, "")
            .putString(
                KEY_PAIR_STATUS,
                if (expired) PairStatus.EXPIRED.name else PairStatus.NOT_CONNECTED.name
            )
            .apply {
                if (!expired) {
                    putString(KEY_PAIR_CODE, "")
                    putLong(KEY_LAST_UPLOAD_MS, 0L)
                }
            }
            .putString(KEY_LAST_UPLOAD_ERROR, errorMessage)
            .apply()
    }

    fun setUploadTelemetryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_UPLOAD_TELEMETRY, enabled).apply()
    }

    fun recordUploadSuccess(epochMs: Long) {
        prefs.edit()
            .putLong(KEY_LAST_UPLOAD_MS, epochMs)
            .putString(KEY_LAST_UPLOAD_ERROR, "")
            .putString(KEY_PAIR_STATUS, PairStatus.CONNECTED.name)
            .apply()
    }

    fun recordUploadError(message: String, expired: Boolean = false) {
        val editor = prefs.edit().putString(KEY_LAST_UPLOAD_ERROR, message)
        if (expired) {
            editor.putString(KEY_PAIR_STATUS, PairStatus.EXPIRED.name)
            editor.putString(KEY_PAIR_TOKEN, "")
        }
        editor.apply()
    }

    fun setKeyEnrolled(enrolled: Boolean) {
        prefs.edit().putBoolean(KEY_ENROLLED, enrolled).apply()
    }

    fun setPassivePhoneKey(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PASSIVE_PHONE_KEY, enabled).apply()
    }

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    fun saveVehicleAppearance(modelId: String, paintHex: String) {
        prefs.edit()
            .putString(KEY_VEHICLE_MODEL_ID, modelId)
            .putString(KEY_VEHICLE_PAINT_HEX, paintHex)
            .apply()
    }

    fun clearAll() {
        val stableDeviceId = getOrCreateDeviceId()
        prefs.edit().clear().putString(KEY_DEVICE_ID, stableDeviceId).apply()
    }

    companion object {
        private const val PREFS_NAME = "teslamedia_secure_prefs"
        private const val KEY_VEHICLE_ID = "vehicle_id"
        private const val KEY_VIN = "vehicle_vin"
        private const val KEY_PASSIVE_PHONE_KEY = "passive_phone_key"
        private const val KEY_ENROLLED = "key_enrolled"
        private const val KEY_REQUIRE_BIOMETRIC = "require_biometric"
        private const val KEY_DEVICE_ID = "teslamedia_device_id"
        private const val KEY_PAIR_CODE = "teslamedia_pair_code"
        private const val KEY_PAIR_TOKEN = "teslamedia_pair_token"
        private const val KEY_PAIR_STATUS = "teslamedia_pair_status"
        private const val KEY_UPLOAD_TELEMETRY = "teslamedia_upload_telemetry"
        private const val KEY_LAST_UPLOAD_MS = "teslamedia_last_upload_ms"
        private const val KEY_LAST_UPLOAD_ERROR = "teslamedia_last_upload_error"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed"
        private const val KEY_VEHICLE_MODEL_ID = "vehicle_model_id"
        private const val KEY_VEHICLE_PAINT_HEX = "vehicle_paint_hex"

        private const val LEGACY_SERVER_URL = "server_base_url"
        private const val LEGACY_FIREBASE_URL = "firebase_rtdb_url"
        private const val LEGACY_FIREBASE_AUTH = "firebase_rtdb_auth"
        private const val LEGACY_KEY_GOOGLE_TOKEN = "google_access_token"
        private const val LEGACY_KEY_GOOGLE_EXPIRES = "google_expires_at"
        private const val LEGACY_KEY_GOOGLE_NAME = "google_user_name"
        private const val LEGACY_KEY_GOOGLE_EMAIL = "google_user_email"
        private const val LEGACY_KEY_GOOGLE_PICTURE = "google_user_picture"
    }
}

data class BridgeConfig(
    val vehicleId: String = "",
    val vin: String = "",
    val passivePhoneKeyEnabled: Boolean = true,
    val isKeyEnrolled: Boolean = false,
    val requireBiometricConfirmation: Boolean = false,
    val deviceId: String = "",
    val pairCode: String = "",
    val pairToken: String = "",
    val pairStatus: PairStatus = PairStatus.NOT_CONNECTED,
    val uploadTelemetryEnabled: Boolean = true,
    val lastUploadEpochMs: Long = 0L,
    val lastUploadError: String = "",
    val onboardingCompleted: Boolean = false,
    val vehicleModelId: String = "",
    val vehiclePaintHex: String = "#E4E4E7"
)
