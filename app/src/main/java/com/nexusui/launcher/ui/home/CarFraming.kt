package com.nexusui.launcher.ui.home

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Camera for the 3D car, following the Tesla UI prototype's vehicle scene (createVehicleScene.ts):
 * the panel's progress (0 = split view, 1 = full screen) lowers the camera from a raised 3/4 front view
 * (30° up, 9 m away) to a lower, more front-on one (25° round, 10° up, 5.9 m), and in full screen the car can be
 * orbited. Plain math (no Filament), shared by the renderer, the touch area and unit tests.
 *
 * The model (assets/models/tesla.glb, any car built with tools/car-model) is 4.7 m long like the prototype's car: wheels on the floor
 * (y = 0), centred on x / z, front facing +Z. The prototype's car faces −Z, so its x and z are mirrored here.
 */
/** A paint as the renderer applies it: linear colour, metallic, roughness. Blends smoothly between two paints. */
internal data class PaintLook(val r: Float, val g: Float, val b: Float, val metallic: Float, val roughness: Float) {
    fun lerp(to: PaintLook, t: Float): PaintLook {
        val k = t.coerceIn(0f, 1f)
        fun mix(a: Float, b: Float) = a + (b - a) * k
        return PaintLook(mix(r, to.r), mix(g, to.g), mix(b, to.b), mix(metallic, to.metallic), mix(roughness, to.roughness))
    }

    companion object {
        fun of(p: com.nexusui.launcher.data.CarPaint): PaintLook {
            val c = p.rgb.toInt()
            return PaintLook(
                CarFraming.srgbToLinear((c shr 16) and 0xFF), CarFraming.srgbToLinear((c shr 8) and 0xFF), CarFraming.srgbToLinear(c and 0xFF),
                p.metallic, p.roughness,
            )
        }

        /** A custom colour from the colour wheel: metallic, like the Silver, Blue and Red paints. */
        fun custom(argb: Int): PaintLook = PaintLook(
            CarFraming.srgbToLinear((argb shr 16) and 0xFF), CarFraming.srgbToLinear((argb shr 8) and 0xFF), CarFraming.srgbToLinear(argb and 0xFF),
            CUSTOM_METALLIC, CUSTOM_ROUGHNESS,
        )

        const val CUSTOM_METALLIC = 0.6f
        const val CUSTOM_ROUGHNESS = 0.34f
    }
}

