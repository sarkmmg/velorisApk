package com.teslakey.companion.obd2

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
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
import java.util.UUID
import kotlin.math.roundToInt

data class Obd2BondedDevice(
    val name: String,
    val address: String,
    val looksLikeObd: Boolean
)

data class Obd2LiveTelemetry(
    val realSohPct: Double? = null,
    val nominalFullPackKwh: Double? = null,
    val nominalRemainingKwh: Double? = null,
    val energyBufferKwh: Double? = null,
    val packVoltageV: Double? = null,
    val packCurrentA: Double? = null,
    val cellMinV: Double? = null,
    val cellMaxV: Double? = null,
    val cellImbalanceMv: Int? = null,
    val cellMinTempC: Double? = null,
    val cellMaxTempC: Double? = null,
    val aux12vVoltage: Double? = null,
    val dtcCodes: List<String> = emptyList(),
    val rawFramesRead: Int = 0,
    val lastUpdatedMs: Long = 0L
)

data class Obd2ScannerState(
    val isConnected: Boolean = false,
    val isConnecting: Boolean = false,
    val continuousMonitor: Boolean = true,
    val adapterName: String = "",
    val adapterAddress: String = "",
    val savedAdapterAddress: String = "",
    val savedAdapterName: String = "",
    val protocolLabel: String = "ISO 15765-4 CAN (500 kbps)",
    val adapterVoltageV: Double? = null,
    val bondedDevices: List<Obd2BondedDevice> = emptyList(),
    val liveData: Obd2LiveTelemetry = Obd2LiveTelemetry(),
    val lastError: String? = null
)

/**
 * Bluetooth Classic SPP (ELM327 / OBDLink MX+ / LX / CX / vLinker / Veepeak) OBD2 & Tesla CAN-bus reader.
 * Provides live BMS SoH%, Nominal Full Pack, Energy Buffer, Cell Voltages/Imbalance, 12V and DTC scan.
 */
object Obd2ScannerManager {
    private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private const val PREFS_NAME = "s3xy_obd2_prefs_v1"
    private const val KEY_ADDR = "saved_addr"
    private const val KEY_NAME = "saved_name"
    private const val KEY_MONITOR = "continuous_monitor"
    private const val FACTORY_PACK_KWH = 75.0

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(Obd2ScannerState())
    val state: StateFlow<Obd2ScannerState> = _state.asStateFlow()

    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var input: InputStream? = null
    @Volatile private var output: OutputStream? = null
    private var monitorJob: Job? = null
    private var appContext: Context? = null

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        val sp = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val savedAddr = sp.getString(KEY_ADDR, "").orEmpty()
        val savedName = sp.getString(KEY_NAME, "").orEmpty()
        val mon = sp.getBoolean(KEY_MONITOR, true)
        _state.value = _state.value.copy(
            savedAdapterAddress = savedAddr,
            savedAdapterName = savedName,
            continuousMonitor = mon
        )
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
        disconnectInternal(keepError = false)
        _state.value = _state.value.copy(
            isConnecting = true,
            lastError = null,
            adapterAddress = address,
            adapterName = displayName.ifBlank { address }
        )

