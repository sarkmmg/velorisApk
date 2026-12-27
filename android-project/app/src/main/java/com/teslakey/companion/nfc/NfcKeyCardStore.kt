package com.teslakey.companion.nfc

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.teslablecontrol.protocol.crypto.SoftwareEcdhKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class NfcKeyCardUiState(
    val isHceSupported: Boolean = false,
    val isNfcEnabled: Boolean = false,
    val isCardEnabled: Boolean = false,
    val keyFingerprint: String = "",
    val isOfficialTeslaAppInstalled: Boolean = false,
    val lastTapEpochMs: Long = 0L,
    val lastTapEvent: NfcTapEvent = NfcTapEvent.NONE,
    val tapCount: Int = 0
)

/**
 * Manages the phone's dedicated NIST P-256 (`secp256r1`) Tesla NFC Key Card private key
 * inside `noBackupFilesDir` encrypted with an Android Keystore AES-256-GCM wrapping key,
 * and dynamically toggles the Android HCE `TeslaNfcKeyCardService` component so disabling
 * the card completely eliminates any AID conflict with the official Tesla app.
 */
class NfcKeyCardStore private constructor(private val appContext: Context) {

    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val keyFile = File(appContext.noBackupFilesDir, KEY_FILE_NAME)
    private val lock = Any()
    private var cachedKey: SoftwareEcdhKey? = null

    private val _state: MutableStateFlow<NfcKeyCardUiState>
    val state: StateFlow<NfcKeyCardUiState>

    init {
        synchronized(lock) {
            loadExistingKeyLocked()
        }
        _state = MutableStateFlow(readCurrentUiState(NfcTapEvent.NONE))
        state = _state.asStateFlow()
        syncServiceComponentState(isCardEnabled())
    }

    fun isCardEnabled(): Boolean = prefs.getBoolean(KEY_CARD_ENABLED, false)

    fun setCardEnabled(enabled: Boolean) {
        if (enabled) {
            getOrCreateKey()
        }
        prefs.edit().putBoolean(KEY_CARD_ENABLED, enabled).apply()
        syncServiceComponentState(enabled)
        refreshSystemState()
    }

    fun getOrCreateKey(): SoftwareEcdhKey = synchronized(lock) {
        cachedKey ?: loadExistingKeyLocked() ?: if (keyFile.exists()) {
            // Never silently overwrite an existing enrolled key file on a transient Keystore failure
            throw IllegalStateException("Existing NFC key file could not be decrypted; use regenerateKey() explicitly if needed")
        } else {
            storeKeyLocked(SoftwareEcdhKey.generate()).also {
                refreshSystemState()
            }
        }
    }

    fun currentKey(): SoftwareEcdhKey? = synchronized(lock) {
        cachedKey ?: loadExistingKeyLocked()
    }

    fun regenerateKey(): SoftwareEcdhKey = synchronized(lock) {
        keyFile.delete()
        cachedKey = null
        val fresh = storeKeyLocked(SoftwareEcdhKey.generate())
        prefs.edit()
            .putLong(KEY_LAST_TAP_MS, 0L)
            .putInt(KEY_TAP_COUNT, 0)
            .apply()
        refreshSystemState()
        fresh
    }

    fun recordTapEvent(event: NfcTapEvent) {
        if (event != NfcTapEvent.AUTHENTICATED && event != NfcTapEvent.PUBLIC_KEY_READ) return
        val now = System.currentTimeMillis()
        val nextCount = prefs.getInt(KEY_TAP_COUNT, 0) + 1
        prefs.edit()
            .putLong(KEY_LAST_TAP_MS, now)
            .putInt(KEY_TAP_COUNT, nextCount)
            .apply()
        _state.update {
            it.copy(
                lastTapEpochMs = now,
                lastTapEvent = event,
                tapCount = nextCount
            )
        }
    }

    fun refreshSystemState() {
        _state.value = readCurrentUiState(_state.value.lastTapEvent)
    }

