package com.nexusui.launcher

import com.nexusui.launcher.car.CarCatalog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarCatalogTest {
    private val sha = "a".repeat(64)
    private val outline = (1..12).joinToString(",") { "0.$it" }
    private fun car(id: String = "corolla", file: String = "corolla.glb", bytes: Long = 6_384_856, hash: String = sha, pts: String = outline, name: String = "Toyota Corolla", photo: String = "corolla.webp") =
        """{"id":"$id","name":"$name","file":"$file","bytes":$bytes,"sha256":"$hash","credits":"\"Toyota Corolla\" by niev, CC BY 4.0","outline":[$pts],"photo":"$photo"}"""

    @Test fun readsTheList() {
        val cars = CarCatalog.parse("""{"version":1,"cars":[${car()}]}""")
        assertEquals(1, cars.size)
        val c = cars[0]
        assertEquals("corolla", c.id); assertEquals("Toyota Corolla", c.name); assertEquals("corolla.glb", c.file)
        assertEquals(6_384_856L, c.bytes); assertEquals(sha, c.sha256); assertEquals(12, c.outline.size)
        assertTrue(c.credits.contains("niev"))
        assertTrue(!c.builtIn)
        assertEquals("corolla.webp", c.photo)
    }

    @Test fun aPhotoThatIsntAnImageFileIsLeftOut() {
        val c = CarCatalog.parse("""{"cars":[${car(photo = "../x.webp")}]}""")[0]
        assertNull(c.photo)
        assertNull(CarCatalog.parse("""{"cars":[${car(photo = "x.exe")}]}""")[0].photo)
        assertEquals("models/tesla.webp", CarCatalog.BUILT_IN.photo)
    }

    @Test fun leavesOutWhatItCantUse() {
        val bad = listOf(
            car(id = "tesla"), // the built-in one's id
            car(id = "../x"), car(file = "../corolla.glb"), car(file = "corolla.exe"),
            car(hash = "xyz"), car(bytes = 0), car(bytes = CarCatalog.MAX_BYTES + 1),
            car(pts = "1,2,3"), car(pts = "1,2,3,4,5,6,7,8,9,10,11,12,13"), car(name = " "),
            """{"id":"x"}""",
        )
        assertEquals(emptyList<Any>(), CarCatalog.parse("""{"cars":[${bad.joinToString(",")}]}"""))
        // ...but keeps the good one among them, once.
        assertEquals(1, CarCatalog.parse("""{"cars":[${car()},${bad[0]},${car()}]}""").size)
        assertEquals(emptyList<Any>(), CarCatalog.parse("""{"version":1}"""))
    }

    @Test fun keepsItsOwnEntryForOffline() {
        val c = CarCatalog.parse("""{"cars":[${car()}]}""")[0]
        val again = CarCatalog.model(JSONObject(c.toJson().toString()))!!
        assertEquals(c, again)
        assertEquals(c.name, again.name)
        assertEquals(c.outline.toList(), again.outline.toList())
        assertEquals(c.photo, again.photo)
    }

    @Test fun showsTheBuiltInCarUnlessTheChosenOneIsDownloaded() {
        val corolla = CarCatalog.parse("""{"cars":[${car()}]}""")[0]
        assertEquals("corolla", CarCatalog.shown("corolla", listOf(corolla)).id)
        assertEquals(CarCatalog.BUILT_IN_ID, CarCatalog.shown("corolla", emptyList()).id)
        assertEquals(CarCatalog.BUILT_IN_ID, CarCatalog.shown(null, listOf(corolla)).id)
        assertTrue(CarCatalog.shown("tesla", listOf(corolla)).builtIn)
        assertNull(CarCatalog.model(JSONObject("{}")))
    }
}
