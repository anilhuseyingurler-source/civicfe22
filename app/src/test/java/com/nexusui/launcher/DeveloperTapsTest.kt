package com.nexusui.launcher

import com.nexusui.launcher.ui.settings.DeveloperTaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeveloperTapsTest {
    @Test fun countsQuickTapsAndStartsAgainAfterAPause() {
        assertEquals(1, DeveloperTaps.next(0, 0, 1_000))
        assertEquals(2, DeveloperTaps.next(1, 1_000, 1_400))
        assertEquals(1, DeveloperTaps.next(5, 1_000, 1_000 + DeveloperTaps.GAP_MS + 1))
    }

    @Test fun countsDownFromTheFourthTap() {
        assertNull(DeveloperTaps.message(3, on = false))
        assertEquals("4 taps away from developer mode", DeveloperTaps.message(4, on = false))
        assertEquals("1 tap away from developer mode", DeveloperTaps.message(7, on = false))
        assertEquals("Developer mode on", DeveloperTaps.message(8, on = false))
    }

    @Test fun saysSoWhenAlreadyOn() {
        assertNull(DeveloperTaps.message(2, on = true))
        assertEquals("Developer mode is already on", DeveloperTaps.message(4, on = true))
    }
}
