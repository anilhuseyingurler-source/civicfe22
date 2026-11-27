package com.nexusui.launcher.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Design tokens. Colours come from the Tesla UI Component Library's colour guidance: a neutral scale
 * (0 = near black … 100 = white) for surfaces and text, and a small set of notification colours
 * (blue for primary actions and "on", red for alerts, amber for warnings, green for OK / energy).
 * Light mode is the day theme; dark mode uses the darker neutrals for night driving.
 */
@Immutable
data class TColors(
    val isDark: Boolean,
    val appBg: Color,       // canvas
    val panel: Color,       // left panel / sheets
    val card: Color,        // cards and menu surfaces
    val cardPressed: Color,
    val dock: Color,
    val frost: Color,       // overlays on the map
    val text: Color,        // headings, primary
    val body: Color,        // body copy
    val muted: Color,       // tertiary
    val secondary: Color,   // placeholders, disabled
    val divider: Color,
    val accent: Color,      // blue: primary actions, switches on
    val onAccent: Color,
    val danger: Color,      // red: critical alerts
    val scrim: Color,       // modal overlay
    /** Green: OK / energy (vehicle green). */
    val green: Color,
    /** Round map buttons, Navigate pill, toasts. */
    val chrome: Color,
    /** Settings content area. */
    val sheet: Color,
    /** Amber: warnings (low fuel, pending codes, number coding). */
    val amber: Color = Tesla.Amber,
) {
    val warning: Color get() = text
}

/** The Tesla UI kit's colour guidance (sampled from the kit). */
object Tesla {
    // Neutral scale
    val N0 = Color(0xFF171717)
    val N10 = Color(0xFF414141)
    val N20 = Color(0xFF757575)
    val N30 = Color(0xFFA2A3A5)
    val N40 = Color(0xFFD0D2D0)
    val N50 = Color(0xFFD0D1D2)
    val N60 = Color(0xFFE0E0E0)
    val N80 = Color(0xFFF0F0F0)
    val N100 = Color(0xFFFFFFFF)
    // Notification colours
    val Blue = Color(0xFF005AFF)
    val BlueLight = Color(0xFF2E78FF)
    val RedDark = Color(0xFFB74134)
    val Red = Color(0xFFED4E3B)
    val Amber = Color(0xFFFFBD0A)
    val Green = Color(0xFF25CB55)
}

/** Older names still used by a few screens; they now point at the kit's colours. */
object Palette {
    val ElectricBlue = Tesla.Blue
    val CarbonDark = Tesla.N0
}

val LightColors = TColors(
    isDark = false,
    appBg = Tesla.N100,
    panel = Tesla.N100,
    card = Tesla.N80,
    cardPressed = Tesla.N60,
    dock = Tesla.N100,
    frost = Color.White.copy(alpha = 0.75f),
    text = Tesla.N0,
    body = Tesla.N10,
    muted = Tesla.N20,
    secondary = Tesla.N30,
    divider = Tesla.N60,
    accent = Tesla.Blue,
    onAccent = Tesla.N100,
    danger = Tesla.Red,
    scrim = Color(0x66808080),
    green = Tesla.Green,
    chrome = Tesla.N80.copy(alpha = 0.96f),
    sheet = Tesla.N100,
)

/** Night theme: near-black surfaces from the kit's darkest neutrals, black dock and control bar. */
object NightPalette {
    val AppBg = Tesla.N0
    val Sidebar = Color(0xFF0E0E0E)
    val NavTree = Color(0xFF1F1F1F)
    val SettingsPanel = Color(0xFF0E0E0E)
    val ControlBar = Color(0xFF000000)
    val SwitchOn = Tesla.Blue
    val VehicleGreen = Tesla.Green
    val Muted = Tesla.N30
    val Secondary = Tesla.N20
    val Divider = Tesla.N10
    val Toast = Color.Black.copy(alpha = 0.9f)
}

val DarkColors = TColors(
    isDark = true,
    appBg = NightPalette.AppBg,
    panel = NightPalette.Sidebar,
    card = NightPalette.NavTree,
    cardPressed = Tesla.N10,
    dock = NightPalette.ControlBar,
    frost = NightPalette.Toast,
    text = Tesla.N100,
    body = Tesla.N60,
    muted = NightPalette.Muted,
    secondary = NightPalette.Secondary,
    divider = NightPalette.Divider,
    accent = NightPalette.SwitchOn,
    onAccent = Tesla.N100,
    danger = Tesla.Red,
    scrim = Color(0x66080B10),
    green = NightPalette.VehicleGreen,
    chrome = NightPalette.Toast,
    sheet = NightPalette.SettingsPanel,
)

val LocalTColors = staticCompositionLocalOf { LightColors }

/**
 * Day and night blended [t] of the way to night (0 = [a], 1 = [b]), while the theme changes. [TColors.isDark] turns
 * over half-way.
 */
fun lerpColors(a: TColors, b: TColors, t: Float): TColors = TColors(
    isDark = t >= 0.5f,
    appBg = lerp(a.appBg, b.appBg, t), panel = lerp(a.panel, b.panel, t), card = lerp(a.card, b.card, t),
    cardPressed = lerp(a.cardPressed, b.cardPressed, t), dock = lerp(a.dock, b.dock, t), frost = lerp(a.frost, b.frost, t),
    text = lerp(a.text, b.text, t), body = lerp(a.body, b.body, t), muted = lerp(a.muted, b.muted, t),
    secondary = lerp(a.secondary, b.secondary, t), divider = lerp(a.divider, b.divider, t), accent = lerp(a.accent, b.accent, t),
    onAccent = lerp(a.onAccent, b.onAccent, t), danger = lerp(a.danger, b.danger, t), scrim = lerp(a.scrim, b.scrim, t),
    green = lerp(a.green, b.green, t), chrome = lerp(a.chrome, b.chrome, t), sheet = lerp(a.sheet, b.sheet, t),
    amber = lerp(a.amber, b.amber, t),
)
