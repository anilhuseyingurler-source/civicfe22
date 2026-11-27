package com.nexusui.launcher.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween

object T {
    val colors: TColors
        @Composable get() = LocalTColors.current
}

/**
 * How far the theme is towards night: 0 = day, 1 = night, in between while it changes. For what isn't drawn with
 * [T.colors] (the 3D car's floors and lane lines, the car panel's backdrop).
 */
val LocalDarkness = staticCompositionLocalOf { 0f }

/** Switching between day and night blends over this long (instant with [animate] off: low-performance mode). */
const val THEME_FADE_MS = 600

@Composable
fun NexusUITheme(dark: Boolean, animate: Boolean = true, content: @Composable () -> Unit) {
    val t by animateFloatAsState(
        if (dark) 1f else 0f, if (animate) tween(THEME_FADE_MS, easing = TMotion.EaseOutCubic) else snap(), label = "theme",
    )
    val c = when { t <= 0f -> LightColors; t >= 1f -> DarkColors; else -> lerpColors(LightColors, DarkColors, t) }
    val scheme = if (dark) {
        darkColorScheme(primary = c.accent, background = c.appBg, surface = c.panel, onSurface = c.text, onBackground = c.text)
    } else {
        lightColorScheme(primary = c.accent, background = c.appBg, surface = c.panel, onSurface = c.text, onBackground = c.text)
    }
    CompositionLocalProvider(LocalTColors provides c, LocalDarkness provides t) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
