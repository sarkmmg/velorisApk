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

    private fun kotlinx.serialization.json.JsonElement?.asJsonObjectOrNull(): JsonObject? =
        this as? JsonObject

    fun isVehicleAsleep(rawJson: String): Boolean {
        val root = runCatching { jsonSerializer.parseToJsonElement(rawJson).asJsonObjectOrNull() }.getOrNull()
            ?: return false
        val container = root["response"].asJsonObjectOrNull()
            ?: root["data"].asJsonObjectOrNull()
            ?: root
        val state = container["state"]?.jsonPrimitive?.content?.lowercase()
        val asleepFlag = container["asleep"]?.jsonPrimitive?.booleanOrNull == true
        return asleepFlag || state == "asleep" || state == "offline" || state == "sleeping"
    }

    fun mapToVehiclePayload(
        rawJson: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): VehicleTelemetryPayload {
        val root = jsonSerializer.parseToJsonElement(rawJson).asJsonObjectOrNull()
            ?: return VehicleTelemetryPayload(updatedAt = nowEpochMs)
        val container = root["response"].asJsonObjectOrNull()
            ?: root["data"].asJsonObjectOrNull()
            ?: root["telemetry"].asJsonObjectOrNull()
            ?: root

        if (container["charge_state"].asJsonObjectOrNull() == null && (container["battery"] != null || container["charging"].asJsonObjectOrNull() != null)) {
            val chargingObj = container["charging"].asJsonObjectOrNull()
            val tiresObj = container["tires"].asJsonObjectOrNull()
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

        val chargeState = container["charge_state"].asJsonObjectOrNull()
        val vehicleState = container["vehicle_state"].asJsonObjectOrNull()
        val climateState = container["climate_state"].asJsonObjectOrNull()

        val usableBattery = chargeState?.get("usable_battery_level")?.jsonPrimitive?.doubleOrNull?.toInt()
        val rawBattery = chargeState?.get("battery_level")?.jsonPrimitive?.doubleOrNull?.toInt()
        val battery = if (usableBattery != null && (usableBattery > 0 || rawBattery == null || rawBattery <= 2)) {
            usableBattery
        } else {
            rawBattery
        }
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

        val driveState = container["drive_state"].asJsonObjectOrNull()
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

    /**
     * Returns true if [payload] matches known simulator/default placeholder numbers
     * (41% / 149 km / 28410 km) or contains no real BLE measurements at all.
     */
    fun isPlaceholderTelemetry(payload: VehicleTelemetryPayload): Boolean {
        if (payload.battery == 41 && payload.rangeKm == 149 && payload.odometerKm == 28410) {
            return true
        }
        val hasAnyRealSignal = payload.battery != null ||
            payload.rangeKm != null ||
            payload.odometerKm != null ||
            payload.insideTemp != null ||
            payload.outsideTemp != null ||
            payload.targetTemp != null ||
            payload.climateOn != null ||
            payload.locked != null ||
            payload.sentry != null ||
            payload.frunkOpen != null ||
            payload.trunkOpen != null ||
            payload.chargePortOpen != null ||
            payload.charging != null ||
            payload.tires != null
        if (!hasAnyRealSignal) return true

        val allNumericZeroWithoutState = (payload.battery ?: 0) == 0 &&
            (payload.rangeKm ?: 0) == 0 &&
            (payload.odometerKm ?: 0) == 0 &&
            payload.insideTemp == null &&
            payload.outsideTemp == null &&
            payload.targetTemp == null &&
            payload.climateOn == null &&
            payload.locked == null &&
            payload.sentry == null &&
            payload.frunkOpen == null &&
            payload.trunkOpen == null &&
            payload.chargePortOpen == null &&
            payload.charging == null &&
            payload.tires == null
        return allNumericZeroWithoutState
    }

    /**
     * Encodes ONLY the strict allowed clean RTDB telemetry keys for PATCH
     * `/teslamedia/{userKey}/vehicles/{VIN}/telemetry.json` (omitting null fields so partial
     * BLE refreshes never erase previously confirmed live values).
     */
    fun encodeCleanRtdbTelemetryPatchJson(
        payload: VehicleTelemetryPayload,
        vin: String
    ): String {
        val obj = kotlinx.serialization.json.buildJsonObject {
            put("vin", kotlinx.serialization.json.JsonPrimitive(vin))
            payload.battery?.let { put("battery", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.rangeKm?.let { put("rangeKm", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.odometerKm?.let { put("odometerKm", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.insideTemp?.let { put("insideTemp", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.outsideTemp?.let { put("outsideTemp", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.targetTemp?.let { put("targetTemp", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.climateOn?.let { put("climateOn", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.locked?.let { put("locked", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.sentry?.let { put("sentry", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.frunkOpen?.let { put("frunkOpen", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.trunkOpen?.let { put("trunkOpen", kotlinx.serialization.json.JsonPrimitive(it)) }
            payload.chargePortOpen?.let { put("chargePortOpen", kotlinx.serialization.json.JsonPrimitive(it)) }
            put("gear", kotlinx.serialization.json.JsonPrimitive(payload.gear.ifBlank { "P" }))
            put("speed", kotlinx.serialization.json.JsonPrimitive(payload.speed))
            payload.charging?.let { ch ->
                val chObj = kotlinx.serialization.json.buildJsonObject {
                    ch.state?.let { put("state", kotlinx.serialization.json.JsonPrimitive(it)) }
                    ch.powerKw?.let { put("powerKw", kotlinx.serialization.json.JsonPrimitive(it)) }
                    ch.minutesToFull?.let { put("minutesToFull", kotlinx.serialization.json.JsonPrimitive(it)) }
                    ch.limit?.let { put("limit", kotlinx.serialization.json.JsonPrimitive(it)) }
                    ch.amps?.let { put("amps", kotlinx.serialization.json.JsonPrimitive(it)) }
                    ch.voltage?.let { put("voltage", kotlinx.serialization.json.JsonPrimitive(it)) }
                    ch.energyAddedKwh?.let { put("energyAddedKwh", kotlinx.serialization.json.JsonPrimitive(it)) }
                }
                if (chObj.isNotEmpty()) {
                    put("charging", chObj)
                }
            }
            payload.tires?.let { t ->
                val tObj = kotlinx.serialization.json.buildJsonObject {
                    t.fl?.let { put("fl", kotlinx.serialization.json.JsonPrimitive(it)) }
                    t.fr?.let { put("fr", kotlinx.serialization.json.JsonPrimitive(it)) }
                    t.rl?.let { put("rl", kotlinx.serialization.json.JsonPrimitive(it)) }
                    t.rr?.let { put("rr", kotlinx.serialization.json.JsonPrimitive(it)) }
                }
                if (tObj.isNotEmpty()) {
                    put("tires", tObj)
                }
            }
            put("updatedAt", kotlinx.serialization.json.JsonPrimitive(payload.updatedAt ?: System.currentTimeMillis()))
        }
        return obj.toString()
    }

    private fun Double.roundOneDecimal(): Double = (this * 10.0).roundToInt() / 10.0

    private fun normalizeBar(value: Double): Double {
        val bar = if (value > 10.0) value * PSI_TO_BAR else value
        return (bar * 10.0).roundToInt() / 10.0
    }
}
