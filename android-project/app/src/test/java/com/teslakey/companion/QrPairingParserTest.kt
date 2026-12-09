package com.teslakey.companion

import com.teslakey.companion.server.QrParseResult
import com.teslakey.companion.server.TeslaMediaServerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QrPairingParserTest {

    @Test
    fun `parses valid TeslaMedia QR pairing url`() {
        val parsed = TeslaMediaServerClient.parsePairingQrUrl(
            "https://teslamedia.onrender.com/?pair=TM-1234&k=0123456789abcdef01234567"
        )
        assertTrue(parsed is QrParseResult.Valid)
        val valid = parsed as QrParseResult.Valid
        assertEquals("TM-1234", valid.code)
        assertEquals("0123456789abcdef01234567", valid.key)
    }

    @Test
    fun `rejects url missing k query parameter`() {
        val parsed = TeslaMediaServerClient.parsePairingQrUrl(
            "https://teslamedia.onrender.com/?pair=TM-1234"
        )
        assertEquals(QrParseResult.MissingKey, parsed)
    }

    @Test
    fun `rejects unrelated or blank qr text`() {
        assertEquals(QrParseResult.Invalid, TeslaMediaServerClient.parsePairingQrUrl(""))
        assertEquals(QrParseResult.Invalid, TeslaMediaServerClient.parsePairingQrUrl("https://example.com"))
    }
}