object CarFraming {
    /**
     * The car's outline in metres (x, y, z triples): its outermost vertices in 160 directions, taken from the
     * prepared glb (without floor and reflection). Projected, they give the car's real silhouette on screen,
     * much tighter than its bounding box, whose corners stick out far beyond the roof and bonnet.
     * This is the built-in Tesla Model 3's; a downloaded car brings its own ([outline]).
     */
    val OUTLINE = doubleArrayOf(
        0.476, 1.391, -0.425, -0.629, 1.343, 0.004, 0.144, 1.293, -1.393, 0.656, 1.294, 0.248,
        -0.592, 1.369, -0.626, 0.573, 1.305, -1.18, -0.739, 0.752, 1.903, -0.438, 1.008, -2.214,
        0.666, 1.303, 0.185, -0.682, 1.281, 0.259, 0.424, 1.009, -2.219, 0.71, 0.721, 1.978,
        -0.562, 1.231, -1.475, 0.592, 1.339, -0.931, -0.759, 0.733, 1.937, -0.152, 1.018, -2.277,
        0.779, 0.766, 1.853, -1.053, 0.999, 0.627, 0.578, 0.993, -2.142, -0.087, 0.565, 2.343,
        -0.555, 0.996, -2.157, 1.058, 0.996, 0.626, -0.823, 0.742, 1.842, 0.273, 1.015, -2.258,
        0.74, 0.689, 2.009, -0.777, 0.942, -1.912, 0.751, 0.942, -1.985, -0.368, 0.547, 2.311,
        -0.405, 1.01, -2.225, 0.94, 0.685, 1.749, -1.057, 0.994, 0.637, 0.521, 1.0, -2.177,
        0.26, 0.56, 2.33, -0.762, 0.9, -2.045, 1.065, 0.987, 0.622, -0.856, 0.579, 2.024,
        0.001, 1.019, -2.286, 0.842, 0.576, 2.039, -1.065, 0.987, 0.622, 0.763, 0.9, -2.045,
        -0.282, 0.559, 2.327, -0.52, 1.0, -2.178, 0.941, 0.692, 1.732, -0.905, 0.589, 1.948,
        0.387, 0.541, 2.307, -0.78, 0.88, -2.035, 0.793, 0.869, -2.022, -0.745, 0.555, 2.123,
        -0.271, 1.015, -2.258, 0.878, 0.583, 1.995, -1.077, 0.959, 0.628, 0.754, 0.906, -2.05,
        0.086, 0.565, 2.343, -0.771, 0.891, -2.04, 1.094, 0.914, 0.608, -0.868, 0.581, 2.009,
        0.184, 1.018, -2.273, 0.763, 0.558, 2.111, -0.968, 0.62, -1.609, 0.799, 0.851, -2.023,
        -0.388, 0.541, 2.306, -0.47, 1.005, -2.201, 0.914, 0.589, 1.926, -0.924, 0.588, 1.903,
        0.505, 1.002, -2.186, 0.367, 0.547, 2.312, -0.804, 0.832, -2.019, 0.97, 0.578, -1.649,
        -0.793, 0.493, 2.103, -0.147, 0.533, -2.344, 0.876, 0.457, 2.032, -1.094, 0.913, 0.606,
        0.777, 0.521, -2.11, -0.217, 0.562, 2.335, -0.708, 0.522, -2.169, 0.965, 0.4, 1.815,
        -0.901, 0.422, 1.998, 0.419, 0.529, -2.299, 0.651, 0.204, 2.212, -0.956, 0.387, -1.744,
        0.908, 0.442, -1.87, -0.652, 0.204, 2.212, -0.441, 0.492, -2.292, 0.872, 0.214, 2.033,
        -0.956, 0.226, 1.844, 0.713, 0.442, -2.163, 0.231, 0.193, 2.328, -0.79, 0.334, -2.076,
        0.968, 0.082, -1.364, -0.829, 0.211, 2.09, 0.106, 0.438, -2.341, 0.789, 0.209, 2.126,
        -0.958, 0.102, -1.501, 0.821, 0.332, -2.037, -0.433, 0.198, 2.292, -0.664, 0.34, -2.177,
        0.956, 0.169, 1.814, -0.885, 0.214, 2.01, 0.59, 0.343, -2.215, 0.504, 0.2, 2.27,
        -0.854, 0.304, -1.961, 0.937, 0.244, -1.76, -0.739, 0.207, 2.163, -0.29, 0.35, -2.301,
        0.848, 0.212, 2.068, -0.956, 0.038, 1.604, 0.772, 0.334, -2.096, -0.045, 0.185, 2.339,
        -0.759, 0.335, -2.106, 0.956, 0.054, 1.666, -0.849, 0.211, 2.068, 0.33, 0.35, -2.294,
        0.718, 0.205, 2.175, -0.958, 0.066, -1.448, 0.905, 0.215, -1.802, -0.564, 0.201, 2.249,
        -0.568, 0.343, -2.223, 0.956, 0.1, 1.749, -0.956, 0.081, 1.723, 0.676, 0.326, -2.161,
        0.358, 0.189, 2.305, -0.826, 0.211, -1.935, 0.959, 0.034, -1.355, -0.799, 0.198, 2.109,
        -0.032, 0.326, -2.308, 0.805, 0.189, 2.094, -0.958, 0.03, -1.324, 0.816, 0.202, -1.94,
        -0.233, 0.185, 2.324, -0.734, 0.247, -2.068, 0.941, 0.037, 1.672, -0.941, 0.086, 1.759,
        0.582, 0.262, -2.162, 0.6, 0.163, 2.203, -0.942, 0.036, -1.425, 0.944, 0.017, -1.359,
        -0.639, 0.163, 2.184, -0.441, 0.231, -2.175, 0.941, 0.067, 1.732, -0.941, 0.021, 1.606,
        0.754, 0.205, -2.007, 0.089, 0.181, 2.334, -0.796, 0.202, -1.962, 0.941, 0.023, 1.506,
        -0.925, 0.031, 1.674, 0.177, 0.221, -2.204, 0.708, 0.15, 2.12, -0.942, 0.017, -1.359,
        0.928, 0.019, -1.394, -0.606, 0.152, 2.186, -0.704, 0.207, -2.046, 0.925, 0.015, 1.608,
        0.718, 0.207, -2.036, 0.606, 0.148, 2.178, -0.926, 0.007, -1.326, 0.928, 0.007, -1.325,
        -0.891, 0.011, 1.608, -0.771, 0.007, -1.361,
    )

