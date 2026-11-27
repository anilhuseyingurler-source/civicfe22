package com.nexusui.launcher.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.launcher.AppEntry
import com.nexusui.launcher.launcher.AppKind
import com.nexusui.launcher.launcher.AppKinds
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.Tesla

/** An app's icon: Tesla-style for the unit's generic apps ([AppKinds]), the app's own icon otherwise. */
@Composable
fun AppIcon(app: AppEntry, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val kind = remember(app.packageName, app.label, app.removable) { AppKinds.of(app) }
    if (kind != null) KindIcon(kind, modifier, contentDescription)
    else Image(app.icon, contentDescription, modifier = modifier.clip(TShapes.inner))
}

private val TILE = RoundedCornerShape(22)

/** Tesla kit's app icons, drawn to fill a square. */
@Composable
fun KindIcon(kind: AppKind, modifier: Modifier = Modifier, contentDescription: String? = null) {
    when (kind) {
        AppKind.PHONE -> Icon(Icons.Rounded.Phone, contentDescription, tint = Tesla.Green, modifier = modifier)
        AppKind.SETTINGS -> Box(modifier.clip(TILE).background(Brush.verticalGradient(listOf(Color(0xFF9A9AA0), Color(0xFF6C6C72)))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Settings, contentDescription, tint = Color.White, modifier = Modifier.fillMaxSize().padding(dpFraction(0.16f)))
        }
        AppKind.FILES -> Box(modifier.clip(TILE).background(Brush.verticalGradient(listOf(Tesla.BlueLight, Tesla.Blue))), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Folder, contentDescription, tint = Color.White, modifier = Modifier.fillMaxSize().padding(dpFraction(0.18f)))
        }
        AppKind.CALENDAR -> CalendarIcon(modifier)
        else -> Canvas(modifier) {
            when (kind) {
                AppKind.MESSAGES -> drawMessages()
                AppKind.CAMERA -> drawCamera()
                AppKind.MUSIC -> drawMusic()
                AppKind.VIDEO -> drawVideo()
                else -> Unit
            }
        }
    }
}

/** Padding as a share of a 52 dp icon (the grid's size); close enough at the dock's 40 dp. */
@Composable
private fun dpFraction(f: Float) = (52 * f).dp

/** White page, red top, today's date (the kit's calendar). */
@Composable
private fun CalendarIcon(modifier: Modifier) {
    BoxWithConstraints(modifier.clip(TILE).background(Color.White)) {
        val day = remember { java.time.LocalDate.now().dayOfMonth.toString() }
        val h = maxHeight
        val px = with(LocalDensity.current) { h.toPx() }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(h * 0.26f).background(Tesla.Red))
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(day, color = Color(0xFF333333), fontWeight = FontWeight.SemiBold,
                    fontSize = with(LocalDensity.current) { (px * 0.42f).toSp() })
            }
        }
    }
}

private fun DrawScope.rr(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, c: Color) {
    val s = size.minDimension
    drawRoundRect(c, Offset(x0 * s, y0 * s), Size((x1 - x0) * s, (y1 - y0) * s), CornerRadius(r * s))
}

private fun DrawScope.rr(x0: Float, y0: Float, x1: Float, y1: Float, r: Float, b: Brush) {
    val s = size.minDimension
    drawRoundRect(b, Offset(x0 * s, y0 * s), Size((x1 - x0) * s, (y1 - y0) * s), CornerRadius(r * s))
}

/** Blue bubble behind, white bubble with three dots in front. */
private fun DrawScope.drawMessages() {
    val s = size.minDimension
    val blue = Color(0xFF1E9BFF)
    rr(0.06f, 0.12f, 0.74f, 0.62f, 0.14f, blue)
    drawPath(Path().apply { moveTo(0.16f * s, 0.58f * s); lineTo(0.12f * s, 0.74f * s); lineTo(0.32f * s, 0.6f * s); close() }, blue)
    rr(0.36f, 0.40f, 0.94f, 0.84f, 0.12f, Color.White)
    drawPath(Path().apply { moveTo(0.82f * s, 0.80f * s); lineTo(0.88f * s, 0.94f * s); lineTo(0.70f * s, 0.82f * s); close() }, Color.White)
    for (i in 0..2) drawCircle(blue, 0.04f * s, Offset((0.51f + i * 0.14f) * s, 0.62f * s))
}

/** The kit's dashcam: a light grey body, dark lens, red recording dot. */
private fun DrawScope.drawCamera() {
    val s = size.minDimension
    rr(0.08f, 0.22f, 0.92f, 0.84f, 0.14f, Brush.verticalGradient(listOf(Color(0xFFE6E6E6), Color(0xFFA9A9A9)), 0.22f * s, 0.84f * s))
    rr(0.30f, 0.14f, 0.56f, 0.26f, 0.04f, Color(0xFFBDBDBD))
    drawCircle(Color(0xFF5A5A5A), 0.22f * s, Offset(0.5f * s, 0.53f * s))
    drawCircle(Color(0xFF1C1C1C), 0.16f * s, Offset(0.5f * s, 0.53f * s))
    drawCircle(Color(0xFF3B4A66), 0.07f * s, Offset(0.47f * s, 0.5f * s))
    drawCircle(Tesla.Red, 0.06f * s, Offset(0.8f * s, 0.3f * s))
}

/** Orange tile with a white sound wave (the kit's Music). */
private fun DrawScope.drawMusic() {
    val s = size.minDimension
    rr(0f, 0f, 1f, 1f, 0.22f, Brush.verticalGradient(listOf(Color(0xFFFF9A3D), Color(0xFFFF5B3A)), 0f, s))
    val heights = floatArrayOf(0.18f, 0.34f, 0.52f, 0.30f, 0.46f, 0.26f, 0.14f)
    val w = 0.055f * s
    heights.forEachIndexed { i, h ->
        val x = (0.23f + i * 0.09f) * s
        drawLine(Color.White, Offset(x, (0.5f - h / 2) * s), Offset(x, (0.5f + h / 2) * s), w, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

/** Clapperboard with a play mark (the kit's Theater). */
private fun DrawScope.drawVideo() {
    val s = size.minDimension
    rr(0.08f, 0.34f, 0.92f, 0.88f, 0.08f, Brush.verticalGradient(listOf(Color(0xFFBDBDBD), Color(0xFF7E7E7E)), 0.34f * s, 0.88f * s))
    rr(0.08f, 0.14f, 0.92f, 0.32f, 0.04f, Color(0xFF3A3A3A))
    for (i in 0..3) {
        val x = (0.16f + i * 0.2f) * s
        drawPath(Path().apply { moveTo(x, 0.14f * s); lineTo(x + 0.09f * s, 0.14f * s); lineTo(x + 0.03f * s, 0.32f * s); lineTo(x - 0.06f * s, 0.32f * s); close() }, Color.White)
    }
    drawPath(Path().apply { moveTo(0.43f * s, 0.48f * s); lineTo(0.64f * s, 0.61f * s); lineTo(0.43f * s, 0.74f * s); close() }, Color.White)
}
