package com.teslakey.companion.webrtc

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.HandlerThread
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.obd2.Obd2ScannerManager
import com.teslakey.companion.server.CarGatewayManager
import com.teslakey.companion.server.TeslaMediaServerClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs
import kotlin.math.round

data class WebRtcLiveState(
    val isRunning: Boolean = false,
    val isChannelOpen: Boolean = false,
    val connectionState: String = "idle",
    val currentHz: Int = 0,
    val packetsSent: Long = 0L,
    val lastError: String? = null
)

/**
 * Direct Phone -> Car WebRTC DataChannel telemetry streamer.
 *
 * - Channel config: `ordered = false`, `maxRetransmits = 0` (UDP-like low-latency streaming).
 * - Signaling: Firebase RTDB `/teslamedia/{userKey}/webrtcLive/{offer,answer,ice}`.
 * - Streams 10-20 Hz JSON packets containing:
 *   `hvPowerKw`, `packVoltageV`, `packCurrentA` (OBD2 CAN 0x132),
 *   `canSpeedKmh`, `gear` (OBD2 CAN 0x257 / 0x118 or BLE fallback),
 *   `gLon`, `gLat` (Android Sensor.TYPE_LINEAR_ACCELERATION),
 *   high-accuracy Phone GPS (`lat`, `lng`, `heading`, `accuracy`, `gpsSpeedKmh`), and `ts`.
 * - Zero RTDB signaling traffic while the DataChannel is OPEN; GPS & IMU sensors run ONLY
 *   while the DataChannel is OPEN to preserve phone battery.
 */
