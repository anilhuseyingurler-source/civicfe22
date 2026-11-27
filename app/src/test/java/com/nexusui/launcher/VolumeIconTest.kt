package com.nexusui.launcher

import com.nexusui.launcher.ui.home.volumeWaves
import org.junit.Assert.assertEquals
import org.junit.Test

class VolumeIconTest {
    @Test fun wavesFollowTheLevel() {
        assertEquals(1, volumeWaves(1, 15))
        assertEquals(1, volumeWaves(5, 15))
        assertEquals(2, volumeWaves(6, 15))
        assertEquals(2, volumeWaves(10, 15))
        assertEquals(3, volumeWaves(11, 15))
        assertEquals(3, volumeWaves(15, 15))
    }

    @Test fun unknownMaxShowsFull() = assertEquals(3, volumeWaves(4, 0))
}
