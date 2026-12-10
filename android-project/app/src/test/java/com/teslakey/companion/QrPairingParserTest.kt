package com.teslakey.companion

import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.PinParseResult
import com.teslakey.companion.server.TeslaMediaServerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPairingParserTest {

    @Test
    fun `parses valid 4-digit PIN and ?pairPin direct link`() {
        val fromPin = TeslaMediaServerClient.parsePairPinInput("4829")
        assertTrue(fromPin is PinParseResult.Valid)
        assertEquals("4829", (fromPin as PinParseResult.Valid).pin)

        val fromUrl = TeslaMediaServerClient.parsePairPinInput(
            "https://teslamedia.onrender.com/?pairPin=0427"
        )
        assertTrue(fromUrl is PinParseResult.Valid)
        assertEquals("0427", (fromUrl as PinParseResult.Valid).pin)
    }

    @Test
    fun `rejects invalid or blank PIN inputs`() {
        assertEquals(PinParseResult.Invalid, TeslaMediaServerClient.parsePairPinInput(""))
        assertEquals(PinParseResult.Invalid, TeslaMediaServerClient.parsePairPinInput("123"))
        assertEquals(PinParseResult.Invalid, TeslaMediaServerClient.parsePairPinInput("https://example.com"))
    }

    @Test
    fun `derives permanent RTDB userKey and restricts admin to sarkmmg`() {
        assertEquals("sarkmmg", SecurePrefsRepository.deriveUserKey("sarkmmg@gmail.com", "dev123"))
        assertEquals("guest_dev123", SecurePrefsRepository.deriveUserKey(null, "dev123"))
        assertTrue(SecurePrefsRepository.isAdminUserKey("sarkmmg"))
        assertFalse(SecurePrefsRepository.isAdminUserKey("guest_dev123"))
        assertFalse(SecurePrefsRepository.isAdminUserKey("otheruser"))
    }

    @Test
    fun `builds clean ?pairPin direct link`() {
        assertEquals(
            "https://teslamedia.onrender.com?pairPin=4829",
            TeslaMediaServerClient.buildPairPinUrl("https://teslamedia.onrender.com/", "4829")
        )
    }
}
