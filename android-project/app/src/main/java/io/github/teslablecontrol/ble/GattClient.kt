package io.github.teslablecontrol.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import io.github.teslablecontrol.core.LinkException
import io.github.teslablecontrol.core.LinkFailure
import io.github.teslablecontrol.data.DiagnosticsLog
import io.github.teslablecontrol.protocol.transport.BleFraming
import io.github.teslablecontrol.protocol.transport.TeslaBle
import io.github.teslablecontrol.protocol.transport.TransportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * One GATT connection to the car's vehicle service. All callbacks arrive on a private thread, and
 * only one GATT operation runs at a time (Android silently drops overlapping ones). A disconnected
 * [BluetoothGatt] is always closed and never reused.
 */
@SuppressLint("MissingPermission") // Callers check BlePermissions first.
internal class GattClient(
    private val context: Context,
    private val device: BluetoothDevice,
    private val log: DiagnosticsLog,
    private val onChunk: (ByteArray) -> Unit,
    private val onClosed: () -> Unit,
) {
    private val thread = HandlerThread("tesla-ble-gatt", Process.THREAD_PRIORITY_URGENT_AUDIO).apply { start() }
    private val handler = Handler(thread.looper)
    private val connected = CompletableDeferred<Unit>()
    private val closed = CompletableDeferred<Unit>()
    private val operationLock = Mutex()

    private enum class PendingOp { MTU, DISCOVER, DESCRIPTOR_WRITE, CHAR_WRITE }
    private data class TaggedPending(val op: PendingOp, val deferred: CompletableDeferred<Int>)

    private val gattRef = java.util.concurrent.atomic.AtomicReference<BluetoothGatt?>(null)
    @Volatile private var pending: TaggedPending? = null
    @Volatile private var pendingRssi: CompletableDeferred<Int?>? = null
    @Volatile private var toVehicle: BluetoothGattCharacteristic? = null

    @Volatile
    var mtu: Int = BleFraming.DEFAULT_MTU
        private set

    val isOpen: Boolean get() = connected.isCompleted && !closed.isCompleted

    private fun completePending(op: PendingOp, status: Int) {
        val current = pending
        if (current != null && current.op == op) {
            current.deferred.complete(status)
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            log.info("Bluetooth state $newState (status $status)")
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connected.complete(Unit)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                val error = LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth link closed (status $status)")
                connected.completeExceptionally(error)
                pending?.deferred?.completeExceptionally(error)
                pendingRssi?.complete(null)
                gattRef.compareAndSet(g, null)
                closeGattSafely(g)
                markClosed()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) this@GattClient.mtu = mtu
            completePending(PendingOp.MTU, status)
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            completePending(PendingOp.DISCOVER, status)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            completePending(PendingOp.DESCRIPTOR_WRITE, status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            completePending(PendingOp.CHAR_WRITE, status)
        }

        override fun onReadRemoteRssi(g: BluetoothGatt, rssi: Int, status: Int) {
            pendingRssi?.complete(if (status == BluetoothGatt.GATT_SUCCESS) rssi else null)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == FROM_VEHICLE) onChunk(value.copyOf())
        }

        @Deprecated("Used before Android 13")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && characteristic.uuid == FROM_VEHICLE) {
                characteristic.value?.let { onChunk(it.copyOf()) }
            }
        }
    }

    /**
     * Connects and prepares the vehicle service. Always closes any stale [BluetoothGatt] and waits
     * 300ms before calling `device.connectGatt(..., TRANSPORT_LE)` so Android's BLE stack releases
     * prior GATT handles cleanly (prevents status 133 / 8 / 19 deadlocks).
     */
    suspend fun open(autoConnect: Boolean, timeout: Duration?) {
        try {
            val closedPrior = releaseAnyStaleGatt()
            val previousLocal = gattRef.getAndSet(null)
            if (previousLocal != null) {
                closeGattSafely(previousLocal)
            }
            if (closedPrior || previousLocal != null) {
                delay(GATT_CLOSE_SETTLE_MS)
            } else if (!autoConnect) {
                // Brief settle pause before opening a fresh direct GATT client
                delay(FAST_DIRECT_SETTLE_MS)
            }

            // Cancel any lingering BluetoothAdapter.startDiscovery() inquiry before opening BLE GATT
            runCatching {
                val adapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
                if (adapter?.isDiscovering == true) {
                    adapter.cancelDiscovery()
                }
            }

            // Use TRANSPORT_LE with our high-priority handler thread (API 26+ overload when available).
            @Suppress("DEPRECATION")
            val g = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                device.connectGatt(
                    context,
                    autoConnect,
                    callback,
                    BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK,
                    handler
                )
            } else {
                device.connectGatt(
                    context,
                    autoConnect,
                    callback,
                    BluetoothDevice.TRANSPORT_LE
                )
            } ?: throw LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth refused to connect")
            gattRef.set(g)
            synchronized(activeGattLock) {
                activeGatt = g
                activeClient = this
            }
            if (timeout == null) connected.await() else withTimeout(timeout) { connected.await() }

            // Use BALANCED priority on passive/background links so we never disturb the official Tesla app;
            // only use HIGH priority on explicit direct foreground commands.
            runCatching {
                g.requestConnectionPriority(
                    if (autoConnect) BluetoothGatt.CONNECTION_PRIORITY_BALANCED else BluetoothGatt.CONNECTION_PRIORITY_HIGH
                )
            }

            // A larger MTU means fewer writes per message; 23 bytes still works if refused.
            runCatching { operation(PendingOp.MTU, 5.seconds) { g.requestMtu(517) } }
                .onFailure { log.warn("MTU negotiation failed; using ${BleFraming.DEFAULT_MTU}") }
            log.info("MTU $mtu")

            if (operation(PendingOp.DISCOVER, 10.seconds) { g.discoverServices() } != BluetoothGatt.GATT_SUCCESS) {
                throw LinkException(LinkFailure.CONNECTION_FAILED, "service discovery failed")
            }
            var service = g.getService(SERVICE)
            if (service == null) {
                val officialInstalled = runCatching {
                    com.teslakey.companion.ble.OfficialTeslaCoexistence.isOfficialTeslaAppInstalled(context)
                }.getOrDefault(false)
                if (!officialInstalled) {
                    log.warn("Tesla service 0x0211 not in initial GATT cache; refreshing cache and retrying discovery")
                    refreshGattCache(g)
                    delay(GATT_CLOSE_SETTLE_MS)
                } else {
                    log.warn("Tesla service 0x0211 not in initial GATT cache; skipping OS-wide cache flush to protect official Tesla app")
                    delay(GATT_CLOSE_SETTLE_MS)
                }
                if (operation(PendingOp.DISCOVER, 10.seconds) { g.discoverServices() } == BluetoothGatt.GATT_SUCCESS) {
                    service = g.getService(SERVICE)
                }
            }
            val resolvedService = service
                ?: throw LinkException(LinkFailure.CONNECTION_FAILED, "this device is not a Tesla vehicle")
            toVehicle = resolvedService.getCharacteristic(TO_VEHICLE)
                ?: throw LinkException(LinkFailure.CONNECTION_FAILED, "vehicle write characteristic missing")
            val fromVehicle = resolvedService.getCharacteristic(FROM_VEHICLE)
                ?: throw LinkException(LinkFailure.CONNECTION_FAILED, "vehicle read characteristic missing")
            subscribe(g, fromVehicle)
            if (!autoConnect) {
                runCatching { g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
            }
        } catch (e: TimeoutCancellationException) {
            close()
            throw LinkException(LinkFailure.CONNECTION_FAILED, "timed out connecting to the car", e)
        } catch (e: CancellationException) {
            close()
            throw e
        } catch (e: Throwable) {
            close()
            throw when (e) {
                is SecurityException -> LinkException(LinkFailure.PERMISSION_MISSING, "Bluetooth permission missing", e)
                else -> e
            }
        }
    }

    private suspend fun subscribe(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        if (!g.setCharacteristicNotification(characteristic, true)) {
            throw LinkException(LinkFailure.CONNECTION_FAILED, "could not subscribe to the car")
        }
        val descriptor = characteristic.getDescriptor(CCCD)
            ?: throw LinkException(LinkFailure.CONNECTION_FAILED, "subscription descriptor missing")
        // The official connector uses indications; fall back to notifications if that's all there is.
        val value = if (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) {
            BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
        } else {
            BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        }
        val status = operation(PendingOp.DESCRIPTOR_WRITE, 5.seconds) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                g.writeDescriptor(descriptor)
            }
        }
        if (status != BluetoothGatt.GATT_SUCCESS) throw LinkException(LinkFailure.CONNECTION_FAILED, "subscription failed (status $status)")
    }

    /** Writes one chunk with response, suspending until the car acknowledges it. */
    suspend fun write(chunk: ByteArray) {
        val g = gattRef.get() ?: throw TransportException("not connected")
        val characteristic = toVehicle ?: throw TransportException("not connected")
        val status = try {
            operation(PendingOp.CHAR_WRITE, 5.seconds) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeCharacteristic(characteristic, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                        BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    characteristic.value = chunk
                    @Suppress("DEPRECATION")
                    g.writeCharacteristic(characteristic)
                }
            }
        } catch (e: TimeoutCancellationException) {
            close()
            throw TransportException("Bluetooth write timed out", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LinkException) {
            close()
            throw TransportException(e.message ?: "Bluetooth link closed", e)
        }
        if (status != BluetoothGatt.GATT_SUCCESS) {
            close()
            throw TransportException("Bluetooth write failed (status $status)")
        }
    }

    /** Reads the live BLE radio RSSI (dBm) for the active GATT link without closing on timeout. */
    suspend fun readRemoteRssi(): Int? {
        if (!isOpen) return null
        val g = gattRef.get() ?: return null
        return operationLock.withLock {
            if (!isOpen || gattRef.get() !== g) return@withLock null
            val deferred = CompletableDeferred<Int?>()
            pendingRssi = deferred
            try {
                if (!g.readRemoteRssi()) return@withLock null
                withTimeoutOrNull(2.seconds) { deferred.await() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            } finally {
                if (pendingRssi === deferred) pendingRssi = null
            }
        }
    }

    /**
     * Runs one GATT operation; [start] returns false if Android refused to start it (e.g.
     * ERROR_GATT_WRITE_REQUEST_BUSY). Retries brief transient busy states, and closes the GATT
     * handle if Android's internal busy flag stays wedged or an in-flight op times out / cancels
     * so subsequent commands transparently open a clean connection instead of failing forever.
     */
    private suspend fun operation(op: PendingOp, timeout: Duration, start: () -> Boolean): Int = operationLock.withLock {
        if (closed.isCompleted) throw LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth link closed")
        val result = CompletableDeferred<Int>()
        val tagged = TaggedPending(op, result)
        pending = tagged
        var started = false
        try {
            for (attempt in 0..BUSY_RETRY_DELAYS_MS.size) {
                if (closed.isCompleted) throw LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth link closed")
                if (start()) {
                    started = true
                    break
                }
                if (attempt < BUSY_RETRY_DELAYS_MS.size) {
                    val waitMs = BUSY_RETRY_DELAYS_MS[attempt]
                    log.warn("Bluetooth GATT busy (attempt ${attempt + 1}); retrying in ${waitMs}ms")
                    delay(waitMs)
                }
            }
            if (!started) {
                log.warn("Bluetooth GATT remained busy after retries; closing stale GATT handle")
                close()
                throw LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth was busy")
            }
            withTimeout(timeout) { result.await() }
        } catch (e: TimeoutCancellationException) {
            log.warn("Bluetooth GATT operation timed out; closing GATT handle to prevent busy deadlock")
            close()
            throw e
        } catch (e: CancellationException) {
            if (started && !result.isCompleted) {
                log.warn("Bluetooth GATT operation cancelled mid-flight; closing GATT handle")
                close()
            }
            throw e
        } finally {
            if (pending === tagged) pending = null
        }
    }

    suspend fun awaitClosed() = closed.await()

    /** Disconnects and releases the connection cleanly. Idempotent. */
    fun close() {
        val g = gattRef.getAndSet(null)
        if (g != null) {
            closeGattSafely(g)
        }
        markClosed()
    }

    private fun closeGattSafely(g: BluetoothGatt) {
        synchronized(activeGattLock) {
            if (activeGatt === g) activeGatt = null
            if (activeClient === this) activeClient = null
        }
        runCatching { g.disconnect() }
        runCatching { g.close() }
    }

    private fun refreshGattCache(g: BluetoothGatt) {
        runCatching {
            val method = g.javaClass.getMethod("refresh")
            method.invoke(g)
        }
    }

    private fun markClosed() {
        if (closed.complete(Unit)) {
            pending?.deferred?.completeExceptionally(LinkException(LinkFailure.CONNECTION_FAILED, "Bluetooth link closed"))
            pendingRssi?.complete(null)
            onClosed()
            thread.quitSafely()
        }
    }

    companion object {
        private const val GATT_CLOSE_SETTLE_MS = 350L
        private const val FAST_DIRECT_SETTLE_MS = 80L
        private val BUSY_RETRY_DELAYS_MS = longArrayOf(30L, 60L, 120L, 220L)
        private val activeGattLock = Any()
        @Volatile
        private var activeGatt: BluetoothGatt? = null
        @Volatile
        private var activeClient: GattClient? = null

        val SERVICE: UUID = UUID.fromString(TeslaBle.SERVICE_UUID)
        val TO_VEHICLE: UUID = UUID.fromString(TeslaBle.TO_VEHICLE_UUID)
        val FROM_VEHICLE: UUID = UUID.fromString(TeslaBle.FROM_VEHICLE_UUID)
        val CCCD: UUID = UUID.fromString(TeslaBle.CLIENT_CHARACTERISTIC_CONFIG_UUID)

        @SuppressLint("MissingPermission")
        internal fun releaseAnyStaleGatt(): Boolean {
            val (priorGatt, priorClient) = synchronized(activeGattLock) {
                (activeGatt to activeClient).also {
                    activeGatt = null
                    activeClient = null
                }
            }
            if (priorClient != null) {
                priorClient.close()
                return true
            }
            if (priorGatt != null) {
                runCatching { priorGatt.disconnect() }
                runCatching { priorGatt.close() }
                return true
            }
            return false
        }
    }
}
