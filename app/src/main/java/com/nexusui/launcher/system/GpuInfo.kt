package com.nexusui.launcher.system

import android.opengl.EGL14
import android.opengl.GLES20
import android.os.Build
import android.util.Log

/**
 * The graphics chip as its driver names it (e.g. "Adreno (TM) 610"), and the chip the system says it has, for the
 * frame-rate readout. Head units' own Version pages can show made-up specs; the driver's name can't be changed the same way.
 */
object GpuInfo {
    @Volatile private var cached: String? = null

    /** Null until [load] has run. */
    val summary: String? get() = cached

    /** Asks the driver once, off the UI thread (it creates a small throwaway GL context). */
    fun load() {
        if (cached != null) return
        Thread({
            val gpu = runCatching { rendererName() }.onFailure { Log.w("GpuInfo", "No GL renderer name", it) }.getOrNull()
            val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN } else null
            cached = label(gpu, soc, Build.HARDWARE)
        }, "gpu-info").start()
    }

    /** Pure, unit tested: "GPU Adreno (TM) 610 · chip SM6225". */
    fun label(gpu: String?, soc: String?, hardware: String?): String {
        val chip = soc ?: hardware?.takeIf { it.isNotBlank() }
        return listOfNotNull(gpu?.trim()?.takeIf { it.isNotEmpty() }?.let { "GPU $it" } ?: "GPU unknown", chip?.let { "chip $it" })
            .joinToString(" · ")
    }

    private fun rendererName(): String? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1))
        try {
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1); val n = IntArray(1)
            val attrs = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            check(EGL14.eglChooseConfig(display, attrs, 0, configs, 0, 1, n, 0) && n[0] > 0)
            val config = configs[0]
            val ctx = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            val surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            try {
                check(EGL14.eglMakeCurrent(display, surface, surface, ctx))
                return GLES20.glGetString(GLES20.GL_RENDERER)
            } finally {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(display, surface)
                EGL14.eglDestroyContext(display, ctx)
            }
        } finally {
            EGL14.eglReleaseThread()
        }
    }
}
