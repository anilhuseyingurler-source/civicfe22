package com.nexusui.launcher.ui.home

import android.content.Context
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.nexusui.launcher.data.CarPaint
import com.google.android.filament.Camera
import com.google.android.filament.ColorGrading
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.Renderer
import com.google.android.filament.Scene
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.ToneMapper
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.Gltfio
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.IBLPrefilterContext
import com.google.android.filament.utils.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val TAG = "Car3d"
/** One lane dash and its gap, in metres (the model's lane texture, tools/car-model/floor.mjs DASH_M). */
internal const val LANE_DASH_M = 6.0
/** Bytes per route path vertex: position, uv, colour, tangent frame. */
private const val PATH_STRIDE = 52
/** How much the lane lines fade while the route path shows. */
private const val LANE_DIM = 0.65f
/**
 * Going into the chase view (drive 0 → 1), the lane lines fade in from this point of the camera's glide, so they
 * appear as it settles behind the car rather than all at once (and fade out the same way back).
 */
private const val LANE_FADE_FROM = 0.25f
/** The floor reflection sinks into the floor over the first part of the glide (drive 0 → this), then hides. */
private const val MIRROR_OUT_BY = 0.35f
/** The lane lines: half a 3.5 m lane either side, 0.26 m wide (as the model's, tools/car-model/process.mjs). */
private const val LANE_HALF_M = 1.75f
private const val LANE_LINE_W_M = 0.26f
/** The lane lines by day: mid grey (linear; about #808080 on screen). At night they're white. */
private const val LANE_DAY_GREY = 0.22f
/** Points per bent lane line: the route path's and the stretch behind the car. */
private const val BENT_PTS = RoadPath.MAX_POINTS + RoadPath.LANE_BEHIND_M

/** Loading and availability of the 3D car. The photos stay in use whenever this says no. */
internal object Car3d {

    /** Set once creating the renderer failed on this head unit: no new attempts until the app restarts. */
    @Volatile var failed = false
    @Volatile private var model: Pair<String, ByteBuffer>? = null
    private var libsLoaded = false

    fun available(ctx: Context): Boolean = !failed && !crashedBefore(ctx) && supportsGles3(ctx)

    /*
     * Crash guard. A problem inside the native renderer can end the whole app, which can't be caught, and as
     * the home app it would then restart into the same crash. So a mark is written (synchronously) before
     * the 3D car starts and removed after its first frames; a mark left over from last time means that start
     * didn't survive, and the photos are used from then on. Settings → Display → Car → 3D tries again.
     */
    private const val GUARD_PREFS = "car3d_guard"
    private const val STARTING = "starting"
    private const val CRASHED = "crashed"

    private fun guard(ctx: Context) = ctx.applicationContext.getSharedPreferences(GUARD_PREFS, Context.MODE_PRIVATE)

    private fun crashedBefore(ctx: Context): Boolean {
        val g = guard(ctx)
        if (g.getBoolean(STARTING, false)) g.edit().putBoolean(CRASHED, true).putBoolean(STARTING, false).commit()
        return g.getBoolean(CRASHED, false)
    }

    fun markStarting(ctx: Context) { guard(ctx).edit().putBoolean(STARTING, true).commit() }
    fun markStarted(ctx: Context) { guard(ctx).edit().putBoolean(STARTING, false).apply() }

    /** Choosing 3D in Settings again gives it another try after a crash. */
    fun resetCrashGuard(ctx: Context) { guard(ctx).edit().clear().apply(); failed = false }

    fun crashed(ctx: Context): Boolean = guard(ctx).getBoolean(CRASHED, false)

    /**
     * The glb of the car chosen in Settings ([id]; the built-in Tesla if that one isn't downloaded) in a direct
     * buffer, read once and kept for the next time the panel is shown. Also makes its outline the one the
     * framing uses. A downloaded file that can't be read falls back to the built-in car.
     */
    suspend fun model(ctx: Context, id: String): ByteBuffer? {
        val app = ctx.applicationContext as? com.nexusui.launcher.LauncherApp
        val chosen = com.nexusui.launcher.car.CarCatalog.shown(id, app?.carModels?.state?.value?.installed.orEmpty())
        val (car, buf) = withContext(Dispatchers.IO) {
            // (Keyed by id and checksum: an updated download of the same car is read again.)
            model?.takeIf { it.first == chosen.id + chosen.sha256 }?.let { return@withContext chosen to it.second }
            fun direct(bytes: ByteArray) = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).also { it.flip() }
            val own = if (chosen.builtIn || app == null) null else runCatching { direct(app.carModels.fileOf(chosen).readBytes()) }
                .onFailure { Log.w(TAG, "Couldn't read the ${chosen.id} model", it) }.getOrNull()
            if (own != null) return@withContext chosen to own
            val builtIn = com.nexusui.launcher.car.CarCatalog.BUILT_IN
            if (chosen.builtIn || model?.first != builtIn.id + builtIn.sha256) {
                builtIn to runCatching { direct(ctx.assets.open(builtIn.file).use { it.readBytes() }) }
                    .onFailure { Log.w(TAG, "Couldn't read the built-in model", it); failed = true }.getOrNull()
            } else builtIn to model?.second
        }
        if (buf == null) return null
        model = car.id + car.sha256 to buf
        CarFraming.outline = car.outline
        return buf
    }

    fun loadLibraries() {
        if (libsLoaded) return
        Gltfio.init()
        Utils.init()
        libsLoaded = true
    }
}

/** Whether the 3D car is on screen yet, and the user's orbit (radians, full screen only). */
@Stable
internal class Car3dState {
    var ready by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var yaw by mutableFloatStateOf(0f)
    var elevation by mutableFloatStateOf(0f)
    var dragging by mutableStateOf(false)
    /** Bumped on every touch, restarting the wait before the car turns back. */
    var touches by mutableIntStateOf(0)
    /** The car still turning after a flick. */
    var fling: Job? = null

    fun stopFling() { fling?.cancel(); fling = null }

    /**
     * The car follows the finger: dragging right turns its near side to the right (the camera circles to its left,
     * which is +yaw in [CarFraming.eye]); dragging down tips its roof toward you.
     */
    fun drag(dx: Float, dy: Float, viewW: Float, viewH: Float, yawOnly: Boolean = false) {
        yaw += dx / viewW * 2 * PI.toFloat()
        if (yawOnly) return
        elevation = (elevation + dy / viewH * PI.toFloat() / 2)
            .coerceIn(CarFraming.ORBIT_EL_MIN.toFloat(), CarFraming.ORBIT_EL_MAX.toFloat())
    }
}

/**
 * The 3D car scene behind the car panel, like the prototype's vehicle canvas: as tall as the panel and as
 * wide as the screen (so it never resizes while the panel glides), car centred on the visible part.
 * In full screen, dragging on the car orbits it; double-tap or 5 s without touching turns it back.
 */
