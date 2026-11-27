package com.nexusui.launcher

import com.nexusui.launcher.obd.ElmParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ElmParserTest {
    @Test fun speed() = assertEquals(60, ElmParser.speedKmh("41 0D 3C\r\r>"))
    @Test fun speedNoSpaces() = assertEquals(60, ElmParser.speedKmh("410D3C>"))
    @Test fun speedAfterSearching() = assertEquals(0, ElmParser.speedKmh("SEARCHING...\r41 0D 00\r>"))
    @Test fun rpm() = assertEquals(1726, ElmParser.rpm("41 0C 1A F8"))
    @Test fun coolant() = assertEquals(85, ElmParser.coolantC("41 05 7D"))
    @Test fun coolantNegative() = assertEquals(-40, ElmParser.coolantC("41 05 00"))
    @Test fun noData() = assertNull(ElmParser.speedKmh("NO DATA\r>"))
    @Test fun unableToConnect() = assertNull(ElmParser.rpm("UNABLE TO CONNECT"))
    @Test fun wrongPid() = assertNull(ElmParser.speedKmh("41 0C 1A F8"))
    @Test fun atrv() = assertEquals(12.6, ElmParser.atrv("12.6V")!!, 0.001)
    @Test fun atrvSpaced() = assertEquals(14.1, ElmParser.atrv("14.1 V\r>")!!, 0.001)
    // 0x0001E240 = 123456 → 12,345.6 km
    @Test fun odometer() = assertEquals(12_345.6, ElmParser.odometerKm("41 A6 00 01 E2 40")!!, 0.001)
    @Test fun odometerShortOrNoData() { assertEquals(null, ElmParser.odometerKm("41 A6 00 01")); assertEquals(null, ElmParser.odometerKm("NO DATA")) }
    @Test fun multipleEcus() = assertEquals(55, ElmParser.speedKmh("41 0D 37\r41 0D 37\r>"))
    @Test fun extraPids() {
        assertEquals(50, ElmParser.loadPct("41 04 80"))
        assertEquals(100, ElmParser.throttlePct("41 11 FF"))
        assertEquals(34, ElmParser.intakeC("41 0F 4A"))
        assertEquals(6.4, ElmParser.mafGs("41 10 02 80")!!, 0.001)
        assertEquals(21.5, ElmParser.timingDeg("41 0E AB")!!, 0.001)
        assertEquals(0.0, ElmParser.fuelTrimPct("41 06 80", "06")!!, 0.001)
        assertEquals(-12.5, ElmParser.fuelTrimPct("41 07 70", "07")!!, 0.001)
        assertEquals(true, ElmParser.noData("NO DATA\r>"))
    }

    @Test fun unableToConnectIsNotUnsupported() {
        assertEquals(false, ElmParser.noData("SEARCHING...\rUNABLE TO CONNECT\r>"))
        assertEquals(true, ElmParser.linkLost("SEARCHING...\rUNABLE TO CONNECT\r>"))
        assertEquals(true, ElmParser.linkLost("BUS INIT: ...ERROR"))
        assertEquals(false, ElmParser.linkLost("41 0D 3C"))
    }

    @Test fun supportedPids() {
        // BE 1F A8 13: a typical petrol car.
        val s = ElmParser.supportedPids("41 00 BE 1F A8 13", 0x00)!!
        assertEquals(true, "01" in s)
        assertEquals(false, "02" in s)
        assertEquals(true, "05" in s)
        assertEquals(true, "0C" in s)
        assertEquals(true, "0D" in s)
        assertEquals(true, "10" in s)
        assertEquals(false, "08" in s)
        assertEquals(true, "20" in s)
        assertEquals(setOf("21", "2F"), ElmParser.supportedPids("41 20 80 02 00 00", 0x20))
        assertEquals(null, ElmParser.supportedPids("NO DATA", 0x20))
    }

    @Test fun responders() {
        assertEquals(listOf("7E8", "7E9"), ElmParser.responders("7E8 06 41 00 BE 3F A8 13 00\r7E9 06 41 00 98 18 80 01 00\r\r>"))
        assertEquals(emptyList<String>(), ElmParser.responders("NO DATA\r>"))
        assertEquals("7E0", ElmParser.requestAddress("7E8"))
        assertEquals("7E1", ElmParser.requestAddress("7E9"))
        assertEquals(null, ElmParser.requestAddress("7DF"))
    }

    @Test fun headersStripped() {
        // With ATH1 (as YMOBD sets it) each CAN line starts with the module's address and the byte count.
        assertEquals(750, ElmParser.rpm(ElmParser.stripHeaders("7E8 04 41 0C 0B B8 \r\r>")))
        assertEquals(42, ElmParser.speedKmh(ElmParser.stripHeaders("7E8 03 41 0D 2A 00 00 00 00\r>")))
        assertEquals("NO DATA\r\r>", ElmParser.stripHeaders("NO DATA\r\r>"))
        assertEquals("41 0D 2A\r>", ElmParser.stripHeaders("41 0D 2A\r>"))
    }

    @Test fun oneLine() {
        assertEquals("\"SEARCHING... / NO DATA\"", ElmParser.oneLine("SEARCHING...\rNO DATA\r\r>"))
        assertEquals("nothing", ElmParser.oneLine("\r>"))
    }

    @Test fun ecuAnswered() {
        assertEquals(true, ElmParser.ecuAnswered("SEARCHING...\r41 00 BE 3F B8 13\r>"))
        assertEquals(true, ElmParser.ecuAnswered("4100BE3FB813"))
        assertEquals(false, ElmParser.ecuAnswered("UNABLE TO CONNECT\r>"))
        assertEquals(false, ElmParser.ecuAnswered("NO DATA"))
    }
}
