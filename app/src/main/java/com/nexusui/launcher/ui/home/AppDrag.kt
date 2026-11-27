package com.nexusui.launcher.ui.home

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import com.nexusui.launcher.launcher.AppEntry

/** Pinning by position (Tesla's "drag icons to My Apps"). Pure, unit tested. */
object DockPins {
    /**
     * [key] put at [index] among [pinned] (moved there if it's already pinned), at most [max] kept: a full dock lets
     * go of its last app.
     */
    fun insert(pinned: List<String>, key: String, index: Int, max: Int): List<String> {
        val rest = pinned - key
        val at = index.coerceIn(0, rest.size)
        return (rest.take(at) + key + rest.drop(at)).take(max)
    }
}

/**
 * An app being dragged from the app window to the dock in Customize mode: where the finger is (in the home screen's
 * own coordinates), and where it can land (the dock, and the middles of its pinned apps).
 */
@Stable
class AppDrag {
    var app by mutableStateOf<AppEntry?>(null)
        private set
    var pos by mutableStateOf(Offset.Zero)
        private set

    /** The home screen's coordinates: everything is measured from there. */
    var origin: LayoutCoordinates? = null
    /** The dock (drop anywhere on it to pin) and the centre x of each pinned app, by key. */
    var dock: Rect? = null
    val pinnedCentres = HashMap<String, Float>()

    fun start(a: AppEntry, from: LayoutCoordinates, local: Offset) {
        val o = origin ?: return
        app = a; pos = o.localPositionOf(from, local)
    }
    fun move(by: Offset) { pos += by }
    fun cancel() { app = null }

    /** Let go: the app and the place it goes in the dock, or null when dropped elsewhere. */
    fun drop(): Pair<AppEntry, Int>? {
        val a = app ?: return null
        app = null
        val d = dock ?: return null
        // A little above the dock still counts: the finger covers what it drops.
        if (pos.y < d.top - DROP_SLACK || pos.x < d.left || pos.x > d.right) return null
        return a to pinnedCentres.filterKeys { it != a.key }.values.count { it < pos.x }
    }

    fun bounds(of: LayoutCoordinates): Rect? = origin?.localBoundingBoxOf(of)

    private companion object { const val DROP_SLACK = 40f }
}
