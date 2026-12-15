package io.github.teslablecontrol.core

import com.tesla.generated.carserver.vehicle.Vehicle
import com.tesla.generated.vcsec.Vcsec
import io.github.teslablecontrol.protocol.vehicle.StateCategory

/**
 * Short-lived optimistic overrides applied the millisecond a user taps a control.
 * Cleared automatically as soon as real BLE confirmation arrives from the vehicle,
 * or rolled back immediately if the BLE command fails.
 */
data class OptimisticOverlay(
    val isLocked: Boolean? = null,
    val isClimateOn: Boolean? = null,
    val driverTempSetting: Float? = null,
    val isFrontDefrosterOn: Boolean? = null,
    val isBioweaponOn: Boolean? = null,
    val isSteeringWheelHeaterOn: Boolean? = null,
    val seatHeaterLevels: Map<String, Int> = emptyMap(),
    val climateKeeperMode: Vehicle.ClimateState.ClimateKeeperMode.TypeCase? = null,
    val isCharging: Boolean? = null,
    val chargeLimit: Int? = null,
    val isSentryOn: Boolean? = null,
    val isChargePortOpen: Boolean? = null,
    val isTrunkOpen: Boolean? = null,
    val isFrunkOpen: Boolean? = null,
    val areWindowsOpen: Boolean? = null,
) {
    val isEmpty: Boolean
        get() = isLocked == null &&
            isClimateOn == null &&
            driverTempSetting == null &&
            isFrontDefrosterOn == null &&
            isBioweaponOn == null &&
            isSteeringWheelHeaterOn == null &&
            seatHeaterLevels.isEmpty() &&
            climateKeeperMode == null &&
            isCharging == null &&
            chargeLimit == null &&
            isSentryOn == null &&
            isChargePortOpen == null &&
            isTrunkOpen == null &&
            isFrunkOpen == null &&
            areWindowsOpen == null

    fun clearBodyFields(): OptimisticOverlay = copy(
        isLocked = null,
        isFrunkOpen = null,
        isTrunkOpen = null,
        isChargePortOpen = null,
    )

    fun clearForCategory(category: StateCategory): OptimisticOverlay = when (category) {
        StateCategory.CLIMATE -> copy(
            isClimateOn = null,
            driverTempSetting = null,
            isFrontDefrosterOn = null,
            isBioweaponOn = null,
            isSteeringWheelHeaterOn = null,
            seatHeaterLevels = emptyMap(),
            climateKeeperMode = null,
        )
        StateCategory.CHARGE -> copy(
            isCharging = null,
            chargeLimit = null,
            isChargePortOpen = null,
        )
        StateCategory.CLOSURES -> copy(
            isSentryOn = null,
            areWindowsOpen = null,
            isFrunkOpen = null,
            isTrunkOpen = null,
        )
        else -> this
    }
}

