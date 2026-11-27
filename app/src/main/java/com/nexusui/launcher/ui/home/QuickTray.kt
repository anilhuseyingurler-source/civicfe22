package com.nexusui.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.ui.components.TIcons
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType

/** Shortcuts to NexusUI's own screens for the quick tray above the app grid (Tesla's app launcher row). */
enum class QuickAction(val label: String) {
    NAVIGATE("Navigate"),
    HOME("Home"),
    WORK("Work"),
    FUEL("Find fuel"),
    MUSIC("Music"),
    VOICE("Voice"),
    CAR("Car"),
    SETTINGS("Settings"),
    NOTIFICATIONS("Notifications"),
    ANDROID("Android settings"),
    // The status bar's popups: networks, devices and the mobile signal.
    WIFI("Wi-Fi"),
    BLUETOOTH("Bluetooth"),
    SIGNAL("Signal");

    val icon: ImageVector get() = when (this) {
        NAVIGATE -> TIcons.Navigate
        HOME -> TIcons.Home
        WORK -> TIcons.Work
        FUEL -> TIcons.FuelPump
        MUSIC -> TIcons.Music
        VOICE -> Icons.Rounded.Mic
        CAR -> TIcons.Wrench
        SETTINGS -> TIcons.Gear
        NOTIFICATIONS -> TIcons.Bell
        ANDROID -> Icons.Rounded.Android
        WIFI -> TIcons.wifi(3)
        BLUETOOTH -> TIcons.Bluetooth
        SIGNAL -> TIcons.signalBars(4, true)
    }

    companion object {
        /** The tray holds at most this many shortcuts. */
        const val MAX = 6

        val DEFAULT = listOf(NAVIGATE, HOME, WORK, FUEL, MUSIC, SETTINGS)

        /** The saved tray (unknown names skipped, the first [MAX] kept), or the default set when nothing was saved. */
        fun fromNames(names: List<String>?): List<QuickAction> =
            names?.mapNotNull { n -> entries.firstOrNull { it.name == n } }?.distinct()?.take(MAX) ?: DEFAULT
    }
}

/** The kit's top row: plain icons with their names on the window, no tiles. */
private val TILE_BG = Color.Transparent
private val TILE_FG = Color.White
private val TILE_MUTED = Color.White.copy(alpha = 0.5f)

/**
 * The quick tray: a row of shortcut tiles. In [editing] mode every shortcut is shown; the ones in the tray
 * carry a minus badge, the rest are dimmed with a plus, and a tap adds or removes one (added ones go last).
 */
@Composable
fun QuickTrayRow(
    tray: List<QuickAction>,
    editing: Boolean,
    onAction: (QuickAction) -> Unit,
    onChange: (List<QuickAction>) -> Unit,
    modifier: Modifier = Modifier,
    /** Long-press on a shortcut: start adding or removing shortcuts. */
    onLongPress: () -> Unit = {},
) {
    val shown = if (editing) tray + QuickAction.entries.filter { it !in tray } else tray
    val full = tray.size >= QuickAction.MAX
    // Centred in the window (scrolls sideways while editing, when every shortcut is shown).
    Box(modifier, contentAlignment = Alignment.Center) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shown.isEmpty()) {
            Text("No shortcuts", style = TType.label, color = TILE_MUTED, modifier = Modifier.padding(vertical = 24.dp))
        }
        shown.forEach { a ->
            val inTray = a in tray
            // With the tray full, the others can't be added until one is removed.
            val addable = inTray || !full
            QuickTile(
                a, badge = if (!editing) null else inTray,
                modifier = Modifier.alpha(if (editing && !inTray) (if (addable) 0.45f else 0.2f) else 1f),
                onLongClick = onLongPress,
            ) {
                if (!editing) onAction(a) else if (inTray) onChange(tray - a) else if (addable) onChange(tray + a)
            }
        }
    }
    }
}

@Composable
private fun QuickTile(a: QuickAction, badge: Boolean?, modifier: Modifier = Modifier, onLongClick: () -> Unit = {}, onClick: () -> Unit) {
    Box(modifier) {
        Column(
            Modifier.width(104.dp).clip(TShapes.surface).background(TILE_BG).pressable(onLongClick = onLongClick, onClick = onClick).padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(a.icon, null, tint = TILE_FG, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                a.label, style = TType.label, color = TILE_FG, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        if (badge != null) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape)
                    .background(if (badge) com.nexusui.launcher.ui.theme.Tesla.Red else T.colors.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (badge) Icons.Rounded.Remove else Icons.Rounded.Add,
                    if (badge) "Remove ${a.label}" else "Add ${a.label}", tint = Color.White, modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
