package com.nexusui.launcher

import com.nexusui.launcher.system.PlaceNameMath
import com.nexusui.launcher.ui.home.QuickAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickTrayTest {
    @Test fun defaultWhenNothingSaved() = assertEquals(QuickAction.DEFAULT, QuickAction.fromNames(null))

    @Test fun savedOrderKeptUnknownSkipped() = assertEquals(
        listOf(QuickAction.FUEL, QuickAction.HOME),
        QuickAction.fromNames(listOf("FUEL", "GONE", "HOME", "FUEL")),
    )

    @Test fun emptyTrayStaysEmpty() = assertEquals(emptyList<QuickAction>(), QuickAction.fromNames(emptyList()))

    @Test fun atMostSixShortcuts() {
        assertEquals(QuickAction.MAX, QuickAction.DEFAULT.size)
        val saved = listOf("NAVIGATE", "HOME", "WORK", "FUEL", "MUSIC", "CAR", "SETTINGS", "WIFI")
        assertEquals(saved.take(6), QuickAction.fromNames(saved).map { it.name })
    }

    @Test fun streetAndDistrict() = assertEquals(
        "Ayala Avenue, Makati",
        PlaceNameMath.label("""{"features":[{"properties":{"name":"Glorietta","street":"Ayala Avenue","district":"Makati","city":"Makati City"}}]}"""),
    )

    @Test fun nameWhenNoStreet() = assertEquals(
        "EDSA, Quezon City",
        PlaceNameMath.label("""{"features":[{"properties":{"name":"EDSA","city":"Quezon City"}}]}"""),
    )

    @Test fun townOnly() = assertEquals("Antipolo", PlaceNameMath.label("""{"features":[{"properties":{"city":"Antipolo"}}]}"""))

    @Test fun nothingNamed() {
        assertNull(PlaceNameMath.label("""{"features":[]}"""))
        assertNull(PlaceNameMath.label("not json"))
    }
}
