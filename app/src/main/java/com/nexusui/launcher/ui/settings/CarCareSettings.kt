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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.system.MaintenanceMath
import com.nexusui.launcher.system.ServiceItem
import com.nexusui.launcher.system.TripMath
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.home.HomeActions
import com.nexusui.launcher.ui.home.HomeUiState
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** A short text box with a Save action (on Done, or when the button beside it is pressed). */
@Composable
internal fun SmallField(value: String, hint: String, number: Boolean, width: Int, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val focus = LocalFocusManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(width.dp).height(42.dp).clip(TShapes.inner).background(T.colors.card).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(hint, style = TType.body, color = T.colors.muted)
            BasicTextField(
                text, { text = it }, singleLine = true, textStyle = TType.body.copy(color = T.colors.text),
                cursorBrush = SolidColor(T.colors.accent),
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text); focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (text != value) { Spacer(Modifier.width(8.dp)); PillButton("Save", kind = ButtonKind.PRIMARY, onClick = { onSave(text); focus.clearFocus() }) }
    }
}

// ------------------------------------------------------------------------------------------------ maintenance

/** Settings → Car → Maintenance: odometer, service items (due by km and date), engine fault codes. */
@Composable
internal fun MaintenanceSettings(state: HomeUiState, a: HomeActions) {
    SmallTitle("Maintenance")
    // The car's own odometer while the adapter is connected and the car reports it (OBD PID A6): it can't be typed then.
    val obd = state.obd
    val fromCar = obd.status == com.nexusui.launcher.obd.ObdStatus.CONNECTED && obd.data.odometerKm != null
    val carHasNone = "A6" in obd.data.unsupported
    SettingRow(
        "Odometer",
        when {
            fromCar -> "%,d km, from the car".format(Locale.US, obd.data.odometerKm!!.roundToInt())
            state.odometerKm == null -> "Enter what the dashboard shows once; it then counts up with the trip log" +
                if (carHasNone) " (GPS: your car doesn't report its odometer over OBD)" else ""
            carHasNone -> "%,d km now, counted by GPS (your car doesn't report its odometer over OBD). Enter it again to correct it".format(Locale.US, state.odometerKm)
            else -> "%,d km now (counted from the trip log; enter it again to correct it). Read from the car while the OBD adapter is connected, if the car reports it".format(Locale.US, state.odometerKm)
        },
    ) {
        if (!fromCar) SmallField(state.odometerKm?.toString().orEmpty(), "km", number = true, width = 120) { t ->
            t.filter { it.isDigit() }.toIntOrNull()?.let(a::setOdometer)
        }
    }
    val tracked = state.serviceDue.associateBy { it.item }
    ServiceItem.entries.forEach { item ->
        Divider()
        val due = tracked[item]
        val rec = state.maintenance.records[item]
        SettingRow(
            item.label,
            when {
                due != null -> MaintenanceMath.text(due) + " · every %,d km".format(Locale.US, rec?.intervalKm ?: item.defaultKm) + if (item.months > 0) " or ${item.months} months" else ""
                state.odometerKm == null -> "Enter the odometer first"
                else -> "Not tracked. Press Done today after the next one (or now, if it was just done)."
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rec != null) PillButton("Stop", onClick = { a.stopService(item) })
                if (state.odometerKm != null) PillButton("Done today", kind = if (due?.soon == true) ButtonKind.PRIMARY else ButtonKind.SECONDARY, onClick = { a.markServiceDone(item) })
            }
        }
        if (rec != null) com.nexusui.launcher.ui.components.ChoiceButton(item.choicesKm.map { it to "%,d km".format(Locale.US, it) }, rec.intervalKm, { a.setServiceInterval(item, it) })
    }
    Divider()
    val d = state.diag
    SettingRow(
        "Engine fault codes",
        when {
            d.stored == null && d.pending == null -> "Read them under Trouble codes below (needs the OBD adapter)"
            (d.stored.orEmpty() + d.pending.orEmpty()).isEmpty() -> "None stored at the last check"
            else -> listOfNotNull(d.stored?.takeIf { it.isNotEmpty() }?.let { "Stored: " + it.joinToString(", ") }, d.pending?.takeIf { it.isNotEmpty() }?.let { "Pending: " + it.joinToString(", ") }).joinToString(" · ")
        },
    ) {}
}

// ------------------------------------------------------------------------------------------------ trip log

/** Settings → Trips: this week, this month, and the latest drives. */
@Composable
internal fun TripLogSettings(state: HomeUiState, a: HomeActions) {
    val mph = state.settings.speedUnit == com.nexusui.launcher.data.SpeedUnit.MPH
    fun dist(km: Double) = if (mph) "%.1f mi".format(Locale.US, km * 0.621371) else "%.1f km".format(Locale.US, km)
    fun dur(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
    fun econ(kmPerL: Double?) = kmPerL?.let { " · %.1f km/L".format(Locale.US, it) } ?: ""
    Text(
        "Every drive is logged from GPS: distance and time, and fuel used when the OBD adapter is connected." +
            (state.currentTripKm?.let { " Driving now: " + dist(it) + " so far." } ?: ""),
        style = TType.label, color = T.colors.muted,
    )
    val zone = ZoneId.systemDefault()
    val now = System.currentTimeMillis()
    val week = TripMath.totals(state.trips, TripMath.weekStartMs(now, zone))
    val month = TripMath.totals(state.trips, TripMath.monthStartMs(now, zone))
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("This week" to week, "This month" to month).forEach { (label, t) ->
            Column(Modifier.weight(1f).clip(TShapes.card).background(T.colors.card).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text(label, style = TType.caption, color = T.colors.muted)
                Text(dist(t.km), style = TType.button, color = T.colors.text)
                Text("${t.count} trip" + (if (t.count == 1) "" else "s") + " · " + dur(t.minutes) + econ(t.kmPerL), style = TType.caption, color = T.colors.muted)
            }
        }
    }
    val fmt = remember { DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.getDefault()) }
    val latest = state.trips.takeLast(10).reversed()
    if (latest.isEmpty()) Text("No drives yet", style = TType.body, color = T.colors.secondary, modifier = Modifier.padding(top = 8.dp))
    latest.forEach { t ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(fmt.format(Instant.ofEpochMilli(t.startMs).atZone(zone)), style = TType.body, color = T.colors.text, modifier = Modifier.weight(1f))
            Text(dist(t.km) + " · " + dur(t.minutes) + econ(t.kmPerL), style = TType.label, color = T.colors.muted)
        }
    }
    if (state.trips.isNotEmpty()) {
        var confirm by remember { mutableStateOf(false) }
        Row(Modifier.padding(top = 8.dp)) {
            PillButton(if (confirm) "Tap again to clear all trips" else "Clear trips", onClick = { if (confirm) { a.clearTrips(); confirm = false } else confirm = true })
        }
    }
}
