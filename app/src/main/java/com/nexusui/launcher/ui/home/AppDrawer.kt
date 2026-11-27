package com.nexusui.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import com.nexusui.launcher.launcher.AppEntry
import com.nexusui.launcher.ui.components.IconButtonT
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import com.nexusui.launcher.ui.components.blockTouches

/** Tesla kit's quick actions window: near-black above the dock, in both themes. */
private val POP_BG = androidx.compose.ui.graphics.Color(0xF70A0A0A)
private val POP_FIELD = androidx.compose.ui.graphics.Color(0xFF262626)
private val POP_FG = androidx.compose.ui.graphics.Color.White
private val POP_MUTED = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f)

/**
 * Tesla's app window: your shortcuts on top, then every app. Tap an app to open it. Hold one to start Customize
 * ([customise]) and drag it down into the dock's My Apps; while customising, a tap adds an app at the end of My Apps,
 * or opens a small menu (unpin, app info, uninstall) for one that's already there.
 */
@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    pinned: List<String>,
    onLaunch: (AppEntry) -> Unit,
    onTogglePin: (AppEntry) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onAppInfo: (AppEntry) -> Unit = {},
    onUninstall: (AppEntry) -> Unit = {},
    initialMenu: AppEntry? = null,
    tray: List<QuickAction> = QuickAction.DEFAULT,
    onTray: (QuickAction) -> Unit = {},
    onTrayChange: (List<QuickAction>) -> Unit = {},
    customise: Boolean = false,
    onCustomise: (Boolean) -> Unit = {},
    /** The drag to the dock (null in previews: no dragging there). */
    drag: AppDrag? = null,
    /** Pin [AppEntry] at a place in the dock (Int.MAX_VALUE: at the end). */
    onPin: (AppEntry, Int) -> Unit = { _, _ -> },
    /**
     * The swipe-down to close, when the caller moves more than the window with it (the Customize button above):
     * the caller then puts its modifier on both. Null: the window has its own.
     */
    swipeToClose: com.nexusui.launcher.ui.components.SwipeToClose? = null,
) {
    // Menu for one app (while customising): Unpin / App info / Uninstall.
    var menuFor by remember { mutableStateOf(initialMenu) }
    // Swipe it down by the handle on top to close it (or tap outside).
    val own = com.nexusui.launcher.ui.components.rememberSwipeToClose(onClose)
    val swipe = swipeToClose ?: own
    Box((if (swipeToClose == null) swipe.modifier else Modifier).then(modifier).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(POP_BG).blockTouches()) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 16.dp)) {
        swipe.Handle(POP_MUTED.copy(alpha = 0.35f))
        if (customise) Text(
            "Drag icons to My Apps to customize", style = TType.label, color = POP_FG.copy(alpha = 0.85f), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
        // Quick tray (the kit's top row): shortcuts to NexusUI's own screens; + / − badges while customising.
        Spacer(Modifier.height(4.dp))
        QuickTrayRow(tray, customise, onAction = onTray, onChange = onTrayChange, modifier = Modifier.fillMaxWidth(), onLongPress = { onCustomise(true) })
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(POP_FIELD))
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(100.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(apps, key = { it.key }) { app ->
                var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
                val lifted = drag?.app?.key == app.key
                Column(
                    Modifier.onGloballyPositioned { coords = it }
                        .alpha(if (lifted) 0.3f else 1f)
                        .clip(TShapes.surface).background(if (menuFor?.key == app.key) POP_FIELD else androidx.compose.ui.graphics.Color.Transparent)
                        .then(if (drag == null) Modifier else Modifier.pointerInput(app.key) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { o -> menuFor = null; onCustomise(true); coords?.let { drag.start(app, it, o) } },
                                onDrag = { change, by -> change.consume(); drag.move(by) },
                                onDragEnd = { drag.drop()?.let { (a, i) -> onPin(a, i) } },
                                onDragCancel = { drag.cancel() },
                            )
                        })
                        .pressable(onLongClick = if (drag == null) ({ onCustomise(true) }) else null) {
                            when {
                                menuFor != null -> menuFor = null
                                !customise -> onLaunch(app)
                                app.key in pinned -> menuFor = app
                                else -> onPin(app, Int.MAX_VALUE)
                            }
                        }
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box {
                        com.nexusui.launcher.ui.components.AppIcon(app, Modifier.size(52.dp))
                        if (app.key in pinned) {
                            Box(Modifier.align(Alignment.TopEnd).size(10.dp).clip(CircleShape).background(POP_FG))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        app.label, style = TType.label, color = POP_FG, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }
    menuFor?.let { app ->
        val pinnedNow = app.key in pinned
        Row(
            Modifier.align(Alignment.BottomCenter).padding(16.dp).clip(TShapes.surface).background(POP_FIELD).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            com.nexusui.launcher.ui.components.AppIcon(app, Modifier.size(36.dp))
            Text(app.label, style = TType.button, color = POP_FG, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
            Spacer(Modifier.width(8.dp))
            MenuButton(if (pinnedNow) "Unpin from dock" else "Pin to dock") { onTogglePin(app); menuFor = null }
            MenuButton("App info") { onAppInfo(app); menuFor = null }
            if (app.removable) MenuButton("Uninstall", danger = true) { onUninstall(app); menuFor = null }
            IconButtonT(Icons.Rounded.Close, "Close menu", size = 36.dp, iconSize = 18.dp, tint = POP_MUTED) { menuFor = null }
        }
    }
    }
}

/** The Customize / Done button above the app window (Tesla's dark pill). */
@Composable
fun CustomizeButton(customising: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.width(144.dp).height(36.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(POP_BG)
            .pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(if (customising) "Done" else "Customize", style = TType.button, color = POP_FG) }
}

@Composable
/** The kit's dark button (the drawer is always dark); Uninstall stays red. */
private fun MenuButton(label: String, danger: Boolean = false, onClick: () -> Unit) {
    if (!danger) com.nexusui.launcher.ui.components.PillButton(label, kind = com.nexusui.launcher.ui.components.ButtonKind.GREY, onClick = onClick)
    else Box(
        Modifier.height(40.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp)).background(com.nexusui.launcher.ui.theme.Tesla.Red)
            .pressable(onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = TType.button, color = androidx.compose.ui.graphics.Color.White) }
}