    private val TARGET = doubleArrayOf(0.0, 0.65, 0.0)
    // Split view: the same front-left three-quarter as full screen (Tesla's split view), from higher up and further back.
    private val YAW_SPLIT = rad(-52.0) + 2 * PI
    // Full screen: Tesla's front-left three-quarter, low, the side showing.
    private val YAW_FULL = rad(-42.0) + 2 * PI
    private val EL_SPLIT = rad(30.0)
    private const val DIST_SPLIT = 7.4
    /** Full screen: close enough that the car is about half the screen wide. */
    private const val DIST_FULL = 4.7
    private val EL_FULL = rad(8.0)

    /**
     * The user's own angle for one view (Settings: long-press the car, Adjust view), on top of the default:
     * [yaw] and [el] radians more round and up, the distance × [zoom] (< 1 closer).
     */
    data class ViewAngle(val yaw: Double = 0.0, val el: Double = 0.0, val zoom: Double = 1.0) {
        /** Kept in range: the camera stays between [EDIT_EL_MIN_DEG] and [EDIT_EL_MAX_DEG] up, zoom [ZOOM_MIN]–[ZOOM_MAX]. */
        fun clamped(baseEl: Double) = copy(
            el = el.coerceIn(rad(EDIT_EL_MIN_DEG) - baseEl, rad(EDIT_EL_MAX_DEG) - baseEl),
            zoom = zoom.coerceIn(ZOOM_MIN, ZOOM_MAX),
        )
    }

    /** The saved angles of the three views. Defaults: the views as designed. */
    data class CarAngles(val split: ViewAngle = ViewAngle(), val full: ViewAngle = ViewAngle(), val chase: ViewAngle = ViewAngle()) {
        fun encode(): String = listOf(split, full, chase).joinToString(";") { "${it.yaw},${it.el},${it.zoom}" }

        companion object {
            val DEFAULT = CarAngles()
            /** "yaw,el,zoom;…" for split, full and chase; anything unreadable is the default. */
            fun decode(s: String?): CarAngles {
                val parts = s?.split(';') ?: return DEFAULT
                fun one(i: Int): ViewAngle = parts.getOrNull(i)?.split(',')?.mapNotNull { it.toDoubleOrNull() }
                    ?.takeIf { it.size == 3 }?.let { (y, e, z) -> ViewAngle(y, e, z) } ?: ViewAngle()
                return CarAngles(one(0), one(1), one(2))
            }
        }
    }

    enum class View { SPLIT, FULL, CHASE }
    /** The default elevation of each view, for [ViewAngle.clamped]. */
    fun baseEl(v: View): Double = when (v) { View.SPLIT -> EL_SPLIT; View.FULL -> EL_FULL; View.CHASE -> CHASE_EL }

    const val EDIT_EL_MIN_DEG = 2.0
    const val EDIT_EL_MAX_DEG = 70.0
    const val ZOOM_MIN = 0.6
    const val ZOOM_MAX = 1.6

    /** How far the orbit may tilt the camera, relative to the 10° full-screen view: down to 2°, up to 65°. */
    val ORBIT_EL_MIN = rad(2.0) - EL_FULL
    val ORBIT_EL_MAX = rad(65.0) - EL_FULL
    /** After the last touch, the car turns back to its view after this long, over [RETURN_MS]. */
    const val RETURN_DELAY_MS = 5_000L
    /** In the chase view (driving) the car turns back sooner after it was turned. */
    const val CHASE_RETURN_DELAY_MS = 3_000L
    const val RETURN_MS = 700

    /** Lamps fade on and off over this long; a new paint blends in over [PAINT_FADE_MS]. */
    const val LAMP_FADE_MS = 450
    const val PAINT_FADE_MS = 600

    /** After a flick the car keeps turning and slows down; higher friction stops it sooner. */
    const val FLING_FRICTION = 2f
    /** Slowest flick that still spins on, and the fastest spin (rad/s). */
    const val FLING_MIN_RAD_S = 0.3f
    const val FLING_MAX_RAD_S = 10f

    /** Horizontal finger speed (px/s) as a turn speed (rad/s): a drag across the whole view is a full turn. */
    fun flingRadPerSec(vxPxPerS: Float, viewW: Float): Float =
        if (viewW <= 0f) 0f else (vxPxPerS / viewW * 2 * PI.toFloat()).coerceIn(-FLING_MAX_RAD_S, FLING_MAX_RAD_S)

    const val NEAR = 0.1
    const val FAR = 100.0

