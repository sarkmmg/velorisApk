package com.teslakey.companion.ble

import java.util.Locale

enum class ProximityAction {
    NONE,
    LOCK_WALK_AWAY,
    UNLOCK_APPROACH,
    ENABLE_KEYLESS_DRIVE
}

enum class ProximityStatusCode {
    DISCONNECTED,
    MONITORING,
    WALK_AWAY_ARMED,
    APPROACHING_SILENT,
    UNLOCKING_CLOSE_RANGE,
    LOCKING_WALK_AWAY,
    ENABLING_DRIVE,
    DRIVE_READY
}

enum class LockSoundEvent {
    MANUAL_LOCK,
    MANUAL_UNLOCK,
    WALK_AWAY_LOCK,
    APPROACH_UNLOCK_SILENT,
    DOOR_OPEN_AFTER_APPROACH
}

data class ProximityInput(
    val connected: Boolean,
    val rssiDbm: Int?,
    val isLocked: Boolean?,
    val anyDoorOpen: Boolean?,
    val userPresentInCar: Boolean?,
    val isDriving: Boolean,
    val isRemoteStartActive: Boolean,
    val nowMs: Long
)

data class ProximityDecision(
    val action: ProximityAction = ProximityAction.NONE,
    val playDoorOpenChime: Boolean = false,
    val smoothedRssi: Int? = null,
    val status: ProximityStatusCode = ProximityStatusCode.MONITORING,
    val walkAwayArmed: Boolean = false
)

/**
 * Pure deterministic Phone Key proximity state machine (Walk-Away Auto-Lock, Silent Approach,
 * Close-Range Unlock, Door-Open Chime gating, and Auto Keyless Drive via RKE_ACTION_REMOTE_DRIVE).
 * Contains zero Android framework dependencies so every transition can be unit-tested cleanly.
 */