/** Everything known about the vehicle, with when each piece was read. */
data class VehicleSnapshot(
    val body: Vcsec.VehicleStatus? = null,
    val bodyUpdatedAtMillis: Long? = null,
    val categories: Map<StateCategory, Fetched> = emptyMap(),
    val optimistic: OptimisticOverlay = OptimisticOverlay(),
) {
    data class Fetched(val data: Vehicle.VehicleData, val atMillis: Long)

    fun withBody(status: Vcsec.VehicleStatus, atMillis: Long) = copy(body = status, bodyUpdatedAtMillis = atMillis)

    fun withCategory(category: StateCategory, data: Vehicle.VehicleData, atMillis: Long) =
        copy(categories = categories + (category to Fetched(data, atMillis)))

    fun withOptimistic(overlay: OptimisticOverlay): VehicleSnapshot = copy(optimistic = overlay)

    fun withoutOptimistic(): VehicleSnapshot = if (optimistic.isEmpty) this else copy(optimistic = OptimisticOverlay())

    private fun data(category: StateCategory): Vehicle.VehicleData? = categories[category]?.data

    val charge: Vehicle.ChargeState? get() = data(StateCategory.CHARGE)?.takeIf { it.hasChargeState() }?.chargeState
    val climate: Vehicle.ClimateState? get() = data(StateCategory.CLIMATE)?.takeIf { it.hasClimateState() }?.climateState
    val closures: Vehicle.ClosuresState? get() = data(StateCategory.CLOSURES)?.takeIf { it.hasClosuresState() }?.closuresState
    val drive: Vehicle.DriveState? get() = data(StateCategory.DRIVE)?.takeIf { it.hasDriveState() }?.driveState
    val location: Vehicle.LocationState? get() = data(StateCategory.LOCATION)?.takeIf { it.hasLocationState() }?.locationState
    val tires: Vehicle.TirePressureState? get() = data(StateCategory.TIRE_PRESSURE)?.takeIf { it.hasTirePressureState() }?.tirePressureState
    val media: Vehicle.MediaState? get() = data(StateCategory.MEDIA)?.takeIf { it.hasMediaState() }?.mediaState
    val mediaDetail: Vehicle.MediaDetailState? get() = data(StateCategory.MEDIA_DETAIL)?.takeIf { it.hasMediaDetailState() }?.mediaDetailState
    val softwareUpdate: Vehicle.SoftwareUpdateState? get() =
        data(StateCategory.SOFTWARE_UPDATE)?.takeIf { it.hasSoftwareUpdateState() }?.softwareUpdateState
    val parentalControls: Vehicle.ParentalControlsState? get() =
        data(StateCategory.PARENTAL_CONTROLS)?.takeIf { it.hasParentalControlsState() }?.parentalControlsState
    val chargeSchedules: Vehicle.ChargeScheduleState? get() =
        data(StateCategory.CHARGE_SCHEDULE)?.takeIf { it.hasChargeScheduleState() }?.chargeScheduleState
    val preconditionSchedules: Vehicle.PreconditioningScheduleState? get() =
        data(StateCategory.PRECONDITIONING_SCHEDULE)?.takeIf { it.hasPreconditioningScheduleState() }?.preconditioningScheduleState

    /** Asleep/awake from the body controller, which answers even while infotainment sleeps. */
    val isAsleep: Boolean?
        get() = when (body?.vehicleSleepStatus) {
            Vcsec.VehicleSleepStatus_E.VEHICLE_SLEEP_STATUS_ASLEEP -> true
            Vcsec.VehicleSleepStatus_E.VEHICLE_SLEEP_STATUS_AWAKE -> false
            else -> null
        }

    /** Lock state, preferring optimistic overlay then the body controller. */
    val isLocked: Boolean?
        get() = optimistic.isLocked ?: when (body?.vehicleLockState) {
            Vcsec.VehicleLockState_E.VEHICLELOCKSTATE_LOCKED, Vcsec.VehicleLockState_E.VEHICLELOCKSTATE_INTERNAL_LOCKED -> true
            Vcsec.VehicleLockState_E.VEHICLELOCKSTATE_UNLOCKED, Vcsec.VehicleLockState_E.VEHICLELOCKSTATE_SELECTIVE_UNLOCKED -> false
            else -> closures?.takeIf { it.hasLocked() }?.locked
        }

    val isUserPresent: Boolean?
        get() = when (body?.userPresence) {
            Vcsec.UserPresence_E.VEHICLE_USER_PRESENCE_PRESENT -> true
            Vcsec.UserPresence_E.VEHICLE_USER_PRESENCE_NOT_PRESENT -> false
            else -> closures?.takeIf { it.hasIsUserPresent() }?.isUserPresent
        }

    /** True if any of the 4 passenger doors is currently open or ajar. */
    val anyDoorOpen: Boolean?
        get() {
            val cs = body?.closureStatuses
            if (cs != null) {
                val doors = listOf(
                    cs.frontDriverDoor.isOpenish(),
                    cs.frontPassengerDoor.isOpenish(),
                    cs.rearDriverDoor.isOpenish(),
                    cs.rearPassengerDoor.isOpenish()
                )
                if (doors.any { it == true }) return true
                if (doors.any { it == false }) return false
            }
            val c = closures ?: return null
            val hasAny = c.hasDoorOpenDriverFront() || c.hasDoorOpenPassengerFront() ||
                c.hasDoorOpenDriverRear() || c.hasDoorOpenPassengerRear()
            if (!hasAny) return null
            return (c.hasDoorOpenDriverFront() && c.doorOpenDriverFront) ||
                (c.hasDoorOpenPassengerFront() && c.doorOpenPassengerFront) ||
                (c.hasDoorOpenDriverRear() && c.doorOpenDriverRear) ||
                (c.hasDoorOpenPassengerRear() && c.doorOpenPassengerRear)
        }

    /**
     * Usable battery percentage matching Tesla's in-car touchscreen and official Tesla app.
     * Raw `battery_level` includes temperature/buffer offset and is often 1%+ higher than `usable_battery_level`.
     */
    val batteryLevel: Int?
        get() = charge?.takeIf {
            it.hasUsableBatteryLevel() &&
                (it.usableBatteryLevel > 0 || !it.hasBatteryLevel() || it.batteryLevel <= 2)
        }?.usableBatteryLevel
            ?: charge?.takeIf { it.hasBatteryLevel() }?.batteryLevel
    val chargeLimit: Int? get() = optimistic.chargeLimit ?: charge?.takeIf { it.hasChargeLimitSoc() }?.chargeLimitSoc

    /** Rated range in miles, as reported by the car. */
    val rangeMiles: Float? get() = charge?.takeIf { it.hasBatteryRange() }?.batteryRange

    val isCharging: Boolean?
        get() = optimistic.isCharging ?: charge?.takeIf { it.hasChargingState() }?.chargingState?.typeCase?.let {
            it == Vehicle.ChargeState.ChargingState.TypeCase.CHARGING || it == Vehicle.ChargeState.ChargingState.TypeCase.STARTING
        }

    val insideTempCelsius: Float? get() = climate?.takeIf { it.hasInsideTempCelsius() }?.insideTempCelsius
    val outsideTempCelsius: Float? get() = climate?.takeIf { it.hasOutsideTempCelsius() }?.outsideTempCelsius
    val isClimateOn: Boolean? get() = optimistic.isClimateOn ?: climate?.takeIf { it.hasIsClimateOn() }?.isClimateOn
    val driverTempSetting: Float? get() = optimistic.driverTempSetting ?: climate?.takeIf { it.hasDriverTempSetting() }?.driverTempSetting
    val passengerTempSetting: Float? get() = optimistic.driverTempSetting ?: climate?.takeIf { it.hasPassengerTempSetting() }?.passengerTempSetting
    val isFrontDefrosterOn: Boolean? get() = optimistic.isFrontDefrosterOn ?: climate?.takeIf { it.hasIsFrontDefrosterOn() }?.isFrontDefrosterOn
    val isBioweaponOn: Boolean? get() = optimistic.isBioweaponOn ?: climate?.takeIf { it.hasBioweaponModeOn() }?.bioweaponModeOn
    val isSteeringWheelHeaterOn: Boolean? get() = optimistic.isSteeringWheelHeaterOn ?: climate?.takeIf { it.hasSteeringWheelHeater() }?.steeringWheelHeater
    val climateKeeperType: Vehicle.ClimateState.ClimateKeeperMode.TypeCase?
        get() = optimistic.climateKeeperMode ?: climate?.takeIf { it.hasClimateKeeperMode() }?.climateKeeperMode?.typeCase

    fun seatHeaterLevel(seat: String): Int {
        optimistic.seatHeaterLevels[seat]?.let { return it }
        val c = climate ?: return 0
        return when (seat) {
            "front-left" -> c.takeIf { it.hasSeatHeaterLeft() }?.seatHeaterLeft ?: 0
            "front-right" -> c.takeIf { it.hasSeatHeaterRight() }?.seatHeaterRight ?: 0
            "2nd-row-left" -> c.takeIf { it.hasSeatHeaterRearLeft() }?.seatHeaterRearLeft ?: 0
            "2nd-row-center" -> c.takeIf { it.hasSeatHeaterRearCenter() }?.seatHeaterRearCenter ?: 0
            "2nd-row-right" -> c.takeIf { it.hasSeatHeaterRearRight() }?.seatHeaterRearRight ?: 0
            else -> 0
        }
    }

    val isFrunkOpen: Boolean?
        get() = optimistic.isFrunkOpen
            ?: body?.closureStatuses?.frontTrunk?.let { it.isOpenish() }
            ?: closures?.takeIf { it.hasDoorOpenTrunkFront() }?.doorOpenTrunkFront

    val isTrunkOpen: Boolean?
        get() = optimistic.isTrunkOpen
            ?: body?.closureStatuses?.rearTrunk?.let { it.isOpenish() }
            ?: closures?.takeIf { it.hasDoorOpenTrunkRear() }?.doorOpenTrunkRear

    val isChargePortOpen: Boolean?
        get() = optimistic.isChargePortOpen
            ?: body?.closureStatuses?.chargePort?.let { it.isOpenish() }
            ?: charge?.takeIf { it.hasChargePortDoorOpen() }?.chargePortDoorOpen

    val isTonneauOpen: Boolean? get() = body?.closureStatuses?.tonneau?.let { it.isOpenish() }

    val areWindowsOpen: Boolean?
        get() = optimistic.areWindowsOpen ?: closures?.let {
            (it.hasWindowOpenDriverFront() && it.windowOpenDriverFront) ||
                (it.hasWindowOpenPassengerFront() && it.windowOpenPassengerFront) ||
                (it.hasWindowOpenDriverRear() && it.windowOpenDriverRear) ||
                (it.hasWindowOpenPassengerRear() && it.windowOpenPassengerRear)
        }

    val isSentryOn: Boolean?
        get() = optimistic.isSentryOn ?: closures?.takeIf { it.hasSentryModeState() }?.sentryModeState?.typeCase?.let {
            it != Vehicle.ClosuresState.SentryModeState.TypeCase.OFF && it != Vehicle.ClosuresState.SentryModeState.TypeCase.TYPE_NOT_SET
        }

    val isValetOn: Boolean? get() = closures?.takeIf { it.hasValetMode() }?.valetMode

    private fun Vcsec.ClosureState_E.isOpenish(): Boolean? = when (this) {
        Vcsec.ClosureState_E.CLOSURESTATE_CLOSED -> false
        Vcsec.ClosureState_E.CLOSURESTATE_OPEN, Vcsec.ClosureState_E.CLOSURESTATE_AJAR,
        Vcsec.ClosureState_E.CLOSURESTATE_OPENING, Vcsec.ClosureState_E.CLOSURESTATE_FAILED_UNLATCH -> true
        Vcsec.ClosureState_E.CLOSURESTATE_CLOSING -> false
        else -> null
    }
}
