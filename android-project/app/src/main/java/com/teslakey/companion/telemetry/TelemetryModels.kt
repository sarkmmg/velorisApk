package com.teslakey.companion.telemetry

import kotlinx.serialization.Serializable

@Serializable
data class ChargingTelemetry(
    val state: String? = null,
    val powerKw: Double? = null,
    val minutesToFull: Int? = null,
    val limit: Int? = null,
    val amps: Int? = null,
    val voltage: Int? = null,
    val energyAddedKwh: Double? = null,
    val batteryHeaterOn: Boolean? = null,
    val preconditioning: Boolean? = null,
    val fastChargerPresent: Boolean? = null,
    val fastChargerType: String? = null,
    val chargerPhases: Int? = null,
    val maxAmps: Int? = null,
    val scheduledMode: String? = null
)

@Serializable
data class TirePressuresBar(
    val fl: Double? = null,
    val fr: Double? = null,
    val rl: Double? = null,
    val rr: Double? = null
)

@Serializable
data class BatteryHealthEstimate(
    val estFullKm: Int? = null,
    val healthPct: Int? = null,
    val ratedBaselineKm: Int? = null,
    val coldBufferPct: Int? = null,
    val method: String? = null
)

@Serializable
data class SoftwareUpdateState(
    val version: String? = null,
    val status: String? = null,
    val downloadPct: Int? = null,
    val installPct: Int? = null
)

@Serializable
data class WindowStates(
    val fl: Boolean? = null,
    val fr: Boolean? = null,
    val rl: Boolean? = null,
    val rr: Boolean? = null
)

@Serializable
data class SeatStates(
    val fl: Int? = null,
    val fr: Int? = null,
    val rl: Int? = null,
    val rc: Int? = null,
    val rr: Int? = null,
    val fanFl: Int? = null,
    val fanFr: Int? = null,
    val steeringWheel: Boolean? = null
)

@Serializable
data class VehicleModesState(
    val valet: Boolean? = null,
    val pinToDrive: Boolean? = null,
    val speedLimitActive: Boolean? = null,
    val speedLimitKmh: Int? = null,
    val climateKeeper: String? = null,
    val cabinOverheat: String? = null,
    val dashcam: String? = null,
    val inService: Boolean? = null
)

@Serializable
data class VehicleConfigState(
    val exteriorColor: String? = null,
    val wheelType: String? = null,
    val trim: String? = null,
    val carType: String? = null,
    val interior: String? = null,
    val driverAssist: String? = null,
    val airSuspension: Boolean? = null,
    val driversCount: Int? = null,
    val warranty: String? = null
)

@Serializable
data class ActiveRouteState(
    val destination: String? = null,
    val kmToArrival: Double? = null,
    val minToArrival: Int? = null,
    val energyAtArrival: Int? = null,
    val powerKw: Double? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val heading: Int? = null
)

@Serializable
data class WallConnectorSummary(
    val siteId: String = "",
    val name: String = "Gen3 Wall Connector",
    val state: String = "",
    val powerKw: Double? = null,
    val voltage: Int? = null,
    val amps: Int? = null,
    val dayKwh: Double? = null,
    val monthKwh: Double? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Serializable
data class VehicleAlertRecord(
    val code: String,
    val time: Long? = null,
    val severity: String = "info",
    val source: String = "fleet"
)

/**
 * Vehicle telemetry snapshot read offline from the car over BLE GATT or Tesla Fleet API
 * and uploaded to the paired S3XY Drive RTDB (km / bar / Celsius; null for unknown fields).
 */
@Serializable
data class VehicleTelemetryPayload(
    val vin: String? = null,
    val gear: String = "P",
    val speed: Double = 0.0,
    val battery: Int? = null,
    val rangeKm: Int? = null,
    val odometerKm: Int? = null,
    val charging: ChargingTelemetry? = null,
    val batteryHealth: BatteryHealthEstimate? = null,
    val insideTemp: Double? = null,
    val outsideTemp: Double? = null,
    val targetTemp: Double? = null,
    val climateOn: Boolean? = null,
    val locked: Boolean? = null,
    val sentry: Boolean? = null,
    val frunkOpen: Boolean? = null,
    val trunkOpen: Boolean? = null,
    val chargePortOpen: Boolean? = null,
    val windowsOpen: Boolean? = null,
    val windowPositionPct: Int? = null,
    val mirrorsFolded: Boolean? = null,
    val steeringAngleDeg: Double? = null,
    val headlightsOn: Boolean? = null,
    val fogLightsOn: Boolean? = null,
    val taillightsOn: Boolean? = null,
    val brakePressed: Boolean? = null,
    val hazardsOn: Boolean? = null,
    val asleep: Boolean? = null,
    val tires: TirePressuresBar? = null,
    val software: String? = null,
    val softwareUpdate: SoftwareUpdateState? = null,
    val windows: WindowStates? = null,
    val seats: SeatStates? = null,
    val modes: VehicleModesState? = null,
    val config: VehicleConfigState? = null,
    val route: ActiveRouteState? = null,
    val wallConnector: WallConnectorSummary? = null,
    val vehicleAlerts: List<VehicleAlertRecord>? = null,
    val updatedAt: Long? = null
)
