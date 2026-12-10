package com.teslakey.companion.telemetry

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToInt

/**
 * Maps vehicle JSON telemetry (normalized or nested Teslemetry-style) into [VehicleTelemetryPayload]
 * and encodes JSON with explicit nulls for any unknown fields.
 */
object TelemetryMapper {

    private const val MILES_TO_KM = 1.60934
    private const val PSI_TO_BAR = 0.0689476

    @OptIn(ExperimentalSerializationApi::class)
    private val jsonSerializer = Json {
        ignoreUnknownKeys = true
        explicitNulls = true
        encodeDefaults = true
    }

    fun isVehicleAsleep(rawJson: String): Boolean {
        val root = runCatching { jsonSerializer.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return false
        val container = root["response"]?.jsonObject
            ?: root["data"]?.jsonObject
            ?: root
        val state = container["state"]?.jsonPrimitive?.content?.lowercase()
        val asleepFlag = container["asleep"]?.jsonPrimitive?.booleanOrNull == true
        return asleepFlag || state == "asleep" || state == "offline" || state == "sleeping"
    }

    fun mapToVehiclePayload(
        rawJson: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VehicleTelemetryPayload {
        val root = jsonSerializer.parseToJsonElement(rawJson).jsonObject
        val container = root["response"]?.jsonObject
            ?: root["data"]?.jsonObject
            ?: root["telemetry"]?.jsonObject
            ?: root

        if (container["charge_state"] == null && (container["battery"] != null || container["charging"] != null)) {
            val chargingObj = container["charging"]?.jsonObject
            val tiresObj = container["tires"]?.jsonObject
            val chargingState = chargingObj?.get("state")?.jsonPrimitive?.content
            val chargingKw = chargingObj?.get("powerKw")?.jsonPrimitive?.doubleOrNull
            val isActivelyCharging = chargingState in setOf("Charging", "Starting", "Complete") ||
                (chargingKw != null && chargingKw > 0.0)
            val normalizedSpeed = if (isActivelyCharging) 0.0 else (container["speed"]?.jsonPrimitive?.doubleOrNull?.roundOneDecimal() ?: 0.0)
            val normalizedGear = if (isActivelyCharging) {
                "P"
            } else {
                container["gear"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() } ?: "P"
            }
            return VehicleTelemetryPayload(
                vin = container["vin"]?.jsonPrimitive?.content,
                gear = normalizedGear,
                speed = normalizedSpeed,
                battery = container["battery"]?.jsonPrimitive?.intOrNull,
                rangeKm = container["rangeKm"]?.jsonPrimitive?.intOrNull,
                odometerKm = container["odometerKm"]?.jsonPrimitive?.intOrNull,
                charging = chargingObj?.let {
                    ChargingTelemetry(
                        state = chargingState,
                        powerKw = chargingKw,
                        minutesToFull = it["minutesToFull"]?.jsonPrimitive?.intOrNull,
                        limit = it["limit"]?.jsonPrimitive?.intOrNull,
                        amps = it["amps"]?.jsonPrimitive?.intOrNull,
                        voltage = it["voltage"]?.jsonPrimitive?.intOrNull,
                        energyAddedKwh = it["energyAddedKwh"]?.jsonPrimitive?.doubleOrNull
                    )
                },
                insideTemp = container["insideTemp"]?.jsonPrimitive?.doubleOrNull?.roundOneDecimal(),
                outsideTemp = container["outsideTemp"]?.jsonPrimitive?.doubleOrNull?.roundOneDecimal(),
                targetTemp = container["targetTemp"]?.jsonPrimitive?.doubleOrNull?.roundOneDecimal(),
                climateOn = container["climateOn"]?.jsonPrimitive?.booleanOrNull,
                locked = container["locked"]?.jsonPrimitive?.booleanOrNull,
                sentry = container["sentry"]?.jsonPrimitive?.booleanOrNull,
                frunkOpen = container["frunkOpen"]?.jsonPrimitive?.booleanOrNull,
                trunkOpen = container["trunkOpen"]?.jsonPrimitive?.booleanOrNull,
                chargePortOpen = container["chargePortOpen"]?.jsonPrimitive?.booleanOrNull,
                windowsOpen = container["windowsOpen"]?.jsonPrimitive?.booleanOrNull,
                asleep = container["asleep"]?.jsonPrimitive?.booleanOrNull,
                tires = tiresObj?.let {
                    TirePressuresBar(
                        fl = it["fl"]?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar),
                        fr = it["fr"]?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar),
                        rl = it["rl"]?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar),
                        rr = it["rr"]?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar)
                    )
                },
                software = container["software"]?.jsonPrimitive?.content,
                updatedAt = container["updatedAt"]?.jsonPrimitive?.longOrNull ?: nowEpochMs
            )
        }

        val chargeState = container["charge_state"]?.jsonObject
        val vehicleState = container["vehicle_state"]?.jsonObject
        val climateState = container["climate_state"]?.jsonObject

        val battery = chargeState?.get("battery_level")?.jsonPrimitive?.intOrNull
        val rangeKm = chargeState?.get("battery_range")?.jsonPrimitive?.doubleOrNull?.let { (it * MILES_TO_KM).roundToInt() }
        val odometerKm = vehicleState?.get("odometer")?.jsonPrimitive?.doubleOrNull?.let { (it * MILES_TO_KM).roundToInt() }

        val charging = chargeState?.let {
            ChargingTelemetry(
                state = it["charging_state"]?.jsonPrimitive?.content,
                powerKw = it["charger_power"]?.jsonPrimitive?.doubleOrNull?.roundOneDecimal(),
                minutesToFull = it["minutes_to_full_charge"]?.jsonPrimitive?.intOrNull,
                limit = it["charge_limit_soc"]?.jsonPrimitive?.intOrNull,
                amps = it["charger_actual_current"]?.jsonPrimitive?.intOrNull
                    ?: it["charge_current_request"]?.jsonPrimitive?.intOrNull,
                voltage = it["charger_voltage"]?.jsonPrimitive?.intOrNull,
                energyAddedKwh = it["charge_energy_added"]?.jsonPrimitive?.doubleOrNull?.roundOneDecimal()
            )
        }

        val insideTemp = climateState?.get("inside_temp")?.jsonPrimitive?.doubleOrNull?.roundOneDecimal()
        val outsideTemp = climateState?.get("outside_temp")?.jsonPrimitive?.doubleOrNull?.roundOneDecimal()
        val targetTemp = climateState?.get("driver_temp_setting")?.jsonPrimitive?.doubleOrNull?.roundOneDecimal()
        val climateOn = climateState?.get("is_climate_on")?.jsonPrimitive?.booleanOrNull
        val locked = vehicleState?.get("locked")?.jsonPrimitive?.booleanOrNull
        val sentry = vehicleState?.get("sentry_mode")?.jsonPrimitive?.booleanOrNull

        val fl = vehicleState?.get("tpms_pressure_fl")?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar)
        val fr = vehicleState?.get("tpms_pressure_fr")?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar)
        val rl = vehicleState?.get("tpms_pressure_rl")?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar)
        val rr = vehicleState?.get("tpms_pressure_rr")?.jsonPrimitive?.doubleOrNull?.let(::normalizeBar)
        val tires = if (fl != null || fr != null || rl != null || rr != null) {
            TirePressuresBar(fl = fl, fr = fr, rl = rl, rr = rr)
        } else {
            null
        }

        val cleanSoftware = vehicleState?.get("car_version")?.jsonPrimitive?.content
            ?.substringBefore(" ")?.trim()?.takeIf { it.isNotEmpty() }

        val driveState = container["drive_state"]?.jsonObject
        val isActivelyCharging = charging?.state in setOf("Charging", "Starting", "Complete") ||
            (charging?.powerKw != null && charging.powerKw > 0.0)
        val speedKmh = if (isActivelyCharging) {
            0.0
        } else {
            driveState?.get("speed")?.jsonPrimitive?.doubleOrNull
                ?.let { (it * MILES_TO_KM).roundOneDecimal() } ?: 0.0
        }
        val shiftGear = if (isActivelyCharging) {
            "P"
        } else {
            driveState?.get("shift_state")?.jsonPrimitive?.content
                ?.takeIf { it.isNotBlank() && it != "null" } ?: "P"
        }

        return VehicleTelemetryPayload(
            vin = container["vin"]?.jsonPrimitive?.content,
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
            locked = locked,
            sentry = sentry,
            tires = tires,
            software = cleanSoftware,
            updatedAt = nowEpochMs
        )
    }

    fun encodePayloadJson(payload: VehicleTelemetryPayload): String {
        return jsonSerializer.encodeToString(VehicleTelemetryPayload.serializer(), payload)
    }

    private fun Double.roundOneDecimal(): Double = (this * 10.0).roundToInt() / 10.0

    private fun normalizeBar(value: Double): Double {
        val bar = if (value > 10.0) value * PSI_TO_BAR else value
        return (bar * 10.0).roundToInt() / 10.0
    }
}