@Composable
internal fun Car3dLayer(
    car: Car3dState,
    paint: CarPaint,
    /** A custom colour from the colour wheel, shown instead of [paint]; null = [paint]. */
    paintCustom: Int? = null,
    /** 0 = day, 1 = night; in between while the theme changes (the floors and lane lines blend). */
    dark: Float,
    lowPerf: Boolean,
    /** The head unit says the headlights are on: lamps glow, and the beams light the night floor. */
    lightsOn: Boolean,
    progress: Float,
    visibleWidthPx: Float,
    modifier: Modifier = Modifier,
    /** 0 = parked views, 1 = Tesla's chase view while driving (the camera glides between them). */
    drive: Float = 0f,
    /** How far the wheels have turned (radians); they spin while the car moves. */
    wheelTurn: Double = 0.0,
    /** How far the car has rolled at its real speed (metres): the lane dashes slide by it. */
    roadM: Double = 0.0,
    /** The lane lines on the road (bent along [path] while navigating). */
    lanes: Boolean = false,
    /** The route ahead on the road (x, z pairs in the car's frame, see [RoadPath]), and how visible it is (0–1). */
    path: FloatArray? = null,
    pathAlpha: Float = 0f,
    /** The blue route path along [path]. */
    showPath: Boolean = true,
    /** The car turning into the route's curves: body yaw and front-wheel steer (degrees, + to the left). */
    bodyYawDeg: Float = 0f,
    steerDeg: Float = 0f,
    /** The user's own angle for each view; long-press the car to adjust the one showing, Save calls [onSaveAngles]. */
    angles: CarFraming.CarAngles = CarFraming.CarAngles.DEFAULT,
    onSaveAngles: (CarFraming.CarAngles) -> Unit = {},
    /** Settings → Car → Floor colour (ARGB): the floor's tint ([CarFraming.floorTint]). */
    floorColor: Int = CarFraming.DEFAULT_FLOOR,
    /** Settings → Car → 3D model: which car (its id); the scene is built again when it changes. */
    modelId: String = com.nexusui.launcher.car.CarCatalog.BUILT_IN_ID,
    /** The chosen car's build (its checksum): an updated download is loaded again too. */
    modelVersion: String = "",
) {
    val ctx = LocalContext.current
    // The view showing once the panel and the camera have settled (none while they glide).
    val view = when {
        drive >= 0.999f -> CarFraming.View.CHASE
        drive <= 0f && progress >= 0.999f -> CarFraming.View.FULL
        drive <= 0f && progress <= 0.001f -> CarFraming.View.SPLIT
        else -> null
    }
    // Adjust view (long-press the car): the view being adjusted and its angle so far. Stops if the view changes.
    var editing by remember { mutableStateOf<CarFraming.View?>(null) }
    var draft by remember { mutableStateOf(CarFraming.ViewAngle()) }
    LaunchedEffect(view) { if (view != editing) editing = null }
    fun CarFraming.CarAngles.with(v: CarFraming.View, a: CarFraming.ViewAngle) = when (v) {
        CarFraming.View.SPLIT -> copy(split = a); CarFraming.View.FULL -> copy(full = a); CarFraming.View.CHASE -> copy(chase = a)
    }
    fun CarFraming.CarAngles.of(v: CarFraming.View) = when (v) { CarFraming.View.SPLIT -> split; CarFraming.View.FULL -> full; CarFraming.View.CHASE -> chase }
    val shownAngles = editing?.let { angles.with(it, draft) } ?: angles
    val startEdit = { v: CarFraming.View -> car.stopFling(); car.yaw = 0f; car.elevation = 0f; draft = angles.of(v); editing = v }
    val density = LocalDensity.current
    val windowW = ctx.resources.displayMetrics.widthPixels
    // The model with the car (id and build) it was read for. While another car is read, the previous one stays here,
    // so the scene must follow this pair, not the modelId argument (that showed the previous car after each switch).
    val glb by produceState<Pair<String, ByteBuffer>?>(null, modelId, modelVersion) {
        val car3d = modelId + "@" + modelVersion
        value = Car3d.model(ctx, modelId)?.let { car3d to it } ?: run { car.failed = true; null }
    }
    val holder = remember { arrayOfNulls<Car3dRenderer>(1) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val full = progress >= 0.999f && drive <= 0f
    // Full screen while driving (the chase view settled): the car can be turned too, sideways only.
    val chase = progress >= 0.999f && drive >= 0.999f

    // Back to the default view: when the panel reaches split view, when driving starts, or 5 s after the last
    // touch (3 s in the chase view; 700 ms ease-out).
    LaunchedEffect(progress <= 0f, drive > 0f) { if (progress <= 0f || drive > 0f) { car.stopFling(); car.yaw = 0f; car.elevation = 0f } }
    LaunchedEffect(car.touches, car.dragging, full, chase) {
        if (car.dragging || !(full || chase) || (car.yaw == 0f && car.elevation == 0f)) return@LaunchedEffect
        delay(if (chase) CarFraming.CHASE_RETURN_DELAY_MS else CarFraming.RETURN_DELAY_MS)
        returnToView(car)
    }

    // Lamps fade on and off, and a new paint blends in (instant in low-performance mode).
    val lampLevel by animateFloatAsState(
        if (lightsOn) 1f else 0f, if (lowPerf) snap<Float>() else tween<Float>(CarFraming.LAMP_FADE_MS, easing = com.nexusui.launcher.ui.theme.TMotion.EaseOutCubic), label = "lamps",
    )
    val paintLook = animatedPaint(paint, paintCustom, lowPerf)

    // Frames drawn while the view was still (almost) invisible may not stay on screen: draw again once it shows.
    LaunchedEffect(car.ready) { if (car.ready) { delay(600); holder[0]?.refresh() } }

    val (sceneKey, buffer) = glb ?: return
    var viewH by remember { mutableIntStateOf(0) }
    var redraws by remember { mutableIntStateOf(0) }
    Box(modifier.drawWithContent { redraws; drawContent() }) {
        // A new view (and renderer) for each car model: another car is a new scene. Keyed by the id and build the
        // buffer was read for (they change together), never by the buffer: Compose hashes its keys on every
        // recomposition, and a ByteBuffer's hash reads all of its megabytes (the stutter in 1.0.127–1.0.131).
        androidx.compose.runtime.key(sceneKey) {
        AndroidView(
            factory = { c ->
                TextureView(c).also { tv ->
                    Car3d.markStarting(c)
                    holder[0] = runCatching { Car3dRenderer(tv, buffer, { Car3d.markStarted(c); car.ready = true }, { redraws++ }) }
                        .onFailure { Log.w(TAG, "3D car unavailable", it); Car3d.markStarted(c); Car3d.failed = true; car.failed = true }
                        .getOrNull()
                    tv.tag = holder[0]
                    tv.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> viewH = v.height }
                }
            },
            modifier = Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true)
                .width(with(density) { windowW.toDp() }),
            // Only this view's own renderer: the next car's may already be in [holder].
            onRelease = { tv: TextureView ->
                val r = tv.tag as? Car3dRenderer
                r?.destroy(); if (holder[0] === r) holder[0] = null
            },
            update = {
                holder[0]?.update(
                    Car3dRenderer.Frame(
                        paintLook, dark, lowPerf, lightsOn, lampLevel, progress, car.yaw.toDouble(), car.elevation.toDouble(), visibleWidthPx,
                        drive, wheelTurn, roadM, lanes, path, pathAlpha, showPath, bodyYawDeg, steerDeg, shownAngles, floorColor,
                    ),
                )
            },
        )
        }
        // Touch area over the car, full screen only (the panel swipe works everywhere else); in the chase view it
        // follows the car there.
        if ((full || chase) && car.ready && viewH > 0) {
            val b = if (chase) CarFraming.driveBounds(1f, 1f, viewH, visibleWidthPx, car.yaw.toDouble())
            else CarFraming.screenBounds(1f, car.yaw.toDouble(), car.elevation.toDouble(), viewH, visibleWidthPx)
            val pad = with(density) { 24.dp.toPx() }
            val viewWf = windowW.toFloat()
            Box(
                Modifier
                    .offset { IntOffset((b[0] - pad).roundToInt(), (b[1] - pad).roundToInt()) }
                    .size(with(density) { (b[2] - b[0] + 2 * pad).toDp() }, with(density) { (b[3] - b[1] + 2 * pad).toDp() })
                    .pointerInput(Unit) {
                        // The touch area moves with the car, so speed is measured on the summed drag, not on positions.
                        val tracker = VelocityTracker()
                        var x = 0f
                        detectDragGestures(
                            onDragStart = { car.stopFling(); tracker.resetTracking(); x = 0f; car.dragging = true },
                            onDragEnd = {
                                car.dragging = false; car.touches++
                                val speed = CarFraming.flingRadPerSec(tracker.calculateVelocity().x, viewWf)
                                car.fling = scope.launch { flingYaw(car, speed) }
                            },
                            onDragCancel = { car.dragging = false; car.touches++ },
                        ) { change, d ->
                            change.consume()
                            x += d.x; tracker.addPosition(change.uptimeMillis, Offset(x, 0f))
                            car.drag(d.x, d.y, viewWf, viewH.toFloat(), yawOnly = chase)
                        }
                    }
                    .pointerInput(view) {
                        detectTapGestures(
                            onDoubleTap = { scope.launch { returnToView(car) } },
                            onLongPress = { view?.let(startEdit) },
                        )
                    },
            )
        }
        // Split view: the car can't be dragged (a sideways drag slides the panel), but a long-press adjusts its view.
        if (view == CarFraming.View.SPLIT && editing == null && car.ready && viewH > 0) {
            val b = CarFraming.screenBounds(0f, 0.0, 0.0, viewH, visibleWidthPx, angles)
            Box(
                Modifier
                    .offset { IntOffset(b[0].roundToInt(), b[1].roundToInt()) }
                    .size(with(density) { (b[2] - b[0]).toDp() }, with(density) { (b[3] - b[1]).toDp() })
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { startEdit(CarFraming.View.SPLIT) }) },
            )
        }
        // Adjust view: drag turns the camera round the car and up or down, pinch zooms (the panel swipe waits).
        val ed = editing
        if (ed != null && viewH > 0) {
            val viewWf = windowW.toFloat()
            Box(
                Modifier.fillMaxHeight().width(with(density) { visibleWidthPx.toDp() })
                    .pointerInput(ed) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            draft = CarFraming.ViewAngle(
                                yaw = draft.yaw + pan.x / viewWf * 2 * PI,
                                el = draft.el + pan.y / viewH * PI / 2,
                                zoom = draft.zoom / zoom,
                            ).clamped(CarFraming.baseEl(ed))
                        }
                    },
            )
            AdjustViewBar(
                ed,
                onReset = { draft = CarFraming.ViewAngle() },
                onCancel = { editing = null },
                onSave = { onSaveAngles(angles.with(ed, draft)); editing = null },
                modifier = Modifier.width(with(density) { visibleWidthPx.toDp() }).padding(top = 64.dp),
            )
        }
    }
}

