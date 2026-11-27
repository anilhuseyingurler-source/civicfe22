package com.nexusui.launcher.obd

/**
 * Parses raw ELM327 responses. Pure Kotlin, unit tested.
 *
 * A response to "010D" (with echo/headers off) looks like "41 0D 3C" possibly followed
 * by ">" prompt, "SEARCHING..." lines, or several ECU replies. We look for the first
 * "41 <pid>" sequence and decode the following bytes.
 */
object ElmParser {
    private val hexByte = Regex("^[0-9A-Fa-f]{2}$")

    fun dataBytes(raw: String, pid: String): IntArray? {
        val pidByte = pid.takeLast(2).uppercase()
        // Normalise: remove prompt, split on whitespace / line breaks; tolerate responses with no spaces.
        val cleaned = raw.replace(">", " ").uppercase()
        val lines = cleaned.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        for (line in lines) {
            if (line.contains("NO DATA") || line.contains("ERROR") || line.contains("UNABLE")) continue
            val tokens = if (line.contains(' ')) line.split(Regex("\\s+")) else line.chunked(2)
            if (!tokens.all { hexByte.matches(it) }) continue
            for (i in 0 until tokens.size - 1) {
                if (tokens[i] == "41" && tokens[i + 1] == pidByte) {
                    return tokens.drop(i + 2).map { it.toInt(16) }.toIntArray()
                }
            }
        }
        return null
    }

    /** PID 0D: vehicle speed, km/h = A. */
    fun speedKmh(raw: String): Int? = dataBytes(raw, "0D")?.getOrNull(0)

    /** PID 0C: engine RPM = (256A + B) / 4. */
    fun rpm(raw: String): Int? = dataBytes(raw, "0C")?.let { b ->
        if (b.size < 2) null else (256 * b[0] + b[1]) / 4
    }

    /** PID 05: coolant temperature °C = A − 40. */
    fun coolantC(raw: String): Int? = dataBytes(raw, "05")?.getOrNull(0)?.minus(40)

