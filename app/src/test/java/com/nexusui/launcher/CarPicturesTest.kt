package com.nexusui.launcher

import com.nexusui.launcher.car.CarCatalog
import com.nexusui.launcher.car.CarPictures
import com.nexusui.launcher.data.CarPaint
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarPicturesTest {
    private val sha = "a".repeat(64)

    @Test fun everyPaintViewAndVariant() {
        assertEquals(CarPaint.entries.size * 2 * 4, CarPictures.all().size)
        assertEquals(CarPictures.all().size, CarPictures.all().map { (p, v, x) -> CarPictures.key(p, v, x) }.toSet().size)
    }

    @Test fun names() {
        assertEquals("white-split-day-off", CarPictures.key(CarPaint.WHITE, CarPictures.View.SPLIT, CarPictures.Variant.DAY_OFF))
        assertEquals("avanza-blue-full-night-on.webp", CarPictures.fileName("avanza", CarPaint.BLUE, CarPictures.View.FULL, CarPictures.Variant.NIGHT_ON))
    }

    @Test fun cropFindsWhatIsDrawnWithPadding() {
        val w = 20; val h = 10
        val px = IntArray(w * h)
        px[3 * w + 5] = 0xFF000000.toInt()
        px[6 * w + 12] = 0x80FFFFFF.toInt()
        assertArrayEquals(intArrayOf(3, 1, 12, 8), CarPictures.crop(px, w, h, pad = 2))
    }

    @Test fun cropStaysInsideAndIgnoresFaintPixels() {
        val px = IntArray(4 * 4) { 0x02FFFFFF }
        assertNull(CarPictures.crop(px, 4, 4))
        px[0] = -1
        assertArrayEquals(intArrayOf(0, 0, 4, 4), CarPictures.crop(px, 4, 4, pad = 10))
    }

    private fun fullSet(model: String = sha) = CarPictures.PictureSet(
        model, CarPictures.VERSION,
        CarPictures.all().associate { (p, v, x) ->
            CarPictures.key(p, v, x) to CarPictures.Entry(CarPictures.fileName("avanza", p, v, x), 1000, sha, intArrayOf(1, 2, 300, 200))
        },
    )

    @Test fun mergeKeepsTheCatalogAndRoundTrips() {
        val catalog = """{"version":1,"cars":[{"id":"avanza","name":"Toyota Avanza","file":"avanza.glb","bytes":10,"sha256":"$sha","outline":[0,0,0,1,1,1,2,2,2,3,3,3]}]}"""
        val merged = CarPictures.merge(catalog, "avanza", fullSet())
        // The cars are untouched (older apps read only these).
        assertEquals(1, CarCatalog.parse(merged).size)
        assertEquals(1, JSONObject(merged).getInt("version"))
        val back = CarPictures.parse(merged).getValue("avanza")
        assertEquals(fullSet(), back)
        assertTrue(back.upToDate(sha))
        assertFalse(back.upToDate("b".repeat(64)))
    }

    @Test fun cleanClearsFaintAndLonePixels() {
        val w = 5; val h = 5
        val px = IntArray(w * h)
        px[0] = 0x05FFFFFF              // faint: cleared
        px[2 * w + 2] = -1              // a lone dot: cleared
        px[4 * w + 3] = -1; px[4 * w + 4] = 0x80000000.toInt() // two together: kept
        CarPictures.clean(px, w, h)
        assertEquals(0, px[0]); assertEquals(0, px[2 * w + 2])
        assertEquals(-1, px[4 * w + 3]); assertEquals(0x80000000.toInt(), px[4 * w + 4])
    }

    @Test fun picturesForAPaintAndTheOneToShow() {
        val set = fullSet()
        assertEquals(8, CarPictures.entriesOf(set, CarPaint.RED).size)
        assertEquals("avanza-red-full-night-on.webp", CarPictures.entryOf(set, CarPaint.RED, CarPictures.View.FULL, dark = true, lights = true)!!.file)
        assertEquals("avanza-red-split-day-off.webp", CarPictures.entryOf(set, CarPaint.RED, CarPictures.View.SPLIT, dark = false, lights = false)!!.file)
    }

    @Test fun malformedEntriesAreLeftOut() {
        val json = """{"pictures":{"avanza":{"model":"$sha","version":1,"files":{
            "ok":{"file":"avanza-white-split-day-off.webp","bytes":5,"sha256":"$sha","crop":[0,0,1,1]},
            "path":{"file":"../evil.webp","bytes":5,"sha256":"$sha","crop":[0,0,1,1]},
            "crop":{"file":"avanza-white-full-day-off.webp","bytes":5,"sha256":"$sha","crop":[0,0,0,1]}}}}}"""
        assertEquals(setOf("ok"), CarPictures.parse(json).getValue("avanza").files.keys)
        assertFalse(CarPictures.parse(json).getValue("avanza").upToDate(sha))
    }
}