    /**
     * The prototype's view frame is 35° tall over 630 of 1080 px of the panel, its middle 550 px down.
     * Taller cars than the prototype's (like the Avanza) need room: every car is drawn [SIZE] times as large and a little lower
     * ([FRAME_MID_Y]) to keep its roof clear of the speed readout.
     */
    private const val SIZE = 0.92
    private const val FRAME_H = 630.0 / 1080 * SIZE
    private const val FRAME_MID_Y = 0.44
    private val TAN_HALF_FOV = tan(rad(35.0) / 2)

    /**
     * Driving (Tesla's chase view): the camera sits high behind the car looking down the road ahead, so the
     * car stands low in the panel with the road (and the route's lane lines) running away above it.
     */
    private val CHASE_TARGET = doubleArrayOf(0.0, 0.6, 2.0)
    private val CHASE_EL = rad(21.0)
    private const val CHASE_DIST = 13.0

    /**
     * The wheels turn in step with the speed gauge, scaled down so they never strobe: [WHEEL_TOP_REV_S] turns a
     * second at [WHEEL_TOP_KMH] (faster would make the rim's spokes look still or backwards at the screen's frame
     * rate), proportionally slower below. A real wheel turns about 8 times a second at 60 km/h.
     */
    const val WHEEL_TOP_KMH = 140.0
    const val WHEEL_TOP_REV_S = 4.5

    /** How fast the wheels are drawn turning (rad/s) at [kmh] on the speed gauge. */
    fun wheelRadPerS(kmh: Double): Double = 2 * PI * WHEEL_TOP_REV_S * (kmh.coerceIn(0.0, WHEEL_TOP_KMH) / WHEEL_TOP_KMH)

    /**
     * Camera position for panel progress [e] and orbit offsets (radians; they count only in full screen), blended
     * toward the chase view by [drive] (0 = parked views, 1 = driving).
     */
    fun eye(e: Float, yaw: Double = 0.0, elevation: Double = 0.0, drive: Float = 0f, a: CarAngles = CarAngles.DEFAULT): DoubleArray {
        val t = e.coerceIn(0f, 1f).toDouble()
        // Each view's default, turned, tilted and zoomed by the user's saved angle for it.
        val p = lerp(YAW_SPLIT + a.split.yaw, YAW_FULL + a.full.yaw, t) + yaw * t
        val m = lerp(EL_SPLIT + a.split.el, EL_FULL + a.full.el, t) + elevation * t
        val h = lerp(DIST_SPLIT * a.split.zoom, lerp(DIST_FULL, 8.8, max(0.0, elevation / ORBIT_EL_MAX)) * a.full.zoom, t)
        val parked = doubleArrayOf(-sin(p) * cos(m) * h, TARGET[1] + sin(m) * h, cos(p) * cos(m) * h)
        val d = drive.coerceIn(0f, 1f).toDouble()
        if (d == 0.0) return parked
        // Round the side (not through the car): blend the angles, then place the camera. The nearer "behind" is
        // picked from the unorbited view, so turning the car in the chase view never flips the way round.
        val p0 = lerp(YAW_SPLIT, YAW_FULL, t)
        val chaseYaw = (if (kotlin.math.abs(p0 - 3 * PI) < kotlin.math.abs(p0 - PI)) 3 * PI else PI) + a.chase.yaw
        val bp = lerp(p, chaseYaw, d); val bm = lerp(m, CHASE_EL + a.chase.el, d); val bh = lerp(h, CHASE_DIST * a.chase.zoom, d)
        val tg = chaseFrame(drive, 0.0)
        val eye = doubleArrayOf(tg[0] - sin(bp) * cos(bm) * bh, tg[1] + sin(bm) * bh, tg[2] + cos(bp) * cos(bm) * bh)
        // Turning the car in the chase view: camera and target circle the car's middle together (the yaw that the
        // blend above leaves out, all of it once fully in the chase view).
        return aroundCar(eye, yaw * t * d)
    }

    /**
     * What the camera looks at: the car's middle, moving ahead of the car while driving. [yaw] and [e] are the
     * orbit and panel progress, which turn it round the car in the chase view (as [eye] does).
     */
    fun target(drive: Float = 0f, yaw: Double = 0.0, e: Float = 1f): DoubleArray =
        chaseFrame(drive, yaw * e.coerceIn(0f, 1f) * drive.coerceIn(0f, 1f))

