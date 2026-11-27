package com.nexusui.launcher.ui.settings

import android.graphics.Bitmap
import android.os.Build
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nexusui.launcher.LauncherApp
import com.nexusui.launcher.car.CarCatalog
import com.nexusui.launcher.car.CarModel
import com.nexusui.launcher.car.CarPictures
import com.nexusui.launcher.car.CarPicturesUpload
import com.nexusui.launcher.car.UploadToken
import com.nexusui.launcher.data.CarPaint
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.home.CarPictureShooter
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** One picture to take: which car, paint, view and variant. */
private data class Shot(val car: CarModel, val paint: CarPaint, val view: CarPictures.View, val variant: CarPictures.Variant) {
    val key get() = CarPictures.key(paint, view, variant)
    val file get() = CarPictures.fileName(car.id, paint, view, variant)
}

private enum class Step { TOKEN, CARS, PREVIEW, RENDER, REVIEW, UPLOAD, DONE }

/**
 * Settings → Developer → Car pictures (the owner's builds only): renders every car × paint × view × day/night × lamps
 * with the app's own 3D renderer and publishes them to the NexusUI "cars" release ([CarPictures]), step by step:
 * token, cars, a preview, rendering, a review grid (tap a picture to take it again), and the upload.
 */
@Composable
internal fun CarPicturesWizard(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as LauncherApp
    val store = app.carModels
    val token = remember { UploadToken(ctx) }
    val scope = rememberCoroutineScope()
    val outDir = remember { File(ctx.filesDir, "car-pictures") }

    var step by remember { mutableStateOf(if (token.isSet) Step.CARS else Step.TOKEN) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    // cars.json as published, and each car's published pictures.
    var catalog by remember { mutableStateOf<String?>(null) }
    var published by remember { mutableStateOf<Map<String, CarPictures.PictureSet>>(emptyMap()) }
    val modelSha = remember { mutableStateMapOf<String, String>() }
    val chosen = remember { mutableStateListOf<String>() }
    // Taken this session: car id → picture key → entry (its file in [outDir]).
    val taken = remember { mutableStateMapOf<String, Map<String, CarPictures.Entry>>() }
    var progress by remember { mutableStateOf(0 to 0) }
    var job by remember { mutableStateOf<Job?>(null) }

    // The renderer's view: one per car (a new car is a new scene), as large as the biggest frame.
    var hostCar by remember { mutableStateOf<String?>(null) }
    // The renderer is made with its view (before it's on screen), as on the dashboard: made later, it may never get a size.
    var hostGlb by remember { mutableStateOf<ByteBuffer?>(null) }
    var shooterReady by remember { mutableStateOf(CompletableDeferred<CarPictureShooter>()) }

    val storeState by store.state.collectAsStateWithLifecycle()
    val cars = listOf(CarCatalog.BUILT_IN) + (storeState.available ?: emptyList())

    fun upload() = token.get()?.let { CarPicturesUpload(it) }

    // The published list, and the built-in car's checksum (the catalog cars' are in the list).
    LaunchedEffect(step == Step.CARS) {
        if (step != Step.CARS) return@LaunchedEffect
        store.refresh()
        busy = "Reading the published pictures…"
        runCatching {
            val json = withContext(Dispatchers.IO) { CarPicturesUpload("").catalog() }
            catalog = json; published = CarPictures.parse(json)
            modelSha[CarCatalog.BUILT_IN_ID] = withContext(Dispatchers.IO) { sha256(ctx.assets.open(CarCatalog.BUILT_IN.file).use { it.readBytes() }) }
        }.onFailure { error = it.message ?: "Couldn't read cars.json" }
        busy = null
    }

    /** The car's .glb in a direct buffer: the app's own, or downloaded (first, if it isn't yet). */
    suspend fun glbOf(car: CarModel): ByteBuffer {
        val bytes = if (car.builtIn) withContext(Dispatchers.IO) { ctx.assets.open(car.file).use { it.readBytes() } } else {
            if (store.state.value.installed.none { it == car }) {
                busy = "Downloading ${car.name}…"
                store.download(car)
                val s = store.state.first { st -> st.installed.any { it == car } || car.id in st.failed }
                s.failed[car.id]?.let { error("${car.name}: $it") }
            }
            withContext(Dispatchers.IO) { store.fileOf(car).readBytes() }
        }
        modelSha[car.id] = car.sha256.ifEmpty { modelSha[car.id] ?: sha256(bytes) }
        return ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).also { it.flip() }
    }

    /** Takes [shots] (grouped by car), saving each in [outDir]; then goes to [next]. */
    fun render(shots: List<Shot>, next: Step) {
        job = scope.launch {
            error = null
            outDir.mkdirs()
            var done = 0
            progress = 0 to shots.size
            try {
                for ((car, list) in shots.groupBy { it.car }) {
                    val glb = glbOf(car)
                    busy = "Drawing ${car.name}…"
                    shooterReady = CompletableDeferred()
                    hostGlb = glb
                    hostCar = car.id
                    val shooter = shooterReady.await()
                    try {
                        for (s in list) {
                            busy = "${car.name}: ${s.paint.label}, ${if (s.view == CarPictures.View.SPLIT) "split view" else "full screen"}, " +
                                "${if (s.variant.dark) "night" else "day"}, lamps ${if (s.variant.lights) "on" else "off"}"
                            val (bmp, crop) = try { shooter.shoot(s.paint, s.view, s.variant) } catch (e: IllegalStateException) { error("${car.name}, ${s.key}: ${e.message}") }
                            val entry = withContext(Dispatchers.IO) { save(bmp, File(outDir, s.file), crop) }
                            bmp.recycle()
                            taken[car.id] = (taken[car.id] ?: emptyMap()) + (s.key to entry)
                            progress = ++done to shots.size
                        }
                    } finally {
                        shooter.destroy(); hostCar = null; hostGlb = null
                    }
                }
                step = next
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Rendering stopped"
            } finally {
                busy = null; hostCar = null; hostGlb = null
            }
        }
    }

    Dialog(onDismissRequest = { job?.cancel(); onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Column(Modifier.fillMaxSize().background(T.colors.appBg).padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Car pictures", style = TType.title, color = T.colors.text, modifier = Modifier.weight(1f))
                PillButton("Close", kind = ButtonKind.GREY) { job?.cancel(); onClose() }
            }
            Text(
                "Renders every car in each paint, both views, day and night, lamps off and on, and publishes them to the NexusUI cars release " +
                    "for head units that don't run the 3D car.",
                style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
            error?.let { Text(it, style = TType.body, color = T.colors.danger, modifier = Modifier.padding(bottom = 8.dp)) }

            // The renderer, shown small while it draws.
            val g = hostGlb
            if (hostCar != null && g != null) {
                androidx.compose.runtime.key(hostCar) {
                    RenderView(Modifier.fillMaxWidth().height(200.dp), create = { tv -> CarPictureShooter(tv, g) }) { r ->
                        r.onSuccess { shooterReady.complete(it) }.onFailure { shooterReady.completeExceptionally(IllegalStateException("The 3D renderer didn't start: ${it.message}")) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (step) {
                    Step.TOKEN -> TokenStep(token, onSaved = { step = Step.CARS })
                    Step.CARS -> CarsStep(cars, published, modelSha, chosen, busy, onRemoveToken = { token.remove(); step = Step.TOKEN }) {
                        val first = cars.first { it.id == chosen.first() }
                        render(
                            listOf(
                                Shot(first, CarPaint.WHITE, CarPictures.View.SPLIT, CarPictures.Variant.DAY_OFF),
                                Shot(first, CarPaint.WHITE, CarPictures.View.FULL, CarPictures.Variant.DAY_OFF),
                            ),
                            Step.PREVIEW,
                        )
                    }
                    Step.PREVIEW -> PreviewStep(outDir, chosen.firstOrNull()?.let { taken[it] }, busy, onBack = { step = Step.CARS }) {
                        val shots = cars.filter { it.id in chosen }.flatMap { c -> CarPictures.all().map { (p, v, x) -> Shot(c, p, v, x) } }
                            .filterNot { s -> taken[s.car.id]?.containsKey(s.key) == true }
                        step = Step.RENDER
                        render(shots, Step.REVIEW)
                    }
                    Step.RENDER -> Column {
                        Text("Rendering ${progress.first} of ${progress.second}", style = TType.button, color = T.colors.text)
                        busy?.let { Text(it, style = TType.label, color = T.colors.muted) }
                        Spacer(Modifier.height(12.dp))
                        PillButton("Stop", kind = ButtonKind.GREY) { job?.cancel(); step = Step.REVIEW }
                    }
                    Step.REVIEW -> ReviewStep(outDir, cars.filter { it.id in chosen }, taken, busy) { car, key ->
                        CarPictures.all().firstOrNull { (p, v, x) -> CarPictures.key(p, v, x) == key }?.let { (p, v, x) ->
                            render(listOf(Shot(car, p, v, x)), Step.REVIEW)
                        }
                    }.also {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
                            val complete = chosen.all { id -> CarPictures.all().all { (p, v, x) -> taken[id]?.containsKey(CarPictures.key(p, v, x)) == true } }
                            PillButton(if (complete) "Upload" else "Render the missing ones", kind = ButtonKind.PRIMARY) {
                                if (!complete) {
                                    val shots = cars.filter { it.id in chosen }.flatMap { c -> CarPictures.all().map { (p, v, x) -> Shot(c, p, v, x) } }
                                        .filterNot { s -> taken[s.car.id]?.containsKey(s.key) == true }
                                    step = Step.RENDER; render(shots, Step.REVIEW)
                                } else {
                                    step = Step.UPLOAD
                                    job = scope.launch {
                                        error = null
                                        runCatching {
                                            val up = upload() ?: error("No token")
                                            val files = chosen.flatMap { id -> taken[id].orEmpty().values.map { File(outDir, it.file) } }
                                            progress = 0 to files.size
                                            withContext(Dispatchers.IO) {
                                                var json = up.catalog()
                                                for (id in chosen) json = CarPictures.merge(json, id, CarPictures.PictureSet(modelSha.getValue(id), CarPictures.VERSION, taken.getValue(id)))
                                                up.publish(files, json) { n -> progress = n to files.size }
                                            }
                                        }.onSuccess { step = Step.DONE }.onFailure { error = it.message ?: "Upload failed"; step = Step.REVIEW }
                                    }
                                }
                            }
                        }
                    }
                    Step.UPLOAD -> Text("Uploading ${progress.first} of ${progress.second}, then cars.json…", style = TType.button, color = T.colors.text)
                    Step.DONE -> Column {
                        Text("Published", style = TType.title, color = T.colors.text)
                        Text(
                            "The pictures are in the NexusUI cars release and listed in cars.json. Head units download the ones they need.",
                            style = TType.label, color = T.colors.muted,
                        )
                        Spacer(Modifier.height(12.dp))
                        PillButton("Done", kind = ButtonKind.PRIMARY) { onClose() }
                    }
                }
            }
        }
    }
}

/** The renderer's view at the largest frame's size, drawn scaled down to fit. */
@Composable
private fun RenderView(modifier: Modifier, create: (TextureView) -> CarPictureShooter, onReady: (Result<CarPictureShooter>) -> Unit) {
    val density = LocalDensity.current
    val (fw, fh) = CarPictures.frameOf(CarPictures.View.FULL)
    var boxW by remember { mutableStateOf(0) }
    Box(modifier.clip(TShapes.surface).background(T.colors.card).onSizeChanged { boxW = it.width }) {
        val k = if (boxW > 0) minOf(boxW.toFloat() / fw, 1f) else 0.2f
        AndroidView(
            factory = { c ->
                TextureView(c).also { tv ->
                    tv.keepScreenOn = true
                    onReady(runCatching { create(tv) })
                }
            },
            modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                .requiredSize(with(density) { fw.toDp() }, with(density) { fh.toDp() })
                .graphicsLayer { scaleX = k; scaleY = k; transformOrigin = TransformOrigin(0f, 0f) },
        )
    }
}

@Composable
private fun TokenStep(token: UploadToken, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("GitHub token", style = TType.button, color = T.colors.text)
        Text(
            "Create a fine-grained token on github.com (Settings → Developer settings → Fine-grained tokens) for the NexusUI repository only, " +
                "with Contents: Read and write. Paste it here once: it's kept encrypted on this head unit and never leaves it except to GitHub.",
            style = TType.label, color = T.colors.muted,
        )
        Spacer(Modifier.height(12.dp))
        BasicTextField(
            text, { text = it.trim() }, singleLine = true, textStyle = TType.body.copy(color = T.colors.text), cursorBrush = SolidColor(T.colors.text),
            modifier = Modifier.fillMaxWidth().clip(TShapes.surface).background(T.colors.card).padding(12.dp),
        )
        Spacer(Modifier.height(12.dp))
        PillButton("Check and save", kind = ButtonKind.PRIMARY) {
            if (text.isBlank()) return@PillButton
            msg = "Checking…"
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { CarPicturesUpload(text).check() } }
                    .onSuccess { token.set(text); text = ""; msg = null; onSaved() }
                    .onFailure { msg = it.message ?: "The token didn't work" }
            }
        }
        msg?.let { Text(it, style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 8.dp)) }
    }
}

