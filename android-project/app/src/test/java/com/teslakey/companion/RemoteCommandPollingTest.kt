package com.teslakey.companion

import com.teslakey.companion.server.TeslaMediaServerClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemoteCommandPollingTest {

    @Test
    fun `parses only fresh pending commands within 30 seconds sorted by createdAt`() {
        val now = 1_733_900_000_000L
        val raw = """
            {
              "cmd_old": { "command": "lock", "status": "pending", "createdAt": ${now - 31_000L} },
              "cmd_done": { "command": "unlock", "status": "executed", "createdAt": ${now - 5_000L} },
              "cmd_sent": { "command": "open_frunk", "status": "sent", "createdAt": ${now - 3_000L} },
              "cmd_second": { "command": "toggle_trunk", "status": "pending", "createdAt": ${now - 2_000L} },
              "cmd_first": { "command": "toggle_lock", "status": "pending", "createdAt": ${now - 10_000L} }
            }
        """.trimIndent()

        val parsed = TeslaMediaServerClient.parsePendingCommandsJson(raw, nowEpochMs = now)
        assertEquals(2, parsed.size)
        assertEquals("cmd_first", parsed[0].id)
        assertEquals("toggle_lock", parsed[0].command)
        assertEquals("cmd_second", parsed[1].id)
        assertEquals("toggle_trunk", parsed[1].command)
    }

    @Test
    fun `maps all 7 remote browser commands to exact BLE command IDs`() {
        assertEquals(
            "unlock",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_lock", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "lock",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_lock", isLocked = false, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "lock",
            TeslaMediaServerClient.resolveRemoteBleCommandId("lock", isLocked = false, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "unlock",
            TeslaMediaServerClient.resolveRemoteBleCommandId("unlock", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "climate-on",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_climate", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "climate-off",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_climate", isLocked = true, isClimateOn = true, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "frunk-open",
            TeslaMediaServerClient.resolveRemoteBleCommandId("open_frunk", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "trunk-open",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_trunk", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "trunk-close",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_trunk", isLocked = true, isClimateOn = false, isTrunkOpen = true, isChargePortOpen = false)
        )
        assertEquals(
            "charge-port-open",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_charge_port", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
        assertEquals(
            "charge-port-close",
            TeslaMediaServerClient.resolveRemoteBleCommandId("toggle_charge_port", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = true)
        )
        assertNull(
            TeslaMediaServerClient.resolveRemoteBleCommandId("unknown_action", isLocked = true, isClimateOn = false, isTrunkOpen = false, isChargePortOpen = false)
        )
    }
}
