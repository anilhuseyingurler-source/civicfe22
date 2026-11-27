package com.nexusui.launcher.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Bluetooth ELM327 adapter. Classic (SPP): pair the adapter in Android Bluetooth settings first
 * (PIN is usually 1234 or 0000), then pick it in the launcher's OBD settings. Bluetooth LE: found by a
 * search in the same settings, no pairing ([ElmBleLink]). Both give the same command and reply streams.
 */
class ElmBluetoothSource(
    private val context: android.content.Context,
    private val deviceAddress: String,
    /** A Bluetooth LE adapter ([ElmBleLink]): found by a scan, not paired. */
    private val ble: Boolean = false,
) : ObdSource {

    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")

    @SuppressLint("MissingPermission")
    override fun stream(link: ObdLink): Flow<ObdState> = flow {
        var data = ObdData()
        while (coroutineContext.isActive) {
            emit(ObdState(ObdStatus.CONNECTING, data))
            var socket: ElmLink? = null
            try {
                socket = if (ble) ElmBleLink.connect(context, deviceAddress) else {
                    @Suppress("DEPRECATION")
                    val adapter = BluetoothAdapter.getDefaultAdapter()
                        ?: throw IllegalStateException("Android can't reach this head unit's Bluetooth. Some units keep it in a separate module only their own Bluetooth app can use")
                    if (!adapter.isEnabled) throw IllegalStateException("Bluetooth is off")
                    val device = adapter.getRemoteDevice(deviceAddress)
                    if (device.bondState != BluetoothDevice.BOND_BONDED) {
                        throw IllegalStateException("Adapter isn't paired with this head unit. Pair it in Bluetooth settings (PIN 1234 or 0000)")
                    }
                    // Best effort: on Android 12+ this needs BLUETOOTH_SCAN, which the launcher doesn't ask for.
                    // Connecting works without it; a running scan only slows the connection down.
                    runCatching { adapter.cancelDiscovery() }
                    val s = connect(device)
                    object : ElmLink {
                        override val input: InputStream = s.inputStream
                        override val output: OutputStream = s.outputStream
                        override fun close() = s.close()
                    }
                }
                val input = socket.input
                val output = socket.output
                headers = false // ATZ turns them off
                // Vendor adapters (YMOBD's "OBDII") say what they are, and some give an unlock code ([ElmUnlock]).
                val versionRaw = send(output, input, "AT+VERSION", 1500)
                val version = ElmUnlock.parseVersion(versionRaw)
                val setup = listOf("ATZ", "ATE0", "ATL0", "ATS1", "ATH0", "ATSP0", "ATI").map { cmd ->
                    send(output, input, cmd, if (cmd == "ATZ") 2500 else 1500)
                }
                // Before the car is asked anything, as YMOBD does: without it that adapter answers only the
                // supported-PID list and NO DATA to every reading. An ordinary ELM327 answers "?".
                val unlockCmd = ElmUnlock.command(version)
                val unlockReply = send(output, input, unlockCmd, 2000)
                val unlockName = if (unlockCmd.startsWith("AT+SETCRYPT")) "AT+SETCRYPT" else "AT+CRYPT"
                val adapterName = if (version.known) version.label.ifEmpty { "vendor" } else "AT+VERSION ${ElmParser.oneLine(versionRaw, 20)}"
                adapterNote = "Adapter: $adapterName, $unlockName: ${ElmParser.oneLine(unlockReply, 20)}"
                // Not a word back from the adapter itself (before the car is even asked): over Bluetooth LE that's
                // the link, so say which characteristics were used.
                if (ble && setup.all { it.isBlank() }) {
                    throw IllegalStateException("The adapter isn't answering over Bluetooth LE (${socket.description})")
                }
                // Only "connected" once the car's computer answers, not just the adapter.
                emit(ObdState(ObdStatus.CONNECTING, data, "Adapter found, looking for the car's computer…"))
                val found = findProtocol(output, input)
                    ?: throw IllegalStateException("The adapter is connected but the car isn't answering. Turn the ignition on (or start the engine)")
                emit(ObdState(ObdStatus.CONNECTING, data, "Found the car's computer, tuning the connection…"))
                val mode = tuneTiming(output, input)
                val protocol = if (mode == null) found else "$found · $mode"
                // The car lists the PIDs it supports; trust that over guessing from NO DATA replies.
                // This also forgets "not supported" from an earlier attempt that may have been wrong.
                val supported = readSupported(output, input)
                data = data.copy(unsupported = ALL_POLLED.filter { pid -> supported.known(pid) && !supported.has(pid) }.toSet())
                emit(ObdState(ObdStatus.CONNECTED, data, protocol))

                var slowTick = 0
                var extTick = 0
                // Polls a PID unless the car said it doesn't support it. NO DATA only counts as "not
                // supported" when the car's own list doesn't cover the PID, and only once the car has
                // answered something else (so a hiccup can't hide a value for good).
                var answeredOnce = false
                suspend fun poll(pid: String) {
                    if (pid in data.unsupported) return
                    val raw = send(output, input, "01$pid")
                    data = if (ElmParser.noData(raw)) {
                        if (!supported.known(pid) && answeredOnce) data.copy(unsupported = data.unsupported + pid) else data
                    } else applyExtra(data, pid, raw)
                }
                var silent = 0
                while (coroutineContext.isActive) {
                    val speedRaw = send(output, input, "010D")
                    if (ElmParser.linkLost(speedRaw)) throw IllegalStateException("Lost contact with the car (${ElmParser.oneLine(speedRaw)})")
                    val speed = ElmParser.speedKmh(speedRaw)
                    val rpmRaw = send(output, input, "010C")
                    val rpm = ElmParser.rpm(rpmRaw)
                    data = data.copy(speedKmh = speed ?: data.speedKmh, rpm = rpm ?: data.rpm, sampleAtMs = System.currentTimeMillis())
                    if (speed != null || rpm != null) answeredOnce = true
                    // ~15 tries without a usable answer. The message carries the car's last replies so the problem
                    // can be diagnosed.
                    silent = if (speed == null && rpm == null) silent + 1 else 0
                    if (silent >= 15) {
                        val why = "Speed reply: ${ElmParser.oneLine(speedRaw)}, RPM reply: ${ElmParser.oneLine(rpmRaw)} ($protocol)"
                        // It answered before: the car went quiet (ignition off), so reconnect.
                        if (answeredOnce) throw IllegalStateException("The car stopped answering. $why")
                        // Never a reading on this connection, though adapter and car are talking: reconnecting
                        // only starts the same setup again, every few seconds. Stay connected and keep asking slowly.
                        emit(ObdState(ObdStatus.ERROR, data, "The car answers but sends no readings. $why"))
                        delay(10_000)
                        silent = 0
                        continue
                    }
                    // Air flow every other cycle, for fuel consumption (MAP + intake temp if there's no MAF sensor).
                    if (slowTick % 2 == 0) {
                        poll("10")
                        if ("10" in data.unsupported) poll("0B")
                    }
                    if (slowTick++ % 8 == 0) {
                        val coolant = ElmParser.coolantC(send(output, input, "0105"))
                        val volts = ElmParser.atrv(send(output, input, "ATRV"))
                        data = data.copy(coolantC = coolant ?: data.coolantC, batteryV = volts ?: data.batteryV)
                        poll("2F") // fuel tank level
                        poll("0F")
                    }
                    // The car's odometer, if it reports one: right away, then about every half minute.
                    if ((slowTick - 1) % ODOMETER_EVERY == 0) poll("A6")
                    if (link.extended.value) {
                        // One extra PID per cycle so speed and RPM stay responsive.
                        poll(EXTRA_PIDS[extTick++ % EXTRA_PIDS.size])
                    }
                    link.serve { cmd, t -> send(output, input, cmd, t) }
                    emit(ObdState(ObdStatus.CONNECTED, data, protocol))
                    delay(150)
                }
            } catch (e: Exception) {
                emit(ObdState(ObdStatus.ERROR, data, e.message ?: e.javaClass.simpleName))
                runCatching { socket?.close() }
                delay(5000) // retry
            } finally {
                runCatching { socket?.close() }
            }
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        val EXTRA_PIDS = listOf("04", "11", "0E", "06", "07")

        /** ~1 s reply timeout (default ~200 ms) with adaptive timing. */
        private val PATIENT = listOf("ATAT1", "ATST FF")

        /** Every PID the polling can mark "Not supported". */
        private val ALL_POLLED = EXTRA_PIDS + listOf("10", "0B", "0F", "2F", "A6")

        /** Polling cycles between odometer reads (a cycle takes a few hundred ms). */
        private const val ODOMETER_EVERY = 64

        /** ELM327 protocol numbers: CAN 11/500, 11/250, 29/500, 29/250, then ISO 9141, KWP, J1850. */
        val MANUAL_PROTOCOLS = listOf("6", "8", "7", "9", "3", "4", "5", "1", "2")

        fun applyExtra(d: ObdData, pid: String, raw: String): ObdData = when (pid) {
            "04" -> d.copy(loadPct = ElmParser.loadPct(raw) ?: d.loadPct)
            "11" -> d.copy(throttlePct = ElmParser.throttlePct(raw) ?: d.throttlePct)
            "0F" -> d.copy(intakeC = ElmParser.intakeC(raw) ?: d.intakeC)
            "10" -> d.copy(mafGs = ElmParser.mafGs(raw) ?: d.mafGs)
            "A6" -> d.copy(odometerKm = ElmParser.odometerKm(raw) ?: d.odometerKm)
            "0E" -> d.copy(timingDeg = ElmParser.timingDeg(raw) ?: d.timingDeg)
            "06" -> d.copy(stftPct = ElmParser.fuelTrimPct(raw, "06") ?: d.stftPct)
            "07" -> d.copy(ltftPct = ElmParser.fuelTrimPct(raw, "07") ?: d.ltftPct)
            "2F" -> d.copy(fuelPct = ElmParser.fuelLevelPct(raw) ?: d.fuelPct)
            "0B" -> d.copy(mapKpa = ElmParser.mapKpa(raw) ?: d.mapKpa)
            else -> d
        }
    }

    /**
     * Tries every way cheap ELM327 clones and head-unit Bluetooth stacks are known to accept, in order.
     * Many head units can't look up the adapter's SPP service record (it works on phones), so the last
     * two go straight to RFCOMM channel 1, the channel ELM327 clones use.
     */
    @SuppressLint("MissingPermission")
    private suspend fun connect(device: BluetoothDevice): BluetoothSocket {
        val attempts: List<() -> BluetoothSocket> = listOf(
            { device.createRfcommSocketToServiceRecord(sppUuid) },
            { device.createInsecureRfcommSocketToServiceRecord(sppUuid) },
            { channelSocket(device, "createRfcommSocket") },
            { channelSocket(device, "createInsecureRfcommSocket") },
        )
        var last: Exception? = null
        for (make in attempts) {
            var s: BluetoothSocket? = null
            try {
                s = make()
                s.connect()
                return s
            } catch (e: Exception) {
                last = e
                runCatching { s?.close() }
                delay(300) // let the stack release the link before the next try
            }
        }
        throw IllegalStateException(
            "Couldn't connect to the adapter. Make sure your phone isn't connected to it (it accepts one device at a time)" +
                (last?.message?.let { " — $it" } ?: "")
        )
    }

    private fun channelSocket(device: BluetoothDevice, method: String): BluetoothSocket =
        device.javaClass.getMethod(method, Int::class.javaPrimitiveType).invoke(device, 1) as BluetoothSocket

    /**
     * Finds an OBD protocol the car answers on. Automatic search first; cheap ELM327 clones often
     * fail it, so then each protocol is tried by hand (CAN first: every car sold since ~2008).
     * Returns the protocol's name, or null if the car never answers.
     */
    private suspend fun findProtocol(out: OutputStream, input: InputStream): String? {
        val auto = send(out, input, "0100", 12_000)
        if (!ElmParser.ecuAnswered(auto)) {
            // The first request after the search sometimes answers late; ask once more.
            if (!ElmParser.ecuAnswered(send(out, input, "0100", 6_000))) {
                val found = MANUAL_PROTOCOLS.firstOrNull { p ->
                    send(out, input, "ATSP$p", 1500)
                    ElmParser.ecuAnswered(send(out, input, "0100", if (p.toInt() <= 5) 8_000 else 4_000))
                } ?: return null
                send(out, input, "ATSP$found", 1500)
            }
        }
        val name = send(out, input, "ATDP", 1500).replace(">", "").replace("AUTO,", "").trim()
        return if (name.isBlank() || "?" in name) "Connected" else "Connected · $name"
    }

    /**
     * The adapter answers NO DATA when the car takes longer than its reply timeout (about 200 ms by
     * default). Some engine computers are slower, so after finding the protocol, try settings that
     * phone OBD apps use until engine RPM (or the supported-PID list) actually comes back.
     * Returns a short label for the settings that worked when they differ from the defaults.
     */
    private suspend fun tuneTiming(out: OutputStream, input: InputStream): String? {
        val num = send(out, input, "ATDPN", 1500).replace(">", "").trim().removePrefix("A").take(1)

        // Only engine data counts: another module (gearbox, ABS) can answer "0100" while the
        // engine computer stays silent.
        suspend fun works(): Boolean =
            ElmParser.rpm(send(out, input, "010C", 4_000)) != null || ElmParser.speedKmh(send(out, input, "010D", 4_000)) != null

        // First as phone apps such as YMOBD do it, which reads this Avanza through a cheap clone: the adapter's own
        // timing and the protocol it found, nothing else changed. Then the same with headers on (YMOBD's ATH1;
        // [send] reads the replies without them). On that clone, the timing settings below gave NO DATA for every
        // reading while the supported-PID list still came back.
        if (works()) return null
        send(out, input, "ATH1", 1500); headers = true
        if (works()) return "headers on"
        send(out, input, "ATH0", 1500); headers = false

        // Lock the protocol that was found, so a slow reply can't start a new search.
        if (num.isNotEmpty() && num[0] in "123456789ABC") send(out, input, "ATSP$num", 1500)
        // Patient timing: wait up to ~1 s; adaptive timing shortens it once replies come.
        PATIENT.forEach { send(out, input, it, 1500) }
        if (works()) return "patient timing"

        // Which modules answer at all? With headers on, each reply starts with its CAN address.
        val can11 = num == "6" || num == "8"
        val responders = if (can11) {
            send(out, input, "ATH1", 1500)
            ElmParser.responders(send(out, input, "0100", 4_000, keepHeaders = true)).also { send(out, input, "ATH0", 1500) }
        } else emptyList()

        send(out, input, "ATAT0", 1500)
        if (works()) return "fixed timing"
        send(out, input, "ATAT1", 1500)

        // Plain setup, as simple phone apps do it: adapter defaults, the protocol set directly
        // (no automatic search), echo off. Some clones misbehave after their own search.
        if (num.isNotEmpty()) {
            send(out, input, "ATD", 2_000)
            send(out, input, "ATE0", 1500)
            send(out, input, "ATSP$num", 1500)
            send(out, input, "ATST FF", 1500)
            if (works()) return "plain setup"
        }

        if (can11) {
            // Ask each module directly (request address = reply address - 8), the engine (7E0) first.
            val targets = (listOf("7E0") + responders.mapNotNull { ElmParser.requestAddress(it) }).distinct()
            for (t in targets) {
                send(out, input, "ATSH $t", 1500)
                if (works()) return "address $t"
            }
            send(out, input, "ATSH 7DF", 1500)
        }
        // Nothing helped: say who answered and what the engine computer says it supports, plus how it
        // answers a few other requests, so the next report shows where to look.
        val who = if (responders.isEmpty()) "" else ", answering: ${responders.joinToString()}"
        return "no engine reply$who. ${probe(out, input)}"
    }

    /**
     * Diagnostic summary for a car that answers 0100 but not RPM/speed: the PIDs it lists as
     * supported, and the reply to a few other forms of request (with a response count, other PIDs,
     * vehicle info), each shortened to fit the Status line.
     */
    private suspend fun probe(out: OutputStream, input: InputStream): String {
        val list = ElmParser.supportedPids(send(out, input, "0100", 4_000), 0x00)
        val supported = when {
            list == null -> "list unreadable"
            list.isEmpty() -> "lists nothing"
            else -> "lists " + list.filter { it != "20" }.joinToString(" ")
        }
        val tries = mutableListOf<String>()
        for (cmd in listOf("010C1", "0105", "0101", "0902")) {
            val r = send(out, input, cmd, 4_000)
            tries += "$cmd: " + if (ElmParser.noData(r)) "NO DATA" else ElmParser.oneLine(r, 24).trim('"')
        }
        return "Engine $supported. ${tries.joinToString(", ")}. $adapterNote"
    }

    /** What the adapter said about itself and to the unlock ([ElmUnlock]), for the Status line. */
    private var adapterNote = ""

    /** The car's own list of supported PIDs, per block of 32 (null block = couldn't read it). */
    private class Supported(val blocks: Map<Int, Set<String>?>) {
        private fun block(pid: String) = blocks[(pid.toInt(16) - 1) / 32 * 32]
        fun known(pid: String) = block(pid) != null
        fun has(pid: String) = block(pid)?.contains(pid) == true
    }

    private suspend fun readSupported(out: OutputStream, input: InputStream): Supported {
        val b00 = ElmParser.supportedPids(send(out, input, "0100", 3_000), 0x00)
        // PID 20 set means the car also has a list for 21-40 (fuel level is 2F).
        val b20 = if (b00?.contains("20") == true) ElmParser.supportedPids(send(out, input, "0120", 3_000), 0x20) else null
        // Each list says whether the next one exists; the odometer (A6) is in the A1-C0 list.
        val blocks = mutableMapOf(0x00 to b00, 0x20 to b20)
        var prev = b20
        for (base in intArrayOf(0x40, 0x60, 0x80, 0xA0)) {
            val list = if (prev?.contains("%02X".format(base)) == true) ElmParser.supportedPids(send(out, input, "01%02X".format(base), 3_000), base) else null
            blocks[base] = list
            prev = list ?: break
        }
        return Supported(blocks)
    }

    /** Throws away anything left over from a reply that came in after its timeout. */
    private fun drain(input: InputStream) {
        while (input.available() > 0) input.read()
    }

    /** Headers are on (ATH1, see [tuneTiming]): [send] takes them off the replies unless asked to keep them. */
    private var headers = false

    private suspend fun send(out: OutputStream, input: InputStream, cmd: String, timeoutMs: Long = 2500, keepHeaders: Boolean = false): String {
        drain(input) // so a late reply isn't read as the answer to this command
        out.write((cmd + "\r").toByteArray())
        out.flush()
        val sb = StringBuilder()
        val gotPrompt = withTimeoutOrNull(timeoutMs) { readUntilPrompt(input, sb) } ?: false
        if (!gotPrompt) {
            // Sending anything while the adapter is still busy aborts the request ("STOPPED") and
            // corrupts the next one. Wait for it to finish (up to 3 s more) before moving on.
            withTimeoutOrNull(3_000) { readUntilPrompt(input, StringBuilder()) }
        }
        return if (headers && !keepHeaders) ElmParser.stripHeaders(sb.toString()) else sb.toString()
    }

    /** Reads into [sb] until the ">" prompt. True when the prompt arrived, false if the stream closed. */
    private suspend fun readUntilPrompt(input: InputStream, sb: StringBuilder): Boolean {
        while (true) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0) return false
                if (c.toChar() == '>') return true
                sb.append(c.toChar())
            } else {
                delay(10)
            }
        }
    }
}
