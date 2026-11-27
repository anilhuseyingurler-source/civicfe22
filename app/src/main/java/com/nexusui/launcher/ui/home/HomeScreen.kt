package com.nexusui.launcher.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.Bluetooth
import com.nexusui.launcher.system.BtStatus
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.launcher.AppEntry
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.Palette
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TMotion
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.positionChange
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.nexusui.launcher.ui.components.blockTouches

/**
 * Design canvas: everything is laid out for this many dp and scaled to the real screen. It was 1024×600; about
 * 10 % larger (same shape) draws everything about 10 % smaller, which suits 9–10" head units at 1280×720.
 */
const val CANVAS_W = 1138f
const val CANVAS_H = 667f
val DOCK_H = 72.dp
val STATUS_H = 48.dp
/** Car panel width in split view: Tesla's, about 38 % of the screen. */
private const val SPLIT_FRACTION = 0.38f
/**
 * The split width the panel's contents are laid out for. At [SPLIT_FRACTION] each part (speed, car,
 * car, cards) is drawn smaller in place, at the same height as in full screen, and grows back to full
 * size as the panel widens.
 */
private const val SPLIT_DESIGN_FRACTION = 0.38f
private const val SPLIT_SCALE = SPLIT_FRACTION / SPLIT_DESIGN_FRACTION

/** Contents scale for a panel progress (0 = split view, 1 = full screen). */
private fun panelScale(progress: Float): Float = SPLIT_SCALE + (1f - SPLIT_SCALE) * progress
/** A release faster than this (panel widths per second) settles in the swipe's direction. */
private const val FLING_PER_S = 0.8f
private const val MIN_SETTLE_MS = 150
private const val LOW_PERF_SETTLE_MS = 150
/** Strip of the map, next to the car panel, that also grabs the panel. */
private val MAP_GRAB_W = 24.dp
/** Full screen's mini-map (top-right corner, from the very top: the status bar sits over it). */
private val MINI_MAP_W = 330.dp
private val MINI_MAP_H = 250.dp

/**
 * Lays the panel out at [edge] × the available width. Its contents are measured 1 / [scale] times wider
 * (full height); [CarStage] then draws each part [scale] times smaller so it fits. The clip keeps the
 * wider layout from drawing or taking touches past the panel's edge.
 */
private fun Modifier.panelWidth(edge: () -> Float, scale: () -> Float): Modifier = clipToBounds().layout { measurable, constraints ->
    val w = (constraints.maxWidth * edge()).roundToInt().coerceIn(0, constraints.maxWidth)
    val inner = (w / scale()).roundToInt()
    val placeable = measurable.measure(constraints.copy(minWidth = inner, maxWidth = inner))
    layout(w, placeable.height) { placeable.place(0, 0) }
}

/** What a horizontal swipe on the car panel does: start, move by dx px, end with a velocity in px/s. */
private class PanelSwipe(val onStart: () -> Unit, val onDrag: (Float) -> Unit, val onEnd: (Float) -> Unit)

/**
 * Horizontal swipes for [PanelSwipe]. Children that scroll sideways themselves (the card pager) get the
 * swipe first; a swipe also cancels a tap on whatever it started on. Velocity is tracked on the summed
 * movement, because the panel's own layout can move under the finger when a swipe starts from full screen.
 */
private fun Modifier.panelSwipe(swipe: PanelSwipe): Modifier = pointerInput(swipe) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        var over = 0f
        val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, o ->
            change.consume(); over = o
        } ?: return@awaitEachGesture
        val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
        var moved = over
        tracker.addPosition(start.uptimeMillis, androidx.compose.ui.geometry.Offset(moved, 0f))
        swipe.onStart()
        swipe.onDrag(over)
        val finished = horizontalDrag(start.id) { change ->
            val dx = change.positionChange().x
            change.consume()
            moved += dx
            tracker.addPosition(change.uptimeMillis, androidx.compose.ui.geometry.Offset(moved, 0f))
            swipe.onDrag(dx)
        }
        swipe.onEnd(if (finished) tracker.calculateVelocity().x else 0f)
    }
}

/** Width of the status bar popups (notifications, Bluetooth, Wi-Fi, mobile, weather). */
internal val STATUS_POPUP_W = 380.dp

enum class Overlay { NONE, APPS, SETTINGS, MUSIC, SEARCH, BRIGHTNESS, NOTIFICATIONS, WEATHER }

/**
 * Windows over the map that leave the car panel usable (no dim, no tap-to-close behind them): swiping the panel to
 * full screen closes them.
 */
private val ON_MAP = setOf(Overlay.MUSIC, Overlay.SETTINGS)

/** Small popups under the status bar: no dimmed backdrop, like the notifications list. */
private val STATUS_POPUPS = setOf(Overlay.NOTIFICATIONS, Overlay.WEATHER)

