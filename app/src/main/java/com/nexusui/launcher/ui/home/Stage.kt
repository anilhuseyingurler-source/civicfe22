package com.nexusui.launcher.ui.home

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.min
import com.nexusui.launcher.data.SpeedUnit
import com.nexusui.launcher.data.TempUnit
import com.nexusui.launcher.notify.MediaInfo
import com.nexusui.launcher.obd.ObdDisplay
import com.nexusui.launcher.obd.ObdStatus
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.scale
import com.nexusui.launcher.ui.components.IconButtonT
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.LocalLowPerf
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TMotion
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import androidx.compose.foundation.clickable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The day panel's plain colour behind the chase view (the middle of [stageBrush]'s gradient). */
private val CHASE_DAY_BG = Color(0xFFEDEDED)

/** Studio backdrop behind the car: soft vertical fade towards a "floor". */
@Composable
internal fun stageBrush(): Brush {
    // Night: the prototype's near-black side panel. Day: a light studio with a "floor". Blended while the theme changes.
    val t = com.nexusui.launcher.ui.theme.LocalDarkness.current
    val night = Color(0xFF0E0E0E)
    fun mix(day: Long) = androidx.compose.ui.graphics.lerp(Color(day), night, t)
    return Brush.verticalGradient(0f to mix(0xFFFFFFFF), 0.6f to mix(0xFFF1F1F1), 0.75f to mix(0xFFE6E6E6), 1f to mix(0xFFF7F7F7))
}

/**
 * The car "stage": speed, warning lights, the car with its reflection,
 * and the music / navigate cards. Works full-width or as the left third next to the map.
 */
