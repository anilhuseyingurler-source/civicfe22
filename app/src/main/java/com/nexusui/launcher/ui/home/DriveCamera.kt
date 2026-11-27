package com.nexusui.launcher.ui.home

/** Map camera policy: parked overview vs. driving view. Pure, unit tested. */
object DriveCamera {
    enum class Mode { PARK, DRIVE }

    const val DRIVE_ON_KMH = 8
    /** Flat while driving and navigating, like Google Maps' 2D heading-up view (also light on head units). */
    const val DRIVE_TILT = 0.0
    const val PARK_TILT = 0.0
    const val PARK_ZOOM = 17.0
    const val REFOLLOW_MS = 10_000L
    /** Smooth following: zoom changes ease in over about this long, turns of the map over this long. */
    const val ZOOM_EASE_MS = 1_200L
    const val TURN_EASE_MS = 450L

    /**
     * Zoom levels here are OpenFreeMap's (MapLibre: 512 dp tiles). Google Maps and the osmdroid fallback use
     * 256 dp tiles, so the same view is one level higher there: add this to show the same streets at the same size.
     */
    const val TILE_256_OFFSET = 1.0

    /** Driving tilt: flat (it used to tilt, except in low-performance mode). */
    @Suppress("UNUSED_PARAMETER")
    fun driveTilt(lowPerf: Boolean): Double = DRIVE_TILT

    /** Navigating keeps the drive view even when stopped (lights, traffic), instead of the parked overview. */
    fun driveView(mode: Mode, navigating: Boolean): Boolean = mode == Mode.DRIVE || navigating

    /** Where the car sits on the map while driving, as fractions (x from the left, y from the top): always the middle. */
    @Suppress("UNUSED_PARAMETER")
    fun carAnchor(navigating: Boolean): Pair<Float, Float> = 0.5f to 0.5f

    /** Map padding (left, top, right, bottom, px) that puts the followed car at [anchor] on a [w] × [h] map. */
    fun padding(w: Int, h: Int, anchor: Pair<Float, Float>): IntArray {
        val (ax, ay) = anchor
        val left = ((2 * ax - 1) * w).coerceAtLeast(0f)
        val right = ((1 - 2 * ax) * w).coerceAtLeast(0f)
        val top = ((2 * ay - 1) * h).coerceAtLeast(0f)
        val bottom = ((1 - 2 * ay) * h).coerceAtLeast(0f)
        return intArrayOf(Math.round(left), Math.round(top), Math.round(right), Math.round(bottom))
    }

    /**
     * The parked view (north-up overview) is only for before the car first moves: once driving, the map stays in the
     * driving view when the car stops (heading-up along the last course, same zoom). Unknown speed keeps the mode.
     */
    fun nextMode(current: Mode, speedKmh: Int?): Mode = when {
        speedKmh == null -> current
        current == Mode.PARK && speedKmh >= DRIVE_ON_KMH -> Mode.DRIVE
        else -> current
    }

    /**
     * Close in town, easing out on the highway: ≤40 km/h → 18.25, ≥90 → 17.25 (roughly 130 m of road ahead in town
     * and 260 m on the highway on a 9" head unit; a bit closer than Google Maps' navigation view).
     */
    const val DRIVE_ZOOM_TOWN = 18.25
    const val DRIVE_ZOOM_HIGHWAY = 17.25

    fun zoomFor(speedKmh: Int): Double {
        val s = speedKmh.coerceIn(40, 90)
        return DRIVE_ZOOM_TOWN - (DRIVE_ZOOM_TOWN - DRIVE_ZOOM_HIGHWAY) * (s - 40) / 50.0
    }
}
