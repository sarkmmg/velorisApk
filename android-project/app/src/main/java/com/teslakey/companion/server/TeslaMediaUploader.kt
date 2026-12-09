package com.teslakey.companion.server

import com.teslakey.companion.data.PairStatus
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.telemetry.VehicleTelemetryPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TeslaMediaUploadState(
    val pairStatus: PairStatus = PairStatus.NOT_CONNECTED,
    val pairCode: String = "",
    val uploadEnabled: Boolean = true,
    val isUploading: Boolean = false,
    val lastSuccessEpochMs: Long = 0L,
    val lastError: String? = null
)

/**
 * Conflated latest-snapshot uploader for TeslaMedia.
 * - Retains only the most recent vehicle snapshot on transient failures.
 * - Uses exponential backoff capped at 5 minutes on network errors.
 * - Stops immediately on HTTP 401 and prompts re-pairing ("Pairing expired - scan the QR again").
 */
class TeslaMediaUploader(
    private val prefs: SecurePrefsRepository,
    private val client: TeslaMediaServerClient,
    private val scope: CoroutineScope
) {
    private val initialConfig = prefs.loadBridgeConfig()
    private val _state = MutableStateFlow(
        TeslaMediaUploadState(
            pairStatus = initialConfig.pairStatus,
            pairCode = initialConfig.pairCode,
            uploadEnabled = initialConfig.uploadTelemetryEnabled,
            lastSuccessEpochMs = initialConfig.lastUploadEpochMs,
            lastError = initialConfig.lastUploadError.takeIf { it.isNotBlank() }
        )
    )
    val state: StateFlow<TeslaMediaUploadState> = _state.asStateFlow()

    private val queueLock = Mutex()
    @Volatile
    private var latestPending: VehicleTelemetryPayload? = null
    private var backoffIndex = 0
    private var nextAllowedAttemptMs = 0L
    private var workerJob: Job? = null

    fun refreshFromPrefs() {
        val cfg = prefs.loadBridgeConfig()
        _state.update {
            it.copy(
                pairStatus = cfg.pairStatus,
                pairCode = cfg.pairCode,
                uploadEnabled = cfg.uploadTelemetryEnabled,
                lastSuccessEpochMs = cfg.lastUploadEpochMs,
                lastError = cfg.lastUploadError.takeIf { e -> e.isNotBlank() }
            )
        }
    }

    suspend fun pairWithQrUrl(rawQr: String): PairJoinResult {
        return when (val parsed = TeslaMediaServerClient.parsePairingQrUrl(rawQr)) {
            is QrParseResult.MissingKey, is QrParseResult.Invalid -> {
                PairJoinResult.Error("Scan the QR on the car screen")
            }
            is QrParseResult.Valid -> {
                val cfg = prefs.loadBridgeConfig()
                val deviceId = prefs.getOrCreateDeviceId()
                when (
                    val joined = client.joinPairing(
                        code = parsed.code,
                        key = parsed.key,
                        deviceId = deviceId,
                        serverBaseUrl = cfg.serverBaseUrl,
                        accountEmail = cfg.googleAccountEmail,
                        accountName = cfg.googleAccountName
                    )
                ) {
                    is PairJoinResult.Success -> {
                        prefs.savePairing(
                            code = joined.code,
                            token = joined.token,
                            googleEmail = joined.syncedEmail,
                            googleName = joined.syncedName
                        )
                        backoffIndex = 0
                        nextAllowedAttemptMs = 0L
                        _state.update {
                            it.copy(
                                pairStatus = PairStatus.CONNECTED,
                                pairCode = joined.code,
                                uploadEnabled = true,
                                lastError = null
                            )
                        }
                        if (latestPending != null) {
                            triggerUploadLoop(immediate = true)
                        }
                        joined
                    }
                    is PairJoinResult.Error -> joined
                }
            }
        }
    }

    fun setUploadEnabled(enabled: Boolean) {
        prefs.setUploadTelemetryEnabled(enabled)
        _state.update { it.copy(uploadEnabled = enabled) }
        if (enabled && latestPending != null) {
            triggerUploadLoop(immediate = true)
        }
    }

    fun disconnect() {
        workerJob?.cancel()
        workerJob = null
        latestPending = null
        backoffIndex = 0
        nextAllowedAttemptMs = 0L
        prefs.clearPairing(expired = false, errorMessage = "")
        _state.update {
            it.copy(
                pairStatus = PairStatus.NOT_CONNECTED,
                pairCode = "",
                isUploading = false,
                lastSuccessEpochMs = 0L,
                lastError = null
            )
        }
    }

    fun submitSnapshot(payload: VehicleTelemetryPayload, immediate: Boolean = false) {
        latestPending = payload
        val cfg = prefs.loadBridgeConfig()
        if (cfg.pairStatus != PairStatus.CONNECTED || cfg.pairToken.isBlank() || !cfg.uploadTelemetryEnabled) {
            return
        }
        triggerUploadLoop(immediate = immediate)
    }

    fun sendNow(fallbackPayload: VehicleTelemetryPayload?) {
        if (fallbackPayload != null) {
            latestPending = fallbackPayload
        }
        backoffIndex = 0
        nextAllowedAttemptMs = 0L
        val cfg = prefs.loadBridgeConfig()
        if (cfg.pairStatus != PairStatus.CONNECTED || cfg.pairToken.isBlank()) {
            return
        }
        if (latestPending == null) return
        triggerUploadLoop(immediate = true)
    }

    fun flushIfPending() {
        if (latestPending != null) {
            triggerUploadLoop(immediate = false)
        }
    }

    private fun triggerUploadLoop(immediate: Boolean) {
        if (immediate) {
            nextAllowedAttemptMs = 0L
        }
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            while (true) {
                val cfg = prefs.loadBridgeConfig()
                if (cfg.pairStatus != PairStatus.CONNECTED ||
                    cfg.pairToken.isBlank() ||
                    !cfg.uploadTelemetryEnabled
                ) {
                    break
                }

                val now = System.currentTimeMillis()
                if (now < nextAllowedAttemptMs) {
                    delay((nextAllowedAttemptMs - now).coerceAtMost(MAX_BACKOFF_MS))
                    continue
                }

                val snapshot = queueLock.withLock {
                    latestPending.also { latestPending = null }
                } ?: break

                _state.update { it.copy(isUploading = true) }
                val res = client.uploadVehicleTelemetry(
                    code = cfg.pairCode,
                    token = cfg.pairToken,
                    payload = snapshot,
                    serverBaseUrl = cfg.serverBaseUrl
                )
                _state.update { it.copy(isUploading = false) }

                when (res) {
                    is VehicleUploadResult.Success -> {
                        val okAt = System.currentTimeMillis()
                        backoffIndex = 0
                        nextAllowedAttemptMs = 0L
                        prefs.recordUploadSuccess(okAt)
                        _state.update {
                            it.copy(
                                pairStatus = PairStatus.CONNECTED,
                                lastSuccessEpochMs = okAt,
                                lastError = null
                            )
                        }
                    }
                    is VehicleUploadResult.Unauthorized -> {
                        // Stop uploading immediately on 401 until re-paired
                        queueLock.withLock { latestPending = null }
                        prefs.recordUploadError(res.message, expired = true)
                        _state.update {
                            it.copy(
                                pairStatus = PairStatus.EXPIRED,
                                lastError = res.message
                            )
                        }
                        break
                    }
                    is VehicleUploadResult.BadRequest -> {
                        prefs.recordUploadError(res.message, expired = false)
                        _state.update { it.copy(lastError = res.message) }
                    }
                    is VehicleUploadResult.NetworkError -> {
                        // Keep only the latest snapshot (if a newer arrived during upload, keep it; else restore this one)
                        queueLock.withLock {
                            if (latestPending == null) {
                                latestPending = snapshot
                            }
                        }
                        val delayMs = BACKOFF_STEPS_MS[backoffIndex.coerceAtMost(BACKOFF_STEPS_MS.lastIndex)]
                        backoffIndex = (backoffIndex + 1).coerceAtMost(BACKOFF_STEPS_MS.lastIndex)
                        nextAllowedAttemptMs = System.currentTimeMillis() + delayMs
                        prefs.recordUploadError(res.message, expired = false)
                        _state.update { it.copy(lastError = res.message) }
                    }
                }
            }
        }
    }

    companion object {
        private val BACKOFF_STEPS_MS = longArrayOf(
            5_000L,
            15_000L,
            30_000L,
            60_000L,
            120_000L,
            300_000L // max 5 minutes
        )
        private const val MAX_BACKOFF_MS = 300_000L
    }
}
