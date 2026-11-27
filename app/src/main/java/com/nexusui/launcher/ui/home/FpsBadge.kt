package com.nexusui.launcher.ui.home

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.system.FrameRate
import com.nexusui.launcher.system.GpuInfo
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import kotlinx.coroutines.delay

/**
 * Settings → Service → Show frame rate: the dashboard's frames a second, the share of slow ones (over 33 ms, which
 * show as stutter), the slowest frame, the 3D car's own frames a second and how long each held the UI thread, and the
 * graphics chip as its driver names it. Updated every second.
 */
@Composable
internal fun FpsBadge(modifier: Modifier = Modifier) {
    val activity = LocalContext.current as? Activity ?: return
    val meter = remember(activity) { FrameRate.Meter(activity) }
    DisposableEffect(meter) { meter.start(); GpuInfo.load(); onDispose { meter.stop() } }
    var r by remember { mutableStateOf<FrameRate.Reading?>(null) }
    LaunchedEffect(meter) { while (true) { delay(1_000); r = meter.read() } }
    var mem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(meter) {
        while (true) {
            mem = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { FrameRate.memory(activity) }.getOrNull() }
            delay(2_000)
        }
    }
    val now = r ?: return
    val color = when (now.level) { 2 -> Color(0xFFFF6B6B); 1 -> Color(0xFFFFC94D); else -> Color(0xFF7CE38B) }
    val car = if (now.car3dFps > 0) "3D ${now.car3dFps} fps (${now.car3dMs} ms)" else "3D ${now.car3dFps} fps"
    Column(modifier.background(Color.Black.copy(alpha = 0.7f), TShapes.button).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text("UI ${now.uiFps} fps · slow ${now.slowPct}% · worst ${now.worstMs} ms · $car", style = TType.label, color = color)
        GpuInfo.summary?.let { Text(it, style = TType.label, color = Color.White.copy(alpha = 0.7f)) }
        val renderer = if (FrameRate.car3dRenderers.get() > 0) "3D renderer on" else "3D renderer off"
        mem?.let { Text("$it · $renderer", style = TType.label, color = Color.White.copy(alpha = 0.7f)) }
    }
}
