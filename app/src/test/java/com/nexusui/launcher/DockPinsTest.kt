package com.nexusui.launcher

import com.nexusui.launcher.ui.home.DockPins
import org.junit.Assert.assertEquals
import org.junit.Test

class DockPinsTest {
    @Test fun pinsWhereDropped() {
        assertEquals(listOf("x", "a", "b"), DockPins.insert(listOf("a", "b"), "x", 0, 6))
        assertEquals(listOf("a", "x", "b"), DockPins.insert(listOf("a", "b"), "x", 1, 6))
        assertEquals(listOf("a", "b", "x"), DockPins.insert(listOf("a", "b"), "x", 9, 6))
    }

    @Test fun movesAPinnedApp() {
        assertEquals(listOf("b", "a", "c"), DockPins.insert(listOf("a", "b", "c"), "a", 1, 6))
        assertEquals(listOf("c", "a", "b"), DockPins.insert(listOf("a", "b", "c"), "c", 0, 6))
    }

    @Test fun aFullDockDropsItsLast() {
        assertEquals(listOf("a", "x", "b"), DockPins.insert(listOf("a", "b", "c"), "x", 1, 3))
    }
}
