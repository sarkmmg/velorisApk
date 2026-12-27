package com.teslakey.companion.nfc

import io.github.teslablecontrol.protocol.crypto.EcdhKey
import io.github.teslablecontrol.protocol.crypto.P256
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

enum class NfcTapEvent {
    NONE,
    AID_SELECTED,
    PUBLIC_KEY_READ,
    AUTHENTICATED,
    REJECTED_DISABLED,
    ERROR
}

data class ApduHandleResult(
    val response: ByteArray,
    val event: NfcTapEvent
)

/**
 * Pure ISO/IEC 7816-4 APDU protocol engine for Tesla NFC Key Card / Phone Key HCE emulation.
 *
 * Implements the standard Tesla `teslaLogic` applet handshake:
 * - SELECT AID: `F465736C614C6F676963` (Phone Key HCE) or `7465736C614C6F676963` (`teslaLogic`)
 * - `80 04 00 00` (GET_PUBLIC_KEY): returns 65-byte uncompressed NIST P-256 public key + `90 00`
 * - `80 11 00 00 51 [65B VehiclePubKey] [16B Challenge]` (AUTH):
 *     ECDH(privateKey, vehiclePubKey) -> 32B X -> SHA-1(X)[0..15] -> AES-128-ECB(challenge) + `90 00`
 * - `80 14 00 00` (GET_FORM_FACTOR): returns `00 01` (Tesla Key Card) + `90 00`
 * - `80 07 00 00` (GET_VERSIONS): returns `00 01 00 01` + `90 00`
 * - `80 01 00 00` (SELF_TEST): returns `90 00`
 */
