package com.nexusui.launcher.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.home.CarFraming
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TType
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** The floor colour swatches: Default (the floor as designed) and a few colours. */
internal val FLOOR_SWATCHES = listOf(
    "Default" to CarFraming.DEFAULT_FLOOR,
    "Blue" to 0xFF3D6BFF.toInt(),
    "Teal" to 0xFF1FB5A8.toInt(),
    "Red" to 0xFFD93A3A.toInt(),
    "Purple" to 0xFF8E4FE0.toInt(),
    "Gold" to 0xFFD9A53A.toInt(),
)

/**
 * Settings → Car → Floor colour: the swatches and Custom; Custom opens a colour wheel (hue round, strength out from
 * the middle) and a brightness slider. Each change applies at once.
 */
@Composable
internal fun FloorColorPicker(selected: Int, onSelect: (Int) -> Unit) {
    val custom = FLOOR_SWATCHES.none { it.second == selected }
    var open by remember { mutableStateOf(custom) }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FLOOR_SWATCHES.forEach { (name, argb) ->
            Swatch(argb == selected, name) { open = false; onSelect(argb) }
        }
        CustomSwatch(if (custom) selected else null, custom || open) { open = !open }
    }
    if (open) ColorWheel(selected, onSelect, Modifier.padding(top = 12.dp), "Darker colours give a darker floor at night. By day the floor stays pale with a light tint.")
}

@Composable
private fun Swatch(sel: Boolean, name: String, onClick: () -> Unit) {
    val argb = FLOOR_SWATCHES.first { it.first == name }.second
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .then(if (sel) Modifier.border(2.dp, T.colors.text, CircleShape) else Modifier)
            .pressable(pressedScale = 0.92f, onClick = onClick).padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(Color(argb)).border(1.dp, T.colors.divider, CircleShape))
    }
}

/** "Custom": a rainbow ring, with the custom colour inside once one is picked ([color]); a tap opens the wheel. */
@Composable
internal fun CustomSwatch(color: Int?, ringed: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .then(if (ringed) Modifier.border(2.dp, T.colors.text, CircleShape) else Modifier)
            .pressable(pressedScale = 0.92f, onClick = onClick).padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.sweepGradient(HUES), radius = size.minDimension / 2)
            if (color != null) drawCircle(Color(color), radius = size.minDimension / 2 - 6.dp.toPx())
        }
    }
}

private val HUES = listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)

/** Hue (degrees), saturation and value of [argb]. */
internal fun toHsv(argb: Int): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) }

/**
 * The colour wheel: drag or tap on it to pick the hue (round the wheel) and how strong the colour is (out from the
 * grey middle); the slider beside it sets the brightness.
 */
@Composable
internal fun ColorWheel(argb: Int, onPick: (Int) -> Unit, modifier: Modifier, hint: String? = null) {
    val hsv = remember(argb) { toHsv(argb) }
    val current by rememberUpdatedState(hsv)
    val pick by rememberUpdatedState(onPick)
    fun pickAt(p: Offset, w: Float) {
        val r = w / 2
        val dx = p.x - r; val dy = p.y - r
        val hue = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360) % 360).toFloat()
        val sat = (hypot(dx, dy) / r).coerceIn(0f, 1f)
        pick(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, current[2].coerceAtLeast(0.15f))))
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(180.dp)
                .pointerInput(Unit) { detectTapGestures { pickAt(it, size.width.toFloat()) } }
                .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume(); pickAt(change.position, size.width.toFloat()) } },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = min(size.width, size.height) / 2
                // hue round the wheel (sweep starts at 3 o'clock, as atan2 does), white in the middle
                drawCircle(Brush.sweepGradient(HUES), r)
                drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), radius = r), r)
                drawCircle(Color.Black.copy(alpha = 1f - current[2]), r)
                // the pick
                val a = Math.toRadians(current[0].toDouble())
                val d = current[1] * r
                val c = Offset(r + (cos(a) * d).toFloat(), r + (sin(a) * d).toFloat())
                drawCircle(Color(argb), 10.dp.toPx(), c)
                drawCircle(Color.White, 10.dp.toPx(), c, style = Stroke(2.dp.toPx()))
            }
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text("Brightness", style = TType.body, color = T.colors.text)
            Spacer(Modifier.height(8.dp))
            com.nexusui.launcher.ui.components.ThinSlider(
                current[2], { v -> pick(android.graphics.Color.HSVToColor(floatArrayOf(current[0], current[1], v))) },
                modifier = Modifier.fillMaxWidth(), range = 0.15f..1f, fill = T.colors.text, track = T.colors.divider,
            )
            if (hint != null) {
                Spacer(Modifier.height(8.dp))
                Text(hint, style = TType.label, color = T.colors.muted)
            }
        }
    }
}
