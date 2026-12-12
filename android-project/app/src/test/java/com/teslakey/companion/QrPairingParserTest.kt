package com.teslakey.companion

import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.PairInputResult
import com.teslakey.companion.server.TeslaMediaServerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPairingParserTest {

    @Test
    fun `parses permanent ?pairKey QR URL and 6-digit pair code`() {
        val fromUrl = TeslaMediaServerClient.parsePairingInput(
            "https://teslamedia.onrender.com/?pairKey=sarkmmg"
        )
        assertTrue(fromUrl is PairInputResult.PairKey)
        assertEquals("sarkmmg", (fromUrl as PairInputResult.PairKey).userKey)

        val fromCode = TeslaMediaServerClient.parsePairingInput("731942")
        assertTrue(fromCode is PairInputResult.SixDigitCode)
        assertEquals("731942", (fromCode as PairInputResult.SixDigitCode).code)
    }

    @Test
    fun `rejects invalid inputs, short codes, and guest pairKeys`() {
        assertEquals(PairInputResult.Invalid, TeslaMediaServerClient.parsePairingInput(""))
        assertEquals(PairInputResult.Invalid, TeslaMediaServerClient.parsePairingInput("1234"))
        assertEquals(PairInputResult.Invalid, TeslaMediaServerClient.parsePairingInput("https://teslamedia.onrender.com/?pairKey=guest_abc123"))
        assertEquals(PairInputResult.Invalid, TeslaMediaServerClient.parsePairingInput("https://example.com"))
    }

    @Test
    fun `derives exact permanent RTDB userKey and restricts admin to sarkmmg`() {
        assertEquals("sarkmmg", SecurePrefsRepository.deriveUserKey("sarkmmg@gmail.com", "dev123"))
        assertEquals("john_doe", SecurePrefsRepository.deriveUserKey("John.Doe@gmail.com", "dev123"))
        assertEquals("a-b_1", SecurePrefsRepository.deriveUserKey("A-B_1@gmail.com", "dev123"))
        assertEquals("guest_dev123", SecurePrefsRepository.deriveUserKey(null, "dev123"))
        assertTrue(SecurePrefsRepository.isAdminUserKey("sarkmmg"))
        assertFalse(SecurePrefsRepository.isAdminUserKey("guest_dev123"))
        assertFalse(SecurePrefsRepository.isAdminUserKey("otheruser"))
    }

    @Test
    fun `computes deterministic FNV-1a 6-digit pair code and permanent QR URL`() {
        val code1 = TeslaMediaServerClient.computePairCode("sarkmmg")
        val code2 = SecurePrefsRepository.computePairCode("sarkmmg")
        assertEquals(code1, code2)
        assertEquals(6, code1.length)
        assertTrue(code1.toLong() in 100000L..999999L)

        assertEquals(
            "https://teslamedia.onrender.com/?pairKey=sarkmmg",
            TeslaMediaServerClient.buildPermanentPairQrUrl("sarkmmg")
        )
    }
}
