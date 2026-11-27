package com.nexusui.launcher.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nexusui.launcher.data.HeadlightTest
import com.nexusui.launcher.data.ObdSourceType
import com.nexusui.launcher.ui.components.Segmented
import com.nexusui.launcher.ui.components.TSwitch
import com.nexusui.launcher.ui.home.HomeActions
import com.nexusui.launcher.ui.home.HomeUiState

/**
 * Developer mode, like Android's: tapping the profile in the Settings header [TAPS] times in a row turns it on (a toast
 * counts down from the [COUNT_FROM]th tap). It shows Settings → Developer: the frame-rate readout and the OBD Demo
 * source. Pure, unit tested.
 */
object DeveloperTaps {
    const val TAPS = 8
    const val COUNT_FROM = 4
    /** Taps further apart than this start counting again. */
    const val GAP_MS = 1_500L

    /** The taps counted after one at [nowMs], the previous one having been at [lastMs] with [count] counted. */
    fun next(count: Int, lastMs: Long, nowMs: Long): Int = if (lastMs > 0 && nowMs - lastMs <= GAP_MS) count + 1 else 1

    /** What the toast says after [count] taps ([on]: developer mode already on); null = nothing yet. */
    fun message(count: Int, on: Boolean): String? = when {
        on -> if (count >= COUNT_FROM) "Developer mode is already on" else null
        count >= TAPS -> "Developer mode on"
        count >= COUNT_FROM -> (TAPS - count).let { "$it ${if (it == 1) "tap" else "taps"} away from developer mode" }
        else -> null
    }
}

/** Settings → Developer, shown in developer mode: diagnostics and test data, and the switch to hide them again. */
@Composable
internal fun DeveloperSection(state: HomeUiState, a: HomeActions) {
    val s = state.settings
    SettingRow(
        "Developer mode",
        "Shows this page. Off: it's hidden again, the OBD data source goes back to Bluetooth and the headlights to the car's signal. " +
            "Tap the profile at the top ${DeveloperTaps.TAPS} times to bring it back.",
    ) { TSwitch(s.developerMode, { if (!it) a.setDeveloperMode(false) }) }
    Divider()
    SmallTitle("Diagnostics")
    SettingRow("Show frame rate", "A small readout over the dashboard: frames a second, the share of slow frames (stutter), the 3D car's frames a second and time per frame, and the graphics chip") {
        TSwitch(s.showFps, a::setShowFps)
    }
    // The owner's builds only (they carry the development update token): public builds never show it.
    if (com.nexusui.launcher.BuildConfig.UPDATE_TOKEN.isNotEmpty()) {
        Divider()
        SmallTitle("Cars")
        var wizard by remember { mutableStateOf(false) }
        SettingRow(
            "Car pictures",
            "Render every car in each paint, both views, day and night, lamps off and on, and publish them for head units that don't run the 3D car",
        ) { com.nexusui.launcher.ui.components.PillButton("Open") { wizard = true } }
        if (wizard) CarPicturesWizard { wizard = false }
    }
    Divider()
    SmallTitle("Lights")
    SettingRow(
        "Headlights",
        "Car: as the head unit reports them (Settings → Lights). On or Off: forced, to try the lamps on the 3D car, " +
            "the beams on the night floor and the tell-tale.",
    ) { Segmented(listOf(HeadlightTest.CAR to "Car", HeadlightTest.ON to "On", HeadlightTest.OFF to "Off"), s.headlightTest, a::setHeadlightTest) }
    Divider()
    SmallTitle("OBD")
    SettingRow("Data source", "Demo shows simulated engine data, without an adapter (also on an emulator). Bluetooth reads the car through the adapter.") {
        Segmented(listOf(ObdSourceType.DEMO to "Demo", ObdSourceType.BLUETOOTH to "Bluetooth"), s.obdSource, a::setObdSource)
    }
}
