package com.nexusui.launcher.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The "dipped beam / lights on" tell-tale as on the car's own dashboard: an outlined lamp (a "D", flat face on the
 * left) with three thick rays slanting down to the road. 24×24 grid.
 */
val LowBeamIcon: ImageVector by lazy {
    ImageVector.Builder("LowBeam", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(12.5f, 5.2f)
            curveTo(18.2f, 5.2f, 21f, 8.3f, 21f, 12f)
            curveTo(21f, 15.7f, 18.2f, 18.8f, 12.5f, 18.8f)
            close()
        }
        for (y in floatArrayOf(7.4f, 12f, 16.6f)) {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round) {
                moveTo(9.3f, y - 0.8f); lineTo(3.2f, y + 1.4f)
            }
        }
    }.build()
}

/** Headlights off (the dashboard's "lights" symbol without the A): the same lamp with four straight beams. */
val LightsOffIcon: ImageVector by lazy {
    ImageVector.Builder("LightsOff", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(12.5f, 5.2f)
            curveTo(18.2f, 5.2f, 21f, 8.3f, 21f, 12f)
            curveTo(21f, 15.7f, 18.2f, 18.8f, 12.5f, 18.8f)
            close()
        }
        for (y in floatArrayOf(6.8f, 10.2f, 13.8f, 17.2f)) {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f, strokeLineCap = StrokeCap.Round) {
                moveTo(3.2f, y); lineTo(9.2f, y)
            }
        }
    }.build()
}
