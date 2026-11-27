package com.nexusui.launcher.car

import com.nexusui.launcher.data.CarPaint
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pictures of each car, rendered ahead of time by the Car pictures wizard (Settings → Developer, the owner's builds)
 * with the app's own 3D renderer, and published in the "cars" release beside the models. Head units that can't (or
 * shouldn't) run the 3D renderer show these instead.
 *
 * For each car: every paint preset × both views × day/night × lamps off/on. Each picture is cropped to what's drawn
 * (the car, its reflection and the floor); [Entry.crop] says where the crop sits in the full render ([frameOf]), so
 * the app can place it as the 3D car would be.
 *
 * They're listed in cars.json under "pictures" (older app versions ignore it), keyed by car id:
 * ```
 * "pictures": { "avanza": { "model": "<sha256 of the .glb>", "version": 1, "files": {
 *     "white-split-day-off": { "file": "avanza-white-split-day-off.webp", "bytes": 81234, "sha256": "…", "crop": [x, y, w, h] }, … } } }
 * ```
 * Pure, unit tested.
 */
object CarPictures {
    /**
     * Bump when the renderer's look, the render sizes or the clean-up change, so every car shows as out of date.
     * 2: [clean] (no specks at the floor's far edge).
     */
    const val VERSION = 2

    enum class View(val key: String) { SPLIT("split"), FULL("full") }

    enum class Variant(val key: String, val dark: Boolean, val lights: Boolean) {
        DAY_OFF("day-off", false, false),
        DAY_ON("day-on", false, true),
        NIGHT_OFF("night-off", true, false),
        NIGHT_ON("night-on", true, true),
    }

    /**
     * The render's size for each view, in px: as tall as [FRAME_H], and as wide as the panel's visible part on a
     * 1280 × 720 head unit, scaled up (split view: 38 % of the screen; full screen: all of it), so a picture is
     * sharp on wider screens too.
     */
    const val FRAME_H = 960
    fun frameOf(view: View): Pair<Int, Int> = when (view) {
        View.SPLIT -> 750 to FRAME_H
        View.FULL -> 1980 to FRAME_H
    }

    /** One picture's key within a car: "white-split-day-off". */
    fun key(paint: CarPaint, view: View, variant: Variant) = "${paint.name.lowercase()}-${view.key}-${variant.key}"

    /** Its file name in the release: "avanza-white-split-day-off.webp". */
    fun fileName(carId: String, paint: CarPaint, view: View, variant: Variant) = "$carId-${key(paint, view, variant)}.webp"

    /** A car's pictures in [paint] that are published (all 8 when complete). */
    fun entriesOf(set: PictureSet, paint: CarPaint): List<Entry> =
        View.entries.flatMap { v -> Variant.entries.mapNotNull { x -> set.files[key(paint, v, x)] } }

    /** The picture to show: [view], day or night ([dark]), lamps on or off. */
    fun entryOf(set: PictureSet, paint: CarPaint, view: View, dark: Boolean, lights: Boolean): Entry? =
        set.files[key(paint, view, Variant.entries.first { it.dark == dark && it.lights == lights })]

    /** Every picture a car needs, in render order (one paint at a time). */
    fun all(): List<Triple<CarPaint, View, Variant>> =
        CarPaint.entries.flatMap { p -> View.entries.flatMap { v -> Variant.entries.map { Triple(p, v, it) } } }

    data class Entry(val file: String, val bytes: Long, val sha256: String, val crop: IntArray) {
        fun toJson(): JSONObject = JSONObject().put("file", file).put("bytes", bytes).put("sha256", sha256)
            .put("crop", JSONArray().apply { crop.forEach { put(it) } })

        override fun equals(other: Any?) = other is Entry && other.file == file && other.sha256 == sha256 && other.crop.contentEquals(crop)
        override fun hashCode() = sha256.hashCode()
    }

    /** A car's published pictures: the model they were rendered from, the format [version], and the files by [key]. */
    data class PictureSet(val model: String, val version: Int, val files: Map<String, Entry>) {
        fun toJson(): JSONObject = JSONObject().put("model", model).put("version", version)
            .put("files", JSONObject().apply { files.forEach { (k, e) -> put(k, e.toJson()) } })

        /** All of them, rendered from [modelSha] with this build's renderer. */
        fun upToDate(modelSha: String) = model == modelSha && version == VERSION && all().all { (p, v, x) -> key(p, v, x) in files }
    }

    private val FILE = Regex("[a-z0-9_-]{1,40}-[a-z]+-(split|full)-(day|night)-(on|off)\\.webp")
    private val SHA = Regex("[0-9a-f]{64}")
    /** Larger pictures are refused. */
    const val MAX_BYTES = 1L * 1024 * 1024

    /** The published pictures of every car in cars.json, by car id; anything malformed is left out. */
    fun parse(catalogJson: String): Map<String, PictureSet> {
        val all = runCatching { JSONObject(catalogJson).optJSONObject("pictures") }.getOrNull() ?: return emptyMap()
        return all.keys().asSequence().mapNotNull { id -> all.optJSONObject(id)?.let { o -> set(o)?.let { id to it } } }.toMap()
    }

    /**
     * The built-in car's default paint ships in the app (assets/[BUNDLED_DIR]: its pictures and [BUNDLED_JSON], one
     * car's entry as in cars.json), so a first start without internet still shows it.
     */
    const val BUNDLED_DIR = "models/pictures/"
    const val BUNDLED_JSON = "tesla.json"

    /** One car's pictures from its own JSON (the bundled entry); null if malformed. */
    fun parseSet(json: String): PictureSet? = runCatching { set(JSONObject(json)) }.getOrNull()

    private fun set(o: JSONObject): PictureSet? = runCatching {
        val files = o.getJSONObject("files")
        val entries = files.keys().asSequence().mapNotNull { k ->
            val e = files.getJSONObject(k)
            val c = e.getJSONArray("crop")
            val entry = Entry(e.getString("file"), e.getLong("bytes"), e.getString("sha256").lowercase(), IntArray(c.length()) { c.getInt(it) })
            entry.takeIf {
                FILE.matches(it.file) && SHA.matches(it.sha256) && it.bytes in 1..MAX_BYTES && it.crop.size == 4 &&
                    it.crop[0] >= 0 && it.crop[1] >= 0 && it.crop[2] > 0 && it.crop[3] > 0
            }?.let { k to it }
        }.toMap()
        PictureSet(o.getString("model"), o.getInt("version"), entries)
    }.getOrNull()

    /**
     * cars.json with [carId]'s pictures set to [set]; everything else in it is kept as it was. The wizard uploads this
     * last, after every picture it lists.
     */
    fun merge(catalogJson: String, carId: String, set: PictureSet): String {
        val root = JSONObject(catalogJson)
        val pics = root.optJSONObject("pictures") ?: JSONObject().also { root.put("pictures", it) }
        pics.put(carId, set.toJson())
        return root.toString(1)
    }

    /**
     * Tidies a render in place before it's saved: pixels at or under [threshold] alpha become fully transparent (the
     * floor's far edge fades through values that WebP turns into dark specks), and so do lone pixels with nothing drawn
     * around them (stray dots). [argb] is row by row.
     */
    fun clean(argb: IntArray, w: Int, h: Int, threshold: Int = 6) {
        for (i in argb.indices) if ((argb[i] ushr 24) <= threshold) argb[i] = 0
        val lone = ArrayList<Int>()
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            if (argb[i] == 0) continue
            var near = false
            loop@ for (dy in -1..1) for (dx in -1..1) {
                if (dx == 0 && dy == 0) continue
                val nx = x + dx; val ny = y + dy
                if (nx in 0 until w && ny in 0 until h && argb[ny * w + nx] != 0) { near = true; break@loop }
            }
            if (!near) lone += i
        }
        lone.forEach { argb[it] = 0 }
    }

    /**
     * The part of a [w] × [h] render that has anything drawn (alpha over [threshold]), widened by [pad] px on each
     * side and kept inside the render: x, y, width, height. Null when nothing is drawn. [argb] is row by row.
     */
    fun crop(argb: IntArray, w: Int, h: Int, threshold: Int = 4, pad: Int = 4): IntArray? {
        var left = w; var right = -1; var top = h; var bottom = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if ((argb[row + x] ushr 24) > threshold) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    bottom = y
                }
            }
        }
        if (right < 0) return null
        val l = (left - pad).coerceAtLeast(0); val t = (top - pad).coerceAtLeast(0)
        val r = (right + pad).coerceAtMost(w - 1); val b = (bottom + pad).coerceAtMost(h - 1)
        return intArrayOf(l, t, r - l + 1, b - t + 1)
    }
}
