package com.nexusui.launcher.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** An open connection to an ELM327: its reply stream and command stream. */
interface ElmLink : Closeable {
    val input: InputStream
    val output: OutputStream
    /** How the link was made, for error messages (Bluetooth LE: service and characteristics). */
    val description: String get() = ""
}

/**
 * A Bluetooth Low Energy ELM327 (the blue "ELM327 mini" clones, and others that phone apps such as YMOBD use). BLE has
 * no serial port: the adapter offers a characteristic to write commands to and one that notifies its replies. Those are
 * turned into the same input and output streams as a classic adapter's, so the rest of [ElmBluetoothSource] is shared.
 * No pairing: the adapter is found by a scan (Settings → Car → OBD).
 */
@SuppressLint("MissingPermission")
class ElmBleLink private constructor(private val gatt: BluetoothGatt) : ElmLink {
    private val replies = ByteQueue()
    private val writeDone = Semaphore(0)
    @Volatile private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var closed = false
    override var description = ""
        private set

    override val input: InputStream = object : InputStream() {
        override fun available() = replies.size()
        override fun read(): Int {
            while (true) {
                replies.poll()?.let { return it }
                if (closed) return -1
                Thread.sleep(5)
            }
        }
    }

    /**
     * Commands are sent on flush, in 20-byte pieces (the smallest BLE packet), each after the previous was confirmed.
     * Some head units never confirm a write (onCharacteristicWrite): after [CONFIRM_MS] the next piece goes anyway.
     */
    override val output: OutputStream = object : OutputStream() {
        private val pending = java.io.ByteArrayOutputStream()
        override fun write(b: Int) { pending.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) { pending.write(b, off, len) }
        override fun flush() {
            val bytes = pending.toByteArray().also { pending.reset() }
            val c = writeChar ?: throw IOException("Not connected")
            var i = 0
            while (i < bytes.size) {
                val part = bytes.copyOfRange(i, minOf(i + CHUNK, bytes.size))
                writeDone.drainPermits()
                if (!writeChunk(c, part)) throw IOException("The adapter didn't accept the command ($description)")
                writeDone.tryAcquire(CONFIRM_MS, TimeUnit.MILLISECONDS)
                i += CHUNK
            }
        }
    }

    private fun writeChunk(c: BluetoothGattCharacteristic, part: ByteArray): Boolean {
        val type = writeType(c)
        // A write is refused while the previous one is still going out: try again for a moment.
        repeat(50) {
            val ok = if (Build.VERSION.SDK_INT >= 33) gatt.writeCharacteristic(c, part, type) == BluetoothGatt.GATT_SUCCESS
            else @Suppress("DEPRECATION") run { c.writeType = type; c.value = part; gatt.writeCharacteristic(c) }
            if (ok) return true
            Thread.sleep(20)
        }
        return false
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { gatt.disconnect() }
        runCatching { gatt.close() }
    }

    /** Bytes notified by the adapter, read by [input]. */
    private class ByteQueue {
        private val q = ArrayDeque<Int>()
        @Synchronized fun add(bytes: ByteArray) { bytes.forEach { q.addLast(it.toInt() and 0xFF) } }
        @Synchronized fun poll(): Int? = q.removeFirstOrNull()
        @Synchronized fun size() = q.size
    }

