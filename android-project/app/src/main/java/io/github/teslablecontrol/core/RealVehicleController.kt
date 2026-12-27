package io.github.teslablecontrol.core

import com.tesla.generated.vcsec.Vcsec
import io.github.teslablecontrol.protocol.Clock
import io.github.teslablecontrol.protocol.Deadline
import io.github.teslablecontrol.protocol.Domain
import io.github.teslablecontrol.protocol.ProtocolConfig
import io.github.teslablecontrol.protocol.ProtocolLog
import io.github.teslablecontrol.protocol.commands.CommandCatalog
import io.github.teslablecontrol.protocol.commands.SessionRequirement
import io.github.teslablecontrol.protocol.crypto.EcdhKey
import io.github.teslablecontrol.protocol.toHex
import io.github.teslablecontrol.protocol.transport.Transport
import io.github.teslablecontrol.protocol.vehicle.CommandResult
import io.github.teslablecontrol.protocol.vehicle.StateCategory
import io.github.teslablecontrol.protocol.vehicle.VehicleClient
import io.github.teslablecontrol.protocol.vehicle.VehicleRequest
import io.github.teslablecontrol.protocol.vehicle.VehicleRequests
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

data class ControllerConfig(
    val handshakeTimeout: Duration = 15.seconds,
    val commandTimeout: Duration = 10.seconds,
    val wakeTimeout: Duration = 30.seconds,
    val wakePollInterval: Duration = 1.seconds,
    /** A fresh "awake" reading is trusted this long before checking again. */
    val awakeTrust: Duration = 30.seconds,
    /** Wake a sleeping car for infotainment commands. */
    val autoWake: () -> Boolean = { true },
    /** Re-read related state this long after a command succeeds (cars apply changes asynchronously). */
    val followUpDelay: Duration = 700.milliseconds,
    /**
     * Further reads after commands that move something (trunks, windows, locks…), which take seconds
     * to finish; without them the screen would keep showing the state from just after the command.
     */
    val movingFollowUps: List<Duration> = listOf(2.seconds, 4.seconds, 7.seconds, 12.seconds),
    /** Short timeout for passive background category reads so slow categories never stall commands. */
    val backgroundCategoryTimeout: Duration = 3500.milliseconds,
    /** Disable built-in follow-up loop when the caller runs its own targeted confirmation watchdog. */
    val enableFollowUps: Boolean = true,
    val protocol: ProtocolConfig = ProtocolConfig(),
)

/**
 * Controls one vehicle over a real link. Every operation takes the same lock, so commands, state
 * reads and connection changes never interleave; VCSEC in particular can't handle concurrent requests.
 */