class ProximityPhoneKeyEngine(
    private val walkAwayRssiThreshold: Int = DEFAULT_WALK_AWAY_RSSI_DBM,
    private val approachUnlockRssiThreshold: Int = DEFAULT_APPROACH_UNLOCK_RSSI_DBM,
    private val cabinDriveRssiThreshold: Int = DEFAULT_CABIN_DRIVE_RSSI_DBM,
    private val consecutiveTicksRequired: Int = DEFAULT_CONSECUTIVE_TICKS,
    private val lockCooldownMs: Long = DEFAULT_LOCK_COOLDOWN_MS,
    private val unlockCooldownMs: Long = DEFAULT_UNLOCK_COOLDOWN_MS,
    private val driveCooldownMs: Long = DEFAULT_DRIVE_COOLDOWN_MS,
    private val pendingAutoDriveWindowMs: Long = DEFAULT_PENDING_AUTO_DRIVE_WINDOW_MS,
    private val doorOpenChimeWindowMs: Long = DEFAULT_DOOR_OPEN_CHIME_WINDOW_MS
) {
    private val rssiWindow = ArrayDeque<Int>(RSSI_WINDOW_SIZE)
    private var lastRssiSampleMs: Long = Long.MIN_VALUE / 4
    private var farStreak: Int = 0
    private var nearStreak: Int = 0
    private var hasWalkedAway: Boolean = false
    private var wasConnected: Boolean = false
    private var prevAnyDoorOpen: Boolean? = null
    private var prevUserPresent: Boolean? = null
    private var lastAutoLockMs: Long = Long.MIN_VALUE / 4
    private var lastAutoUnlockMs: Long = Long.MIN_VALUE / 4
    private var lastAutoDriveMs: Long = Long.MIN_VALUE / 4
    private var pendingAutoDriveUntilMs: Long = 0L
    private var awaitingDoorOpenChimeUntilMs: Long = 0L

    @Synchronized
    fun reset() {
        rssiWindow.clear()
        lastRssiSampleMs = Long.MIN_VALUE / 4
        farStreak = 0
        nearStreak = 0
        hasWalkedAway = false
        wasConnected = false
        prevAnyDoorOpen = null
        prevUserPresent = null
        pendingAutoDriveUntilMs = 0L
        awaitingDoorOpenChimeUntilMs = 0L
    }

    /**
     * Notify the engine when a manual lock/unlock command succeeds so proximity logic stays aligned
     * with user intent (e.g., manually locking next to the car should NOT immediately re-unlock it).
     */
    @Synchronized
    fun onManualCommandSucceeded(commandId: String, nowMs: Long) {
        when (commandId) {
            "lock" -> {
                hasWalkedAway = false
                farStreak = 0
                nearStreak = 0
                pendingAutoDriveUntilMs = 0L
                awaitingDoorOpenChimeUntilMs = 0L
                lastAutoLockMs = nowMs
            }
            "unlock" -> {
                hasWalkedAway = false
                farStreak = 0
                nearStreak = 0
                pendingAutoDriveUntilMs = nowMs + pendingAutoDriveWindowMs
                awaitingDoorOpenChimeUntilMs = 0L
                lastAutoUnlockMs = nowMs
            }
            "drive" -> {
                pendingAutoDriveUntilMs = 0L
                lastAutoDriveMs = nowMs
            }
        }
    }

    @Synchronized
    fun evaluate(input: ProximityInput): ProximityDecision {
        if (!input.connected) {
            rssiWindow.clear()
            farStreak = 0
            nearStreak = 0
            // Disconnecting out of BLE range arms approach unlock when the driver returns
            if (wasConnected || input.isLocked == true) {
                hasWalkedAway = true
            }
            wasConnected = false
            prevAnyDoorOpen = input.anyDoorOpen
            prevUserPresent = input.userPresentInCar
            return ProximityDecision(
                action = ProximityAction.NONE,
                playDoorOpenChime = false,
                smoothedRssi = null,
                status = if (hasWalkedAway) ProximityStatusCode.WALK_AWAY_ARMED else ProximityStatusCode.DISCONNECTED,
                walkAwayArmed = hasWalkedAway
            )
        }

        // Returning from a disconnected state while the car is locked arms close-range approach unlock
        if (!wasConnected && input.isLocked == true) {
            hasWalkedAway = true
        }
        wasConnected = true

        val smoothed = updateSmoothedRssi(input.rssiDbm, input.nowMs)
        val doorJustOpened = input.anyDoorOpen == true && prevAnyDoorOpen != true
        val userJustBecamePresent = input.userPresentInCar == true && prevUserPresent != true
        prevAnyDoorOpen = input.anyDoorOpen
        prevUserPresent = input.userPresentInCar

        // Track consecutive far / close streaks
        if (smoothed != null) {
            if (smoothed <= walkAwayRssiThreshold) {
                farStreak++
                nearStreak = 0
            } else if (smoothed >= approachUnlockRssiThreshold) {
                nearStreak++
                farStreak = 0
            } else {
                // Mid-range hysteresis zone: reset both streaks cleanly
                farStreak = 0
                nearStreak = 0
            }
        }

        val isStartedOrDriving = input.isDriving || input.isRemoteStartActive

        // Door-open confirmation chime right after silent approach unlock (only if car not started)
        var playDoorOpenChime = false
        if (doorJustOpened && input.nowMs <= awaitingDoorOpenChimeUntilMs) {
            awaitingDoorOpenChimeUntilMs = 0L
            if (shouldPlayLockUnlockSound(LockSoundEvent.DOOR_OPEN_AFTER_APPROACH, isStartedOrDriving)) {
                playDoorOpenChime = true
            }
        } else if (input.nowMs > awaitingDoorOpenChimeUntilMs) {
            awaitingDoorOpenChimeUntilMs = 0L
        }

        // 1. Walk-Away Arm when car is already locked and phone moves out of close range
        if (input.isLocked == true && farStreak >= consecutiveTicksRequired) {
            hasWalkedAway = true
        }

        // 2. Walk-Away Auto-Lock: unlocked, all doors closed, nobody inside, parked, phone moved away
        val canWalkAwayLock = input.isLocked == false &&
            input.anyDoorOpen != true &&
            input.userPresentInCar != true &&
            !input.isDriving &&
            farStreak >= consecutiveTicksRequired &&
            (input.nowMs - lastAutoLockMs >= lockCooldownMs)
        if (canWalkAwayLock) {
            hasWalkedAway = true
            rssiWindow.clear()
            farStreak = 0
            nearStreak = 0
            pendingAutoDriveUntilMs = 0L
            awaitingDoorOpenChimeUntilMs = 0L
            lastAutoLockMs = input.nowMs
            return ProximityDecision(
                action = ProximityAction.LOCK_WALK_AWAY,
                playDoorOpenChime = false,
                smoothedRssi = smoothed,
                status = ProximityStatusCode.LOCKING_WALK_AWAY,
                walkAwayArmed = true
            )
        }

        // 3. Close-Range Approach Unlock (ONLY after walking away & ONLY right next to the door)
        // Medium range (-81..-65 dBm) stays completely silent so mirrors do not unfold prematurely.
        val canApproachUnlock = hasWalkedAway &&
            input.isLocked == true &&
            !input.isDriving &&
            nearStreak >= consecutiveTicksRequired &&
            (input.nowMs - lastAutoUnlockMs >= unlockCooldownMs)
        if (canApproachUnlock) {
            hasWalkedAway = false
            nearStreak = 0
            farStreak = 0
            lastAutoUnlockMs = input.nowMs
            pendingAutoDriveUntilMs = input.nowMs + pendingAutoDriveWindowMs
            awaitingDoorOpenChimeUntilMs = input.nowMs + doorOpenChimeWindowMs
            return ProximityDecision(
                action = ProximityAction.UNLOCK_APPROACH,
                playDoorOpenChime = false,
                smoothedRssi = smoothed,
                status = ProximityStatusCode.UNLOCKING_CLOSE_RANGE,
                walkAwayArmed = false
            )
        }

        // 4. Auto Keyless Drive (RKE_ACTION_REMOTE_DRIVE): arms 2-minute driving window when the
        // driver enters or opens the door with phone in close range while car is unlocked & parked.
        val insideOrEntering = input.anyDoorOpen == true ||
            input.userPresentInCar == true ||
            (smoothed != null && smoothed >= cabinDriveRssiThreshold)
        val hasPendingApproachDrive = input.nowMs <= pendingAutoDriveUntilMs && insideOrEntering
        val hasDirectEntryDrive = (doorJustOpened || userJustBecamePresent) &&
            (smoothed == null || smoothed >= approachUnlockRssiThreshold - 2)
        val canEnableDrive = input.isLocked == false &&
            !input.isDriving &&
            !input.isRemoteStartActive &&
            (hasPendingApproachDrive || hasDirectEntryDrive) &&
            (input.nowMs - lastAutoDriveMs >= driveCooldownMs)
        if (canEnableDrive) {
            pendingAutoDriveUntilMs = 0L
            lastAutoDriveMs = input.nowMs
            return ProximityDecision(
                action = ProximityAction.ENABLE_KEYLESS_DRIVE,
                playDoorOpenChime = playDoorOpenChime,
                smoothedRssi = smoothed,
                status = ProximityStatusCode.ENABLING_DRIVE,
                walkAwayArmed = false
            )
        }

        val status = when {
            input.isRemoteStartActive || input.isDriving -> ProximityStatusCode.DRIVE_READY
            hasWalkedAway && input.isLocked == true && smoothed != null && smoothed > walkAwayRssiThreshold ->
                ProximityStatusCode.APPROACHING_SILENT
            hasWalkedAway && input.isLocked == true -> ProximityStatusCode.WALK_AWAY_ARMED
            else -> ProximityStatusCode.MONITORING
        }

        return ProximityDecision(
            action = ProximityAction.NONE,
            playDoorOpenChime = playDoorOpenChime,
            smoothedRssi = smoothed,
            status = status,
            walkAwayArmed = hasWalkedAway
        )
    }

    private fun updateSmoothedRssi(sample: Int?, nowMs: Long): Int? {
        if (sample == null || sample == 0 || sample > 0 || sample < -127) {
            return if (nowMs - lastRssiSampleMs > STALE_RSSI_WINDOW_MS) null else currentSmoothedRssi()
        }
        if (nowMs - lastRssiSampleMs > STALE_RSSI_WINDOW_MS) {
            rssiWindow.clear()
        }
        lastRssiSampleMs = nowMs
        if (rssiWindow.size >= RSSI_WINDOW_SIZE) {
            rssiWindow.removeFirst()
        }
        rssiWindow.addLast(sample)
        return currentSmoothedRssi()
    }

    private fun currentSmoothedRssi(): Int? {
        if (rssiWindow.isEmpty()) return null
        val sorted = rssiWindow.sorted()
        return if (sorted.size == 2) {
            (sorted[0] + sorted[1]) / 2
        } else {
            sorted[sorted.size / 2]
        }
    }

    companion object {
        const val RSSI_WINDOW_SIZE = 3
        const val STALE_RSSI_WINDOW_MS = 10_000L
        const val DEFAULT_WALK_AWAY_RSSI_DBM = -82
        const val DEFAULT_APPROACH_UNLOCK_RSSI_DBM = -64
        const val DEFAULT_CABIN_DRIVE_RSSI_DBM = -58
        const val DEFAULT_CONSECUTIVE_TICKS = 2
        const val DEFAULT_LOCK_COOLDOWN_MS = 20_000L
        const val DEFAULT_UNLOCK_COOLDOWN_MS = 15_000L
        const val DEFAULT_DRIVE_COOLDOWN_MS = 60_000L
        const val DEFAULT_PENDING_AUTO_DRIVE_WINDOW_MS = 90_000L
        const val DEFAULT_DOOR_OPEN_CHIME_WINDOW_MS = 45_000L

        /**
         * Returns true when the car is started (remote keyless driving active) or in D/R/N / moving.
         */
        fun isCarStartedOrDriving(
            remoteStartActive: Boolean,
            gear: String?,
            speedKmh: Double?
        ): Boolean {
            if (remoteStartActive) return true
            val normalizedGear = gear?.trim()?.uppercase(Locale.US)
            if (normalizedGear == "D" || normalizedGear == "R" || normalizedGear == "N") return true
            if ((speedKmh ?: 0.0) >= 1.0) return true
            return false
        }

        /**
         * Context-aware lock/unlock chime policy:
         * - ALWAYS silent when the car is started or driving.
         * - ALWAYS silent on passive close-range approach unlock before the door is opened.
         * - Plays confirmation chime on manual lock/unlock (when parked & not started),
         *   walk-away auto-lock, and when opening the door right after approaching.
         */
        fun shouldPlayLockUnlockSound(
            event: LockSoundEvent,
            isCarStartedOrDriving: Boolean
        ): Boolean {
            if (isCarStartedOrDriving) return false
            return when (event) {
                LockSoundEvent.APPROACH_UNLOCK_SILENT -> false
                LockSoundEvent.MANUAL_LOCK,
                LockSoundEvent.MANUAL_UNLOCK,
                LockSoundEvent.WALK_AWAY_LOCK,
                LockSoundEvent.DOOR_OPEN_AFTER_APPROACH -> true
            }
        }
    }
}
