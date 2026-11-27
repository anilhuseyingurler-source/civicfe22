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
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType

/**
 * Fill-up entry for the tank estimate (cars that don't report the tank level): "Filled to full", or the litres
 * added, typed on a keypad (no system keyboard in the car).
 */
@Composable
internal fun FillUpDialog(state: HomeUiState, actions: HomeActions, onClose: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    val litres = typed.toDoubleOrNull()?.takeIf { it > 0 }
    val tankL = state.settings.tankL
    val before = state.fuel.tankLitres
    Dialog(onDismissRequest = onClose) {
        Row(
            Modifier.clip(TShapes.surface).background(T.colors.panel).padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Filled up", style = TType.title, color = T.colors.text)
                Text(
                    (if (before == null) "Your car doesn't report the tank level, so NexusUI estimates it from the fuel burned since you last filled up."
                    else "Before this fill-up: about %.0f L of %d L.".format(before, tankL)) +
                        " Fuel burned while the adapter is off isn't counted.",
                    style = TType.label, color = T.colors.muted,
                )
                PillButton("Filled to full", kind = ButtonKind.PRIMARY, modifier = Modifier.fillMaxWidth(), onClick = { actions.filledUp(null); onClose() })
                Spacer(Modifier.weight(1f, fill = false))
                PillButton("Cancel", modifier = Modifier.fillMaxWidth(), onClick = onClose)
            }
            Column(Modifier.width(216.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Or litres added", style = TType.button, color = T.colors.text)
                Box(
                    Modifier.fillMaxWidth().height(48.dp).clip(TShapes.inner).background(T.colors.card).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) { Text(if (typed.isEmpty()) "0 L" else "$typed L", style = TType.title, color = if (typed.isEmpty()) T.colors.muted else T.colors.text) }
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "⌫")).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { k ->
                            Box(
                                Modifier.width(66.dp).height(44.dp).clip(TShapes.button).background(T.colors.card).pressable {
                                    typed = keypad(typed, k)
                                },
                                contentAlignment = Alignment.Center,
                            ) { Text(k, style = TType.button, color = T.colors.text) }
                        }
                    }
                }
                PillButton(
                    litres?.let { "Add %s L".format(typed) } ?: "Add litres",
                    kind = if (litres != null) ButtonKind.PRIMARY else ButtonKind.GREY,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (litres != null) { actions.filledUp(litres); onClose() } },
                )
            }
        }
    }
}

/** One keypad press on the litres typed so far: at most 3 digits and one decimal. */
internal fun keypad(typed: String, key: String): String = when (key) {
    "⌫" -> typed.dropLast(1)
    "." -> if ('.' in typed) typed else (typed.ifEmpty { "0" } + ".")
    else -> {
        val next = typed + key
        val (whole, frac) = next.split('.').let { it[0] to it.getOrNull(1) }
        if (whole.length > 3 || (frac?.length ?: 0) > 1) typed else next.trimStart('0').let { if (it.isEmpty() || it.startsWith(".")) "0$it" else it }
    }
}
