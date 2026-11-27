package com.nexusui.launcher.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nexusui.launcher.system.WeatherKind
import com.nexusui.launcher.ui.theme.T
import kotlin.math.cos
import kotlin.math.sin

private val SUN = Color(0xFFFFC22E)
private val MOON = Color(0xFFF3E3A0)
private val RAIN = Color(0xFF3EA6FF)
private val BOLT = Color(0xFFFFD233)

/**
 * Weather in colour, like Tesla's: a yellow sun, a pale moon, grey clouds, blue rain, white snow and a yellow bolt.
 * The clouds are lighter at night (dark theme) and darker by day, so they show on either background.
 */
@Composable
fun WeatherIcon(kind: WeatherKind, isDay: Boolean, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val dark = T.colors.isDark
    val cloud = if (dark) Color(0xFFE3E7ED) else Color(0xFFA9B2BF)
    val cloudBack = if (dark) Color(0xFF9EA6B2) else Color(0xFFCDD3DC)
    val stormCloud = if (dark) Color(0xFF9AA1AC) else Color(0xFF7D8694)
    val snow = if (dark) Color.White else Color(0xFF8CC8FF)
    Canvas(modifier.then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier)) {
        val s = size.minDimension
        when (kind) {
            WeatherKind.CLEAR -> if (isDay) sun(Offset(0.5f * s, 0.5f * s), 0.22f * s) else moon(Offset(0.52f * s, 0.5f * s), 0.32f * s)
            WeatherKind.PARTLY_CLOUDY -> {
                if (isDay) sun(Offset(0.36f * s, 0.36f * s), 0.16f * s) else moon(Offset(0.36f * s, 0.34f * s), 0.22f * s)
                cloud(0.58f, 0.40f, 0.86f, cloud)
            }
            WeatherKind.CLOUDY -> { cloud(0.40f, 0.20f, 0.58f, cloudBack); cloud(0.57f, 0.40f, 0.86f, cloud) }
            WeatherKind.FOG -> {
                cloud(0.5f, 0.14f, 0.56f, cloudBack)
                for ((i, y) in listOf(0.66f, 0.78f, 0.90f).withIndex()) {
                    val inset = if (i == 1) 0.16f else 0.08f
                    drawLine(cloud, Offset(inset * s, y * s), Offset((1 - inset) * s, y * s), 0.07f * s, StrokeCap.Round)
                }
            }
            WeatherKind.DRIZZLE, WeatherKind.RAIN -> {
                cloud(0.5f, 0.14f, 0.62f, cloud)
                val n = if (kind == WeatherKind.RAIN) 3 else 2
                for (i in 0 until n) {
                    val x = (if (n == 3) 0.32f + i * 0.18f else 0.40f + i * 0.2f) * s
                    drawLine(RAIN, Offset(x, 0.70f * s), Offset(x - 0.06f * s, 0.92f * s), 0.07f * s, StrokeCap.Round)
                }
            }
            WeatherKind.SNOW -> {
                cloud(0.5f, 0.14f, 0.62f, cloud)
                for ((x, y) in listOf(0.32f to 0.78f, 0.5f to 0.88f, 0.68f to 0.78f)) drawCircle(snow, 0.055f * s, Offset(x * s, y * s))
            }
            WeatherKind.STORM -> {
                cloud(0.5f, 0.12f, 0.60f, stormCloud)
                drawPath(Path().apply {
                    moveTo(0.54f * s, 0.56f * s); lineTo(0.40f * s, 0.78f * s); lineTo(0.50f * s, 0.78f * s)
                    lineTo(0.44f * s, 0.96f * s); lineTo(0.64f * s, 0.70f * s); lineTo(0.54f * s, 0.70f * s); lineTo(0.60f * s, 0.56f * s); close()
                }, BOLT)
            }
        }
    }
}

private fun DrawScope.sun(c: Offset, r: Float) {
    drawCircle(SUN, r, c)
    for (i in 0 until 8) {
        val a = Math.toRadians(i * 45.0)
        val r0 = r * 1.45f; val r1 = r * 1.95f
        drawLine(SUN, Offset(c.x + (r0 * cos(a)).toFloat(), c.y + (r0 * sin(a)).toFloat()), Offset(c.x + (r1 * cos(a)).toFloat(), c.y + (r1 * sin(a)).toFloat()), r * 0.32f, StrokeCap.Round)
    }
}

/** A crescent: the moon's disc with a bite taken out of its upper right. */
private fun DrawScope.moon(c: Offset, r: Float) {
    val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
    val bite = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(c.x + r * 0.45f, c.y - r * 0.35f), r * 0.85f)) }
    drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, disc, bite), MOON)
}

/** A cloud centred at [cx], from [topY] to its flat base at [baseY] (fractions of the size), about 1.8 times as wide as tall. */
private fun DrawScope.cloud(cx: Float, topY: Float, baseY: Float, color: Color) {
    val s = size.minDimension
    val h = (baseY - topY) * s
    val w = h * 1.8f
    val left = cx * s - w / 2
    val base = baseY * s
    val r1 = h * 0.34f; val r2 = h * 0.5f; val r3 = h * 0.3f
    drawCircle(color, r1, Offset(left + r1, base - r1))
    drawCircle(color, r2, Offset(left + w * 0.46f, base - r2))
    drawCircle(color, r3, Offset(left + w - r3, base - r3))
    drawRect(color, Offset(left + r1, base - r1), androidx.compose.ui.geometry.Size(w - r1 - r3, r1))
}
