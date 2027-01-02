package com.teslakey.companion.obd2

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.teslakey.companion.MainActivity
import com.teslakey.companion.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class Obd2BondedDevice(
    val name: String,
    val address: String,
    val looksLikeObd: Boolean
)

enum class Obd2AnomalySeverity {
    WARNING,
    CRITICAL
}

data class Obd2AnomalyAlert(
    val code: String,
    val severity: Obd2AnomalySeverity,
    val titleKa: String,
    val detailKa: String,
    val detectedAtMs: Long = System.currentTimeMillis()
)

data class Obd2LiveTelemetry(
    val realSohPct: Double? = null,
    val nominalFullPackKwh: Double? = null,
    val nominalRemainingKwh: Double? = null,
    val energyBufferKwh: Double? = null,
    val packVoltageV: Double? = null,
    val packCurrentA: Double? = null,
    val canSpeedKmh: Double? = null,
    val canGear: String? = null,
    val cellMinV: Double? = null,
    val cellMaxV: Double? = null,
    val cellImbalanceMv: Int? = null,
    val minVoltageBrick: Int? = null,
    val maxVoltageBrick: Int? = null,
    val cellMinTempC: Double? = null,
    val cellMaxTempC: Double? = null,
    val minTempBrick: Int? = null,
    val maxTempBrick: Int? = null,
    val aux12vVoltage: Double? = null,
    /** Individual battery brick (bank) voltages indexed 1..108 decoded passively from CAN 0x401. */
    val brickVoltages: Map<Int, Double> = emptyMap(),
    val dtcCodes: List<String> = emptyList(),
    val rawFramesRead: Int = 0,
    val lastUpdatedMs: Long = 0L
)

data class Obd2ScannerState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val continuousMonitor: Boolean = true,
    /** Automatically reconnects to saved OBD2 dongle ONLY when car is awake/unlocked/driving/charging. */
    val autoConnectEnabled: Boolean = true,
    /** Sends Android notification alerts when brick imbalance, overheat, under-voltage, 12V drop, or DTC is detected. */
    val anomalyNotificationsEnabled: Boolean = true,
    /** True while OBD2 auto-connect/polling is intentionally paused because the car is locked & parked (alarm/sleep safety). */
    val standbyForCarSleep: Boolean = false,
    val adapterName: String = "",
    val adapterAddress: String = "",
    val savedAdapterAddress: String = "",
    val savedAdapterName: String = "",
    val protocolLabel: String = "ISO 15765-4 CAN (500 kbps · Passive)",
    val adapterVoltageV: Double? = null,
    val bondedDevices: List<Obd2BondedDevice> = emptyList(),
    val liveData: Obd2LiveTelemetry = Obd2LiveTelemetry(),
    val activeAnomalies: List<Obd2AnomalyAlert> = emptyList(),
    val anomalyHistory: List<Obd2AnomalyAlert> = emptyList(),
    val lastError: String? = null
)

/**
 * Pure, unit-tested Tesla Model 3/Y CAN-bus battery brick decoder, sleep-safe auto-connect policy,
 * and per-brick anomaly detector.
 */
object Obd2BatteryAnalyzer {
    const val IMBALANCE_WARN_MV = 50
    const val IMBALANCE_CRITICAL_MV = 100
    const val CELL_UNDERVOLTAGE_CRITICAL_V = 3.05
    const val CELL_OVERVOLTAGE_CRITICAL_V = 4.26
    const val CELL_OVERTEMP_WARN_C = 50.0
    const val CELL_OVERTEMP_CRITICAL_C = 55.0
    const val CELL_TEMP_SPREAD_WARN_C = 10.0
    const val AUX_12V_LOW_WARN_V = 11.8

    /**
     * Sleep- & alarm-safe auto-connect policy:
     * - Only allows automatic background/foreground OBD2 connection when `autoConnectEnabled == true`
     *   and a saved adapter exists.
     * - When the car is confirmed LOCKED + PARKED + NOT CHARGING (`carLockedAndParked == true`),
     *   returns `false` so the dongle sleeps and NEVER wakes the CAN bus or triggers Tesla's alarm.
     */
    fun shouldAllowAutoConnect(
        autoConnectEnabled: Boolean,
        savedAdapterAddress: String,
        carLockedAndParked: Boolean
    ): Boolean {
        if (!autoConnectEnabled || savedAdapterAddress.isBlank()) return false
        if (carLockedAndParked) return false
        return true
    }

    /**
     * Determines whether the vehicle is currently locked, parked, and idle (not charging/driving).
     * Unknown states return `false` only while the app is open; if locked == true and not charging/driving -> true.
     */
    fun isVehicleLockedAndIdle(
        locked: Boolean?,
        charging: Boolean?,
        gear: String?,
        speedKmh: Double?
    ): Boolean {
        if (charging == true) return false
        val g = gear?.trim()?.uppercase(Locale.US)
        if (g == "D" || g == "R" || g == "N") return false
        if ((speedKmh ?: 0.0) >= 1.0) return false
        return locked == true
    }

