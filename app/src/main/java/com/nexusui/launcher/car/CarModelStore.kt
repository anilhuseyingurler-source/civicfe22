package com.nexusui.launcher.car

import android.content.Context
import android.util.Log
import com.nexusui.launcher.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** What Settings → Car → 3D model shows. */
data class CarModelsState(
    /** Downloaded cars (usable offline), oldest first. */
    val installed: List<CarModel> = emptyList(),
    /** The release's list; null until it has been fetched. */
    val available: List<CarModel>? = null,
    val loading: Boolean = false,
    /** Couldn't fetch the list (no internet, GitHub down). */
    val error: String? = null,
    /** Download progress (0–1) by car id. */
    val downloading: Map<String, Float> = emptyMap(),
    /** The last download that failed, by car id. */
    val failed: Map<String, String> = emptyMap(),
    /** Each car's catalog photo on this head unit (file path) by car id; the built-in car's is in the app. */
    val photos: Map<String, String> = emptyMap(),
    /** Each car's published pictures ([CarPictures]), by car id: from the last list fetched (kept for offline). */
    val pictures: Map<String, CarPictures.PictureSet> = emptyMap(),
    /** Pictures on this head unit, as "car/paint" (all of that paint's pictures are here). */
    val picturesHere: Set<String> = emptySet(),
    /** Pictures being downloaded, as "car/paint". */
    val picturesLoading: Set<String> = emptySet(),
)

/**
 * Downloadable 3D cars: the list from the repository's "cars" release, downloads checked against their size and
 * SHA-256 before they're used, kept in the app's own storage (files/cars: the .glb and its catalog entry) so they
 * work offline. The built-in Tesla Model 3 is always there.
 */
