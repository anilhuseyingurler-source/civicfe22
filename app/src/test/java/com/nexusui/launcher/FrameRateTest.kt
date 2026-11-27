package com.nexusui.launcher

import com.nexusui.launcher.system.FrameRate
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameRateTest {
    @Test fun readsFramesASecondAndTheShareOfSlowOnes() {
        val r = FrameRate.reading(frames = 120, slow = 6, car3d = 60, worstNs = 84_000_000, elapsedNs = 2_000_000_000)
        assertEquals(60, r.uiFps); assertEquals(5, r.slowPct); assertEquals(30, r.car3dFps); assertEquals(84, r.worstMs)
    }

    @Test fun nothingDrawn() {
        val r = FrameRate.reading(0, 0, 0, 0, 1_000_000_000)
        assertEquals(0, r.uiFps); assertEquals(0, r.slowPct); assertEquals(0, r.car3dFps)
        assertEquals(0, FrameRate.reading(0, 0, 0, 0, 0).uiFps)
    }

    @Test fun timeThe3dFramesHeldTheUiThread() {
        val r = FrameRate.reading(frames = 6, slow = 6, car3d = 5, worstNs = 380_000_000, elapsedNs = 1_000_000_000, car3dBusyNs = 900_000_000)
        assertEquals(180, r.car3dMs)
        assertEquals(0, FrameRate.reading(60, 0, 0, 20_000_000, 1_000_000_000, 0).car3dMs)
    }

    @Test fun aStillScreenIsNotAStutter() {
        // Route preview: 2 frames a second, one "slow" at 46 ms. Nothing visibly stutters.
        assertEquals(0, FrameRate.reading(2, 1, 0, 46_000_000, 1_000_000_000).level)
        assertEquals(2, FrameRate.reading(6, 6, 6, 337_000_000, 1_000_000_000).level)
        assertEquals(1, FrameRate.reading(100, 6, 0, 60_000_000, 1_000_000_000).level)
        assertEquals(0, FrameRate.reading(60, 1, 0, 60_000_000, 1_000_000_000).level)
    }
}
