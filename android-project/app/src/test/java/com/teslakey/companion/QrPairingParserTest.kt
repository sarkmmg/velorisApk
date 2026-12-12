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

    @Test
    fun `builds Media WebView auto-auth URL for linked accounts and guest mode`() {
        assertEquals(
            "https://teslamedia.onrender.com/?pairKey=sarkmmg&pairEmail=sarkmmg%40gmail.com&pairName=Sark%20User&fromApk=1",
            com.teslakey.companion.ui.screens.buildMediaWebShellUrl(
                baseOrTargetUrl = "https://teslamedia.onrender.com",
                isLinked = true,
                userKey = "sarkmmg",
                email = "sarkmmg@gmail.com",
                displayName = "Sark User"
            )
        )
        assertEquals(
            "https://teslamedia.onrender.com/?fromApk=1",
            com.teslakey.companion.ui.screens.buildMediaWebShellUrl(
                baseOrTargetUrl = "https://teslamedia.onrender.com/?pairKey=sarkmmg&pairEmail=a%40b.com&pairName=Old",
                isLinked = false,
                userKey = "guest_dev123"
            )
        )
        assertEquals(
            "https://teslamedia.onrender.com/?fromApk=1",
            com.teslakey.companion.ui.screens.buildMediaWebShellUrl(
                baseOrTargetUrl = "https://teslamedia.onrender.com",
                isLinked = true,
                userKey = "guest_dev123"
            )
        )
        assertEquals(
            "https://teslamedia.onrender.com/?title=Demo&pairKey=sarkmmg&pairEmail=sarkmmg%40gmail.com&pairName=sarkmmg&fromApk=1",
            com.teslakey.companion.ui.screens.buildMediaWebShellUrl(
                baseOrTargetUrl = "https://teslamedia.onrender.com/?title=Demo",
                isLinked = true,
                userKey = "sarkmmg",
                email = "sarkmmg@gmail.com",
                displayName = "sarkmmg"
            )
        )

        val syncJs = com.teslakey.companion.ui.screens.buildWebViewAccountSyncJs(
            userKey = "sarkmmg",
            email = "sarkmmg@gmail.com",
            displayName = "Sark User"
        )
        assertTrue(syncJs.contains("localStorage.setItem('tm_user_key', \"sarkmmg\")"))
        assertTrue(syncJs.contains("localStorage.setItem('tm_user_email', \"sarkmmg@gmail.com\")"))
        assertTrue(syncJs.contains("localStorage.setItem('tm_user_name', \"Sark User\")"))
        assertTrue(syncJs.contains("window.S3XYBridge.signInUser(\"sarkmmg\", \"sarkmmg@gmail.com\", \"Sark User\")"))

        val clearJs = com.teslakey.companion.ui.screens.buildWebViewGuestClearJs()
        assertTrue(clearJs.contains("localStorage.removeItem('tm_user_key')"))
        assertTrue(clearJs.contains("localStorage.removeItem('tm_user_email')"))
        assertTrue(clearJs.contains("localStorage.removeItem('tm_user_name')"))
        assertTrue(clearJs.contains("localStorage.removeItem('teslamedia_google_auth_v1')"))

        assertTrue(com.teslakey.companion.ui.screens.isGoogleOAuthNavigation("accounts.google.com", "/o/oauth2/v2/auth"))
        assertTrue(com.teslakey.companion.ui.screens.isGoogleOAuthNavigation("t-you-8ea41.firebaseapp.com", "/__/auth/handler"))
        assertFalse(com.teslakey.companion.ui.screens.isGoogleOAuthNavigation("teslamedia.onrender.com", "/"))
        assertFalse(com.teslakey.companion.ui.screens.isGoogleOAuthNavigation("www.youtube.com", "/watch"))
    }
}
