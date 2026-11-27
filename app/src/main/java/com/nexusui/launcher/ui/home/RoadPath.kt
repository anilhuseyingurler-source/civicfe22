package com.nexusui.launcher.ui.home

import com.nexusui.launcher.route.LatLon
import com.nexusui.launcher.route.RouteMath
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The route ahead of the car, laid on the 3D car view's road (Tesla's blue route path in the chase view). Pure, unit
 * tested. The car's frame: z ahead, x to the car's left, metres; the car's middle at 0.
 */
/**
 * The car's yaw and steer easing toward their targets ([RoadPath.turnTargets]) instead of following each GPS fix's
 * jump: about two-thirds of the way in [TAU_MS]. Pure, unit tested.
 */
class CarTurn {
    var yawDeg = 0f; private set
    var steerDeg = 0f; private set
    private var lastMs = -1L

    fun step(yawTarget: Double, steerTarget: Double, nowMs: Long) {
        val dt = if (lastMs < 0) 0L else (nowMs - lastMs).coerceIn(0L, 500L)
        lastMs = nowMs
        val k = (1 - kotlin.math.exp(-dt.toDouble() / TAU_MS)).toFloat()
        yawDeg += (yawTarget.toFloat() - yawDeg) * k
        steerDeg += (steerTarget.toFloat() - steerDeg) * k
        // Settled: exactly the target (no endless tiny redraws).
        if (kotlin.math.abs(yawDeg - yawTarget) < 0.02) yawDeg = yawTarget.toFloat()
        if (kotlin.math.abs(steerDeg - steerTarget) < 0.02) steerDeg = steerTarget.toFloat()
    }

    /** Straight at once (Car steering switched off): no easing that could stop part-way when redraws pause. */
    fun reset() { yawDeg = 0f; steerDeg = 0f; lastMs = -1L }

    companion object { const val TAU_MS = 350.0 }
}

object RoadPath {
    /** As far as the chase camera sees (the lane lines end there too). */
    const val AHEAD_M = 45.0
    /** The band is cut every this many metres. */
    const val STEP_M = 1.0
    const val WIDTH_M = 3.0
    /** The GPS seldom puts the car exactly on the route line: the band starts at the car and meets the route over this. */
    const val JOIN_M = 15.0
    /** At most this many points (45 m at 1 m, plus the start). */
    const val MAX_POINTS = 64

    /**
     * Points every [STEP_M] along [points] from the car (on segment [seg]) for [maxM], as x, z pairs in the car's
     * frame, the car heading [headingDeg] (compass). Empty when the route has no length left.
     */
    fun ahead(points: List<LatLon>, seg: Int, car: LatLon, headingDeg: Double, maxM: Double = AHEAD_M): FloatArray {
        if (points.size < 2) return FloatArray(0)
        val s = seg.coerceIn(0, points.size - 2)
        // Start where the car is level with the route.
        val t = RouteMath.toSegment(car, points[s], points[s + 1]).second
        val a = points[s]; val b = points[s + 1]
        val start = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
        val kx = 111_320.0 * cos(Math.toRadians(car.lat)); val ky = 110_540.0
        val h = Math.toRadians(headingDeg)
        val sh = sin(h); val ch = cos(h)
        // Compass offsets (east, north) to the car's frame: ahead along the heading, left across it.
        fun local(p: LatLon): Pair<Double, Double> {
            val e = (p.lon - car.lon) * kx; val n = (p.lat - car.lat) * ky
            val fwd = e * sh + n * ch
            val right = e * ch - n * sh
            return -right to fwd
        }
        // Resample the route from the start every STEP_M.
        val out = ArrayList<Pair<Double, Double>>()
        var prev = local(start)
        out += prev
        var walked = 0.0
        var nextAt = STEP_M
        var i = s + 1
        while (i < points.size && out.size < MAX_POINTS && walked < maxM) {
            val p = local(points[i])
            val dx = p.first - prev.first; val dz = p.second - prev.second
            val len = sqrt(dx * dx + dz * dz)
            while (len > 0 && walked + len >= nextAt && nextAt <= maxM && out.size < MAX_POINTS) {
                val f = (nextAt - walked) / len
                out += (prev.first + dx * f) to (prev.second + dz * f)
                nextAt += STEP_M
            }
            walked += len
            prev = p
            i++
        }
        // The route ends (destination) between steps: end the band there.
        if (walked < maxM && out.size < MAX_POINTS && out.size >= 1) {
            val last = out.last()
            if (kotlin.math.hypot(prev.first - last.first, prev.second - last.second) > 0.05) out += prev
        }
        if (out.size < 2) return FloatArray(0)
        // Slide the start onto the car, letting go over JOIN_M (no sideways jump when the GPS is a few metres off).
        val off = out[0]
        val res = FloatArray(out.size * 2)
        var along = 0.0
        for (k in out.indices) {
            if (k > 0) along += kotlin.math.hypot(out[k].first - out[k - 1].first, out[k].second - out[k - 1].second)
            val w = (1 - along / JOIN_M).coerceIn(0.0, 1.0)
            res[2 * k] = (out[k].first - off.first * w).toFloat()
            res[2 * k + 1] = (out[k].second - off.second * w).toFloat()
        }
        return smooth(res)
    }