@Composable
fun CarStage(
    state: HomeUiState,
    actions: HomeActions,
    expanded: Boolean,
    onToggleMap: () -> Unit,
    modifier: Modifier = Modifier,
    /** False when the caller paints [stageBrush] itself (the home screen sweeps it with the panel edge). */
    drawBackground: Boolean = true,
    /** Swiping the panel between split and full screen (the home screen's gesture); not on the cards. */
    panelSwipe: Modifier = Modifier,
    /** 0 = split view, 1 = full screen, in between while swiping or sweeping. Read at draw/layout time. */
    progress: () -> Float = { if (expanded) 1f else 0f },
    /**
     * How much smaller each part is drawn (read at draw time). The caller lays this panel out 1 / scale
     * times wider than it shows; every part shrinks toward the panel's left edge and its own anchor height.
     */
    contentScale: () -> Float = { 1f },
) {
    val darkness = com.nexusui.launcher.ui.theme.LocalDarkness.current
    val prog = androidx.compose.runtime.rememberUpdatedState(progress)
    // Discrete choices flip half-way; the continuous ones read the progress directly.
    val wide by remember { derivedStateOf { prog.value() >= 0.5f } }
    val showPager by remember { derivedStateOf { prog.value() < 1f } }
    val showRow by remember { derivedStateOf { prog.value() > 0f } }
    // 3D car when chosen and the head unit can draw it, behind the whole panel like the prototype's canvas.
    // It starts a moment after the dashboard so start-up isn't slower (its file is read meanwhile), and fades in once
    // its first frames are on screen; until then the stage stays empty. The pictures are the fallback: shown if it
    // can't start, or hasn't come after PHOTO_FALLBACK_MS (a slow head unit).
    val ctx = LocalContext.current
    val preview = LocalInspectionMode.current
    val car3d = remember { Car3dState() }
    // Low-performance mode never starts the 3D car: like head units without OpenGL ES 3 (or with 3D turned off), it
    // shows pictures rendered ahead of time ([CarPictureLayer]).
    val lowPerfStage = LocalLowPerf.current
    val use3d = !preview && !lowPerfStage && state.settings.car3d && !car3d.failed && remember(state.settings.car3d) { Car3d.available(ctx) }
    // (Previews, the screenshots, show the bundled pictures: they can't run the 3D car.)
    val pictureMode = preview || !use3d
    var start3d by remember { mutableStateOf(false) }
    val modelId = com.nexusui.launcher.car.CarCatalog.shown(state.settings.carModel, state.carModels.installed).id
    LaunchedEffect(use3d) {
        if (use3d) { launch { Car3d.model(ctx, modelId) }; delay(700); start3d = true } else { start3d = false; car3d.ready = false }
    }
    val shown3d = animateFloatAsState(if (use3d && car3d.ready) 1f else 0f, tween(450), label = "car3d")
    var photoFallback by remember { mutableStateOf(false) }
    LaunchedEffect(use3d, car3d.ready) { photoFallback = false; if (use3d && !car3d.ready) { delay(PHOTO_FALLBACK_MS); photoFallback = true } }
    // The pictures also stand in for a 3D car that hasn't come after PHOTO_FALLBACK_MS (a slow head unit).
    val showPictures = pictureMode || use3d && photoFallback && !car3d.ready
    // Driving: the 3D car glides to Tesla's chase view (not with the photos, nor in low-performance mode, nor with
    // Settings → Navigation → Chase view off).
    val drive = rememberDriveBlend(state, enabled = use3d && !LocalLowPerf.current && state.settings.driveChase)
    var stageW by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    Box(
        modifier.then(panelSwipe).onSizeChanged { stageW = it.width }.then(if (drawBackground) Modifier.background(stageBrush()) else Modifier).clipToBounds().drawBehind {
            // Night: a soft pool of light behind the car, like the prototype's lit stage (centred on the visible width).
            // The chase view has a plain background: the pool fades out, and by day the panel's gradient turns flat.
            val vw = size.width * contentScale()
            val r = kotlin.math.min(vw, size.height) * 0.55f
            val parked = 1f - drive.coerceIn(0f, 1f)
            if (darkness > 0f && parked > 0f) drawCircle(
                Brush.radialGradient(listOf(Color.White.copy(alpha = 0.09f * parked * darkness), Color.Transparent), center = Offset(vw / 2, size.height * 0.5f), radius = r),
                radius = r, center = Offset(vw / 2, size.height * 0.5f),
            )
            if (darkness < 1f && drive > 0f) drawRect(CHASE_DAY_BG.copy(alpha = drive.coerceIn(0f, 1f) * (1f - darkness)))
        },
    ) {
        if (use3d && start3d) Car3dSlot(car3d, state, actions, progress, contentScale, { stageW }, drive, Modifier.matchParentSize().graphicsLayer {
            // Never fully transparent: a view that isn't drawn never takes the renderer's frames, which stalls it.
            alpha = shown3d.value.coerceAtLeast(0.004f)
        })
        if (showPictures) CarPictureLayer(state, actions, progress, contentScale, { stageW }, {}, Modifier.matchParentSize())
        val parked = rememberParked(state)
        Column(Modifier.fillMaxSize().padding(top = STATUS_H)) {
            // Each part shrinks around its own anchor, so it stays at its full-screen height while the panel glides.
            // Full size in both views (no shrinking with the panel), so it doesn't change size while switching.
            SpeedBlock(state, parked, Modifier.fillMaxWidth())
        }
        // Tell-tales in a row under the speed's "km/h", from its left edge. Drawn over the panel (not in the column
        // above), so the car doesn't move when one comes on. Full size in both views, like the speed.
        // Parked: the speed fades out and the tell-tales move up into its place.
        val telltalesY by androidx.compose.animation.core.animateDpAsState(if (parked) PARKED_TELLTALES_Y else TELLTALES_Y, tween(400), label = "telltalesY")
        Telltales(state, Modifier.align(Alignment.TopStart).padding(start = SPEED_X, top = STATUS_H + telltalesY))

        // bottom cards overlap the reflection, as in the reference layout; they shrink toward the bottom edge
        // The cards keep their full size in both views: laid out at the visible width instead of shrinking.
        Box(Modifier.align(Alignment.BottomStart).visibleWidth(contentScale), contentAlignment = Alignment.BottomCenter) { Box(
            Modifier
                // Sideways swipes on the cards stay with the cards (the pager, or nothing) instead of moving the panel.
                .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume() } }
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Split view's pager (one card a page) fades out as full screen's pager (music and Navigate side by side
            // on the first page) fades in, with the panel's progress.
            if (showPager) Box(Modifier.graphicsLayer { alpha = 1f - prog.value() }) { CardPager(state, actions, wide = false) }
            if (showRow) Box(Modifier.widthIn(max = 660.dp).graphicsLayer { alpha = prog.value() }) { CardPager(state, actions, wide = true, onOpenMap = onToggleMap) }
        } }

        // Handle on the panel edge: tap to toggle the map (dragging it, like anywhere on the panel, swipes the panel).
        Box(Modifier.matchParentSize().shrinkInPanel(contentScale, pivotY = 0.5f)) {
            Box(
                Modifier.align(Alignment.CenterEnd).width(28.dp).height(120.dp)
                    .pressable(onClick = onToggleMap),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(4.dp).height(56.dp).clip(CircleShape).background(T.colors.secondary.copy(alpha = 0.5f)))
            }
        }
    }
}