class RealVehicleController(
    override val vin: String,
    private val linkFactory: LinkFactory,
    private val keyProvider: () -> EcdhKey?,
    private val sessionStore: SessionStore,
    private val scope: CoroutineScope,
    private val config: ControllerConfig = ControllerConfig(),
    private val clock: Clock = Clock.SYSTEM,
    private val log: ProtocolLog = ProtocolLog.NONE,
) : VehicleController {
    private val mutex = Mutex()
    private val urgentCommandCount = AtomicInteger(0)
    @Volatile
    private var followUpJob: Job? = null
    private val _state = MutableStateFlow(ControllerState())
    override val state: StateFlow<ControllerState> = _state.asStateFlow()

    private val linkLock = Any()
    private var client: VehicleClient? = null
    private var clientJob: Job? = null

    fun hasUrgentCommandPending(): Boolean = urgentCommandCount.get() > 0

    /** Reads the live BLE radio RSSI (dBm) on the active GATT link if connected. */
    suspend fun readRemoteRssi(): Int? {
        val current = synchronized(linkLock) { client } ?: return null
        return if (current.isConnected) current.readRemoteRssi() else null
    }

    override suspend fun execute(commandId: String, args: Map<String, String>): CommandOutcome {
        val spec = CommandCatalog.find(commandId)
            ?: return CommandOutcome.Failure(FailureKind.INVALID_INPUT, "unknown command $commandId")
        val request = try {
            spec.build(args)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return e.toFailure()
        }
        followUpJob?.cancel()
        urgentCommandCount.incrementAndGet()
        val outcome = try {
            // Execute VCSEC / urgent signing and GATT writes on the dedicated high-priority thread
            withContext(vcsecPriorityDispatcher) {
                var attemptOutcome = withVehicle(commandId) { c ->
                    prepare(c, spec.requirement, commandId)
                    setActivity(commandId, Stage.SENDING)
                    c.execute(request, config.commandTimeout).also { record(request, it) }
                }
                if (attemptOutcome is CommandOutcome.Failure && !attemptOutcome.mayHaveSucceeded && isTransientLinkDrop(attemptOutcome)) {
                    log.log(ProtocolLog.Level.WARN, "Command $commandId hit ${attemptOutcome.kind} (${attemptOutcome.message}); resetting BLE link and retrying once")
                    disconnect()
                    delay(200.milliseconds)
                    attemptOutcome = withVehicle(commandId) { c ->
                        prepare(c, spec.requirement, commandId)
                        setActivity(commandId, Stage.SENDING)
                        c.execute(request, config.commandTimeout).also { record(request, it) }
                    }
                }
                attemptOutcome
            }
        } finally {
            urgentCommandCount.decrementAndGet()
        }
        _state.update { it.copy(lastFailure = outcome as? CommandOutcome.Failure) }
        if (outcome is CommandOutcome.Success && config.enableFollowUps) scheduleFollowUp(commandId)
        return outcome
    }

    /**
     * Ensures the VCSEC session (shared secret + monotonic counter) is warm in RAM immediately after
     * a persistent BLE link connects so door-handle unlock or brake-pedal drive auth fires in <300ms.
     */
    suspend fun warmVcsecSession(): Boolean = withContext(vcsecPriorityDispatcher) {
        val current = synchronized(linkLock) { client }
        if (current == null || !current.isConnected || keyProvider() == null) return@withContext false
        if (current.hasSession(Domain.VCSEC)) {
            markPaired(true)
            return@withContext true
        }
        val outcome = withVehicle("vcsec-warmup") { c ->
            ensureSession(c, Domain.VCSEC, "vcsec-warmup")
            CommandResult.Done
        }
        outcome is CommandOutcome.Success
    }

    override suspend fun refresh(categories: Collection<StateCategory>, wake: Boolean): CommandOutcome =
        refresh(categories, wake, background = false)

    /**
     * Reads [categories] over BLE. When [background] is true, acquires the BLE mutex ONE category at
     * a time, uses [ControllerConfig.backgroundCategoryTimeout], and yields immediately if a user
     * command is queued so controls execute without waiting behind multi-category telemetry polls.
     */
    suspend fun refresh(
        categories: Collection<StateCategory>,
        wake: Boolean,
        background: Boolean
    ): CommandOutcome {
        if (!background) {
            var attempt = runForegroundRefresh(categories, wake)
            if (attempt is CommandOutcome.Failure && isTransientLinkDrop(attempt)) {
                log.log(ProtocolLog.Level.WARN, "Refresh hit ${attempt.kind} (${attempt.message}); resetting GATT (400ms) and retrying once")
                disconnect()
                delay(400.milliseconds)
                attempt = runForegroundRefresh(categories, wake)
            }
            return attempt
        }

        // Background mode: release mutex between every single category so user commands cut straight to front
        if (urgentCommandCount.get() > 0) return CommandOutcome.Success(CommandResult.Done)
        var prepOutcome = withVehicle("refresh") { c ->
            ensureSession(c, Domain.VCSEC, "refresh")
            ensureAwake(c, "refresh", wake)
            ensureSession(c, Domain.INFOTAINMENT, "refresh")
            CommandResult.Done
        }
        if (prepOutcome is CommandOutcome.Failure && isTransientLinkDrop(prepOutcome) && urgentCommandCount.get() == 0) {
            log.log(ProtocolLog.Level.WARN, "Background refresh prep hit ${prepOutcome.kind}; resetting GATT (400ms) and retrying once")
            disconnect()
            delay(400.milliseconds)
            prepOutcome = withVehicle("refresh") { c ->
                ensureSession(c, Domain.VCSEC, "refresh")
                ensureAwake(c, "refresh", wake)
                ensureSession(c, Domain.INFOTAINMENT, "refresh")
                CommandResult.Done
            }
        }
        if (prepOutcome is CommandOutcome.Failure) return prepOutcome

        var firstSuccess = false
        var lastFailure: CommandOutcome.Failure? = null
        for (category in categories) {
            if (urgentCommandCount.get() > 0) break
            var catOutcome = withVehicle("refresh") { c ->
                if (urgentCommandCount.get() > 0) return@withVehicle CommandResult.Done
                setActivity("refresh", Stage.REFRESHING)
                val request = VehicleRequests.getState(category)
                record(request, c.execute(request, config.backgroundCategoryTimeout))
                CommandResult.Done
            }
            if (catOutcome is CommandOutcome.Failure && isTransientLinkDrop(catOutcome) && urgentCommandCount.get() == 0) {
                log.log(ProtocolLog.Level.WARN, "Background ${category.name} hit ${catOutcome.kind}; resetting GATT (400ms) and retrying once")
                disconnect()
                delay(400.milliseconds)
                catOutcome = withVehicle("refresh") { c ->
                    if (urgentCommandCount.get() > 0) return@withVehicle CommandResult.Done
                    ensureSession(c, Domain.VCSEC, "refresh")
                    ensureAwake(c, "refresh", wake)
                    ensureSession(c, Domain.INFOTAINMENT, "refresh")
                    setActivity("refresh", Stage.REFRESHING)
                    val request = VehicleRequests.getState(category)
                    record(request, c.execute(request, config.backgroundCategoryTimeout))
                    CommandResult.Done
                }
            }
            when (catOutcome) {
                is CommandOutcome.Success -> firstSuccess = true
                is CommandOutcome.Failure -> {
                    if (catOutcome.kind == FailureKind.NOT_PAIRED ||
                        catOutcome.kind == FailureKind.CONNECTION_LOST ||
                        catOutcome.kind == FailureKind.ASLEEP
                    ) {
                        return catOutcome
                    }
                    log.log(ProtocolLog.Level.WARN, "Skipping background ${category.name} (${catOutcome.kind}): ${catOutcome.message}")
                    lastFailure = catOutcome
                }
            }
        }
        return if (!firstSuccess && lastFailure != null) lastFailure else CommandOutcome.Success(CommandResult.Done)
    }

    private suspend fun runForegroundRefresh(
        categories: Collection<StateCategory>,
        wake: Boolean
    ): CommandOutcome = withVehicle("refresh") { c ->
        ensureSession(c, Domain.VCSEC, "refresh")
        ensureAwake(c, "refresh", wake)
        ensureSession(c, Domain.INFOTAINMENT, "refresh")
        setActivity("refresh", Stage.REFRESHING)
        var firstSuccess = false
        var lastNonFatal: Throwable? = null
        for (category in categories) {
            if (urgentCommandCount.get() > 0) break
            val request = VehicleRequests.getState(category)
            try {
                record(request, c.execute(request, config.commandTimeout))
                firstSuccess = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val failure = e.toFailure()
                if (failure.kind == FailureKind.NOT_PAIRED ||
                    failure.kind == FailureKind.CONNECTION_LOST ||
                    failure.kind == FailureKind.ASLEEP
                ) {
                    throw e
                }
                log.log(ProtocolLog.Level.WARN, "Skipping ${category.name} refresh (${failure.kind}): ${failure.message}")
                lastNonFatal = e
            }
        }
        if (!firstSuccess && lastNonFatal != null) {
            throw lastNonFatal
        }
        CommandResult.Done
    }

    override suspend fun refreshBodyState(): CommandOutcome = refreshBodyState(background = false)

    suspend fun refreshBodyState(background: Boolean): CommandOutcome {
        if (background && urgentCommandCount.get() > 0) return CommandOutcome.Success(CommandResult.Done)
        var outcome = withVehicle("body-controller-state") { c ->
            CommandResult.BodyStatus(readBody(c))
        }
        if (outcome is CommandOutcome.Failure && isTransientLinkDrop(outcome) && (!background || urgentCommandCount.get() == 0)) {
            log.log(ProtocolLog.Level.WARN, "Body state read hit ${outcome.kind} (${outcome.message}); resetting GATT (400ms) and retrying once")
            disconnect()
            delay(400.milliseconds)
            outcome = withVehicle("body-controller-state") { c ->
                CommandResult.BodyStatus(readBody(c))
            }
        }
        return outcome
    }

    private fun isTransientLinkDrop(failure: CommandOutcome.Failure): Boolean =
        failure.kind == FailureKind.CONNECTION_LOST ||
            failure.kind == FailureKind.CONNECTION_FAILED ||
            failure.message.contains("busy", ignoreCase = true) ||
            failure.message.contains("lost before it answered", ignoreCase = true) ||
            failure.message.contains("link closed", ignoreCase = true)

    override suspend fun requestPairing(role: String): CommandOutcome {
        val key = keyProvider() ?: return CommandOutcome.Failure(FailureKind.NOT_PAIRED, "no key on this phone")
        val request = try {
            CommandCatalog["add-key-request"].build(
                mapOf("PUBLIC_KEY" to key.publicKey.toHex(), "ROLE" to role, "FORM_FACTOR" to "android_device"),
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return e.toFailure()
        }
        return withVehicle("add-key-request") { c -> c.execute(request, config.commandTimeout) }
    }

    override suspend fun checkPaired(): Boolean? {
        val key = keyProvider() ?: return false
        val outcome = withVehicle("session-info") { c ->
            c.execute(VehicleRequests.sessionInfo(key.publicKey, Domain.VCSEC), config.commandTimeout)
        }
        return when {
            outcome is CommandOutcome.Success -> true.also { markPaired(true) }
            outcome is CommandOutcome.Failure && outcome.kind == FailureKind.NOT_PAIRED -> false
            else -> null
        }
    }

    override suspend fun connect(): CommandOutcome = withVehicle("connect") { c ->
        CommandResult.BodyStatus(readBody(c))
    }

    override fun disconnect() {
        val (closing, job) = synchronized(linkLock) {
            (client to clientJob).also {
                client = null
                clientJob = null
            }
        }
        closing?.disconnect()
        job?.cancel()
        _state.update { it.copy(link = LinkStatus.DISCONNECTED) }
    }

    override fun resetKey() {
        disconnect()
        sessionStore.clear(vin)
        _state.update { it.copy(keyPaired = null) }
    }

    private fun EcdhKey?.sameAs(other: EcdhKey?): Boolean = when {
        this == null || other == null -> this == null && other == null
        else -> this === other || publicKey.contentEquals(other.publicKey)
    }

    override suspend fun awaitDisconnected() {
        synchronized(linkLock) { client }?.awaitDisconnected()
    }

    /** Runs [block] with a connected client under the controller lock and maps failures. */
    private suspend fun withVehicle(label: String, block: suspend (VehicleClient) -> CommandResult): CommandOutcome =
        mutex.withLock {
            try {
                val c = ensureConnected(label)
                val result = block(c)
                persist(c)
                CommandOutcome.Success(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                handleFailure(e)
            } finally {
                _state.update { it.copy(activity = null) }
            }
        }

    private fun handleFailure(error: Throwable): CommandOutcome.Failure {
        val failure = error.toFailure()
        log.log(ProtocolLog.Level.WARN, "Command failed (${failure.kind}): ${failure.message}")
        when (failure.kind) {
            FailureKind.NOT_PAIRED -> {
                markPaired(false)
                sessionStore.clear(vin)
            }
            FailureKind.CONNECTION_LOST, FailureKind.CONNECTION_FAILED -> disconnect()
            // The car may have fallen asleep; check again before the next infotainment command.
            FailureKind.TIMEOUT, FailureKind.ASLEEP -> _state.update {
                it.copy(snapshot = it.snapshot.copy(bodyUpdatedAtMillis = null))
            }
            else -> {
                if (failure.message.contains("busy", ignoreCase = true) ||
                    failure.message.contains("link closed", ignoreCase = true)
                ) {
                    disconnect()
                }
            }
        }
        return failure
    }

    override suspend fun attach(transport: Transport): Boolean = mutex.withLock {
        val current = synchronized(linkLock) { client }
        if (current != null && current.isConnected) {
            transport.close()
            return@withLock false
        }
        install(transport)
        true
    }

    private suspend fun ensureConnected(label: String): VehicleClient {
        // A link opened with a different key (or none) can't authenticate as the current one.
        synchronized(linkLock) { client }?.let { if (it.isConnected && it.privateKey.sameAs(keyProvider())) return it }
        disconnect()
        setActivity(label, Stage.CONNECTING)
        _state.update { it.copy(link = LinkStatus.CONNECTING) }
        val transport = try {
            linkFactory.open(vin)
        } catch (e: Throwable) {
            _state.update { it.copy(link = LinkStatus.DISCONNECTED) }
            if (e is CancellationException) throw e
            throw e
        }
        return install(transport)
    }

    private fun install(transport: Transport): VehicleClient {
        disconnect()
        val key = keyProvider()
        val connected = VehicleClient(vin, transport, key, config.protocol, clock, log)
        val job = SupervisorJob(scope.coroutineContext[Job])
        // Dispatch incoming BLE frames and VCSEC session replies on the dedicated high-priority thread
        val clientScope = CoroutineScope(vcsecPriorityDispatcher + job)
        connected.connect(clientScope)
        if (key != null) {
            val cached = sessionStore.load(vin)
            if (cached.isNotEmpty()) {
                runCatching { connected.loadSessionCache(cached) }.onFailure {
                    log.log(ProtocolLog.Level.WARN, "Ignoring unusable session cache: ${it.message}")
                    sessionStore.clear(vin)
                }
            }
        }
        synchronized(linkLock) {
            client = connected
            clientJob = job
        }
        _state.update { it.copy(link = LinkStatus.CONNECTED) }
        clientScope.launch {
            connected.awaitDisconnected()
            val wasCurrent = synchronized(linkLock) {
                (client === connected).also { if (it) client = null }
            }
            if (wasCurrent) _state.update { it.copy(link = LinkStatus.DISCONNECTED) }
            job.cancel()
        }
        return connected
    }

    private suspend fun prepare(c: VehicleClient, requirement: SessionRequirement, commandId: String) {
        when (requirement) {
            SessionRequirement.NONE -> Unit
            SessionRequirement.VCSEC -> ensureSession(c, Domain.VCSEC, commandId)
            SessionRequirement.INFOTAINMENT -> {
                // Waking goes through VCSEC, so that session comes first.
                ensureSession(c, Domain.VCSEC, commandId)
                ensureAwake(c, commandId, config.autoWake())
                ensureSession(c, Domain.INFOTAINMENT, commandId)
            }
        }
    }

    private suspend fun ensureSession(c: VehicleClient, domain: Domain, label: String) {
        if (c.hasSession(domain)) return
        setActivity(label, Stage.SECURING)
        c.startSession(domain, config.handshakeTimeout)
        markPaired(true)
        persist(c)
    }

    private suspend fun ensureAwake(c: VehicleClient, label: String, wake: Boolean) {
        val snapshot = _state.value.snapshot
        val checkedAt = snapshot.bodyUpdatedAtMillis
        if (snapshot.isAsleep == false && checkedAt != null && clock.wallMillis() - checkedAt < config.awakeTrust.inWholeMilliseconds) {
            return
        }
        if (readBody(c).vehicleSleepStatus != Vcsec.VehicleSleepStatus_E.VEHICLE_SLEEP_STATUS_ASLEEP) return
        if (!wake) throw AsleepException("the car is asleep")
        setActivity(label, Stage.WAKING)
        c.execute(VehicleRequests.wakeUp(), config.commandTimeout)
        val deadline = Deadline.after(config.wakeTimeout, clock)
        while (true) {
            delay(config.wakePollInterval)
            if (readBody(c).vehicleSleepStatus != Vcsec.VehicleSleepStatus_E.VEHICLE_SLEEP_STATUS_ASLEEP) return
            if (deadline.isExpired) throw AsleepException("the car didn't wake up in time")
        }
    }

    private suspend fun readBody(c: VehicleClient): Vcsec.VehicleStatus {
        val result = c.execute(VehicleRequest.BodyControllerState, config.commandTimeout) as CommandResult.BodyStatus
        val status = result.status
        val before = _state.value.snapshot.body
        if (before == null || before.vehicleLockState != status.vehicleLockState || before.vehicleSleepStatus != status.vehicleSleepStatus) {
            // What the car itself says, for checking the status line against reality.
            log.log(ProtocolLog.Level.INFO, "Car reports ${status.vehicleLockState.name.lowercase()}, ${status.vehicleSleepStatus.name.lowercase()}")
        }
        _state.update { it.copy(snapshot = it.snapshot.withBody(status, clock.wallMillis())) }
        return status
    }

    private fun record(request: VehicleRequest, result: CommandResult) {
        when {
            result is CommandResult.BodyStatus ->
                _state.update { it.copy(snapshot = it.snapshot.withBody(result.status, clock.wallMillis())) }
            result is CommandResult.State && request is VehicleRequest.State ->
                _state.update { it.copy(snapshot = it.snapshot.withCategory(request.category, result.data, clock.wallMillis())) }
            else -> Unit
        }
    }

    private fun persist(c: VehicleClient) {
        if (c.privateKey == null) return
        runCatching { sessionStore.save(vin, c.exportSessionCache()) }
            .onFailure { log.log(ProtocolLog.Level.WARN, "Could not save session cache: ${it.message}") }
    }

    private fun markPaired(paired: Boolean) {
        _state.update { it.copy(keyPaired = paired) }
    }

    private fun setActivity(commandId: String, stage: Stage) {
        _state.update { it.copy(activity = Activity(commandId, stage)) }
    }

    private fun scheduleFollowUp(commandId: String) {
        val followUp = FollowUp.forCommand(commandId) ?: return
        followUpJob?.cancel()
        followUpJob = scope.launch {
            var waited = Duration.ZERO
            val times = listOf(config.followUpDelay) + if (followUp.moving) config.movingFollowUps else emptyList()
            for (at in times) {
                delay((at - waited).coerceAtLeast(Duration.ZERO))
                if (urgentCommandCount.get() > 0) return@launch
                waited = at
                if (followUp.body) refreshBodyState(background = true)
                if (followUp.categories.isNotEmpty()) refresh(followUp.categories, wake = false, background = true)
            }
        }
    }

    companion object {
        /**
         * Dedicated high-priority single-thread dispatcher for VCSEC challenge/response signing,
         * frame routing, and immediate writes to 00000212-b2d1-43f0-9b88-960cebf8b91e so UI,
         * Firebase, and disk I/O never stall proximity unlock or brake-pedal drive start.
         */
        internal val vcsecPriorityDispatcher: CoroutineDispatcher =
            Executors.newSingleThreadExecutor { runnable ->
                Thread({
                    runCatching {
                        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
                    }
                    runnable.run()
                }, "tesla-vcsec-urgent").apply {
                    isDaemon = true
                    priority = Thread.MAX_PRIORITY
                }
            }.asCoroutineDispatcher()
    }
}

/** Which state to re-read after a command succeeds, so the UI shows the car's actual state. */
internal data class FollowUp(val body: Boolean, val categories: List<StateCategory>, val moving: Boolean = false) {
    companion object {
        fun forCommand(id: String): FollowUp? = when {
            id in setOf("lock", "unlock", "drive", "autosecure-modelx") || id.startsWith("trunk-") ||
                id.startsWith("frunk-") || id.startsWith("tonneau-") -> FollowUp(true, emptyList(), moving = true)
            id == "wake" -> FollowUp(true, emptyList())
            id.startsWith("climate-") || id.startsWith("seat-") || id == "steering-wheel-heater" ||
                id == "auto-seat-and-climate" || id == "preconditioning-max" || id == "bioweapon-mode" ||
                id.startsWith("cabin-overheat") -> FollowUp(false, listOf(StateCategory.CLIMATE))
            id.startsWith("charging-schedule") -> FollowUp(false, listOf(StateCategory.CHARGE, StateCategory.CHARGE_SCHEDULE))
            id.startsWith("precondition-schedule") -> FollowUp(false, listOf(StateCategory.PRECONDITIONING_SCHEDULE))
            id.startsWith("charge-port") -> FollowUp(true, listOf(StateCategory.CHARGE), moving = true)
            id.startsWith("charging-") || id.startsWith("charge-") || id.startsWith("scheduled-departure") ||
                id == "low-power-mode" || id == "keep-accessory-power" -> FollowUp(false, listOf(StateCategory.CHARGE))
            id.startsWith("windows-") || id == "sunroof" -> FollowUp(false, listOf(StateCategory.CLOSURES), moving = true)
            id == "sentry-mode" || id.startsWith("valet-") || id.startsWith("speed-limit") ->
                FollowUp(false, listOf(StateCategory.CLOSURES))
            id.startsWith("media-") -> FollowUp(false, listOf(StateCategory.MEDIA))
            id.startsWith("software-update") -> FollowUp(false, listOf(StateCategory.SOFTWARE_UPDATE))
            id.startsWith("parental-controls") -> FollowUp(false, listOf(StateCategory.PARENTAL_CONTROLS))
            else -> null
        }
    }
}
