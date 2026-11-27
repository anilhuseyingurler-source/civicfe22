package com.nexusui.launcher

import com.nexusui.launcher.system.SoundSettings
import com.nexusui.launcher.ui.home.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTest {
    @Test fun nameFromSettingsThenAccount() {
        assertEquals("Fer", Profile.displayName("  Fer ", "someone@gmail.com"))
        assertEquals("someone", Profile.displayName("", "someone@gmail.com"))
        assertNull(Profile.displayName("", ""))
        assertEquals("F", Profile.initial("fer", ""))
        assertEquals("S", Profile.initial("", "someone@gmail.com"))
        assertNull(Profile.initial("", ""))
    }

    @Test fun headUnitSoundApps() {
        assertTrue(SoundSettings.isSoundApp("EQ"))
        assertTrue(SoundSettings.isSoundApp("Equalizer"))
        assertTrue(SoundSettings.isSoundApp("Sound settings"))
        assertTrue(SoundSettings.isSoundApp("DSP"))
        assertTrue(SoundSettings.isSoundApp("Car Equaliser"))
        assertFalse(SoundSettings.isSoundApp("SoundCloud"))
        assertFalse(SoundSettings.isSoundApp("Music"))
    }
}