/** Reads the panel's progress and visible width itself, so only the 3D layer recomposes while it glides. */
@Composable
private fun Car3dSlot(car: Car3dState, state: HomeUiState, actions: HomeActions, progress: () -> Float, contentScale: () -> Float, stageW: () -> Int, drive: Float, modifier: Modifier) {
    val p = progress()
    // In low-performance mode the camera jumps half-way instead of following the swipe.
    val low = LocalLowPerf.current
    val p3d = if (low) (if (p >= 0.5f) 1f else 0f) else p
    // Driving ([drive] > 0): Tesla's chase view, wheels turning, and the lane lines flowing past (navigating or not).
    // The wheels turn as soon as the speed gauge shows the car moving, in every view (before the chase view starts).
    val rolling = rememberRolling(state, spinning = (state.displaySpeedKmh ?: 0) > 0)
    val wheelTurn = rolling.wheel
    // Settings → Navigation → Car view while driving: the lane lines and the route path.
    val lanes = state.settings.driveLanes
    // Navigating: the route ahead on the road (Tesla's blue path, the lane lines bending with it, the car turning
    // into its curves). It fades out off the route (until the new one comes) and after arriving.
    val r = state.route?.takeIf { it.phase == com.nexusui.launcher.route.RoutePhase.ACTIVE && it.route != null }
    val onRoute = r != null && !r.offRoute && drive > 0f
    val lastRoute = remember { arrayOfNulls<com.nexusui.launcher.route.RouteState>(1) }
    if (r != null) lastRoute[0] = r
    val pose = rememberCarGlide(state)
    // Rebuilt with each frame of the wheels (the car glides between GPS fixes); a still car keeps the last one.
    // Worked out whenever it's on a route (also while hidden), so it can tell when the route is ahead again.
    val fading = remember { BooleanArray(1) } // still fading out: keep building the path for it
    val ease = remember { PathEase() }
    // The last path drawn while on the route: held as it fades out once the car leaves it (instead of the path
    // swinging sideways across to the route).
    val held = remember { arrayOfNulls<FloatArray>(1) }
    var leftRoute = false
    val path = lastRoute[0]?.takeIf { (onRoute || fading[0]) && pose.hasFix }?.let { rs ->
        val now = android.os.SystemClock.elapsedRealtime()
        val pts = rs.route!!.points
        val car = com.nexusui.launcher.route.LatLon(pose.lat(now), pose.lon(now))
        val heading = pose.bearing(now).toDouble()
        val full = RoadPath.ahead(pts, rs.progressSeg, car, heading)
        // Off to the side of the route, pointing off it, or the route behind (a missed turn, a re-route).
        leftRoute = RoadPath.away(pts, rs.progressSeg, car, heading) || RoadPath.behind(full)
        if (leftRoute) held[0] ?: full
        // Cut at a roundabout's loop, and eased so a new fix doesn't make it jump.
        else ease.step(RoadPath.cutAtTurn(full), rs.route, now).also { held[0] = it }
    }
    if (path == null) { ease.reset(); held[0] = null }
    // Off the route: the band fades out until the route is ahead again.
    val ahead = onRoute && !leftRoute
    val pathAlpha by animateFloatAsState(if (ahead) 1f else 0f, tween(if (low) 0 else 600), label = "routePath")
    fading[0] = pathAlpha > 0.01f
    // The car turns into the route's curves (body yaw, front wheels steering), easing in and out; straight again
    // when not navigating.
    val turn = remember { CarTurn() }
    // (Settings → Navigation → Car steering off: the car stays straight; the path still curves.)
    val (yawT, steerT) = RoadPath.turnTargets(path.takeIf { !leftRoute })
    if (state.settings.driveSteer) turn.step(yawT * pathAlpha, steerT * pathAlpha, android.os.SystemClock.elapsedRealtime()) else turn.reset()
    val shownCar = com.nexusui.launcher.car.CarCatalog.shown(state.settings.carModel, state.carModels.installed)
    Car3dLayer(
        car, state.settings.carPaint, state.settings.carPaintCustom, com.nexusui.launcher.ui.theme.LocalDarkness.current, low, state.lights.on, p3d, stageW() * contentScale(), modifier,
        drive = drive, wheelTurn = wheelTurn, roadM = rolling.roadM, lanes = lanes, path = path, pathAlpha = pathAlpha,
        showPath = state.settings.drivePath, bodyYawDeg = turn.yawDeg * drive, steerDeg = turn.steerDeg * drive,
        angles = state.settings.carAngles, onSaveAngles = actions::setCarAngles, floorColor = state.settings.floorColor,
        modelId = shownCar.id, modelVersion = shownCar.sha256,
    )
}

/** The car's position and heading gliding between GPS fixes (as on the maps), the heading held when crawling. */
@Composable
private fun rememberCarGlide(state: HomeUiState): MapGlide {
    val glide = remember { MapGlide() }
    LaunchedEffect(glide) {
        var held: Float? = null
        snapshotFlow { Triple(state.locationLat, state.locationLon, state.locationBearing) }.collect { (lat, lon, b) ->
            if (lat == null || lon == null) return@collect
            if (b != null && (state.gpsSpeedKmh ?: 0) >= 5) held = b
            glide.fix(lat, lon, held, android.os.SystemClock.elapsedRealtime())
        }
    }
    return glide
}

/**
 * The chase view starts at [CHASE_ON_KMH] and ends once the car has been below [CHASE_OFF_KMH] for
 * [PARKED_AFTER_MS] (in between, it stays as it is, so slow traffic doesn't flip it back and forth).
 */
/** The 3D car not on screen this long after it started: the pictures show meanwhile. */
private const val PHOTO_FALLBACK_MS = 8_000L
private const val CHASE_ON_KMH = 8
private const val CHASE_OFF_KMH = 5
private const val PARKED_AFTER_MS = 3_000L
/** The camera's glide between the parked views and the chase view. */
private const val CHASE_GLIDE_MS = 800

/** 0 while parked, 1 while driving, gliding between them (ease-out cubic). */
@Composable
private fun rememberDriveBlend(state: HomeUiState, enabled: Boolean): Float {
    // -1 = nearly stopped, 1 = fast enough to start, 0 = in between.
    val band by remember(state.live) {
        derivedStateOf {
            val v = state.displaySpeedKmh ?: 0
            when { v >= CHASE_ON_KMH -> 1; v < CHASE_OFF_KMH -> -1; else -> 0 }
        }
    }
    var driving by remember { mutableStateOf(false) }
    LaunchedEffect(band) {
        when (band) {
            1 -> driving = true
            -1 -> { delay(PARKED_AFTER_MS); driving = false }
        }
    }
    val d by animateFloatAsState(
        if (driving && enabled) 1f else 0f, tween(CHASE_GLIDE_MS, easing = TMotion.EaseOutCubic), label = "chase",
    )
    return d
}

