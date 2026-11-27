package com.nexusui.launcher

import com.nexusui.launcher.obd.ElmUnlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ElmUnlockTest {
    private fun cipher(code: String, key: Long) = ElmUnlock.hex(ElmUnlock.cipher(code.toLong(16).toInt(), key.toInt()))

    /** Expected values come from running YMOBD's own JavaScript (util.js EDesEn_Crypt + int2hexStr) in Node. */
    @Test fun cipherMatchesYmobd() {
        val cases = listOf(
            Triple("12345678", "DEFEFEAD", "D6BEFEBD"),
            Triple("00000000", "0E7E7E7E", "32767676"),
            Triple("FFFFFFFF", "80FF7FFF", "80FF7FFF"),
            Triple("9A3C0F71", "F87B7F3F", "F07B7F3F"),
            Triple("7FFFFFFF", "F87F7FFF", "F87F7FFF"),
            Triple("80000001", "0EFF0100", "32F70100"),
            Triple("DEADBEEF", "80DE5FFA", "A0DE5FFA"),
            Triple("13579BDF", "9B9BF795", "BB9BF785"),
        )
        for ((code, withDefault, withOther) in cases) {
            assertEquals(code, withDefault, cipher(code, 641571454))
            assertEquals(code, withOther, cipher(code, 3133778550))
        }
    }

    @Test fun parsesVersion() {
        val v = ElmUnlock.parseVersion("AT+VERSION\rdevicename: OBDII\rdevicetype:OBDII\rversion:v1.0.3\rcustid:01430001\rcrypt:1A2B3C4D\r\r>")
        assertEquals("OBDII", v.type)
        assertEquals("v1.0.3", v.firmware)
        assertEquals("1A2B3C4D", v.crypt)
        assertEquals("OBDII v1.0.3", v.label)
    }

    @Test fun ordinaryElmAnswersQuestionMark() {
        val v = ElmUnlock.parseVersion("?\r\r>")
        assertFalse(v.known)
        assertNull(v.crypt)
        assertTrue(ElmUnlock.command(v, Random(1)).matches(Regex("AT\\+CRYPT[0-9A-F]{8}")))
    }

    @Test fun setCryptWhenTheAdapterGivesACode() {
        val v = ElmUnlock.parseVersion("devicetype:B02-Z\rcrypt:12345678\r>")
        assertEquals("AT+SETCRYPTDEFEFEAD", ElmUnlock.command(v))
    }

    @Test fun challengeStaysInYmobdsRange() {
        repeat(200) { seed ->
            val c = ElmUnlock.command(ElmUnlock.Version(null, null, null), Random(seed)).removePrefix("AT+CRYPT").toLong(16)
            assertTrue(c in 0x12345678L..0x7FFFFFFFL)
        }
    }
}