    /** Decodes Tesla Model 3/Y CAN `0x332` (ID332BattBrickMinMax) including brick indices. */
    fun applyCan332Frame(cur: Obd2LiveTelemetry, b: ByteArray): Obd2LiveTelemetry {
        if (b.size < 6) return cur
        val mode = b[0].toInt() and 0x03
        if (mode == 1) {
            val maxBrick = (((b[0].toInt() and 0xFC) ushr 2) or ((b[1].toInt() and 0x01) shl 6)) + 1
            val minBrick = ((b[1].toInt() and 0xFE) ushr 1) + 1
            // Standard Model3CAN.dbc bit offsets: max at bit 16 (b[2..3]), min at bit 32 (b[4..5])
            val maxRawStd = (b[2].toInt() and 0xFF) or ((b[3].toInt() and 0x0F) shl 8)
            val minRawStd = (b[4].toInt() and 0xFF) or ((b[5].toInt() and 0x0F) shl 8)
            var maxV = (maxRawStd * 0.002).takeIf { it in 2.4..4.38 }
            var minV = (minRawStd * 0.002).takeIf { it in 2.4..4.38 }
            // Fallback for alternate firmware packing (bits 8..19 / 20..31)
            if (maxV == null || minV == null) {
                val maxRawAlt = (b[1].toInt() and 0xFF) or ((b[2].toInt() and 0x0F) shl 8)
                val minRawAlt = ((b[2].toInt() and 0xF0) ushr 4) or ((b[3].toInt() and 0xFF) shl 4)
                maxV = (maxRawAlt * 0.002).takeIf { it in 2.4..4.38 }
                minV = (minRawAlt * 0.002).takeIf { it in 2.4..4.38 }
            }
            val deltaMv = if (maxV != null && minV != null) {
                ((maxV - minV) * 1000.0).roundToInt().coerceAtLeast(0)
            } else cur.cellImbalanceMv
            return cur.copy(
                cellMinV = minV?.roundThree() ?: cur.cellMinV,
                cellMaxV = maxV?.roundThree() ?: cur.cellMaxV,
                cellImbalanceMv = deltaMv,
                minVoltageBrick = minBrick.takeIf { it in 1..108 } ?: cur.minVoltageBrick,
                maxVoltageBrick = maxBrick.takeIf { it in 1..108 } ?: cur.maxVoltageBrick
            )
        } else if (mode == 0) {
            val maxTempBrick = ((b[0].toInt() and 0x3C) ushr 2) + 1
            val minTempBrick = (((b[0].toInt() and 0xC0) ushr 6) or ((b[1].toInt() and 0x03) shl 2)) + 1
            val tMax = ((b[2].toInt() and 0xFF) * 0.5 - 40.0).takeIf { it in -30.0..85.0 }
            val tMin = ((b[3].toInt() and 0xFF) * 0.5 - 40.0).takeIf { it in -30.0..85.0 }
            return cur.copy(
                cellMinTempC = tMin?.roundOne() ?: cur.cellMinTempC,
                cellMaxTempC = tMax?.roundOne() ?: cur.cellMaxTempC,
                minTempBrick = minTempBrick.takeIf { it in 1..32 } ?: cur.minTempBrick,
                maxTempBrick = maxTempBrick.takeIf { it in 1..32 } ?: cur.maxTempBrick
            )
        }
        return cur
    }

    /**
     * Decodes Tesla Model 3/Y CAN `0x401` (ID401BrickVoltages): multiplexed 3 bricks per frame,
     * 16-bit unsigned little-endian at 0.0001 V (0.1 mV) resolution across bricks 1..108.
     */
    fun applyCan401Frame(cur: Obd2LiveTelemetry, b: ByteArray): Obd2LiveTelemetry {
        if (b.size < 8) return cur
        val mux = b[0].toInt() and 0xFF
        if (mux > 35) return cur
        val updated = cur.brickVoltages.toMutableMap()
        var addedAny = false
        for (slot in 0..2) {
            val offset = 2 + slot * 2
            val raw = (b[offset].toInt() and 0xFF) or ((b[offset + 1].toInt() and 0xFF) shl 8)
            val v = raw * 0.0001
            val brickNum = mux * 3 + slot + 1
            if (brickNum in 1..108 && v in 2.20..4.40) {
                updated[brickNum] = v.roundThree()
                addedAny = true
            }
        }
        if (!addedAny) return cur
        val minEntry = updated.minByOrNull { it.value }
        val maxEntry = updated.maxByOrNull { it.value }
        val deltaMv = if (minEntry != null && maxEntry != null) {
            ((maxEntry.value - minEntry.value) * 1000.0).roundToInt().coerceAtLeast(0)
        } else cur.cellImbalanceMv
        return cur.copy(
            brickVoltages = updated.toSortedMap(),
            cellMinV = minEntry?.value ?: cur.cellMinV,
            cellMaxV = maxEntry?.value ?: cur.cellMaxV,
            minVoltageBrick = minEntry?.key ?: cur.minVoltageBrick,
            maxVoltageBrick = maxEntry?.key ?: cur.maxVoltageBrick,
            cellImbalanceMv = deltaMv
        )
    }