/**
 * How far the car has rolled, ~30 fps: [wheel] is the wheels' turn (radians, capped so they don't strobe) and
 * [roadM] the distance at the car's real speed (metres, uncapped), which slides the lane dashes past.
 */
private class Rolling {
    var wheel by androidx.compose.runtime.mutableDoubleStateOf(0.0)
    var roadM by androidx.compose.runtime.mutableDoubleStateOf(0.0)
}

@Composable
private fun rememberRolling(state: HomeUiState, spinning: Boolean): Rolling {
    val rolling = remember { Rolling() }
    val speed by androidx.compose.runtime.rememberUpdatedState(state.displaySpeedKmh ?: 0)
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                if (last == 0L) last = t
                val dt = (t - last) / 1e9
                if (dt >= 1.0 / 30) {
                    val mps = speed / 3.6
                    if (mps > 0) {
                        // In step with the speed gauge (scaled so the spokes never strobe); the dashes at the real speed.
                        rolling.wheel = (rolling.wheel + CarFraming.wheelRadPerS(speed.toDouble()) * dt) % (2 * Math.PI)
                        // Wrapped at a whole number of dashes, so the dashes never jump.
                        rolling.roadM = (rolling.roadM + mps * dt) % (LANE_DASH_M * 1000)
                    }
                    last = t
                }
            }
        }
    }
    return rolling
}

/**
 * Draws a part of the car panel [scale] times smaller, toward the panel's left edge (x = 0, so the part
 * must start there) and around [pivotY] (a fraction of its own height), which keeps that point at the
 * same height in split view and full screen. Draw phase only: cheap while the panel glides.
 */
/**
 * Lays a part out at the panel's visible width (the panel is laid out 1 / [scale] times wider than it shows),
 * from its left edge, so it keeps its real size instead of shrinking with [shrinkInPanel].
 */
private fun Modifier.visibleWidth(scale: () -> Float): Modifier = layout { m, c ->
    val w = (c.maxWidth * scale()).roundToInt().coerceIn(0, c.maxWidth)
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, p.height) { p.placeRelative(0, 0) }
}

private fun Modifier.shrinkInPanel(scale: () -> Float, pivotY: Float): Modifier = graphicsLayer {
    val k = scale()
    scaleX = k; scaleY = k
    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, pivotY)
}

/** The speed's digits (72 sp, about 30 % bigger than the original 56). */
private const val SPEED_SP = 72f
/** Left margin of the speed; the tell-tales sit in a row under it, [TELLTALES_Y] below the status bar. */
private val SPEED_X = 16.dp
private val TELLTALES_Y = 90.dp
/** Space above the speed's digits that the font leaves, mostly taken away: about 10 dp stays between them and the status bar. */
private val SPEED_TOP_CUT = 21.dp
/** Parked: the tell-tales take the speed's place, just under the status bar. */
private val PARKED_TELLTALES_Y = 6.dp

/** Stopped this long (below [MOVING_KMH]) counts as parked: the speed hides. */
private const val SPEED_HIDE_AFTER_MS = 3 * 60_000L
/** At or above this the car is moving (GPS drift reads 1–2 km/h standing still). */
private const val MOVING_KMH = 3

/** True once the car has stood still for [SPEED_HIDE_AFTER_MS]; false again as soon as it moves. */
@Composable
private fun rememberParked(state: HomeUiState): Boolean {
    val moving by remember(state.live) { derivedStateOf { (state.displaySpeedKmh ?: 0) >= MOVING_KMH } }
    var parked by remember { mutableStateOf(false) }
    LaunchedEffect(moving) {
        if (moving) parked = false
        else { kotlinx.coroutines.delay(SPEED_HIDE_AFTER_MS); parked = true }
    }
    return parked
}

/**
 * Speed and unit at the panel's top-left, in split view and full screen alike (the mini-map has the
 * top-right in full screen). The speed's source (OBD or GPS) is in the status bar.
 */
@Composable
private fun SpeedBlock(state: HomeUiState, parked: Boolean, modifier: Modifier) {
    // No OBD and no GPS fix yet (e.g. parked indoors): show 0 rather than nothing.
    val kmh = state.displaySpeedKmh ?: 0
    val mph = state.settings.speedUnit == SpeedUnit.MPH
    val target = if (mph) (kmh * 0.621371).roundToInt() else kmh
    // Count to the new value instead of jumping (tabular figures keep the width steady).
    val speed by animateIntAsState(target, TMotion.live(), label = "speed")
    val shown by animateFloatAsState(if (parked) 0f else 1f, tween(400), label = "speedShown")
    // Faded rather than removed while parked, so the car below keeps its place.
    Box(modifier.padding(top = 2.dp).graphicsLayer { alpha = shown }) { Column(
        Modifier.padding(start = SPEED_X),
        horizontalAlignment = Alignment.Start,
    ) {
        // The font leaves room above the digits: pulled up so they start just under the status bar.
        Text(
            speed.toString(), style = TType.speed.copy(fontSize = SPEED_SP.sp, lineHeight = (SPEED_SP * 1.08f).sp), color = T.colors.text, textAlign = TextAlign.Start,
            modifier = Modifier.layout { m, c ->
                val p = m.measure(c); val cut = SPEED_TOP_CUT.roundToPx()
                layout(p.width, (p.height - cut).coerceAtLeast(0)) { p.place(0, -cut) }
            },
        )
        Text(if (mph) "mph" else "km/h", style = TType.label.copy(fontSize = 16.sp), color = T.colors.muted, modifier = Modifier.offset(x = 3.dp, y = (-8).dp))
    } }
}

