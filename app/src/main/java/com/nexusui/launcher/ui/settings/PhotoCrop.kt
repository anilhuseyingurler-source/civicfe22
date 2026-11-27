package com.nexusui.launcher.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.theme.TType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Square crop of a picked photo for the profile avatar. Pure math, unit tested. */
object PhotoCropMath {
    const val MAX_ZOOM = 5f

    /** Scale that makes the [w] × [h] image just cover a [box]-wide square. */
    fun coverScale(w: Int, h: Int, box: Float): Float = box / min(w, h).toFloat()

    /** Keeps the image covering the square: how far it may move from centred, each way, at scale [k]. */
    fun clampOffset(off: Offset, w: Int, h: Int, k: Float, box: Float): Offset {
        val mx = max(0f, (w * k - box) / 2f)
        val my = max(0f, (h * k - box) / 2f)
        return Offset(off.x.coerceIn(-mx, mx), off.y.coerceIn(-my, my))
    }

    /** The part of the image (in image pixels: left, top, size) inside the square, for scale [k] and [off] from centred. */
    fun sourceSquare(w: Int, h: Int, k: Float, off: Offset, box: Float): Triple<Int, Int, Int> {
        val left = (w * k / 2f - box / 2f - off.x) / k
        val top = (h * k / 2f - box / 2f - off.y) / k
        val side = (box / k).roundToInt().coerceIn(1, min(w, h))
        return Triple(left.roundToInt().coerceIn(0, w - side), top.roundToInt().coerceIn(0, h - side), side)
    }
}

/** Reads the picked image (upright, at most about [maxSide] px on its long side). Null if it can't be read. */
suspend fun loadForCrop(context: Context, uri: Uri, maxSide: Int = 2048): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        if (Build.VERSION.SDK_INT >= 28) {
            val src = android.graphics.ImageDecoder.createSource(context.contentResolver, uri)
            android.graphics.ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                val long = max(info.size.width, info.size.height)
                if (long > maxSide) {
                    val f = maxSide.toFloat() / long
                    dec.setTargetSize((info.size.width * f).roundToInt().coerceAtLeast(1), (info.size.height * f).roundToInt().coerceAtLeast(1))
                }
                dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }
    }.getOrNull()
}

/** Cuts the square out of [bmp] and scales it to [out] px. */
fun cropSquare(bmp: Bitmap, left: Int, top: Int, side: Int, out: Int = 512): Bitmap {
    val dst = Bitmap.createBitmap(out, out, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(dst).drawBitmap(
        bmp, android.graphics.Rect(left, top, left + side, top + side), android.graphics.Rect(0, 0, out, out),
        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
    )
    return dst
}

/**
 * Full-screen crop step after a profile photo is picked: drag to move, pinch to zoom, the round guide shows the
 * avatar. Save hands back the square (512 px); Cancel keeps the old photo.
 */
@Composable
fun PhotoCropScreen(uri: Uri, onCancel: () -> Unit, onSave: (Bitmap) -> Unit) {
    val ctx = LocalContext.current
    var bmp by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri) { mutableStateOf(false) }
    LaunchedEffect(uri) { bmp = loadForCrop(ctx, uri); failed = bmp == null }
    val boxDp = 360.dp
    // Pinch zoom (1 = the photo just covers the square) and how far it's moved from centred, in screen px.
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var off by remember(uri) { mutableStateOf(Offset.Zero) }
    var boxPx by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.92f))
            // Taps on the backdrop don't reach the screen underneath.
            .clickable(remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Move and zoom the photo", style = TType.button, color = Color.White)
            Spacer(Modifier.height(12.dp))
            val b = bmp
            Box(Modifier.size(boxDp).clipToBounds(), contentAlignment = Alignment.Center) {
                when {
                    b != null -> CropArea(b, zoom, off, onBox = { boxPx = it }) { z, o -> zoom = z; off = o }
                    failed -> Text("This picture can't be opened", style = TType.body, color = Color.White)
                    else -> Text("Loading…", style = TType.body, color = Color.White.copy(alpha = 0.6f))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Cancel", kind = ButtonKind.GREY, minWidth = 120.dp, onClick = onCancel)
                PillButton("Save", kind = ButtonKind.PRIMARY, minWidth = 120.dp) {
                    val bm = bmp ?: return@PillButton
                    if (boxPx <= 0f) return@PillButton
                    val k = PhotoCropMath.coverScale(bm.width, bm.height, boxPx) * zoom
                    val (l, t, side) = PhotoCropMath.sourceSquare(bm.width, bm.height, k, off, boxPx)
                    onSave(cropSquare(bm, l, t, side))
                }
            }
        }
    }
}

@Composable
private fun CropArea(bmp: Bitmap, zoom: Float, off: Offset, onBox: (Float) -> Unit, onChange: (Float, Offset) -> Unit) {
    val image = remember(bmp) { bmp.asImageBitmap() }
    val zoomNow = androidx.compose.runtime.rememberUpdatedState(zoom)
    val offNow = androidx.compose.runtime.rememberUpdatedState(off)
    Canvas(
        Modifier.fillMaxSize()
            .onSizeChanged { onBox(it.width.toFloat()) }
            .pointerInput(bmp) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val box = size.width.toFloat()
                    val z = (zoomNow.value * gestureZoom).coerceIn(1f, PhotoCropMath.MAX_ZOOM)
                    val k = PhotoCropMath.coverScale(bmp.width, bmp.height, box) * z
                    onChange(z, PhotoCropMath.clampOffset(offNow.value + pan, bmp.width, bmp.height, k, box))
                }
            },
    ) {
        val box = size.width
        val k = PhotoCropMath.coverScale(bmp.width, bmp.height, box) * zoom
        val o = PhotoCropMath.clampOffset(off, bmp.width, bmp.height, k, box)
        val dw = bmp.width * k; val dh = bmp.height * k
        drawImage(
            image,
            dstOffset = IntOffset((box / 2f - dw / 2f + o.x).roundToInt(), (box / 2f - dh / 2f + o.y).roundToInt()),
            dstSize = IntSize(dw.roundToInt(), dh.roundToInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.Medium,
        )
        // Dim outside the round avatar, with a thin ring on its edge.
        val ring = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, box, box))
            addOval(androidx.compose.ui.geometry.Rect(0f, 0f, box, box))
        }
        drawPath(ring, Color.Black.copy(alpha = 0.55f))
        drawCircle(Color.White.copy(alpha = 0.8f), radius = box / 2f - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
    }
}