    /**
     * The path ends once it has turned this far from straight ahead: a roundabout's loop (or a U-turn) would otherwise
     * show as a hook or an S that changes shape with every GPS fix. A junction's 90° turn stays whole.
     */
    const val MAX_TURN_DEG = 110.0

    /** [xz] up to where its direction has turned more than [maxDeg] from straight ahead (+z), either way. */
    fun cutAtTurn(xz: FloatArray, maxDeg: Double = MAX_TURN_DEG): FloatArray {
        val n = xz.size / 2
        if (n < 3) return xz
        var turned = 0.0
        var prevDeg = 0.0
        for (k in 1 until n) {
            val dx = (xz[2 * k] - xz[2 * k - 2]).toDouble(); val dz = (xz[2 * k + 1] - xz[2 * k - 1]).toDouble()
            if (dx * dx + dz * dz < 1e-6) continue
            val deg = Math.toDegrees(kotlin.math.atan2(dx, dz))
            var step = deg - prevDeg
            while (step > 180) step -= 360
            while (step < -180) step += 360
            turned += step; prevDeg = deg
            if (kotlin.math.abs(turned) > maxDeg) return if (k >= 2) xz.copyOf(2 * k) else xz.copyOf(4)
        }
        return xz
    }

    /** Further than this from the route, the car isn't on it (the path hides even before the route counts as left). */
    const val AWAY_M = 20.0
    /** The car heading more than this off the route's direction: it has turned off it. */
    const val AWAY_DEG = 60.0

    /**
     * Whether the car at [car], heading [headingDeg], has left the route near segment [seg]: too far from it, or
     * pointing off it (compared with the nearest segment and the one after, so a car part-way round a corner of the
     * route still counts as on it). Then the path fades out instead of reaching sideways across to the route.
     */
    fun away(points: List<LatLon>, seg: Int, car: LatLon, headingDeg: Double): Boolean {
        if (points.size < 2) return false
        val (i, off) = RouteMath.progress(points, car, (seg - 1).coerceAtLeast(0))
        if (off > AWAY_M) return true
        fun bearing(j: Int): Double? = if (j + 1 < points.size && RouteMath.distanceM(points[j], points[j + 1]) >= 0.5) RouteMath.bearingDeg(points[j], points[j + 1]) else null
        val angles = listOfNotNull(bearing(i), bearing(i + 1)).map { RouteMath.angleDiff(headingDeg, it) }
        return angles.isNotEmpty() && angles.min() > AWAY_DEG
    }