    private fun chaseFrame(drive: Float, turn: Double): DoubleArray {
        val d = drive.coerceIn(0f, 1f).toDouble()
        val tg = doubleArrayOf(lerp(TARGET[0], CHASE_TARGET[0], d), lerp(TARGET[1], CHASE_TARGET[1], d), lerp(TARGET[2], CHASE_TARGET[2], d))
        return aroundCar(tg, turn)
    }

    /** [pt] turned by [a] radians about the vertical axis through the car's middle (same sense as the orbit yaw). */
    private fun aroundCar(pt: DoubleArray, a: Double): DoubleArray {
        if (a == 0.0) return pt
        val c = cos(a); val s = sin(a)
        return doubleArrayOf(pt[0] * c - pt[2] * s, pt[1], pt[0] * s + pt[2] * c)
    }

    /** Focal length in pixels for a panel [viewH] px tall. */
    fun focalPx(viewH: Int): Double = FRAME_H * viewH / 2 / TAN_HALF_FOV

    /**
     * Free space for the car while it is orbited, as fractions of the visible panel: below the speed readout,
     * above the cards, clear of the engine readings on the left (and as much on the right, to stay centred).
     */
    private const val FREE_LEFT = 0.1
    private const val FREE_RIGHT = 0.9
    private const val FREE_TOP = 0.33
    private const val FREE_BOTTOM = 0.765

    /**
     * How an orbited view is fitted into the free space: scale (≤ 1, the camera backing off) and a shift of the
     * picture in px. The car's default views are never changed (the free space always includes them).
     */
    fun fit(e: Float, yaw: Double, elevation: Double, viewH: Int, visibleW: Float, a: CarAngles = CarAngles.DEFAULT): DoubleArray {
        if (yaw == 0.0 && elevation == 0.0) return doubleArrayOf(1.0, 0.0, 0.0)
        val d = rawBounds(e, 0.0, 0.0, viewH, visibleW, a = a)
        val b = rawBounds(e, yaw, elevation, viewH, visibleW, a = a)
        val l = min(d[0], FREE_LEFT * visibleW); val r = max(d[2], FREE_RIGHT * visibleW)
        val t = min(d[1], FREE_TOP * viewH); val btm = max(d[3], FREE_BOTTOM * viewH)
        val k = minOf(1.0, (r - l) / (b[2] - b[0]), (btm - t) / (b[3] - b[1]))
        // Scaled around the picture's centre point, then moved back inside the free space if needed.
        val cx = visibleW / 2.0; val cy = viewH * FRAME_MID_Y
        val x0 = cx + k * (b[0] - cx); val x1 = cx + k * (b[2] - cx)
        val y0 = cy + k * (b[1] - cy); val y1 = cy + k * (b[3] - cy)
        val dx = when { x0 < l -> l - x0; x1 > r -> r - x1; else -> 0.0 }
        val dy = when { y0 < t -> t - y0; y1 > btm -> btm - y1; else -> 0.0 }
        return doubleArrayOf(k, dx, dy)
    }

    /**
     * Column-major projection for a [viewW] × [viewH] px view of which the left [visibleW] px show:
     * the car is centred on the visible part, at the prototype's height and scale, adjusted by [fit].
     */
    fun projection(viewW: Int, viewH: Int, visibleW: Float, fit: DoubleArray = doubleArrayOf(1.0, 0.0, 0.0)): DoubleArray {
        val f = focalPx(viewH) * fit[0]
        val cx = visibleW / 2.0 + fit[1]
        val cyUp = viewH * (1 - FRAME_MID_Y) - fit[2]
        val sx = 2 * f / viewW; val tx = 2 * cx / viewW - 1
        val sy = 2 * f / viewH; val ty = 2 * cyUp / viewH - 1
        val a = -(FAR + NEAR) / (FAR - NEAR)
        val b = -2 * FAR * NEAR / (FAR - NEAR)
        return doubleArrayOf(
            sx, 0.0, 0.0, 0.0,
            0.0, sy, 0.0, 0.0,
            -tx, -ty, a, -1.0,
            0.0, 0.0, b, 0.0,
        )
    }

    /** Where the car's box lands on screen (fitted): left, top, right, bottom in px (y down) of the view. */
    fun screenBounds(e: Float, yaw: Double, elevation: Double, viewH: Int, visibleW: Float, a: CarAngles = CarAngles.DEFAULT): FloatArray {
        val b = rawBounds(e, yaw, elevation, viewH, visibleW, a = a)
        val ft = fit(e, yaw, elevation, viewH, visibleW, a)
        val cx = visibleW / 2.0; val cy = viewH * FRAME_MID_Y
        return floatArrayOf(
            (cx + ft[0] * (b[0] - cx) + ft[1]).toFloat(), (cy + ft[0] * (b[1] - cy) + ft[2]).toFloat(),
            (cx + ft[0] * (b[2] - cx) + ft[1]).toFloat(), (cy + ft[0] * (b[3] - cy) + ft[2]).toFloat(),
        )
    }