@Composable
private fun CarsStep(
    cars: List<CarModel>, published: Map<String, CarPictures.PictureSet>, modelSha: Map<String, String>, chosen: MutableList<String>,
    busy: String?, onRemoveToken: () -> Unit, onNext: () -> Unit,
) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("1. Choose the cars", style = TType.button, color = T.colors.text)
        busy?.let { Text(it, style = TType.label, color = T.colors.muted) }
        Spacer(Modifier.height(8.dp))
        cars.forEach { car ->
            val set = published[car.id]
            val sha = modelSha[car.id] ?: car.sha256
            val status = when {
                set == null -> "No pictures yet"
                sha.isNotEmpty() && set.upToDate(sha) -> "Up to date (${set.files.size})"
                else -> "Out of date: the car or the renderer changed"
            }
            val on = car.id in chosen
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(TShapes.surface).background(T.colors.card)
                    .then(if (on) Modifier.border(2.dp, T.colors.text, TShapes.surface) else Modifier)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(car.name + if (car.builtIn) " (built in)" else "", style = TType.button, color = T.colors.text)
                    Text(status, style = TType.label, color = T.colors.muted)
                }
                PillButton(if (on) "Chosen" else "Choose", kind = if (on) ButtonKind.PRIMARY else ButtonKind.GREY) {
                    if (on) chosen.remove(car.id) else chosen.add(car.id)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "${chosen.size} ${if (chosen.size == 1) "car" else "cars"} × ${CarPictures.all().size} pictures. Cars not on this head unit are downloaded first.",
            style = TType.label, color = T.colors.muted,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (chosen.isNotEmpty() && busy == null) PillButton("Next: preview", kind = ButtonKind.PRIMARY, onClick = onNext)
            PillButton("Remove token", kind = ButtonKind.GREY, onClick = onRemoveToken)
        }
    }
}

