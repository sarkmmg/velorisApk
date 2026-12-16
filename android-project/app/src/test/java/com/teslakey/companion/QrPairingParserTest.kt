package com.teslakey.companion

import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.server.PairInputResult
import com.teslakey.companion.server.TeslaMediaServerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun `classifies external Share links and builds zero-reload JS and cold-start URL`() {
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.MUSIC,
            com.teslakey.companion.ui.screens.classifySmartShare("https://music.youtube.com/watch?v=abc123")
        )
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.VIDEO,
            com.teslakey.companion.ui.screens.classifySmartShare("https://youtu.be/dQw4w9WgXcQ")
        )
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.VIDEO,
            com.teslakey.companion.ui.screens.classifySmartShare("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.MAP,
            com.teslakey.companion.ui.screens.classifySmartShare("https://maps.app.goo.gl/xyz123")
        )
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.MAP,
            com.teslakey.companion.ui.screens.classifySmartShare("https://yandex.ge/maps/?ll=44.82,41.71")
        )
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.MAP,
            com.teslakey.companion.ui.screens.classifySmartShare("Tbilisi 41.71, 44.82")
        )
        assertEquals(
            com.teslakey.companion.ui.screens.SmartShareType.OTHER,
            com.teslakey.companion.ui.screens.classifySmartShare("https://example.com/article")
        )

        assertEquals(
            "🎵 YT Music გაიხსნა მუსიკაში",
            com.teslakey.companion.ui.screens.smartShareToastMessage(com.teslakey.companion.ui.screens.SmartShareType.MUSIC)
        )
        assertEquals(
            "🎬 YouTube გაიგზავნა ვიდეოში",
            com.teslakey.companion.ui.screens.smartShareToastMessage(com.teslakey.companion.ui.screens.SmartShareType.VIDEO)
        )
        assertEquals(
            "🗺️ მისამართი ჩაისვა რუკაზე",
            com.teslakey.companion.ui.screens.smartShareToastMessage(com.teslakey.companion.ui.screens.SmartShareType.MAP)
        )

        val coldUrl = com.teslakey.companion.ui.screens.buildMediaWebShellUrl(
            baseOrTargetUrl = "https://teslamedia.onrender.com",
            isLinked = true,
            userKey = "sarkmmg",
            email = "sarkmmg@gmail.com",
            displayName = "Sark",
            shareText = "https://youtu.be/abc"
        )
        assertTrue(coldUrl.endsWith("&fromApk=1&share=https%3A%2F%2Fyoutu.be%2Fabc"))

        val routeJs = com.teslakey.companion.ui.screens.buildSmartShareRouteJs("https://youtu.be/abc")
        assertTrue(routeJs.contains("window.S3XYBridge.routeSmartLink(\"https://youtu.be/abc\")"))
        assertTrue(routeJs.contains("window.classifyAndRouteSmartLink(\"https://youtu.be/abc\")"))
    }

    @Test
    fun `parses RTDB vehicle location JSON and validates coordinates and charger routing`() {
        val raw = """{"lat":41.7151,"lng":44.8271,"heading":180,"accuracy":10,"updatedAt":1734280000000}"""
        val parsed = TeslaMediaServerClient.parseVehicleLocationJson(raw, defaultSource = "cloud")
        assertTrue(parsed != null)
        assertEquals(41.7151, parsed!!.lat, 0.00001)
        assertEquals(44.8271, parsed.lng, 0.00001)
        assertEquals(180.0, parsed.heading!!, 0.00001)
        assertEquals(10.0, parsed.accuracy!!, 0.00001)
        assertEquals(1734280000000L, parsed.updatedAt)
        assertEquals("cloud", parsed.source)

        // Reject null, empty, Null Island (0,0), and out-of-range coordinates
        assertEquals(null, TeslaMediaServerClient.parseVehicleLocationJson("null"))
        assertEquals(null, TeslaMediaServerClient.parseVehicleLocationJson("""{"lat":0.0,"lng":0.0}"""))
        assertEquals(null, TeslaMediaServerClient.parseVehicleLocationJson("""{"lat":95.0,"lng":44.8}"""))
        assertFalse(TeslaMediaServerClient.isValidCoordinates(0.0, 0.0))
        assertFalse(TeslaMediaServerClient.isValidCoordinates(Double.NaN, 44.8))
        assertTrue(TeslaMediaServerClient.isValidCoordinates(41.7151, 44.8271))

        // Haversine distance Tbilisi -> Batumi (~265 km straight line)
        val tbilisiToBatumiKm = com.teslakey.companion.ui.screens.haversineKm(41.7151, 44.8271, 41.6168, 41.6367)
        assertTrue(tbilisiToBatumiKm in 250.0..280.0)
        assertEquals(0.0, com.teslakey.companion.ui.screens.haversineKm(41.7151, 44.8271, 41.7151, 44.8271), 0.001)

        // Car-to-charger Google Maps route & nearby search URIs
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=41.715100,44.827100&travelmode=driving",
            com.teslakey.companion.ui.screens.buildNavigateToCarUrl(41.7151, 44.8271)
        )
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&origin=41.715100,44.827100&destination=41.616800,41.636700&travelmode=driving",
            com.teslakey.companion.ui.screens.buildCarToChargerRouteUrl(41.7151, 44.8271, 41.6168, 41.6367)
        )
        val nearUri = com.teslakey.companion.ui.screens.buildChargersNearCarMapsUri(41.7151, 44.8271, "EV charging station CCS2")
        assertEquals("geo:41.715100,44.827100?q=EV%20charging%20station%20CCS2", nearUri)
    }

    @Test
    fun `keeps BLE and foreground service running in background when telemetry upload is enabled`() {
        assertTrue(
            com.teslakey.companion.ble.TeslaBleEngine.shouldKeepBleAliveInBackground(
                passiveProximityEnabled = false,
                backgroundTelemetrySyncEnabled = true
            )
        )
        assertTrue(
            com.teslakey.companion.ble.TeslaBleEngine.shouldKeepBleAliveInBackground(
                passiveProximityEnabled = true,
                backgroundTelemetrySyncEnabled = false
            )
        )
        assertFalse(
            com.teslakey.companion.ble.TeslaBleEngine.shouldKeepBleAliveInBackground(
                passiveProximityEnabled = false,
                backgroundTelemetrySyncEnabled = false
            )
        )

        assertTrue(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = true,
                passivePhoneKeyEnabled = false,
                uploadTelemetryEnabled = true
            )
        )
        assertFalse(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = false,
                passivePhoneKeyEnabled = true,
                uploadTelemetryEnabled = true
            )
        )
        assertFalse(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = true,
                passivePhoneKeyEnabled = false,
                uploadTelemetryEnabled = false
            )
        )
    }

    @Test
    fun `proximity phone key handles walk-away lock, silent approach, close unlock, door chime, and auto drive`() {
        val engine = com.teslakey.companion.ble.ProximityPhoneKeyEngine()
        var t = 100_000L

        // Driver parked, exits car, closes door (RSSI strong at -60 dBm -> monitoring)
        var d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -60, isLocked = false,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        assertFalse(d.playDoorOpenChime)

        // Safety check: NEVER walk-away lock if a door is still open even when RSSI stays weak
        for (rssi in listOf(-86, -88, -87)) {
            t += 2_500L
            d = engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = rssi, isLocked = false,
                    anyDoorOpen = true, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            )
            assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        }

        // Door closes while driver is away (smoothed RSSI <= -82 dBm) -> Walk-Away Auto-Lock!
        t += 2_500L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -87, isLocked = false,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.LOCK_WALK_AWAY, d.action)
        assertTrue(d.walkAwayArmed)

        // Driver returns to medium range (-72 dBm): stays COMPLETELY SILENT & LOCKED (no premature unlock!)
        t += 20_000L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -72, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        assertFalse(d.playDoorOpenChime)
        assertEquals(com.teslakey.companion.ble.ProximityStatusCode.APPROACHING_SILENT, d.status)

        // Driver walks right up to the door (-60, -59, -58 dBm) -> Close-Range Silent Unlock!
        t += 2_500L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -60, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        t += 2_500L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -59, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        t += 2_500L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -58, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.UNLOCK_APPROACH, d.action)
        assertFalse(d.playDoorOpenChime) // Silent until door is actually opened!

        // Driver opens the door -> plays door-open chime AND auto-enables Keyless Drive!
        t += 2_500L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -55, isLocked = false,
                anyDoorOpen = true, userPresentInCar = true,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertTrue(d.playDoorOpenChime)
        assertEquals(com.teslakey.companion.ble.ProximityAction.ENABLE_KEYLESS_DRIVE, d.action)

        // Manually locking right next to the car must NOT immediately auto-unlock
        t += 30_000L
        engine.onManualCommandSucceeded("lock", t)
        for (i in 1..3) {
            t += 2_500L
            d = engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -56, isLocked = true,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            )
            assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        }
    }

    @Test
    fun `lock and unlock confirmation sounds follow parked vs started and silent approach rules`() {
        // Parked & not started
        val parkedOff = com.teslakey.companion.ble.ProximityPhoneKeyEngine.isCarStartedOrDriving(
            remoteStartActive = false, gear = "P", speedKmh = 0.0
        )
        assertFalse(parkedOff)
        assertTrue(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
            com.teslakey.companion.ble.LockSoundEvent.MANUAL_LOCK, parkedOff
        ))
        assertTrue(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
            com.teslakey.companion.ble.LockSoundEvent.MANUAL_UNLOCK, parkedOff
        ))
        assertTrue(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
            com.teslakey.companion.ble.LockSoundEvent.WALK_AWAY_LOCK, parkedOff
        ))
        assertTrue(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
            com.teslakey.companion.ble.LockSoundEvent.DOOR_OPEN_AFTER_APPROACH, parkedOff
        ))
        // Passive approach unlock before door opens is ALWAYS silent
        assertFalse(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(
            com.teslakey.companion.ble.LockSoundEvent.APPROACH_UNLOCK_SILENT, parkedOff
        ))

        // Car is started (remote start active) or in D/R/N or moving -> ALL lock/unlock sounds MUST be muted!
        val remoteStarted = com.teslakey.companion.ble.ProximityPhoneKeyEngine.isCarStartedOrDriving(
            remoteStartActive = true, gear = "P", speedKmh = 0.0
        )
        val inDrive = com.teslakey.companion.ble.ProximityPhoneKeyEngine.isCarStartedOrDriving(
            remoteStartActive = false, gear = "D", speedKmh = 0.0
        )
        val moving = com.teslakey.companion.ble.ProximityPhoneKeyEngine.isCarStartedOrDriving(
            remoteStartActive = false, gear = "P", speedKmh = 5.0
        )
        assertTrue(remoteStarted)
        assertTrue(inDrive)
        assertTrue(moving)

        for (event in com.teslakey.companion.ble.LockSoundEvent.values()) {
            assertFalse(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(event, remoteStarted))
            assertFalse(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(event, inDrive))
            assertFalse(com.teslakey.companion.ble.ProximityPhoneKeyEngine.shouldPlayLockUnlockSound(event, moving))
        }
    }

    @Test
    fun `classifies battery color tiers strictly at 30 percent and 20 percent thresholds`() {
        val unknown = com.teslakey.companion.ble.BatteryColorTier.UNKNOWN
        val red = com.teslakey.companion.ble.BatteryColorTier.CRITICAL_RED
        val amber = com.teslakey.companion.ble.BatteryColorTier.LOW_AMBER
        val green = com.teslakey.companion.ble.BatteryColorTier.HEALTHY_GREEN

        assertEquals(unknown, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(null))
        assertEquals(red, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(0))
        assertEquals(red, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(10))
        assertEquals(red, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(19))
        assertEquals(amber, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(20))
        assertEquals(amber, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(25))
        assertEquals(amber, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(29))
        assertEquals(green, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(30))
        assertEquals(green, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(50))
        assertEquals(green, com.teslakey.companion.ble.VinUtils.classifyBatteryColorTier(100))
    }

    @Test
    fun `decodes full Tesla VIN specs across models, years, factories, and rejects non-Tesla auto-detect`() {
        // 2023 Model Y Dual Motor AWD Long Range (Fremont, USA)
        val modelY = com.teslakey.companion.ble.VinUtils.parseVinInfo("7SAYGDEE5PF123456")!!
        assertTrue(modelY.isKnownTeslaModel)
        assertEquals('Y', modelY.modelCode)
        assertEquals("Model Y", modelY.modelName)
        assertEquals(2023, modelY.modelYear)
        assertEquals("2023 Model Y", modelY.shortTitle)
        assertEquals("Dual Motor AWD (Long Range)", modelY.driveUnit)
        assertEquals("Electric (Lithium-Ion NMC / NCA)", modelY.batteryType)
        assertEquals("Fremont, CA (USA)", modelY.plantLocation)
        assertEquals("123456", modelY.serialNumber)

        // 2024 Model 3 Giga Shanghai LFP Single Motor RWD
        val model3 = com.teslakey.companion.ble.VinUtils.parseVinInfo("LRW3E7FS0RC654321")!!
        assertTrue(model3.isKnownTeslaModel)
        assertEquals("Model 3", model3.modelName)
        assertEquals(2024, model3.modelYear)
        assertEquals("Electric (LFP · Lithium Iron Phosphate)", model3.batteryType)
        assertEquals("Shanghai (Giga Shanghai, China)", model3.plantLocation)

        // 2022 Model S Plaid (Fremont)
        val modelS = com.teslakey.companion.ble.VinUtils.parseVinInfo("5YJSA1E60NF000042")!!
        assertTrue(modelS.isKnownTeslaModel)
        assertEquals("Model S", modelS.modelName)
        assertEquals(2022, modelS.modelYear)
        assertEquals("Tri Motor AWD (Plaid)", modelS.driveUnit)

        // 2024 Cybertruck Cyberbeast (Giga Texas)
        val cyber = com.teslakey.companion.ble.VinUtils.parseVinInfo("7G2CEHEE0RA000777")!!
        assertTrue(cyber.isKnownTeslaModel)
        assertEquals("Cybertruck", cyber.modelName)
        assertEquals(2024, cyber.modelYear)
        assertEquals("Tri Motor AWD (Cyberbeast)", cyber.driveUnit)
        assertEquals("Austin, TX (Giga Texas, USA)", cyber.plantLocation)

        // 2025 Model Y Juniper (Giga Berlin)
        val juniper = com.teslakey.companion.ble.VinUtils.parseVinInfo("XP7YGCEK0SB111222")!!
        assertTrue(juniper.isKnownTeslaModel)
        assertEquals("Model Y Juniper", juniper.modelName)
        assertEquals(2025, juniper.modelYear)
        assertEquals("Berlin-Brandenburg (Giga Berlin, Germany)", juniper.plantLocation)

        // Non-Tesla VIN should NOT trigger automatic Tesla model detection (falls back to manual selection)
        val nonTesla = com.teslakey.companion.ble.VinUtils.parseVinInfo("WBA3A5C50CF256991")!!
        assertFalse(nonTesla.isKnownTeslaModel)
    }

    @Test
    fun parsesAndValidatesYtResolveRequestAndFreshnessWindow() {
        val now = 1_734_280_010_000L
        val parsed = TeslaMediaServerClient.parseYtResolveRequestJson(
            """{"videoId":"aqz-KE-bpKQ","sessionId":"sess-42","pushUrl":"https://teslamedia.onrender.com/api/drive-stream/push?id=sess-42","requestedAt":1734280000000}"""
        )
        assertNotNull(parsed)
        assertEquals("aqz-KE-bpKQ", parsed!!.videoId)
        assertEquals("sess-42", parsed.sessionId)
        assertEquals("https://teslamedia.onrender.com/api/drive-stream/push?id=sess-42", parsed.pushUrl)
        assertEquals(1_734_280_000_000L, parsed.requestedAt)
        assertTrue(com.teslakey.companion.server.YouTubeStreamResolver.isValidVideoId(parsed.videoId))
        assertTrue(com.teslakey.companion.server.YouTubeStreamResolver.isFreshRequest(parsed.requestedAt, now))
        assertTrue(com.teslakey.companion.server.YouTubeStreamResolver.isValidPushUrl(parsed.pushUrl))

        // Reject insecure or local push URLs
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isValidPushUrl("http://teslamedia.onrender.com/api/drive-stream/push?id=1"))
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isValidPushUrl("https://localhost/push"))
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isValidPushUrl("https://127.0.0.1/push"))
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isValidPushUrl(""))

        // Encodes resolving, streaming, and error ytResolveResult payloads cleanly
        val resolvingEncoded = TeslaMediaServerClient.encodeYtResolveResultJson(
            com.teslakey.companion.server.YtResolveResult(
                videoId = "aqz-KE-bpKQ",
                status = "resolving",
                resolvedAt = 1_734_280_010_000L
            )
        )
        assertTrue(resolvingEncoded.contains("\"videoId\":\"aqz-KE-bpKQ\""))
        assertTrue(resolvingEncoded.contains("\"status\":\"resolving\""))
        assertFalse(resolvingEncoded.contains("\"error\""))

        val encoded = TeslaMediaServerClient.encodeYtResolveResultJson(
            com.teslakey.companion.server.YtResolveResult(
                videoId = "aqz-KE-bpKQ",
                status = "streaming",
                resolvedAt = 1_734_280_011_000L
            )
        )
        assertTrue(encoded.contains("\"videoId\":\"aqz-KE-bpKQ\""))
        assertTrue(encoded.contains("\"status\":\"streaming\""))
        assertTrue(encoded.contains("\"resolvedAt\":1734280011000"))
        assertFalse(encoded.contains("streamUrl"))

        val errorEncoded = TeslaMediaServerClient.encodeYtResolveResultJson(
            com.teslakey.companion.server.YtResolveResult(
                videoId = "aqz-KE-bpKQ",
                status = null,
                error = com.teslakey.companion.server.YouTubeStreamResolver.STREAM_NOT_FOUND_ERROR,
                resolvedAt = 1_734_280_012_000L
            )
        )
        assertTrue(errorEncoded.contains("\"videoId\":\"aqz-KE-bpKQ\""))
        assertTrue(errorEncoded.contains("\"error\":\"YouTube stream not found\""))
        assertTrue(errorEncoded.contains("\"resolvedAt\":1734280012000"))
        assertFalse(errorEncoded.contains("\"status\""))

        // Exact 30s boundary is fresh; 30s + 1ms is stale
        assertTrue(com.teslakey.companion.server.YouTubeStreamResolver.isFreshRequest(now - 30_000L, now))
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isFreshRequest(now - 30_001L, now))
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isFreshRequest(0L, now))

        // Reject invalid video IDs and null payloads
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isValidVideoId("bad"))
        assertFalse(com.teslakey.companion.server.YouTubeStreamResolver.isValidVideoId("aqz-KE-bpK!"))
        assertNull(TeslaMediaServerClient.parseYtResolveRequestJson("null"))
    }

    @Test
    fun buildsInnertubePayloadsAndExtractsItag18Mp4OrHlsStreams() {
        // Priority order must be ANDROID_VR -> IOS -> ANDROID
        assertEquals(
            listOf(
                com.teslakey.companion.server.InnertubeClient.ANDROID_VR,
                com.teslakey.companion.server.InnertubeClient.IOS,
                com.teslakey.companion.server.InnertubeClient.ANDROID
            ),
            com.teslakey.companion.server.YouTubeStreamResolver.INNERTUBE_CLIENT_ORDER
        )

        val vrPayload = com.teslakey.companion.server.YouTubeStreamResolver.buildInnertubePayload(
            "aqz-KE-bpKQ",
            com.teslakey.companion.server.InnertubeClient.ANDROID_VR
        )
        assertTrue(vrPayload.contains("\"clientName\":\"ANDROID_VR\""))
        assertTrue(vrPayload.contains("\"clientVersion\":\"1.56.21\""))
        assertTrue(vrPayload.contains("\"deviceMake\":\"Oculus\""))
        assertTrue(vrPayload.contains("\"deviceModel\":\"Quest 3\""))
        assertTrue(vrPayload.contains("\"videoId\":\"aqz-KE-bpKQ\""))

        val iosPayload = com.teslakey.companion.server.YouTubeStreamResolver.buildInnertubePayload(
            "aqz-KE-bpKQ",
            com.teslakey.companion.server.InnertubeClient.IOS
        )
        assertTrue(iosPayload.contains("\"clientName\":\"IOS\""))
        assertTrue(iosPayload.contains("\"clientVersion\":\"19.29.1\""))
        assertTrue(iosPayload.contains("\"videoId\":\"aqz-KE-bpKQ\""))

        val androidPayload = com.teslakey.companion.server.YouTubeStreamResolver.buildInnertubePayload(
            "aqz-KE-bpKQ",
            com.teslakey.companion.server.InnertubeClient.ANDROID
        )
        assertTrue(androidPayload.contains("\"clientName\":\"ANDROID\""))
        assertTrue(androidPayload.contains("\"videoId\":\"aqz-KE-bpKQ\""))

        // extractMp4StreamUrl must pick itag=18 MP4 even when hlsManifestUrl is present
        val mixedResponse = """
            {
              "playabilityStatus": {"status": "OK"},
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_variant/example.m3u8",
                "formats": [
                  {"itag": 18, "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", "url": "https://rr1.googlevideo.com/videoplayback?itag=18"}
                ]
              }
            }
        """.trimIndent()
        assertEquals(
            "https://rr1.googlevideo.com/videoplayback?itag=18",
            com.teslakey.companion.server.YouTubeStreamResolver.extractMp4StreamUrl(mixedResponse)
        )
        assertEquals(
            "https://manifest.googlevideo.com/api/manifest/hls_variant/example.m3u8",
            com.teslakey.companion.server.YouTubeStreamResolver.extractPlayableStreamUrl(mixedResponse)
        )

        // extractMp4StreamUrl returns null for HLS-only response so relay falls back to ANDROID client
        val hlsOnlyResponse = """
            {
              "playabilityStatus": {"status": "OK"},
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_variant/only.m3u8"
              }
            }
        """.trimIndent()
        assertNull(com.teslakey.companion.server.YouTubeStreamResolver.extractMp4StreamUrl(hlsOnlyResponse))

        // Picks itag = 18 (video/mp4 + audio) over other formats
        val mp4Response = """
            {
              "playabilityStatus": {"status": "OK"},
              "streamingData": {
                "formats": [
                  {"itag": 22, "mimeType": "video/mp4", "url": "https://rr1.googlevideo.com/videoplayback?itag=22"},
                  {"itag": 18, "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"", "url": "https://rr1.googlevideo.com/videoplayback?itag=18"}
                ]
              }
            }
        """.trimIndent()
        assertEquals(
            "https://rr1.googlevideo.com/videoplayback?itag=18",
            com.teslakey.companion.server.YouTubeStreamResolver.extractMp4StreamUrl(mp4Response)
        )

        // Reject insecure http:// URLs or missing streamingData
        val insecureResponse = """
            {
              "streamingData": {
                "formats": [
                  {"itag": 18, "mimeType": "video/mp4", "url": "http://insecure.example.com/video.mp4"}
                ]
              }
            }
        """.trimIndent()
        assertNull(com.teslakey.companion.server.YouTubeStreamResolver.extractMp4StreamUrl(insecureResponse))
        assertNull(com.teslakey.companion.server.YouTubeStreamResolver.extractMp4StreamUrl("""{"playabilityStatus":{"status":"LOGIN_REQUIRED"}}"""))
    }

    @Test
    fun treatsVcsecAlreadyOnAndAlreadyOffAsBenignSuccess() {
        assertTrue(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError("GENERICERROR_ALREADY_ON"))
        assertTrue(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError("GENERICERROR_ALREADY_OFF"))
        assertTrue(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError("vcsec could not execute command: GENERICERROR_ALREADY_ON"))
        assertTrue(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError("vcsec could not execute command: GENERICERROR_ALREADY_OFF"))
        assertFalse(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError("GENERICERROR_UNAUTHORIZED"))
        assertFalse(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError("GENERICERROR_CLOSURES_OPEN"))
        assertFalse(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError(""))
        assertFalse(io.github.teslablecontrol.protocol.vehicle.VehicleClient.isBenignAlreadyStateError(null))
    }

    @Test
    fun carGatewayProtectsWalkAwayLockAndThrottlesGpsAndTelemetryCorrectly() {
        // 1. Walk-Away Lock safety: in Car Gateway Mode, BLE MUST NOT stay connected in background
        assertFalse(
            com.teslakey.companion.ble.TeslaBleEngine.shouldKeepBleAliveInBackground(
                passiveProximityEnabled = true,
                backgroundTelemetrySyncEnabled = true,
                isCarGatewayMode = true
            )
        )
        // Yet the foreground service MUST stay running to listen to Firebase commands, YouTube requests & GPS
        assertTrue(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = true,
                passivePhoneKeyEnabled = false,
                uploadTelemetryEnabled = false,
                isCarGatewayMode = true
            )
        )
        // And even when BLE is disabled & Car Gateway is off, having a userKey keeps the service running for ytResolveRequest
        assertTrue(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = false,
                passivePhoneKeyEnabled = false,
                uploadTelemetryEnabled = false,
                isCarGatewayMode = false,
                hasUserKey = true
            )
        )

        // 2. GPS upload rules: first point always uploads
        val t0 = 1_734_280_000_000L
        val origin = com.teslakey.companion.server.GatewayLocationPoint(
            lat = 41.7151,
            lng = 44.8271,
            speedKmh = 0.0,
            timestampMs = t0
        )
        assertTrue(com.teslakey.companion.server.CarGatewayManager.shouldUploadGatewayLocation(null, origin))

        // Moving (> 5 km/h): throttled below 5s, uploaded at >= 5s
        assertFalse(
            com.teslakey.companion.server.CarGatewayManager.shouldUploadGatewayLocation(
                origin,
                origin.copy(speedKmh = 35.0, timestampMs = t0 + 4_999L)
            )
        )
        assertTrue(
            com.teslakey.companion.server.CarGatewayManager.shouldUploadGatewayLocation(
                origin,
                origin.copy(speedKmh = 35.0, timestampMs = t0 + 5_000L)
            )
        )

        // Parked (<= 5 km/h): skipped if < 30m and < 10 min
        assertFalse(
            com.teslakey.companion.server.CarGatewayManager.shouldUploadGatewayLocation(
                origin,
                origin.copy(lat = 41.71515, lng = 44.8271, speedKmh = 1.0, timestampMs = t0 + 60_000L)
            )
        )
        // Parked (> 30m displacement): uploads immediately (~55m north)
        assertTrue(
            com.teslakey.companion.server.CarGatewayManager.shouldUploadGatewayLocation(
                origin,
                origin.copy(lat = 41.7156, lng = 44.8271, speedKmh = 2.0, timestampMs = t0 + 10_000L)
            )
        )
        // Parked (>= 10 min elapsed): uploads even without movement
        assertTrue(
            com.teslakey.companion.server.CarGatewayManager.shouldUploadGatewayLocation(
                origin,
                origin.copy(speedKmh = 0.0, timestampMs = t0 + 600_000L)
            )
        )

        // 3. Periodic on-demand BLE telemetry intervals: 15m idle, 2m charging
        assertEquals(900_000L, com.teslakey.companion.server.CarGatewayManager.periodicTelemetryIntervalMs(isCharging = false))
        assertEquals(120_000L, com.teslakey.companion.server.CarGatewayManager.periodicTelemetryIntervalMs(isCharging = true))
        assertTrue(com.teslakey.companion.server.CarGatewayManager.isPeriodicTelemetryDue(0L, t0, isCharging = false))
        assertFalse(com.teslakey.companion.server.CarGatewayManager.isPeriodicTelemetryDue(t0, t0 + 899_999L, isCharging = false))
        assertTrue(com.teslakey.companion.server.CarGatewayManager.isPeriodicTelemetryDue(t0, t0 + 900_000L, isCharging = false))
        assertFalse(com.teslakey.companion.server.CarGatewayManager.isPeriodicTelemetryDue(t0, t0 + 119_999L, isCharging = true))
        assertTrue(com.teslakey.companion.server.CarGatewayManager.isPeriodicTelemetryDue(t0, t0 + 120_000L, isCharging = true))

        // 4. Telemetry request JSON parsing + freshness + refresh_telemetry command mapping
        val reqObj = TeslaMediaServerClient.parseTelemetryRequestJson(
            """{"requestedAt":1734280000000,"vin":"7SAYGDEE5PF123456","reason":"manual"}"""
        )
        assertNotNull(reqObj)
        assertEquals(1_734_280_000_000L, reqObj!!.requestedAt)
        assertEquals("7SAYGDEE5PF123456", reqObj.vin)
        assertTrue(com.teslakey.companion.server.CarGatewayManager.isTelemetryRequestFresh(reqObj.requestedAt, t0 + 30_000L))
        assertFalse(com.teslakey.companion.server.CarGatewayManager.isTelemetryRequestFresh(reqObj.requestedAt, t0 + 65_000L))

        val reqTs = TeslaMediaServerClient.parseTelemetryRequestJson("1734280000000")
        assertNotNull(reqTs)
        assertEquals(1_734_280_000_000L, reqTs!!.requestedAt)
        assertNull(TeslaMediaServerClient.parseTelemetryRequestJson("null"))

        val refreshResolved = TeslaMediaServerClient.resolveRemoteBleCommand(
            remoteCommand = "refresh_telemetry",
            isLocked = true,
            isClimateOn = false,
            isTrunkOpen = false,
            isChargePortOpen = false
        )
        assertEquals("refresh_telemetry", refreshResolved?.commandId)
    }

    @Test
    fun s3xyMirrorScalesAspectRatioParsesCommandsAndBuildsUrlsCorrectly() {
        // 1. Portrait 1080x2340 -> 540x1170; Landscape 2340x1080 -> 1170x540
        val portrait = com.teslakey.companion.mirror.MirrorProtocol.computeScaledDimensions(1080, 2340)
        assertEquals(540, portrait.width)
        assertEquals(1170, portrait.height)

        val landscape = com.teslakey.companion.mirror.MirrorProtocol.computeScaledDimensions(2340, 1080)
        assertEquals(1170, landscape.width)
        assertEquals(540, landscape.height)

        // Small screen is not upscaled and stays even
        val small = com.teslakey.companion.mirror.MirrorProtocol.computeScaledDimensions(480, 800)
        assertEquals(480, small.width)
        assertEquals(800, small.height)

        // 2. mirrorState JSON encoding
        val activeJson = com.teslakey.companion.mirror.MirrorProtocol.encodeMirrorStateJson(
            active = true,
            width = 540,
            height = 1170,
            updatedAt = 1_734_280_000_000L
        )
        assertTrue(activeJson.contains("\"active\":true"))
        assertTrue(activeJson.contains("\"width\":540"))
        assertTrue(activeJson.contains("\"height\":1170"))
        assertTrue(activeJson.contains("\"updatedAt\":1734280000000"))

        val inactiveJson = com.teslakey.companion.mirror.MirrorProtocol.encodeMirrorStateJson(
            active = false,
            updatedAt = 1_734_280_005_000L
        )
        assertTrue(inactiveJson.contains("\"active\":false"))
        assertFalse(inactiveJson.contains("\"width\""))

        // 3. mirrorCommand parsing, clamping, and 10s freshness window
        val now = 1_734_280_010_000L
        val tap = com.teslakey.companion.mirror.MirrorProtocol.parseMirrorCommandJson(
            """{"type":"tap","x":0.5,"y":0.25,"ts":1734280005000}"""
        )
        assertNotNull(tap)
        assertEquals("tap", tap!!.type)
        assertEquals(0.5f, tap.x, 0.0001f)
        assertEquals(0.25f, tap.y, 0.0001f)
        assertTrue(com.teslakey.companion.mirror.MirrorProtocol.isMirrorCommandFresh(tap.ts, now))
        assertFalse(com.teslakey.companion.mirror.MirrorProtocol.isMirrorCommandFresh(now - 10_001L, now))
        assertEquals(540f, com.teslakey.companion.mirror.MirrorProtocol.normalizedToPixel(0.5f, 1080), 0.1f)

        val swipe = com.teslakey.companion.mirror.MirrorProtocol.parseMirrorCommandJson(
            """{"type":"swipe","x1":0.1,"y1":0.8,"x2":0.9,"y2":0.2,"durationMs":25,"ts":1734280009000}"""
        )
        assertNotNull(swipe)
        assertEquals("swipe", swipe!!.type)
        assertEquals(80L, swipe.durationMs) // clamped to >= 80ms

        val launch = com.teslakey.companion.mirror.MirrorProtocol.parseMirrorCommandJson(
            """{"type":"launch_app","pkg":"com.google.android.youtube","ts":1734280009500}"""
        )
        assertNotNull(launch)
        assertEquals("com.google.android.youtube", launch!!.pkg)
        assertTrue(com.teslakey.companion.mirror.MirrorProtocol.isValidPackageName(launch.pkg))
        assertFalse(com.teslakey.companion.mirror.MirrorProtocol.isValidPackageName("not a pkg"))
        assertNull(com.teslakey.companion.mirror.MirrorProtocol.parseMirrorCommandJson("null"))

        // 4. Mirror HTTP endpoint URLs
        assertEquals(
            "https://teslamedia.onrender.com/api/drive-stream/mirror/frame?userKey=sarkmmg&w=540&h=1170",
            com.teslakey.companion.mirror.MirrorProtocol.buildMirrorFrameUrl("sarkmmg", 540, 1170, TeslaMediaServerClient.SERVER_BASE)
        )
        assertEquals(
            "https://teslamedia.onrender.com/api/drive-stream/mirror/stop?userKey=sarkmmg",
            com.teslakey.companion.mirror.MirrorProtocol.buildMirrorStopUrl("sarkmmg", TeslaMediaServerClient.SERVER_BASE)
        )
    }
}