/** The bar while adjusting a view: what's being adjusted, how, and Reset / Cancel / Save. */
@Composable
private fun AdjustViewBar(view: CarFraming.View, onReset: () -> Unit, onCancel: () -> Unit, onSave: () -> Unit, modifier: Modifier) {
    val name = when (view) { CarFraming.View.SPLIT -> "split view"; CarFraming.View.FULL -> "full screen"; CarFraming.View.CHASE -> "driving view" }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        androidx.compose.foundation.layout.Column(
            Modifier.clip(com.nexusui.launcher.ui.theme.TShapes.surface).background(androidx.compose.ui.graphics.Color(0xCC22252B))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.Text("Adjust the $name", style = com.nexusui.launcher.ui.theme.TType.button, color = androidx.compose.ui.graphics.Color.White)
            androidx.compose.material3.Text(
                "Drag to turn and tilt, pinch to zoom", style = com.nexusui.launcher.ui.theme.TType.label,
                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                com.nexusui.launcher.ui.components.PillButton("Reset", kind = com.nexusui.launcher.ui.components.ButtonKind.GREY, height = 36.dp, onClick = onReset)
                com.nexusui.launcher.ui.components.PillButton("Cancel", kind = com.nexusui.launcher.ui.components.ButtonKind.GREY, height = 36.dp, onClick = onCancel)
                com.nexusui.launcher.ui.components.PillButton("Save", kind = com.nexusui.launcher.ui.components.ButtonKind.PRIMARY, height = 36.dp, onClick = onSave)
            }
        }
    }
}

/** Keeps the car turning after a flick, slowing down like a turntable. */
private suspend fun flingYaw(car: Car3dState, radPerSec: Float) {
    if (abs(radPerSec) < CarFraming.FLING_MIN_RAD_S) return
    Animatable(car.yaw).animateDecay(radPerSec, exponentialDecay(frictionMultiplier = CarFraming.FLING_FRICTION)) { car.yaw = value }
}

/** The paint shown: blends from the previous one when it changes (where it had got to, if still blending). */
@Composable
private fun animatedPaint(paint: CarPaint, custom: Int?, lowPerf: Boolean): PaintLook {
    val target = remember(paint, custom) { custom?.let { PaintLook.custom(it) } ?: PaintLook.of(paint) }
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val t = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target == to) return@LaunchedEffect
        from = from.lerp(to, t.value); to = target
        if (lowPerf) { t.snapTo(1f); return@LaunchedEffect }
        t.snapTo(0f)
        t.animateTo(1f, tween(CarFraming.PAINT_FADE_MS, easing = com.nexusui.launcher.ui.theme.TMotion.EaseOutCubic))
    }
    return from.lerp(to, t.value)
}

/** Turns the car back to its view: yaw the short way round, 700 ms ease-out cubic (the prototype's return). */
private suspend fun returnToView(car: Car3dState) {
    car.stopFling()
    val startYaw = atan2(sin(car.yaw.toDouble()), cos(car.yaw.toDouble())).toFloat()
    val startEl = car.elevation
    val anim = Animatable(0f)
    anim.animateTo(1f, tween(CarFraming.RETURN_MS, easing = com.nexusui.launcher.ui.theme.TMotion.EaseOutCubic)) {
        val k = 1f - value
        car.yaw = startYaw * k
        car.elevation = startEl * k
    }
}