    /** The car's box on screen in the (unfitted) view blended toward the chase view by [drive], turned by [yaw]. */
    fun driveBounds(e: Float, drive: Float, viewH: Int, visibleW: Float, yaw: Double = 0.0, a: CarAngles = CarAngles.DEFAULT): FloatArray =
        rawBounds(e, yaw, 0.0, viewH, visibleW, drive, a).let { b -> FloatArray(4) { b[it].toFloat() } }

    /** The car's box on screen before fitting: left, top, right, bottom in px (y down). */
    /** The outline of the car being shown ([OUTLINE], or a downloaded car's): set when its model loads. */
    @Volatile var outline: DoubleArray = OUTLINE

    private fun rawBounds(e: Float, yaw: Double, elevation: Double, viewH: Int, visibleW: Float, drive: Float = 0f, a: CarAngles = CarAngles.DEFAULT): DoubleArray {
        val eye = eye(e, yaw, elevation, drive, a)
        val fwd = normalize(sub(target(drive, yaw, e), eye))
        val right = normalize(cross(fwd, doubleArrayOf(0.0, 1.0, 0.0)))
        val up = cross(right, fwd)
        val f = focalPx(viewH)
        val cx = visibleW / 2.0
        val cy = viewH * FRAME_MID_Y
        var x0 = Double.MAX_VALUE; var x1 = -Double.MAX_VALUE; var y0 = Double.MAX_VALUE; var y1 = -Double.MAX_VALUE
        val outline = outline
        for (i in outline.indices step 3) {
            val d = doubleArrayOf(outline[i] - eye[0], outline[i + 1] - eye[1], outline[i + 2] - eye[2])
            val depth = dot(d, fwd)
            val x = cx + f * dot(d, right) / depth
            val y = cy - f * dot(d, up) / depth
            x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
        }
        return doubleArrayOf(x0, y0, x1, y1)
    }

    /** The floor colour that leaves the floor as designed (Settings → Car → Floor colour → Default). */
    const val DEFAULT_FLOOR = 0xFF808080.toInt()
    /** By day the floor is pale: it takes this share of the night's tint. */
    private const val DAY_FLOOR_TINT = 0.25f
    private const val MAX_FLOOR_TINT = 6f

    /**
     * The floor's colour factor for [argb]: its linear colour against [DEFAULT_FLOOR]'s (so the default grey changes
     * nothing, a darker colour darkens the floor, a brighter one lightens it). Night takes it fully; the pale day floor
     * only a [DAY_FLOOR_TINT] share of it.
     */
    fun floorTint(argb: Int, dark: Boolean): FloatArray {
        val rgb = floatArrayOf(srgbToLinear(argb shr 16 and 0xFF), srgbToLinear(argb shr 8 and 0xFF), srgbToLinear(argb and 0xFF))
        val lum = 0.2126f * rgb[0] + 0.7152f * rgb[1] + 0.0722f * rgb[2]
        // The colour's hue at the floor's own brightness, [FLOOR_HUE] strong; its brightness only nudges the floor's.
        val shade = kotlin.math.sqrt((lum / srgbToLinear(0x80)).coerceAtLeast(0f))
        val night = rgb.map { c ->
            val hue = if (lum > 1e-4f) c / lum else 1f
            ((1f + (hue - 1f) * FLOOR_HUE) * shade).coerceIn(0f, MAX_FLOOR_TINT)
        }
        return (if (dark) night else night.map { 1f + (it - 1f) * DAY_FLOOR_TINT }).toFloatArray()
    }

    /** How strongly the floor takes the colour's hue (1 = fully saturated). */
    private const val FLOOR_HUE = 0.6f

    /** sRGB 0..255 channel to linear light, for Filament's colour parameters. */
    fun srgbToLinear(c: Int): Float {
        val v = c / 255.0
        return (if (v <= 0.04045) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)).toFloat()
    }

    fun rad(deg: Double) = deg * PI / 180
    private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
    private fun sub(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
    private fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
    private fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    private fun normalize(a: DoubleArray): DoubleArray = Math.sqrt(dot(a, a)).let { l -> doubleArrayOf(a[0] / l, a[1] / l, a[2] / l) }
}