    companion object {
        private const val CHUNK = 20
        /** How long a write waits for its confirmation before the next one goes anyway. */
        private const val CONFIRM_MS = 1_000L

        /**
         * Write with response when the adapter offers it (as YMOBD does): some head units never confirm, or even
         * drop, writes without response. Without response only when that's all the characteristic takes.
         */
        private fun writeType(c: BluetoothGattCharacteristic) =
            if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        /** Generic services every BLE device has (name, battery, device info): never the adapter's serial service. */
        private val GENERIC = setOf("1800", "1801", "180a", "180f")

        /** Serial services ELM327 clones are known to use, tried first: FFF0 (FFF1/FFF2), FFE0 (FFE1), 18F0 (2AF0/2AF1). */
        private val KNOWN = listOf("fff0", "ffe0", "18f0")

        private fun short(u: UUID) = u.toString().substring(4, 8).lowercase()

        /**
         * Connects to the BLE adapter at [address], finds its serial characteristics and turns its notifications on.
         * Throws with a message for the user when it can't.
         */
        suspend fun connect(context: Context, address: String): ElmBleLink {
            val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
                ?: throw IllegalStateException("Android can't reach this head unit's Bluetooth")
            if (!adapter.isEnabled) throw IllegalStateException("Bluetooth is off")
            val device = adapter.getRemoteDevice(address)
            val connected = CompletableDeferred<Unit>()
            val discovered = CompletableDeferred<Unit>()
            val subscribed = CompletableDeferred<Unit>()
            var link: ElmBleLink? = null
            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) connected.complete(Unit)
                    else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        val e = IllegalStateException("The adapter disconnected (status $status)")
                        connected.completeExceptionally(e); discovered.completeExceptionally(e); subscribed.completeExceptionally(e)
                        link?.closed = true
                    }
                }
                override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                    if (status == BluetoothGatt.GATT_SUCCESS) discovered.complete(Unit)
                    else discovered.completeExceptionally(IllegalStateException("Couldn't read the adapter's services (status $status)"))
                }
                override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
                    if (status == BluetoothGatt.GATT_SUCCESS) subscribed.complete(Unit)
                    else subscribed.completeExceptionally(IllegalStateException("The adapter refused to send its replies (status $status)"))
                }
                override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                    link?.writeDone?.release()
                }
                // Android 13+ hands the value over; older versions keep it in the characteristic.
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                    link?.replies?.add(value)
                }
                @Deprecated("Before Android 13")
                override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                    @Suppress("DEPRECATION")
                    if (Build.VERSION.SDK_INT < 33) c.value?.let { link?.replies?.add(it) }
                }
            }
            val gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                ?: throw IllegalStateException("Couldn't start a Bluetooth LE connection")
            val l = ElmBleLink(gatt).also { link = it }
            try {
                withTimeout(15_000) { connected.await() }
                gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                if (!gatt.discoverServices()) throw IllegalStateException("Couldn't read the adapter's services")
                withTimeout(10_000) { discovered.await() }
                val (notify, write) = serialPair(gatt)
                    ?: throw IllegalStateException("This Bluetooth device isn't an OBD adapter (no serial service found)")
                l.writeChar = write
                val mode = if (writeType(write) == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) "with response" else "without response"
                l.description = "service ${short(notify.service.uuid).uppercase()}, commands to ${short(write.uuid).uppercase()} $mode, " +
                    "replies from ${short(notify.uuid).uppercase()}"
                gatt.setCharacteristicNotification(notify, true)
                val cccd = notify.getDescriptor(CCCD)
                if (cccd != null) {
                    val on = if (notify.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0)
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    val started = if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(cccd, on) == BluetoothGatt.GATT_SUCCESS
                    else @Suppress("DEPRECATION") run { cccd.value = on; gatt.writeDescriptor(cccd) }
                    if (!started) throw IllegalStateException("The adapter refused to send its replies")
                    withTimeout(5_000) { subscribed.await() }
                }
                return l
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                l.close()
                throw IllegalStateException(
                    "Couldn't connect to the adapter over Bluetooth LE. Make sure no phone app (like YMOBD) is connected to it: it accepts one device at a time"
                )
            } catch (e: Exception) {
                l.close(); throw e
            }
        }

        /** The adapter's reply (notify) and command (write) characteristics: a known serial service first, else any service with both. */
        private fun serialPair(gatt: BluetoothGatt): Pair<BluetoothGattCharacteristic, BluetoothGattCharacteristic>? {
            val services = gatt.services.filter { short(it.uuid) !in GENERIC }
                .sortedBy { s -> KNOWN.indexOf(short(s.uuid)).let { if (it < 0) KNOWN.size else it } }
            for (s in services) {
                val chars = s.characteristics
                val notify = chars.firstOrNull {
                    it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                } ?: continue
                // A separate write characteristic if there is one (FFF2 beside FFF1), else the notifying one itself (FFE1);
                // one that takes writes with response first, as YMOBD picks.
                val others = chars.filter { it !== notify && it.writable() }
                val write = others.firstOrNull { it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 }
                    ?: others.firstOrNull() ?: notify.takeIf { it.writable() } ?: continue
                return notify to write
            }
            return null
        }

        private fun BluetoothGattCharacteristic.writable() =
            properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0

        /**
         * Nearby BLE devices with a name (address to name), likely OBD adapters first, updated as they're found.
         * Collect for a few seconds; cancelling stops the scan. Needs Nearby devices (Android 12+) or location permission.
         */
        fun scan(context: Context): Flow<List<Pair<String, String>>> = callbackFlow {
            val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner
            if (scanner == null) { close(IllegalStateException("Bluetooth is off")); return@callbackFlow }
            val found = LinkedHashMap<String, String>()
            val cb = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull()
                    if (name.isNullOrBlank() || found[result.device.address] == name) return
                    found[result.device.address] = name
                    trySend(found.entries.map { it.key to it.value }.sortedByDescending { (_, n) -> obdLike(n) })
                }
                override fun onScanFailed(errorCode: Int) { close(IllegalStateException("Bluetooth search failed (error $errorCode)")) }
            }
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, cb)
            awaitClose { runCatching { scanner.stopScan(cb) } }
        }

        fun obdLike(name: String) = listOf("OBD", "ELM", "V-LINK", "VLINK", "VGATE", "ICAR").any { name.contains(it, ignoreCase = true) }
    }
}
