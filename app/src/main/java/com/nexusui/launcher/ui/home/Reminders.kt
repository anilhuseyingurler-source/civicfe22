package com.nexusui.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.nexusui.launcher.system.MaintenanceMath
import com.nexusui.launcher.system.ServiceDue
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import com.nexusui.launcher.ui.theme.Tesla

/**
 * Reminders at the music card's upper left: a warning sign while a service item is due soon or overdue (unless put
 * off with Later until the next car start). White normally; amber with an item overdue. Tap it for the details.
 */
@Composable
fun Reminders(state: HomeUiState, actions: HomeActions, modifier: Modifier = Modifier) {
    val s = state.settings
    val service = state.serviceDue.filter { it.soon && it.item !in state.serviceSnoozed }
    if (service.isEmpty()) return
    val urgent = service.any { it.overdue }
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Box(
            Modifier.size(40.dp).clip(CircleShape)
                .background(if (urgent) Tesla.Amber.copy(alpha = 0.18f) else Color.Transparent)
                .pressable { open = !open },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Warning, "Reminders", tint = if (urgent) Tesla.Amber else T.colors.text, modifier = Modifier.size(24.dp))
        }
        if (open) {
            Popup(
                popupPositionProvider = AboveAnchor,
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                WarningCard(service, actions)
            }
        }
    }
}

/** Opens above the icon, its left edge on the icon's, kept on screen. */
private object AboveAnchor : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val gap = 8
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val above = anchorBounds.top - popupContentSize.height - gap
        val y = if (above >= 0) above else anchorBounds.bottom + gap
        return IntOffset(x, y)
    }
}

private val White = Color.White
private val Dim = Color.White.copy(alpha = 0.6f)

@Composable
private fun WarningCard(service: List<ServiceDue>, actions: HomeActions) {
    // 80 % opaque, like the status bar's popups.
    Column(Modifier.width(340.dp).clip(TShapes.surface).background(Color(0xFF22252B).copy(alpha = 0.8f)).padding(horizontal = 16.dp, vertical = 12.dp)) {
        if (service.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Build, null, tint = if (service.any { it.overdue }) Tesla.Amber else White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Maintenance", style = TType.button, color = White)
            }
            service.forEach { due -> ServiceRow(due, actions) }
        }
    }
}

/** One item due: its name and how soon (amber when overdue), Later (until the next start) and Done today. */
@Composable
private fun ServiceRow(due: ServiceDue, actions: HomeActions) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(due.item.label, style = TType.body, color = White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(MaintenanceMath.text(due), style = TType.label, color = if (due.overdue) Tesla.Amber else Dim, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Later", kind = ButtonKind.GREY, height = 34.dp) { actions.snoozeService(due.item) }
            PillButton("Done", kind = ButtonKind.PRIMARY, height = 34.dp) { actions.markServiceDone(due.item) }
        }
    }
}
