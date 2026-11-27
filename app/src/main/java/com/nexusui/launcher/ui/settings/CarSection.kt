package com.nexusui.launcher.ui.settings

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material3.Icon
import androidx.compose.runtime.LaunchedEffect
import com.nexusui.launcher.data.ObdSourceType
import com.nexusui.launcher.data.TempUnit
import com.nexusui.launcher.ui.components.TSwitch
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.obd.Dtc
import com.nexusui.launcher.obd.ObdData
import com.nexusui.launcher.obd.ObdDisplay
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.home.HomeActions
import com.nexusui.launcher.ui.home.HomeUiState
import com.nexusui.launcher.ui.home.ObdBadge
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import kotlin.math.roundToInt

private val AMBER = com.nexusui.launcher.ui.theme.Tesla.Amber
private val RED = com.nexusui.launcher.ui.theme.Tesla.Red
private val GREEN = com.nexusui.launcher.ui.theme.Tesla.Green

/** Settings → Controls: what happens when the car starts. */
@Composable
internal fun StartupSettings(state: HomeUiState, a: HomeActions) {
    val s = state.settings
    SmallTitle("When the car starts")
    SettingRow(
        "Open the dashboard",
        if (state.returnPermission) "Show NexusUI when the head unit turns on, even if it reopens the last app"
        else "Also needs \"Return to dashboard\" in Software → Permissions (Display over other apps)",
    ) { TSwitch(s.openOnStart, a::setOpenOnStart) }
    SettingRow("Resume music", "Plays YouTube Music or Spotify again if it was playing when the car was switched off") {
        TSwitch(s.resumeMusic, a::setResumeMusic)
    }
}

/**
 * Settings → Service: everything from the OBD-II adapter and the car's upkeep. Day-to-day readouts first
 * (trouble codes, live data, maintenance), then one-time setup (adapter pairing).
 */
@Composable
internal fun ServiceSection(state: HomeUiState, a: HomeActions) {
    val s = state.settings
    val live = ObdDisplay.show(state.obd.status)
    // Poll the extra PIDs only while this page is on screen.
    DisposableEffect(Unit) { a.setObdExtended(true); onDispose { a.setObdExtended(false) } }

    SmallTitle("OBD adapter")
    SettingRow("Status", state.obd.message) { ObdBadge(state.obd.status) }
    Divider()

    // -------- trouble codes
    val d = state.diag
    var confirmClear by remember { mutableStateOf(false) }
    SmallTitle("Trouble codes")
    SettingRow(
        "Check engine light",
        when (d.milOn) { true -> "On"; false -> "Off"; null -> "Read codes to check" },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val enabled = live && !d.busy
            val dim = Modifier.alpha(if (enabled) 1f else 0.4f)
            PillButton(if (d.stored == null) "Read codes" else "Read again", kind = ButtonKind.PRIMARY, modifier = dim, onClick = { if (enabled) { confirmClear = false; a.readObdCodes() } })
            PillButton("Clear codes", modifier = dim, onClick = { if (enabled) confirmClear = true })
        }
    }
    if (confirmClear) {
        Column(Modifier.fillMaxWidth().clip(TShapes.card).background(T.colors.card).padding(12.dp)) {
            Text("Clear all trouble codes?", style = TType.button, color = T.colors.text)
            Text(
                "This turns the check engine light off and resets the emission readiness checks. It doesn't fix the fault: " +
                    "if the problem is still there, the code comes back. Best done with the engine off and ignition on.",
                style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Cancel", onClick = { confirmClear = false })
                PillButton("Clear codes", kind = ButtonKind.PRIMARY, onClick = { confirmClear = false; a.clearObdCodes() })
            }
        }
    }
    d.message?.let { Text(it, style = TType.label, color = if (d.error) RED else T.colors.muted, modifier = Modifier.padding(vertical = 8.dp)) }
    d.stored?.let { CodeList("Stored", "Confirmed faults; these turn the check engine light on", it, RED) }
    d.pending?.let { CodeList("Pending", "Seen once but not confirmed yet. An early warning.", it, AMBER) }
    Divider()

    // -------- live data
    SmallTitle("Live data")
    LiveGrid(state.obd.data, state.settings.tempUnit == TempUnit.F, state.settings.speedUnit == com.nexusui.launcher.data.SpeedUnit.MPH, live)
    Text(
        "The dashboard shows speed, engine RPM, coolant temperature and battery voltage (standard OBD-II PIDs on petrol cars from ~2008). " +
            "Values the car's computer doesn't report show as \"Not supported\".",
        style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 8.dp),
    )

    Divider()
    MaintenanceSettings(state, a)

    // -------- setup
    if (s.obdSource == ObdSourceType.BLUETOOTH) {
        Divider()
        AdapterPairing(state, a)
    }
}

