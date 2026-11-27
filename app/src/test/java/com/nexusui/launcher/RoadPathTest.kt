package com.nexusui.launcher

import com.nexusui.launcher.route.LatLon
import com.nexusui.launcher.ui.home.RoadPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadPathTest {
    // About 1.1 km of road due north, then due east.
    private val north = listOf(LatLon(14.0, 121.0), LatLon(14.01, 121.0))
    private val northThenEast = listOf(LatLon(14.0, 121.0), LatLon(14.0002, 121.0), LatLon(14.0002, 121.001))

    @Test fun straightAheadWhenHeadingAlongTheRoute() {
        val p = RoadPath.ahead(north, 0, LatLon(14.001, 121.0), headingDeg = 0.0)
        assertEquals(46, p.size / 2) // the start and every metre to 45 m
        for (k in 0 until p.size / 2) assertEquals(0f, p[2 * k], 0.01f)
        assertEquals(0f, p[1], 0.01f)
        assertEquals(45f, p[p.size - 1], 0.05f)
    }

    @Test fun roadToTheLeftIsPositiveX() {
        // Facing east with the road going north: the road runs off to the car's left.
        val p = RoadPath.ahead(north, 0, LatLon(14.001, 121.0), headingDeg = 90.0)
        assertTrue(p[p.size - 2] > 40f)
        assertEquals(0f, p[p.size - 1], 0.1f)
    }

    @Test fun bendsRightAtATurn() {
        // 22 m north, then a right turn: the far end swings to the car's right (negative x).
        val p = RoadPath.ahead(northThenEast, 0, LatLon(14.0, 121.0), headingDeg = 0.0)
        // The corner is rounded: cut short of 22.1 m and already a little to the right.
        assertTrue(p[2 * 22 + 1] in 19f..22f)
        assertTrue(p[2 * 22] < 0f)
        // Well before and after the corner the path is where the route is.
        assertEquals(10f, p[2 * 10 + 1], 0.1f)
        assertEquals(0f, p[2 * 10], 0.05f)
        assertTrue(p[p.size - 2] < -15f)
        assertEquals(22.1f, p[p.size - 1], 0.3f)
    }

    @Test fun smoothingKeepsTheEndsAndStraightLines() {
        val straight = FloatArray(20) { i -> if (i % 2 == 0) 0f else (i / 2).toFloat() }
        val s = RoadPath.smooth(straight)
        for (i in straight.indices) assertEquals(straight[i], s[i], 1e-4f)
        // A right angle: the ends stay, the corner is pulled inside.
        val corner = floatArrayOf(0f, 0f, 0f, 1f, 0f, 2f, 0f, 3f, 0f, 4f, -1f, 4f, -2f, 4f, -3f, 4f, -4f, 4f)
        val c = RoadPath.smooth(corner)
        assertEquals(0f, c[0], 1e-4f); assertEquals(0f, c[1], 1e-4f)
        assertEquals(-4f, c[16], 1e-4f); assertEquals(4f, c[17], 1e-4f)
        assertTrue(c[8] < 0f && c[9] < 4f)
    }

    @Test fun aimsAtTheRouteAhead() {
        val straight = FloatArray(40) { i -> if (i % 2 == 0) 0f else (i / 2).toFloat() }
        assertEquals(0.0, RoadPath.aimDeg(straight, 8.0), 1e-6)
        // A path drifting left (positive x): aim to the left, positive degrees.
        val left = FloatArray(40) { i -> if (i % 2 == 0) (i / 2) * 0.5f else (i / 2).toFloat() }
        assertTrue(RoadPath.aimDeg(left, 8.0) > 20.0)
        assertEquals(0.0, RoadPath.aimDeg(straight, 100.0), 1e-6) // beyond the path
    }

    @Test fun carTurnsIntoCurvesAndEases() {
        val straight = FloatArray(40) { i -> if (i % 2 == 0) 0f else (i / 2).toFloat() }
        assertEquals(0.0 to 0.0, RoadPath.turnTargets(straight))
        assertEquals(0.0 to 0.0, RoadPath.turnTargets(null))
        // A sharp left: both turn left, within their limits.
        val left = FloatArray(40) { i -> if (i % 2 == 0) (i / 2).toFloat() else (i / 2) * 0.3f }
        val (yaw, steer) = RoadPath.turnTargets(left)
        assertEquals(RoadPath.MAX_YAW_DEG, yaw, 1e-6)
        assertEquals(RoadPath.MAX_STEER_DEG, steer, 1e-6)
        val t = com.nexusui.launcher.ui.home.CarTurn()
        t.step(10.0, 20.0, 1_000)
        assertEquals(0f, t.yawDeg, 1e-6f) // the first step only starts the clock
        t.step(10.0, 20.0, 1_350)
        assertEquals(6.32f, t.yawDeg, 0.05f) // two-thirds of the way after TAU_MS
        repeat(40) { t.step(10.0, 20.0, 1_350L + (it + 1) * 100L) }
        assertEquals(10f, t.yawDeg, 1e-6f)
        assertEquals(20f, t.steerDeg, 1e-6f)
    }

    @Test fun routeBehindTheCarIsNotFollowed() {
        // The route runs back past the car (after a missed turn): it's behind, and the car doesn't turn toward it.
        val back = FloatArray(40) { i -> if (i % 2 == 0) 0.3f * (i / 2) else -(i / 2).toFloat() }
        assertTrue(RoadPath.behind(back))
        assertEquals(0.0 to 0.0, RoadPath.turnTargets(back))
        val straight = FloatArray(40) { i -> if (i % 2 == 0) 0f else (i / 2).toFloat() }
        assertTrue(!RoadPath.behind(straight))
        assertTrue(!RoadPath.behind(null))
    }

    @Test fun laneLineStartsBehindTheCar() {
        val path = floatArrayOf(0f, 0f, 0f, 1f, 0f, 2f)
        val l = RoadPath.laneLine(path)
        assertEquals((3 + RoadPath.LANE_BEHIND_M) * 2, l.size)
        assertEquals(-RoadPath.LANE_BEHIND_M.toFloat(), l[1], 1e-4f)
        assertEquals(0f, l[2 * RoadPath.LANE_BEHIND_M + 1], 1e-4f)
        assertEquals(2f, l[l.size - 1], 1e-4f)
        assertEquals(0f, RoadPath.laneFade(-5.0), 1e-6f)
        assertEquals(1f, RoadPath.laneFade(10.0), 1e-6f)
    }

    @Test fun startsAtTheCarWhenTheGpsIsOff() {
        // Car 5 m east of the line: the band starts under the car and reaches the route after the join.
        val car = LatLon(14.001, 121.0 + 5 / (111_320.0 * Math.cos(Math.toRadians(14.001))))
        val p = RoadPath.ahead(north, 0, car, headingDeg = 0.0)
        assertEquals(0f, p[0], 0.01f)
        assertEquals(5f, p[2 * 30], 0.05f) // the road is 5 m to the left
    }

    @Test fun endsAtTheDestination() {
        val shortRoute = listOf(LatLon(14.0, 121.0), LatLon(14.0001, 121.0)) // ~11 m
        val p = RoadPath.ahead(shortRoute, 0, LatLon(14.0, 121.0), headingDeg = 0.0)
        assertEquals(11.05f, p[p.size - 1], 0.1f)
        assertEquals(0, RoadPath.ahead(listOf(LatLon(14.0, 121.0)), 0, LatLon(14.0, 121.0), 0.0).size)
    }

    @Test fun fadesInAndOut() {
        assertEquals(0f, RoadPath.fade(0.0), 1e-6f)
        assertEquals(1f, RoadPath.fade(10.0), 1e-6f)
        assertEquals(0f, RoadPath.fade(45.0), 1e-6f)
        // A path cut short fades out towards its own end.
        assertEquals(1f, RoadPath.fade(4.0, lengthM = 15.0), 1e-6f)
        assertEquals(0f, RoadPath.fade(15.0, lengthM = 15.0), 1e-6f)
        assertTrue(RoadPath.laneFade(12.0, lengthM = 15.0) < 0.5f)
    }

    /** A path in the car's frame: [straight] metres ahead, then a circle of [radius] m turning left for [deg]°. */
    private fun bendLeft(straight: Int, radius: Double, deg: Int): FloatArray {
        val out = ArrayList<Float>()
        for (z in 0..straight) { out += 0f; out += z.toFloat() }
        val steps = (Math.toRadians(deg.toDouble()) * radius).toInt()
        for (s in 1..steps) {
            val a = s / radius
            out += (radius * (1 - Math.cos(a))).toFloat(); out += (straight + radius * Math.sin(a)).toFloat()
        }
        return out.toFloatArray()
    }

    @Test fun cutsARoundaboutLoopShort() {
        // Round most of a 12 m roundabout: cut once it has turned 110°.
        val loop = bendLeft(5, 12.0, 270)
        val cut = RoadPath.cutAtTurn(loop)
        assertTrue(cut.size < loop.size)
        val n = cut.size / 2
        val dir = Math.toDegrees(Math.atan2((cut[2 * n - 2] - cut[2 * n - 4]).toDouble(), (cut[2 * n - 1] - cut[2 * n - 3]).toDouble()))
        assertEquals(RoadPath.MAX_TURN_DEG, dir, 6.0)
        // A junction's 90° turn stays whole.
        val turn = bendLeft(10, 6.0, 90)
        assertEquals(turn.size, RoadPath.cutAtTurn(turn).size)
    }

    @Test fun tellsWhenTheCarHasLeftTheRoute() {
        val metre = 1 / (111_320.0 * Math.cos(Math.toRadians(14.001)))
        // On the road and along it.
        assertTrue(!RoadPath.away(north, 0, LatLon(14.001, 121.0 + 3 * metre), 5.0))
        // 30 m off to the side.
        assertTrue(RoadPath.away(north, 0, LatLon(14.001, 121.0 + 30 * metre), 0.0))
        // On it but turned off it (a left turn the route doesn't take).
        assertTrue(RoadPath.away(north, 0, LatLon(14.001, 121.0), 270.0))
        // Part-way round a corner of the route: still on it (the next segment goes east).
        assertTrue(!RoadPath.away(northThenEast, 0, LatLon(14.0002, 121.0), 70.0))
    }

    @Test fun easesThePathBetweenFixes() {
        val ease = com.nexusui.launcher.ui.home.PathEase()
        val key = Any()
        val a = floatArrayOf(0f, 0f, 0f, 10f)
        val b = floatArrayOf(0f, 0f, 4f, 10f)
        assertEquals(0f, ease.step(a, key, 1_000)[2], 1e-6f)
        val mid = ease.step(b, key, 1_000 + com.nexusui.launcher.ui.home.PathEase.TAU_MS.toLong())[2]
        assertEquals(4f * (1 - Math.exp(-1.0)).toFloat(), mid, 0.01f)
        // A new route: at once.
        assertEquals(4f, ease.step(b, Any(), 1_400)[2], 1e-6f)
    }
}
