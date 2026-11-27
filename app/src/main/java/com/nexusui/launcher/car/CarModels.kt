package com.nexusui.launcher.car

import org.json.JSONArray
import org.json.JSONObject

/**
 * A 3D car the car panel can show: the built-in Tesla Model 3, or one downloaded from the repository's "cars" release
 * (built with tools/car-model, the same parts and names, so it gets the same lighting, lamps, wheels and effects).
 */
class CarModel(
    /** Stable id: a-z, 0-9, - and _. Also the downloaded file's name. */
    val id: String,
    /** Shown in Settings, e.g. "Toyota Corolla". */
    val name: String,
    /** The .glb's file name in the release (the built-in one's path in the app's assets). */
    val file: String,
    /** Download size in bytes, and its SHA-256 (lowercase hex): a download must match both. */
    val bytes: Long,
    val sha256: String,
    /** Attribution the model's licence asks for, shown in Settings. */
    val credits: String,
    /** The car's outline points (x, y, z triples, metres), for fitting it on screen ([com.nexusui.launcher.ui.home.CarFraming]). */
    val outline: DoubleArray,
    val builtIn: Boolean = false,
    /** Its catalog photo, a raised 3/4 front view (tools/car-model/thumbnail.py): the release's file name (the built-in one's asset path); null = none. */
    val photo: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("file", file).put("bytes", bytes).put("sha256", sha256)
        .put("credits", credits).put("outline", JSONArray().apply { outline.forEach { put(it) } }).put("photo", photo)

    override fun equals(other: Any?) = other is CarModel && other.id == id && other.sha256 == sha256 && other.builtIn == builtIn
    override fun hashCode() = id.hashCode() * 31 + sha256.hashCode()
    override fun toString() = "CarModel($id)"
}

/** The list of downloadable cars (cars.json in the "cars" release) and the built-in one. Pure, unit tested. */
object CarCatalog {
    const val BUILT_IN_ID = "tesla"
    /** The "cars" release: cars.json and the .glb files. Separate from "latest", which CI replaces on every merge. */
    const val BASE_URL = "https://github.com/iamfercatapang/NexusUI/releases/download/cars/"
    const val CATALOG_URL = BASE_URL + "cars.json"

    val BUILT_IN = CarModel(
        id = BUILT_IN_ID, name = "Tesla Model 3", file = "models/tesla.glb", bytes = 0, sha256 = "",
        credits = "\"Tesla Model 3 (Realistic Graphics)\" by ChoochooLi on Sketchfab, licensed CC BY 4.0, simplified and recoloured for this app, " +
            "with its lamps and wheels made separate parts.",
        outline = com.nexusui.launcher.ui.home.CarFraming.OUTLINE, builtIn = true, photo = "models/tesla.webp",
    )

    private val ID = Regex("[a-z0-9_-]{1,40}")
    private val FILE = Regex("[A-Za-z0-9._-]{1,80}\\.glb")
    private val SHA = Regex("[0-9a-f]{64}")
    private val PHOTO = Regex("[A-Za-z0-9._-]{1,80}\\.(webp|png|jpg)")
    /** Larger photos are refused. */
    const val MAX_PHOTO_BYTES = 2L * 1024 * 1024
    /** Larger downloads are refused (a head unit's storage is small). */
    const val MAX_BYTES = 40L * 1024 * 1024

    /** The cars in cars.json that are usable; anything malformed (or claiming the built-in id) is left out. */
    fun parse(json: String): List<CarModel> {
        val arr = JSONObject(json).optJSONArray("cars") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let(::model) }.distinctBy { it.id }
    }

    /** One car from its JSON (cars.json entry, or the metadata kept beside a downloaded file); null if malformed. */
    fun model(o: JSONObject): CarModel? = runCatching {
        val id = o.getString("id")
        val file = o.getString("file")
        val sha = o.getString("sha256").lowercase()
        val bytes = o.getLong("bytes")
        val pts = o.getJSONArray("outline")
        val outline = DoubleArray(pts.length()) { pts.getDouble(it) }
        val name = o.getString("name").trim()
        if (!ID.matches(id) || id == BUILT_IN_ID || !FILE.matches(file) || !SHA.matches(sha) || bytes !in 1..MAX_BYTES ||
            outline.size < 12 || outline.size % 3 != 0 || outline.any { !it.isFinite() } || name.isEmpty()
        ) return null
        // (A photo that isn't a plain image file name is left out; the car still is listed.)
        val photo = o.optString("photo").takeIf { PHOTO.matches(it) }
        CarModel(id, name.take(40), file, bytes, sha, o.optString("credits").trim(), outline, photo = photo)
    }.getOrNull()

    /** The car to show for the chosen [id]: that one if it's downloaded, otherwise the built-in Tesla. */
    fun shown(id: String?, installed: List<CarModel>): CarModel = installed.firstOrNull { it.id == id } ?: BUILT_IN
}
