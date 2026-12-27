package com.teslakey.companion

import com.teslakey.companion.ble.VinUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VinUtilsTest {

    @Test
    fun `vinToBleLocalName computes deterministic S plus 16 hex chars plus C`() {
        val name = VinUtils.vinToBleLocalName("5YJ3E1EA1NF000001")
        assertTrue(VinUtils.isTeslaBleName(name))
        assertEquals(18, name.length)
        assertTrue(name.startsWith("S"))
        assertTrue(name.endsWith("C"))
        // Lowercase normalization check
        assertEquals(name, VinUtils.vinToBleLocalName(" 5yj3e1ea1nf000001 "))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `vinToBleLocalName rejects invalid short VIN`() {
        VinUtils.vinToBleLocalName("5YJ3E1EA")
    }

    @Test
    fun `isTeslaBleName validates advertisement format`() {
        assertTrue(VinUtils.isTeslaBleName("S0123456789abcdefC"))
        assertFalse(VinUtils.isTeslaBleName("Model3"))
        assertFalse(VinUtils.isTeslaBleName(null))
    }

    @Test
    fun `parseVinInfo detects model year BLE support and NFC card reader location`() {
        val modelY2020 = VinUtils.parseVinInfo("5YJYGDEF1LF009721")!!
        assertEquals("Model Y", modelY2020.modelName)
        assertEquals(2020, modelY2020.modelYear)
        assertTrue(modelY2020.isBlePhoneKeySupported)
        assertFalse(modelY2020.usesWirelessChargerNfc)

        val modelY2025 = VinUtils.parseVinInfo("7SAYGDEF1SF000001")!!
        assertEquals("Model Y Juniper", modelY2025.modelName)
        assertEquals(2025, modelY2025.modelYear)
        assertTrue(modelY2025.isBlePhoneKeySupported)
        assertTrue(modelY2025.usesWirelessChargerNfc)

        val legacyModelS = VinUtils.parseVinInfo("5YJSA1E26LF000001")!!
        assertEquals("Model S", legacyModelS.modelName)
        assertEquals(2020, legacyModelS.modelYear)
        assertFalse(legacyModelS.isBlePhoneKeySupported)

        val refreshModelS = VinUtils.parseVinInfo("5YJSA1E26MF000001")!!
        assertEquals("Model S", refreshModelS.modelName)
        assertEquals(2021, refreshModelS.modelYear)
        assertTrue(refreshModelS.isBlePhoneKeySupported)
        assertTrue(refreshModelS.usesWirelessChargerNfc)
    }
}

