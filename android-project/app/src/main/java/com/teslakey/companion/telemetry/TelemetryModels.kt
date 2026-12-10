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
    val energyAddedKwh: Double? = null
)

@Serializable
data class TirePressuresBar(
    val fl: Double? = null,
    val fr: Double? = null,
    val rl: Double? = null,
    val rr: Double? = null
)

/**
 * Vehicle telemetry snapshot read offline from the car over BLE GATT and optionally uploaded
 * to the paired S3XY Drive server (km / bar / Celsius; null for unknown fields).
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
    val updatedAt: Long? = null
)