@Composable
fun HomeScreen(
    state: HomeUiState,
    rawActions: HomeActions,
    initialOverlay: Overlay = Overlay.NONE,
    initialMapVisible: Boolean = true,
    initialSettings: com.nexusui.launcher.ui.settings.Section = com.nexusui.launcher.ui.settings.Section.DISPLAY,
    /** Previews: the app window already in Customize mode. */
    initialCustomising: Boolean = false,
) {
    var overlay by remember { mutableStateOf(initialOverlay) }
    var mapVisible by rememberSaveable { mutableStateOf(initialMapVisible) }
    var toast by remember { mutableStateOf<String?>(null) }
    var settingsStart by remember { mutableStateOf(initialSettings) }
    // The music player or Settings opened from full screen: back to full screen when it closes.
    var fromFull by remember { mutableStateOf(false) }
    // The app window's Customize mode (the dock shows My Apps / Recent Apps), and an app being dragged to the dock.
    var customising by remember { mutableStateOf(initialCustomising) }
    val appDrag = remember { AppDrag() }
    /** The music player and Settings open over the map: from full screen, split view first (and back after). */
    fun openOnMap(o: Overlay) {
        if (!mapVisible) { fromFull = true; mapVisible = true }
        overlay = o
    }
    BackHandler(enabled = overlay != Overlay.NONE) { overlay = Overlay.NONE }
    LaunchedEffect(toast) { if (toast != null) { delay(2200); toast = null } }
    // A route preview needs the big map (to pick a route). Guidance itself can stay in full screen: the turn card
    // and the mini-map show there.
    val previewing = state.route?.phase == com.nexusui.launcher.route.RoutePhase.PREVIEW
    LaunchedEffect(previewing) { if (previewing) mapVisible = true }
    // With the Google map, "Navigate" opens the dashboard's own search (route drawn here, voice by Maps/Waze).
    val routesOn = state.routesEnabled
    val pickingNow = androidx.compose.runtime.rememberUpdatedState(state.picking)
    val actions = remember(rawActions, routesOn) {
        object : HomeActions by rawActions {
            override fun openNavApp() { if (routesOn) { mapVisible = true; overlay = Overlay.SEARCH } else rawActions.openNavApp() }
            override fun openMapSettings() { settingsStart = com.nexusui.launcher.ui.settings.Section.NAVIGATION; openOnMap(Overlay.SETTINGS) }
            // Settings open in split view: from full screen, glide back first.
            override fun openCarSettings() { settingsStart = com.nexusui.launcher.ui.settings.Section.SERVICE; openOnMap(Overlay.SETTINGS) }
            // Fuel stations are listed in the search panel, over the map.
            override fun findFuel() { rawActions.findFuel(); if (routesOn) { mapVisible = true; overlay = Overlay.SEARCH } }
            override fun addStop() { rawActions.addStop(); if (routesOn) { mapVisible = true; overlay = Overlay.SEARCH } }
            // The music card opens the player over the map; from full screen it goes to split view for it first.
            override fun openCardPlayer() {
                if (overlay == Overlay.MUSIC) { overlay = Overlay.NONE; return }
                openOnMap(Overlay.MUSIC)
            }
            override fun openProfile() { settingsStart = com.nexusui.launcher.ui.settings.Section.PROFILE; openOnMap(Overlay.SETTINGS) }
            // Settings → "Pin on map": close Settings so the map is free; it opens again once the spot is saved or picking is cancelled.
            override fun pickOnMap(spot: com.nexusui.launcher.data.SavedSpot): Boolean {
                if (!rawActions.pickOnMap(spot)) return false
                // Picking happens on the map: stay in split view.
                fromFull = false; mapVisible = true; overlay = Overlay.NONE
                return true
            }
            override fun cancelPicking() { rawActions.cancelPicking(); backToPlaces() }
            // Saved from Settings' pin button: back to Settings. From any other pin: stay on the map (a toast confirms it).
            override fun savePinAs(spot: com.nexusui.launcher.data.SavedSpot) {
                val fromSettings = pickingNow.value != null
                rawActions.savePinAs(spot)
                if (fromSettings) backToPlaces()
            }
            private fun backToPlaces() { settingsStart = com.nexusui.launcher.ui.settings.Section.NAVIGATION; mapVisible = true; overlay = Overlay.SETTINGS }
        }
    }
    BackHandler(enabled = overlay == Overlay.NONE && state.picking != null) { actions.cancelPicking() }
    // "Find a gas station" said by voice: the stations show in the search panel.
    LaunchedEffect(state.searchRequest) { if (state.searchRequest > 0 && routesOn) { mapVisible = true; overlay = Overlay.SEARCH } }
    // Settings, the dock's Music panel, search and the status bar's popups live on the map side: only in split view.
    LaunchedEffect(mapVisible) {
        if (!mapVisible && overlay in setOf(Overlay.SETTINGS, Overlay.MUSIC, Overlay.SEARCH) + STATUS_POPUPS) overlay = Overlay.NONE
    }
    val toggle = { o: Overlay -> overlay = if (overlay == o) Overlay.NONE else o }
    /** A status bar popup: opens in the middle of the map (from full screen, split view first); tapped again, closes. */
    val toggleOnMap = { o: Overlay -> if (overlay == o) overlay = Overlay.NONE else openOnMap(o) }
    LaunchedEffect(overlay) {
        if (overlay != Overlay.APPS) { customising = false; appDrag.cancel() }
        when (overlay) {
            Overlay.NONE -> if (fromFull) { fromFull = false; mapVisible = false }
            // Opened from full screen: back to full screen when closed (also after switching between them).
            Overlay.MUSIC, Overlay.SETTINGS, in STATUS_POPUPS -> Unit
            // Something else took over (search, a route...): it stays in split view.
            else -> fromFull = false
        }
    }
    // Layout still switches instantly: resizing the map every frame is janky on head units.
    // The prototype's motion is drawn on top instead. The car panel's edge sweeps between split
    // and full screen (500 ms, ease-out cubic) by clipping the panel, while the map stays laid out
    // at its split size underneath and fades in 200 ms behind the edge.
    val stageFraction = if (mapVisible) SPLIT_FRACTION else 1f
    val edge = remember { androidx.compose.animation.core.Animatable(stageFraction) }
    // Swiping the panel: while a finger holds it, the edge follows the finger (fraction of the width, else -1).
    var dragEdge by remember { androidx.compose.runtime.mutableFloatStateOf(-1f) }
    val panelEdge = { if (dragEdge >= 0f) dragEdge else edge.value }
    // 0 = split view, 1 = full screen: drives the car's turn and the cards' cross-fade during a swipe or sweep.
    val panelProgress = { ((panelEdge() - SPLIT_FRACTION) / (1f - SPLIT_FRACTION)).coerceIn(0f, 1f) }
    // Low-performance mode: the panel jumps (the map still fades in behind it).
    val lowPerf = com.nexusui.launcher.ui.theme.LocalLowPerf.current
    LaunchedEffect(mapVisible) {
        // A swipe moves the edge itself, and its release animation is already heading here.
        if (dragEdge >= 0f || (edge.isRunning && edge.targetValue == stageFraction)) return@LaunchedEffect
        if (lowPerf) edge.snapTo(stageFraction) else edge.animateTo(stageFraction, TMotion.split())
    }
    // Keep the map while the panel is still sweeping over it. Read per frame only by this derived flag.
    val mapComposed by remember { androidx.compose.runtime.derivedStateOf { mapVisible || panelEdge() < 0.999f } }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val panelBrush = stageBrush()

    // The clock format chosen in Settings → Display, for every time shown below (is24h()).
    androidx.compose.runtime.CompositionLocalProvider(LocalTimeFormat provides state.settings.timeFormat) {
    // Everything is measured from here while an app is dragged to the dock (its icon follows the finger, on top).
    Box(Modifier.fillMaxSize().onGloballyPositioned { appDrag.origin = it }) {
    Column(Modifier.fillMaxSize().background(T.colors.appBg)) {
        // Where each status icon is drawn (window coordinates), so its popup opens right under it.
        val anchors = remember { androidx.compose.runtime.mutableStateMapOf<Overlay, androidx.compose.ui.geometry.Rect>() }
        var bodyOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { bodyOrigin = it.positionInRoot() }) {
            val stageW = maxWidth * stageFraction
            // Swipe the car panel between split and full screen. The edge follows the finger; on release
            // it settles on whichever side the swipe was heading (a quick flick) or is nearer to.
            val widthPx = constraints.maxWidth.toFloat()
            val swipe = remember(widthPx, lowPerf) {
                PanelSwipe(
                    onStart = {
                        scope.launch { edge.stop() }
                        dragEdge = edge.value
                        // From full screen the layout goes to split right away, so the map is there underneath.
                        mapVisible = true
                    },
                    onDrag = { dx -> dragEdge = (dragEdge + dx / widthPx).coerceIn(SPLIT_FRACTION, 1f) },
                    onEnd = { vx ->
                        val from = dragEdge
                        val v = vx / widthPx
                        val full = if (kotlin.math.abs(v) >= FLING_PER_S) v > 0 else from > (SPLIT_FRACTION + 1f) / 2
                        val target = if (full) 1f else SPLIT_FRACTION
                        val ms = if (lowPerf) LOW_PERF_SETTLE_MS
                        else (TMotion.SPLIT_MS * kotlin.math.abs(target - from) / (1f - SPLIT_FRACTION)).toInt().coerceAtLeast(MIN_SETTLE_MS)
                        scope.launch {
                            edge.snapTo(from)
                            dragEdge = -1f
                            mapVisible = !full
                            edge.animateTo(target, androidx.compose.animation.core.tween(ms, easing = TMotion.EaseOutCubic))
                        }
                    },
                )
            }
            if (mapComposed) MapReveal(Modifier.align(Alignment.TopEnd).width(maxWidth * (1 - SPLIT_FRACTION)).fillMaxHeight()) {
                MapPane(state, actions, Modifier.fillMaxSize())
            }
            // Panel: background and content clipped to the animated edge (draw phase only, no re-layout).
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    val w = size.width * panelEdge()
                    clipRect(left = 0f, right = w) {
                        drawRect(panelBrush)
                        this@drawWithContent.drawContent()
                    }
                },
            ) {
                // The panel is laid out at the edge's live width, so everything in it follows the finger
                // (and the sweep): speed, tell-tales, the car (turning with the progress) and the cards.
                CarStage(
                    state, actions, expanded = !mapVisible, onToggleMap = { mapVisible = !mapVisible },
                    drawBackground = false,
                    modifier = Modifier.align(Alignment.TopStart)
                        .panelWidth(panelEdge, scale = { panelScale(panelProgress()) }).fillMaxHeight(),
                    panelSwipe = Modifier.panelSwipe(swipe),
                    contentScale = { panelScale(panelProgress()) },
                    progress = panelProgress,
                )
            }
            // Full screen (once the panel has settled, so only one map runs at a time): Tesla's mini-map in the
            // top-right corner, fading into the panel; a tap opens split view. (While guiding, the next turn sits on
            // top of the trip card, in the car panel's cards.)
            if (!mapComposed) {
                MiniMap(
                    state, onOpen = { mapVisible = true },
                    modifier = Modifier.align(Alignment.TopEnd).width(MINI_MAP_W).height(MINI_MAP_H),
                )
            }
            // In split view, a thin strip of the map next to the panel grabs it too (the rest of the map pans as usual).
            if (mapVisible) Box(
                Modifier.align(Alignment.TopStart).padding(top = STATUS_H)
                    .offset(x = stageW)
                    .width(MAP_GRAB_W).fillMaxHeight()
                    .panelSwipe(swipe),
            )
            StatusBar(
                state, Modifier.fillMaxWidth().height(STATUS_H),
                panelEdge = panelEdge,
                onObdClick = { settingsStart = com.nexusui.launcher.ui.settings.Section.SERVICE; openOnMap(Overlay.SETTINGS) },
                onFuelClick = actions::toggleFuelDisplay,
                onBellClick = { toggleOnMap(Overlay.NOTIFICATIONS) },
                onProfileClick = actions::openProfile,
                onStatusClick = toggleOnMap,
                onAnchor = { o, r -> if (anchors[o] != r) anchors[o] = r },
            )

            // Prototype motion: panels rise 18 dp while fading in over a dimmed backdrop.
            val rise = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.roundToPx() }
            val panelIn = fadeIn(TMotion.panel()) + androidx.compose.animation.slideInVertically(TMotion.panel()) { rise }
            val panelOut = fadeOut(androidx.compose.animation.core.tween(150))
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay !in setOf(Overlay.NONE, Overlay.BRIGHTNESS) + ON_MAP + STATUS_POPUPS,
                enter = fadeIn(TMotion.panel()), exit = panelOut,
            ) { Box(Modifier.fillMaxSize().background(T.colors.scrim)) }
            // Tap anywhere outside an open panel to close it (that tap does nothing else).
            if (overlay != Overlay.NONE && overlay !in ON_MAP) {
                // Typing in the search card: the first tap outside only puts the keyboard away (and the cursor);
                // the next one closes the card.
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                val imeOpen = androidx.compose.runtime.rememberUpdatedState(WindowInsets.isImeVisible)
                val current = androidx.compose.runtime.rememberUpdatedState(overlay)
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    detectTapGestures {
                        if (current.value == Overlay.SEARCH && imeOpen.value) { focusManager.clearFocus(); keyboard?.hide() }
                        else overlay = Overlay.NONE
                    }
                })
            }

            // Status popups (notifications, weather) open
            // in the middle of the map, below the status bar (from full screen, split view first). Like Settings,
            // the car panel glides over them when it opens to full screen.
            val popupAreaW = maxWidth * (1 - SPLIT_FRACTION)
            Box(Modifier.fillMaxSize().underPanel(panelEdge)) {
            Box(
                Modifier.align(Alignment.TopEnd)
                    .width(popupAreaW).fillMaxHeight().padding(top = STATUS_H),
            ) {
            val centred = Modifier.align(Alignment.Center).padding(8.dp)
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay == Overlay.NOTIFICATIONS,
                enter = panelIn, exit = panelOut,
                modifier = centred,
            ) {
                NotificationsPopup(state, actions, onClose = { overlay = Overlay.NONE })
            }
            val closeStatus = { overlay = Overlay.NONE }
            androidx.compose.animation.AnimatedVisibility(
                overlay == Overlay.WEATHER,
                centred,
                enter = panelIn, exit = panelOut,
            ) {
                WeatherPopup(state, onClose = closeStatus)
            }
            }
            }
            // brightness slider, above the dock's sun (left of the dock, like Tesla's driver temperature)
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay == Overlay.BRIGHTNESS,
                enter = panelIn, exit = panelOut,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 8.dp),
            ) {
                BrightnessPopup(state, actions)
            }

            // overlays inside the body area
            // Settings and the music player belong to the map side: drawn only past the car panel's edge, so the
            // panel glides over them on its way to full screen (they stay on top for taps).
            val mapSideW = maxWidth * (1 - SPLIT_FRACTION)
            val bodyH = maxHeight - STATUS_H
            Box(Modifier.fillMaxSize().underPanel(panelEdge)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay == Overlay.SETTINGS,
                enter = panelIn, exit = panelOut,
                // On the map side (left when the car panel is on the right).
                modifier = Modifier.align(Alignment.BottomEnd),
            ) {
                com.nexusui.launcher.ui.settings.SettingsScreen(
                    state, actions, onClose = { overlay = Overlay.NONE }, initial = settingsStart,
                    modifier = Modifier.width(mapSideW).height(bodyH),
                )
            }
            // The music player over the map (opened from the music card or the quick tray).
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay == Overlay.MUSIC,
                enter = panelIn, exit = panelOut,
                modifier = Modifier.align(Alignment.BottomEnd),
            ) {
                MusicPanel(state, actions, onClose = { overlay = Overlay.NONE }, modifier = Modifier.width(mapSideW).height(bodyH).padding(8.dp))
            }
            }
            val drawerW = maxWidth * 0.74f
            val drawerH = maxHeight * 0.8f - 44.dp
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay == Overlay.APPS,
                enter = panelIn, exit = panelOut,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
              // Tesla's Customize / Done button sits above the window, and moves with it when it's swiped down.
              val drawerSwipe = com.nexusui.launcher.ui.components.rememberSwipeToClose { overlay = Overlay.NONE }
              Column(drawerSwipe.modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                CustomizeButton(customising) { customising = !customising }
                Spacer(Modifier.height(8.dp))
                AppDrawer(
                    apps = state.apps,
                    pinned = state.settings.pinnedApps,
                    onLaunch = { overlay = Overlay.NONE; actions.launch(it) },
                    onTogglePin = { app ->
                        val wasPinned = app.key in state.settings.pinnedApps
                        actions.togglePin(app)
                        toast = if (wasPinned) "${app.label} removed from dock" else "${app.label} pinned to dock"
                    },
                    onClose = { overlay = Overlay.NONE },
                    onAppInfo = { overlay = Overlay.NONE; actions.appInfo(it) },
                    onUninstall = actions::uninstallApp,
                    tray = QuickAction.fromNames(state.settings.quickTray),
                    onTrayChange = { list -> actions.setQuickTray(list.map { it.name }) },
                    onTray = { a ->
                        overlay = Overlay.NONE
                        when (a) {
                            QuickAction.NAVIGATE -> actions.openNavApp()
                            QuickAction.HOME -> actions.navigateHome()
                            QuickAction.WORK -> actions.navigateWork()
                            QuickAction.FUEL -> actions.findFuel()
                            // The music panel and Settings open on the map side (split view).
                            QuickAction.MUSIC -> openOnMap(Overlay.MUSIC)
                            QuickAction.VOICE -> actions.voiceCommand()
                            QuickAction.CAR -> actions.openCarSettings()
                            QuickAction.SETTINGS -> {
                                settingsStart = com.nexusui.launcher.ui.settings.Section.DISPLAY
                                openOnMap(Overlay.SETTINGS)
                            }
                            QuickAction.NOTIFICATIONS -> openOnMap(Overlay.NOTIFICATIONS)
                            QuickAction.ANDROID -> actions.openAndroidSettings()
                            // Settings, on the Wi-Fi, Bluetooth or Mobile network page.
                            QuickAction.WIFI -> { settingsStart = com.nexusui.launcher.ui.settings.Section.WIFI; openOnMap(Overlay.SETTINGS) }
                            QuickAction.BLUETOOTH -> { settingsStart = com.nexusui.launcher.ui.settings.Section.BLUETOOTH; openOnMap(Overlay.SETTINGS) }
                            QuickAction.SIGNAL -> { settingsStart = com.nexusui.launcher.ui.settings.Section.MOBILE; openOnMap(Overlay.SETTINGS) }
                        }
                    },
                    modifier = Modifier.width(drawerW).height(drawerH).padding(bottom = 8.dp),
                    customise = customising, onCustomise = { customising = it },
                    drag = appDrag,
                    onPin = { app, i -> actions.pinAt(app.key, if (i == Int.MAX_VALUE) state.settings.pinnedApps.size else i) },
                    swipeToClose = drawerSwipe,
                )
              }
            }
            // destination search, over the map
            // (a floating card on the map's free side, away from its buttons, like the prototype)
            val searchW = maxWidth * (1 - SPLIT_FRACTION)
            val searchMaxH = maxHeight - STATUS_H - 16.dp
            // Under the car panel too, like Settings.
            Box(Modifier.fillMaxSize().underPanel(panelEdge)) {
            androidx.compose.animation.AnimatedVisibility(
                visible = overlay == Overlay.SEARCH,
                enter = navEnter(), exit = navExit(),
                modifier = Modifier.align(Alignment.TopEnd).padding(top = STATUS_H + 4.dp),
            ) {
                Box(Modifier.width(searchW).padding(horizontal = 12.dp)) {
                    SearchPanel(
                        state, actions, onClose = { overlay = Overlay.NONE },
                        modifier = Modifier.align(Alignment.TopStart).heightIn(max = searchMaxH),
                    )
                }
            }
            }
            // Calls sit above everything else in the body.
            androidx.compose.animation.AnimatedVisibility(
                visible = state.call != null,
                enter = fadeIn(TMotion.enter()), exit = fadeOut(TMotion.std()),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            ) {
                // Keep showing the last call while fading out.
                val last = remember { arrayOfNulls<CallUi>(1) }
                if (state.call != null) last[0] = state.call
                last[0]?.let { CallCard(it, actions) }
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showUpdateToast(state.update, state.updateDismissedCode) && overlay == Overlay.NONE && state.call == null,
                enter = fadeIn(TMotion.std()), exit = fadeOut(TMotion.std()),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
            ) {
                UpdateToast(state.update, actions)
            }
            // Settings → Service → Show frame rate.
            if (state.settings.developerMode && state.settings.showFps) FpsBadge(Modifier.align(Alignment.TopCenter).padding(top = 56.dp))
            androidx.compose.animation.AnimatedVisibility(
                visible = toast != null, enter = fadeIn(TMotion.std()), exit = fadeOut(TMotion.std()),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            ) {
                Box(Modifier.background(Palette.CarbonDark, TShapes.button).padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(toast ?: "", style = TType.label, color = androidx.compose.ui.graphics.Color.White)
                }
            }
        }
        Dock(
            state, actions,
            overlay = overlay,
            // Settings and the dock's Music panel open in split view: from full screen, glide back first.
            onOpenSettings = {
                settingsStart = com.nexusui.launcher.ui.settings.Section.DISPLAY
                if (!mapVisible) openOnMap(Overlay.SETTINGS) else toggle(Overlay.SETTINGS)
            },
            onToggleApps = { toggle(Overlay.APPS) },
            onOpenBrightness = { toggle(Overlay.BRIGHTNESS) },
            onLaunch = { app: AppEntry -> overlay = Overlay.NONE; actions.launch(app) },
            onTogglePin = { app ->
                val wasPinned = app.key in state.settings.pinnedApps
                actions.togglePin(app)
                toast = if (wasPinned) "${app.label} removed from dock" else "${app.label} pinned to dock"
            },
            modifier = Modifier.fillMaxWidth().height(DOCK_H),
            customising = customising && overlay == Overlay.APPS,
            drag = appDrag,
            onReorder = actions::movePin,
        )
    }
    // The app being dragged from the app window, under the finger.
    appDrag.app?.let { app ->
        com.nexusui.launcher.ui.components.AppIcon(
            app,
            Modifier.offset { IntOffset((appDrag.pos.x - 30.dp.toPx()).roundToInt(), (appDrag.pos.y - 30.dp.toPx()).roundToInt()) }
                .size(60.dp).then(androidx.compose.ui.Modifier.graphicsLayer { alpha = 0.92f; scaleX = 1.1f; scaleY = 1.1f }),
        )
    }
    }
    }
}

