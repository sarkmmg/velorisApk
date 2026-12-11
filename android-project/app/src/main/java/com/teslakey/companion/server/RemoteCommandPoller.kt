package com.teslakey.companion.server

import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Polls `/teslamedia/{userKey}/vehicles/{VIN}/commands.json` every 2 seconds while BLE is connected.
 * Any fresh command (`status == "pending"` and `createdAt` within the last 30 seconds) is executed
 * over BLE and immediately acknowledged via PATCH `{ "status": "executed", "executedAt": now }`.
 */
class RemoteCommandPoller(
    private val prefs: SecurePrefsRepository,
    private val serverClient: TeslaMediaServerClient,
    private val bleEngine: TeslaBleEngine,
    private val scope: CoroutineScope
) {
    private var observeJob: Job? = null
    private val processedCommandIds = LinkedHashSet<String>()

    fun start() {
        if (observeJob?.isActive == true) return
        observeJob = scope.launch {
            bleEngine.connectionState.collectLatest { state ->
                if (state == BleConnectionState.CONNECTED) {
                    while (currentCoroutineContext().isActive) {
                        runCatching { pollOnce() }
                        delay(POLL_INTERVAL_MS)
                    }
                }
            }
        }
    }

    fun stop() {
        observeJob?.cancel()
        observeJob = null
    }

    private suspend fun pollOnce() {
        if (bleEngine.connectionState.value != BleConnectionState.CONNECTED) return

        val cfg = prefs.loadBridgeConfig()
        val userKey = cfg.userKey.trim()
        val rawVin = cfg.vin.ifBlank { bleEngine.bleTelemetry.value?.vin.orEmpty() }
        val cleanVin = SecurePrefsRepository.sanitizeVinKey(rawVin)
        if (userKey.isEmpty() || cleanVin.isEmpty()) return

        val pendingCommands = serverClient.fetchPendingVehicleCommands(
            userKey = userKey,
            vin = cleanVin,
            nowEpochMs = System.currentTimeMillis()
        )
        if (pendingCommands.isEmpty()) return

        for (cmd in pendingCommands) {
            if (bleEngine.connectionState.value != BleConnectionState.CONNECTED) break
            if (!markSeenIfNew(cmd.id)) continue

            val closure = bleEngine.closureState.value
            val telemetry = bleEngine.bleTelemetry.value
            val isLocked = telemetry?.locked ?: closure.locked
            val isClimateOn = telemetry?.climateOn ?: false
            val isTrunkOpen = telemetry?.trunkOpen ?: closure.trunkOpen
            val isChargePortOpen = telemetry?.chargePortOpen ?: closure.chargePortOpen

            val bleCommandId = TeslaMediaServerClient.resolveRemoteBleCommandId(
                remoteCommand = cmd.command,
                isLocked = isLocked,
                isClimateOn = isClimateOn,
                isTrunkOpen = isTrunkOpen,
                isChargePortOpen = isChargePortOpen
            ) ?: continue

            bleEngine.diagnosticsLog.info(
                "Executing remote browser command ${cmd.id} (${cmd.command} -> BLE $bleCommandId)"
            )
            val executed = bleEngine.executeCommandAwait(bleCommandId)
            if (executed) {
                serverClient.markVehicleCommandExecuted(
                    userKey = userKey,
                    vin = cleanVin,
                    commandId = cmd.id,
                    executedAt = System.currentTimeMillis()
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
