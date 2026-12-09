package com.teslakey.companion

import com.google.protobuf.ByteString
import com.tesla.generated.carserver.vehicle.Vehicle
import com.tesla.generated.vcsec.Vcsec
import com.teslakey.companion.telemetry.VehicleSnapshotMapper
import io.github.teslablecontrol.core.VehicleSnapshot
import io.github.teslablecontrol.protocol.crypto.KeyCodec
import io.github.teslablecontrol.protocol.crypto.SessionCrypto
import io.github.teslablecontrol.protocol.crypto.SoftwareEcdhKey
import io.github.teslablecontrol.protocol.transport.BleFraming
import io.github.teslablecontrol.protocol.transport.FrameReassembler
import io.github.teslablecontrol.protocol.transport.TeslaBle
import io.github.teslablecontrol.protocol.vehicle.StateCategory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class TeslaBleProtocolTest {

    @Test
    fun `TeslaBle localName matches Model Y VIN advertised name`() {
        assertEquals("S27bcab6997c6dcb7C", TeslaBle.localName("5YJYGDEF1LF009721"))
        assertTrue(TeslaBle.isVehicleLocalName("S27bcab6997c6dcb7C"))
        assertFalse(TeslaBle.isVehicleLocalName("Model Y"))
    }

    @Test
    fun `BleFraming chunks and reassembles across small MTU boundaries`() {
        val payload = ByteArray(120) { (it * 3 + 7).toByte() }
        val encoded = BleFraming.encode(payload)
        val chunks = BleFraming.chunk(encoded, mtu = 23)
        assertTrue(chunks.size > 5)

        val reassembler = FrameReassembler()
        val collected = mutableListOf<ByteArray>()
        for (chunk in chunks) {
            collected += reassembler.push(chunk)
        }
        assertEquals(1, collected.size)
        assertArrayEquals(payload, collected.first())
    }

    @Test
    fun `SoftwareEcdhKey PEM export import and SessionCrypto AES-GCM roundtrip`() {
        val phoneKey = SoftwareEcdhKey.generate()
        val pem = KeyCodec.privateKeyToPem(phoneKey)
        val parsed = KeyCodec.parsePrivateKeyPem(pem)
        assertArrayEquals(phoneKey.publicKey, parsed.publicKey)

        val vehicleKey = SoftwareEcdhKey.generate()
        val random = SecureRandom()
        val phoneCrypto = SessionCrypto.create(parsed, vehicleKey.publicKey, random)
        val vehicleCrypto = SessionCrypto.create(vehicleKey, phoneKey.publicKey, random)

        val aad = byteArrayOf(1, 2, 3, 4)
        val secret = "unlock-vcsec-payload".toByteArray()
        val sealed = phoneCrypto.encrypt(secret, aad)
        val opened = vehicleCrypto.decrypt(sealed.nonce, sealed.ciphertext, aad, sealed.tag)
        assertArrayEquals(secret, opened)
    }

    @Test
    fun `VehicleSnapshotMapper converts BLE protobuf snapshot into UI telemetry`() {
        val charge = Vehicle.ChargeState.newBuilder()
            .setBatteryLevel(74)
            .setBatteryRange(220f)
            .setChargingState(
                Vehicle.ChargeState.ChargingState.newBuilder()
                    .setCharging(com.tesla.generated.carserver.common.Common.Void.getDefaultInstance())
            )
            .setChargerPower(11)
            .setMinutesToChargeLimit(35)
            .setChargeLimitSoc(80)
            .build()

        val climate = Vehicle.ClimateState.newBuilder()
            .setInsideTempCelsius(21.4f)
            .setOutsideTempCelsius(12.2f)
            .setIsClimateOn(true)
            .setDriverTempSetting(22.0f)
            .build()

        val tires = Vehicle.TirePressureState.newBuilder()
            .setTpmsPressureFl(2.91f)
            .setTpmsPressureFr(2.89f)
            .setTpmsPressureRl(2.86f)
            .setTpmsPressureRr(2.90f)
            .build()

        val drive = Vehicle.DriveState.newBuilder()
            .setOdometerInHundredthsOfAMile(1000000)
            .build()

        val software = Vehicle.SoftwareUpdateState.newBuilder()
            .setVersion("2025.8.4 deadbeef")
            .build()

        val snapshot = VehicleSnapshot(
            body = Vcsec.VehicleStatus.newBuilder()
                .setVehicleLockState(Vcsec.VehicleLockState_E.VEHICLELOCKSTATE_LOCKED)
                .setVehicleSleepStatus(Vcsec.VehicleSleepStatus_E.VEHICLE_SLEEP_STATUS_AWAKE)
                .build(),
            bodyUpdatedAtMillis = 1733400000000L,
            categories = mapOf(
                StateCategory.CHARGE to VehicleSnapshot.Fetched(
                    Vehicle.VehicleData.newBuilder().setChargeState(charge).build(),
                    1733400000000L
                ),
                StateCategory.CLIMATE to VehicleSnapshot.Fetched(
                    Vehicle.VehicleData.newBuilder().setClimateState(climate).build(),
                    1733400000000L
                ),
                StateCategory.TIRE_PRESSURE to VehicleSnapshot.Fetched(
                    Vehicle.VehicleData.newBuilder().setTirePressureState(tires).build(),
                    1733400000000L
                ),
                StateCategory.DRIVE to VehicleSnapshot.Fetched(
                    Vehicle.VehicleData.newBuilder().setDriveState(drive).build(),
                    1733400000000L
                ),
                StateCategory.SOFTWARE_UPDATE to VehicleSnapshot.Fetched(
                    Vehicle.VehicleData.newBuilder().setSoftwareUpdateState(software).build(),
                    1733400000000L
                ),
            )
        )

        val mapped = VehicleSnapshotMapper.toTelemetryPayload(snapshot, vin = "5YJYGDEF1LF009721")
        assertNotNull(mapped)
        assertEquals("5YJYGDEF1LF009721", mapped!!.vin)
        assertEquals(74, mapped.battery)
        assertEquals(354, mapped.rangeKm)
        assertEquals(16093, mapped.odometerKm)
        assertNotNull(mapped.charging)
        assertEquals("Charging", mapped.charging!!.state)
        assertEquals(11.0, mapped.charging!!.powerKw!!, 0.01)
        assertEquals(35, mapped.charging!!.minutesToFull)
        assertEquals(80, mapped.charging!!.limit)
        assertEquals(21.4, mapped.insideTemp!!, 0.05)
        assertEquals(12.2, mapped.outsideTemp!!, 0.05)
        assertEquals(22.0, mapped.targetTemp!!, 0.05)
        assertEquals(true, mapped.climateOn)
        assertEquals(true, mapped.locked)
        assertEquals(2.9, mapped.tires!!.fl!!, 0.05)
        assertEquals("2025.8.4", mapped.software)
        assertEquals(ByteString.EMPTY.size(), 0)
    }
}
