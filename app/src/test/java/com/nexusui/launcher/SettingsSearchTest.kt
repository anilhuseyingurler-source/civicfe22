package com.nexusui.launcher

import com.nexusui.launcher.ui.settings.Section
import com.nexusui.launcher.ui.settings.searchSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    @Test fun findsByTitle() = assertEquals(Section.TRIPS, searchSettings("trip log").single().third)

    @Test fun findsByOtherWords() {
        assertTrue(searchSettings("theme").any { it.third == Section.DISPLAY })
        assertTrue(searchSettings("check engine").any { it.third == Section.SERVICE })
    }

    @Test fun allWordsMustMatch() = assertTrue(searchSettings("tank waze").isEmpty())

    @Test fun blankFindsNothing() = assertTrue(searchSettings("  ").isEmpty())

    @Test fun everySectionHasAnEntry() {
        val covered = com.nexusui.launcher.ui.settings.SETTINGS_INDEX.map { it.third }.toSet()
        assertEquals(Section.entries.toSet(), covered)
    }

    @Test fun findsConnections() {
        assertEquals(Section.WIFI, searchSettings("wifi").first().third)
        assertTrue(searchSettings("sim").any { it.third == Section.MOBILE })
    }
}
