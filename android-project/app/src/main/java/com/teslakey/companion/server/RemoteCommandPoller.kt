package com.teslakey.companion.server

import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Continuously polls `/teslamedia/{userKey}/vehicles/{VIN}/commands.json` and
 * `/teslamedia/{userKey}/telemetryRequest.json` every 2 seconds (including from
 * ForegroundService even while BLE is disconnected in Car Gateway Mode).
 *
 * - Normal mode: executes fresh (`<= 60s`) pending commands over BLE, deletes them,
 *   and PATCHes updated telemetry to Firebase.
 * - Car Gateway Mode (`isCarGatewayMode = true`): connects BLE on-demand, executes the
 *   command (or `refresh_telemetry` / `telemetryRequest`), reads full telemetry, writes
 *   to Firebase, deletes the handled command/request, and automatically disconnects BLE
 *   GATT after 5 seconds so Tesla Walk-Away Door Lock stays protected.
 */
class RemoteCommandPoller(
    private val prefs: SecurePrefsRepository,
    private val serverClient: TeslaMediaServerClient,
    private val bleEngine: TeslaBleEngine,
    private val uploader: TeslaMediaUploader,
    private val scope: CoroutineScope
) {
    private var pollJob: Job? = null
    private val processedCommandIds = LinkedHashSet<String>()
    private var lastHandledTelemetryRequestAt: Long = 0L

    fun start() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (currentCoroutineContext().isActive) {
                try {
                    pollOnce()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun pollOnce() {
        val cfg = prefs.loadBridgeConfig()
        val userKey = cfg.userKey.trim()
        val rawVin = cfg.vin.ifBlank { bleEngine.bleTelemetry.value?.vin.orEmpty() }
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(rawVin)
        if (userKey.isEmpty() || !SecurePrefsRepository.isAllowedLiveVin(cleanVin)) return

        val now = System.currentTimeMillis()
        val isGatewayMode = cfg.isCarGatewayMode

        // 1. Check /teslamedia/{userKey}/telemetryRequest.json
        val telReq = serverClient.fetchTelemetryRequest(userKey)
        if (telReq != null) {
            val isFresh = CarGatewayManager.isTelemetryRequestFresh(telReq.requestedAt, now)
            val matchesVin = telReq.vin.isBlank() || telReq.vin.equals(cleanVin, ignoreCase = true)
            if (!isFresh) {
                serverClient.deleteTelemetryRequest(userKey)
            } else if (matchesVin && telReq.requestedAt != lastHandledTelemetryRequestAt) {
                lastHandledTelemetryRequestAt = telReq.requestedAt
                serverClient.deleteTelemetryRequest(userKey)
                handleTelemetryRequest(userKey, cleanVin, isGatewayMode)
            }
        }

        // 2. Check /teslamedia/{userKey}/vehicles/{VIN}/commands.json
        val parsed = serverClient.fetchVehicleCommands(
            userKey = userKey,
            vin = cleanVin,
            nowEpochMs = now
        )

        // Immediately clean up expired (>60s) or legacy executed/sent nodes so /commands stays empty
        for (staleId in parsed.staleOrExpiredIds) {
            serverClient.deleteVehicleCommand(userKey, cleanVin, staleId)
        }

        if (parsed.pendingFresh.isEmpty()) return

        for (cmd in parsed.pendingFresh) {
            if (!markSeenIfNew(cmd.id)) continue

            if (!bleEngine.bleEnabled.value) {
                serverClient.markVehicleCommandError(
                    userKey = userKey,
                    vin = cleanVin,
                    commandId = cmd.id,
                    errorMessage = "BLE is turned off in S3XY Drive",
                    updatedAt = System.currentTimeMillis()
                )
                continue
            }

            if (isGatewayMode) {
                handleGatewayCommand(userKey, cleanVin, cmd)
                continue
            }

            // Standard persistent-BLE mode
            if (cmd.command.trim().equals("refresh_telemetry", ignoreCase = true)) {
                serverClient.deleteVehicleCommand(userKey, cleanVin, cmd.id)
                handleTelemetryRequest(userKey, cleanVin, isGatewayMode = false)
                continue
            }

            val closure = bleEngine.closureState.value
            val telemetry = bleEngine.bleTelemetry.value
            val snap = bleEngine.controllerState.value.snapshot
            val isLocked = telemetry?.locked ?: snap.isLocked ?: closure.locked
            val isClimateOn = telemetry?.climateOn ?: snap.isClimateOn ?: false
            val isTrunkOpen = telemetry?.trunkOpen ?: snap.isTrunkOpen ?: closure.trunkOpen
            val isChargePortOpen = telemetry?.chargePortOpen ?: snap.isChargePortOpen ?: closure.chargePortOpen
            val isSentryOn = telemetry?.sentry ?: snap.isSentryOn ?: false

            val resolved = TeslaMediaServerClient.resolveRemoteBleCommand(
                remoteCommand = cmd.command,
                isLocked = isLocked,
                isClimateOn = isClimateOn,
                isTrunkOpen = isTrunkOpen,
                isChargePortOpen = isChargePortOpen,
                isSentryOn = isSentryOn
            )
            if (resolved == null) {
                serverClient.deleteVehicleCommand(userKey, cleanVin, cmd.id)
                continue
            }

            bleEngine.diagnosticsLog.info(
                "Executing remote browser command ${cmd.id} (${cmd.command} -> BLE ${resolved.commandId} ${resolved.args})"
            )
            val executed = bleEngine.executeCommandAwait(resolved.commandId, resolved.args)
            if (executed) {
                serverClient.deleteVehicleCommand(userKey, cleanVin, cmd.id)
                val freshPayload = bleEngine.refreshAfterRemoteCommand(resolved.commandId)
                if (freshPayload != null) {
                    uploader.submitSnapshot(freshPayload, immediate = true, fromLiveBle = true)
                }
            } else {
                val errorReason = bleEngine.lastError.value?.takeIf { it.isNotBlank() }
                    ?: "BLE command execution failed"
                serverClient.markVehicleCommandError(
                    userKey = userKey,
                    vin = cleanVin,
                    commandId = cmd.id,
                    errorMessage = errorReason,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }
    }

    private suspend fun handleGatewayCommand(
        userKey: String,
        vin: String,
        cmd: PendingVehicleCommand
    ) {
        bleEngine.diagnosticsLog.info("Car Gateway: executing on-demand command ${cmd.id} (${cmd.command})")
        val result = bleEngine.runOnDemandGatewaySession(
            remoteCommand = cmd.command,
            wakeCar = true,
            disconnectDelayMs = TeslaBleEngine.GATEWAY_DISCONNECT_DELAY_MS
        )
        if (result.telemetry != null) {
            uploader.submitSnapshot(result.telemetry, immediate = true, fromLiveBle = true)
            serverClient.uploadVehicleTelemetry(userKey, vin, result.telemetry)
        }
        if (result.success) {
            serverClient.deleteVehicleCommand(userKey, vin, cmd.id)
        } else {
            serverClient.markVehicleCommandError(
                userKey = userKey,
                vin = vin,
                commandId = cmd.id,
                errorMessage = result.errorMessage ?: "On-demand BLE command failed",
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    private suspend fun handleTelemetryRequest(
        userKey: String,
        vin: String,
        isGatewayMode: Boolean
    ) {
        if (!bleEngine.bleEnabled.value) return
        if (isGatewayMode) {
            val result = bleEngine.runOnDemandGatewaySession(
                remoteCommand = "refresh_telemetry",
                wakeCar = true,
                disconnectDelayMs = TeslaBleEngine.GATEWAY_DISCONNECT_DELAY_MS
            )
            if (result.telemetry != null) {
                uploader.submitSnapshot(result.telemetry, immediate = true, fromLiveBle = true)
                serverClient.uploadVehicleTelemetry(userKey, vin, result.telemetry)
            }
        } else {
            bleEngine.refreshTelemetryNow(wake = true)
            val latest = bleEngine.bleTelemetry.value?.takeIf { bleEngine.hasLiveBleTelemetry.value }
            if (latest != null) {
                uploader.submitSnapshot(latest, immediate = true, fromLiveBle = true)
                serverClient.uploadVehicleTelemetry(userKey, vin, latest)
            }
        }
    }

    @Synchronized
    private fun markSeenIfNew(commandId: String): Boolean {
        if (!processedCommandIds.add(commandId)) return false
        while (processedCommandIds.size > MAX_TRACKED_COMMAND_IDS) {
            val oldest = processedCommandIds.iterator().next()
            processedCommandIds.remove(oldest)
        }
        return true
    }

    companion object {
        const val POLL_INTERVAL_MS = 2_000L
        private const val MAX_TRACKED_COMMAND_IDS = 200
    }
}