/** Settings → Fuel (where Tesla has Charging): tank level, this trip, average and tank size. */
@Composable
internal fun FuelSection(state: HomeUiState, a: HomeActions) {
    // Fuel readings come from the same extra polling as Service's live data.
    DisposableEffect(Unit) { a.setObdExtended(true); onDispose { a.setObdExtended(false) } }
    FuelBlock(state, a)
}

@Composable
private fun AdapterPairing(state: HomeUiState, a: HomeActions) {
    SmallTitle("Paired adapters")
    Text("Pair your ELM327 in Android Bluetooth settings first (PIN is usually 1234 or 0000).", style = TType.label, color = T.colors.muted)
    var devices by remember { mutableStateOf(a.bondedDevices()) }
    LaunchedEffect(Unit) { devices = a.bondedDevices() }
    if (devices.isEmpty()) {
        Text("No paired devices found", style = TType.body, color = T.colors.secondary, modifier = Modifier.padding(vertical = 8.dp))
    }
    devices.forEach { (addr, name) ->
        AdapterRow(name, addr, !state.settings.obdDeviceBle && addr == state.settings.obdDeviceAddress) { a.pickObdDevice(addr, name) }
    }
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton("Refresh list", onClick = { devices = a.bondedDevices() })
        PillButton("Bluetooth settings", onClick = a::openAndroidSettings)
    }
    BleAdapters(state, a)
}

/** Bluetooth LE adapters (the blue "ELM327 mini" and others phone apps find without pairing): a search, then pick one. */
@Composable
private fun BleAdapters(state: HomeUiState, a: HomeActions) {
    val s = state.settings
    SmallTitle("Bluetooth LE adapters")
    Text(
        "For adapters that aren't paired, like the ones phone apps such as YMOBD find by themselves. Close those apps first: " +
            "the adapter takes one device at a time.",
        style = TType.label, color = T.colors.muted,
    )
    var scanning by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    if (scanning) LaunchedEffect(Unit) {
        // Null: Android is asking for the Nearby devices (or location) permission; search again once it's given.
        val results = a.scanBleObd()
        if (results != null) {
            error = null
            try {
                kotlinx.coroutines.withTimeoutOrNull(SCAN_MS) { results.collect { found = it } }
                searched = true
            } catch (e: IllegalStateException) {
                error = e.message
            }
        }
        scanning = false
    }
    // The chosen adapter stays listed even when this search didn't see it.
    val rows = buildList {
        if (s.obdDeviceBle && s.obdDeviceAddress.isNotBlank() && found.none { it.first == s.obdDeviceAddress }) {
            add(s.obdDeviceAddress to s.obdDeviceName.ifBlank { s.obdDeviceAddress })
        }
        addAll(found)
    }
    rows.forEach { (addr, name) ->
        AdapterRow(name, addr, s.obdDeviceBle && addr == s.obdDeviceAddress) { a.pickObdDevice(addr, name, ble = true) }
    }
    when {
        error != null -> Text(error!!, style = TType.label, color = RED, modifier = Modifier.padding(vertical = 8.dp))
        searched && !scanning && rows.isEmpty() ->
            Text("No Bluetooth LE devices found. Is the adapter plugged in, with the ignition on?", style = TType.body, color = T.colors.secondary, modifier = Modifier.padding(vertical = 8.dp))
    }
    Row(Modifier.padding(top = 8.dp)) {
        PillButton(if (scanning) "Searching…" else "Search", onClick = { if (!scanning) { found = emptyList(); scanning = true } })
    }
}

private const val SCAN_MS = 10_000L

@Composable
private fun AdapterRow(name: String, addr: String, sel: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(TShapes.card)
            .background(if (sel) T.colors.cardPressed else T.colors.card)
            .pressable(pressedScale = 0.98f, onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Bluetooth, null, tint = if (sel) T.colors.text else T.colors.secondary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = TType.body, color = T.colors.text)
            Text(addr, style = TType.caption, color = T.colors.muted)
        }
        if (sel) Text("Selected", style = TType.button, color = T.colors.text)
    }
}

