package com.nexusui.launcher

import com.nexusui.launcher.obd.ElmParser
import com.nexusui.launcher.obd.FuelMath
import com.nexusui.launcher.obd.FuelStore
import com.nexusui.launcher.obd.FuelTracker
import com.nexusui.launcher.obd.ObdData
import com.nexusui.launcher.obd.ObdDisplay
import com.nexusui.launcher.ui.home.keypad
import com.nexusui.launcher.obd.ObdState
import com.nexusui.launcher.obd.ObdStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelTest {
    @Test fun parsesLevelAndMap() {
        assertEquals(50, ElmParser.fuelLevelPct("41 2F 80"))
        assertEquals(100, ElmParser.fuelLevelPct("41 2F FF"))
        assertEquals(35, ElmParser.mapKpa("41 0B 23"))
    }

    @Test fun litresPerHour() {
        // 2.7 g/s of air is about a light cruise: ~0.89 L/h
        assertEquals(0.888, FuelMath.litresPerHour(2.7), 0.01)
    }

    @Test fun speedDensityIsPlausible() {
        // 1.5 L engine, wide open at 3000 rpm, 27 °C: roughly 35–40 g/s of air
        assertEquals(37.0, FuelMath.mafFromMap(100, 27, 3000, 1.5), 1.5)
        assertEquals(2.0, FuelMath.airFlow(ObdData(mafGs = 2.0), 1.5)!!, 0.0)
        assertNull(FuelMath.airFlow(ObdData(), 1.5))
    }

    @Test fun rangeAndEconomy() {
        assertEquals(12.5, FuelMath.kmPerLitre(25.0, 2.0)!!, 0.001)
        assertNull(FuelMath.kmPerLitre(0.5, 0.1))
        assertEquals(322, FuelMath.rangeKm(60, 43, 12.5))
    }

    @Test fun trackerIntegratesDistanceAndFuel() {
        val obd = MutableStateFlow(ObdState())
        var saved: Pair<Double, Double>? = null
        val store = object : FuelStore {
            override suspend fun load() = 0.0 to 0.0
            override suspend fun save(km: Double, litres: Double) { saved = km to litres }
        }
        val t = FuelTracker(CoroutineScope(Dispatchers.Unconfined), obd, { 43 }, { 1.5 }, store)
        // 60 km/h and 3.0 g/s for 10 minutes, sampled every second
        var ms = 1_000_000L
        repeat(601) {
            obd.value = ObdState(ObdStatus.CONNECTED, ObdData(speedKmh = 60, rpm = 2000, mafGs = 3.0, fuelPct = 50, sampleAtMs = ms))
            ms += 1000
        }
        val s = t.stats.value
        assertEquals(10.0, s.tripKm, 0.01)
        assertEquals(FuelMath.litresPerHour(3.0) / 6, s.tripLitres, 0.001)
        // 10 km of trip data is enough for the range (long-term average needs 20 km)
        assertEquals((0.5 * 43 * s.tripKmPerL!!).toInt(), s.rangeKm)
        assertEquals(10.0, saved!!.first, 1.01)
        t.resetTrip()
        assertEquals(0.0, t.stats.value.tripKm, 0.0)
    }

    @Test fun trackerSkipsGaps() {
        val obd = MutableStateFlow(ObdState())
        val store = object : FuelStore { override suspend fun load() = 0.0 to 0.0; override suspend fun save(km: Double, litres: Double) {} }
        val t = FuelTracker(CoroutineScope(Dispatchers.Unconfined), obd, { 43 }, { 1.5 }, store)
        obd.value = ObdState(ObdStatus.CONNECTED, ObdData(speedKmh = 60, mafGs = 3.0, sampleAtMs = 1_000))
        obd.value = ObdState(ObdStatus.CONNECTED, ObdData(speedKmh = 60, mafGs = 3.0, sampleAtMs = 600_000))
        assertEquals(0.0, t.stats.value.tripKm, 0.0)
    }

    /** 60 km/h and [maf] g/s for [seconds], sampled every second, starting at [startMs]. Returns the next time. */
    private fun drive(obd: MutableStateFlow<ObdState>, startMs: Long, seconds: Int, maf: Double, fuelPct: Int? = null): Long {
        var ms = startMs
        repeat(seconds + 1) {
            obd.value = ObdState(ObdStatus.CONNECTED, ObdData(speedKmh = 60, rpm = 2000, mafGs = maf, fuelPct = fuelPct, sampleAtMs = ms))
            ms += 1000
        }
        return ms
    }

    @Test fun tankEstimateFollowsFillUpsAndFuelBurned() {
        val obd = MutableStateFlow(ObdState())
        var savedTank: Double? = null
        val store = object : FuelStore {
            override suspend fun load() = 0.0 to 0.0
            override suspend fun save(km: Double, litres: Double) {}
            override suspend fun saveTank(litres: Double?) { savedTank = litres }
        }
        val t = FuelTracker(CoroutineScope(Dispatchers.Unconfined), obd, { 40 }, { 1.5 }, store)
        assertNull(t.stats.value.tankLitres)
        t.filledUp(null)
        assertEquals(40.0, t.stats.value.tankLitres!!, 0.0)
        assertEquals(40.0, savedTank!!, 0.0)
        // An hour at 30 g/s of air burns about 9.9 L.
        drive(obd, 1_000_000L, 3600, 30.0)
        val burned = FuelMath.litresPerHour(30.0)
        assertEquals(40.0 - burned, t.stats.value.tankLitres!!, 0.01)
        assertEquals(40.0 - burned, savedTank!!, 0.11)
        // The range now works from the estimate.
        assertEquals(FuelMath.rangeKm(FuelMath.tankPct(40.0 - burned, 40), 40, t.stats.value.tripKmPerL!!), t.stats.value.rangeKm)
        // Litres added, capped at the tank size.
        t.filledUp(5.0)
        assertEquals(45.0 - burned, t.stats.value.tankLitres!!, 0.01)
        t.filledUp(30.0)
        assertEquals(40.0, t.stats.value.tankLitres!!, 0.0)
    }

    @Test fun tankEstimateWaitsWhenTheCarReportsTheLevel() {
        val obd = MutableStateFlow(ObdState())
        val store = object : FuelStore { override suspend fun load() = 0.0 to 0.0; override suspend fun save(km: Double, litres: Double) {} }
        val t = FuelTracker(CoroutineScope(Dispatchers.Unconfined), obd, { 40 }, { 1.5 }, store)
        t.filledUp(null)
        drive(obd, 1_000_000L, 600, 30.0, fuelPct = 70)
        assertEquals(40.0, t.stats.value.tankLitres!!, 0.0)
    }

    @Test fun tankEstimateLoadsFromTheStore() {
        val obd = MutableStateFlow(ObdState())
        val store = object : FuelStore {
            override suspend fun load() = 0.0 to 0.0
            override suspend fun save(km: Double, litres: Double) {}
            override suspend fun loadTank() = 12.5
        }
        val t = FuelTracker(CoroutineScope(Dispatchers.Unconfined), obd, { 40 }, { 1.5 }, store)
        assertEquals(12.5, t.stats.value.tankLitres!!, 0.0)
        assertEquals(31, FuelMath.tankPct(12.5, 40))
    }

    @Test fun estimateFillsTheFuelLevelOnlyWhenMissing() {
        val live = ObdState(ObdStatus.CONNECTED, ObdData(rpm = 800))
        val est = ObdDisplay.withFuelEstimate(live, 20.0, 40)
        assertEquals(50, est.data.fuelPct)
        assertEquals(true, est.data.fuelEstimated)
        // The car's own reading wins; no fill-up means no level; nothing while disconnected.
        assertEquals(70, ObdDisplay.withFuelEstimate(live.copy(data = ObdData(fuelPct = 70)), 20.0, 40).data.fuelPct)
        assertNull(ObdDisplay.withFuelEstimate(live, null, 40).data.fuelPct)
        assertNull(ObdDisplay.withFuelEstimate(ObdState(), 20.0, 40).data.fuelPct)
    }

    @Test fun keypadTypesLitres() {
        fun type(vararg keys: String) = keys.fold("") { t, k -> keypad(t, k) }
        assertEquals("25.5", type("2", "5", ".", "5"))
        assertEquals("25.5", type("2", "5", ".", "5", "7")) // one decimal
        assertEquals("0.5", type(".", "5"))
        assertEquals("5", type("0", "5"))
        assertEquals("120", type("1", "2", "0", "4")) // three digits
        assertEquals("2", type("2", "5", "⌫"))
        assertEquals("2.", type("2", ".", "."))
    }

    @Test fun fuelOnArrival() {
        // 60 % lasts 300 km: 100 km more uses a third of it.
        assertEquals(40, FuelMath.arrivalPct(60, 300, 100.0))
        assertEquals(60, FuelMath.arrivalPct(60, 300, 0.0))
        // Longer than the range: below zero, so the card can warn.
        assertEquals(-20, FuelMath.arrivalPct(60, 300, 400.0))
        assertEquals(null, FuelMath.arrivalPct(null, 300, 10.0))
        assertEquals(null, FuelMath.arrivalPct(60, null, 10.0))
        assertEquals(null, FuelMath.arrivalPct(60, 0, 10.0))
    }
}
