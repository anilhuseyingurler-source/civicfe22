package com.nexusui.launcher.ui.home

import android.graphics.Bitmap
import android.view.TextureView
import com.nexusui.launcher.car.CarPictures
import com.nexusui.launcher.data.CarPaint
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer

/**
 * The Car pictures wizard's camera: the app's own 3D renderer on [tv] (as large as the biggest frame,
 * [CarPictures.frameOf]), drawing one car as the dashboard would, at full quality, with the default view angles and
 * floor. Each [shoot] sets up one picture, waits for its frames, and takes what's drawn. Main thread only.
 */
internal class CarPictureShooter(private val tv: TextureView, glb: ByteBuffer) {
    private var settled: CompletableDeferred<Unit>? = null
    private val renderer = Car3dRenderer(tv, glb, onFirstFrames = {}, onFrame = { tv.invalidate() }, onSettled = { settled?.complete(Unit) })

    /**
     * One picture, cropped to what's drawn: the bitmap and its crop (x, y, w, h) within the view's frame. Throws with
     * what went wrong (not drawn in time, not readable, blank) and the renderer's state.
     */
    suspend fun shoot(paint: CarPaint, view: CarPictures.View, variant: CarPictures.Variant): Pair<Bitmap, IntArray> {
        val (fw, fh) = CarPictures.frameOf(view)
        val done = CompletableDeferred<Unit>().also { settled = it }
        renderer.update(
            Car3dRenderer.Frame(
                paint = PaintLook.of(paint), dark = if (variant.dark) 1f else 0f, lowPerf = false,
                lightsOn = variant.lights, lampLevel = if (variant.lights) 1f else 0f,
                progress = if (view == CarPictures.View.FULL) 1f else 0f, yaw = 0.0, elevation = 0.0, visibleW = fw.toFloat(),
            ),
        )
        // (Not drawn in time: still try to read what's there, the frames may just not have been counted.)
        val inTime = withTimeoutOrNull(SHOT_TIMEOUT_MS) { done.await() } != null
        // The last frame is handed to the screen a frame or two later on some drivers.
        delay(LATCH_MS)
        fun fail(why: String): Nothing = error("$why (view ${tv.width} × ${tv.height}, renderer: ${renderer.describe()})")
        if (tv.width == 0 || tv.height == 0) fail("The drawing view has no size")
        val all = runCatching { tv.getBitmap(tv.width, tv.height) }.getOrNull()
            ?: fail(if (inTime) "The picture couldn't be read" else "Nothing was drawn in ${SHOT_TIMEOUT_MS / 1000} s")
        // Only the view's frame: the dashboard shows nothing to the right of it (the map is there in split view).
        val w = minOf(fw, all.width); val h = minOf(fh, all.height)
        val px = IntArray(w * h).also { all.getPixels(it, 0, w, 0, 0, w, h) }
        all.recycle()
        CarPictures.clean(px, w, h)
        val crop = CarPictures.crop(px, w, h) ?: fail(if (inTime) "The picture is blank" else "Nothing was drawn in ${SHOT_TIMEOUT_MS / 1000} s")
        val out = Bitmap.createBitmap(px, crop[1] * w + crop[0], w, crop[2], crop[3], Bitmap.Config.ARGB_8888)
        return out to crop
    }

    fun destroy() = renderer.destroy()

    private companion object {
        const val SHOT_TIMEOUT_MS = 10_000L
        const val LATCH_MS = 120L
    }
}
