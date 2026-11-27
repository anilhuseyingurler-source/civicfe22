package com.nexusui.launcher.obd

import kotlin.random.Random

/**
 * The handshake some vendor ELM327 adapters expect before they pass on live readings. The blue
 * "ELM327 mini" (named "OBDII") that YMOBD sells is one: without it, it answers the supported-PID
 * list (0100) but NO DATA to every reading.
 *
 * As YMOBD does it: `AT+VERSION` gives the adapter's details (`devicetype:`, `version:`, and on some
 * models `crypt:`). After ATZ and the usual setup, an adapter that gave a `crypt:` code is sent that
 * code enciphered (`AT+SETCRYPT`), any other one a random challenge (`AT+CRYPT`). An ordinary ELM327
 * answers "?" to both, which changes nothing.
 */
object ElmUnlock {
    /** YMOBD's key for plain OBD adapters (its project type 1, also its default). */
    const val KEY = 641571454

    /** What `AT+VERSION` told about the adapter; null fields weren't in the reply. */
    data class Version(val type: String?, val firmware: String?, val crypt: String?) {
        val known get() = type != null || firmware != null || crypt != null
        /** Short label for the Status line, e.g. "OBDII v1.0.3". */
        val label get() = listOfNotNull(type, firmware).joinToString(" ")
    }

    /** Reads the `key:value` lines of an `AT+VERSION` reply (spaces dropped, as YMOBD does). */
    fun parseVersion(raw: String): Version {
        val lines = raw.replace(">", "").replace(" ", "").replace("\n", "\r").split('\r').filter { it.isNotEmpty() }
        fun field(key: String) = lines.firstOrNull { "$key:" in it }?.substringAfter("$key:")?.takeIf { it.isNotEmpty() }
        return Version(field("devicetype"), field("version"), field("crypt"))
    }

    /** The command that unlocks the adapter: `AT+SETCRYPT` for a [Version.crypt] code, else `AT+CRYPT` with a random challenge. */
    fun command(version: Version, random: Random = Random.Default): String {
        val code = version.crypt?.toLongOrNull(16)
        return if (code != null) "AT+SETCRYPT" + hex(cipher(code.toInt(), KEY))
        // YMOBD's challenge range: 0x12345678 up to 0x7FFFFFFF.
        else "AT+CRYPT" + hex(0x12345678 + random.nextInt(1842063751))
    }

    /**
     * YMOBD's cipher (EDesEn_Crypt in its util.js), with JavaScript's 32-bit integer rules: shift counts
     * are taken mod 32 and `>>` keeps the sign, as Kotlin's `shl`/`shr` do.
     */
    fun cipher(e: Int, key: Int): Int {
        val a = e and 255
        val n = (e shr 8) and 255
        val i = (e shr 16) and 255
        val o = (e shr 24) and 255
        val r = (i shr (a / 50)) or ((n shl 2) xor (key shl (o / 12)))
        val s = (a shr (n / 63)) or ((key shl (o / 11)) xor (i shr 1))
        val d = (a shr (n / 46)) or ((key shl (a / 34)) xor o)
        val l = (n shl (o / 35)) or ((key shl (a / 49)) and (key shr 18))
        return ((l shl 24) and 0xFF000000.toInt()) or ((d shl 16) and 0xFF0000) or ((s shl 8) and 0xFF00) or (r and 0xFF)
    }

    fun hex(v: Int): String = "%08X".format(v)
}
