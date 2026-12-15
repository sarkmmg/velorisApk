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
 * Continuously polls `/teslamedia/{userKey}/vehicles/{VIN}/commands.json` every 2 seconds
 * (including from ForegroundService even while BLE is temporarily idle/disconnected).
 * - Deletes any stale (>60s) or legacy (`executed`/`sent`) command entries immediately.
 * - Executes fresh (`<= 60s`) `pending` commands from remote browsers over BLE.
 * - Immediately DELETEs executed commands and re-reads updated BLE telemetry to PATCH Firebase
 *   within 1-2 seconds.
 * - On BLE failure, PATCHes `{ status: "error", error: "..." }` (auto-deleted after 60s).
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

            bleEngine.diagnosticsLog.info(
                "Executing remote browser command ${cmd.id} (${cmd.command} -> BLE ${resolved.commandId} ${resolved.args})"
            )
            val executed = bleEngine.executeCommandAwait(resolved.commandId, resolved.args)
            if (executed) {
                // 1. Delete command node immediately so /commands stays clean
                serverClient.deleteVehicleCommand(userKey, cleanVin, cmd.id)

                // 2. Immediately re-read updated BLE state and PATCH /vehicles/{VIN}/telemetry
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
