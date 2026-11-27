package com.nexusui.launcher.system

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import java.util.concurrent.atomic.AtomicLong

/**
 * Settings → Service → Show frame rate: how smoothly the dashboard draws on this head unit. Counts the frames the
 * app's window actually drew ([FrameMetrics]) and how many took longer than [SLOW_NS], and the 3D car's own frames.
 */
object FrameRate {
    /** Slower than this (two 60 Hz frames) shows as a stutter. */
    const val SLOW_NS = 33_000_000L

    /** Frames the 3D car has rendered (Car3dRenderer counts them). */
    val car3dFrames = AtomicLong()

    /**
     * Time the 3D car's frames held the UI thread (Car3dRenderer adds each one's): setting up the scene and handing
     * the frame to Filament. Long times here freeze the whole dashboard, not just the car.
     */
    val car3dBusyNs = AtomicLong()

    /** 3D renderers running now (0 while the car shows as pictures). */
    val car3dRenderers = java.util.concurrent.atomic.AtomicInteger()

    /** "App 182 MB · free 410 of 1830 MB": the app's memory (PSS) and the head unit's. Takes a few ms: not on the UI thread. */
    fun memory(ctx: android.content.Context): String {
        val pss = android.os.Debug.MemoryInfo().also { android.os.Debug.getMemoryInfo(it) }.totalPss / 1024
        val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mi = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val mb = 1024 * 1024
        return "App $pss MB · free ${mi.availMem / mb} of ${mi.totalMem / mb} MB" + if (mi.lowMemory) " · LOW" else ""
    }

    data class Reading(val uiFps: Int, val slowPct: Int, val car3dFps: Int, val worstMs: Int, val car3dMs: Int = 0) {
        /** Stutter the eye sees. A still screen draws few frames, and those few aren't slow, so it stays green. */
        val level: Int get() = when {
            worstMs < STILL_OK_MS -> 0
            slowPct >= 20 -> 2
            slowPct >= 5 -> 1
            else -> 0
        }
    }

    /** A slowest frame under this can't be seen as a stutter, whatever the share of "slow" frames. */
    const val STILL_OK_MS = 50

    /** Pure, unit tested: a reading from the counts over [elapsedNs]. */
    fun reading(frames: Long, slow: Long, car3d: Long, worstNs: Long, elapsedNs: Long, car3dBusyNs: Long = 0): Reading {
        val s = elapsedNs.coerceAtLeast(1) / 1e9
        return Reading(
            uiFps = Math.round(frames / s).toInt(),
            slowPct = if (frames > 0) Math.round(100.0 * slow / frames).toInt() else 0,
            car3dFps = Math.round(car3d / s).toInt(),
            worstMs = (worstNs / 1_000_000).toInt(),
            car3dMs = if (car3d > 0) Math.round(car3dBusyNs / 1e6 / car3d).toInt() else 0,
        )
    }

    /** Counts a window's frames while started; [read] then gives the reading since the last read. */
    class Meter(private val activity: Activity) {
        private val frames = AtomicLong(); private val slow = AtomicLong(); private val worst = AtomicLong()
        private var thread: HandlerThread? = null
        private val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            val ns = m.getMetric(FrameMetrics.TOTAL_DURATION)
            frames.incrementAndGet()
            if (ns > SLOW_NS) slow.incrementAndGet()
            worst.accumulateAndGet(ns) { a, b -> maxOf(a, b) }
        }
        private var lastNs = 0L; private var lastCar = 0L; private var lastBusy = 0L

        fun start() {
            if (thread != null) return
            val t = HandlerThread("frame-rate").also { it.start() }
            thread = t
            activity.window.addOnFrameMetricsAvailableListener(listener, Handler(t.looper))
            lastNs = System.nanoTime(); lastCar = car3dFrames.get(); lastBusy = car3dBusyNs.get()
        }

        fun stop() {
            val t = thread ?: return
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
            t.quitSafely(); thread = null
        }

        fun read(): Reading {
            val now = System.nanoTime(); val car = car3dFrames.get(); val busy = car3dBusyNs.get()
            val r = reading(frames.getAndSet(0), slow.getAndSet(0), car - lastCar, worst.getAndSet(0), now - lastNs, busy - lastBusy)
            lastNs = now; lastCar = car; lastBusy = busy
            return r
        }
    }
}