class WebRtcLiveTelemetryStreamer(
    private val context: Context,
    private val prefs: SecurePrefsRepository,
    private val serverClient: TeslaMediaServerClient,
    private val bleEngine: TeslaBleEngine,
    private val scope: CoroutineScope
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _state = MutableStateFlow(WebRtcLiveState())
    val state: StateFlow<WebRtcLiveState> = _state.asStateFlow()

    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context.applicationContext)
    }
    private val sensorManager: SensorManager? by lazy {
        context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var dataChannel: DataChannel? = null

    private var signalingJob: Job? = null
    private var streamJob: Job? = null

    private var gpsThread: HandlerThread? = null
    private var locationCallback: LocationCallback? = null
    private var sensorListener: SensorEventListener? = null

    @Volatile private var running = false
    @Volatile private var channelOpen = false
    @Volatile private var currentSessionId: String = ""
    @Volatile private var currentOfferTs: Long = 0L
    @Volatile private var remoteAnswerApplied = false
    @Volatile private var lastHandledRenegotiateTs: Long = 0L

    private val appliedCarIceKeys = ConcurrentHashMap.newKeySet<String>()
    private val phoneIceCounter = AtomicInteger(0)
    private val sensorsActive = AtomicBoolean(false)

    // Latest sensor readings (updated on SensorManager / FusedLocation callbacks)
    @Volatile private var gLonFiltered: Double = 0.0
    @Volatile private var gLatFiltered: Double = 0.0
    @Volatile private var phoneIsFlatOnPad: Boolean = false

    @Volatile private var lastLat: Double? = null
    @Volatile private var lastLng: Double? = null
    @Volatile private var lastHeading: Double? = null
    @Volatile private var lastAccuracy: Double? = null
    @Volatile private var lastGpsSpeedKmh: Double? = null
    @Volatile private var lastGpsAtMs: Long = 0L

    fun start() {
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isLinked || cfg.userKey.isBlank()) {
            stop()
            return
        }
        if (running && signalingJob?.isActive == true) return
        running = true
        _state.value = _state.value.copy(isRunning = true, connectionState = "standby", lastError = null)

        signalingJob?.cancel()
        signalingJob = scope.launch(Dispatchers.IO) {
            runSignalingLoop()
        }
    }

    fun stop() {
        running = false
        signalingJob?.cancel()
        signalingJob = null
        streamJob?.cancel()
        streamJob = null
        stopLiveSensors()
        Obd2ScannerManager.setHighRateLiveStreamActive(false)
        closePeerResources()
        _state.value = WebRtcLiveState(isRunning = false, isChannelOpen = false, connectionState = "idle")
    }

    private fun ensureFactory(): PeerConnectionFactory? {
        factory?.let { return it }
        return runCatching {
            if (webrtcInitialized.compareAndSet(false, true)) {
                val initOpts = PeerConnectionFactory.InitializationOptions
                    .builder(context.applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
                PeerConnectionFactory.initialize(initOpts)
            }
            PeerConnectionFactory.builder()
                .createPeerConnectionFactory()
                .also { factory = it }
        }.onFailure { err ->
            _state.value = _state.value.copy(lastError = err.message ?: "WebRTC init error")
        }.getOrNull()
    }

    private suspend fun runSignalingLoop() {
        var initialOfferPublished = false
        while (scope.isActive && running) {
            try {
                val cfg = prefs.loadBridgeConfig()
                val userKey = cfg.userKey.trim()
                if (!cfg.isLinked || userKey.isEmpty()) {
                    delay(5_000L)
                    continue
                }

                // Zero RTDB signaling traffic while DataChannel is actively OPEN
                if (channelOpen && dataChannel?.state() == DataChannel.State.OPEN) {
                    delay(1_200L)
                    continue
                }

                val now = System.currentTimeMillis()
                val rawAnswer = serverClient.fetchWebRtcAnswer(userKey)
                val answerObj = parseJsonObjectOrNull(rawAnswer)
                val answerType = answerObj?.get("type")?.jsonPrimitive?.content.orEmpty()
                val answerSessionId = answerObj?.get("sessionId")?.jsonPrimitive?.content.orEmpty()
                val answerTs = answerObj?.get("ts")?.jsonPrimitive?.longOrNull ?: 0L

                val carRequestedRenegotiate =
                    answerType == "renegotiate" &&
                        answerTs > lastHandledRenegotiateTs &&
                        (now - answerTs) < OFFER_MAX_AGE_MS

                val offerExpired = currentOfferTs > 0L && (now - currentOfferTs) > OFFER_MAX_AGE_MS

                if (carRequestedRenegotiate || !initialOfferPublished) {
                    if (carRequestedRenegotiate) {
                        lastHandledRenegotiateTs = answerTs
                    }
                    initialOfferPublished = true
                    startNewOfferSession(userKey = userKey, vin = cfg.vin, deviceId = cfg.deviceId)
                    delay(1_000L)
                    continue
                }

                // If we have a live pending offer, watch for matching SDP answer + Car ICE candidates
                if (peerConnection != null && !offerExpired) {
                    if (!remoteAnswerApplied &&
                        answerType == "answer" &&
                        answerSessionId == currentSessionId
                    ) {
                        val sdp = answerObj?.get("sdp")?.jsonPrimitive?.content.orEmpty()
                        if (sdp.isNotBlank()) {
                            applyRemoteAnswer(sdp)
                        }
                    }

                    if (remoteAnswerApplied) {
                        drainRemoteCarIce(userKey)
                    }
                    delay(1_200L)
                } else {
                    // Offer timed out with no car browser connected: clean up peer & wait quietly for car renegotiate
                    if (peerConnection != null) {
                        closePeerResources()
                        _state.value = _state.value.copy(
                            isChannelOpen = false,
                            connectionState = "standby"
                        )
                    }
                    delay(3_500L)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(lastError = e.message?.take(80))
                delay(3_000L)
            }
        }
    }

    private suspend fun startNewOfferSession(userKey: String, vin: String, deviceId: String) {
        closePeerResources()
        val pcFactory = ensureFactory() ?: return

        val sessionId = "w_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        currentSessionId = sessionId
        currentOfferTs = System.currentTimeMillis()
        remoteAnswerApplied = false
        appliedCarIceKeys.clear()
        phoneIceCounter.set(0)

        _state.value = _state.value.copy(
            isChannelOpen = false,
            connectionState = "offering",
            lastError = null
        )

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = pcFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                val activeSession = currentSessionId
                if (activeSession != sessionId) return
                val idx = phoneIceCounter.incrementAndGet()
                val candJson = buildJsonObject {
                    put("sessionId", sessionId)
                    put("candidate", candidate.sdp)
                    put("sdpMid", candidate.sdpMid ?: "")
                    put("sdpMLineIndex", candidate.sdpMLineIndex)
                    put("ts", System.currentTimeMillis())
                }.toString()
                scope.launch(Dispatchers.IO) {
                    runCatching {
                        serverClient.publishWebRtcPhoneIce(userKey, "c_$idx", candJson)
                    }
                }
            }

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {
                when (newState) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> {
                        _state.value = _state.value.copy(connectionState = "connected")
                    }
                    PeerConnection.IceConnectionState.DISCONNECTED,
                    PeerConnection.IceConnectionState.FAILED,
                    PeerConnection.IceConnectionState.CLOSED -> {
                        onChannelClosedOrFailed(newState.name.lowercase())
                    }
                    else -> Unit
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                if (newState == PeerConnection.PeerConnectionState.FAILED ||
                    newState == PeerConnection.PeerConnectionState.CLOSED ||
                    newState == PeerConnection.PeerConnectionState.DISCONNECTED
                ) {
                    onChannelClosedOrFailed(newState.name.lowercase())
                }
            }

            override fun onSignalingChange(newState: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: MediaStream) = Unit
            override fun onRemoveStream(stream: MediaStream) = Unit
            override fun onDataChannel(dc: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) = Unit
        }) ?: return

        peerConnection = pc

        val dcInit = DataChannel.Init().apply {
            ordered = false
            maxRetransmits = 0
        }
        val dc = pc.createDataChannel(DATA_CHANNEL_LABEL, dcInit)
        dataChannel = dc

        dc?.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) = Unit

            override fun onStateChange() {
                val dcState = dc.state()
                if (dcState == DataChannel.State.OPEN) {
                    onChannelOpened()
                } else if (dcState == DataChannel.State.CLOSED || dcState == DataChannel.State.CLOSING) {
                    onChannelClosedOrFailed("closed")
                }
            }

            override fun onMessage(buffer: DataChannel.Buffer) = Unit
        })

        // Clear stale phone ICE candidates before publishing the fresh offer
        runCatching { serverClient.clearWebRtcPhoneIce(userKey) }

        val offer = createOfferSuspend(pc) ?: return
        val localSet = setLocalDescriptionSuspend(pc, offer)
        if (!localSet) return

        val offerJson = buildJsonObject {
            put("sessionId", sessionId)
            put("type", "offer")
            put("sdp", offer.description)
            put("from", deviceId.ifBlank { "android_s3xy" })
            if (vin.isNotBlank()) put("vin", vin)
            put("ts", currentOfferTs)
        }.toString()

        serverClient.publishWebRtcOffer(userKey, offerJson)
    }

    private suspend fun applyRemoteAnswer(sdp: String) {
        val pc = peerConnection ?: return
        val ok = setRemoteDescriptionSuspend(
            pc,
            SessionDescription(SessionDescription.Type.ANSWER, sdp)
        )
        if (ok) {
            remoteAnswerApplied = true
            _state.value = _state.value.copy(connectionState = "connecting")
        }
    }

    private suspend fun drainRemoteCarIce(userKey: String) {
        val pc = peerConnection ?: return
        val raw = serverClient.fetchWebRtcCarIce(userKey) ?: return
        val obj = parseJsonObjectOrNull(raw) ?: return
        for ((key, value) in obj.entries) {
            if (!appliedCarIceKeys.add(key)) continue
            val candObj = runCatching { value.jsonObject }.getOrNull() ?: continue
            val candSession = candObj["sessionId"]?.jsonPrimitive?.content.orEmpty()
            if (candSession.isNotEmpty() && candSession != currentSessionId) continue
            val candidateStr = candObj["candidate"]?.jsonPrimitive?.content.orEmpty()
            if (candidateStr.isBlank()) continue
            val sdpMid = candObj["sdpMid"]?.jsonPrimitive?.content ?: ""
            val sdpMLineIndex = candObj["sdpMLineIndex"]?.jsonPrimitive?.intOrNull ?: 0
            runCatching {
                pc.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidateStr))
            }
        }
    }

    private fun onChannelOpened() {
        channelOpen = true
        Obd2ScannerManager.setHighRateLiveStreamActive(true)
        startLiveSensors()
        _state.value = _state.value.copy(
            isChannelOpen = true,
            connectionState = "open",
            lastError = null
        )
        startTelemetryPacketLoop()
    }

    private fun onChannelClosedOrFailed(reason: String) {
        val wasOpen = channelOpen
        channelOpen = false
        streamJob?.cancel()
        streamJob = null
        stopLiveSensors()
        Obd2ScannerManager.setHighRateLiveStreamActive(false)
        if (wasOpen) {
            // Reset offer timestamp so signaling loop cleanly returns to standby / awaits renegotiate
            currentOfferTs = 0L
        }
        _state.value = _state.value.copy(
            isChannelOpen = false,
            connectionState = reason,
            currentHz = 0
        )
    }

    private fun closePeerResources() {
        channelOpen = false
        streamJob?.cancel()
        streamJob = null
        stopLiveSensors()
        Obd2ScannerManager.setHighRateLiveStreamActive(false)
        runCatching { dataChannel?.unregisterObserver() }
        runCatching { dataChannel?.close() }
        runCatching { dataChannel?.dispose() }
        dataChannel = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        remoteAnswerApplied = false
    }

    private fun startTelemetryPacketLoop() {
        streamJob?.cancel()
        streamJob = scope.launch(Dispatchers.IO) {
            var sentCount = _state.value.packetsSent
            var hzWindowStart = System.currentTimeMillis()
            var hzWindowPackets = 0

            while (isActive && running && channelOpen) {
                val dc = dataChannel
                if (dc == null || dc.state() != DataChannel.State.OPEN) {
                    onChannelClosedOrFailed("closed")
                    break
                }

                // Backpressure guard: drop frame instead of building latency queue
                if (dc.bufferedAmount() < MAX_BUFFERED_BYTES) {
                    val payloadStr = buildLivePacketJson()
                    val bytes = payloadStr.toByteArray(StandardCharsets.UTF_8)
                    val ok = runCatching {
                        dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false))
                    }.getOrDefault(false)
                    if (ok) {
                        sentCount++
                        hzWindowPackets++
                    }
                }

                val now = System.currentTimeMillis()
                if (now - hzWindowStart >= 1_000L) {
                    val measuredHz = hzWindowPackets
                    hzWindowStart = now
                    hzWindowPackets = 0
                    _state.value = _state.value.copy(
                        currentHz = measuredHz,
                        packetsSent = sentCount
                    )
                }

                // Adaptive 10-20 Hz: 20 Hz (50ms) when driving / OBD2 active, 10 Hz (100ms) when idle
                val moving = (Obd2ScannerManager.state.value.liveData.canSpeedKmh ?: lastGpsSpeedKmh ?: 0.0) >= 2.0
                val obdActive = Obd2ScannerManager.state.value.isConnected
                val intervalMs = if (moving || obdActive) HIGH_RATE_INTERVAL_MS else IDLE_RATE_INTERVAL_MS
                delay(intervalMs)
            }
        }
    }

    private fun buildLivePacketJson(): String {
        val now = System.currentTimeMillis()
        val obdState = Obd2ScannerManager.state.value
        val obd = obdState.liveData
        val obdFresh = obdState.isConnected && obd.lastUpdatedMs > 0L && (now - obd.lastUpdatedMs) < 10_000L

        val packV = if (obdFresh) obd.packVoltageV else null
        val packA = if (obdFresh) obd.packCurrentA else null
        val hvPowerKw = if (packV != null && packA != null) {
            round1((packV * packA) / 1000.0)
        } else {
            null
        }

        val bleTel = bleEngine.bleTelemetry.value
        val canSpeedKmh = if (obdFresh) obd.canSpeedKmh else null
        val gear = (if (obdFresh) obd.canGear else null)
            ?: bleTel?.gear?.takeIf { it.isNotBlank() }

        val gpsFresh = lastGpsAtMs > 0L && (now - lastGpsAtMs) < 8_000L
        val lat = if (gpsFresh) lastLat else null
        val lng = if (gpsFresh) lastLng else null
        val heading = if (gpsFresh) lastHeading else null
        val accuracy = if (gpsFresh) lastAccuracy else null
        val gpsSpeedKmh = if (gpsFresh) lastGpsSpeedKmh else null

        return buildJsonObject {
            if (hvPowerKw != null) put("hvPowerKw", hvPowerKw)
            if (packV != null) put("packVoltageV", round1(packV))
            if (packA != null) put("packCurrentA", round1(packA))
            if (canSpeedKmh != null) put("canSpeedKmh", round1(canSpeedKmh))
            if (gear != null) put("gear", gear)
            put("gLon", round2(gLonFiltered))
            put("gLat", round2(gLatFiltered))
            if (lat != null && lng != null) {
                put("lat", lat)
                put("lng", lng)
            }
            if (heading != null) put("heading", round1(heading))
            if (accuracy != null) put("accuracy", round1(accuracy))
            if (gpsSpeedKmh != null) put("gpsSpeedKmh", round1(gpsSpeedKmh))
            put("ts", now)
        }.toString()
    }

    @SuppressLint("MissingPermission")
    private fun startLiveSensors() {
        if (!sensorsActive.compareAndSet(false, true)) return

        // 1. Android Linear Acceleration (gravity-removed) for real-time longitudinal/lateral G-force
        val sm = sensorManager
        if (sm != null) {
            val linAccel = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            val gravity = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
            if (linAccel != null) {
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent) {
                        when (event.sensor.type) {
                            Sensor.TYPE_GRAVITY -> {
                                // Phone is flat on wireless pad if |gz| dominates |gy|
                                val gy = abs(event.values[1])
                                val gz = abs(event.values[2])
                                phoneIsFlatOnPad = gz > gy * 1.25f
                            }
                            Sensor.TYPE_LINEAR_ACCELERATION -> {
                                val ax = event.values[0].toDouble()
                                val ay = event.values[1].toDouble()
                                val az = event.values[2].toDouble()
                                val rawLatG = (ax / GRAVITY_MPS2).coerceIn(-2.5, 2.5)
                                // Upright dash mount: forward accel is along -Z; flat on Tesla charging pad: along +Y
                                val lonAxis = if (phoneIsFlatOnPad) ay else -az
                                val rawLonG = (lonAxis / GRAVITY_MPS2).coerceIn(-2.5, 2.5)
                                gLatFiltered = gLatFiltered * 0.72 + rawLatG * 0.28
                                gLonFiltered = gLonFiltered * 0.72 + rawLonG * 0.28
                            }
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                sensorListener = listener
                runCatching { sm.registerListener(listener, linAccel, SensorManager.SENSOR_DELAY_GAME) }
                if (gravity != null) {
                    runCatching { sm.registerListener(listener, gravity, SensorManager.SENSOR_DELAY_NORMAL) }
                }
            }
        }

        // 2. High-accuracy Phone GPS (250ms target) for lag-free live car map & speedometer
        if (CarGatewayManager.hasLocationPermission(context)) {
            val thread = HandlerThread("S3xyWebRtcGps").apply { start() }
            gpsThread = thread
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 250L)
                .setMinUpdateIntervalMillis(150L)
                .setWaitForAccurateLocation(false)
                .build()
            val cb = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val loc: Location = result.lastLocation ?: return
                    if (!TeslaMediaServerClient.isValidCoordinates(loc.latitude, loc.longitude)) return
                    lastLat = loc.latitude
                    lastLng = loc.longitude
                    lastHeading = if (loc.hasBearing() && loc.bearing.isFinite()) loc.bearing.toDouble() else lastHeading
                    lastAccuracy = if (loc.hasAccuracy() && loc.accuracy.isFinite()) loc.accuracy.toDouble() else null
                    lastGpsSpeedKmh = if (loc.hasSpeed() && loc.speed.isFinite() && loc.speed >= 0f) {
                        (loc.speed * 3.6).coerceAtLeast(0.0)
                    } else {
                        null
                    }
                    lastGpsAtMs = System.currentTimeMillis()
                }
            }
            locationCallback = cb
            runCatching {
                fusedClient.requestLocationUpdates(request, cb, thread.looper)
            }.onFailure {
                stopGpsOnly()
            }
        }
    }

    private fun stopLiveSensors() {
        if (!sensorsActive.compareAndSet(true, false)) return
        val listener = sensorListener
        sensorListener = null
        if (listener != null) {
            runCatching { sensorManager?.unregisterListener(listener) }
        }
        stopGpsOnly()
        gLonFiltered = 0.0
        gLatFiltered = 0.0
    }

    private fun stopGpsOnly() {
        val cb = locationCallback
        locationCallback = null
        if (cb != null) {
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        val thread = gpsThread
        gpsThread = null
        runCatching { thread?.quitSafely() }
    }

    private fun parseJsonObjectOrNull(raw: String?): JsonObject? {
        if (raw.isNullOrBlank() || raw.trim() == "null") return null
        return runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private suspend fun createOfferSuspend(pc: PeerConnection): SessionDescription? =
        suspendCoroutine { cont ->
            pc.createOffer(object : SdpObserver {
                override fun onCreateSuccess(sdp: SessionDescription) = cont.resume(sdp)
                override fun onCreateFailure(error: String?) = cont.resume(null)
                override fun onSetSuccess() = Unit
                override fun onSetFailure(error: String?) = Unit
            }, MediaConstraints())
        }

    private suspend fun setLocalDescriptionSuspend(pc: PeerConnection, sdp: SessionDescription): Boolean =
        suspendCoroutine { cont ->
            pc.setLocalDescription(object : SdpObserver {
                override fun onSetSuccess() = cont.resume(true)
                override fun onSetFailure(error: String?) = cont.resume(false)
                override fun onCreateSuccess(p0: SessionDescription?) = Unit
                override fun onCreateFailure(p0: String?) = Unit
            }, sdp)
        }

    private suspend fun setRemoteDescriptionSuspend(pc: PeerConnection, sdp: SessionDescription): Boolean =
        suspendCoroutine { cont ->
            pc.setRemoteDescription(object : SdpObserver {
                override fun onSetSuccess() = cont.resume(true)
                override fun onSetFailure(error: String?) = cont.resume(false)
                override fun onCreateSuccess(p0: SessionDescription?) = Unit
                override fun onCreateFailure(p0: String?) = Unit
            }, sdp)
        }

    private fun round1(v: Double): Double = round(v * 10.0) / 10.0
    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    companion object {
        private const val DATA_CHANNEL_LABEL = "s3xy-live"
        private const val HIGH_RATE_INTERVAL_MS = 50L  // 20 Hz while driving / OBD2 active
        private const val IDLE_RATE_INTERVAL_MS = 100L // 10 Hz while stationary
        private const val OFFER_MAX_AGE_MS = 60_000L
        private const val MAX_BUFFERED_BYTES = 16_384L
        private const val GRAVITY_MPS2 = 9.80665
        private val webrtcInitialized = AtomicBoolean(false)
    }
}