    /**
     * PID A6: the car's odometer, (A·2²⁴ + B·2¹⁶ + C·2⁸ + D) / 10 km. Mostly cars from about 2019 on report it. Null if
     * the reply is short or out of range.
     */
    fun odometerKm(raw: String): Double? = dataBytes(raw, "A6")?.takeIf { it.size >= 4 }?.let { b ->
        ((b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()) / 10.0
    }?.takeIf { it in 0.0..MAX_ODOMETER_KM }

    /** Readings above this are a garbled reply, not a car's odometer. */
    const val MAX_ODOMETER_KM = 2_000_000.0

    /** PID 04: calculated engine load % = A × 100 / 255. */
    fun loadPct(raw: String): Int? = dataBytes(raw, "04")?.getOrNull(0)?.let { Math.round(it * 100 / 255f) }

    /** PID 11: throttle position % = A × 100 / 255. */
    fun throttlePct(raw: String): Int? = dataBytes(raw, "11")?.getOrNull(0)?.let { Math.round(it * 100 / 255f) }

    /** PID 0F: intake air temperature °C = A − 40. */
    fun intakeC(raw: String): Int? = dataBytes(raw, "0F")?.getOrNull(0)?.minus(40)

    /** PID 10: mass air flow g/s = (256A + B) / 100. */
    fun mafGs(raw: String): Double? = dataBytes(raw, "10")?.let { b -> if (b.size < 2) null else (256 * b[0] + b[1]) / 100.0 }

    /** PID 0E: timing advance ° before TDC = A / 2 − 64. */
    fun timingDeg(raw: String): Double? = dataBytes(raw, "0E")?.getOrNull(0)?.let { it / 2.0 - 64 }

    /** PID 06 / 07: short / long term fuel trim bank 1, % = A × 100 / 128 − 100. */
    fun fuelTrimPct(raw: String, pid: String): Double? = dataBytes(raw, pid)?.getOrNull(0)?.let { Math.round((it * 100 / 128.0 - 100) * 10) / 10.0 }

    /** PID 2F: fuel tank level % = A × 100 / 255. */
    fun fuelLevelPct(raw: String): Int? = dataBytes(raw, "2F")?.getOrNull(0)?.let { Math.round(it * 100 / 255f) }

    /** PID 0B: intake manifold absolute pressure, kPa = A. */
    fun mapKpa(raw: String): Int? = dataBytes(raw, "0B")?.getOrNull(0)

    /**
     * True when the ECU says it doesn't support the request. "UNABLE TO CONNECT" and bus errors are
     * not "unsupported": they mean the adapter can't reach the car at all (see [linkLost]).
     */
    fun noData(raw: String): Boolean = raw.uppercase().let { "NO DATA" in it && !linkLost(it) }

    /** True when the adapter can't talk to the car (ignition off, wrong protocol, bus fault). */
    fun linkLost(raw: String): Boolean = raw.uppercase().let { r ->
        LINK_ERRORS.any { it in r }
    }
    private val LINK_ERRORS = listOf("UNABLE TO CONNECT", "BUS INIT", "BUS ERROR", "CAN ERROR", "BUS BUSY", "FB ERROR", "DATA ERROR")

    /**
     * PIDs the car says it supports, from a "0100" / "0120" / "0140" reply: four bytes, one bit per
     * PID, most significant bit first (bit 7 of the first byte is PID base+1). Null if unreadable.
     */
    fun supportedPids(raw: String, base: Int): Set<String>? {
        val b = dataBytes(raw, "%02X".format(base))?.takeIf { it.size >= 4 } ?: return null
        val out = mutableSetOf<String>()
        for (i in 0 until 32) {
            if ((b[i / 8] shr (7 - i % 8)) and 1 == 1) out += "%02X".format(base + i + 1)
        }
        return out
    }

    /**
     * CAN addresses of the modules that answered a request sent with headers on (ATH1), e.g.
     * "7E8 06 41 00 BE 3F A8 13" -> 7E8. Only 11-bit addresses (three hex digits).
     */
    fun responders(raw: String): List<String> = raw.uppercase().replace(">", " ").split('\r', '\n')
        .map { it.trim().split(Regex("\\s+")) }
        .filter { t -> t.size >= 3 && Regex("^[0-9A-F]{3}$").matches(t[0]) && t.drop(1).all { hexByte.matches(it) } && "41" in t }
        .map { it[0] }.distinct()

    /**
     * A reply read with headers on (ATH1), as it reads with them off, so every parser takes it: each 11-bit CAN line
     * loses its address and length byte, "7E8 04 41 0C 0B B8" -> "41 0C 0B B8". Other lines stay as they are.
     */
    fun stripHeaders(raw: String): String = raw.split('\r').joinToString("\r") { line ->
        val t = line.trim().split(Regex("\\s+"))
        if (t.size >= 3 && Regex("^[0-9A-Fa-f]{3}$").matches(t[0]) && t.drop(1).all { hexByte.matches(it) }) {
            val len = t[1].toInt(16)
            val rest = t.drop(2)
            (if (len in 1..7 && rest.size >= len) rest.take(len) else t.drop(1)).joinToString(" ")
        } else line
    }

    /** The address to send requests to for a module that replies from [reply] (7E8 -> 7E0). */
    fun requestAddress(reply: String): String? = reply.toIntOrNull(16)?.takeIf { it in 0x7E8..0x7EF }?.let { "%03X".format(it - 8) }

    /** A raw reply on one line, for showing in the status when something goes wrong. */
    fun oneLine(raw: String, max: Int = 60): String {
        val s = raw.replace(">", "").split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" / ")
        return when {
            s.isEmpty() -> "nothing"
            s.length > max -> s.take(max) + "…"
            else -> "\"$s\""
        }
    }

    /** True when a "0100" reply shows the ECU answered (it lists the PIDs it supports). */
    fun ecuAnswered(raw: String): Boolean = dataBytes(raw, "00")?.let { it.size >= 4 } == true

    /** "ATRV" reply such as "12.6V" or "14.1 V". */
    fun atrv(raw: String): Double? =
        Regex("(\\d{1,2}(?:\\.\\d)?)\\s*V", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.toDoubleOrNull()
}