class CarModelStore(private val context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "cars")
    private val photoDir = File(dir, "photos")
    private val pictureDir = File(dir, "pictures")
    /** The published pictures as last fetched (the "pictures" part of cars.json). */
    private val picturesFile = File(dir, "pictures.json")
    private val _state = MutableStateFlow(
        CarModelsState(installed = readInstalled(), photos = readPhotos()).let { s -> readPictures().let { p -> s.copy(pictures = p, picturesHere = here(p)) } },
    )
    val state: StateFlow<CarModelsState> = _state.asStateFlow()
    private val jobs = HashMap<String, Job>()

    init { seedBundled() }

    /** The built-in car's pictures that ship in the app ([CarPictures.BUNDLED_DIR]); null if missing. */
    private fun bundled(): CarPictures.PictureSet? = runCatching {
        CarPictures.parseSet(context.assets.open(CarPictures.BUNDLED_DIR + CarPictures.BUNDLED_JSON).bufferedReader().use { it.readText() })
    }.getOrNull()

    /**
     * Puts the bundled pictures where downloaded ones go (once), and lists them if the published list doesn't have the
     * built-in car yet (first start, offline): so the car shows before anything is downloaded.
     */
    private fun seedBundled() {
        scope.launch {
            val set = withContext(Dispatchers.IO) {
                val set = bundled() ?: return@withContext null
                runCatching {
                    pictureDir.mkdirs()
                    for (e in set.files.values) {
                        val f = pictureFile(e)
                        if (f.length() == e.bytes) continue
                        val tmp = File(pictureDir, e.sha256 + ".part")
                        context.assets.open(CarPictures.BUNDLED_DIR + e.file).use { input -> tmp.outputStream().use { input.copyTo(it) } }
                        if (!tmp.renameTo(f)) tmp.delete()
                    }
                }.onFailure { Log.w(TAG, "Couldn't put the bundled pictures in place", it) }
                set
            } ?: return@launch
            _state.update { s ->
                val pics = if (CarCatalog.BUILT_IN_ID in s.pictures) s.pictures else s.pictures + (CarCatalog.BUILT_IN_ID to set)
                s.copy(pictures = pics, picturesHere = here(pics))
            }
        }
    }

    /** The downloaded file of [m] (whether or not it's there yet). */
    fun fileOf(m: CarModel) = File(dir, m.id + ".glb")

    /** Fetches the release's list of cars. */
    fun refresh() {
        if (_state.value.loading) return
        _state.update { it.copy(loading = true, error = null) }
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val json = get(CarCatalog.CATALOG_URL)
                    // The pictures' list is kept for offline (a head unit that starts without internet still shows its car).
                    val pics = CarPictures.parse(json)
                    runCatching { dir.mkdirs(); picturesFile.writeText(json) }
                    CarCatalog.parse(json) to pics
                }
            }
            _state.update { s ->
                r.onSuccess { fetchPhotos(it.first) }
                r.fold({ (cars, pics) -> s.copy(available = cars, loading = false, pictures = pics, picturesHere = here(pics)) }, {
                    Log.w(TAG, "Couldn't fetch the car list", it)
                    s.copy(loading = false, error = "Couldn't load the list of cars. Check the internet connection.")
                })
            }
        }
    }

    fun download(m: CarModel) {
        if (m.builtIn || jobs[m.id]?.isActive == true) return
        _state.update { it.copy(downloading = it.downloading + (m.id to 0f), failed = it.failed - m.id) }
        jobs[m.id] = scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { fetch(m) } }
            _state.update { s ->
                val rest = s.copy(downloading = s.downloading - m.id)
                r.fold({ rest.copy(installed = readInstalled()) }, {
                    Log.w(TAG, "Couldn't download ${m.id}", it)
                    rest.copy(failed = rest.failed + (m.id to (it.message ?: "Download failed")))
                })
            }
        }
    }

    fun cancel(id: String) { jobs.remove(id)?.cancel(); _state.update { it.copy(downloading = it.downloading - id) } }

    fun delete(id: String) {
        cancel(id)
        File(dir, "$id.glb").delete(); File(dir, "$id.json").delete()
        _state.update { it.copy(installed = readInstalled()) }
    }

    /** The cars' photos (small: fetched again with each list, so a new photo shows; kept for offline). */
    private fun fetchPhotos(cars: List<CarModel>) {
        scope.launch {
            withContext(Dispatchers.IO) {
                photoDir.mkdirs()
                for (m in cars) {
                    val name = m.photo ?: continue
                    runCatching {
                        val bytes = open(CarCatalog.BASE_URL + name).let { c ->
                            try {
                                if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                                c.inputStream.use { input ->
                                    val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024)
                                    while (out.size() <= CarCatalog.MAX_PHOTO_BYTES) { val k = input.read(buf); if (k < 0) break; out.write(buf, 0, k) }
                                    out.toByteArray()
                                }
                            } finally { c.disconnect() }
                        }
                        if (bytes.size > CarCatalog.MAX_PHOTO_BYTES) error("Photo too large")
                        // One photo per car: an older one under another extension goes.
                        photoDir.listFiles { f -> f.nameWithoutExtension == m.id }?.forEach { it.delete() }
                        val tmp = File(photoDir, m.id + ".part"); tmp.writeBytes(bytes)
                        if (!tmp.renameTo(File(photoDir, m.id + "." + name.substringAfterLast('.')))) tmp.delete()
                    }.onFailure { Log.w(TAG, "Couldn't fetch the photo of ${m.id}", it) }
                }
            }
            _state.update { it.copy(photos = readPhotos()) }
        }
    }

    /** A picture's file on this head unit: named by its checksum, so a re-rendered one is a new file. */
    fun pictureFile(e: CarPictures.Entry) = File(pictureDir, e.sha256 + ".webp")

    /**
     * Downloads [carId]'s pictures in [paint] (its 8: both views, day and night, lamps off and on), each checked against
     * its size and SHA-256. Pictures of other cars and paints are deleted once these are here, but the built-in car's
     * default paint stays (the fallback).
     */
    fun fetchPictures(carId: String, paint: com.nexusui.launcher.data.CarPaint) {
        val tag = "$carId/${paint.name}"
        val set = _state.value.pictures[carId] ?: return
        if (tag in _state.value.picturesHere || tag in _state.value.picturesLoading || jobs[tag]?.isActive == true) return
        _state.update { it.copy(picturesLoading = it.picturesLoading + tag) }
        jobs[tag] = scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    pictureDir.mkdirs()
                    for (e in CarPictures.entriesOf(set, paint)) {
                        val f = pictureFile(e)
                        if (f.length() == e.bytes) continue
                        val c = open(CarCatalog.BASE_URL + e.file)
                        try {
                            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
                            val bytes = c.inputStream.use { input ->
                                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(32 * 1024)
                                while (out.size() <= CarPictures.MAX_BYTES) { val k = input.read(buf); if (k < 0) break; out.write(buf, 0, k) }
                                out.toByteArray()
                            }
                            if (bytes.size.toLong() != e.bytes) error("${e.file}: wrong size")
                            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                            if (sha != e.sha256) error("${e.file}: checksum doesn't match")
                            val tmp = File(pictureDir, e.sha256 + ".part"); tmp.writeBytes(bytes)
                            if (!tmp.renameTo(f)) { tmp.delete(); error("Couldn't save ${e.file}") }
                        } finally { c.disconnect() }
                    }
                    // Keep these, and the built-in car's default paint; the rest can go.
                    val keep = (CarPictures.entriesOf(set, paint) + _state.value.pictures[CarCatalog.BUILT_IN_ID]
                        ?.let { CarPictures.entriesOf(it, com.nexusui.launcher.data.CarPaint.entries.first()) }.orEmpty())
                        .map { pictureFile(it).name }.toSet()
                    pictureDir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
                }
            }
            r.onFailure { Log.w(TAG, "Couldn't fetch the pictures $tag", it) }
            _state.update { s -> s.copy(picturesLoading = s.picturesLoading - tag, picturesHere = here(s.pictures)) }
        }
    }

    private fun readPictures(): Map<String, CarPictures.PictureSet> =
        runCatching { CarPictures.parse(picturesFile.readText()) }.getOrDefault(emptyMap())

    /** Which car/paint pictures are all on this head unit. */
    private fun here(pics: Map<String, CarPictures.PictureSet>): Set<String> =
        pics.flatMap { (id, set) ->
            com.nexusui.launcher.data.CarPaint.entries.filter { p ->
                CarPictures.entriesOf(set, p).let { es -> es.size == 8 && es.all { pictureFile(it).length() == it.bytes } }
            }.map { "$id/${it.name}" }
        }.toSet()

    private fun readPhotos(): Map<String, String> =
        photoDir.listFiles { f -> f.extension in setOf("webp", "png", "jpg") }.orEmpty().associate { it.nameWithoutExtension to it.absolutePath }

    private fun readInstalled(): List<CarModel> =
        dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.lastModified() }.mapNotNull { meta ->
            val m = runCatching { CarCatalog.model(JSONObject(meta.readText())) }.getOrNull() ?: return@mapNotNull null
            m.takeIf { fileOf(it).length() == it.bytes }
        }

    /** Downloads into a temporary file, checks size and SHA-256, then puts it (and its entry) in place. */
    private suspend fun fetch(m: CarModel) {
        dir.mkdirs()
        val tmp = File(dir, m.id + ".part")
        val c = open(CarCatalog.BASE_URL + m.file)
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            val md = MessageDigest.getInstance("SHA-256")
            var done = 0L
            c.inputStream.use { input ->
                tmp.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (!kotlinx.coroutines.currentCoroutineContext().isActive) error("Cancelled")
                        val n = input.read(buf); if (n < 0) break
                        done += n
                        if (done > m.bytes) error("Larger than expected")
                        o.write(buf, 0, n); md.update(buf, 0, n)
                        _state.update { it.copy(downloading = it.downloading + (m.id to done.toFloat() / m.bytes)) }
                    }
                }
            }
            if (done != m.bytes) error("Incomplete download")
            val sha = md.digest().joinToString("") { "%02x".format(it) }
            if (sha != m.sha256) error("The file doesn't match the list (checksum)")
            if (!tmp.renameTo(fileOf(m))) { fileOf(m).delete(); if (!tmp.renameTo(fileOf(m))) error("Couldn't save the file") }
            File(dir, m.id + ".json").writeText(m.toJson().toString())
        } finally {
            c.disconnect(); tmp.delete()
        }
    }

    private fun get(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().readText()
        } finally { c.disconnect() }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000; readTimeout = 30_000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NexusUI/${BuildConfig.VERSION_NAME}")
        }

    private companion object { const val TAG = "CarModels" }
}