/** Vehicle tell-tales: only shown when active, in conventional indicator colours (headlights first). */
@Composable
private fun Telltales(state: HomeUiState, modifier: Modifier) {
    // Derived, so new engine readings only redraw this when a light comes on or goes off.
    val obd by remember(state.live) { derivedStateOf { telltaleItems(state) } }
    // Headlights: green when on; a grey "lights off" lamp when off, once headlight detection is set up (Settings → Lights).
    val lightsKnown = com.nexusui.launcher.system.LightsSource.decode(state.settings.lightsSource) != com.nexusui.launcher.system.LightsSource.Off
    val lamp = when {
        state.lights.on -> listOf(Triple(com.nexusui.launcher.ui.components.LowBeamIcon, TELL_GREEN, "Headlights on"))
        lightsKnown -> listOf(Triple(com.nexusui.launcher.ui.components.LightsOffIcon, T.colors.muted, "Headlights off"))
        else -> emptyList()
    }
    val items = lamp + obd
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items.forEach { (icon, color, desc) -> Icon(icon, desc, tint = color, modifier = Modifier.size(26.dp)) }
    }
}

private fun telltaleItems(state: HomeUiState) = state.obd.let { o ->
    val d = o.data
    buildList {
        if (!ObdDisplay.show(o.status)) return@buildList
        d.coolantC?.let {
            if (it < 50) add(Triple(Icons.Rounded.Thermostat, TELL_BLUE, "Engine cold"))
            if (it >= 105) add(Triple(Icons.Rounded.Thermostat, TELL_RED, "Engine hot"))
        }
        d.batteryV?.let { if (it < 11.8 || it > 15.2) add(Triple(Icons.Rounded.BatteryAlert, TELL_RED, "Battery voltage")) }
        d.fuelPct?.let { if (it < com.nexusui.launcher.obd.FuelMath.LOW_FUEL_PCT) add(Triple(Icons.Rounded.LocalGasStation, TELL_AMBER, "Low fuel")) }
    }
}

private val TELL_GREEN = com.nexusui.launcher.ui.theme.Tesla.Green // prototype vehicle green
private val TELL_BLUE = com.nexusui.launcher.ui.theme.Tesla.Blue
private val TELL_RED = com.nexusui.launcher.ui.theme.Tesla.Red
private val TELL_AMBER = com.nexusui.launcher.ui.theme.Tesla.Amber


// ---------------------------------------------------------------- cards

@Composable
private fun cardColor() = if (T.colors.isDark) T.colors.card else Color.White.copy(alpha = 0.96f)

/** Pages of the card pager under the car. */
private enum class CardPage { MUSIC, NAVIGATE, TRIP, ENGINE, FUEL }

/**
 * Split view: music, Navigate, trip, then engine and fuel when OBD gives them, one card a page.
 * Full screen: the Navigate card stays put on the right (like Tesla's), and only the left slot swipes
 * through music, trip, engine and fuel.
 */
private fun cardPages(state: HomeUiState, wide: Boolean): List<CardPage> {
    val obd = ObdDisplay.show(state.obd.status)
    return buildList {
        add(CardPage.MUSIC)
        if (!wide) add(CardPage.NAVIGATE)
        add(CardPage.TRIP)
        if (obd) add(CardPage.ENGINE)
        // Without a tank reading the card still comes, to take the fill-up that starts the estimate.
        if (obd && (state.obd.data.fuelPct != null || "2F" in state.obd.data.unsupported)) add(CardPage.FUEL)
    }
}

@Composable
private fun CardPager(state: HomeUiState, actions: HomeActions, wide: Boolean, onOpenMap: () -> Unit = {}) {
    // Engine readings change all the time; the page list only when OBD comes or goes.
    val pages by remember(state.live, wide) { derivedStateOf { cardPages(state, wide) } }
    val pager = rememberPagerState { pages.size }
    // The reminders sign (number coding, maintenance) sits just above the music card's upper-left corner (cards stay
    // bottom-aligned), in the music card's own column so the turn card stacked on the right doesn't lift it.
    if (wide) {
        // The music (and swiped-to) card on the left, Navigate on the right.
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1.6f)) {
                Reminders(state, actions, Modifier.padding(bottom = 8.dp))
                CardPages(state, actions, pages, pager, wide = true)
            }
            // Bottom-aligned (the turn card stacks upward), lifted by the pager dots under the music card so the
            // two rows of cards line up.
            Column(Modifier.weight(1f).padding(bottom = PAGER_DOTS_H), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // While guiding, the next turn sits on top, the same size as the card under it (NexusUI's own
                // guidance, else Google Maps / Waze's from their notification).
                val freeTurn = state.route?.takeIf { it.guided && it.phase == com.nexusui.launcher.route.RoutePhase.ACTIVE && it.turn != null }
                val turnAt = Modifier.fillMaxWidth().height(CARD_H)
                when {
                    freeTurn != null -> FreeTurnCard(state, freeTurn, turnAt, cardBg = cardColor(), cardShape = TShapes.button, onOpen = onOpenMap)
                    state.nav != null -> NavCard(state.nav, onClick = actions::openNavCard, modifier = turnAt, cardBg = cardColor(), cardShape = TShapes.button)
                }
                // While a trip is running, the destination card (arrival, End Trip) takes the Navigate card's place.
                val trip = state.route?.takeIf { it.phase == com.nexusui.launcher.route.RoutePhase.ACTIVE }
                if (trip != null) TripCard(state, trip, actions, Modifier.fillMaxWidth().height(CARD_H), cardBg = cardColor(), cardShape = TShapes.button, onOpen = onOpenMap)
                else NavigateCard(actions, Modifier.fillMaxWidth())
            }
        }
    } else Column {
        Reminders(state, actions, Modifier.padding(bottom = 8.dp))
        CardPages(state, actions, pages, pager, wide = false)
    }
}

