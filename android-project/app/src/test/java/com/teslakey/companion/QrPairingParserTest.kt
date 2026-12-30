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
    fun `keeps read-only BLE and Fleet background telemetry running while keeping passive phone key opt-in`() {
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
        assertTrue(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = false,
                passivePhoneKeyEnabled = false,
                uploadTelemetryEnabled = true,
                hasTeslaFleetToken = true
            )
        )
        assertFalse(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = false,
                passivePhoneKeyEnabled = true,
                uploadTelemetryEnabled = true,
                hasTeslaFleetToken = false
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
    fun `walk-away lock NEVER triggers when cabin occupancy or door state is unknown`() {
        val engine = com.teslakey.companion.ble.ProximityPhoneKeyEngine()
        var t = 200_000L
        repeat(20) {
            t += 400L
            val d = engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -92, isLocked = false,
                    anyDoorOpen = false, userPresentInCar = null,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            )
            assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        }
    }

    @Test
    fun `official Tesla coexistence allows read-only telemetry sync and yields when both proximity and telemetry are OFF`() {
        assertTrue(
            com.teslakey.companion.ble.OfficialTeslaCoexistence.shouldYieldAutoBleToOfficialApp(
                passivePhoneKeyEnabled = false,
                officialTeslaInstalled = true,
                anotherAppHoldsVehicleGatt = false,
                backgroundTelemetrySyncEnabled = false
            )
        )
        assertTrue(
            com.teslakey.companion.ble.OfficialTeslaCoexistence.shouldYieldAutoBleToOfficialApp(
                passivePhoneKeyEnabled = false,
                officialTeslaInstalled = false,
                anotherAppHoldsVehicleGatt = true,
                backgroundTelemetrySyncEnabled = false
            )
        )
        assertFalse(
            com.teslakey.companion.ble.OfficialTeslaCoexistence.shouldYieldAutoBleToOfficialApp(
                passivePhoneKeyEnabled = false,
                officialTeslaInstalled = true,
                anotherAppHoldsVehicleGatt = true,
                backgroundTelemetrySyncEnabled = true
            )
        )
        assertFalse(
            com.teslakey.companion.ble.OfficialTeslaCoexistence.shouldYieldAutoBleToOfficialApp(
                passivePhoneKeyEnabled = true,
                officialTeslaInstalled = true,
                anotherAppHoldsVehicleGatt = true,
                backgroundTelemetrySyncEnabled = false
            )
        )
    }

    @Test
    fun `OBD2 sleep-safe auto-connect pauses while car is locked-parked and decodes 0x401 bricks and anomalies`() {
        // Sleep safety: locked + parked + not charging -> pause auto-connect
        assertTrue(
            com.teslakey.companion.obd2.Obd2BatteryAnalyzer.isVehicleLockedAndIdle(
                locked = true, charging = false, gear = "P", speedKmh = 0.0
            )
        )
        assertFalse(
            com.teslakey.companion.obd2.Obd2BatteryAnalyzer.shouldAllowAutoConnect(
                autoConnectEnabled = true,
                savedAdapterAddress = "00:1D:A5:68:98:8A",
                carLockedAndParked = true
            )
        )
        // Driving or charging -> allow auto-connect
        assertFalse(
            com.teslakey.companion.obd2.Obd2BatteryAnalyzer.isVehicleLockedAndIdle(
                locked = true, charging = true, gear = "P", speedKmh = 0.0
            )
        )
        assertTrue(
            com.teslakey.companion.obd2.Obd2BatteryAnalyzer.shouldAllowAutoConnect(
                autoConnectEnabled = true,
                savedAdapterAddress = "00:1D:A5:68:98:8A",
                carLockedAndParked = false
            )
        )

        // CAN 0x401 decoding (mux=0 -> bricks #1, #2, #3 at 3.950V, 3.810V, 3.945V => 140mV critical imbalance!)
        val v1 = 39500 // 3.9500 V
        val v2 = 38100 // 3.8100 V (weakest brick #2)
        val v3 = 39450 // 3.9450 V
        val frame401 = byteArrayOf(
            0x00, 0x00,
            (v1 and 0xFF).toByte(), ((v1 ushr 8) and 0xFF).toByte(),
            (v2 and 0xFF).toByte(), ((v2 ushr 8) and 0xFF).toByte(),
            (v3 and 0xFF).toByte(), ((v3 ushr 8) and 0xFF).toByte()
        )
        val decoded = com.teslakey.companion.obd2.Obd2BatteryAnalyzer.applyCan401Frame(
            com.teslakey.companion.obd2.Obd2LiveTelemetry(aux12vVoltage = 11.4),
            frame401
        )
        assertEquals(3, decoded.brickVoltages.size)
        assertEquals(2, decoded.minVoltageBrick)
        assertEquals(1, decoded.maxVoltageBrick)
        assertEquals(140, decoded.cellImbalanceMv)

        val alerts = com.teslakey.companion.obd2.Obd2BatteryAnalyzer.evaluateAnomalies(decoded, nowMs = 1_000L)
        assertTrue(alerts.any { it.code == "CELL_IMBALANCE_CRITICAL" && it.detailKa.contains("#2") })
        assertTrue(alerts.any { it.code == "LOW_12V_BATTERY" })
    }

    @Test
    fun `proximity phone key handles 400ms walk-away lock, silent approach, close unlock, door chime, and auto drive`() {
        assertEquals(400L, com.teslakey.companion.ble.TeslaBleEngine.PROXIMITY_POLL_INTERVAL_MS)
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

        // Safety check: NEVER walk-away lock if a door is still open even when RSSI stays < -86 dBm for > 5s
        repeat(15) {
            t += 400L
            d = engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -88, isLocked = false,
                    anyDoorOpen = true, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            )
            assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        }

        // Brief drop < -86 dBm (e.g. 3.6s after returning to -80 dBm) must NOT lock before 5 full seconds
        t += 400L
        engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -80, isLocked = false,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        repeat(13) {
            t += 400L // 13 samples -> 12 * 400ms = 4.8s elapsed since first sample below -86 dBm
            d = engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -87, isLocked = false,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            )
            assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        }

        // Next 400ms tick crosses 5,000ms (5.2s) continuously below -86 dBm -> Walk-Away Auto-Lock!
        t += 400L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -87, isLocked = false,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.LOCK_WALK_AWAY, d.action)
        assertTrue(d.walkAwayArmed)

        // Driver returns to mid-range (-75 dBm): stays COMPLETELY SILENT & LOCKED (no premature unlock!)
        t += 20_000L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -75, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        assertFalse(d.playDoorOpenChime)
        assertEquals(com.teslakey.companion.ble.ProximityStatusCode.APPROACHING_SILENT, d.status)

        // Driver approaches to >= -70 dBm for 2 consecutive 400ms readings -> Instant RKE_ACTION_UNLOCK!
        t += 400L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -70, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        t += 400L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -68, isLocked = true,
                anyDoorOpen = false, userPresentInCar = false,
                isDriving = false, isRemoteStartActive = false, nowMs = t
            )
        )
        assertEquals(com.teslakey.companion.ble.ProximityAction.UNLOCK_APPROACH, d.action)
        assertFalse(d.playDoorOpenChime) // Silent until door is actually opened!

        // Driver opens the door -> plays door-open chime AND auto-enables Keyless Drive!
        t += 400L
        d = engine.evaluate(
            com.teslakey.companion.ble.ProximityInput(
                connected = true, rssiDbm = -58, isLocked = false,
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
            t += 400L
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
    fun isolatesBleAndMirrorServicesAndSuppressesTransientConnectionLoss() {
        // 1. BLE and Screen Mirror services MUST use distinct Notification IDs (1001 vs 2002)
        assertEquals(1001, com.teslakey.companion.ble.TeslaBleForegroundService.NOTIFICATION_ID)
        assertEquals(2002, com.teslakey.companion.mirror.ScreenMirrorForegroundService.NOTIFICATION_ID)
        assertTrue(
            com.teslakey.companion.ble.TeslaBleForegroundService.NOTIFICATION_ID !=
                com.teslakey.companion.mirror.ScreenMirrorForegroundService.NOTIFICATION_ID
        )

        // 2. Clean GATT reset pause must be 400ms and transient connection-loss errors must recover silently
        assertEquals(400L, com.teslakey.companion.ble.TeslaBleEngine.GATT_RESET_DELAY_MS)
        assertTrue(
            com.teslakey.companion.ble.TeslaBleEngine.isTransientConnectionLoss(
                io.github.teslablecontrol.core.FailureKind.CONNECTION_LOST,
                "connection to the vehicle was lost before it answered"
            )
        )
        assertTrue(
            com.teslakey.companion.ble.TeslaBleEngine.isTransientConnectionLoss(
                io.github.teslablecontrol.core.FailureKind.PROTOCOL,
                "connection to the vehicle was lost before it answered"
            )
        )
        assertFalse(
            com.teslakey.companion.ble.TeslaBleEngine.isTransientConnectionLoss(
                io.github.teslablecontrol.core.FailureKind.NOT_PAIRED,
                "vehicle rejected request: your public key has not been paired with the vehicle"
            )
        )

        // 3. Car Gateway Mode MUST default to false on the primary phone so BLE stays continuously active
        assertFalse(com.teslakey.companion.data.BridgeConfig().isCarGatewayMode)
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
        // Yet the foreground service MUST stay running to listen to Firebase commands & GPS
        assertTrue(
            com.teslakey.companion.ble.TeslaBleForegroundService.shouldRunBackgroundSync(
                bleEnabled = true,
                passivePhoneKeyEnabled = false,
                uploadTelemetryEnabled = false,
                isCarGatewayMode = true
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

    @Test
    fun galaxyS9BleDiscoveryAndLocalPerVinKeyEnrollment() {
        val vin = "5YJYGDEF1LF009721"
        val expectedBleName = io.github.teslablecontrol.protocol.transport.TeslaBle.localName(vin)
        assertEquals("S27bcab6997c6dcb7C", expectedBleName)

        // 1. Center beacon regex & multi-source name picker (scanRecord.deviceName vs raw AD vs device.name)
        assertTrue(io.github.teslablecontrol.protocol.transport.TeslaBle.isCenterBeaconName("S27bcab6997c6dcb7C"))
        assertFalse(io.github.teslablecontrol.protocol.transport.TeslaBle.isCenterBeaconName("Galaxy Watch"))
        assertTrue(io.github.teslablecontrol.protocol.transport.TeslaBle.matchesVehicleAdvName("S27bcab6997c6dcb7C", expectedBleName))
        assertTrue(io.github.teslablecontrol.protocol.transport.TeslaBle.matchesVehicleAdvName("S27bcab6997c6dcb7C", null))
        assertEquals(
            "S27bcab6997c6dcb7C",
            io.github.teslablecontrol.protocol.transport.TeslaBle.pickBestVehicleAdvName(
                expectedBleName,
                null,
                "Generic BLE",
                "S27bcab6997c6dcb7C"
            )
        )

        // 2. Raw BLE AD Complete Local Name (0x09) and Shortened Local Name (0x08) parsing
        val nameBytes = "S27bcab6997c6dcb7C".toByteArray(Charsets.UTF_8)
        val rawAdComplete = byteArrayOf(
            0x02, 0x01, 0x06, // Flags
            (nameBytes.size + 1).toByte(), 0x09 // Complete Local Name
        ) + nameBytes
        assertEquals(
            "S27bcab6997c6dcb7C",
            io.github.teslablecontrol.ble.VehicleScanner.extractLocalNameFromRawBytes(rawAdComplete)
        )

        val rawAdShortened = byteArrayOf(
            (nameBytes.size + 1).toByte(), 0x08 // Shortened Local Name
        ) + nameBytes
        assertEquals(
            "S27bcab6997c6dcb7C",
            io.github.teslablecontrol.ble.VehicleScanner.extractLocalNameFromRawBytes(rawAdShortened)
        )
        assertNull(io.github.teslablecontrol.ble.VehicleScanner.extractLocalNameFromRawBytes(byteArrayOf(0x02, 0x01, 0x06)))

        // 3. Strictly local per-VIN BLE key enrollment: QR-synced 2nd phone is NEVER treated as enrolled
        val qrSyncedSecondPhone = com.teslakey.companion.data.BridgeConfig(
            vin = vin,
            linkedUserKey = "sarkmmg",
            userKey = "sarkmmg",
            isKeyEnrolled = false,
            enrolledLocalVins = emptySet()
        )
        assertTrue(qrSyncedSecondPhone.isLinked)
        assertFalse(qrSyncedSecondPhone.isKeyEnrolledForVin(vin, hasLocalKeyPair = false))
        assertFalse(qrSyncedSecondPhone.isKeyEnrolledForVin(vin, hasLocalKeyPair = true))

        // Even if a legacy global flag was set, missing local ECDSA keypair or un-enrolled VIN stays false
        assertFalse(
            SecurePrefsRepository.isLocallyEnrolledForVin(
                vin = vin,
                enrolledLocalVins = setOf(vin),
                legacyGlobalEnrolled = true,
                hasLocalKeyPair = false
            )
        )
        assertFalse(
            SecurePrefsRepository.isLocallyEnrolledForVin(
                vin = "7SAYGDEE5PF123456",
                enrolledLocalVins = setOf(vin),
                legacyGlobalEnrolled = true,
                hasLocalKeyPair = true
            )
        )

        // Once THIS phone enrolls its own local ECDSA key for this VIN, enrollment is true for that VIN only
        val locallyEnrolledSecondPhone = qrSyncedSecondPhone.copy(
            isKeyEnrolled = true,
            enrolledLocalVins = setOf(vin)
        )
        assertTrue(locallyEnrolledSecondPhone.isKeyEnrolledForVin(vin, hasLocalKeyPair = true))
        assertFalse(locallyEnrolledSecondPhone.isKeyEnrolledForVin("7SAYGDEE5PF123456", hasLocalKeyPair = true))
    }

    @Test
    fun `Tesla NFC HCE APDU handshake supports teslaLogic AIDs and mutual P-256 ECDH challenge`() {
        val cardKey = io.github.teslablecontrol.protocol.crypto.SoftwareEcdhKey.generate()
        val vehicleKey = io.github.teslablecontrol.protocol.crypto.SoftwareEcdhKey.generate()
        var enabled = true

        val processor = com.teslakey.companion.nfc.TeslaNfcApduProcessor(
            isEnabledProvider = { enabled },
            keyProvider = { cardKey }
        )

        fun buildSelectApdu(aidHex: String): ByteArray {
            val aid = com.teslakey.companion.nfc.TeslaNfcApduProcessor.hexToBytes(aidHex)
            return byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid
        }

        // 1. SELECT supported Tesla AIDs (Phone Key HCE, teslaLogic, teslaLogic002)
        listOf(
            com.teslakey.companion.nfc.TeslaNfcApduProcessor.AID_TESLA_PHONE_KEY_HEX,
            com.teslakey.companion.nfc.TeslaNfcApduProcessor.AID_TESLA_LOGIC_HEX,
            com.teslakey.companion.nfc.TeslaNfcApduProcessor.AID_TESLA_LOGIC_002_HEX
        ).forEach { aidHex ->
            val selectResult = processor.processCommand(buildSelectApdu(aidHex))
            assertEquals(com.teslakey.companion.nfc.NfcTapEvent.AID_SELECTED, selectResult.event)
            assertTrue(selectResult.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_OK))
        }

        // Unknown AID -> 6A 82 and clears selected applet state
        val unknownAid = processor.processCommand(buildSelectApdu("A0000000031010"))
        assertEquals(com.teslakey.companion.nfc.NfcTapEvent.ERROR, unknownAid.event)
        assertTrue(unknownAid.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_FILE_NOT_FOUND))

        // CLA 0x80 commands without an active Tesla AID selection must fail (69 85)
        val unselectedRes = processor.processCommand(byteArrayOf(0x80.toByte(), 0x04, 0x00, 0x00))
        assertEquals(com.teslakey.companion.nfc.NfcTapEvent.ERROR, unselectedRes.event)
        assertTrue(unselectedRes.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_CONDITIONS_NOT_SATISFIED))

        // Re-select supported Tesla AID before reading public key & authenticating
        val reselect = processor.processCommand(buildSelectApdu(com.teslakey.companion.nfc.TeslaNfcApduProcessor.AID_TESLA_PHONE_KEY_HEX))
        assertEquals(com.teslakey.companion.nfc.NfcTapEvent.AID_SELECTED, reselect.event)

        // 2. GET_PUBLIC_KEY (80 04 00 00) -> 65-byte uncompressed P-256 public key + 90 00
        val getPubKeyRes = processor.processCommand(byteArrayOf(0x80.toByte(), 0x04, 0x00, 0x00))
        assertEquals(com.teslakey.companion.nfc.NfcTapEvent.PUBLIC_KEY_READ, getPubKeyRes.event)
        assertEquals(67, getPubKeyRes.response.size)
        assertEquals(0x04.toByte(), getPubKeyRes.response[0])
        assertTrue(getPubKeyRes.response.copyOfRange(0, 65).contentEquals(cardKey.publicKey))
        assertTrue(getPubKeyRes.response.copyOfRange(65, 67).contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_OK))

        // Slot 1 unpopulated -> 6A 88; Slot 4 invalid -> 6A 86
        val slot1Res = processor.processCommand(byteArrayOf(0x80.toByte(), 0x04, 0x01, 0x00))
        assertTrue(slot1Res.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_REFERENCED_DATA_NOT_FOUND))
        val slot4Res = processor.processCommand(byteArrayOf(0x80.toByte(), 0x04, 0x04, 0x00))
        assertTrue(slot4Res.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_INCORRECT_P1P2))

        // 3. AUTHENTICATE (80 11 00 00 51 [65B VehiclePubKey] [16B Challenge])
        val challenge = ByteArray(16) { idx -> (0xA0 + idx).toByte() }
        val authApdu = byteArrayOf(0x80.toByte(), 0x11, 0x00, 0x00, 0x51) + vehicleKey.publicKey + challenge
        val authRes = processor.processCommand(authApdu)
        assertEquals(com.teslakey.companion.nfc.NfcTapEvent.AUTHENTICATED, authRes.event)
        assertEquals(18, authRes.response.size)
        assertTrue(authRes.response.copyOfRange(16, 18).contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_OK))

        // Vehicle independently computes AES-128-ECB(SHA-1(ECDH(vehicleKey, cardPubKey))[0..15], challenge)
        val expectedByVehicle = com.teslakey.companion.nfc.TeslaNfcApduProcessor.computeChallengeResponse(
            cardKey = vehicleKey,
            vehiclePublicKey = cardKey.publicKey,
            challenge = challenge
        )
        assertTrue(authRes.response.copyOfRange(0, 16).contentEquals(expectedByVehicle))

        // 4. Form factor (00 01 90 00), versions (00 01 00 01 90 00), self-test (90 00)
        val formFactorRes = processor.processCommand(byteArrayOf(0x80.toByte(), 0x14, 0x00, 0x00))
        assertTrue(
            formFactorRes.response.contentEquals(
                com.teslakey.companion.nfc.TeslaNfcApduProcessor.FORM_FACTOR_KEY_CARD +
                    com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_OK
            )
        )
        val versionsRes = processor.processCommand(byteArrayOf(0x80.toByte(), 0x07, 0x00, 0x00))
        assertTrue(
            versionsRes.response.contentEquals(
                com.teslakey.companion.nfc.TeslaNfcApduProcessor.VERSION_BYTES +
                    com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_OK
            )
        )
        val selfTestRes = processor.processCommand(byteArrayOf(0x80.toByte(), 0x01, 0x00, 0x00))
        assertTrue(selfTestRes.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_OK))

        // 5. Disabled card rejects commands cleanly with 69 85
        enabled = false
        val disabledRes = processor.processCommand(
            buildSelectApdu(com.teslakey.companion.nfc.TeslaNfcApduProcessor.AID_TESLA_LOGIC_HEX)
        )
        assertEquals(com.teslakey.companion.nfc.NfcTapEvent.REJECTED_DISABLED, disabledRes.event)
        assertTrue(disabledRes.response.contentEquals(com.teslakey.companion.nfc.TeslaNfcApduProcessor.SW_CONDITIONS_NOT_SATISFIED))

        // 6. Fingerprint formatting (XXXX-XXXX)
        val fingerprint = com.teslakey.companion.nfc.TeslaNfcApduProcessor.formatKeyFingerprint(cardKey.publicKey)
        assertTrue(fingerprint.matches(Regex("[0-9A-F]{4}-[0-9A-F]{4}")))
    }

    @Test
    fun `Galaxy S9 BLE scanner detects Tesla via 00000211 UUID, NUL-padded names, raw SCAN_RSP ASCII, and ACTION_FOUND`() {
        val expected = "S27bcab6997c6dcb7C"
        val teslaUuid128 = java.util.UUID.fromString("00000211-b2d1-43f0-9b88-960cebf8b91e")

        // Method 1a: Universal 128-bit Tesla BLE Service UUID when both names are null
        val byUuid = io.github.teslablecontrol.ble.VehicleScanner.evaluateScanMatch(
            expectedBleName = expected,
            address = "AA:BB:CC:DD:EE:01",
            scanRecordName = null,
            deviceName = null,
            serviceUuids = listOf(teslaUuid128),
            serviceDataUuids = null,
            rawBytes = null
        )
        assertTrue(byUuid.isTesla)
        assertTrue(byUuid.matchedByUuid)

        // Method 1b: 128-bit little-endian 00000211 UUID embedded inside raw scan bytes
        val rawWith128Uuid = byteArrayOf(0x02, 0x01, 0x06, 0x11, 0x07) +
            io.github.teslablecontrol.protocol.transport.TeslaBle.SERVICE_UUID_128_LE
        val byRawUuid = io.github.teslablecontrol.ble.VehicleScanner.evaluateScanMatch(
            expectedBleName = expected,
            address = "AA:BB:CC:DD:EE:02",
            scanRecordName = null,
            deviceName = null,
            serviceUuids = emptyList(),
            serviceDataUuids = null,
            rawBytes = rawWith128Uuid
        )
        assertTrue(byRawUuid.isTesla)
        assertTrue(byRawUuid.matchedByUuid)

        // Method 2: NUL-padded scanRecord.deviceName / device.name
        val byNulPaddedName = io.github.teslablecontrol.ble.VehicleScanner.evaluateScanMatch(
            expectedBleName = expected,
            address = "AA:BB:CC:DD:EE:03",
            scanRecordName = "  $expected\u0000\u0000 ",
            deviceName = null,
            serviceUuids = emptyList(),
            serviceDataUuids = null,
            rawBytes = null
        )
        assertTrue(byNulPaddedName.isTesla)
        assertTrue(byNulPaddedName.matchedByName)
        assertEquals(expected, byNulPaddedName.bestName)

        // Method 3: Galaxy S9 62-byte ADV_IND (zero-padded to 31B) + SCAN_RSP containing AD 0x09 local name
        val advInd = ByteArray(31).apply {
            this[0] = 0x02; this[1] = 0x01; this[2] = 0x06
            // remaining bytes 3..30 are 0x00 padding
        }
        val nameAscii = expected.toByteArray(Charsets.US_ASCII)
        val scanRsp = byteArrayOf((nameAscii.size + 1).toByte(), 0x09) + nameAscii
        val combined62 = advInd + scanRsp
        assertEquals(expected, io.github.teslablecontrol.ble.VehicleScanner.extractLocalNameFromRawBytes(combined62))
        assertEquals(
            expected,
            io.github.teslablecontrol.protocol.transport.TeslaBle.extractTeslaNameFromRawAscii(combined62, expected)
        )
        val byRawScanRsp = io.github.teslablecontrol.ble.VehicleScanner.evaluateScanMatch(
            expectedBleName = expected,
            address = "AA:BB:CC:DD:EE:04",
            scanRecordName = null,
            deviceName = null,
            serviceUuids = emptyList(),
            serviceDataUuids = null,
            rawBytes = combined62
        )
        assertTrue(byRawScanRsp.isTesla)
        assertTrue(byRawScanRsp.matchedByRawBytes)
        assertEquals(expected, byRawScanRsp.bestName)

        // Method 4: ACTION_FOUND discovery name matching
        assertTrue(io.github.teslablecontrol.ble.VehicleScanner.matchesDiscoveryName("$expected\u0000", expected))
        assertTrue(io.github.teslablecontrol.ble.VehicleScanner.matchesDiscoveryName("S0123456789abcdefC", expected))
        assertFalse(io.github.teslablecontrol.ble.VehicleScanner.matchesDiscoveryName("Galaxy Watch", expected))

        // Unrelated nearby BLE device is NOT misclassified as Tesla (surfaces in manual fallback list instead)
        val unrelated = io.github.teslablecontrol.ble.VehicleScanner.evaluateScanMatch(
            expectedBleName = expected,
            address = "11:22:33:44:55:66",
            scanRecordName = "JBL Flip",
            deviceName = null,
            serviceUuids = emptyList(),
            serviceDataUuids = null,
            rawBytes = byteArrayOf(0x02, 0x01, 0x06)
        )
        assertFalse(unrelated.isTesla)
        assertEquals("JBL Flip", unrelated.bestName)
    }

    @Test
    fun `S3XY Mirror writes deviceId in mirrorState and guards mirrorCommand by local projection and targetDeviceId`() {
        val activeState = com.teslakey.companion.mirror.MirrorProtocol.encodeMirrorStateJson(
            active = true,
            width = 540,
            height = 1170,
            updatedAt = 1_700_000_000_000L,
            deviceId = "dev_s9_abc"
        )
        assertTrue(activeState.contains("\"active\":true"))
        assertTrue(activeState.contains("\"deviceId\":\"dev_s9_abc\""))

        val inactiveState = com.teslakey.companion.mirror.MirrorProtocol.encodeMirrorStateJson(
            active = false,
            updatedAt = 1_700_000_005_000L,
            deviceId = "dev_s9_abc"
        )
        assertTrue(inactiveState.contains("\"active\":false"))
        assertFalse(inactiveState.contains("deviceId"))

        val targetedTap = com.teslakey.companion.mirror.MirrorProtocol.parseMirrorCommandJson(
            """{"type":"tap","x":0.5,"y":0.5,"ts":1700000001000,"targetDeviceId":"dev_s9_abc"}"""
        )
        assertNotNull(targetedTap)
        assertEquals("dev_s9_abc", targetedTap!!.targetDeviceId)

        val broadcastBack = com.teslakey.companion.mirror.MirrorProtocol.parseMirrorCommandJson(
            """{"type":"back","ts":1700000001000}"""
        )
        assertNotNull(broadcastBack)
        assertEquals("", broadcastBack!!.targetDeviceId)

        // Mirroring OFF on this device -> ALWAYS ignored
        assertFalse(
            com.teslakey.companion.mirror.MirrorProtocol.shouldExecuteMirrorCommand(
                isMirrorProjectionRunning = false,
                targetDeviceId = "",
                localDeviceId = "dev_s9_abc"
            )
        )
        assertFalse(
            com.teslakey.companion.mirror.MirrorProtocol.shouldExecuteMirrorCommand(
                isMirrorProjectionRunning = false,
                targetDeviceId = "dev_s9_abc",
                localDeviceId = "dev_s9_abc"
            )
        )

        // Mirroring ON on this device -> allowed when targetDeviceId is empty or matches localDeviceId
        assertTrue(
            com.teslakey.companion.mirror.MirrorProtocol.shouldExecuteMirrorCommand(
                isMirrorProjectionRunning = true,
                targetDeviceId = "",
                localDeviceId = "dev_s9_abc"
            )
        )
        assertTrue(
            com.teslakey.companion.mirror.MirrorProtocol.shouldExecuteMirrorCommand(
                isMirrorProjectionRunning = true,
                targetDeviceId = "dev_s9_abc",
                localDeviceId = "dev_s9_abc"
            )
        )

        // Mirroring ON on this device -> rejected when targetDeviceId belongs to another phone
        assertFalse(
            com.teslakey.companion.mirror.MirrorProtocol.shouldExecuteMirrorCommand(
                isMirrorProjectionRunning = true,
                targetDeviceId = "dev_s24_other",
                localDeviceId = "dev_s9_abc"
            )
        )
    }

    @Test
    fun `far-to-close approach unlock arms below -82 dBm and triggers after 2 consecutive readings at or above -70 dBm`() {
        val engine = com.teslakey.companion.ble.ProximityPhoneKeyEngine()
        var t = 500_000L

        // Car already locked while user walks away (< -82 dBm)
        for (rssi in listOf(-83, -84)) {
            t += 400L
            val d = engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = rssi, isLocked = true,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            )
            assertEquals(com.teslakey.companion.ble.ProximityAction.NONE, d.action)
        }

        // Single close spike followed by mid-range reading must NOT unlock
        t += 400L
        assertEquals(
            com.teslakey.companion.ble.ProximityAction.NONE,
            engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -69, isLocked = true,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            ).action
        )
        t += 400L
        assertEquals(
            com.teslakey.companion.ble.ProximityAction.NONE,
            engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -75, isLocked = true,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            ).action
        )

        // Two consecutive readings >= -70 dBm -> immediate UNLOCK_APPROACH
        t += 400L
        assertEquals(
            com.teslakey.companion.ble.ProximityAction.NONE,
            engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -70, isLocked = true,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            ).action
        )
        t += 400L
        assertEquals(
            com.teslakey.companion.ble.ProximityAction.UNLOCK_APPROACH,
            engine.evaluate(
                com.teslakey.companion.ble.ProximityInput(
                    connected = true, rssiDbm = -69, isLocked = true,
                    anyDoorOpen = false, userPresentInCar = false,
                    isDriving = false, isRemoteStartActive = false, nowMs = t
                )
            ).action
        )
    }

    @Test
    fun `SoftwareEcdhKey warmUp and FileSessionStore RAM cache serve VCSEC session with zero disk blocking`() {
        val key = io.github.teslablecontrol.protocol.crypto.SoftwareEcdhKey.generate()
        val warmedPrivateKey = key.warmUp()
        assertNotNull(warmedPrivateKey)
        assertEquals(65, key.publicKey.size)

        val tempDir = java.nio.file.Files.createTempDirectory("s3xy-session-ram-test").toFile()
        try {
            val store = io.github.teslablecontrol.data.FileSessionStore(tempDir)
            val vin = "5YJ3E1EA1LF123456"
            val payload = byteArrayOf(0x01, 0x02, 0x03, 0x04)
            store.save(
                vin,
                listOf(
                    io.github.teslablecontrol.protocol.dispatch.SessionCacheEntry(
                        io.github.teslablecontrol.protocol.Domain.VCSEC,
                        payload,
                        1_700_000_000_000L
                    )
                )
            )
            // Immediate zero-latency RAM hit right after save()
            val cached = store.load(vin)
            assertEquals(1, cached.size)
            assertEquals(io.github.teslablecontrol.protocol.Domain.VCSEC, cached.first().domain)
            assertTrue(cached.first().sessionInfo.contentEquals(payload))

            // Wait briefly for async disk flush, then verify cold preload() from a fresh store instance
            Thread.sleep(150L)
            val freshStore = io.github.teslablecontrol.data.FileSessionStore(tempDir)
            val preloaded = freshStore.preload(vin)
            assertEquals(1, preloaded.size)
            assertTrue(preloaded.first().sessionInfo.contentEquals(payload))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `car bridge arbitrates activeBleLink and yields whenever another non-bridge phone holds live BLE`() {
        val now = 1_750_000_000_000L
        val bridgeId = "s9_bridge_device"
        val driverPhoneId = "s22_ultra_driver"

        val parsed = TeslaMediaServerClient.parseActiveBleLinkJson(
            """{"deviceId":"$driverPhoneId","deviceLabel":"Samsung SM-S908B","connected":true,"isCarGateway":false,"updatedAt":${now - 10_000L}}"""
        )
        assertNotNull(parsed)
        assertEquals(driverPhoneId, parsed!!.deviceId)
        assertEquals("Samsung SM-S908B", parsed.deviceLabel)
        assertTrue(parsed.connected)
        assertFalse(parsed.isCarGateway)
        assertTrue(TeslaMediaServerClient.isActiveBleLinkFresh(parsed, nowEpochMs = now))

        // Another non-bridge phone holds fresh live BLE -> Car Bridge MUST yield
        assertFalse(
            TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(
                activeLink = parsed,
                localDeviceId = bridgeId,
                nowEpochMs = now
            )
        )

        // When driver phone disconnects -> Car Bridge resumes online execution
        assertTrue(
            TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(
                activeLink = parsed.copy(connected = false),
                localDeviceId = bridgeId,
                nowEpochMs = now
            )
        )

        // When link heartbeat is stale (>45s) -> Car Bridge resumes online execution
        assertTrue(
            TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(
                activeLink = parsed.copy(updatedAt = now - 60_000L),
                localDeviceId = bridgeId,
                nowEpochMs = now
            )
        )

        // When active link is a Car Bridge or the same device -> allowed
        assertTrue(
            TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(
                activeLink = parsed.copy(isCarGateway = true),
                localDeviceId = bridgeId,
                nowEpochMs = now
            )
        )
        assertTrue(
            TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(
                activeLink = parsed.copy(deviceId = bridgeId),
                localDeviceId = bridgeId,
                nowEpochMs = now
            )
        )
        assertTrue(
            TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(
                activeLink = null,
                localDeviceId = bridgeId,
                nowEpochMs = now
            )
        )
    }

    @Test
    fun `parses RTDB vehicle telemetry JSON including partial updates and maps online commands round-trip`() {
        val vin = "7SAYGDEE5PF123456"
        val sample = com.teslakey.companion.telemetry.VehicleTelemetryPayload(
            vin = vin,
            battery = 74,
            rangeKm = 340,
            odometerKm = 18250,
            insideTemp = 21.5,
            outsideTemp = 12.0,
            targetTemp = 22.0,
            climateOn = true,
            locked = true,
            sentry = true,
            frunkOpen = false,
            trunkOpen = false,
            chargePortOpen = true,
            charging = com.teslakey.companion.telemetry.ChargingTelemetry(
                state = "Charging",
                powerKw = 11.0,
                limit = 80,
                amps = 16,
                voltage = 230
            ),
            tires = com.teslakey.companion.telemetry.TirePressuresBar(2.9, 2.9, 2.8, 2.8),
            updatedAt = 1_750_000_000_000L
        )
        val encoded = com.teslakey.companion.telemetry.TelemetryMapper.encodeCleanRtdbTelemetryPatchJson(sample, vin)
        val decoded = TeslaMediaServerClient.parseVehicleTelemetryJson(encoded, fallbackVin = vin)
        assertNotNull(decoded)
        assertEquals(74, decoded!!.battery)
        assertEquals(340, decoded.rangeKm)
        assertEquals(true, decoded.climateOn)
        assertEquals(true, decoded.locked)
        assertEquals(80, decoded.charging?.limit)
        assertEquals(2.9, decoded.tires?.fl!!, 0.01)

        // Partial telemetry without battery should still parse cleanly
        val partial = TeslaMediaServerClient.parseVehicleTelemetryJson(
            """{"locked":false,"insideTemp":23.0,"climateOn":true,"updatedAt":1750000001000}""",
            fallbackVin = vin
        )
        assertNotNull(partial)
        assertEquals(false, partial!!.locked)
        assertEquals(true, partial.climateOn)
        assertEquals(23.0, partial.insideTemp!!, 0.01)

        // Online Mode command round-trip: local BLE command -> RTDB string -> Car Bridge BLE command
        val tempRemote = TeslaMediaServerClient.bleCommandToRemoteCommand(
            "climate-set-temp",
            mapOf("TEMP" to "21.5", "PASSENGER_TEMP" to "21.5")
        )
        assertEquals("climate_set_temp:21.5", tempRemote)
        val tempResolved = TeslaMediaServerClient.resolveRemoteBleCommand(
            remoteCommand = tempRemote!!,
            isLocked = true,
            isClimateOn = false,
            isTrunkOpen = false,
            isChargePortOpen = false
        )
        assertEquals("climate-set-temp", tempResolved?.commandId)
        assertEquals("21.5", tempResolved?.args?.get("TEMP"))

        val limitRemote = TeslaMediaServerClient.bleCommandToRemoteCommand("charging-set-limit", mapOf("PERCENT" to "90"))
        val limitResolved = TeslaMediaServerClient.resolveRemoteBleCommand(limitRemote!!, true, false, false, false)
        assertEquals("charging-set-limit", limitResolved?.commandId)
        assertEquals("90", limitResolved?.args?.get("PERCENT"))

        val lockRemote = TeslaMediaServerClient.bleCommandToRemoteCommand("lock")
        assertEquals("lock", TeslaMediaServerClient.resolveRemoteBleCommand(lockRemote!!, false, false, false, false)?.commandId)

        val frunkRemote = TeslaMediaServerClient.bleCommandToRemoteCommand("frunk-open")
        assertEquals("frunk-open", TeslaMediaServerClient.resolveRemoteBleCommand(frunkRemote!!, true, false, false, false)?.commandId)
    }

    @Test
    fun `encodeObd2SummaryJson encodes real SoH, brick min-max, buffer, 12V, and anomaly count`() {
        val live = com.teslakey.companion.obd2.Obd2LiveTelemetry(
            realSohPct = 93.44,
            nominalFullPackKwh = 70.12,
            nominalRemainingKwh = 51.34,
            energyBufferKwh = 3.21,
            cellMinV = 3.9124,
            cellMaxV = 3.9446,
            cellImbalanceMv = 32,
            minVoltageBrick = 14,
            maxVoltageBrick = 78,
            cellMinTempC = 24.5,
            cellMaxTempC = 27.2,
            aux12vVoltage = 14.15,
            brickVoltages = mapOf(1 to 3.92, 14 to 3.912, 78 to 3.945),
            rawFramesRead = 42,
            lastUpdatedMs = 1_700_000_000_000L
        )
        val anomaly = com.teslakey.companion.obd2.Obd2AnomalyAlert(
            code = "BRICK_IMB",
            severity = com.teslakey.companion.obd2.Obd2AnomalySeverity.WARNING,
            titleKa = "ბანკების დისბალანსი",
            detailKa = "32 mV"
        )
        val json = TeslaMediaServerClient.encodeObd2SummaryJson(live, listOf(anomaly), nowMs = 1_700_000_000_123L)
        assertTrue(json.contains("\"realSohPct\":93.4"))
        assertTrue(json.contains("\"nominalFullPackKwh\":70.1"))
        assertTrue(json.contains("\"energyBufferKwh\":3.2"))
        assertTrue(json.contains("\"cellImbalanceMv\":32"))
        assertTrue(json.contains("\"minVoltageBrick\":14"))
        assertTrue(json.contains("\"maxVoltageBrick\":78"))
        assertTrue(json.contains("\"aux12vVoltage\":14.15"))
        assertTrue(json.contains("\"brickCount\":3"))
        assertTrue(json.contains("\"anomalyCount\":1"))
        assertTrue(json.contains("\"topAnomaly\":\"ბანკების დისბალანსი\""))
        assertTrue(json.contains("\"updatedAt\":1700000000123"))
    }
}