/**
 * When the map comes back, it fades in from the canvas colour. A cover drawn above the map is
 * faded out, because the map renders in its own surface and ignores alpha on itself.
 */
@Composable
private fun MapReveal(modifier: Modifier, content: @Composable () -> Unit) {
    // Previews/screenshots show the map straight away (they capture the first frame).
    val cover = remember { androidx.compose.animation.core.Animatable(1f) }
    if (LocalInspectionMode.current) { Box(modifier) { content() }; return }
    // Trails the car panel's edge, like the prototype's delayed map resize.
    // Low-performance mode: no lag (the panel edge jumps), just the short fade.
    val lag = if (com.nexusui.launcher.ui.theme.LocalLowPerf.current) 0 else TMotion.MAP_LAG_MS
    LaunchedEffect(Unit) { cover.animateTo(0f, androidx.compose.animation.core.tween(TMotion.ENTER_MS, delayMillis = lag, easing = TMotion.EaseOut)) }
    Box(modifier) {
        content()
        if (cover.value > 0f) Box(Modifier.fillMaxSize().background(T.colors.appBg.copy(alpha = cover.value)))
    }
}

/**
 * A soft shadow behind every icon and letter drawn inside, so the status bar stays readable over the map and
 * the 3D scene: dark at night, a light halo in the day theme. Blurred on Android 12+; before that, a ring of
 * faint offset copies gives a similar soft edge. (Not in previews and screenshot tests.)
 */