    /** The far end of the path fades over this, or over [END_FADE_SHARE] of a shorter path. */
    const val END_FADE_M = 20.0
    const val END_FADE_SHARE = 0.6

    /** Length of [path] in metres. */
    fun lengthM(path: FloatArray): Double {
        var d = 0.0
        for (k in 1 until path.size / 2) d += kotlin.math.hypot((path[2 * k] - path[2 * k - 2]).toDouble(), (path[2 * k + 1] - path[2 * k - 1]).toDouble())
        return d
    }

    private fun endFade(alongM: Double, lengthM: Double): Double {
        val span = minOf(END_FADE_M, lengthM * END_FADE_SHARE).coerceAtLeast(1.0)
        val t = ((alongM - (lengthM - span)) / span).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }

    /** Points either side averaged over (2 × this + 1) metres when rounding corners. */
    const val SMOOTH_PTS = 4
    const val SMOOTH_PASSES = 3

    /**
     * Rounds the route's corners (a turn at a junction is a sharp angle in the route): each point moves to the average
     * of its neighbours within [w] points, fewer near the ends so the first and last stay put, [passes] times. A 90°
     * corner becomes a curve of a few metres' radius, so the band and the lane lines beside it never fold over.
     */
    fun smooth(xz: FloatArray, w: Int = SMOOTH_PTS, passes: Int = SMOOTH_PASSES): FloatArray {
        val n = xz.size / 2
        if (n < 3) return xz
        var cur = xz
        repeat(passes) {
            val next = FloatArray(cur.size)
            for (k in 0 until n) {
                val r = minOf(w, k, n - 1 - k)
                var sx = 0f; var sz = 0f
                for (j in k - r..k + r) { sx += cur[2 * j]; sz += cur[2 * j + 1] }
                next[2 * k] = sx / (2 * r + 1); next[2 * k + 1] = sz / (2 * r + 1)
            }
            cur = next
        }
        return cur
    }

    /**
     * Where the route is [atM] metres along it, as an angle from straight ahead (degrees, + to the left; 0 when the
     * path is shorter). The car steers and turns toward it.
     */
    fun aimDeg(path: FloatArray, atM: Double): Double {
        val n = path.size / 2
        if (n < 2) return 0.0
        var walked = 0.0
        for (k in 1 until n) {
            val dx = (path[2 * k] - path[2 * k - 2]).toDouble(); val dz = (path[2 * k + 1] - path[2 * k - 1]).toDouble()
            val len = kotlin.math.hypot(dx, dz)
            if (walked + len >= atM && len > 0) {
                val f = (atM - walked) / len
                val x = path[2 * k - 2] + dx * f; val z = path[2 * k - 1] + dz * f
                return Math.toDegrees(kotlin.math.atan2(x, z))
            }
            walked += len
        }
        return 0.0
    }

    /** The lane lines start this far behind the car (as the model's straight ones: tools/car-model/floor.mjs LANE_NEAR). */
    const val LANE_BEHIND_M = 5

    /**
     * The middle of the lane the bent lane lines run along: straight from [LANE_BEHIND_M] behind the car to where
     * [path] starts, then the path. x, z pairs.
     */
    fun laneLine(path: FloatArray): FloatArray {
        val n = path.size / 2
        if (n < 2) return FloatArray(0)
        var dx = path[2] - path[0]; var dz = path[3] - path[1]
        val len = sqrt((dx * dx + dz * dz).toDouble()).toFloat().takeIf { it > 1e-4f } ?: return FloatArray(0)
        dx /= len; dz /= len
        val out = FloatArray((n + LANE_BEHIND_M) * 2)
        for (m in LANE_BEHIND_M downTo 1) {
            val i = LANE_BEHIND_M - m
            out[2 * i] = path[0] - dx * m; out[2 * i + 1] = path[1] - dz * m
        }
        path.copyInto(out, LANE_BEHIND_M * 2)
        return out
    }

