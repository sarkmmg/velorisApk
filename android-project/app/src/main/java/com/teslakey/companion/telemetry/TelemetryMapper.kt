package com.teslakey.companion.telemetry

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToInt

/**
 * Maps vehicle JSON telemetry (normalized RTDB or nested Tesla Fleet API) into [VehicleTelemetryPayload]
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

    private fun JsonObject?.str(key: String): String? =
        this?.get(key)?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }

    private fun JsonObject?.bool(key: String): Boolean? {
        val p = this?.get(key)?.jsonPrimitive ?: return null
        p.booleanOrNull?.let { return it }
        p.intOrNull?.let { return it != 0 }
        return null
    }

    private fun JsonObject?.int(key: String): Int? = this?.get(key)?.jsonPrimitive?.intOrNull
    private fun JsonObject?.dbl(key: String): Double? = this?.get(key)?.jsonPrimitive?.doubleOrNull

    fun computeBatteryHealth(
        batteryPct: Int?,
        rangeKm: Int?,
        carType: String? = null,
        trim: String? = null,
        wheelType: String? = null,
        vin: String? = null,
        usableBatteryPct: Int? = null
    ): BatteryHealthEstimate? {
        if (batteryPct == null || rangeKm == null || batteryPct < 15 || rangeKm < 20) return null
        val estFullKm = ((rangeKm.toDouble() / batteryPct.toDouble()) * 100.0).roundToInt()
        val ct = carType?.lowercase().orEmpty()
        val tr = trim?.lowercase().orEmpty()
        val wh = wheelType?.lowercase().orEmpty()
        val year = vin?.let { com.teslakey.companion.ble.VinUtils.parseVinInfo(it)?.modelYear }
        val isPerf = tr.startsWith("p") || "perf" in tr || "uberturbine" in wh || "arachnid" in wh
        val isPlaid = "plaid" in tr
        val isSr = "50" in tr || "rwd" in tr || "sr" in tr
        val baseline = when {
            "models" in ct -> if (isPlaid) 637 else 652
            "modelx" in ct -> if (isPlaid) 536 else 560
            "model3" in ct -> when {
                isPerf -> 507
                isSr -> 438
                else -> 568
            }
            "cybertruck" in ct -> 547
            else -> when { // Model Y
                isPerf -> if (year != null && year <= 2020) 468 else 488
                isSr -> 393
                "induction" in wh || "20" in wh -> 495
                else -> 509
            }
        }
        val pct = ((estFullKm.toDouble() / baseline.toDouble()) * 100.0).roundToInt().coerceIn(60, 100)
        val coldPct = if (usableBatteryPct != null && batteryPct > usableBatteryPct) {
            (batteryPct - usableBatteryPct).coerceAtLeast(0)
        } else null
        return BatteryHealthEstimate(
            estFullKm = estFullKm,
            healthPct = pct,
            ratedBaselineKm = baseline,
            coldBufferPct = coldPct,
            method = "bms_epa"
        )
    }

    fun isVehicleAsleep(rawJson: String): Boolean {
        val root = runCatching { jsonSerializer.parseToJsonElement(rawJson).asJsonObjectOrNull() }.getOrNull()
            ?: return false
        val container = root["response"].asJsonObjectOrNull()
            ?: root["data"].asJsonObjectOrNull()
            ?: root
        val state = container.str("state")?.lowercase()
        val asleepFlag = container.bool("asleep") == true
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

        // Already normalized flat RTDB format
        if (container["charge_state"].asJsonObjectOrNull() == null &&
            (container["battery"] != null || container["charging"].asJsonObjectOrNull() != null)
        ) {
            val chargingObj = container["charging"].asJsonObjectOrNull()
            val tiresObj = container["tires"].asJsonObjectOrNull()
            val chargingState = chargingObj.str("state")
            val chargingKw = chargingObj.dbl("powerKw")
            val isActivelyCharging = chargingState in setOf("Charging", "Starting", "Complete") ||
                (chargingKw != null && chargingKw > 0.0)
            val normalizedSpeed = if (isActivelyCharging) 0.0 else (container.dbl("speed")?.roundOneDecimal() ?: 0.0)
            val normalizedGear = if (isActivelyCharging) "P" else (container.str("gear") ?: "P")
            val batt = container.int("battery")
            val rng = container.int("rangeKm")
            val cfgObj = container["config"].asJsonObjectOrNull()
            val bhObj = container["batteryHealth"].asJsonObjectOrNull()
            val swuObj = container["softwareUpdate"].asJsonObjectOrNull()
            val winObj = container["windows"].asJsonObjectOrNull()
            val seatsObj = container["seats"].asJsonObjectOrNull()
            val modesObj = container["modes"].asJsonObjectOrNull()
            val routeObj = container["route"].asJsonObjectOrNull()

            return VehicleTelemetryPayload(
                vin = container.str("vin"),
                gear = normalizedGear,
                speed = normalizedSpeed,
                battery = batt,
                rangeKm = rng,
                odometerKm = container.int("odometerKm"),
                charging = chargingObj?.let {
                    ChargingTelemetry(
                        state = chargingState,
                        powerKw = chargingKw,
                        minutesToFull = it.int("minutesToFull"),
                        limit = it.int("limit"),
                        amps = it.int("amps"),
                        voltage = it.int("voltage"),
                        energyAddedKwh = it.dbl("energyAddedKwh"),
                        batteryHeaterOn = it.bool("batteryHeaterOn"),
                        preconditioning = it.bool("preconditioning"),
                        fastChargerPresent = it.bool("fastChargerPresent"),
                        fastChargerType = it.str("fastChargerType"),
                        chargerPhases = it.int("chargerPhases"),
                        maxAmps = it.int("maxAmps"),
                        scheduledMode = it.str("scheduledMode")
                    )
                },
                batteryHealth = bhObj?.let {
                    BatteryHealthEstimate(it.int("estFullKm"), it.int("healthPct"), it.int("ratedBaselineKm"))
                } ?: computeBatteryHealth(batt, rng, cfgObj.str("carType")),
                insideTemp = container.dbl("insideTemp")?.roundOneDecimal(),
                outsideTemp = container.dbl("outsideTemp")?.roundOneDecimal(),
                targetTemp = container.dbl("targetTemp")?.roundOneDecimal(),
                climateOn = container.bool("climateOn"),
                locked = container.bool("locked"),
                sentry = container.bool("sentry"),
                frunkOpen = container.bool("frunkOpen"),
                trunkOpen = container.bool("trunkOpen"),
                chargePortOpen = container.bool("chargePortOpen"),
                windowsOpen = container.bool("windowsOpen"),
                asleep = container.bool("asleep"),
                tires = tiresObj?.let {
                    TirePressuresBar(
                        fl = it.dbl("fl")?.let(::normalizeBar),
                        fr = it.dbl("fr")?.let(::normalizeBar),
                        rl = it.dbl("rl")?.let(::normalizeBar),
                        rr = it.dbl("rr")?.let(::normalizeBar)
                    )
                },
                software = container.str("software"),
                softwareUpdate = swuObj?.let {
                    SoftwareUpdateState(it.str("version"), it.str("status"), it.int("downloadPct"), it.int("installPct"))
                },
                windows = winObj?.let {
                    WindowStates(it.bool("fl"), it.bool("fr"), it.bool("rl"), it.bool("rr"))
                },
                seats = seatsObj?.let {
                    SeatStates(
                        it.int("fl"), it.int("fr"), it.int("rl"), it.int("rc"), it.int("rr"),
                        it.int("fanFl"), it.int("fanFr"), it.bool("steeringWheel")
                    )
                },
                modes = modesObj?.let {
                    VehicleModesState(
                        it.bool("valet"), it.bool("pinToDrive"), it.bool("speedLimitActive"),
                        it.int("speedLimitKmh"), it.str("climateKeeper"), it.str("cabinOverheat"),
                        it.str("dashcam"), it.bool("inService")
                    )
                },
                config = cfgObj?.let {
                    VehicleConfigState(
                        it.str("exteriorColor"), it.str("wheelType"), it.str("trim"),
                        it.str("carType"), it.str("interior"), it.str("driverAssist"),
                        it.bool("airSuspension"), it.int("driversCount"), it.str("warranty")
                    )
                },
                route = routeObj?.let {
                    ActiveRouteState(
                        it.str("destination"), it.dbl("kmToArrival"), it.int("minToArrival"),
                        it.int("energyAtArrival"), it.dbl("powerKw"), it.dbl("lat"), it.dbl("lng"), it.int("heading")
                    )
                },
                updatedAt = container["updatedAt"]?.jsonPrimitive?.longOrNull ?: nowEpochMs
            )
        }

        // Nested Tesla Fleet API / vehicle_data payload
        val chargeState = container["charge_state"].asJsonObjectOrNull()
        val vehicleState = container["vehicle_state"].asJsonObjectOrNull()
        val climateState = container["climate_state"].asJsonObjectOrNull()
        val vehicleConfig = container["vehicle_config"].asJsonObjectOrNull()
        val driveState = container["drive_state"].asJsonObjectOrNull()

        val usableBattery = chargeState.dbl("usable_battery_level")?.toInt()
        val rawBattery = chargeState.dbl("battery_level")?.toInt()
        val battery = if (usableBattery != null && (usableBattery > 0 || rawBattery == null || rawBattery <= 2)) {
            usableBattery
        } else {
            rawBattery
        }
        val rangeKm = chargeState.dbl("battery_range")?.let { (it * MILES_TO_KM).roundToInt() }
        val odometerKm = vehicleState.dbl("odometer")?.let { (it * MILES_TO_KM).roundToInt() }

        val charging = chargeState?.let {
            ChargingTelemetry(
                state = it.str("charging_state"),
                powerKw = it.dbl("charger_power")?.roundOneDecimal(),
                minutesToFull = it.int("minutes_to_full_charge"),
                limit = it.int("charge_limit_soc"),
                amps = it.int("charger_actual_current") ?: it.int("charge_current_request"),
                voltage = it.int("charger_voltage"),
                energyAddedKwh = it.dbl("charge_energy_added")?.roundOneDecimal(),
                batteryHeaterOn = it.bool("battery_heater_on") ?: climateState.bool("battery_heater"),
                preconditioning = it.bool("preconditioning_enabled"),
                fastChargerPresent = it.bool("fast_charger_present"),
                fastChargerType = it.str("fast_charger_type")?.takeIf { t -> !t.equals("<invalid>", ignoreCase = true) },
                chargerPhases = it.int("charger_phases"),
                maxAmps = it.int("charge_current_request_max"),
                scheduledMode = it.str("scheduled_charging_mode")
            )
        }

        val insideTemp = climateState.dbl("inside_temp")?.roundOneDecimal()
        val outsideTemp = climateState.dbl("outside_temp")?.roundOneDecimal()
        val targetTemp = climateState.dbl("driver_temp_setting")?.roundOneDecimal()
        val climateOn = climateState.bool("is_climate_on")
        val locked = vehicleState.bool("locked")
        val sentry = vehicleState.bool("sentry_mode")
        val frunkOpen = vehicleState.int("ft")?.let { it != 0 }
        val trunkOpen = vehicleState.int("rt")?.let { it != 0 }
        val chargePortOpen = chargeState.bool("charge_port_door_open")

        val fl = vehicleState.dbl("tpms_pressure_fl")?.let(::normalizeBar)
        val fr = vehicleState.dbl("tpms_pressure_fr")?.let(::normalizeBar)
        val rl = vehicleState.dbl("tpms_pressure_rl")?.let(::normalizeBar)
        val rr = vehicleState.dbl("tpms_pressure_rr")?.let(::normalizeBar)
        val tires = if (fl != null || fr != null || rl != null || rr != null) {
            TirePressuresBar(fl = fl, fr = fr, rl = rl, rr = rr)
        } else {
            null
        }

        val cleanSoftware = vehicleState.str("car_version")?.substringBefore(" ")?.trim()?.takeIf { it.isNotEmpty() }
        val swObj = vehicleState?.get("software_update").asJsonObjectOrNull()
        val softwareUpdate = swObj?.let {
            val ver = it.str("version")?.trim()?.takeIf { v -> v.isNotEmpty() }
            val st = it.str("status")?.trim()?.lowercase().orEmpty()
            val dl = it.int("download_perc")
            val ins = it.int("install_perc")
            val activeStatus = st in setOf("available", "downloading", "downloading_wifi_wait", "scheduled", "installing")
            val isNewVer = ver != null && ver != cleanSoftware
            if (isNewVer || activeStatus) {
                SoftwareUpdateState(version = ver, status = st.ifBlank { null }, downloadPct = dl, installPct = ins)
            } else null
        }

        val liveDerivedAlerts = buildList {
            val wheelPairs = listOf(
                Triple("fl", "TPMS_FL", "tpms_hard_warning_fl" to "tpms_soft_warning_fl"),
                Triple("fr", "TPMS_FR", "tpms_hard_warning_fr" to "tpms_soft_warning_fr"),
                Triple("rl", "TPMS_RL", "tpms_hard_warning_rl" to "tpms_soft_warning_rl"),
                Triple("rr", "TPMS_RR", "tpms_hard_warning_rr" to "tpms_soft_warning_rr")
            )
            wheelPairs.forEach { (_, codePrefix, keys) ->
                val hard = vehicleState.bool(keys.first) == true
                val soft = vehicleState.bool(keys.second) == true
                if (hard) {
                    add(VehicleAlertRecord(code = "${codePrefix}_HARD", time = nowEpochMs, severity = "critical", source = "tpms"))
                } else if (soft) {
                    add(VehicleAlertRecord(code = "${codePrefix}_SOFT", time = nowEpochMs, severity = "warning", source = "tpms"))
                }
            }
            if (vehicleState.bool("service_mode") == true) {
                add(VehicleAlertRecord(code = "SERVICE_MODE_ACTIVE", time = nowEpochMs, severity = "warning", source = "fleet"))
            }
            val latch = chargeState.str("charge_port_latch")
            if (latch != null && (latch.equals("Blocking", ignoreCase = true) || latch.equals("Fault", ignoreCase = true))) {
                add(VehicleAlertRecord(code = "CP_LATCH_FAULT", time = nowEpochMs, severity = "warning", source = "fleet"))
            }
        }.takeIf { it.isNotEmpty() }

        val wFl = vehicleState.int("fd_window")?.let { it != 0 }
        val wFr = vehicleState.int("fp_window")?.let { it != 0 }
        val wRl = vehicleState.int("rd_window")?.let { it != 0 }
        val wRr = vehicleState.int("rp_window")?.let { it != 0 }
        val windows = if (wFl != null || wFr != null || wRl != null || wRr != null) {
            WindowStates(fl = wFl, fr = wFr, rl = wRl, rr = wRr)
        } else null
        val anyWindowOpen = windows?.let { it.fl == true || it.fr == true || it.rl == true || it.rr == true }

        val seats = climateState?.let {
            val sFl = it.int("seat_heater_left")
            val sFr = it.int("seat_heater_right")
            val sRl = it.int("seat_heater_rear_left")
            val sRc = it.int("seat_heater_rear_center")
            val sRr = it.int("seat_heater_rear_right")
            val fFl = it.int("seat_fan_front_left")
            val fFr = it.int("seat_fan_front_right")
            val wheel = it.bool("steering_wheel_heater")
            if (sFl != null || sFr != null || sRl != null || wheel != null) {
                SeatStates(sFl, sFr, sRl, sRc, sRr, fFl, fFr, wheel)
            } else null
        }

        val speedLimObj = vehicleState?.get("speed_limit_mode").asJsonObjectOrNull()
        val modes = VehicleModesState(
            valet = vehicleState.bool("valet_mode"),
            pinToDrive = speedLimObj.bool("pin_code_set"),
            speedLimitActive = speedLimObj.bool("active"),
            speedLimitKmh = speedLimObj.dbl("current_limit_mph")?.let { (it * MILES_TO_KM).roundToInt() },
            climateKeeper = climateState.str("climate_keeper_mode"),
            cabinOverheat = climateState.str("cabin_overheat_protection"),
            dashcam = vehicleState.str("dashcam_state"),
            inService = container.bool("in_service")
        ).takeIf {
            it.valet != null || it.pinToDrive != null || it.speedLimitActive != null ||
                it.climateKeeper != null || it.cabinOverheat != null || it.dashcam != null || it.inService != null
        }

        val carType = vehicleConfig.str("car_type")
        val config = vehicleConfig?.let {
            VehicleConfigState(
                exteriorColor = it.str("exterior_color"),
                wheelType = it.str("wheel_type"),
                trim = it.str("trim_badging"),
                carType = carType,
                interior = it.str("interior_trim_type"),
                driverAssist = it.str("driver_assist"),
                airSuspension = it.bool("has_air_suspension")
            )
        }?.takeIf { it.exteriorColor != null || it.wheelType != null || it.carType != null || it.driverAssist != null }

        val route = driveState?.let {
            val dest = it.str("active_route_destination")
            val kmArr = it.dbl("active_route_miles_to_arrival")?.let { m -> (m * MILES_TO_KM).roundOneDecimal() }
            val minArr = it.dbl("active_route_minutes_to_arrival")?.roundToInt()
            val enArr = it.int("active_route_energy_at_arrival")
            val pwr = it.dbl("power")?.roundOneDecimal()
            val lat = it.dbl("latitude")
            val lng = it.dbl("longitude")
            val hdg = it.int("heading")
            if (dest != null || pwr != null || (lat != null && lng != null)) {
                ActiveRouteState(dest, kmArr, minArr, enArr, pwr, lat, lng, hdg)
            } else null
        }

        val isActivelyCharging = charging?.state in setOf("Charging", "Starting", "Complete") ||
            (charging?.powerKw != null && charging.powerKw > 0.0)
        val speedKmh = if (isActivelyCharging) {
            0.0
        } else {
            driveState.dbl("speed")?.let { (it * MILES_TO_KM).roundOneDecimal() } ?: 0.0
        }
        val shiftGear = if (isActivelyCharging) "P" else (driveState.str("shift_state") ?: "P")

        val vinStr = container.str("vin")
        return VehicleTelemetryPayload(
            vin = vinStr,
            gear = shiftGear,
            speed = speedKmh,
            battery = battery,
            rangeKm = rangeKm,
            odometerKm = odometerKm,
            charging = charging,
            batteryHealth = computeBatteryHealth(
                batteryPct = rawBattery ?: battery,
                rangeKm = rangeKm,
                carType = carType,
                trim = vehicleConfig.str("trim_badging"),
                wheelType = vehicleConfig.str("wheel_type"),
                vin = vinStr,
                usableBatteryPct = usableBattery
            ),
            insideTemp = insideTemp,
            outsideTemp = outsideTemp,
            targetTemp = targetTemp,
            climateOn = climateOn,
            locked = locked,
            sentry = sentry,
            frunkOpen = frunkOpen,
            trunkOpen = trunkOpen,
            chargePortOpen = chargePortOpen,
            windowsOpen = anyWindowOpen,
            tires = tires,
            software = cleanSoftware,
            softwareUpdate = softwareUpdate,
            windows = windows,
            seats = seats,
            modes = modes,
            config = config,
            route = route,
            vehicleAlerts = liveDerivedAlerts,
            updatedAt = nowEpochMs
        )
    }

    fun encodePayloadJson(payload: VehicleTelemetryPayload): String {
        return jsonSerializer.encodeToString(VehicleTelemetryPayload.serializer(), payload)
    }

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
     * Encodes clean RTDB telemetry keys for PATCH `/teslamedia/{userKey}/vehicles/{VIN}/telemetry.json`
     * (omitting null fields so partial BLE refreshes never erase previously confirmed live values).
     */
    fun encodeCleanRtdbTelemetryPatchJson(
        payload: VehicleTelemetryPayload,
        vin: String
    ): String {
        val obj = buildJsonObject {
            put("vin", JsonPrimitive(vin))
            payload.battery?.let { put("battery", JsonPrimitive(it)) }
            payload.rangeKm?.let { put("rangeKm", JsonPrimitive(it)) }
            payload.odometerKm?.let { put("odometerKm", JsonPrimitive(it)) }
            payload.insideTemp?.let { put("insideTemp", JsonPrimitive(it)) }
            payload.outsideTemp?.let { put("outsideTemp", JsonPrimitive(it)) }
            payload.targetTemp?.let { put("targetTemp", JsonPrimitive(it)) }
            payload.climateOn?.let { put("climateOn", JsonPrimitive(it)) }
            payload.locked?.let { put("locked", JsonPrimitive(it)) }
            payload.sentry?.let { put("sentry", JsonPrimitive(it)) }
            payload.frunkOpen?.let { put("frunkOpen", JsonPrimitive(it)) }
            payload.trunkOpen?.let { put("trunkOpen", JsonPrimitive(it)) }
            payload.chargePortOpen?.let { put("chargePortOpen", JsonPrimitive(it)) }
            payload.windowsOpen?.let { put("windowsOpen", JsonPrimitive(it)) }
            payload.software?.let { put("software", JsonPrimitive(it)) }
            put("gear", JsonPrimitive(payload.gear.ifBlank { "P" }))
            put("speed", JsonPrimitive(payload.speed))
            payload.charging?.let { ch ->
                val chObj = buildJsonObject {
                    ch.state?.let { put("state", JsonPrimitive(it)) }
                    ch.powerKw?.let { put("powerKw", JsonPrimitive(it)) }
                    ch.minutesToFull?.let { put("minutesToFull", JsonPrimitive(it)) }
                    ch.limit?.let { put("limit", JsonPrimitive(it)) }
                    ch.amps?.let { put("amps", JsonPrimitive(it)) }
                    ch.voltage?.let { put("voltage", JsonPrimitive(it)) }
                    ch.energyAddedKwh?.let { put("energyAddedKwh", JsonPrimitive(it)) }
                    ch.batteryHeaterOn?.let { put("batteryHeaterOn", JsonPrimitive(it)) }
                    ch.preconditioning?.let { put("preconditioning", JsonPrimitive(it)) }
                    ch.fastChargerPresent?.let { put("fastChargerPresent", JsonPrimitive(it)) }
                    ch.fastChargerType?.let { put("fastChargerType", JsonPrimitive(it)) }
                    ch.chargerPhases?.let { put("chargerPhases", JsonPrimitive(it)) }
                    ch.maxAmps?.let { put("maxAmps", JsonPrimitive(it)) }
                    ch.scheduledMode?.let { put("scheduledMode", JsonPrimitive(it)) }
                }
                if (chObj.isNotEmpty()) put("charging", chObj)
            }
            payload.batteryHealth?.let { bh ->
                val bhObj = buildJsonObject {
                    bh.estFullKm?.let { put("estFullKm", JsonPrimitive(it)) }
                    bh.healthPct?.let { put("healthPct", JsonPrimitive(it)) }
                    bh.ratedBaselineKm?.let { put("ratedBaselineKm", JsonPrimitive(it)) }
                    bh.coldBufferPct?.let { put("coldBufferPct", JsonPrimitive(it)) }
                    bh.method?.let { put("method", JsonPrimitive(it)) }
                }
                if (bhObj.isNotEmpty()) put("batteryHealth", bhObj)
            }
            payload.softwareUpdate?.let { swu ->
                val swObj = buildJsonObject {
                    swu.version?.let { put("version", JsonPrimitive(it)) }
                    swu.status?.let { put("status", JsonPrimitive(it)) }
                    swu.downloadPct?.let { put("downloadPct", JsonPrimitive(it)) }
                    swu.installPct?.let { put("installPct", JsonPrimitive(it)) }
                }
                if (swObj.isNotEmpty()) put("softwareUpdate", swObj)
            }
            payload.windows?.let { w ->
                val wObj = buildJsonObject {
                    w.fl?.let { put("fl", JsonPrimitive(it)) }
                    w.fr?.let { put("fr", JsonPrimitive(it)) }
                    w.rl?.let { put("rl", JsonPrimitive(it)) }
                    w.rr?.let { put("rr", JsonPrimitive(it)) }
                }
                if (wObj.isNotEmpty()) put("windows", wObj)
            }
            payload.seats?.let { s ->
                val sObj = buildJsonObject {
                    s.fl?.let { put("fl", JsonPrimitive(it)) }
                    s.fr?.let { put("fr", JsonPrimitive(it)) }
                    s.rl?.let { put("rl", JsonPrimitive(it)) }
                    s.rc?.let { put("rc", JsonPrimitive(it)) }
                    s.rr?.let { put("rr", JsonPrimitive(it)) }
                    s.fanFl?.let { put("fanFl", JsonPrimitive(it)) }
                    s.fanFr?.let { put("fanFr", JsonPrimitive(it)) }
                    s.steeringWheel?.let { put("steeringWheel", JsonPrimitive(it)) }
                }
                if (sObj.isNotEmpty()) put("seats", sObj)
            }
            payload.modes?.let { m ->
                val mObj = buildJsonObject {
                    m.valet?.let { put("valet", JsonPrimitive(it)) }
                    m.pinToDrive?.let { put("pinToDrive", JsonPrimitive(it)) }
                    m.speedLimitActive?.let { put("speedLimitActive", JsonPrimitive(it)) }
                    m.speedLimitKmh?.let { put("speedLimitKmh", JsonPrimitive(it)) }
                    m.climateKeeper?.let { put("climateKeeper", JsonPrimitive(it)) }
                    m.cabinOverheat?.let { put("cabinOverheat", JsonPrimitive(it)) }
                    m.dashcam?.let { put("dashcam", JsonPrimitive(it)) }
                    m.inService?.let { put("inService", JsonPrimitive(it)) }
                }
                if (mObj.isNotEmpty()) put("modes", mObj)
            }
            payload.config?.let { c ->
                val cObj = buildJsonObject {
                    c.exteriorColor?.let { put("exteriorColor", JsonPrimitive(it)) }
                    c.wheelType?.let { put("wheelType", JsonPrimitive(it)) }
                    c.trim?.let { put("trim", JsonPrimitive(it)) }
                    c.carType?.let { put("carType", JsonPrimitive(it)) }
                    c.interior?.let { put("interior", JsonPrimitive(it)) }
                    c.driverAssist?.let { put("driverAssist", JsonPrimitive(it)) }
                    c.airSuspension?.let { put("airSuspension", JsonPrimitive(it)) }
                    c.driversCount?.let { put("driversCount", JsonPrimitive(it)) }
                    c.warranty?.let { put("warranty", JsonPrimitive(it)) }
                }
                if (cObj.isNotEmpty()) put("config", cObj)
            }
            payload.route?.let { r ->
                val rObj = buildJsonObject {
                    r.destination?.let { put("destination", JsonPrimitive(it)) }
                    r.kmToArrival?.let { put("kmToArrival", JsonPrimitive(it)) }
                    r.minToArrival?.let { put("minToArrival", JsonPrimitive(it)) }
                    r.energyAtArrival?.let { put("energyAtArrival", JsonPrimitive(it)) }
                    r.powerKw?.let { put("powerKw", JsonPrimitive(it)) }
                    r.lat?.let { put("lat", JsonPrimitive(it)) }
                    r.lng?.let { put("lng", JsonPrimitive(it)) }
                    r.heading?.let { put("heading", JsonPrimitive(it)) }
                }
                if (rObj.isNotEmpty()) put("route", rObj)
            }
            payload.tires?.let { t ->
                val tObj = buildJsonObject {
                    t.fl?.let { put("fl", JsonPrimitive(it)) }
                    t.fr?.let { put("fr", JsonPrimitive(it)) }
                    t.rl?.let { put("rl", JsonPrimitive(it)) }
                    t.rr?.let { put("rr", JsonPrimitive(it)) }
                }
                if (tObj.isNotEmpty()) put("tires", tObj)
            }
            payload.vehicleAlerts?.let { list ->
                val arr = kotlinx.serialization.json.JsonArray(list.map { a ->
                    buildJsonObject {
                        put("code", JsonPrimitive(a.code))
                        a.time?.let { put("time", JsonPrimitive(it)) }
                        put("severity", JsonPrimitive(a.severity))
                        put("source", JsonPrimitive(a.source))
                    }
                })
                put("vehicleAlerts", arr)
            }
            put("updatedAt", JsonPrimitive(payload.updatedAt ?: System.currentTimeMillis()))
        }
        return obj.toString()
    }

    private fun Double.roundOneDecimal(): Double = (this * 10.0).roundToInt() / 10.0

    private fun normalizeBar(value: Double): Double {
        val bar = if (value > 10.0) value * PSI_TO_BAR else value
        return (bar * 10.0).roundToInt() / 10.0
    }
}
