package com.nexusui.launcher.ui.home

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.nexusui.launcher.LauncherApp
import com.nexusui.launcher.car.CarCatalog
import com.nexusui.launcher.car.CarPictures
import com.nexusui.launcher.data.CarPaint
import com.nexusui.launcher.ui.theme.LocalDarkness
import com.nexusui.launcher.ui.theme.LocalLowPerf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** The car and paint whose pictures show: the chosen ones once downloaded, else the built-in car's default paint. */
internal fun pictureChoice(state: HomeUiState): Pair<String, CarPaint>? {
    val cm = state.carModels
    val chosen = state.settings.carModel?.takeIf { it in cm.pictures } ?: CarCatalog.BUILT_IN_ID
    val paint = state.settings.carPaint
    val fallback = CarCatalog.BUILT_IN_ID to CarPaint.entries.first()
    return when {
        "$chosen/${paint.name}" in cm.picturesHere -> chosen to paint
        "${fallback.first}/${fallback.second.name}" in cm.picturesHere -> fallback
        else -> null
    }
}

/**
 * Head units that don't run the 3D car (low-performance mode, no OpenGL ES 3, or 3D turned off) show the car as
 * pictures rendered ahead of time ([CarPictures]): split view or full screen, day or night, lamps off or on, as the
 * dashboard is. Each picture is placed where the 3D car would be: its frame is as tall as the panel and centred on the
 * visible part. On a screen wider than the frame, its sides fade into the panel. Nothing can be dragged or adjusted.
 * [onShown]: whether a picture is on screen (the old photos show until then).
 */
@Composable
internal fun CarPictureLayer(
    state: HomeUiState, actions: HomeActions, progress: () -> Float, contentScale: () -> Float, stageW: () -> Int,
    onShown: (Boolean) -> Unit, modifier: Modifier = Modifier,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val cm = state.carModels
    val chosen = state.settings.carModel?.takeIf { it in cm.pictures } ?: CarCatalog.BUILT_IN_ID
    // The list (with the pictures) when there's none yet, then the chosen car's paint and the built-in fallback.
    LaunchedEffect(cm.pictures.isEmpty()) { if (cm.pictures.isEmpty()) actions.refreshCarModels() }
    LaunchedEffect(chosen, state.settings.carPaint, cm.pictures) {
        actions.fetchCarPictures(CarCatalog.BUILT_IN_ID, CarPaint.entries.first())
        actions.fetchCarPictures(chosen, state.settings.carPaint)
    }
    // Previews (the screenshots) have no app: they show the bundled built-in car, read from the app's assets.
    val preview = androidx.compose.ui.platform.LocalInspectionMode.current
    val bundled = androidx.compose.runtime.remember(preview) {
        if (!preview) null else runCatching {
            CarPictures.parseSet(ctx.assets.open(CarPictures.BUNDLED_DIR + CarPictures.BUNDLED_JSON).bufferedReader().use { it.readText() })
        }.getOrNull()
    }
    val choice = if (preview) bundled?.let { CarCatalog.BUILT_IN_ID to CarPaint.entries.first() } else pictureChoice(state)
    val set = if (preview) bundled else choice?.let { cm.pictures[it.first] }
    val dark = LocalDarkness.current >= 0.5f
    val lights = state.lights.on
    val paint = choice?.second ?: CarPaint.entries.first()
    val split = set?.let { CarPictures.entryOf(it, paint, CarPictures.View.SPLIT, dark, lights) }
    val full = set?.let { CarPictures.entryOf(it, paint, CarPictures.View.FULL, dark, lights) }
    val store = (ctx.applicationContext as? LauncherApp)?.carModels
    fun where(e: CarPictures.Entry?) = e?.let { if (preview) ASSET + CarPictures.BUNDLED_DIR + it.file else store?.pictureFile(it)?.path }
    val splitImg = rememberPicture(where(split), preview)
    val fullImg = rememberPicture(where(full), preview)
    val shown = splitImg != null || fullImg != null
    SideEffect { onShown(shown) }
    val low = LocalLowPerf.current
    Spacer(
        modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawBehind {
            val p = progress().let { if (low) (if (it >= 0.5f) 1f else 0f) else it }
            val visibleW = stageW() * contentScale()
            // Draw phase only: cheap while the panel glides.
            if (split != null && splitImg != null && p < 1f) drawPicture(splitImg, split.crop, CarPictures.View.SPLIT, visibleW, 1f - p, fade = p < 0.5f)
            if (full != null && fullImg != null && p > 0f) drawPicture(fullImg, full.crop, CarPictures.View.FULL, visibleW, p, fade = p >= 0.5f)
        },
    )
}

/** Draws [img] (cropped at [crop] from its view's frame) where the 3D car would be, and fades the frame's sides if [fade]. */
private fun DrawScope.drawPicture(img: ImageBitmap, crop: IntArray, view: CarPictures.View, visibleW: Float, alpha: Float, fade: Boolean) {
    val (fw, fh) = CarPictures.frameOf(view)
    val s = size.height / fh
    val frameW = fw * s
    val frameLeft = visibleW / 2f - frameW / 2f
    drawImage(
        img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
        dstOffset = IntOffset((frameLeft + crop[0] * s).roundToInt(), (crop[1] * s).roundToInt()),
        dstSize = IntSize((crop[2] * s).roundToInt(), (crop[3] * s).roundToInt()), alpha = alpha.coerceIn(0f, 1f),
    )
    // A wider screen than the frame: the floor would end in a straight edge, so its sides fade out instead.
    if (fade && frameW < visibleW - 1f) {
        drawRect(
            Brush.horizontalGradient(
                0f to Color.Transparent, SIDE_FADE to Color.Black, 1f - SIDE_FADE to Color.Black, 1f to Color.Transparent,
                startX = frameLeft, endX = frameLeft + frameW,
            ),
            topLeft = Offset(frameLeft, 0f), size = Size(frameW, size.height), blendMode = BlendMode.DstIn,
        )
    }
}

/** How much of the frame's width fades out at each side, on screens wider than the frame. */
private const val SIDE_FADE = 0.12f

/** The decoded pictures in use (split view and full screen, and the ones before a day/night or lamps change). */
private val pictureCache = LruCache<String, ImageBitmap>(4)

/** Marks a path in the app's assets (previews) rather than a file. */
private const val ASSET = "asset:"

/**
 * The picture at [path], decoded off the UI thread; the previous one stays until the new one is ready. Previews
 * ([now]) decode it straight away, since a screenshot is taken before anything else runs.
 */
@Composable
private fun rememberPicture(path: String?, now: Boolean = false): ImageBitmap? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun decode(p: String) = runCatching {
        if (p.startsWith(ASSET)) ctx.assets.open(p.removePrefix(ASSET)).use { BitmapFactory.decodeStream(it) } else BitmapFactory.decodeFile(p)
    }.getOrNull()?.asImageBitmap()
    if (now) return androidx.compose.runtime.remember(path) { path?.let(::decode) }
    val img by produceState<ImageBitmap?>(path?.let { pictureCache.get(it) }, path) {
        if (path == null) { value = null; return@produceState }
        pictureCache.get(path)?.let { value = it; return@produceState }
        withContext(Dispatchers.IO) { decode(path) }?.let { pictureCache.put(path, it); value = it }
    }
    return img
}