class TeslaNfcApduProcessor(
    private val isEnabledProvider: () -> Boolean,
    private val keyProvider: () -> EcdhKey?
) {

    @Volatile
    private var appletSelected: Boolean = false

    fun resetSession() {
        appletSelected = false
    }

    fun processCommand(commandApdu: ByteArray?): ApduHandleResult {
        if (commandApdu == null || commandApdu.size < 4) {
            return ApduHandleResult(SW_WRONG_LENGTH, NfcTapEvent.ERROR)
        }

        if (!isEnabledProvider()) {
            appletSelected = false
            return ApduHandleResult(SW_CONDITIONS_NOT_SATISFIED, NfcTapEvent.REJECTED_DISABLED)
        }

        val cla = commandApdu[0].toInt() and 0xFF
        val ins = commandApdu[1].toInt() and 0xFF
        val p1 = commandApdu[2].toInt() and 0xFF
        val p2 = commandApdu[3].toInt() and 0xFF

        // 1. Standard ISO 7816-4 SELECT by AID: 00 A4 04 00 [Lc] [AID] [Le?]
        if (cla == CLA_ISO && ins == INS_SELECT && p1 == 0x04) {
            if (commandApdu.size < 5) {
                return ApduHandleResult(SW_WRONG_LENGTH, NfcTapEvent.ERROR)
            }
            val lc = commandApdu[4].toInt() and 0xFF
            if (commandApdu.size < 5 + lc) {
                return ApduHandleResult(SW_WRONG_LENGTH, NfcTapEvent.ERROR)
            }
            val aid = commandApdu.copyOfRange(5, 5 + lc)
            return if (isSupportedTeslaAid(aid)) {
                appletSelected = true
                ApduHandleResult(SW_OK, NfcTapEvent.AID_SELECTED)
            } else {
                appletSelected = false
                ApduHandleResult(SW_FILE_NOT_FOUND, NfcTapEvent.ERROR)
            }
        }

        // 2. Tesla proprietary instructions (CLA = 0x80) require prior AID selection
        if (cla != CLA_TESLA) {
            return ApduHandleResult(SW_CLA_NOT_SUPPORTED, NfcTapEvent.ERROR)
        }
        if (!appletSelected) {
            return ApduHandleResult(SW_CONDITIONS_NOT_SATISFIED, NfcTapEvent.ERROR)
        }

        return when (ins) {
            INS_SELF_TEST -> ApduHandleResult(SW_OK, NfcTapEvent.NONE)

            INS_GET_PUBLIC_KEY -> handleGetPublicKey(p1)

            INS_GET_VERSIONS -> ApduHandleResult(VERSION_BYTES + SW_OK, NfcTapEvent.NONE)

            INS_GET_FORM_FACTOR -> ApduHandleResult(FORM_FACTOR_KEY_CARD + SW_OK, NfcTapEvent.NONE)

            INS_AUTHENTICATE -> handleAuthenticate(commandApdu, p1, p2)

            else -> ApduHandleResult(SW_INS_NOT_SUPPORTED, NfcTapEvent.ERROR)
        }
    }

    private fun handleGetPublicKey(keySlot: Int): ApduHandleResult {
        if (keySlot < 0 || keySlot > 3) {
            return ApduHandleResult(SW_INCORRECT_P1P2, NfcTapEvent.ERROR)
        }
        // Primary card slot is 0; slots 1..3 are unpopulated on a standard single-key card
        if (keySlot != 0) {
            return ApduHandleResult(SW_REFERENCED_DATA_NOT_FOUND, NfcTapEvent.NONE)
        }
        val key = keyProvider() ?: return ApduHandleResult(SW_CONDITIONS_NOT_SATISFIED, NfcTapEvent.ERROR)
        val pubKey = key.publicKey
        if (pubKey.size != P256.UNCOMPRESSED_POINT_SIZE) {
            return ApduHandleResult(SW_INTERNAL_ERROR, NfcTapEvent.ERROR)
        }
        return ApduHandleResult(pubKey + SW_OK, NfcTapEvent.PUBLIC_KEY_READ)
    }

    private fun handleAuthenticate(apdu: ByteArray, p1: Int, p2: Int): ApduHandleResult {
        if (p1 != 0x00 || p2 != 0x00) {
            return ApduHandleResult(SW_INCORRECT_P1P2, NfcTapEvent.ERROR)
        }
        if (apdu.size < 5) {
            return ApduHandleResult(SW_WRONG_LENGTH, NfcTapEvent.ERROR)
        }
        val lc = apdu[4].toInt() and 0xFF
        if (lc != AUTH_PAYLOAD_LENGTH || apdu.size < 5 + AUTH_PAYLOAD_LENGTH) {
            return ApduHandleResult(SW_WRONG_LENGTH, NfcTapEvent.ERROR)
        }

        val vehiclePublicKey = apdu.copyOfRange(5, 5 + P256.UNCOMPRESSED_POINT_SIZE)
        val challenge = apdu.copyOfRange(
            5 + P256.UNCOMPRESSED_POINT_SIZE,
            5 + AUTH_PAYLOAD_LENGTH
        )

        if (!P256.isValidPublicKey(vehiclePublicKey)) {
            return ApduHandleResult(SW_WRONG_DATA, NfcTapEvent.ERROR)
        }

        val key = keyProvider() ?: return ApduHandleResult(SW_CONDITIONS_NOT_SATISFIED, NfcTapEvent.ERROR)
        return runCatching {
            val responseBlock = computeChallengeResponse(key, vehiclePublicKey, challenge)
            ApduHandleResult(responseBlock + SW_OK, NfcTapEvent.AUTHENTICATED)
        }.getOrElse {
            ApduHandleResult(SW_INTERNAL_ERROR, NfcTapEvent.ERROR)
        }
    }

    companion object {
        const val CLA_ISO = 0x00
        const val CLA_TESLA = 0x80

        const val INS_SELECT = 0xA4
        const val INS_SELF_TEST = 0x01
        const val INS_GET_PUBLIC_KEY = 0x04
        const val INS_GET_VERSIONS = 0x07
        const val INS_AUTHENTICATE = 0x11
        const val INS_GET_FORM_FACTOR = 0x14

        /** 65-byte uncompressed P-256 vehicle public key + 16-byte random challenge. */
        const val AUTH_PAYLOAD_LENGTH = 81
        const val CHALLENGE_LENGTH = 16

        /** Tesla Phone Key HCE primary AID (probed first by Tesla NFC readers). */
        const val AID_TESLA_PHONE_KEY_HEX = "F465736C614C6F676963"

        /** Standard Tesla Key Card AID (ASCII "teslaLogic"). */
        const val AID_TESLA_LOGIC_HEX = "7465736C614C6F676963"

        /** Extended Tesla Key Card AID (ASCII "teslaLogic002"). */
        const val AID_TESLA_LOGIC_002_HEX = "7465736C614C6F676963303032"

        val AID_TESLA_PHONE_KEY: ByteArray = hexToBytes(AID_TESLA_PHONE_KEY_HEX)
        val AID_TESLA_LOGIC: ByteArray = hexToBytes(AID_TESLA_LOGIC_HEX)
        val AID_TESLA_LOGIC_002: ByteArray = hexToBytes(AID_TESLA_LOGIC_002_HEX)

        /** Standard Tesla Key Card form factor (`0x0001`). */
        val FORM_FACTOR_KEY_CARD: ByteArray = byteArrayOf(0x00, 0x01)

        /** Applet versions: teslaLogic v1 (0x0001), teslaStore v1 (0x0001). */
        val VERSION_BYTES: ByteArray = byteArrayOf(0x00, 0x01, 0x00, 0x01)

        val SW_OK: ByteArray = byteArrayOf(0x90.toByte(), 0x00)
        val SW_WRONG_LENGTH: ByteArray = byteArrayOf(0x67, 0x00)
        val SW_CONDITIONS_NOT_SATISFIED: ByteArray = byteArrayOf(0x69, 0x85.toByte())
        val SW_WRONG_DATA: ByteArray = byteArrayOf(0x6A, 0x80.toByte())
        val SW_FILE_NOT_FOUND: ByteArray = byteArrayOf(0x6A, 0x82.toByte())
        val SW_INCORRECT_P1P2: ByteArray = byteArrayOf(0x6A, 0x86.toByte())
        val SW_REFERENCED_DATA_NOT_FOUND: ByteArray = byteArrayOf(0x6A, 0x88.toByte())
        val SW_INS_NOT_SUPPORTED: ByteArray = byteArrayOf(0x6D, 0x00)
        val SW_CLA_NOT_SUPPORTED: ByteArray = byteArrayOf(0x6E, 0x00)
        val SW_INTERNAL_ERROR: ByteArray = byteArrayOf(0x6F, 0x00)

        fun isSupportedTeslaAid(aid: ByteArray): Boolean {
            return aid.contentEquals(AID_TESLA_PHONE_KEY) ||
                aid.contentEquals(AID_TESLA_LOGIC) ||
                aid.contentEquals(AID_TESLA_LOGIC_002)
        }

        /**
         * Computes the 16-byte Tesla NFC authentication response:
         * 1. `sharedSecret = ECDH_P256(cardPrivateKey, vehiclePublicKey)` (32-byte X coordinate)
         * 2. `aesKey = SHA-1(sharedSecret)[0..15]` (128-bit AES key)
         * 3. `response = AES-128-ECB-Encrypt(aesKey, challenge)` (16 bytes)
         */
        fun computeChallengeResponse(
            cardKey: EcdhKey,
            vehiclePublicKey: ByteArray,
            challenge: ByteArray
        ): ByteArray {
            require(challenge.size == CHALLENGE_LENGTH) { "Challenge must be 16 bytes" }
            val sharedX = cardKey.sharedSecret(vehiclePublicKey)
            val sha1 = MessageDigest.getInstance("SHA-1").digest(sharedX)
            val aesKey = sha1.copyOf(16)
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"))
            return cipher.doFinal(challenge)
        }

        /** Computes a short human-readable key fingerprint (`XXXX-XXXX`) from the 65-byte public key. */
        fun formatKeyFingerprint(publicKey: ByteArray?): String {
            if (publicKey == null || publicKey.isEmpty()) return ""
            val digest = MessageDigest.getInstance("SHA-256").digest(publicKey)
            val hex = digest.take(4).joinToString("") { "%02X".format(it) }
            return "${hex.substring(0, 4)}-${hex.substring(4, 8)}"
        }

        fun hexToBytes(hex: String): ByteArray {
            val clean = hex.replace(" ", "").trim()
            require(clean.length % 2 == 0) { "Hex string must have even length" }
            return ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
    }
}