/** Filament scene: the car, its reflection and floor, studio lighting; renders only when something changed. */
internal class Car3dRenderer(
    private val textureView: TextureView,
    glb: ByteBuffer,
    private val onFirstFrames: () -> Unit,
    private val onFrame: () -> Unit,
    /** The frames for the last change are all drawn (the Car pictures wizard takes its picture then). */
    private val onSettled: () -> Unit = {},
) : Choreographer.FrameCallback {
    /** Everything a frame depends on. */
    data class Frame(
        val paint: PaintLook,
        /** 0 = day, 1 = night (blending while the theme changes). */
        val dark: Float,
        val lowPerf: Boolean,
        /** Headlights on: the beams show on the night floor. */
        val lightsOn: Boolean,
        /** How lit the lamps are, 0–1 (fades with [lightsOn]). */
        val lampLevel: Float,
        val progress: Float,
        val yaw: Double,
        val elevation: Double,
        val visibleW: Float,
        /** 0 = parked views, 1 = chase view. */
        val drive: Float = 0f,
        /** Wheel rotation about the axles (radians). */
        val wheelTurn: Double = 0.0,
        /** Distance rolled at the car's real speed (metres), for the lane dashes. */
        val roadM: Double = 0.0,
        /** The lane lines on the road (they bend with [path] while navigating). */
        val lanes: Boolean = false,
        /** The route ahead on the road: x, z pairs in the car's frame ([RoadPath]); navigating at [pathAlpha]. */
        val path: FloatArray? = null,
        val pathAlpha: Float = 0f,
        /** The blue band along [path] (Settings → Navigation → Route path). */
        val showPath: Boolean = true,
        /** The car turning into a curve: body yaw and front-wheel steer (degrees, + to the left). */
        val bodyYawDeg: Float = 0f,
        val steerDeg: Float = 0f,
        /** The user's own angle for each view (or the one being adjusted). */
        val angles: CarFraming.CarAngles = CarFraming.CarAngles.DEFAULT,
        /** The floor's colour (ARGB), tinting it ([CarFraming.floorTint]). */
        val floorColor: Int = CarFraming.DEFAULT_FLOOR,
    )

    private val engine: Engine
    private val renderer: Renderer
    private val scene: Scene
    private val view: View
    private val cameraEntity: Int
    private val camera: Camera
    private val uiHelper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)
    private var swapChain: SwapChain? = null
    private val materials: UbershaderProvider
    private val assetLoader: AssetLoader
    private val resourceLoader: ResourceLoader
    private val asset: FilamentAsset
    private val keyLight: Int
    private val fillLight: Int
    private val reflections: Texture
    private val indirectLight: IndirectLight
    private val colorGrading: ColorGrading
    private val mirror: IntArray
    /** The reflection's own node (the car mirrored under the floor), squashed into the floor as the chase view starts. */
    private val mirrorNode: Int
    private val floorDark: IntArray
    private val floorLight: IntArray
    private val beams: IntArray
    private val lanes: IntArray
    /** Tesla's blue route path: a band built here from the route ahead, in the model's route_path material. */
    private val pathMaterial: com.google.android.filament.MaterialInstance?
    /** Tesla's route band look ([routeBandTexture]), in place of the model's plain blue strip. */
    private val pathTexture: Texture?
    private val pathEntity: Int
    private val pathVb: com.google.android.filament.VertexBuffer
    private val pathIb: com.google.android.filament.IndexBuffer
    private var pathShown = false
    private var pathDrawn: FloatArray? = null
    private var pathAlphaDrawn = -1f
    private var laneAlphaShown = 1f
    private var laneDarkShown = -1f
    /** Rims and tyres (and their reflections): entity, its own transform, and the wheel centre in its mesh. */
    private val wheels: List<Wheel>

    /** [front]: a front wheel (it steers). */
    private class Wheel(val entity: Int, val base: FloatArray, val cx: Float, val cy: Float, val cz: Float, val front: Boolean)

    private var width = 0
    private var height = 0
    private var frame: Frame? = null
    private var paintShown: PaintLook? = null
    private var mirrorShown = true
    /** The reflection's height as drawn: 1 = full, sinking to 0 as the chase view starts. */
    private var mirrorScaleShown = 1f
    private var darkFloorIn = true // every part starts in the scene
    private var lightFloorIn = true
    private var lowPerfShown: Boolean? = null
    private var beamsShown = true // every part starts in the scene
    private var lanesShown = true
    private var wheelTurnShown = 0.0
    private var roadShown = -1.0
    /** The lane lines' material instances, whose dash texture slides with the distance driven. */
    private val laneMaterials: List<com.google.android.filament.MaterialInstance>
    /**
     * Navigating: the lane lines bend with the route. They're drawn here beside the route path (the model's are
     * straight), in a copy of the model's lane material, so their dashes slide the same way.
     */
    private val bentMaterial: com.google.android.filament.MaterialInstance?
    private val bentEntity: Int
    private val bentVb: com.google.android.filament.VertexBuffer
    private val bentIb: com.google.android.filament.IndexBuffer
    private var bentShown = false
    private var bentDrawn: FloatArray? = null
    private var bentAlphaDrawn = -1f
    /** The model's root (car, reflection, floor) turns for the car's yaw into a curve. */
    private val rootBase: FloatArray
    private var bodyYawShown = 0f
    private var steerShown = 0f
    /** The floors' and beams' materials, faded out in the chase view (alpha in baseColorFactor). */
    private val floorDarkMaterials: List<com.google.android.filament.MaterialInstance>
    private val floorLightMaterials: List<com.google.android.filament.MaterialInstance>
    private val beamMaterials: List<com.google.android.filament.MaterialInstance>
    private var floorAlphaShown = -1f
    private var floorDarkShown = -1f
    private var floorColorShown: Int? = null
    private var lampsShown: Float? = null
    private var framesLeft = 0
    private var scheduled = false
    /** When the last 3D frame was drawn (Choreographer time), for the [MIN_FRAME_NS] cap. */
    private var lastRenderNs = 0L
    private var shown = false
    private var destroyed = false

    init {
        Car3d.loadLibraries()
        engine = Engine.create()
        renderer = engine.createRenderer()
        scene = engine.createScene()
        view = engine.createView()
        cameraEntity = EntityManager.get().create()
        camera = engine.createCamera(cameraEntity)
        view.scene = scene
        view.camera = camera
        // Transparent: the panel's own background shows behind the floor, which fades out at its edge.
        view.blendMode = View.BlendMode.TRANSLUCENT
        renderer.clearOptions = Renderer.ClearOptions().apply { clear = true; clearColor = doubleArrayOf(0.0, 0.0, 0.0, 0.0) }
        view.setShadowingEnabled(false)
        // The prototype's look: ACES with its brightness boost, exposure 0.9 (folded into the light levels).
        colorGrading = ColorGrading.Builder().toneMapper(ToneMapper.ACESLegacy()).build(engine)
        view.colorGrading = colorGrading
        camera.setExposure(16f, 1f / 125f, 100f)

        reflections = studioReflections(engine)
        indirectLight = IndirectLight.Builder().reflections(reflections).intensity(LIGHT_SCALE * 0.85f).build(engine)
        scene.indirectLight = indirectLight
        // Even on every side: the key light straight above (its soft shadow is baked into the floor, centred under the
        // car) and a softer, cool fill from above too; the studio panels around the car do the sides.
        keyLight = directional(engine, 0xFFF8F2, 1.25f, 0.001f, 1f, 0f)
        fillLight = directional(engine, 0xDBE5FA, 0.35f, 0f, 1f, 0.001f)
        scene.addEntity(keyLight)
        scene.addEntity(fillLight)

        materials = UbershaderProvider(engine)
        assetLoader = AssetLoader(engine, materials, EntityManager.get())
        resourceLoader = ResourceLoader(engine)
        asset = assetLoader.createAsset(glb) ?: error("Couldn't parse the car model")
        resourceLoader.loadResources(asset)
        asset.releaseSourceData()
        scene.addEntities(asset.entities)
        mirror = renderablesUnder("mirror")
        mirrorNode = asset.getFirstEntityByName("mirror")
        floorDark = renderablesUnder("floor_dark")
        floorLight = renderablesUnder("floor_light")
        beams = renderablesUnder("floor_beams")
        fun materialsOf(es: IntArray) = run {
            val rm = engine.renderableManager
            es.filter { rm.hasComponent(it) }.flatMap { e ->
                val ri = rm.getInstance(e)
                (0 until rm.getPrimitiveCount(ri)).map { rm.getMaterialInstanceAt(ri, it) }
            }.filter { it.material.hasParameter("baseColorFactor") }
        }
        floorDarkMaterials = materialsOf(floorDark)
        floorLightMaterials = materialsOf(floorLight)
        beamMaterials = materialsOf(beams)
        lanes = renderablesUnder("lanes")
        laneMaterials = run {
            val rm = engine.renderableManager
            lanes.filter { rm.hasComponent(it) }.flatMap { e ->
                val ri = rm.getInstance(e)
                (0 until rm.getPrimitiveCount(ri)).map { rm.getMaterialInstanceAt(ri, it) }
            }.filter { it.material.hasParameter("baseColorUvMatrix") }
        }
        // Route path: the model's placeholder only lends its material; the band is drawn by an entity of our own.
        val pathRm = engine.renderableManager
        val parts = renderablesUnder("route_path")
        pathMaterial = parts.firstOrNull { pathRm.hasComponent(it) }?.let { pathRm.getMaterialInstanceAt(pathRm.getInstance(it), 0) }
        pathTexture = pathMaterial?.takeIf { it.material.hasParameter("baseColorMap") }?.let { mi ->
            routeBandTexture(engine).also { t ->
                mi.setParameter("baseColorMap", t, com.google.android.filament.TextureSampler(
                    com.google.android.filament.TextureSampler.MinFilter.LINEAR, com.google.android.filament.TextureSampler.MagFilter.LINEAR,
                    com.google.android.filament.TextureSampler.WrapMode.CLAMP_TO_EDGE,
                ))
                if (mi.material.hasParameter("baseColorFactor")) mi.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
            }
        }
        scene.removeEntities(parts)
        val maxV = RoadPath.MAX_POINTS * 2
        pathVb = com.google.android.filament.VertexBuffer.Builder().bufferCount(1).vertexCount(maxV)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.POSITION, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT3, 0, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.UV0, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT2, 12, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.UV1, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT2, 12, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.COLOR, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT4, 20, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.TANGENTS, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT4, 36, PATH_STRIDE)
            .build(engine)
        val quads = RoadPath.MAX_POINTS - 1
        val idx = java.nio.ByteBuffer.allocateDirect(quads * 6 * 2).order(java.nio.ByteOrder.nativeOrder())
        for (k in 0 until quads) {
            val a = (2 * k).toShort(); val b = (2 * k + 1).toShort(); val c = (2 * k + 2).toShort(); val d = (2 * k + 3).toShort()
            idx.putShort(a).putShort(c).putShort(b).putShort(b).putShort(c).putShort(d)
        }
        idx.flip()
        pathIb = com.google.android.filament.IndexBuffer.Builder().indexCount(quads * 6).bufferType(com.google.android.filament.IndexBuffer.Builder.IndexType.USHORT).build(engine)
        pathIb.setBuffer(engine, idx)
        pathEntity = EntityManager.get().create()
        pathMaterial?.let { mi ->
            com.google.android.filament.RenderableManager.Builder(1)
                .boundingBox(com.google.android.filament.Box(0f, 0f, 20f, 50f, 1f, 50f))
                .geometry(0, com.google.android.filament.RenderableManager.PrimitiveType.TRIANGLES, pathVb, pathIb, 0, 6)
                .material(0, mi).culling(false).castShadows(false).receiveShadows(false)
                // after the floors, under the lane lines
                .priority(5)
                .build(engine, pathEntity)
        }
        // Drawn after the (blended) floors, so the day floor doesn't cover the lines near the car.
        run { val rm = engine.renderableManager; lanes.filter { rm.hasComponent(it) }.forEach { rm.setPriority(rm.getInstance(it), 7) } }
        // Bent lane lines: two strips of BENT_PTS points each, the same layout as the path's vertices.
        bentMaterial = laneMaterials.firstOrNull()?.let { com.google.android.filament.MaterialInstance.duplicate(it, "lanes_bent") }
        bentMaterial?.setParameter("baseColorFactor", 1f, 1f, 1f, 1f) // its opacity is in the vertex colours
        bentVb = com.google.android.filament.VertexBuffer.Builder().bufferCount(1).vertexCount(BENT_PTS * 2 * 2)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.POSITION, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT3, 0, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.UV0, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT2, 12, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.UV1, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT2, 12, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.COLOR, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT4, 20, PATH_STRIDE)
            .attribute(com.google.android.filament.VertexBuffer.VertexAttribute.TANGENTS, 0, com.google.android.filament.VertexBuffer.AttributeType.FLOAT4, 36, PATH_STRIDE)
            .build(engine)
        val bentQuads = BENT_PTS - 1
        val bentIdx = java.nio.ByteBuffer.allocateDirect(2 * bentQuads * 6 * 2).order(java.nio.ByteOrder.nativeOrder())
        for (strip in 0 until 2) for (k in 0 until bentQuads) {
            val o = strip * BENT_PTS * 2
            val a = (o + 2 * k).toShort(); val b = (o + 2 * k + 1).toShort(); val c = (o + 2 * k + 2).toShort(); val d = (o + 2 * k + 3).toShort()
            bentIdx.putShort(a).putShort(c).putShort(b).putShort(b).putShort(c).putShort(d)
        }
        bentIdx.flip()
        bentIb = com.google.android.filament.IndexBuffer.Builder().indexCount(2 * bentQuads * 6).bufferType(com.google.android.filament.IndexBuffer.Builder.IndexType.USHORT).build(engine)
        bentIb.setBuffer(engine, bentIdx)
        bentEntity = EntityManager.get().create()
        bentMaterial?.let { mi ->
            com.google.android.filament.RenderableManager.Builder(1)
                .boundingBox(com.google.android.filament.Box(0f, 0f, 20f, 50f, 1f, 50f))
                .geometry(0, com.google.android.filament.RenderableManager.PrimitiveType.TRIANGLES, bentVb, bentIb, 0, 2 * bentQuads * 6)
                .material(0, mi).culling(false).castShadows(false).receiveShadows(false)
                .priority(7)
                .build(engine, bentEntity)
        }
        rootBase = engine.transformManager.let { tm -> tm.getTransform(tm.getInstance(asset.root), FloatArray(16)) }
        // Each rim and tyre turns about its axle: the mesh's x axis through the middle of its box.
        wheels = run {
            val rm = engine.renderableManager
            val tm = engine.transformManager
            listOf("rim", "tyre", "mirror_rim", "mirror_tyre").flatMap { n -> asset.getEntitiesByName(n).toList() }.mapNotNull { e ->
                if (!rm.hasComponent(e) || !tm.hasComponent(e)) return@mapNotNull null
                val box = rm.getAxisAlignedBoundingBox(rm.getInstance(e), com.google.android.filament.Box())
                val c = box.center
                val base = tm.getTransform(tm.getInstance(e), FloatArray(16))
                // Where its centre is in the model (the car faces +Z): ahead of the middle means a front wheel.
                val z = base[2] * c[0] + base[6] * c[1] + base[10] * c[2] + base[14]
                Wheel(e, base, c[0], c[1], c[2], front = z > 0f)
            }
        }
        // The beams are drawn after (over) the night floor they lie on.
        engine.renderableManager.let { rm -> for (e in beams) rm.setPriority(rm.getInstance(e), 6) }

        uiHelper.isOpaque = false
        uiHelper.renderCallback = object : UiHelper.RendererCallback {
            override fun onNativeWindowChanged(surface: Surface) {
                swapChain?.let { engine.destroySwapChain(it) }
                swapChain = engine.createSwapChain(surface, uiHelper.swapChainFlags)
                requestFrames()
            }

            override fun onDetachedFromSurface() {
                swapChain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
                swapChain = null
            }

            override fun onResized(w: Int, h: Int) {
                width = w; height = h
                view.viewport = Viewport(0, 0, w, h)
                requestFrames()
            }
        }
        uiHelper.attachTo(textureView)
    }

    // Counted once the renderer is fully set up (destroy() only runs for one that is).
    init { com.nexusui.launcher.system.FrameRate.car3dRenderers.incrementAndGet() }

    /** Renderable entities of the named node and everything under it. */
    private fun renderablesUnder(name: String): IntArray {
        val rm = engine.renderableManager
        val tm = engine.transformManager
        val root = asset.getFirstEntityByName(name)
        if (root == 0) return IntArray(0)
        return asset.entities.filter { e ->
            if (!rm.hasComponent(e)) return@filter false
            var t = e
            while (t != 0) {
                if (t == root) return@filter true
                val inst = tm.getInstance(t)
                if (inst == 0) break
                t = tm.getParent(inst)
            }
            false
        }.toIntArray()
    }

    private fun directional(engine: Engine, rgb: Int, threeIntensity: Float, x: Float, y: Float, z: Float): Int {
        val e = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.DIRECTIONAL)
            .color(CarFraming.srgbToLinear(rgb shr 16 and 0xFF), CarFraming.srgbToLinear(rgb shr 8 and 0xFF), CarFraming.srgbToLinear(rgb and 0xFF))
            .intensity(LIGHT_SCALE * threeIntensity)
            .direction(-x, -y, -z) // shining from (x, y, z) toward the car
            .castShadows(false)
            .build(engine, e)
        return e
    }

    fun refresh() { if (!destroyed) requestFrames() }

    /** For error messages: "surface yes, 1980 × 960, 12 frames". */
    fun describe(): String = "surface ${if (swapChain != null) "yes" else "no"}, ready ${uiHelper.isReadyToRender}, $width × $height, $drawn frames"
    private var drawn = 0

    fun update(f: Frame) {
        if (destroyed || f == frame) return
        frame = f
        requestFrames()
    }

    private fun applyScene(f: Frame) {
        if (f.paint != paintShown) { applyPaint(f.paint); paintShown = f.paint }
        // The night and day floors: one or the other, both while the theme changes (they cross-fade, below).
        val wantDarkFloor = f.dark > 0f
        if (wantDarkFloor != darkFloorIn) { if (wantDarkFloor) scene.addEntities(floorDark) else scene.removeEntities(floorDark); darkFloorIn = wantDarkFloor }
        val wantLightFloor = f.dark < 1f
        if (wantLightFloor != lightFloorIn) { if (wantLightFloor) scene.addEntities(floorLight) else scene.removeEntities(floorLight); lightFloorIn = wantLightFloor }
        // Headlights on: the beams on the night floor (the day floor has none), and the lamps glow.
        val wantBeams = f.dark > 0f && f.lightsOn
        if (wantBeams != beamsShown) {
            if (wantBeams) scene.addEntities(beams) else scene.removeEntities(beams)
            beamsShown = wantBeams
        }
        if (f.lampLevel != lampsShown) { applyLamps(f.lampLevel); lampsShown = f.lampLevel }
        // Navigating in the driving view: the route ahead is known.
        val path = f.path
        val onRoute = f.drive > 0f && f.pathAlpha > 0.01f && path != null && path.size >= 4
        // Route path (if it's on in Settings); the lane lines dim under it.
        val wantPath = pathMaterial != null && f.showPath && onRoute
        if (wantPath && (path !== pathDrawn || f.pathAlpha != pathAlphaDrawn)) { buildPath(path!!, f.pathAlpha); pathDrawn = path; pathAlphaDrawn = f.pathAlpha }
        if (wantPath != pathShown) { if (wantPath) scene.addEntity(pathEntity) else scene.removeEntity(pathEntity); pathShown = wantPath }
        // The lane lines fade in over the later part of the camera's glide into the chase view (eased), and out again.
        val laneIn = ((f.drive - LANE_FADE_FROM) / (1f - LANE_FADE_FROM)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val laneAlpha = (1f - LANE_DIM * (if (wantPath) f.pathAlpha else 0f)) * laneIn
        // Lane lines on the road of the driving view: bent along the route while navigating, else the model's straight ones.
        val wantBent = bentMaterial != null && f.lanes && onRoute && laneIn > 0f
        val wantLanes = f.lanes && laneIn > 0f && !wantBent
        if (wantLanes != lanesShown) {
            if (wantLanes) scene.addEntities(lanes) else scene.removeEntities(lanes)
            lanesShown = wantLanes
        }
        if (wantBent && (path !== bentDrawn || laneAlpha != bentAlphaDrawn)) { buildBentLanes(path!!, laneAlpha); bentDrawn = path; bentAlphaDrawn = laneAlpha }
        if (wantBent != bentShown) { if (wantBent) scene.addEntity(bentEntity) else scene.removeEntity(bentEntity); bentShown = wantBent }
        // The lane lines' colour: white at night, grey by day (their texture is white); the bent ones' opacity is in their
        // vertex colours, so only the straight ones take [laneAlpha] here.
        val ink = LANE_DAY_GREY + (1f - LANE_DAY_GREY) * f.dark
        if (laneAlpha != laneAlphaShown || f.dark != laneDarkShown) {
            laneMaterials.forEach { it.setParameter("baseColorFactor", ink, ink, ink, laneAlpha) }
            bentMaterial?.setParameter("baseColorFactor", ink, ink, ink, 1f)
            laneAlphaShown = laneAlpha; laneDarkShown = f.dark
        }
        if (f.wheelTurn != wheelTurnShown || f.steerDeg != steerShown) { applyWheels(f.wheelTurn, f.steerDeg); wheelTurnShown = f.wheelTurn; steerShown = f.steerDeg }
        if (f.bodyYawDeg != bodyYawShown) { applyBodyYaw(f.bodyYawDeg); bodyYawShown = f.bodyYawDeg }
        if (f.roadM != roadShown) { slideLanes(f.roadM); roadShown = f.roadM }
        // The chase view has a plain background: the floor (its lit pool and curved far edge) and the headlight beams
        // on it fade out as the camera moves behind the car, and the reflection under the floor goes with them.
        // The floors take the colour set in Settings → Car → Floor colour (the default grey leaves them as designed), and
        // fade out in the chase view with the headlight beams on them.
        val floorAlpha = 1f - f.drive.coerceIn(0f, 1f)
        if (floorAlpha != floorAlphaShown || f.dark != floorDarkShown || f.floorColor != floorColorShown) {
            val nt = CarFraming.floorTint(f.floorColor, dark = true); val dt = CarFraming.floorTint(f.floorColor, dark = false)
            floorDarkMaterials.forEach { it.setParameter("baseColorFactor", nt[0], nt[1], nt[2], floorAlpha * f.dark) }
            floorLightMaterials.forEach { it.setParameter("baseColorFactor", dt[0], dt[1], dt[2], floorAlpha * (1f - f.dark)) }
            beamMaterials.forEach { it.setParameter("baseColorFactor", 1f, 1f, 1f, floorAlpha * f.dark) }
            floorAlphaShown = floorAlpha; floorDarkShown = f.dark; floorColorShown = f.floorColor
        }
        // The floor reflection shows in split view and full screen. Going into the chase view it sinks into the floor
        // (squashed flat under the car) over the start of the glide, then hides; coming back, it rises out again.
        val mirrorScale = (1f - f.drive / MIRROR_OUT_BY).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val wantMirror = mirrorScale > 0f
        if (wantMirror != mirrorShown) {
            if (wantMirror) scene.addEntities(mirror) else scene.removeEntities(mirror)
            mirrorShown = wantMirror
        }
        if (wantMirror && mirrorScale != mirrorScaleShown && mirrorNode != 0) {
            val tm = engine.transformManager
            // The node's own transform: mirrored under the floor (y × −1), here also flattened towards it.
            tm.setTransform(tm.getInstance(mirrorNode), floatArrayOf(1f, 0f, 0f, 0f, 0f, -mirrorScale, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f))
            mirrorScaleShown = mirrorScale
        }
        if (f.lowPerf != lowPerfShown) {
            // Low-performance mode: no anti-aliasing or glow. Frames are only drawn when
            // something changes, so the extra work only counts while the car moves.
            val q = if (f.lowPerf) View.QualityLevel.LOW else View.QualityLevel.HIGH
            view.multiSampleAntiAliasingOptions = view.multiSampleAntiAliasingOptions.apply { enabled = !f.lowPerf; sampleCount = 4 }
            view.bloomOptions = view.bloomOptions.apply {
                enabled = !f.lowPerf; strength = 0.12f; threshold = true; levels = 5; resolution = 512; quality = q
            }
            // 16-bit colour while rendering: no banding in the paint's gradients and the floor's fade.
            view.renderQuality = view.renderQuality.apply { hdrColorBuffer = if (f.lowPerf) View.QualityLevel.MEDIUM else View.QualityLevel.HIGH }
            lowPerfShown = f.lowPerf
        }
    }


    private fun applyPaint(p: PaintLook) {
        val mi = asset.instance.materialInstances.firstOrNull { it.name == "paint" } ?: run { Log.w(TAG, "No paint material in the model"); return }
        val r = p.r; val g = p.g; val b = p.b
        val m = mi.material
        if (m.hasParameter("baseColorFactor")) mi.setParameter("baseColorFactor", r, g, b, 1f)
        if (m.hasParameter("metallicFactor")) mi.setParameter("metallicFactor", p.metallic)
        if (m.hasParameter("roughnessFactor")) mi.setParameter("roughnessFactor", p.roughness)
        // The clear coat stays as each model sets it (tools/car-model): glossy on the Avanza and Corolla, softer on
        // the Tesla, whose curvier panels would mirror the studio as bright and dark patches.
    }

    /**
     * How lit the lamps are (0–1): headlights warm white, fog lights yellow (#FFC400), tail lights red. Emissive
     * light (the glow on the brightest parts comes from the bloom).
     */
    private fun applyLamps(level: Float) {
        val all = asset.instance.materialInstances
        for ((name, rgb, strength) in LAMPS) {
            val mi = all.firstOrNull { it.name == name } ?: continue
            val k = strength * level
            if (mi.material.hasParameter("emissiveFactor")) mi.setParameter("emissiveFactor", rgb[0] * k, rgb[1] * k, rgb[2] * k)
            if (mi.material.hasParameter("emissiveStrength")) mi.setParameter("emissiveStrength", 1f)
        }
    }

    /** Turns every wheel [angle] radians about its axle (forward rolling for a car facing +Z). */
    /**
     * Slides the lane dashes back past the car by the distance rolled ([roadM] metres, at the real speed), so they
     * flow at the car's speed. The texture repeats every [LANE_DASH_M] (one dash and its gap).
     */
    private fun slideLanes(roadM: Double) {
        if (laneMaterials.isEmpty()) return
        val shift = ((roadM / LANE_DASH_M) % 1.0).toFloat()
        // 3 × 3 texture transform. gltfio's shaders apply it as vec3(uv, 1) × M, so the offset sits at the end of
        // the second column (it would be the third column for M × uv).
        val m = floatArrayOf(1f, 0f, 0f, 0f, 1f, shift, 0f, 0f, 1f)
        (laneMaterials + listOfNotNull(bentMaterial)).forEach { it.setParameter("baseColorUvMatrix", com.google.android.filament.MaterialInstance.FloatElement.MAT3, m, 0, 1) }
    }

    /**
     * The lane lines bent along the route: two dashed strips [LANE_HALF_M] either side of [path]'s middle, from
     * [RoadPath.LANE_BEHIND_M] behind the car, fading like the model's straight ones, all at [alpha]. Points past the
     * route's end repeat its last one, invisible.
     */
    private fun buildBentLanes(path: FloatArray, alpha: Float) {
        val line = RoadPath.laneLine(path)
        val n = (line.size / 2).coerceAtMost(BENT_PTS)
        val pathLen = RoadPath.lengthM(path)
        if (n < 2) return
        val buf = java.nio.ByteBuffer.allocateDirect(BENT_PTS * 2 * 2 * PATH_STRIDE).order(java.nio.ByteOrder.nativeOrder())
        val halfW = LANE_LINE_W_M / 2
        for (side in intArrayOf(-1, 1)) {
            var along = -RoadPath.LANE_BEHIND_M.toDouble()
            for (k in 0 until BENT_PTS) {
                val i = k.coerceAtMost(n - 1)
                val x = line[2 * i]; val z = line[2 * i + 1]
                if (k in 1 until n) along += kotlin.math.hypot((x - line[2 * i - 2]).toDouble(), (z - line[2 * i - 1]).toDouble())
                val p = (i - 1).coerceAtLeast(0); val q = (i + 1).coerceAtMost(n - 1)
                var dx = line[2 * q] - line[2 * p]; var dz = line[2 * q + 1] - line[2 * p + 1]
                val len = kotlin.math.sqrt(dx * dx + dz * dz).takeIf { it > 1e-4f } ?: 1f
                dx /= len; dz /= len
                val ax = -dz; val az = dx // across the lane
                val a = if (k < n) RoadPath.laneFade(along, pathLen) * alpha else 0f
                // the dash texture repeats every LANE_DASH_M along the line, as on the model's lines
                val v = ((along + RoadPath.LANE_BEHIND_M) / LANE_DASH_M).toFloat()
                for (edge in intArrayOf(-1, 1)) {
                    val off = side * LANE_HALF_M + edge * halfW
                    buf.putFloat(x + ax * off).putFloat(0.005f).putFloat(z + az * off)
                    buf.putFloat(if (edge < 0) 0f else 1f).putFloat(v)
                    buf.putFloat(1f).putFloat(1f).putFloat(1f).putFloat(a)
                    buf.putFloat(-0.70710677f).putFloat(0f).putFloat(0f).putFloat(0.70710677f)
                }
            }
        }
        buf.flip()
        bentVb.setBufferAt(engine, 0, buf)
    }

    /** Turns the car (with its reflection and floor) [deg] about the vertical through its middle, + to the left. */
    private fun applyBodyYaw(deg: Float) {
        val tm = engine.transformManager
        val turn = FloatArray(16); val out = FloatArray(16)
        android.opengl.Matrix.setRotateM(turn, 0, deg, 0f, 1f, 0f)
        android.opengl.Matrix.multiplyMM(out, 0, turn, 0, rootBase, 0)
        tm.setTransform(tm.getInstance(asset.root), out)
    }

    /** The band: [RoadPath.WIDTH_M] wide along [path], fading in and out along it, all at [alpha]. */
    private fun buildPath(path: FloatArray, alpha: Float) {
        val n = (path.size / 2).coerceAtMost(RoadPath.MAX_POINTS)
        val buf = java.nio.ByteBuffer.allocateDirect(n * 2 * PATH_STRIDE).order(java.nio.ByteOrder.nativeOrder())
        val half = (RoadPath.WIDTH_M / 2).toFloat()
        val pathLen = RoadPath.lengthM(path)
        var along = 0.0
        for (k in 0 until n) {
            val x = path[2 * k]; val z = path[2 * k + 1]
            if (k > 0) along += kotlin.math.hypot((x - path[2 * k - 2]).toDouble(), (z - path[2 * k - 1]).toDouble())
            val p = (k - 1).coerceAtLeast(0); val q = (k + 1).coerceAtMost(n - 1)
            var dx = path[2 * q] - path[2 * p]; var dz = path[2 * q + 1] - path[2 * p + 1]
            val len = kotlin.math.sqrt(dx * dx + dz * dz).takeIf { it > 1e-4f } ?: 1f
            dx /= len; dz /= len
            // across the band: the direction turned a quarter
            val ax = -dz; val az = dx
            val a = RoadPath.fade(along, pathLen) * alpha
            for (side in intArrayOf(-1, 1)) {
                buf.putFloat(x + ax * half * side).putFloat(0.003f).putFloat(z + az * half * side)
                buf.putFloat(if (side < 0) 0f else 1f).putFloat((along / RoadPath.AHEAD_M).toFloat())
                buf.putFloat(1f).putFloat(1f).putFloat(1f).putFloat(a)
                // tangent frame with the normal up (unused by the unlit material, but the shader expects one)
                buf.putFloat(-0.70710677f).putFloat(0f).putFloat(0f).putFloat(0.70710677f)
            }
        }
        buf.flip()
        pathVb.setBufferAt(engine, 0, buf)
        val rm = engine.renderableManager
        rm.setGeometryAt(rm.getInstance(pathEntity), 0, com.google.android.filament.RenderableManager.PrimitiveType.TRIANGLES, pathVb, pathIb, 0, (n - 1) * 6)
    }

    private fun applyWheels(angle: Double, steerDeg: Float) {
        val tm = engine.transformManager
        val deg = Math.toDegrees(angle % (2 * Math.PI)).toFloat()
        val spin = FloatArray(16); val out = FloatArray(16)
        for (w in wheels) {
            // own transform × move to the centre × steer about y (front wheels) × turn about x × move back.
            // The vertical stays vertical in every wheel's mesh (the right-hand ones are turned about it, the
            // reflection's flipped across the floor), so one steer angle suits all four.
            android.opengl.Matrix.setIdentityM(spin, 0)
            android.opengl.Matrix.translateM(spin, 0, w.cx, w.cy, w.cz)
            if (w.front && steerDeg != 0f) android.opengl.Matrix.rotateM(spin, 0, steerDeg, 0f, 1f, 0f)
            // The right-hand wheels are the same mesh turned half a turn, so their x axis points the other way.
            android.opengl.Matrix.rotateM(spin, 0, if (w.base[0] < 0f) -deg else deg, 1f, 0f, 0f)
            android.opengl.Matrix.translateM(spin, 0, -w.cx, -w.cy, -w.cz)
            android.opengl.Matrix.multiplyMM(out, 0, w.base, 0, spin, 0)
            tm.setTransform(tm.getInstance(w.entity), out)
        }
    }

    /** A few frames after each change: some drivers show a new TextureView frame one frame late. */
    private fun requestFrames() {
        framesLeft = 3
        if (!scheduled && !destroyed) { scheduled = true; Choreographer.getInstance().postFrameCallback(this) }
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        if (destroyed) return
        val sc = swapChain ?: return
        val f = frame ?: return
        // Attached to a view that was already on screen: the size may never have been reported. Take the view's.
        if ((width == 0 || height == 0) && textureView.width > 0 && textureView.height > 0) {
            width = textureView.width; height = textureView.height
            view.viewport = Viewport(0, 0, width, height)
        }
        if (!uiHelper.isReadyToRender || width == 0 || height == 0 || f.visibleW <= 0f) return
        // At most 30 frames a second: the frames are drawn from the UI thread, so a 3D frame the graphics chip can't
        // keep up with holds up the whole dashboard. Skipping every other vsync leaves it time to catch up.
        if (lastRenderNs != 0L && frameTimeNanos - lastRenderNs < MIN_FRAME_NS) {
            scheduled = true; Choreographer.getInstance().postFrameCallback(this); return
        }
        val busyFrom = System.nanoTime()
        applyScene(f)
        val e = CarFraming.eye(f.progress, f.yaw, f.elevation, f.drive, f.angles)
        val t = CarFraming.target(f.drive, f.yaw, f.progress)
        camera.lookAt(e[0], e[1], e[2], t[0], t[1], t[2], 0.0, 1.0, 0.0)
        // While orbited, the camera backs off and re-centres to keep the car clear of the panel's readouts and cards.
        // (Not while driving: turning the car in the chase view circles it without backing off.)
        val fit = if (f.drive > 0f) doubleArrayOf(1.0, 0.0, 0.0) else CarFraming.fit(f.progress, f.yaw, f.elevation, height, f.visibleW, f.angles)
        camera.setCustomProjection(CarFraming.projection(width, height, f.visibleW, fit), CarFraming.NEAR, CarFraming.FAR)
        if (renderer.beginFrame(sc, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
            lastRenderNs = frameTimeNanos
            com.nexusui.launcher.system.FrameRate.car3dFrames.incrementAndGet()
            com.nexusui.launcher.system.FrameRate.car3dBusyNs.addAndGet(System.nanoTime() - busyFrom)
            framesLeft--
            drawn++
            if (!shown) { shown = true; onFirstFrames() }
            if (framesLeft == 0) onSettled()
        }
        // Inside Compose's layers the TextureView isn't always redrawn when a frame arrives, and frames left
        // waiting block the renderer's next ones (until something else redraws the panel). Asking the
        // composable around it to redraw makes sure each frame is taken.
        onFrame()
        if (framesLeft > 0) { scheduled = true; Choreographer.getInstance().postFrameCallback(this) }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        Choreographer.getInstance().removeFrameCallback(this)
        uiHelper.detach()
        swapChain?.let { engine.destroySwapChain(it) }
        swapChain = null
        scene.removeEntities(asset.entities)
        scene.removeEntity(pathEntity)
        if (pathMaterial != null) engine.destroyEntity(pathEntity)
        EntityManager.get().destroy(pathEntity)
        engine.destroyVertexBuffer(pathVb)
        engine.destroyIndexBuffer(pathIb)
        scene.removeEntity(bentEntity)
        if (bentMaterial != null) engine.destroyEntity(bentEntity)
        EntityManager.get().destroy(bentEntity)
        engine.destroyVertexBuffer(bentVb)
        engine.destroyIndexBuffer(bentIb)
        bentMaterial?.let { engine.destroyMaterialInstance(it) }
        assetLoader.destroyAsset(asset)
        materials.destroyMaterials()
        materials.destroy()
        assetLoader.destroy()
        resourceLoader.destroy()
        for (l in intArrayOf(keyLight, fillLight)) { engine.lightManager.destroy(l); EntityManager.get().destroy(l) }
        engine.destroyIndirectLight(indirectLight)
        engine.destroyTexture(reflections)
        pathTexture?.let { engine.destroyTexture(it) }
        engine.destroyColorGrading(colorGrading)
        engine.destroyRenderer(renderer)
        engine.destroyView(view)
        engine.destroyScene(scene)
        engine.destroyCameraComponent(cameraEntity)
        EntityManager.get().destroy(cameraEntity)
        engine.destroy()
        com.nexusui.launcher.system.FrameRate.car3dRenderers.decrementAndGet()
    }

    private companion object {
        /** The 3D car's frame-rate cap: 30 frames a second (just under 33.3 ms, so every other 60 Hz vsync passes). */
        const val MIN_FRAME_NS = 30_000_000L

        fun srgb(rgb: Int) = floatArrayOf(
            CarFraming.srgbToLinear(rgb shr 16 and 0xFF), CarFraming.srgbToLinear(rgb shr 8 and 0xFF), CarFraming.srgbToLinear(rgb and 0xFF),
        )

        /** Lamp materials in the model, their light colour (linear) and brightness when lit. */
        val LAMPS = listOf(
            Triple("headlight", floatArrayOf(1f, 0.95f, 0.85f), 60f),
            Triple("foglight", srgb(0xFFC400), 40f), // selective yellow
            Triple("taillight", floatArrayOf(1f, 0.04f, 0.02f), 30f),
        )

        /**
         * three.js light units to Filament's at this camera exposure (f/16, 1/125 s, ISO 100), times the
         * prototype's tone-mapping exposure of 0.9: a three.js intensity of 1 becomes this many lux.
         */
        const val LIGHT_SCALE = 0.9f * 1.2f * 32_000f
    }
}

/**
 * Tesla's route band: a vivid blue, lighter down the middle and deeper towards the edges, which soften away; towards the
 * far end it turns a lighter sky blue. u runs across the band, v along it (0 at the car, 1 at [RoadPath.AHEAD_M]).
 */
private fun routeBandTexture(engine: Engine): Texture {
    val w = 64
    val h = 64
    fun smooth(e0: Float, e1: Float, x: Float): Float { val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
    fun srgb(x: Float) = if (x <= 0.0031308f) 12.92f * x else 1.055f * Math.pow(x.toDouble(), 1 / 2.4).toFloat() - 0.055f
    // Linear colours: the deep blue of the edges, the vivid blue of the middle, the sky blue far ahead.
    val edge = floatArrayOf(0.012f, 0.09f, 0.80f)
    val mid = floatArrayOf(0.06f, 0.30f, 1f)
    val far = floatArrayOf(0.22f, 0.52f, 1f)
    val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
    for (j in 0 until h) {
        val ahead = smooth(0.2f, 1f, (j + 0.5f) / h) * 0.6f
        for (i in 0 until w) {
            val u = kotlin.math.abs((i + 0.5f) / w - 0.5f) * 2f // 0 in the middle, 1 at the edges
            val middle = 1f - smooth(0f, 0.85f, u)
            for (k in 0..2) {
                val c = edge[k] + (mid[k] - edge[k]) * middle
                buf.put((srgb(c + (far[k] - c) * ahead) * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
            }
            buf.put(((1f - smooth(0.72f, 1f, u)) * 0.9f * 255f + 0.5f).toInt().coerceIn(0, 255).toByte())
        }
    }
    buf.flip()
    val t = Texture.Builder().width(w).height(h).levels(1).sampler(Texture.Sampler.SAMPLER_2D)
        .format(Texture.InternalFormat.SRGB8_A8).build(engine)
    t.setImage(engine, 0, Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.UBYTE))
    return t
}

/** Prefiltered reflections of the studio in [studioRadiance], for the car's paint, glass and chrome. */
private fun studioReflections(engine: Engine): Texture {
    val w = 256
    val h = 128
    val buf = ByteBuffer.allocateDirect(w * h * 4 * 4).order(ByteOrder.nativeOrder())
    val rgb = FloatArray(3)
    for (j in 0 until h) {
        val lat = PI / 2 - (j + 0.5) * PI / h
        for (i in 0 until w) {
            val lon = (i + 0.5) * 2 * PI / w - PI
            studioRadiance(cos(lat) * sin(lon), sin(lat), cos(lat) * cos(lon), rgb)
            buf.putFloat(rgb[0]); buf.putFloat(rgb[1]); buf.putFloat(rgb[2]); buf.putFloat(1f)
        }
    }
    buf.flip()
    // The cubemap conversion needs the full mip chain (256 px down to 1 px: 9 levels), generated on the GPU.
    val levels = 1 + (31 - Integer.numberOfLeadingZeros(maxOf(w, h)))
    val equirect = Texture.Builder().width(w).height(h).levels(levels).sampler(Texture.Sampler.SAMPLER_2D)
        .format(Texture.InternalFormat.RGBA16F)
        .usage(Texture.Usage.DEFAULT or Texture.Usage.GEN_MIPMAPPABLE)
        .build(engine)
    equirect.setImage(engine, 0, Texture.PixelBufferDescriptor(buf, Texture.Format.RGBA, Texture.Type.FLOAT))
    equirect.generateMipmaps(engine)
    val ctx = IBLPrefilterContext(engine)
    val toCube = IBLPrefilterContext.EquirectangularToCubemap(ctx)
    val specular = IBLPrefilterContext.SpecularFilter(ctx)
    val cube = toCube.run(equirect)
    val filtered = specular.run(cube)
    engine.destroyTexture(equirect)
    engine.destroyTexture(cube)
    toCube.destroy()
    specular.destroy()
    ctx.destroy()
    return filtered
}

/** A soft light panel of the studio: centre, size (w × h m), linear colour × strength, facing the car. */
private class StudioPanel(cx: Double, cy: Double, cz: Double, val w: Double, val h: Double, rgb: Int, strength: Float) {
    val c = doubleArrayOf(cx, cy, cz)
    val n: DoubleArray
    val right: DoubleArray
    val up: DoubleArray
    val color = floatArrayOf(
        CarFraming.srgbToLinear(rgb shr 16 and 0xFF) * strength,
        CarFraming.srgbToLinear(rgb shr 8 and 0xFF) * strength,
        CarFraming.srgbToLinear(rgb and 0xFF) * strength,
    )

    init {
        // Faces the point (0, 0.6, 0), like three.js lookAt: z toward it, x = up × z, y = z × x.
        n = norm(doubleArrayOf(-cx, 0.6 - cy, -cz))
        right = norm(cross(doubleArrayOf(0.0, 1.0, 0.0), n))
        up = cross(n, right)
    }

    /** Whether the ray from the car's centre in direction [d] hits this panel. */
    fun hit(dx: Double, dy: Double, dz: Double): Boolean {
        val denom = dx * n[0] + dy * n[1] + dz * n[2]
        if (denom >= 0) return false // the panel faces the car: rays toward it travel against its normal
        val t = (c[0] * n[0] + c[1] * n[1] + c[2] * n[2]) / denom
        if (t <= 0) return false
        val px = dx * t - c[0]; val py = dy * t - c[1]; val pz = dz * t - c[2]
        return abs(px * right[0] + py * right[1] + pz * right[2]) <= w / 2 && abs(px * up[0] + py * up[1] + pz * up[2]) <= h / 2
    }

    private companion object {
        fun cross(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun norm(a: DoubleArray) = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]).let { l -> doubleArrayOf(a[0] / l, a[1] / l, a[2] / l) }
    }
}

/**
 * The studio: the same soft panel at the front, back, left and right of the car, and a large one overhead, in a dark
 * room, so every side of the car is lit (and reflects) the same. (The prototype's panels were mostly front-right.)
 */
private val STUDIO = listOf(
    StudioPanel(0.01, 7.0, 0.0, 8.0, 8.0, 0xFFF8EF, 3.2f),
    StudioPanel(0.0, 3.0, 6.0, 6.0, 3.0, 0xF4F6FF, 2.6f),
    StudioPanel(0.0, 3.0, -6.0, 6.0, 3.0, 0xF4F6FF, 2.6f),
    StudioPanel(6.0, 3.0, 0.0, 6.0, 3.0, 0xF4F6FF, 2.6f),
    StudioPanel(-6.0, 3.0, 0.0, 6.0, 3.0, 0xF4F6FF, 2.6f),
)

/**
 * Light arriving from direction (x, y, z) (unit vector, y up), linear RGB in three.js units, into [out]:
 * the room (#151A22), the prototype's hemisphere light folded in, and the four panels.
 */
internal fun studioRadiance(x: Double, y: Double, z: Double, out: FloatArray) {
    // Hemisphere light #DDE4F1 over #111318 at 0.35, as the matching ambient glow (÷ π, ÷ the 0.85 env strength).
    val sky = ((y * 0.5 + 0.5).coerceIn(0.0, 1.0)).toFloat()
    val hemi = 0.35f / PI.toFloat() / 0.85f
    out[0] = 0.0075f + hemi * (0.0056f + (0.723f - 0.0056f) * sky)
    out[1] = 0.0103f + hemi * (0.0065f + (0.776f - 0.0065f) * sky)
    out[2] = 0.0160f + hemi * (0.0091f + (0.880f - 0.0091f) * sky)
    for (p in STUDIO) if (p.hit(x, y, z)) { out[0] += p.color[0]; out[1] += p.color[1]; out[2] += p.color[2] }
}