@Composable
private fun Modifier.statusShadow(): Modifier {
    if (androidx.compose.ui.platform.LocalInspectionMode.current) return this
    val color = if (T.colors.isDark) androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.85f) else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f)
    val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
    return drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        layer.colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(color)
        // Wide and dense enough to hold over the mini-map's labels: a 3.5 dp blur drawn twice.
        val r = 3.5.dp.toPx()
        val down = 1.dp.toPx()
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            layer.renderEffect = androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Decal)
            translate(top = down) { drawLayer(layer); drawLayer(layer) }
        } else {
            layer.alpha = 0.3f
            for (ring in listOf(0.45f, 0.9f)) for (i in 0 until 8) {
                val a = i * Math.PI / 4
                translate(left = (kotlin.math.cos(a) * r * ring).toFloat(), top = (kotlin.math.sin(a) * r * ring).toFloat() + down) {
                    drawLayer(layer)
                }
            }
        }
        drawContent()
    }
}

/** Status bar text: a bit larger than buttons, readable at arm's length on a 9–10" screen. */
private val STATUS_TEXT = TType.button.copy(fontSize = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(20f, androidx.compose.ui.unit.TextUnitType.Sp))

/** Full-width status row floating over the stage and map: link status · date · time. */
@Composable
private fun StatusBar(
    state: HomeUiState,
    modifier: Modifier,
    onObdClick: () -> Unit = {},
    onFuelClick: () -> Unit = {},
    onBellClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
    onStatusClick: (Overlay) -> Unit = {},
    /** Reports where each tappable status item is drawn (window coordinates). */
    onAnchor: (Overlay, androidx.compose.ui.geometry.Rect) -> Unit = { _, _ -> },
    /** The car panel's edge as a fraction of the width (1 = full screen), read while it moves. */
    panelEdge: () -> Float = { 1f },
) {
    val time = state.now.format(DateTimeFormatter.ofPattern(if (is24h()) "HH:mm" else "h:mm a", Locale.US))
    // Only the connection status, so engine readings don't redraw the status bar.
    val obdStatus by remember(state.live) { androidx.compose.runtime.derivedStateOf { state.obd.status } }
    BoxWithConstraints(modifier.statusShadow()) {
        val obdShown = com.nexusui.launcher.obd.ObdDisplay.show(obdStatus)
        val fuelPct by remember(state.live) { androidx.compose.runtime.derivedStateOf { if (com.nexusui.launcher.obd.ObdDisplay.show(state.obd.status)) state.obd.data.fuelPct else null } }
        val rangeKm by remember(state.live) { androidx.compose.runtime.derivedStateOf { state.fuel.rangeKm } }
        val fuelEstimated by remember(state.live) { androidx.compose.runtime.derivedStateOf { state.obd.data.fuelEstimated } }
        val weather = @Composable {
            state.weather?.let { w ->
                val f = state.settings.tempUnit == com.nexusui.launcher.data.TempUnit.F
                val t = if (f) w.tempC * 9 / 5 + 32 else w.tempC
                // Tap for the weather popup (details and the next hours).
                Row(
                    Modifier.onGloballyPositioned { onAnchor(Overlay.WEATHER, it.boundsInRoot()) }
                        .pressable { onStatusClick(Overlay.WEATHER) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WeatherIcon(w.kind, w.isDay, Modifier.size(24.dp), w.kind.name.lowercase().replace('_', ' '))
                    Spacer(Modifier.width(8.dp))
                    Text("${Math.round(t)} °${if (f) "F" else "C"}", style = STATUS_TEXT, color = T.colors.text)
                }
            }
        }
        val pad = 20.dp
        val splitPanelW = maxWidth * SPLIT_FRACTION
        val s = state.settings
        // Six parts, placed from the panel's edge as it moves (placement only, nothing recomposes):
        //  - the speed's source (OBD state, e.g. "OBD demo", or "GPS") at the car panel's outer end;
        //  - the fuel left: by the divider in split view (like Tesla's battery), next to the source in full screen,
        //    fading between the two rather than gliding;
        //  - the profile, always at the centre of the screen (full screen and split view), with the bell to its
        //    left and Wi-Fi · Bluetooth · hotspot · signal to its right;
        //  - time, date and weather: in split view just past the icons (right of Wi-Fi · Bluetooth…, or left of the
        //    bell with the car on the right), gliding to the right end as the panel opens to full screen.
        androidx.compose.ui.layout.Layout(
            contents = listOf(
                { ObdBadge(obdStatus, Modifier.pressable(onClick = onObdClick), gps = !obdShown) },
                { fuelPct?.let { pct -> FuelStatus(pct, rangeKm, s.fuelAsRange, s.speedUnit == com.nexusui.launcher.data.SpeedUnit.MPH, fuelEstimated, onFuelClick) } },
                { StatusBell(state, onBellClick, onAnchor) },
                { ProfileChip(state, onProfileClick) },
                { Connectivity(state) },
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (s.showTime) {
                            Text(time, style = STATUS_TEXT, color = T.colors.text)
                            Spacer(Modifier.width(12.dp))
                        }
                        if (s.showDate) {
                            Text(state.now.format(DateTimeFormatter.ofPattern(s.dateFormat.pattern, Locale.getDefault())), style = STATUS_TEXT, color = T.colors.muted)
                            Spacer(Modifier.width(20.dp))
                        }
                        weather()
                    }
                },
            ),
            modifier = Modifier.fillMaxSize(),
        ) { slots, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val padPx = pad.roundToPx(); val gapPx = 8.dp.roundToPx(); val fuelGapPx = 16.dp.roundToPx()
            val fuel = slots[1].firstOrNull()?.measure(loose)
            val fuelW = fuel?.width ?: 0
            // The source shares split view's panel with the fuel: cut it short rather than overlap.
            val badgeMax = (splitPanelW.roundToPx() - fuelW - padPx * 2 - 12.dp.roundToPx()).coerceAtLeast(0)
            val badge = slots[0].firstOrNull()?.measure(loose.copy(maxWidth = badgeMax))
            val bell = slots[2].firstOrNull()?.measure(loose)
            val profile = slots[3].firstOrNull()?.measure(loose)
            val links = slots[4].firstOrNull()?.measure(loose)
            val clock = slots[5].firstOrNull()?.measure(loose)
            val w = constraints.maxWidth; val h = constraints.maxHeight
            layout(w, h) {
                val e = panelEdge().coerceIn(0f, 1f)
                val p = ((e - SPLIT_FRACTION) / (1f - SPLIT_FRACTION)).coerceIn(0f, 1f)
                fun mix(split: Float, full: Float) = (split + (full - split) * p).roundToInt()
                fun androidx.compose.ui.layout.Placeable.at(x: Int) = placeRelative(x, (h - this.height) / 2)
                val badgeW = badge?.width ?: 0
                val profileW = profile?.width ?: 0
                val profileX = (w - profileW) / 2
                profile?.at(profileX)
                val bellX = profileX - gapPx - (bell?.width ?: 0)
                bell?.at(bellX)
                val linksX = profileX + profileW + gapPx
                links?.at(linksX)
                val clockW = clock?.width ?: 0
                val clockGapPx = 24.dp.roundToPx()
                val clockFull = (w - padPx - clockW).toFloat()
                val fuelFull = padPx + badgeW + (if (fuel != null) fuelGapPx else 0)
                // The fuel doesn't glide: it fades out by split view's divider and fades in at full screen's spot.
                val splitDivider = w * SPLIT_FRACTION
                val fuelSplit = (splitDivider - padPx - fuelW).roundToInt()
                fuel?.placeRelativeWithLayer(if (p < 0.5f) fuelSplit else fuelFull, (h - fuel.height) / 2) {
                    alpha = kotlin.math.abs(1f - 2f * p)
                }
                badge?.at(padPx)
                // Beside the icons, but never past the right end (many icons).
                val clockSplit = minOf(linksX + (links?.width ?: 0) + clockGapPx, clockFull.roundToInt()).toFloat()
                clock?.at(mix(clockSplit, clockFull))
            }
        }
    }
}

