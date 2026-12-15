package com.teslakey.companion

import com.teslakey.companion.server.ResolvedRemoteBleCommand
import com.teslakey.companion.server.TeslaMediaServerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteCommandPollingTest {

    @Test
    fun `parses fresh pending commands within 60 seconds and flags expired or legacy entries for deletion`() {
        val now = 1_733_900_000_000L
        val raw = """
            {
              "cmd_old": { "command": "lock", "status": "pending", "createdAt": ${now - 61_000L} },
              "cmd_done": { "command": "unlock", "status": "executed", "createdAt": ${now - 5_000L} },
              "cmd_sent": { "command": "open_frunk", "status": "sent", "createdAt": ${now - 3_000L} },
              "cmd_old_error": { "command": "toggle_lock", "status": "error", "createdAt": ${now - 65_000L} },
              "cmd_recent_error": { "command": "toggle_lock", "status": "error", "createdAt": ${now - 10_000L} },
              "cmd_second": { "command": "toggle_trunk", "status": "pending", "createdAt": ${now - 2_000L} },
              "cmd_first": { "command": "toggle_lock", "status": "pending", "createdAt": ${now - 45_000L} }
            }
        """.trimIndent()

        val parsed = TeslaMediaServerClient.parseVehicleCommandsJson(raw, nowEpochMs = now)
        assertEquals(2, parsed.pendingFresh.size)
        assertEquals("cmd_first", parsed.pendingFresh[0].id)
        assertEquals("toggle_lock", parsed.pendingFresh[0].command)
        assertEquals("cmd_second", parsed.pendingFresh[1].id)
        assertEquals("toggle_trunk", parsed.pendingFresh[1].command)

        assertTrue(parsed.staleOrExpiredIds.contains("cmd_old"))
        assertTrue(parsed.staleOrExpiredIds.contains("cmd_done"))
        assertTrue(parsed.staleOrExpiredIds.contains("cmd_sent"))
        assertTrue(parsed.staleOrExpiredIds.contains("cmd_old_error"))
        assertEquals(4, parsed.staleOrExpiredIds.size)
    }

    @Test
    fun `maps all remote browser commands including toggle_sentry to exact BLE commands and args`() {
        assertEquals(
            ResolvedRemoteBleCommand("unlock"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_lock", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("lock"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_lock", isLocked = false, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("climate-on"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_climate", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("climate-off"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_climate", isLocked = true, isClimateOn = true, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("frunk-open"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "open_frunk", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("trunk-open"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_trunk", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("trunk-close"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_trunk", isLocked = true, isClimateOn = false, isTrunkOpen = true, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("charge-port-open"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_charge_port", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("charge-port-close"),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_charge_port", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = true, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("sentry-mode", mapOf("STATE" to "on")),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_sentry", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
        assertEquals(
            ResolvedRemoteBleCommand("sentry-mode", mapOf("STATE" to "off")),
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "toggle_sentry", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = true
            )
        )
        assertNull(
            TeslaMediaServerClient.resolveRemoteBleCommand(
                "unknown_action", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false, isSentryOn = false
            )
        )
    }
}
