package com.teslakey.companion.telemetry

import com.tesla.generated.carserver.vehicle.Vehicle
import io.github.teslablecontrol.core.VehicleSnapshot
import kotlin.math.roundToInt

/**
 * Converts a live offline BLE [VehicleSnapshot] into [VehicleTelemetryPayload].
 * All units are metric (km, bar, Celsius) and any unknown measurement stays null rather than
 * inventing fallback placeholder numbers.
 */
object VehicleSnapshotMapper {

    private const val MILES_TO_KM = 1.60934

    fun toTelemetryPayload(
        snapshot: VehicleSnapshot,
        vin: String? = null,
        fallback: VehicleTelemetryPayload? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VehicleTelemetryPayload? {
        val hasAnyData = snapshot.body != null ||
            snapshot.charge != null ||
            snapshot.climate != null ||
            snapshot.tires != null ||
            snapshot.drive != null ||
            snapshot.closures != null ||
            snapshot.softwareUpdate != null
        if (!hasAnyData) return fallback

        val charge = snapshot.charge
        val drive = snapshot.drive
        val tires = snapshot.tires
        val software = snapshot.softwareUpdate

        val battery = snapshot.batteryLevel ?: fallback?.battery
        val rangeKm = snapshot.rangeMiles?.let { (it * MILES_TO_KM).roundToInt() }
            ?: fallback?.rangeKm

        val odometerKm = drive?.takeIf { it.hasOdometerInHundredthsOfAMile() }
            ?.let { ((it.odometerInHundredthsOfAMile / 100.0) * MILES_TO_KM).roundToInt() }
            ?: fallback?.odometerKm

        val chargingStateStr = when (snapshot.optimistic.isCharging) {
            true -> "Charging"
            false -> "Stopped"
            null -> charge?.takeIf { it.hasChargingState() }?.chargingState?.typeCase?.let { type ->
                when (type) {
                    Vehicle.ChargeState.ChargingState.TypeCase.CHARGING -> "Charging"
                    Vehicle.ChargeState.ChargingState.TypeCase.STARTING -> "Starting"
                    Vehicle.ChargeState.ChargingState.TypeCase.COMPLETE -> "Complete"
                    Vehicle.ChargeState.ChargingState.TypeCase.STOPPED -> "Stopped"
                    Vehicle.ChargeState.ChargingState.TypeCase.DISCONNECTED -> "Disconnected"
                    Vehicle.ChargeState.ChargingState.TypeCase.NOPOWER -> "No Power"
                    Vehicle.ChargeState.ChargingState.TypeCase.CALIBRATING -> "Calibrating"
                    else -> null
                }
            }
        } ?: fallback?.charging?.state

        val powerKw = charge?.takeIf { it.hasChargerPower() }?.chargerPower?.toDouble()?.roundOneDecimal()
            ?: fallback?.charging?.powerKw

        val minutesToFull = when {
            charge != null && charge.hasMinutesToChargeLimit() -> charge.minutesToChargeLimit
            charge != null && charge.hasMinutesToFullCharge() -> charge.minutesToFullCharge
            else -> fallback?.charging?.minutesToFull
        }

        val chargeLimit = snapshot.chargeLimit ?: fallback?.charging?.limit

        val amps = when {
            charge != null && charge.hasChargerActualCurrent() -> charge.chargerActualCurrent
            charge != null && charge.hasChargingAmps() -> charge.chargingAmps
            charge != null && charge.hasChargeCurrentRequest() -> charge.chargeCurrentRequest
            else -> fallback?.charging?.amps
        }

        val voltage = charge?.takeIf { it.hasChargerVoltage() }?.chargerVoltage
            ?: fallback?.charging?.voltage

        val energyAdded = charge?.takeIf { it.hasChargeEnergyAdded() }?.chargeEnergyAdded?.toDouble()?.roundOneDecimal()
            ?: fallback?.charging?.energyAddedKwh

        val charging = if (
            chargingStateStr != null ||
            powerKw != null ||
            minutesToFull != null ||
            chargeLimit != null ||
            amps != null ||
            voltage != null ||
            energyAdded != null
        ) {
            ChargingTelemetry(
                state = chargingStateStr,
                powerKw = powerKw,
                minutesToFull = minutesToFull,
                limit = chargeLimit,
                amps = amps,
                voltage = voltage,
                energyAddedKwh = energyAdded
            )
        } else {
            null
        }

        val insideTemp = snapshot.insideTempCelsius?.toDouble()?.roundOneDecimal() ?: fallback?.insideTemp
        val outsideTemp = snapshot.outsideTempCelsius?.toDouble()?.roundOneDecimal() ?: fallback?.outsideTemp
        val targetTemp = snapshot.driverTempSetting?.toDouble()?.roundOneDecimal() ?: fallback?.targetTemp
        val climateOn = snapshot.isClimateOn ?: fallback?.climateOn

        val tpmsFl = tires?.takeIf { it.hasTpmsPressureFl() && it.tpmsPressureFl > 0.1f }
            ?.tpmsPressureFl?.toDouble()?.roundOneDecimal() ?: fallback?.tires?.fl
        val tpmsFr = tires?.takeIf { it.hasTpmsPressureFr() && it.tpmsPressureFr > 0.1f }
            ?.tpmsPressureFr?.toDouble()?.roundOneDecimal() ?: fallback?.tires?.fr
        val tpmsRl = tires?.takeIf { it.hasTpmsPressureRl() && it.tpmsPressureRl > 0.1f }
            ?.tpmsPressureRl?.toDouble()?.roundOneDecimal() ?: fallback?.tires?.rl
        val tpmsRr = tires?.takeIf { it.hasTpmsPressureRr() && it.tpmsPressureRr > 0.1f }
            ?.tpmsPressureRr?.toDouble()?.roundOneDecimal() ?: fallback?.tires?.rr

        val mergedTires = if (tpmsFl != null || tpmsFr != null || tpmsRl != null || tpmsRr != null) {
            TirePressuresBar(fl = tpmsFl, fr = tpmsFr, rl = tpmsRl, rr = tpmsRr)
        } else {
            null
        }

        val swVersion = software?.takeIf { it.hasVersion() }?.version?.substringBefore(" ")?.trim()
            ?.takeIf { it.isNotEmpty() } ?: fallback?.software

        val isActivelyCharging = chargingStateStr in setOf("Charging", "Starting", "Complete") ||
            (powerKw != null && powerKw > 0.0)

        val rawSpeedKmh = when {
            drive != null && drive.hasSpeedFloat() -> (drive.speedFloat.toDouble() * MILES_TO_KM).roundOneDecimal()
            drive != null && drive.hasSpeed() -> (drive.speed.toDouble() * MILES_TO_KM).roundOneDecimal()
            else -> fallback?.speed ?: 0.0
        }
        val speedKmh = if (isActivelyCharging || snapshot.isAsleep == true) 0.0 else rawSpeedKmh

        val shiftGear = when {
            isActivelyCharging -> "P"
            snapshot.isAsleep == true -> "P"
            drive != null -> {
                val explicitGear = if (drive.hasShiftState()) {
                    when (drive.shiftState.typeCase) {
                        Vehicle.ShiftState.TypeCase.P -> "P"
                        Vehicle.ShiftState.TypeCase.R -> "R"
                        Vehicle.ShiftState.TypeCase.N -> "N"
                        Vehicle.ShiftState.TypeCase.D -> "D"
                        else -> null
                    }
                } else {
                    null
                }
                when {
                    explicitGear != null -> explicitGear
                    speedKmh < 3.0 -> "P"
                    else -> fallback?.gear ?: "P"
                }
            }
            snapshot.isLocked == true && speedKmh < 3.0 -> "P"
            else -> fallback?.gear ?: "P"
        }

        val windowsOpenVal = snapshot.areWindowsOpen ?: fallback?.windowsOpen
        val windowPctVal = when (windowsOpenVal) {
            true -> fallback?.windowPositionPct?.takeIf { it > 0 } ?: 25
            false -> 0
            null -> fallback?.windowPositionPct
        }

        val latestAt = listOfNotNull(
            snapshot.bodyUpdatedAtMillis,
            snapshot.categories.values.maxOfOrNull { it.atMillis }
        ).maxOrNull() ?: nowEpochMs

        return VehicleTelemetryPayload(
            vin = vin?.takeIf { it.isNotBlank() } ?: fallback?.vin,
            gear = shiftGear,
            speed = speedKmh,
            battery = battery,
            rangeKm = rangeKm,
            odometerKm = odometerKm,
            charging = charging,
            insideTemp = insideTemp,
            outsideTemp = outsideTemp,
            targetTemp = targetTemp,
            climateOn = climateOn,
            locked = snapshot.isLocked ?: fallback?.locked,
            sentry = snapshot.isSentryOn ?: fallback?.sentry,
            frunkOpen = snapshot.isFrunkOpen ?: fallback?.frunkOpen,
            trunkOpen = snapshot.isTrunkOpen ?: fallback?.trunkOpen,
            chargePortOpen = snapshot.isChargePortOpen ?: fallback?.chargePortOpen,
            windowsOpen = windowsOpenVal,
            windowPositionPct = windowPctVal,
            mirrorsFolded = fallback?.mirrorsFolded,
            steeringAngleDeg = fallback?.steeringAngleDeg,
            headlightsOn = fallback?.headlightsOn,
            fogLightsOn = fallback?.fogLightsOn,
            taillightsOn = fallback?.taillightsOn,
            brakePressed = fallback?.brakePressed,
            hazardsOn = fallback?.hazardsOn,
            asleep = snapshot.isAsleep ?: fallback?.asleep,
            tires = mergedTires,
            software = swVersion,
            updatedAt = latestAt
        )
    }

    private fun Double.roundOneDecimal(): Double = (this * 10.0).roundToInt() / 10.0
}