        scope.launch {
            try {
                val device: BluetoothDevice = adapter.getRemoteDevice(address)
                val sock = device.createRfcommSocketToServiceRecord(SPP_UUID)
                runCatching { adapter.cancelDiscovery() }
                sock.connect()
                socket = sock
                input = sock.inputStream
                output = sock.outputStream

                // ELM327 / STN1110 init sequence for Tesla CAN (500 kbps 11-bit)
                sendAtCommand("ATZ", waitMs = 700L)
                sendAtCommand("ATE0")
                sendAtCommand("ATL0")
                sendAtCommand("ATS0")
                sendAtCommand("ATH1")
                sendAtCommand("ATSP6")
                val rvRaw = sendAtCommand("ATRV")
                val rv = Regex("(\\d+\\.\\d+)").find(rvRaw)?.groupValues?.get(1)?.toDoubleOrNull()

                val resolvedName = displayName.ifBlank { device.name ?: address }
                appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)?.edit()
                    ?.putString(KEY_ADDR, address)
                    ?.putString(KEY_NAME, resolvedName)
                    ?.apply()

                _state.value = _state.value.copy(
                    isConnected = true,
                    isConnecting = false,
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
                disconnectInternal(keepError = true)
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
                _state.value = _state.value.copy(
                    liveData = _state.value.liveData.copy(
                        dtcCodes = codes,
                        lastUpdatedMs = System.currentTimeMillis()
                    )
                )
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

    private fun startMonitorLoop() {
        monitorJob?.cancel()
        monitorJob = scope.launch {
            while (isActive && _state.value.isConnected && _state.value.continuousMonitor) {
                readSnapshotNow()
                delay(3500L)
            }
        }
    }

    private fun readSnapshotNow() {
        if (!_state.value.isConnected || socket?.isConnected != true) return
        try {
            val rvRaw = sendAtCommand("ATRV")
            val rv = Regex("(\\d+\\.\\d+)").find(rvRaw)?.groupValues?.get(1)?.toDoubleOrNull()

            // Try reading Tesla Model 3/Y CAN IDs via ELM327 ATCRA passive capture
            var cur = _state.value.liveData
            var frames = cur.rawFramesRead

            // 0x352 — BMS Energy Status (Nominal Full Pack, Remaining, Buffer)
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
                    nominalFullPackKwh = fullKwh?.roundOne(),
                    nominalRemainingKwh = remKwh?.roundOne(),
                    energyBufferKwh = bufKwh?.roundTwo(),
                    realSohPct = soh?.roundOne()
                )
            }

            // 0x132 — HV Battery Voltage & Current
            val b132 = readCanFrame("132")
            if (b132 != null && b132.size >= 4) {
                frames++
                val vRaw = (b132[0].toInt() and 0xFF) or ((b132[1].toInt() and 0xFF) shl 8)
                val cRawSigned = ((b132[2].toInt() and 0xFF) or ((b132[3].toInt() and 0xFF) shl 8)).toShort().toInt()
                val volt = (vRaw * 0.01).takeIf { it in 200.0..480.0 }
                val amp = (cRawSigned * 0.1).takeIf { it in -1500.0..1500.0 }
                cur = cur.copy(
                    packVoltageV = volt?.roundOne(),
                    packCurrentA = amp?.roundOne()
                )
            }

            // 0x332 — Cell Voltages Min/Max & Cell Temps
            val b332 = readCanFrame("332")
            if (b332 != null && b332.size >= 6) {
                frames++
                val mode = b332[0].toInt() and 0x03
                if (mode == 1) {
                    val maxRaw = ((b332[1].toInt() and 0xFF) or ((b332[2].toInt() and 0x0F) shl 8))
                    val minRaw = (((b332[2].toInt() and 0xF0) ushr 4) or ((b332[3].toInt() and 0xFF) shl 4))
                    val maxV = (maxRaw * 0.002).takeIf { it in 2.5..4.35 }
                    val minV = (minRaw * 0.002).takeIf { it in 2.5..4.35 }
                    val deltaMv = if (maxV != null && minV != null) ((maxV - minV) * 1000.0).roundToInt().coerceAtLeast(0) else null
                    cur = cur.copy(
                        cellMinV = minV?.roundThree(),
                        cellMaxV = maxV?.roundThree(),
                        cellImbalanceMv = deltaMv
                    )
                } else if (mode == 0) {
                    val tMax = ((b332[2].toInt() and 0xFF) * 0.5 - 40.0).takeIf { it in -30.0..85.0 }
                    val tMin = ((b332[3].toInt() and 0xFF) * 0.5 - 40.0).takeIf { it in -30.0..85.0 }
                    cur = cur.copy(
                        cellMinTempC = tMin?.roundOne(),
                        cellMaxTempC = tMax?.roundOne()
                    )
                }
            }

            _state.value = _state.value.copy(
                adapterVoltageV = rv ?: _state.value.adapterVoltageV,
                liveData = cur.copy(
                    aux12vVoltage = rv ?: cur.aux12vVoltage,
                    rawFramesRead = frames,
                    lastUpdatedMs = System.currentTimeMillis()
                )
            )
        } catch (e: Exception) {
            disconnectInternal(keepError = true)
            _state.value = _state.value.copy(
                lastError = "OBD2 კავშირი გაწყდა: ${e.message?.take(60) ?: "კავშირის შეცდომა"}"
            )
        }
    }

    private fun readCanFrame(canIdHex: String): ByteArray? {
        sendAtCommand("ATCRA$canIdHex", waitMs = 80L)
        val resp = sendAtCommand("ATMA", waitMs = 240L, stopAfterFirstLine = true)
        sendAtCommand("ATAR", waitMs = 50L)
        val line = resp.lineSequence()
            .map { it.trim().replace(" ", "") }
            .firstOrNull { it.startsWith(canIdHex, ignoreCase = true) && it.length >= canIdHex.length + 16 }
            ?: return null
        val hexData = line.substring(canIdHex.length, canIdHex.length + 16)
        return runCatching {
            ByteArray(8) { i -> hexData.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    @Synchronized
    private fun sendAtCommand(
        cmd: String,
        waitMs: Long = 160L,
        stopAfterFirstLine: Boolean = false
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
                    if (stopAfterFirstLine && sb.contains('\r') && sb.length > 18) {
                        // Stop ATMA monitor cleanly
                        out.write("\r".toByteArray(Charsets.US_ASCII))
                        out.flush()
                        break
                    }
                }
            } else {
                Thread.sleep(15L)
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
    private fun Double.roundThree(): Double = (this * 1000.0).roundToInt() / 1000.0
}