@Composable
private fun FuelBlock(state: HomeUiState, a: HomeActions) {
    val f = state.fuel
    val d = state.obd.data
    val mph = state.settings.speedUnit == com.nexusui.launcher.data.SpeedUnit.MPH
    fun dist(km: Double) = if (mph) "%.1f mi".format(km * 0.621371) else "%.1f km".format(km)
    fun kpl(v: Double?) = v?.let { "%.1f km/L".format(it) } ?: "Not enough data yet"
    val estimating = d.fuelEstimated || (d.fuelPct == null && "2F" in d.unsupported)
    var fillUp by remember { mutableStateOf(false) }
    if (fillUp) com.nexusui.launcher.ui.home.FillUpDialog(state, a) { fillUp = false }
    SettingRow(
        "Tank level",
        when {
            d.fuelEstimated -> "About ${d.fuelPct}% of ${state.settings.tankL} L (estimated from the fuel burned since the last fill-up)" +
                (f.rangeKm?.let { " · about $it km left" } ?: "")
            d.fuelPct != null -> "${d.fuelPct}% of ${state.settings.tankL} L" + (f.rangeKm?.let { " · about $it km left" } ?: "")
            "2F" in d.unsupported -> "Your car doesn't report the tank level over OBD. Tap Filled up at your next fill-up and NexusUI estimates it"
            else -> "Waiting for the car…"
        },
    ) {
        if (estimating) PillButton("Filled up", onClick = { fillUp = true })
    }
    SettingRow("This trip", "${dist(f.tripKm)} · ${"%.2f".format(f.tripLitres)} L · ${kpl(f.tripKmPerL)}") {
        PillButton("Reset trip", onClick = a::resetTrip)
    }
    SettingRow("Average", "${kpl(f.avgKmPerL)} (recent driving, used for the range)") {}
    SettingRow("Tank size", "For the range estimate. 2018 Avanza: 43 L") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("−", height = 34.dp, onClick = { a.setTankL(state.settings.tankL - 1) })
            Text("${state.settings.tankL} L", style = TType.button, color = T.colors.text, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            PillButton("+", height = 34.dp, onClick = { a.setTankL(state.settings.tankL + 1) })
        }
    }
    if ("10" in d.unsupported && d.mapKpa == null) {
        Text("This car reports neither air flow nor manifold pressure, so consumption can't be calculated.", style = TType.label, color = RED)
    }
}

@Composable
private fun CodeList(title: String, hint: String, codes: List<String>, color: Color) {
    Text("$title (${codes.size})", style = TType.button, color = T.colors.text, modifier = Modifier.padding(top = 8.dp))
    Text(hint, style = TType.label, color = T.colors.muted)
    if (codes.isEmpty()) {
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(GREEN))
            Spacer(Modifier.width(8.dp))
            Text("None", style = TType.body, color = T.colors.text)
        }
    }
    codes.forEach { c ->
        Row(
            Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(TShapes.card).background(T.colors.card).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(8.dp))
            Text(c, style = TType.button, color = T.colors.text, modifier = Modifier.width(64.dp))
            Text(Dtc.describe(c), style = TType.body, color = T.colors.text, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun LiveGrid(d: ObdData, f: Boolean, mph: Boolean, live: Boolean) {
    fun temp(c: Int) = if (f) "${(c * 9 / 5.0 + 32).roundToInt()} °F" else "$c °C"
    fun pct(v: Double) = (if (v > 0) "+" else "") + "%.1f %%".format(v)
    val items = listOf(
        Triple("Speed", null, d.speedKmh?.let { if (mph) "${(it * 0.621371).roundToInt()} mph" else "$it km/h" }),
        Triple("Engine", null, d.rpm?.let { "%,d rpm".format(it) }),
        Triple("Coolant", null, d.coolantC?.let(::temp)),
        Triple("Battery", null, d.batteryV?.let { "%.1f V".format(it) }),
        Triple("Engine load", "04", d.loadPct?.let { "$it %" }),
        Triple("Throttle", "11", d.throttlePct?.let { "$it %" }),
        Triple("Intake air", "0F", d.intakeC?.let(::temp)),
        Triple("Air flow (MAF)", "10", d.mafGs?.let { "%.1f g/s".format(it) }),
        Triple("Timing advance", "0E", d.timingDeg?.let { "%.1f°".format(it) }),
        Triple("Fuel trim, short", "06", d.stftPct?.let(::pct)),
        Triple("Fuel trim, long", "07", d.ltftPct?.let(::pct)),
        Triple("Fuel level", "2F", d.fuelPct?.let { "$it %" }),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, pid, value) ->
                    val text = when {
                        !live -> "—"
                        value != null -> value
                        pid != null && pid in d.unsupported -> "Not supported"
                        else -> "…"
                    }
                    Column(Modifier.weight(1f).clip(TShapes.card).background(T.colors.card).padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(label, style = TType.caption, color = T.colors.muted)
                        Text(text, style = TType.button, color = if (value != null) T.colors.text else T.colors.muted)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