@Composable
private fun PreviewStep(outDir: File, taken: Map<String, CarPictures.Entry>?, busy: String?, onBack: () -> Unit, onRenderAll: () -> Unit) {
    Column {
        Text("2. Check the look", style = TType.button, color = T.colors.text)
        Text("Metallic white, day, lamps off. If the framing or lighting looks wrong, stop here.", style = TType.label, color = T.colors.muted)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(CarPictures.View.SPLIT, CarPictures.View.FULL).forEach { v ->
                val e = taken?.get(CarPictures.key(CarPaint.WHITE, v, CarPictures.Variant.DAY_OFF))
                Box(Modifier.weight(if (v == CarPictures.View.SPLIT) 1f else 2f).fillMaxSize().clip(TShapes.surface).background(T.colors.card)) {
                    e?.let { Picture(File(outDir, it.file), it.sha256, Modifier.fillMaxSize().padding(8.dp)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Back", kind = ButtonKind.GREY, onClick = onBack)
            if (busy == null && taken != null) PillButton("Render all", kind = ButtonKind.PRIMARY, onClick = onRenderAll)
        }
    }
}

@Composable
private fun ReviewStep(
    outDir: File, cars: List<CarModel>, taken: Map<String, Map<String, CarPictures.Entry>>, busy: String?, onRedo: (CarModel, String) -> Unit,
) {
    Column {
        Text("3. Review", style = TType.button, color = T.colors.text)
        Text(busy ?: "Tap a picture to take it again. Upload when they all look right.", style = TType.label, color = T.colors.muted)
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            cars.forEach { car ->
                item(span = { GridItemSpan(maxLineSpan) }) { Text(car.name, style = TType.button, color = T.colors.text) }
                items(CarPictures.all(), key = { (p, v, x) -> car.id + CarPictures.key(p, v, x) }) { (p, v, x) ->
                    val k = CarPictures.key(p, v, x)
                    val e = taken[car.id]?.get(k)
                    Column(
                        Modifier.clip(TShapes.surface).background(if (x.dark) androidx.compose.ui.graphics.Color(0xFF1B1D21) else androidx.compose.ui.graphics.Color(0xFFE9EAEC))
                            .then(if (busy == null) Modifier.pressable { onRedo(car, k) } else Modifier).padding(6.dp),
                    ) {
                        Box(Modifier.fillMaxWidth().aspectRatio(1.6f)) {
                            if (e != null) Picture(File(outDir, e.file), e.sha256, Modifier.fillMaxSize())
                            else Text("Missing", style = TType.label, color = T.colors.danger, modifier = Modifier.align(Alignment.Center))
                        }
                        Text(k, style = TType.label, color = if (x.dark) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.Black, maxLines = 1)
                    }
                }
            }
        }
        Spacer(Modifier.height(56.dp))
    }
}

@Composable
private fun Picture(file: File, sha: String, modifier: Modifier) {
    val ctx = LocalContext.current
    AsyncImage(
        ImageRequest.Builder(ctx).data(file).memoryCacheKey(sha).diskCacheKey(sha).build(), null, modifier,
    )
}

/** Saves [bmp] as WebP (with its transparency) and describes it for cars.json. */
private fun save(bmp: Bitmap, f: File, crop: IntArray): CarPictures.Entry {
    @Suppress("DEPRECATION")
    val format = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    f.outputStream().use { bmp.compress(format, WEBP_QUALITY, it) }
    val bytes = f.readBytes()
    return CarPictures.Entry(f.name, bytes.size.toLong(), sha256(bytes), crop)
}

private const val WEBP_QUALITY = 90

private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