@Composable
private fun CardPages(
    state: HomeUiState, actions: HomeActions, pages: List<CardPage>,
    pager: androidx.compose.foundation.pager.PagerState, wide: Boolean,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, pageSpacing = 12.dp) { page ->
            when (pages.getOrNull(page)) {
                CardPage.MUSIC -> MusicCard(state, actions, Modifier.fillMaxWidth(), wide = wide)
                CardPage.NAVIGATE -> NavigateCard(actions, Modifier.fillMaxWidth())
                CardPage.TRIP -> TripCard(state, wide, Modifier.fillMaxWidth())
                CardPage.ENGINE -> EngineCard(state, actions, Modifier.fillMaxWidth())
                CardPage.FUEL -> FuelCard(state, actions, Modifier.fillMaxWidth())
                null -> Box(Modifier.fillMaxWidth().height(CARD_H))
            }
        }
        // Prototype pagination: dots fade between states (300 ms); tapping one slides the cards (600 ms ease-out).
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        Row(Modifier.padding(top = 1.dp)) {
            repeat(pages.size) { i ->
                val dot by androidx.compose.animation.animateColorAsState(
                    if (pager.currentPage == i) T.colors.text else T.colors.secondary.copy(alpha = 0.4f), TMotion.dot(), label = "dot",
                )
                Box(
                    Modifier
                        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
                            scope.launch { pager.animateScrollToPage(i, animationSpec = TMotion.carousel()) }
                        }
                        .padding(start = 2.5.dp, end = 2.5.dp, top = 4.dp),
                ) { Box(Modifier.size(5.dp).clip(CircleShape).background(dot)) }
            }
        }
    }
}

private val CARD_H = 112.dp
/** The pager's dots under the cards: 1 dp gap, 5 dp padding, 5 dp dot. */
private val PAGER_DOTS_H = 11.dp

@Composable
fun MusicCard(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier, wide: Boolean = false) {
    Box(modifier.height(CARD_H).clip(TShapes.button).background(cardColor())) {
        if (!state.notificationAccess) {
            Row(
                Modifier.fillMaxSize().pressable { actions.requestNotificationAccess() }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.NotificationsActive, null, tint = T.colors.text, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Allow notification access", style = TType.button, color = T.colors.text)
                    Text("Shows music and Maps/Waze directions here", style = TType.label, color = T.colors.muted, maxLines = 2)
                }
            }
            return@Box
        }
        // Nothing playing yet (e.g. after the engine was off): show the last song; Play resumes it.
        val live = state.media != null
        val m = state.media ?: state.lastMedia
        val appLabel = m?.let { mi -> state.apps.firstOrNull { it.packageName == mi.packageName }?.label }
        Column(Modifier.fillMaxSize()) {
            // Tap the song to open the player over the car panel (or the music app if nothing was ever played).
            Row(Modifier.fillMaxWidth().height(60.dp).pressable { if (m != null) actions.openCardPlayer() else actions.openMediaApp() }, verticalAlignment = Alignment.CenterVertically) {
                AlbumArt(m, Modifier.size(60.dp).graphicsLayer { alpha = if (live || m == null) 1f else 0.6f })
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(m?.title?.ifBlank { null } ?: "Not playing", style = TType.title, color = T.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.musicSubtitle(appLabel) ?: "Start music in any app", style = TType.label, color = T.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Shuffle and repeat beside the song (as on Tesla's), when the app reports them.
                if (live && m?.title?.isNotBlank() == true) {
                    m?.shuffleOn?.let { on ->
                        IconButtonT(Icons.Rounded.Shuffle, if (on) "Shuffle on" else "Shuffle off", size = 44.dp, iconSize = 24.dp,
                            tint = if (on) T.colors.accent else T.colors.muted, onClick = actions::toggleShuffle)
                    }
                    m?.repeatMode?.let { mode ->
                        IconButtonT(if (mode == 1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            when (mode) { 1 -> "Repeat one"; 2 -> "Repeat all"; else -> "Repeat off" }, size = 44.dp, iconSize = 24.dp,
                            tint = if (mode != 0) T.colors.accent else T.colors.muted, onClick = actions::cycleRepeat)
                    }
                    Spacer(Modifier.width(8.dp))
                }
            }
            TrackProgress(m, Modifier.fillMaxWidth().height(2.dp))
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButtonT(Icons.Rounded.SkipPrevious, "Previous", size = 40.dp, iconSize = 28.dp, enabled = live) { actions.previous() }
                IconButtonT(if (m?.isPlaying == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", size = 40.dp, iconSize = 30.dp, enabled = m != null && !state.resumingMedia) { actions.playPause() }
                IconButtonT(Icons.Rounded.SkipNext, "Next", size = 40.dp, iconSize = 28.dp, enabled = live) { actions.next() }
            }
        }
    }
}

@Composable
private fun NavigateCard(actions: HomeActions, modifier: Modifier = Modifier) {
    Column(modifier.height(CARD_H).clip(TShapes.button).background(cardColor())) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).pressable(onClick = actions::openNavApp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = T.colors.muted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            Text("Navigate", style = TType.title, color = T.colors.muted)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(T.colors.divider))
        Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
            NavShortcut(Icons.Rounded.Home, "Home", actions::navigateHome, Modifier.weight(1f))
            Box(Modifier.width(1.dp).height(28.dp).background(T.colors.divider))
            NavShortcut(Icons.Rounded.Work, "Work", actions::navigateWork, Modifier.weight(1f))
        }
    }
}

