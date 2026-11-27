package com.nexusui.launcher.ui.home

import kotlinx.coroutines.flow.first

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.T
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

/** Where the car sits in the mini-map (fractions of its size): the middle of the part that isn't faded. */
private const val CAR_X = 0.60f
private const val CAR_Y = 0.58f
private const val ZOOM_PARKED = 16.0
/** The mini-map shows more around the car than the big map: this many zoom levels further out (15–16 by speed). */
private const val MINI_ZOOM_OFFSET = -2.25
/** Course is noise below this (km/h): the heading is held, as on the big map. */
private const val HEADING_KMH = 5f
/** Shown after this long even if the tiles never finish (offline, slow connection). */
private const val READY_FALLBACK_MS = 4_000L

/**
 * Full screen's mini-map in the top-right corner (Tesla's): the free vector map around the car, heading-up while
 * driving, with the route line while NexusUI guides. Its left and bottom edges fade into the car panel.
 * Display only (no gestures): a tap calls [onOpen] (split view with the full map). Not drawn on head units
 * without OpenGL ES 3 (no vector map there).
 */
@Composable
fun MiniMap(state: HomeUiState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val preview = LocalInspectionMode.current
    val ctx = LocalContext.current
    if (!preview && !remember { supportsGles3(ctx) }) return
    // A new map starts blank: keep it hidden until its tiles are drawn, then fade it in (no flash).
    var ready by remember { mutableStateOf(preview) }
    val shown by androidx.compose.animation.core.animateFloatAsState(if (ready) 1f else 0f, androidx.compose.animation.core.tween(300), label = "miniMap")
    Box(
        modifier
            // Never fully transparent: a TextureView that isn't drawn may stop taking the map's frames.
            .graphicsLayer { alpha = shown.coerceAtLeast(0.004f) }
            // Offscreen, so the fade below masks the map's pixels (the map is a TextureView for this).
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                // An oval fade round the car: as wide as before for the left edge, and squashed vertically so the
                // bottom edge fades out just as fully (a round fade left the bottom nearly solid).
                val c = Offset(size.width * CAR_X, size.height * CAR_Y)
                val rx = size.width * 0.62f
                val ry = size.height * (1f - CAR_Y) / 0.98f
                val k = ry / rx
                scale(scaleX = 1f, scaleY = k, pivot = c) {
                    // Covers the whole map once squashed, so every pixel gets the fade.
                    drawRect(
                        Brush.radialGradient(0f to Color.Black, 0.45f to Color.Black, 1f to Color.Transparent, center = c, radius = rx),
                        topLeft = Offset(0f, c.y - c.y / k - 1f), size = androidx.compose.ui.geometry.Size(size.width, size.height / k + 2f),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        if (preview) MapPlaceholder(Modifier.fillMaxSize()) else MiniVectorMap(state, Modifier.fillMaxSize(), onReady = { ready = true })
        // A tap anywhere opens the full map; the map itself takes no gestures.
        Box(Modifier.fillMaxSize().pressable(onClick = onOpen))
    }
}

@Composable
private fun MiniVectorMap(state: HomeUiState, modifier: Modifier, onReady: () -> Unit) {
    val ctx = LocalContext.current
    val dark = T.colors.isDark
    val launcher = ctx.applicationContext as? com.nexusui.launcher.LauncherApp
    val view = remember {
        com.nexusui.launcher.map.OfflineMaps.setUp(ctx)
        val opts = MapLibreMapOptions.createFromAttributes(ctx)
            .textureMode(true).translucentTextureSurface(false)
            .attributionEnabled(false).logoEnabled(false).compassEnabled(false)
            .camera(
                CameraPosition.Builder()
                    .target(LatLng(state.locationLat ?: 14.5995, state.locationLon ?: 120.9842)).zoom(ZOOM_PARKED).build(),
            )
        MapView(ctx, opts).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleTick by remember { mutableIntStateOf(0) }
    LifecycleBinding(view::onStart, view::onResume, view::onPause, view::onStop, view::onDestroy)
    DisposableEffect(view) {
        view.getMapAsync { m ->
            m.uiSettings.setAllGesturesEnabled(false)
            m.uiSettings.isAttributionEnabled = false
            map = m
        }
        // Ready once a frame is fully drawn (all tiles in), or after a few seconds whatever happens (offline).
        view.addOnDidFinishRenderingMapListener { fully -> if (fully) onReady() }
        onDispose { }
    }
    // A small map doesn't need a high frame rate; less still in low-performance mode.
    LaunchedEffect(state.lowPerf) {
        view.setMaximumFps(if (state.lowPerf) com.nexusui.launcher.system.PerfPolicy.LOW_PERF_MAP_FPS else 30)
    }
    val m = map
    LaunchedEffect(m, dark) {
        if (m == null) return@LaunchedEffect
        m.setStyle(Style.Builder().fromUri(if (dark) com.nexusui.launcher.map.STYLE_DARK else com.nexusui.launcher.map.STYLE_LIGHT)) { style ->
            // Route layers first (empty for now), so the car is drawn over the line.
            drawFreeRoute(style, null, null, view.resources.displayMetrics.density)
            style.addImage("tl-mini-car", androidx.core.content.ContextCompat.getDrawable(ctx, com.nexusui.launcher.R.drawable.puck_arrow)!!.toBitmap())
            style.addSource(GeoJsonSource("tl-mini-car"))
            style.addLayer(
                SymbolLayer("tl-mini-car", "tl-mini-car").withProperties(
                    PropertyFactory.iconImage("tl-mini-car"),
                    PropertyFactory.iconRotate(org.maplibre.android.style.expressions.Expression.get("b")),
                    PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
            )
            styleTick++
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(READY_FALLBACK_MS); onReady() }
    // Keep the car at the clear spot (camera padding), whatever size the map ends up.
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    LaunchedEffect(m, size) {
        val gm = m ?: return@LaunchedEffect
        val w = size.width; val h = size.height
        if (w == 0 || h == 0) return@LaunchedEffect
        val left = ((2 * CAR_X - 1) * w).coerceAtLeast(0f).toDouble()
        val top = ((2 * CAR_Y - 1) * h).coerceAtLeast(0f).toDouble()
        val right = ((1 - 2 * CAR_X) * w).coerceAtLeast(0f).toDouble()
        val bottom = ((1 - 2 * CAR_Y) * h).coerceAtLeast(0f).toDouble()
        gm.moveCamera(CameraUpdateFactory.paddingTo(left, top, right, bottom))
    }
    val r = state.route?.takeIf { it.phase == com.nexusui.launcher.route.RoutePhase.ACTIVE }
    val route = androidx.compose.runtime.rememberUpdatedState(r)
    // Follow the app's GPS the way the big map does: the car glides between fixes and the map eases after it,
    // heading-up and zoomed by speed once the car has moved (staying so when it stops), north-up before that.
    val glide = remember { MapGlide() }
    val fixes = remember { kotlinx.coroutines.flow.MutableStateFlow(0) }
    val drive = remember { object { var mode = DriveCamera.Mode.PARK; var kmh = 0f } }
    LaunchedEffect(launcher) {
        val src = launcher?.routes?.shown ?: return@LaunchedEffect
        var held: Float? = null
        src.collect { loc ->
            if (loc == null) return@collect
            val kmh = if (loc.hasSpeed()) loc.speed * 3.6f else 0f
            if (kmh >= HEADING_KMH && loc.hasBearing()) held = loc.bearing
            drive.kmh = kmh
            drive.mode = DriveCamera.nextMode(drive.mode, kmh.toInt())
            glide.fix(loc.latitude, loc.longitude, held, SystemClock.elapsedRealtime())
            fixes.value++
        }
    }
    LaunchedEffect(m, styleTick) {
        val gm = m ?: return@LaunchedEffect
        if (styleTick == 0) return@LaunchedEffect
        var zoomShown: Double? = null
        var bearingShown: Float? = null
        var last = 0L
        while (true) {
            val seen = fixes.value
            if (!glide.hasFix) { fixes.first { it != seen }; continue }
            val now = SystemClock.elapsedRealtime()
            val dt = if (last == 0L) 0L else (now - last).coerceAtMost(200)
            last = now
            val lat = glide.lat(now); val lon = glide.lon(now); val b = glide.bearing(now)
            val style = gm.style?.takeIf { it.isFullyLoaded }
            style?.getSourceAs<GeoJsonSource>("tl-mini-car")?.setGeoJson(
                Feature.fromGeometry(Point.fromLngLat(lon, lat)).apply { addNumberProperty("b", b) },
            )
            // Join the route line to the car (the line itself starts at the last point passed).
            if (style != null) {
                val rt = route.value
                val pts = rt?.route?.points
                // (Off the route: no line straight across to it.)
                val next = pts?.getOrNull((rt.progressSeg + 1).coerceAtMost(pts.size - 1))?.takeIf { !rt.offRoute }
                drawFreeHead(style, if (next != null) com.nexusui.launcher.route.LatLon(lat, lon) else null, next)
            }
            val driving = drive.mode == DriveCamera.Mode.DRIVE
            val zoomTo = if (driving) DriveCamera.zoomFor(drive.kmh.toInt()) + MINI_ZOOM_OFFSET else ZOOM_PARKED
            val turnTo = if (driving) b else 0f
            val z = if (zoomShown == null) zoomTo else approach(zoomShown, zoomTo, dt, DriveCamera.ZOOM_EASE_MS)
            val bs = if (bearingShown == null) turnTo else approachAngle(bearingShown, turnTo, dt, DriveCamera.TURN_EASE_MS)
            zoomShown = z; bearingShown = bs
            gm.moveCamera(CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(lat, lon)).zoom(z).bearing(bs.toDouble()).tilt(0.0).build(),
            ))
            val settled = kotlin.math.abs(z - zoomTo) < 0.005 && anglesClose(bs, turnTo, 0.3f)
            if (glide.moving(now) || !settled) androidx.compose.runtime.withFrameMillis { } else fixes.first { it != seen }
        }
    }
    // NexusUI's own route while guiding (the same line as the big map).
    LaunchedEffect(m, styleTick, r?.route, r?.progressSeg) {
        val style = m?.style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        drawFreeRoute(style, r, r?.route, view.resources.displayMetrics.density)
        if (r == null) drawFreeHead(style, null, null)
    }
    AndroidView({ view }, modifier.onSizeChanged { size = it })
}