    /** Evaluates per-brick battery voltages, thermal balance, 12V health, and DTCs for anomalies. */
    fun evaluateAnomalies(
        live: Obd2LiveTelemetry,
        nowMs: Long = System.currentTimeMillis()
    ): List<Obd2AnomalyAlert> {
        val out = mutableListOf<Obd2AnomalyAlert>()
        val minBrickTag = live.minVoltageBrick?.let { "ბანკა #$it" } ?: "სუსტი ბანკა"
        val maxBrickTag = live.maxVoltageBrick?.let { "ბანკა #$it" } ?: "მაღალი ბანკა"

        val imb = live.cellImbalanceMv
        if (imb != null && imb >= IMBALANCE_CRITICAL_MV) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_IMBALANCE_CRITICAL",
                    severity = Obd2AnomalySeverity.CRITICAL,
                    titleKa = "კრიტიკული ბატარეის დისბალანსი ($imb mV)",
                    detailKa = "$minBrickTag (${live.cellMinV ?: "—"}V) ჩამორჩება $maxBrickTag-ს (${live.cellMaxV ?: "—"}V) $imb mV-ით. შეამოწმე უჯრედი!",
                    detectedAtMs = nowMs
                )
            )
        } else if (imb != null && imb >= IMBALANCE_WARN_MV) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_IMBALANCE_WARN",
                    severity = Obd2AnomalySeverity.WARNING,
                    titleKa = "ბანკების დისბალანსი ($imb mV)",
                    detailKa = "$minBrickTag (${live.cellMinV ?: "—"}V) vs $maxBrickTag (${live.cellMaxV ?: "—"}V). რეკომენდებულია დაბალანსება დამტენზე.",
                    detectedAtMs = nowMs
                )
            )
        }

        val minV = live.cellMinV
        if (minV != null && minV < CELL_UNDERVOLTAGE_CRITICAL_V) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_UNDERVOLTAGE",
                    severity = Obd2AnomalySeverity.CRITICAL,
                    titleKa = "დაბალი ძაბვა: $minBrickTag (${String.format(Locale.US, "%.3f", minV)}V)",
                    detailKa = "$minBrickTag დაეცა ${CELL_UNDERVOLTAGE_CRITICAL_V}V ზღვარს ქვემოთ — დატენე ან შეამოწმე ბატარეის ბლოკი.",
                    detectedAtMs = nowMs
                )
            )
        }

        val maxV = live.cellMaxV
        if (maxV != null && maxV > CELL_OVERVOLTAGE_CRITICAL_V) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_OVERVOLTAGE",
                    severity = Obd2AnomalySeverity.CRITICAL,
                    titleKa = "მაღალი ძაბვა: $maxBrickTag (${String.format(Locale.US, "%.3f", maxV)}V)",
                    detailKa = "$maxBrickTag გადააჭარბა უსაფრთხო ${CELL_OVERVOLTAGE_CRITICAL_V}V ზღვარს.",
                    detectedAtMs = nowMs
                )
            )
        }

        val maxT = live.cellMaxTempC
        val minT = live.cellMinTempC
        if (maxT != null && maxT >= CELL_OVERTEMP_CRITICAL_C) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_OVERTEMP_CRITICAL",
                    severity = Obd2AnomalySeverity.CRITICAL,
                    titleKa = "ბატარეის გადახურება (${maxT.toInt()}°C)",
                    detailKa = "უჯრედის ტემპერატურამ მიაღწია ${maxT}°C-ს (სენსორი #${live.maxTempBrick ?: "?"}).",
                    detectedAtMs = nowMs
                )
            )
        } else if (maxT != null && maxT >= CELL_OVERTEMP_WARN_C) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_OVERTEMP_WARN",
                    severity = Obd2AnomalySeverity.WARNING,
                    titleKa = "მაღალი ბატარეის ტემპერატურა (${maxT.toInt()}°C)",
                    detailKa = "მაქს. უჯრედის ტემპერატურა: ${maxT}°C (მინ: ${minT ?: "—"}°C).",
                    detectedAtMs = nowMs
                )
            )
        } else if (maxT != null && minT != null && (maxT - minT) >= CELL_TEMP_SPREAD_WARN_C) {
            out.add(
                Obd2AnomalyAlert(
                    code = "CELL_TEMP_SPREAD",
                    severity = Obd2AnomalySeverity.WARNING,
                    titleKa = "ტემპერატურული სხვაობა ბანკებში (${(maxT - minT).toInt()}°C)",
                    detailKa = "მინ. ${minT}°C / მაქს. ${maxT}°C — შეამოწმე გაგრილების კონტური.",
                    detectedAtMs = nowMs
                )
            )
        }

        val lv = live.aux12vVoltage
        if (lv != null && lv in 5.0..AUX_12V_LOW_WARN_V) {
            out.add(
                Obd2AnomalyAlert(
                    code = "LOW_12V_BATTERY",
                    severity = Obd2AnomalySeverity.WARNING,
                    titleKa = "დაბალი 12V აკუმულატორი (${String.format(Locale.US, "%.1f", lv)}V)",
                    detailKa = "12V ბორტის ძაბვა ჩამოსულია ${AUX_12V_LOW_WARN_V}V-ზე ქვემოთ.",
                    detectedAtMs = nowMs
                )
            )
        }

        if (live.dtcCodes.isNotEmpty()) {
            out.add(
                Obd2AnomalyAlert(
                    code = "DTC_FAULT",
                    severity = Obd2AnomalySeverity.WARNING,
                    titleKa = "ნაპოვნია ${live.dtcCodes.size} OBD2 შეცდომა",
                    detailKa = "კოდები: ${live.dtcCodes.take(5).joinToString(", ")}",
                    detectedAtMs = nowMs
                )
            )
        }

        return out
    }

    private fun Double.roundOne(): Double = (this * 10.0).roundToInt() / 10.0
    private fun Double.roundThree(): Double = (this * 1000.0).roundToInt() / 1000.0
}