@Composable
private fun NavShortcut(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier) {
    Row(modifier.fillMaxHeight().pressable(onClick = onClick), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = T.colors.text, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = TType.button, color = T.colors.text)
    }
}

/**
 * Tesla's trip card ("Current drive / Since charge / Trip A"), from NexusUI's trip log: this drive (or the last
 * one when parked), today and this week. Distance, time and fuel economy (with OBD fuel data).
 */
@Composable
internal fun TripCard(state: HomeUiState, wide: Boolean, modifier: Modifier = Modifier) {
    val mph = state.settings.speedUnit == SpeedUnit.MPH
    val zone = java.time.ZoneId.systemDefault()
    val nowMs = state.now.atZone(zone).toInstant().toEpochMilli()
    val current = state.currentTripKm
    val cols = remember(state.trips, current, state.now.toLocalDate()) {
        val dayStart = state.now.toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
        val weekStart = com.nexusui.launcher.system.TripMath.weekStartMs(nowMs, zone)
        val extra = current ?: 0.0
        val drive = if (current != null) TripColumn("This drive", current, null, state.fuel.tripKmPerL)
        else state.trips.lastOrNull()?.let { TripColumn("Last drive", it.km, it.minutes, it.kmPerL) } ?: TripColumn("Last drive", 0.0, 0, null)
        fun total(label: String, from: Long) = com.nexusui.launcher.system.TripMath.totals(state.trips, from).let { t ->
            TripColumn(label, t.km + extra, t.minutes, t.kmPerL)
        }
        listOf(drive, total("Today", dayStart), total("This week", weekStart))
    }
    Row(modifier.height(CARD_H).clip(TShapes.button).background(cardColor()).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        cols.forEachIndexed { i, c ->
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(T.colors.divider))
            Column(Modifier.weight(1f).padding(horizontal = if (wide) 16.dp else 8.dp)) {
                Text(c.label, style = TType.caption, color = T.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val dist = if (mph) c.km * 0.621371 else c.km
                Text("%.1f %s".format(dist, if (mph) "mi" else "km"), style = if (wide) TType.title else TType.button, color = T.colors.text, maxLines = 1)
                Text(c.minutes?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" } ?: "Driving", style = TType.caption, color = T.colors.muted, maxLines = 1)
                Text(c.kmPerL?.let { "%.1f km/L".format(it) } ?: "– km/L", style = TType.caption, color = T.colors.muted, maxLines = 1)
            }
        }
    }
}

private data class TripColumn(val label: String, val km: Double, val minutes: Int?, val kmPerL: Double?)

/** Engine readings and stored fault codes in one card; tap for Settings → Car (diagnostics). */
@Composable
internal fun EngineCard(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val d = state.obd.data
    val f = state.settings.tempUnit == TempUnit.F
    val codes = state.diag.stored
    val cells = listOf(
        Triple("Coolant", d.coolantC?.let { if (f) "${(it * 9 / 5.0 + 32).roundToInt()}°F" else "$it°C" } ?: "–", (d.coolantC ?: 0) >= 105),
        Triple("Battery", d.batteryV?.let { "%.1f V".format(it) } ?: "–", d.batteryV?.let { it < 11.8 || it > 15.2 } == true),
        Triple("Engine", d.rpm?.let { "%,d rpm".format(it) } ?: "–", false),
        Triple("Fault codes", when { codes == null -> "Not read"; codes.isEmpty() -> "None"; else -> "${codes.size} stored" }, !codes.isNullOrEmpty()),
    )
    Column(modifier.height(CARD_H).clip(TShapes.button).background(cardColor()).pressable(onClick = actions::openCarSettings).padding(horizontal = 16.dp, vertical = 12.dp)) {
        for (row in cells.chunked(2)) {
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                row.forEach { (label, value, alert) ->
                    Column(Modifier.weight(1f)) {
                        Text(label, style = TType.caption, color = T.colors.muted, maxLines = 1)
                        Text(value, style = TType.button, color = if (alert) TELL_RED else T.colors.text, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Fuel left (where Tesla shows charge): level, range, average economy and a button to find fuel nearby. For cars
 * that don't report the tank level, the level is NexusUI's estimate ("~") and a "Filled up" button feeds it.
 */
@Composable
internal fun FuelCard(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val d = state.obd.data
    val estimating = d.fuelEstimated || (d.fuelPct == null && "2F" in d.unsupported)
    val pct = d.fuelPct
    if (pct == null && !estimating) return
    var fillUp by remember { mutableStateOf(false) }
    if (fillUp) FillUpDialog(state, actions) { fillUp = false }
    val mph = state.settings.speedUnit == SpeedUnit.MPH
    val low = pct != null && pct < com.nexusui.launcher.obd.FuelMath.LOW_FUEL_PCT
    val tint = if (low) TELL_AMBER else T.colors.text
    val level by animateFloatAsState((pct ?: 0).coerceIn(0, 100) / 100f, TMotion.live(), label = "fuelCard")
    Row(modifier.height(CARD_H).clip(TShapes.button).background(cardColor()).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (pct == null) {
            // Estimating, but no fill-up entered yet.
            Column(Modifier.weight(1f)) {
                Text("Fuel level", style = TType.title, color = T.colors.text, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Text("Tap Filled up at your next fill-up to estimate it", style = TType.caption, color = T.colors.muted, maxLines = 2)
            }
            Spacer(Modifier.width(12.dp))
            com.nexusui.launcher.ui.components.PillButton("Filled up", icon = Icons.Rounded.LocalGasStation, height = 40.dp, onClick = { fillUp = true })
            return@Row
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (estimating) "~$pct%" else "$pct%", style = TType.display, color = tint)
                Spacer(Modifier.width(8.dp))
                state.fuel.rangeKm?.let { r ->
                    Text(if (mph) "${(r * 0.621371).roundToInt()} mi left" else "$r km left", style = TType.label, color = T.colors.muted, modifier = Modifier.padding(bottom = 4.dp), maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(T.colors.secondary.copy(alpha = 0.3f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(level).clip(CircleShape).background(tint))
            }
            Spacer(Modifier.height(8.dp))
            val avg = state.fuel.avgKmPerL?.let { "Average %.1f km/L".format(it) } ?: "Average –"
            Text(if (estimating) "Estimate · $avg" else avg, style = TType.caption, color = T.colors.muted, maxLines = 1)
        }
        Spacer(Modifier.width(12.dp))
        if (estimating) {
            // Both buttons as wide as the wider one.
            Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.nexusui.launcher.ui.components.PillButton("Find fuel", icon = Icons.Rounded.LocalGasStation, height = 36.dp, modifier = Modifier.fillMaxWidth(), onClick = actions::findFuel)
                com.nexusui.launcher.ui.components.PillButton("Filled up", height = 36.dp, modifier = Modifier.fillMaxWidth(), onClick = { fillUp = true })
            }
        } else {
            com.nexusui.launcher.ui.components.PillButton("Find fuel", icon = Icons.Rounded.LocalGasStation, height = 40.dp, onClick = actions::findFuel)
        }
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
/** The speed's source in the status bar: the OBD adapter's state, or "GPS" ([gps]) when there's no OBD. */
fun ObdBadge(status: ObdStatus, modifier: Modifier = Modifier, gps: Boolean = false) {
    val label = if (gps) "GPS" else when (status) {
        ObdStatus.DEMO -> "OBD demo"
        ObdStatus.CONNECTED -> "OBD connected"
        ObdStatus.CONNECTING -> "OBD connecting"
        ObdStatus.ERROR -> "OBD not responding"
        ObdStatus.DISCONNECTED -> "OBD off"
    }
    Row(modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (status == ObdStatus.CONNECTED) TELL_GREEN else T.colors.secondary))
        Spacer(Modifier.width(8.dp))
        Text(label, style = TType.label, color = T.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun AlbumArt(m: MediaInfo?, modifier: Modifier) {
    Box(modifier.background(T.colors.card), contentAlignment = Alignment.Center) {
        val art = m?.art
        if (art != null) Image(art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Rounded.MusicNote, null, tint = T.colors.muted, modifier = Modifier.size(24.dp))
    }
}

/** Live position = last reported position + elapsed time × speed (while playing). */
@Composable
fun livePosition(m: MediaInfo?): Long {
    val low = LocalLowPerf.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(m?.isPlaying, m?.updateTimeMs) {
        while (m?.isPlaying == true) { now = SystemClock.elapsedRealtime(); delay(if (low) 1_000 else 500) }
    }
    if (m == null) return 0
    if (!m.isPlaying || m.updateTimeMs <= 0) return m.positionMs
    val p = m.positionMs + ((now - m.updateTimeMs) * m.speed).toLong()
    return if (m.durationMs > 0) p.coerceIn(0, m.durationMs) else p
}

@Composable
private fun TrackProgress(m: MediaInfo?, modifier: Modifier) {
    val pos = if (LocalInspectionMode.current) m?.positionMs ?: 0 else livePosition(m)
    val frac = if (m == null || m.durationMs <= 0) 0f else (pos.toFloat() / m.durationMs).coerceIn(0f, 1f)
    BoxWithConstraints(modifier.background(T.colors.divider)) {
        Box(Modifier.width(maxWidth * frac).fillMaxHeight().background(T.colors.text))
    }
}