    /**
     * Lane lines' opacity [alongM] metres from the car (− behind it), as the model's straight ones fade; on a path
     * [lengthM] long (cut short at a roundabout), out towards its end.
     */
    fun laneFade(alongM: Double, lengthM: Double = AHEAD_M): Float {
        fun smooth(a: Double, b: Double, x: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
        return (smooth(-4.5, -1.5, alongM) * (1 - endFade(alongM, lengthM))).toFloat()
    }

    /**
     * The body leans toward the route this far ahead, by [YAW_GAIN] of its angle, at most [MAX_YAW_DEG] (close and
     * small, so on a tight roundabout it leans into the curve rather than pointing across it).
     */
    const val YAW_AT_M = 6.0
    const val YAW_GAIN = 0.4
    const val MAX_YAW_DEG = 8.0
    /** The front wheels point at the route this far ahead, by [STEER_GAIN] of its angle, at most [MAX_STEER_DEG]. */
    const val STEER_AT_M = 5.0
    const val STEER_GAIN = 1.0
    const val MAX_STEER_DEG = 25.0
    /** The route this far ahead more than [BEHIND_DEG] off the car's heading: it's behind the car (a missed turn, a re-route). */
    const val BEHIND_AT_M = 8.0
    const val BEHIND_DEG = 90.0

    /**
     * Whether the route ahead is behind the car (or across it): then the band fades out and the car doesn't turn
     * toward it, until the route is ahead again.
     */
    fun behind(path: FloatArray?): Boolean =
        path != null && path.size >= 4 && kotlin.math.abs(aimDeg(path, BEHIND_AT_M)) > BEHIND_DEG

    /** How far the car's body should turn into the route's curve, and its front wheels steer (degrees, + left). */
    fun turnTargets(path: FloatArray?): Pair<Double, Double> {
        if (path == null || path.size < 4 || behind(path)) return 0.0 to 0.0
        val yaw = (aimDeg(path, YAW_AT_M) * YAW_GAIN).coerceIn(-MAX_YAW_DEG, MAX_YAW_DEG)
        val steer = (aimDeg(path, STEER_AT_M) * STEER_GAIN).coerceIn(-MAX_STEER_DEG, MAX_STEER_DEG)
        return yaw to steer
    }

    /** Opacity along a band [lengthM] long: in over the first metres, out towards the far end (as the lane lines). */
    fun fade(alongM: Double, lengthM: Double = AHEAD_M): Float {
        fun smooth(a: Double, b: Double, x: Double): Double { val t = ((x - a) / (b - a)).coerceIn(0.0, 1.0); return t * t * (3 - 2 * t) }
        return (smooth(0.0, 3.0, alongM) * (1 - endFade(alongM, lengthM))).toFloat()
    }
}

/**
 * The path eased from frame to frame (each metre's point about two-thirds of the way to its new place in [TAU_MS]),
 * so the shape doesn't jump when a new GPS fix moves the route a little. A new route starts afresh. Pure, unit tested.
 */
class PathEase {
    private var shown: FloatArray? = null
    private var key: Any? = null
    private var lastMs = -1L

    fun step(path: FloatArray, routeKey: Any?, nowMs: Long): FloatArray {
        val prev = shown
        val dt = if (lastMs < 0) 0L else (nowMs - lastMs).coerceIn(0L, 500L)
        lastMs = nowMs
        if (prev == null || routeKey !== key || dt == 0L) { key = routeKey; shown = path; return path }
        val k = (1 - kotlin.math.exp(-dt.toDouble() / TAU_MS)).toFloat()
        val out = path.copyOf()
        // Point by point (both are a point a metre): the length follows the new path at once.
        for (i in 0 until minOf(prev.size, path.size)) out[i] = prev[i] + (path[i] - prev[i]) * k
        shown = out
        return out
    }

    fun reset() { shown = null; key = null; lastMs = -1L }

    companion object { const val TAU_MS = 180.0 }
}