/**
 * Fuel left, where Tesla shows its battery: pump, slim level bar and "62%" or "335 km" (tap to switch,
 * like Tesla's range / percent choice). Amber when low. Range needs a few minutes of driving first.
 */
@Composable
private fun FuelStatus(pct: Int, rangeKm: Int?, asRange: Boolean, mph: Boolean, estimated: Boolean, onClick: () -> Unit) {
    val level by androidx.compose.animation.core.animateFloatAsState(pct.coerceIn(0, 100) / 100f, TMotion.live(), label = "fuel")
    val low = pct < com.nexusui.launcher.obd.FuelMath.LOW_FUEL_PCT
    val amber = com.nexusui.launcher.ui.theme.Tesla.Amber
    val tint = if (low) amber else T.colors.text
    val text = if (asRange && rangeKm != null) (if (mph) "${Math.round(rangeKm * 0.621371)} mi" else "$rangeKm km") else "$pct%"
    // "~" marks NexusUI's estimate (the car doesn't report the tank level).
    val shown = if (estimated) "~$text" else text
    Row(Modifier.height(40.dp).pressable(onClick = onClick).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.LocalGasStation, "Fuel", tint = if (low) amber else T.colors.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.width(34.dp).height(14.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(T.colors.secondary.copy(alpha = 0.3f)).padding(2.dp)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(level).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(tint))
        }
        Spacer(Modifier.width(8.dp))
        Text(shown, style = STATUS_TEXT, color = tint, maxLines = 1)
    }
}

