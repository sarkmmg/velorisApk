package com.teslakey.companion.server

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.HandlerThread
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.data.SecurePrefsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class GatewayLocationPoint(
    val lat: Double,
    val lng: Double,
    val speedKmh: Double,
    val timestampMs: Long
)

/**
 * Manages "Car Gateway Mode" (24/7 in-car phone bridge, e.g. Galaxy S8 on Android 9+):
 * 1. Continuous battery-smart GPS tracking via FusedLocationProviderClient:
 *    - Moving (> 5 km/h): uploads coordinates every 5s to BOTH
 *      `/teslamedia/{userKey}/vehicles/{VIN}/location` and `/teslamedia/{userKey}/location`.
 *    - Parked (< 5 km/h): uploads only on > 30m displacement or every 10 minutes.
 * 2. Periodic on-demand BLE telemetry bursts:
 *    - Every 15 minutes normally, or every 2 minutes while charging:
 *      connects BLE -> reads full telemetry (battery, temp, TPMS, charging, gear) ->
 *      uploads to Firebase -> disconnects GATT after 5s so Walk-Away Lock stays protected.
 */
class CarGatewayManager(
    private val context: Context,
    private val prefs: SecurePrefsRepository,
    private val serverClient: TeslaMediaServerClient,
    private val bleEngine: TeslaBleEngine,
    private val uploader: TeslaMediaUploader,
    private val scope: CoroutineScope
) {
    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    private var gpsThread: HandlerThread? = null
    private var locationCallback: LocationCallback? = null
    private var periodicTelemetryJob: Job? = null

    @Volatile
    private var isRunning: Boolean = false

    @Volatile
    private var lastUploadedPoint: GatewayLocationPoint? = null

    @Volatile
    private var lastPeriodicSyncMs: Long = 0L

    @Volatile
    private var lastKnownCharging: Boolean = false

    fun syncWithConfig() {
        val cfg = prefs.loadBridgeConfig()
        bleEngine.setCarGatewayMode(cfg.isCarGatewayMode)
        if (cfg.isCarGatewayMode) {
            start()
        } else {
            stop()
        }
    }

    fun start() {
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isCarGatewayMode) {
            stop()
            return
        }
        bleEngine.setCarGatewayMode(true)
        if (!isRunning) {
            isRunning = true
            startGpsTracking()
            startPeriodicTelemetryLoop()
        } else if (locationCallback == null && hasLocationPermission(context)) {
            // Permission may have just been granted while service was already running
            startGpsTracking()
        }
    }

    fun stop() {
        isRunning = false
        stopGpsTracking()
        periodicTelemetryJob?.cancel()
        periodicTelemetryJob = null
        lastUploadedPoint = null
    }

    @SuppressLint("MissingPermission")
    private fun startGpsTracking() {
        if (!hasLocationPermission(context)) return
        if (locationCallback != null) return

        val thread = HandlerThread("S3xyGatewayGps").apply { start() }
        gpsThread = thread

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, MOVING_GPS_INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_GPS_CALLBACK_INTERVAL_MS)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val loc = result.lastLocation ?: return
                handleGpsLocation(loc)
            }
        }
        locationCallback = callback

        runCatching {
            fusedClient.requestLocationUpdates(request, callback, thread.looper)
        }.onFailure {
            stopGpsTracking()
        }
    }

    private fun stopGpsTracking() {
        val cb = locationCallback
        locationCallback = null
        if (cb != null) {
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        val thread = gpsThread
        gpsThread = null
        runCatching { thread?.quitSafely() }
    }

    private fun handleGpsLocation(location: Location) {
        val cfg = prefs.loadBridgeConfig()
        if (!cfg.isCarGatewayMode) return
        val userKey = cfg.userKey.trim()
        if (userKey.isEmpty()) return
        if (!TeslaMediaServerClient.isValidCoordinates(location.latitude, location.longitude)) return

        val nowMs = System.currentTimeMillis()
        val speedKmh = if (location.hasSpeed() && location.speed.isFinite() && location.speed >= 0f) {
            (location.speed * 3.6).coerceAtLeast(0.0)
        } else {
            0.0
        }
        val candidate = GatewayLocationPoint(
            lat = location.latitude,
            lng = location.longitude,
            speedKmh = speedKmh,
            timestampMs = nowMs
        )
        if (!shouldUploadGatewayLocation(lastUploadedPoint, candidate)) return
        lastUploadedPoint = candidate

        val record = VehicleLocationRecord(
            lat = location.latitude,
            lng = location.longitude,
            heading = if (location.hasBearing() && location.bearing.isFinite()) location.bearing.toDouble() else null,
            accuracy = if (location.hasAccuracy() && location.accuracy.isFinite()) location.accuracy.toDouble() else null,
            speedKmh = speedKmh,
            updatedAt = nowMs,
            source = "gateway_gps"
        )
        uploader.publishGatewayLocationLocal(record)
        scope.launch(Dispatchers.IO) {
            runCatching {
                serverClient.uploadGatewayLocation(
                    userKey = userKey,
                    vin = cfg.vin,
                    location = record
                )
            }
        }
    }

    private fun startPeriodicTelemetryLoop() {
        periodicTelemetryJob?.cancel()
        periodicTelemetryJob = scope.launch(Dispatchers.IO) {
            // Brief startup delay before first periodic sync check
            delay(INITIAL_TELEMETRY_CHECK_DELAY_MS)
            while (isActive && isRunning) {
                try {
                    val cfg = prefs.loadBridgeConfig()
                    if (!cfg.isCarGatewayMode) break

                    val nowMs = System.currentTimeMillis()
                    val isCharging = lastKnownCharging ||
                        bleEngine.bleTelemetry.value?.charging?.state.equals("Charging", ignoreCase = true)

                    if (isPeriodicTelemetryDue(lastPeriodicSyncMs, nowMs, isCharging) &&
                        cfg.bleEnabled &&
                        cfg.userKey.isNotBlank() &&
                        SecurePrefsRepository.isAllowedLiveVin(cfg.vin)
                    ) {
                        runPeriodicTelemetryBurst(cfg.userKey, cfg.vin)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Never crash periodic gateway telemetry loop
                }
                delay(PERIODIC_LOOP_TICK_MS)
            }
        }
    }

    private suspend fun runPeriodicTelemetryBurst(userKey: String, vin: String) {
        val cfg = prefs.loadBridgeConfig()
        val activeLink = serverClient.fetchActiveBleLink(userKey, vin)
        uploader.updateObservedActiveBleLink(activeLink)
        if (!TeslaMediaServerClient.shouldCarBridgeExecuteOnlineCommands(activeLink, cfg.deviceId)) {
            return
        }

        val wakeLock = runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, GATEWAY_WAKE_LOCK_TAG)?.apply {
                setReferenceCounted(false)
                acquire(GATEWAY_SYNC_WAKELOCK_MS)
            }
        }.getOrNull()

        try {
            val result = bleEngine.runOnDemandGatewaySession(
                remoteCommand = null,
                wakeCar = false,
                disconnectDelayMs = TeslaBleEngine.GATEWAY_DISCONNECT_DELAY_MS
            )
            lastPeriodicSyncMs = System.currentTimeMillis()
            val payload = result.telemetry
            if (payload != null) {
                lastKnownCharging = payload.charging?.state.equals("Charging", ignoreCase = true)
                uploader.submitSnapshot(payload, immediate = true, fromLiveBle = true)
                serverClient.uploadVehicleTelemetry(userKey, vin, payload)
            }
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) {
                    wakeLock.release()
                }
            }
        }
    }

    companion object {
        const val MOVING_SPEED_THRESHOLD_KMH = 5.0
        const val MOVING_GPS_INTERVAL_MS = 5_000L
        const val PARKED_GPS_INTERVAL_MS = 600_000L // 10 minutes
        const val PARKED_DISTANCE_THRESHOLD_METERS = 30.0
        const val PERIODIC_TELEMETRY_IDLE_MS = 900_000L // 15 minutes
        const val PERIODIC_TELEMETRY_CHARGING_MS = 120_000L // 2 minutes
        const val TELEMETRY_REQUEST_MAX_AGE_MS = 60_000L

        private const val MIN_GPS_CALLBACK_INTERVAL_MS = 3_000L
        private const val INITIAL_TELEMETRY_CHECK_DELAY_MS = 8_000L
        private const val PERIODIC_LOOP_TICK_MS = 30_000L
        private const val GATEWAY_SYNC_WAKELOCK_MS = 25_000L
        private const val GATEWAY_WAKE_LOCK_TAG = "s3xydrive:car_gateway_sync"
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        fun hasLocationPermission(context: Context): Boolean {
            val fine = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            return fine || coarse
        }

        /**
         * Decides whether a GPS update should be uploaded to Firebase RTDB in Car Gateway Mode:
         * - Moving (> 5 km/h): at least every 5 seconds.
         * - Parked (<= 5 km/h): only when displaced > 30 meters OR 10 minutes have elapsed.
         */
        fun shouldUploadGatewayLocation(
            lastUploaded: GatewayLocationPoint?,
            candidate: GatewayLocationPoint
        ): Boolean {
            if (lastUploaded == null) return true
            val elapsedMs = candidate.timestampMs - lastUploaded.timestampMs
            if (elapsedMs < 0L) return false
            if (candidate.speedKmh > MOVING_SPEED_THRESHOLD_KMH) {
                return elapsedMs >= MOVING_GPS_INTERVAL_MS
            }
            if (elapsedMs >= PARKED_GPS_INTERVAL_MS) return true
            val movedMeters = haversineDistanceMeters(
                lastUploaded.lat,
                lastUploaded.lng,
                candidate.lat,
                candidate.lng
            )
            return movedMeters > PARKED_DISTANCE_THRESHOLD_METERS
        }

        fun periodicTelemetryIntervalMs(isCharging: Boolean): Long {
            return if (isCharging) PERIODIC_TELEMETRY_CHARGING_MS else PERIODIC_TELEMETRY_IDLE_MS
        }

        fun isPeriodicTelemetryDue(
            lastSyncMs: Long,
            nowMs: Long,
            isCharging: Boolean
        ): Boolean {
            if (lastSyncMs <= 0L) return true
            val elapsed = nowMs - lastSyncMs
            return elapsed >= periodicTelemetryIntervalMs(isCharging)
        }

        fun isTelemetryRequestFresh(
            requestedAt: Long,
            nowMs: Long = System.currentTimeMillis(),
            maxAgeMs: Long = TELEMETRY_REQUEST_MAX_AGE_MS
        ): Boolean {
            if (requestedAt <= 0L) return false
            val ageMs = nowMs - requestedAt
            return ageMs in -30_000L..maxAgeMs
        }

        fun haversineDistanceMeters(
            lat1: Double,
            lng1: Double,
            lat2: Double,
            lng2: Double
        ): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2.0).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLng / 2.0).pow(2.0)
            val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
            return EARTH_RADIUS_METERS * c
        }
    }
}