    private fun readCurrentUiState(prevEvent: NfcTapEvent): NfcKeyCardUiState {
        val hceSupported = hasHceSupport(appContext)
        val nfcEnabled = isNfcHardwareEnabled(appContext)
        val enabled = isCardEnabled()
        val key = synchronized(lock) { cachedKey ?: loadExistingKeyLocked() }
        val fingerprint = TeslaNfcApduProcessor.formatKeyFingerprint(key?.publicKey)
        val officialInstalled = isPackageInstalled(appContext, OFFICIAL_TESLA_PACKAGE)
        val lastTapMs = prefs.getLong(KEY_LAST_TAP_MS, 0L)
        val tapCount = prefs.getInt(KEY_TAP_COUNT, 0)
        return NfcKeyCardUiState(
            isHceSupported = hceSupported,
            isNfcEnabled = nfcEnabled,
            isCardEnabled = enabled,
            keyFingerprint = fingerprint,
            isOfficialTeslaAppInstalled = officialInstalled,
            lastTapEpochMs = lastTapMs,
            lastTapEvent = prevEvent,
            tapCount = tapCount
        )
    }

    private fun syncServiceComponentState(enabled: Boolean) {
        if (!hasHceSupport(appContext)) return
        runCatching {
            val component = ComponentName(appContext, TeslaNfcKeyCardService::class.java)
            val newState = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            appContext.packageManager.setComponentEnabledSetting(
                component,
                newState,
                PackageManager.DONT_KILL_APP
            )
        }
    }

    private fun storeKeyLocked(key: SoftwareEcdhKey): SoftwareEcdhKey {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val sealed = cipher.doFinal(key.privateScalar())
        val iv = cipher.iv
        val temp = File(keyFile.parentFile, "${keyFile.name}.tmp")
        temp.writeBytes(byteArrayOf(FORMAT_VERSION, iv.size.toByte()) + iv + sealed)
        if (!temp.renameTo(keyFile)) {
            keyFile.writeBytes(temp.readBytes())
            temp.delete()
        }
        cachedKey = key
        return key
    }

    private fun loadExistingKeyLocked(): SoftwareEcdhKey? {
        if (!keyFile.exists()) return null
        return runCatching {
            val blob = keyFile.readBytes()
            require(blob.size > 2 && blob[0] == FORMAT_VERSION) { "invalid NFC key format" }
            val ivSize = blob[1].toInt() and 0xFF
            require(ivSize in 12..32 && blob.size > 2 + ivSize + 16) { "invalid NFC key IV/ciphertext length" }
            val iv = blob.copyOfRange(2, 2 + ivSize)
            val sealed = blob.copyOfRange(2 + ivSize, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val wrapKey = existingWrappingKey() ?: error("NFC keystore key missing")
            cipher.init(Cipher.DECRYPT_MODE, wrapKey, GCMParameterSpec(128, iv))
            SoftwareEcdhKey.fromPrivateScalar(cipher.doFinal(sealed)).also {
                cachedKey = it
            }
        }.getOrNull()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingWrappingKey(): SecretKey? = keyStore().getKey(KEYSTORE_ALIAS, null) as? SecretKey

    private fun wrappingKey(): SecretKey = existingWrappingKey() ?: KeyGenerator
        .getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        .apply {
            init(
                KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }
        .generateKey()

    companion object {
        private const val PREFS_NAME = "s3xy_tesla_nfc_hce_prefs"
        private const val KEY_CARD_ENABLED = "nfc_key_card_enabled"
        private const val KEY_LAST_TAP_MS = "nfc_last_tap_ms"
        private const val KEY_TAP_COUNT = "nfc_tap_count"
        private const val KEY_FILE_NAME = "tesla_nfc_keycard.bin"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "s3xy_tesla_nfc_hce_wrap"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val FORMAT_VERSION: Byte = 1
        const val OFFICIAL_TESLA_PACKAGE = "com.teslamotors.tesla"

        @Volatile
        private var instance: NfcKeyCardStore? = null

        fun getInstance(context: Context): NfcKeyCardStore {
            return instance ?: synchronized(this) {
                instance ?: NfcKeyCardStore(context.applicationContext).also { instance = it }
            }
        }

        fun hasHceSupport(context: Context): Boolean {
            return runCatching {
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
            }.getOrDefault(false)
        }

        fun isNfcHardwareEnabled(context: Context): Boolean {
            return runCatching {
                NfcAdapter.getDefaultAdapter(context)?.isEnabled == true
            }.getOrDefault(false)
        }

        fun isPackageInstalled(context: Context, packageName: String): Boolean {
            return runCatching {
                context.packageManager.getPackageInfo(packageName, 0)
                true
            }.getOrDefault(false)
        }
    }
}