/** The notification bell with its dot, left of the profile, while there's something to read. */
@Composable
private fun StatusBell(state: HomeUiState, onClick: () -> Unit, onAnchor: (Overlay, androidx.compose.ui.geometry.Rect) -> Unit) {
    if (state.inbox.isEmpty()) return
    Box(Modifier.size(40.dp).onGloballyPositioned { onAnchor(Overlay.NOTIFICATIONS, it.boundsInRoot()) }.pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(com.nexusui.launcher.ui.components.TIcons.Bell, "Notifications", tint = T.colors.text, modifier = Modifier.size(24.dp))
        Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp).size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(T.colors.accent))
    }
}

/** The profile (Tesla's driver profile) at the status bar's centre: avatar and name; tap for Settings → Profile. */
@Composable
private fun ProfileChip(state: HomeUiState, onClick: () -> Unit) {
    val name = Profile.displayName(state.settings)
    Row(
        Modifier.height(40.dp).pressable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProfileAvatar(state.settings, 24.dp)
        if (name != null) {
            Spacer(Modifier.width(8.dp))
            Text(name, style = STATUS_TEXT, color = T.colors.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.sizeIn(maxWidth = 160.dp))
        }
    }
}


/**
 * The status icons right of the profile: Wi-Fi · Bluetooth · hotspot · mobile signal, for show only (their pages
 * are in Settings, from the icons in its header). Each shows only while it applies (Wi-Fi, Bluetooth and hotspot
 * while on; the signal with a SIM).
 */
