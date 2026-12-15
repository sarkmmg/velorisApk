package com.teslakey.companion

import com.teslakey.companion.telemetry.TelemetryMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryMapperTest {

    @Test
    fun `mapToVehiclePayload converts units and matches metric JSON shape with explicit nulls`() {
        val sampleJson = """
            {
              "response": {
                "vin": "5YJYGDEF1LF009721",
                "state": "online",
                "charge_state": {
                  "battery_level": 78,
                  "battery_range": 236.12,
                  "charging_state": "Charging",
                  "charger_power": 11,
                  "minutes_to_full_charge": 42,
                  "charge_limit_soc": 90
                },
                "vehicle_state": {
                  "odometer": 7736.09,
                  "locked": true,
                  "sentry_mode": false,
                  "tpms_pressure_fl": 2.91,
                  "tpms_pressure_fr": 2.89,
                  "tpms_pressure_rl": 2.84,
                  "tpms_pressure_rr": 2.92,
                  "car_version": "2025.2.6 abc123"
                },
                "climate_state": {
                  "inside_temp": 21.2,
                  "outside_temp": 4.8,
                  "driver_temp_setting": 22.0,
                  "is_climate_on": true
                }
              }
            }
        """.trimIndent()

        val payload = TelemetryMapper.mapToVehiclePayload(sampleJson, nowEpochMs = 1733400000000L)

        assertEquals("5YJYGDEF1LF009721", payload.vin)
        assertEquals(78, payload.battery)
        assertEquals(380, payload.rangeKm)
        assertEquals(12450, payload.odometerKm)
        assertNotNull(payload.charging)
        assertEquals("Charging", payload.charging!!.state)
        assertEquals(11.0, payload.charging!!.powerKw!!, 0.01)
        assertEquals(42, payload.charging!!.minutesToFull)
        assertEquals(90, payload.charging!!.limit)
        assertEquals(21.2, payload.insideTemp!!, 0.05)
        assertEquals(4.8, payload.outsideTemp!!, 0.05)
        assertEquals(22.0, payload.targetTemp!!, 0.05)
        assertEquals(true, payload.climateOn)
        assertEquals(true, payload.locked)
        assertEquals(false, payload.sentry)
        assertNotNull(payload.tires)
        assertEquals(2.9, payload.tires!!.fl!!, 0.05)
        assertEquals(2.9, payload.tires!!.fr!!, 0.05)
        assertEquals(2.8, payload.tires!!.rl!!, 0.05)
        assertEquals(2.9, payload.tires!!.rr!!, 0.05)
        assertEquals("2025.2.6", payload.software)
        assertEquals(1733400000000L, payload.updatedAt)

        val encoded = TelemetryMapper.encodePayloadJson(payload)
        assertTrue(encoded.contains("\"battery\":78"))
        assertTrue(encoded.contains("\"frunkOpen\":null"))
    }

    @Test
    fun `mapToVehiclePayload keeps missing fields explicitly null`() {
        val partial = TelemetryMapper.mapToVehiclePayload("""{"battery":65}""", nowEpochMs = 1733400000000L)
        assertEquals(65, partial.battery)
        assertNull(partial.outsideTemp)
        assertNull(partial.odometerKm)
        val encoded = TelemetryMapper.encodePayloadJson(partial)
        assertTrue(encoded.contains("\"outsideTemp\":null"))
        assertTrue(encoded.contains("\"odometerKm\":null"))
    }

    @Test
    fun `isVehicleAsleep detects asleep and offline states without waking car`() {
        assertTrue(TelemetryMapper.isVehicleAsleep("""{"response":{"state":"asleep"}}"""))
        assertTrue(TelemetryMapper.isVehicleAsleep("""{"state":"offline"}"""))
        assertFalse(TelemetryMapper.isVehicleAsleep("""{"response":{"state":"online"}}"""))
    }

    @Test
    fun `rejects placeholder simulator telemetry and fake VINs while encoding clean RTDB PATCH JSON`() {
        val fakePayload = com.teslakey.companion.telemetry.VehicleTelemetryPayload(
            vin = "5YJ3E1EA1NF000001",
            battery = 41,
            rangeKm = 149,
            odometerKm = 28410,
            updatedAt = 1733400000000L
        )
        assertTrue(TelemetryMapper.isPlaceholderTelemetry(fakePayload))
        assertTrue(TelemetryMapper.isPlaceholderTelemetry(com.teslakey.companion.telemetry.VehicleTelemetryPayload()))

        assertFalse(com.teslakey.companion.data.SecurePrefsRepository.isAllowedLiveVin("DEFAULT_VEHICLE"))
        assertFalse(com.teslakey.companion.data.SecurePrefsRepository.isAllowedLiveVin("5YJ3E1EA1NF000001"))
        assertFalse(com.teslakey.companion.data.SecurePrefsRepository.isAllowedLiveVin("5YJYGDEF1LF008001"))
        assertTrue(com.teslakey.companion.data.SecurePrefsRepository.isAllowedLiveVin("5YJYGDEF1LF009721"))

        val realPayload = com.teslakey.companion.telemetry.VehicleTelemetryPayload(
            vin = "5YJYGDEF1LF009721",
            battery = 67,
            rangeKm = 246,
            insideTemp = 22.5,
            climateOn = true,
            locked = false,
            updatedAt = 1733400000000L
        )
        assertFalse(TelemetryMapper.isPlaceholderTelemetry(realPayload))
        val patch = TelemetryMapper.encodeCleanRtdbTelemetryPatchJson(realPayload, "5YJYGDEF1LF009721")
        assertTrue(patch.contains("\"battery\":67"))
        assertTrue(patch.contains("\"rangeKm\":246"))
        assertTrue(patch.contains("\"vin\":\"5YJYGDEF1LF009721\""))
        assertFalse(patch.contains("\"software\""))
        assertFalse(patch.contains("\"asleep\""))
        assertFalse(patch.contains("\"odometerKm\":null"))
    }

    @Test
    fun `prefers usable_battery_level over raw battery_level and floors fractional percentages`() {
        val coldWeatherJson = """
            {
              "response": {
                "vin": "5YJYGDEF1LF009721",
                "state": "online",
                "charge_state": {
                  "battery_level": 24,
                  "usable_battery_level": 23
                }
              }
            }
        """.trimIndent()
        val payload = TelemetryMapper.mapToVehiclePayload(coldWeatherJson, nowEpochMs = 1733400000000L)
        assertEquals(23, payload.battery)

        val fractionalJson = """
            {
              "response": {
                "vin": "5YJYGDEF1LF009721",
                "state": "online",
                "charge_state": {
                  "battery_level": 23.8
                }
              }
            }
        """.trimIndent()
        val fractionalPayload = TelemetryMapper.mapToVehiclePayload(fractionalJson, nowEpochMs = 1733400000000L)
        assertEquals(23, fractionalPayload.battery)
    }
}

