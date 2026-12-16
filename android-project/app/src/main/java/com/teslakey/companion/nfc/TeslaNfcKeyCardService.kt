package com.teslakey.companion.nfc

import android.content.Context
import android.nfc.cardemulation.HostApduService
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Android HCE (Host-based Card Emulation) service emulating a Tesla NFC Key Card (`teslaLogic`).
 *
 * Works with screen awake (no unlock required via `requireDeviceUnlock="false"` in XML) without
 * Bluetooth or Internet connectivity. Supports adding the phone in Tesla via
 * `Controls -> Locks -> Keys -> Add Key` and subsequently unlocking/locking at the B-pillar and
 * starting the car from the center console.
 */
class TeslaNfcKeyCardService : HostApduService() {

    private val store: NfcKeyCardStore by lazy {
        NfcKeyCardStore.getInstance(applicationContext)
    }

    private val processor: TeslaNfcApduProcessor by lazy {
        TeslaNfcApduProcessor(
            isEnabledProvider = { store.isCardEnabled() },
            keyProvider = { store.getOrCreateKey() }
        )
    }

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        val result = processor.processCommand(commandApdu)
        if (result.event == NfcTapEvent.AUTHENTICATED || result.event == NfcTapEvent.PUBLIC_KEY_READ) {
            store.recordTapEvent(result.event)
            vibrateOnTap()
        }
        return result.response
    }

    override fun onDeactivated(reason: Int) {
        processor.resetSession()
    }

    private fun vibrateOnTap() {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(45L, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(45L)
                }
            }
        }
    }
}