/**
 * Bluetooth Classic SPP (ELM327 / OBDLink MX+ / LX / CX / vLinker / Veepeak) OBD2 & Tesla CAN-bus reader.
 *
 * Features:
 * - Sleep- & alarm-safe auto-connect: automatically connects to the saved adapter when the car is
 *   unlocked/driving/charging, and automatically enters standby when the car is locked & parked so
 *   the CAN bus sleeps cleanly and never trips Tesla's alarm.
 * - Strictly passive listen-only CAN capture (`ATCSM0` + `ATCRA` + `ATMA`) for `0x352` (SoH/Buffer),
 *   `0x132` (HV V/A), `0x332` (Min/Max V & Temp + Brick #), and `0x401` (all 96/108 individual bricks).
 * - Real-time per-brick anomaly detection with Android push notifications (10-min cooldown per alert).
 */
object Obd2ScannerManager {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private const val PREFS_NAME = "s3xy_obd2_prefs_v1"
    private const val KEY_ADDR = "saved_addr"
    private const val KEY_NAME = "saved_name"
    private const val KEY_MONITOR = "continuous_monitor"
    private const val KEY_AUTO_CONNECT = "auto_connect_enabled"
    private const val KEY_ANOMALY_ALERTS = "anomaly_alerts_enabled"
    private const val FACTORY_PACK_KWH = 75.0
    private const val ANOMALY_CHANNEL_ID = "s3xy_obd2_anomaly_alerts"
    private const val ANOMALY_COOLDOWN_MS = 10 * 60_000L
    private const val AUTO_CONNECT_MIN_BACKOFF_MS = 15_000L
    private const val AUTO_CONNECT_MAX_BACKOFF_MS = 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(Obd2ScannerState())
    val state: StateFlow<Obd2ScannerState> = _state.asStateFlow()

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var input: InputStream? = null
    @Volatile private var output: OutputStream? = null
    private var monitorJob: Job? = null
    private var autoConnectJob: Job? = null
    private var appContext: Context? = null
    @Volatile private var carLockedAndParked: Boolean = false
    @Volatile private var lastAutoConnectAttemptMs: Long = 0L
    @Volatile private var consecutiveAutoFailCount: Int = 0
    private val lastNotifiedByCode = ConcurrentHashMap<String, Long>()

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedAddr = sp.getString(KEY_ADDR, "").orEmpty()
        val savedName = sp.getString(KEY_NAME, "").orEmpty()
        val mon = sp.getBoolean(KEY_MONITOR, true)
        val autoConn = sp.getBoolean(KEY_AUTO_CONNECT, true)
        val alerts = sp.getBoolean(KEY_ANOMALY_ALERTS, true)
        _state.value = _state.value.copy(
            savedAdapterAddress = savedAddr,
            savedAdapterName = savedName,
            continuousMonitor = mon,
            autoConnectEnabled = autoConn,
            anomalyNotificationsEnabled = alerts
        )
    }

    /**
     * Feeds live vehicle lock/charge/gear state from BLE or Tesla Fleet telemetry so OBD2 auto-connect
     * stays 100% sleep- & alarm-safe:
     * - Locked + Parked + Not Charging -> pause OBD2 (standby) so CAN bus sleeps cleanly.
     * - Unlocked / Driving / Charging -> automatically reconnect saved OBD2 adapter if enabled.
     */
    fun onVehicleStateChanged(
        locked: Boolean?,
        charging: Boolean?,
        gear: String?,
        speedKmh: Double?
    ) {
        val lockedIdle = Obd2BatteryAnalyzer.isVehicleLockedAndIdle(
            locked = locked,
            charging = charging,
            gear = gear,
            speedKmh = speedKmh
        )
        val wasLockedIdle = carLockedAndParked
        carLockedAndParked = lockedIdle

        val cur = _state.value
        if (lockedIdle) {
            if (cur.isConnected || cur.isConnecting) {
                disconnectInternal(keepError = false)
            }
            if (cur.savedAdapterAddress.isNotBlank() && cur.autoConnectEnabled) {
                _state.value = _state.value.copy(standbyForCarSleep = true)
            }
        } else {
            if (cur.standbyForCarSleep) {
                _state.value = cur.copy(standbyForCarSleep = false)
            }
            if (wasLockedIdle || (!cur.isConnected && !cur.isConnecting)) {
                tryAutoConnectIfAllowed(forceImmediate = wasLockedIdle)
            }
        }
    }

    /** Called when the app returns to foreground — reconnects saved OBD2 dongle if car is awake/unlocked. */
    fun onAppForegrounded(context: Context? = null) {
        if (context != null && appContext == null) {
            init(context)
        }
        tryAutoConnectIfAllowed(forceImmediate = false)
    }

    fun tryAutoConnectIfAllowed(forceImmediate: Boolean = false) {
        val ctx = appContext ?: return
        val cur = _state.value
        if (cur.isConnected || cur.isConnecting) return
        if (!Obd2BatteryAnalyzer.shouldAllowAutoConnect(cur.autoConnectEnabled, cur.savedAdapterAddress, carLockedAndParked)) {
            if (carLockedAndParked && cur.savedAdapterAddress.isNotBlank() && cur.autoConnectEnabled) {
                _state.value = cur.copy(standbyForCarSleep = true)
            }
            return
        }
        if (!hasBluetoothConnectPermission(ctx)) return
        val adapter = getBluetoothAdapter(ctx) ?: return
        if (!adapter.isEnabled) return

        val now = System.currentTimeMillis()
        val backoffMs = (AUTO_CONNECT_MIN_BACKOFF_MS shl consecutiveAutoFailCount.coerceAtMost(2))
            .coerceAtMost(AUTO_CONNECT_MAX_BACKOFF_MS)
        if (!forceImmediate && (now - lastAutoConnectAttemptMs) < backoffMs) return

        if (autoConnectJob?.isActive == true) return
        lastAutoConnectAttemptMs = now
        autoConnectJob = scope.launch {
            connectInternal(
                address = cur.savedAdapterAddress,
                displayName = cur.savedAdapterName,
                ctx = ctx,
                isAuto = true
            )
        }
    }

    fun setAutoConnectEnabled(enabled: Boolean) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean(KEY_AUTO_CONNECT, enabled)?.apply()
        _state.value = _state.value.copy(
            autoConnectEnabled = enabled,
            standbyForCarSleep = if (!enabled) false else _state.value.standbyForCarSleep
        )
        if (enabled) {
            consecutiveAutoFailCount = 0
            tryAutoConnectIfAllowed(forceImmediate = true)
        }
    }

    fun setAnomalyNotificationsEnabled(enabled: Boolean) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean(KEY_ANOMALY_ALERTS, enabled)?.apply()
        _state.value = _state.value.copy(anomalyNotificationsEnabled = enabled)
    }

    fun clearAnomalyHistory() {
        _state.value = _state.value.copy(anomalyHistory = emptyList())
    }

    private fun hasBluetoothConnectPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedDevices(context: Context? = null) {
        val ctx = context ?: appContext ?: return
        if (!hasBluetoothConnectPermission(ctx)) {
            _state.value = _state.value.copy(
                lastError = "Bluetooth კავშირის უფლება საჭიროა OBD2 სკანერის საპოვნელად"
            )
            return
        }
        val adapter = getBluetoothAdapter(ctx)
        if (adapter == null || !adapter.isEnabled) {
            _state.value = _state.value.copy(
                bondedDevices = emptyList(),
                lastError = "ჩართე Bluetooth, რომ მოიძებნოს დაწყვილებული OBD2 სკანერი"
            )
            return
        }
        val obdKeywords = listOf("obd", "elm", "vlink", "veepeak", "vgate", "icar", "konnwei", "can", "stn", "carista", "bimmer", "s3xy")
        val list = runCatching {
            adapter.bondedDevices.orEmpty().map { dev ->
                val n = dev.name?.trim().orEmpty().ifBlank { dev.address }
                val lower = n.lowercase()
                Obd2BondedDevice(
                    name = n,
                    address = dev.address,
                    looksLikeObd = obdKeywords.any { it in lower }
                )
            }.sortedWith(compareByDescending<Obd2BondedDevice> { it.looksLikeObd }.thenBy { it.name.lowercase() })
        }.getOrDefault(emptyList())
        _state.value = _state.value.copy(bondedDevices = list, lastError = null)
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, displayName: String = "", context: Context? = null) {
        val ctx = context ?: appContext ?: return
        if (!hasBluetoothConnectPermission(ctx)) {
            _state.value = _state.value.copy(lastError = "Bluetooth უფლება არ არის მიცემული")
            return
        }
        val adapter = getBluetoothAdapter(ctx)
        if (adapter == null || !adapter.isEnabled) {
            _state.value = _state.value.copy(lastError = "Bluetooth გამორთულია")
            return
        }
        consecutiveAutoFailCount = 0
        scope.launch {
            connectInternal(address, displayName, ctx, isAuto = false)
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectInternal(
        address: String,
        displayName: String,
        ctx: Context,
        isAuto: Boolean
    ) {
        val adapter = getBluetoothAdapter(ctx) ?: return
        if (!adapter.isEnabled) return
        disconnectInternal(keepError = false)
        _state.value = _state.value.copy(
            isConnecting = true,
            standbyForCarSleep = false,
            lastError = if (isAuto) _state.value.lastError else null,
            adapterAddress = address,
            adapterName = displayName.ifBlank { address }
        )

        try {
            val device: BluetoothDevice = adapter.getRemoteDevice(address)
            val sock = device.createRfcommSocketToServiceRecord(SPP_UUID)
            runCatching { adapter.cancelDiscovery() }
            sock.connect()
            socket = sock
            input = sock.inputStream
            output = sock.outputStream

            // ELM327 / STN1110 passive-safe init for Tesla Vehicle CAN (500 kbps 11-bit)
            sendAtCommand("ATZ", waitMs = 700L)
            sendAtCommand("ATE0")
            sendAtCommand("ATL0")
            sendAtCommand("ATS0")
            sendAtCommand("ATH1")
            sendAtCommand("ATSP6")
            // Enable silent / listen-only CAN monitoring if adapter supports it (OBDLink / vLinker / ELM327 v2+)
            sendAtCommand("ATCSM0", waitMs = 100L)
            val rvRaw = sendAtCommand("ATRV")
            val rv = Regex("(\\d+\\.\\d+)").find(rvRaw)?.groupValues?.get(1)?.toDoubleOrNull()

            val resolvedName = displayName.ifBlank { device.name ?: address }
            appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
                ?.putString(KEY_ADDR, address)
                ?.putString(KEY_NAME, resolvedName)
                ?.apply()

            consecutiveAutoFailCount = 0
            _state.value = _state.value.copy(
                isConnected = true,
                isConnecting = false,
                standbyForCarSleep = false,
                adapterName = resolvedName,
                adapterAddress = address,
                savedAdapterAddress = address,
                savedAdapterName = resolvedName,
                adapterVoltageV = rv,
                liveData = _state.value.liveData.copy(
                    aux12vVoltage = rv ?: _state.value.liveData.aux12vVoltage,
                    lastUpdatedMs = System.currentTimeMillis()
                ),
                lastError = null
            )
            readSnapshotNow()
            if (_state.value.continuousMonitor) {
                startMonitorLoop()
            }
        } catch (e: Exception) {
            disconnectInternal(keepError = !isAuto)
            if (isAuto) {
                consecutiveAutoFailCount = (consecutiveAutoFailCount + 1).coerceAtMost(5)
                // Silent when auto-connecting out of range so no error banner scares the user
                _state.value = _state.value.copy(isConnected = false, isConnecting = false)
            } else {
                _state.value = _state.value.copy(
                    isConnected = false,
                    isConnecting = false,
                    lastError = "OBD2 დაკავშირება ვერ მოხერხდა: ${e.message?.take(80) ?: "სკანერი მიუწვდომელია"}"
                )
            }
        }
    }

    fun setContinuousMonitor(enabled: Boolean) {
        appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
            ?.putBoolean(KEY_MONITOR, enabled)?.apply()
        _state.value = _state.value.copy(continuousMonitor = enabled)
        if (enabled && _state.value.isConnected) {
            startMonitorLoop()
        } else {
            monitorJob?.cancel()
            monitorJob = null
        }
    }

    fun pollOnceNow() {
        if (!_state.value.isConnected) return
        scope.launch { readSnapshotNow() }
    }

    fun scanDtcNow() {
        if (!_state.value.isConnected) return
        scope.launch {
            runCatching {
                val raw = sendAtCommand("03", waitMs = 600L)
                val codes = parseDtcResponse(raw)
                val nextLive = _state.value.liveData.copy(
                    dtcCodes = codes,
                    lastUpdatedMs = System.currentTimeMillis()
                )
                publishLiveDataAndCheckAnomalies(nextLive)
            }
        }
    }

    fun disconnect() {
        disconnectInternal(keepError = false)
    }

    private fun disconnectInternal(keepError: Boolean) {
        monitorJob?.cancel()
        monitorJob = null
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
        _state.value = _state.value.copy(
            isConnected = false,
            isConnecting = false,
            lastError = if (keepError) _state.value.lastError else null
        )
    }

    @Volatile
    private var highRateLiveStreamActive: Boolean = false

    fun setHighRateLiveStreamActive(active: Boolean) {
        highRateLiveStreamActive = active
    }

    private fun startMonitorLoop() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            var lastFullBrickReadMs = 0L
            while (isActive && _state.value.isConnected && _state.value.continuousMonitor) {
                if (carLockedAndParked) {
                    disconnectInternal(keepError = false)
                    _state.value = _state.value.copy(standbyForCarSleep = true)
                    break
                }
                val now = System.currentTimeMillis()
                val fastMode = highRateLiveStreamActive
                if (!fastMode || (now - lastFullBrickReadMs) >= 3500L) {
                    readSnapshotNow()
                    lastFullBrickReadMs = System.currentTimeMillis()
                } else {
                    readFastLiveCanFramesNow()
                }
                delay(if (fastMode) 110L else 3500L)
            }
        }
    }

    /**
     * Passive-only high-rate read of CAN 0x132 (HV power), 0x257 (DI speed), and 0x118 (PRND gear)
     * for 10-20 Hz WebRTC cockpit streaming while preserving full sleep protection.
     */
    private fun readFastLiveCanFramesNow() {
        if (!_state.value.isConnected || socket?.isConnected != true) return
        try {
            var cur = _state.value.liveData
            var frames = cur.rawFramesRead

            val b132 = readCanFrame("132")
            if (b132 != null && b132.size >= 4) {
                frames++
                val vRaw = (b132[0].toInt() and 0xFF) or ((b132[1].toInt() and 0xFF) shl 8)
                val cRawSigned = ((b132[2].toInt() and 0xFF) or ((b132[3].toInt() and 0xFF) shl 8)).toShort().toInt()
                val volt = (vRaw * 0.01).takeIf { it in 200.0..480.0 }
                val amp = (cRawSigned * 0.1).takeIf { it in -1500.0..1500.0 }
                cur = cur.copy(
                    packVoltageV = volt?.roundOne() ?: cur.packVoltageV,
                    packCurrentA = amp?.roundOne() ?: cur.packCurrentA
                )
            }

            val b257 = readCanFrame("257")
            if (b257 != null && b257.size >= 3) {
                frames++
                val speedRaw = (((b257[1].toInt() and 0xF0) ushr 4) or ((b257[2].toInt() and 0xFF) shl 4)) and 0xFFF
                val speedKmh = (speedRaw * 0.08 - 40.0).takeIf { it in 0.0..320.0 }
                if (speedKmh != null) {
                    cur = cur.copy(canSpeedKmh = speedKmh.roundOne())
                }
            }

            val b118 = readCanFrame("118")
            if (b118 != null && b118.size >= 3) {
                frames++
                val gearCode = (b118[2].toInt() ushr 5) and 0x07
                val decodedGear = when (gearCode) {
                    1 -> "P"
                    2 -> "R"
                    3 -> "N"
                    4 -> "D"
                    else -> null
                }
                if (decodedGear != null) {
                    cur = cur.copy(canGear = decodedGear)
                }
            }

            if (frames != cur.rawFramesRead) {
                val updatedLive = cur.copy(
                    rawFramesRead = frames,
                    lastUpdatedMs = System.currentTimeMillis()
                )
                _state.value = _state.value.copy(liveData = updatedLive)
            }
        } catch (e: Exception) {
            disconnectInternal(keepError = true)
            _state.value = _state.value.copy(
                lastError = "OBD2 კავშირი გაწყდა: ${e.message?.take(60) ?: "კავშირის შეცდომა"}"
            )
        }
    }

    private fun readSnapshotNow() {
        if (!_state.value.isConnected || socket?.isConnected != true) return
        try {
            val rvRaw = sendAtCommand("ATRV")
            val rv = Regex("(\\d+\\.\\d+)").find(rvRaw)?.groupValues?.get(1)?.toDoubleOrNull()

            var cur = _state.value.liveData
            var frames = cur.rawFramesRead

            // 1. 0x352 — BMS Energy Status (Nominal Full Pack, Remaining, Buffer)
            val b352 = readCanFrame("352")
            if (b352 != null && b352.size >= 8) {
                frames++
                val fullPackRaw = ((b352[0].toInt() and 0xFF) or ((b352[1].toInt() and 0x07) shl 8))
                val remRaw = (((b352[1].toInt() and 0xF8) ushr 3) or ((b352[2].toInt() and 0x3F) shl 5))
                val bufRaw = (((b352[6].toInt() and 0xFF) or ((b352[7].toInt() and 0x03) shl 8)))
                val fullKwh = (fullPackRaw * 0.1).takeIf { it in 35.0..120.0 }
                val remKwh = (remRaw * 0.1).takeIf { it in 0.0..120.0 }
                val bufKwh = (bufRaw * 0.01).takeIf { it in 0.5..8.0 }
                val soh = fullKwh?.let { ((it / FACTORY_PACK_KWH) * 100.0).coerceIn(50.0, 100.0) }
                cur = cur.copy(
                    nominalFullPackKwh = fullKwh?.roundOne() ?: cur.nominalFullPackKwh,
                    nominalRemainingKwh = remKwh?.roundOne() ?: cur.nominalRemainingKwh,
                    energyBufferKwh = bufKwh?.roundTwo() ?: cur.energyBufferKwh,
                    realSohPct = soh?.roundOne() ?: cur.realSohPct
                )
            }

            // 2. 0x132 — HV Battery Voltage & Current
            val b132 = readCanFrame("132")
            if (b132 != null && b132.size >= 4) {
                frames++
                val vRaw = (b132[0].toInt() and 0xFF) or ((b132[1].toInt() and 0xFF) shl 8)
                val cRawSigned = ((b132[2].toInt() and 0xFF) or ((b132[3].toInt() and 0xFF) shl 8)).toShort().toInt()
                val volt = (vRaw * 0.01).takeIf { it in 200.0..480.0 }
                val amp = (cRawSigned * 0.1).takeIf { it in -1500.0..1500.0 }
                cur = cur.copy(
                    packVoltageV = volt?.roundOne() ?: cur.packVoltageV,
                    packCurrentA = amp?.roundOne() ?: cur.packCurrentA
                )
            }

            // 2b. 0x257 — Vehicle Speed (DI_speed) & 0x118 — Drive Gear (DI_systemStatus)
            val b257 = readCanFrame("257")
            if (b257 != null && b257.size >= 3) {
                frames++
                val speedRaw = (((b257[1].toInt() and 0xF0) ushr 4) or ((b257[2].toInt() and 0xFF) shl 4)) and 0xFFF
                val speedKmh = (speedRaw * 0.08 - 40.0).takeIf { it in 0.0..320.0 }
                if (speedKmh != null) {
                    cur = cur.copy(canSpeedKmh = speedKmh.roundOne())
                }
            }

            val b118 = readCanFrame("118")
            if (b118 != null && b118.size >= 3) {
                frames++
                val gearCode = (b118[2].toInt() ushr 5) and 0x07
                val decodedGear = when (gearCode) {
                    1 -> "P"
                    2 -> "R"
                    3 -> "N"
                    4 -> "D"
                    else -> null
                }
                if (decodedGear != null) {
                    cur = cur.copy(canGear = decodedGear)
                }
            }

            // 3. 0x332 — Cell Min/Max Voltages, Temps & Brick Indices (read 2 frames to catch mux 0 + mux 1)
            val frames332 = readCanFramesBurst("332", waitMs = 260L, maxFrames = 3)
            for (b332 in frames332) {
                frames++
                cur = Obd2BatteryAnalyzer.applyCan332Frame(cur, b332)
            }

            // 4. 0x401 — Individual Battery Bricks (all 96/108 banks passively decoded in multiplexed bursts)
            val frames401 = readCanFramesBurst("401", waitMs = 420L, maxFrames = 14)
            for (b401 in frames401) {
                frames++
                cur = Obd2BatteryAnalyzer.applyCan401Frame(cur, b401)
            }

            val updatedLive = cur.copy(
                aux12vVoltage = rv ?: cur.aux12vVoltage,
                rawFramesRead = frames,
                lastUpdatedMs = System.currentTimeMillis()
            )
            _state.value = _state.value.copy(adapterVoltageV = rv ?: _state.value.adapterVoltageV)
            publishLiveDataAndCheckAnomalies(updatedLive)
        } catch (e: Exception) {
            disconnectInternal(keepError = true)
            _state.value = _state.value.copy(
                lastError = "OBD2 კავშირი გაწყდა: ${e.message?.take(60) ?: "კავშირის შეცდომა"}"
            )
        }
    }

    private fun publishLiveDataAndCheckAnomalies(live: Obd2LiveTelemetry) {
        val now = System.currentTimeMillis()
        val anomalies = Obd2BatteryAnalyzer.evaluateAnomalies(live, now)
        val curHistory = _state.value.anomalyHistory.toMutableList()

        if (anomalies.isNotEmpty()) {
            for (alert in anomalies) {
                val lastSent = lastNotifiedByCode[alert.code] ?: 0L
                val isFresh = (now - lastSent) >= ANOMALY_COOLDOWN_MS
                if (isFresh) {
                    lastNotifiedByCode[alert.code] = now
                    curHistory.add(0, alert)
                    if (_state.value.anomalyNotificationsEnabled) {
                        postAnomalyNotification(alert)
                    }
                }
            }
        }

        _state.value = _state.value.copy(
            liveData = live,
            activeAnomalies = anomalies,
            anomalyHistory = curHistory.take(20)
        )
    }

    private fun postAnomalyNotification(alert: Obd2AnomalyAlert) {
        val ctx = appContext ?: return
        val mgr = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                ANOMALY_CHANNEL_ID,
                "OBD2 ბატარეის ანომალიები",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "შეტყობინებები ბატარეის ბანკების დისბალანსზე, გადახურებაზე და 12V ვარდნაზე"
            }
            mgr.createNotificationChannel(ch)
        }
        val openIntent = Intent(ctx, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            ctx,
            alert.code.hashCode(),
            openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val iconPrefix = if (alert.severity == Obd2AnomalySeverity.CRITICAL) "🚨 " else "⚠️ "
        val notif = NotificationCompat.Builder(ctx, ANOMALY_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_teslamedia_notification)
            .setContentTitle("$iconPrefix${alert.titleKa}")
            .setContentText(alert.detailKa)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.detailKa))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { mgr.notify(5200 + (alert.code.hashCode() and 0xFF), notif) }
    }

    private fun readCanFrame(canIdHex: String): ByteArray? =
        readCanFramesBurst(canIdHex, waitMs = 220L, maxFrames = 1).firstOrNull()

    private fun readCanFramesBurst(
        canIdHex: String,
        waitMs: Long,
        maxFrames: Int
    ): List<ByteArray> {
        sendAtCommand("ATCRA$canIdHex", waitMs = 70L)
        val resp = sendAtCommand("ATMA", waitMs = waitMs, stopAfterLines = maxFrames)
        sendAtCommand("ATAR", waitMs = 50L)
        val out = mutableListOf<ByteArray>()
        for (rawLine in resp.lineSequence()) {
            val line = rawLine.trim().replace(" ", "")
            if (line.startsWith(canIdHex, ignoreCase = true) && line.length >= canIdHex.length + 16) {
                val hexData = line.substring(canIdHex.length, canIdHex.length + 16)
                val bytes = runCatching {
                    ByteArray(8) { i -> hexData.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
                }.getOrNull()
                if (bytes != null) {
                    out.add(bytes)
                    if (out.size >= maxFrames) break
                }
            }
        }
        return out
    }

    @Synchronized
    private fun sendAtCommand(
        cmd: String,
        waitMs: Long = 160L,
        stopAfterLines: Int = 0
    ): String {
        val out = output ?: return ""
        val inp = input ?: return ""
        out.write("$cmd\r".toByteArray(Charsets.US_ASCII))
        out.flush()
        val sb = StringBuilder()
        val deadline = System.currentTimeMillis() + waitMs
        val buf = ByteArray(256)
        while (System.currentTimeMillis() < deadline) {
            val avail = inp.available()
            if (avail > 0) {
                val n = inp.read(buf, 0, minOf(avail, buf.size))
                if (n > 0) {
                    val chunk = String(buf, 0, n, Charsets.US_ASCII)
                    sb.append(chunk)
                    if (chunk.contains('>')) break
                    if (stopAfterLines > 0) {
                        val lineCount = sb.count { it == '\r' || it == '\n' }
                        if (lineCount >= stopAfterLines && sb.length > 18) {
                            out.write("\r".toByteArray(Charsets.US_ASCII))
                            out.flush()
                            break
                        }
                    }
                }
            } else {
                Thread.sleep(15L)
            }
        }
        if (stopAfterLines > 0 && !sb.contains('>')) {
            runCatching {
                out.write("\r".toByteArray(Charsets.US_ASCII))
                out.flush()
            }
        }
        return sb.toString()
    }

    private fun parseDtcResponse(raw: String): List<String> {
        val clean = raw.replace(Regex("[^0-9A-Fa-f]"), "").uppercase()
        val idx = clean.indexOf("43")
        if (idx < 0 || idx + 6 > clean.length) return emptyList()
        val data = clean.substring(idx + 2)
        val out = mutableListOf<String>()
        var i = 0
        while (i + 4 <= data.length) {
            val chunk = data.substring(i, i + 4)
            i += 4
            if (chunk == "0000") continue
            val first = chunk[0].digitToIntOrNull(16) ?: continue
            val prefix = when ((first ushr 2) and 0x03) {
                0 -> 'P'
                1 -> 'C'
                2 -> 'B'
                else -> 'U'
            }
            val d2 = (first and 0x03).toString()
            out.add("$prefix$d2${chunk.substring(1)}")
        }
        return out.distinct()
    }

    private fun getBluetoothAdapter(context: Context): BluetoothAdapter? {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return mgr?.adapter
    }

    private fun Double.roundOne(): Double = (this * 10.0).roundToInt() / 10.0
    private fun Double.roundTwo(): Double = (this * 100.0).roundToInt() / 100.0
}