@Composable
private fun Connectivity(state: HomeUiState) {
    // Each item sits in a 40 dp slot, 8 dp apart: the icons end up 24 dp apart.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val w = state.wifi
        if (w.enabled) {
            val icon = if (!w.connected) com.nexusui.launcher.ui.components.TIcons.wifi(0)
            else com.nexusui.launcher.ui.components.TIcons.wifi(w.level.coerceIn(1, 4).let { if (it >= 3) 3 else it })
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(icon, if (w.connected) "Wi-Fi connected" else "Wi-Fi not connected",
                    tint = if (w.connected) T.colors.text else T.colors.muted, modifier = Modifier.size(24.dp))
            }
        }
        if (state.bluetooth != BtStatus.OFF) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                val connected = state.bluetooth == BtStatus.CONNECTED
                Icon(com.nexusui.launcher.ui.components.TIcons.Bluetooth, if (connected) "Bluetooth connected" else "Bluetooth on",
                    tint = if (connected) T.colors.text else T.colors.muted, modifier = Modifier.size(24.dp))
            }
        }
        if (w.hotspot) {
            Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                Icon(com.nexusui.launcher.ui.components.TIcons.Hotspot, "Hotspot on", tint = T.colors.text, modifier = Modifier.size(24.dp))
            }
        }
        // mobile signal (only with a SIM): type label + four bars
        state.cell?.let { c ->
            Row(Modifier.height(40.dp).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
                c.type?.let { Text(it, style = TType.label, color = T.colors.text, modifier = Modifier.padding(end = 1.dp)) }
                Box(Modifier.size(24.dp)) {
                    Icon(com.nexusui.launcher.ui.components.TIcons.signalBars(c.level, false), null, tint = T.colors.muted, modifier = Modifier.size(24.dp))
                    Icon(com.nexusui.launcher.ui.components.TIcons.signalBars(c.level, true), "Mobile signal ${c.level} of 4", tint = T.colors.text, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

/** Screen brightness for the current time of day (day level / night level). */
@Composable
private fun BrightnessPopup(state: HomeUiState, actions: HomeActions) {
    var value by remember(state.brightness) { mutableStateOf(state.brightness.toFloat()) }
    Column(Modifier.width(360.dp).clip(TShapes.surface).background(androidx.compose.ui.graphics.Color(0xFF22252B)).blockTouches().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Brightness", style = TType.button, color = androidx.compose.ui.graphics.Color.White)
            Spacer(Modifier.width(8.dp))
            Text(if (state.brightnessNight) "Night level" else "Day level", style = TType.label, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f))
            Spacer(Modifier.weight(1f))
            Text("${value.toInt()}%", style = TType.button, color = androidx.compose.ui.graphics.Color.White)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.BrightnessLow, null, tint = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f), modifier = Modifier.size(20.dp))
            com.nexusui.launcher.ui.components.ThinSlider(
                value, { value = it; actions.setBrightness(it.toInt()) }, range = 1f..100f, enabled = state.brightnessAllowed,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Icon(Icons.Rounded.BrightnessHigh, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(22.dp))
        }
        if (!state.brightnessAllowed) {
            Row(
                Modifier.fillMaxWidth().clip(TShapes.button).background(com.nexusui.launcher.ui.theme.Tesla.Blue).pressable(onClick = actions::requestBrightnessPermission).padding(8.dp),
                horizontalArrangement = Arrangement.Center,
            ) { Text("Allow NexusUI to change brightness", style = TType.button, color = androidx.compose.ui.graphics.Color.White) }
        } else {
            Text(
                if (state.brightnessNight) "Used from sunset to sunrise. The day level comes back in the morning." else "Used during the day. Set a separate level after sunset.",
                style = TType.caption, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f),
            )
        }
    }
}

/**
 * Draws only on the map side of the car panel's moving edge ([panelEdge]: the panel's width as a fraction, read
 * while it glides), so map-side overlays look as if they slide under the panel. Taps are unaffected.
 */
private fun Modifier.underPanel(panelEdge: () -> Float): Modifier = drawWithContent {
    val divider = size.width * panelEdge().coerceIn(0f, 1f)
    clipRect(left = divider, right = size.width) { this@drawWithContent.drawContent() }
}

/** Settings → Display → Time format, provided by [HomeScreen]. */
val LocalTimeFormat = androidx.compose.runtime.staticCompositionLocalOf { com.nexusui.launcher.data.TimeFormat.SYSTEM }

/** 24-hour times: as set in Settings → Display, or Android's own choice on Auto. */
@Composable
fun is24h(): Boolean {
    val ctx = LocalContext.current
    return when (LocalTimeFormat.current) {
        com.nexusui.launcher.data.TimeFormat.H12 -> false
        com.nexusui.launcher.data.TimeFormat.H24 -> true
        com.nexusui.launcher.data.TimeFormat.SYSTEM -> if (LocalInspectionMode.current) false else android.text.format.DateFormat.is24HourFormat(ctx)
    }
}

