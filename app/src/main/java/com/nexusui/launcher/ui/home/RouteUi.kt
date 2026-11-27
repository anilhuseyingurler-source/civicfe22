package com.nexusui.launcher.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexusui.launcher.data.savedPlace
import com.nexusui.launcher.route.FreeNav
import com.nexusui.launcher.route.LatLon
import com.nexusui.launcher.route.Place
import com.nexusui.launcher.route.RouteData
import com.nexusui.launcher.route.RouteMath
import com.nexusui.launcher.route.RoutePhase
import com.nexusui.launcher.route.RouteState
import com.nexusui.launcher.route.Traffic
import com.nexusui.launcher.ui.components.TIcons
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.LocalLowPerf
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TType
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt
import com.nexusui.launcher.ui.components.blockTouches

/** Route line on the map: the prototype's lighter sky blue, with a darker casing. */
val ROUTE_LINE = Color(0xFF4C9BF5)
val ROUTE_LINE_CASING = Color(0xFF1D5FB8)
/** Routes not chosen in the preview. */
val ROUTE_ALT = Color(0xFF8A96A8)
val ROUTE_ALT_CASING = Color(0xFF5A6474)
val TRAFFIC_SLOW = Color(0xFFF29D38)
val TRAFFIC_JAM = com.nexusui.launcher.ui.theme.Tesla.Red

fun fmtDuration(s: Int): String { val m = (s + 30) / 60; return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }
/** Like [fmtDistance] but without decimals from 10 km / 10 mi up ("332 km"), for narrow list rows. */
fun fmtDistanceShort(m: Int, mph: Boolean): String = when {
    mph && m >= 16_093 -> "${(m / 1609.34).roundToInt()} mi"
    !mph && m >= 10_000 -> "${(m / 1000.0).roundToInt()} km"
    else -> fmtDistance(m, mph)
}
fun fmtDistance(m: Int, mph: Boolean): String = if (mph) "%.1f mi".format(m / 1609.34) else if (m < 1000) "$m m" else "%.1f km".format(m / 1000.0)

/** "6" + "min", or "1:20" + "h": the big number and its unit, for route tiles and the trip card. */
private fun durationParts(s: Int): Pair<String, String> { val m = (s + 30) / 60; return if (m >= 60) "%d:%02d".format(m / 60, m % 60) to "h" else "$m" to "min" }
/** Split "1.8 km" into "1.8" + "km". */

@Composable
private fun arrival(secondsLeft: Int, now: java.time.LocalDateTime): String =
    now.toLocalTime().plusSeconds(secondsLeft.toLong()).format(DateTimeFormatter.ofPattern(if (is24h()) "HH:mm" else "h:mma", Locale.US)).lowercase()

private val HomeUiState.mph get() = settings.speedUnit == com.nexusui.launcher.data.SpeedUnit.MPH
private val HomeUiState.here: LatLon? get() = locationLat?.let { lat -> locationLon?.let { lon -> LatLon(lat, lon) } }
private fun RouteData.hasTraffic() = traffic.any { it.speed != Traffic.NORMAL }

// ------------------------------------------------------------------------------------------------ look

/**
 * Colours for the navigation cards: frosted slate panels over the map, as in the Tesla UI prototype's
 * navigation screens, with a light variant for the day theme.
 */
@Immutable
data class NavColors(
    val panel: Color,
    val tile: Color,
    val tilePressed: Color,
    val tileSelectedBorder: Color,
    val border: Color,
    val text: Color,
    val sub: Color,
    val faint: Color,
    val badge: Color,
    val cta: Color,
    val onCta: Color,
    val good: Color,
    val danger: Color,
    val star: Color,
)

// Tesla UI kit: dark cards in Neutral 10 (#414141), light cards in a pale grey, blue for the main action.
// Cards and their tiles are 80 % opaque, so the map shows faintly through them.
private val DarkNav = NavColors(
    panel = Color(0xCC414141), tile = Color(0xCC353535), tilePressed = Color(0xFF4D4D4D),
    tileSelectedBorder = com.nexusui.launcher.ui.theme.Tesla.BlueLight, border = Color.White.copy(alpha = 0.10f),
    text = Color.White, sub = com.nexusui.launcher.ui.theme.Tesla.N30, faint = Color(0xFF8C8D8F), badge = Color(0xFF4D4D4D),
    cta = com.nexusui.launcher.ui.theme.Tesla.Blue, onCta = Color.White, good = com.nexusui.launcher.ui.theme.Tesla.Green,
    danger = com.nexusui.launcher.ui.theme.Tesla.Red, star = com.nexusui.launcher.ui.theme.Tesla.Amber,
)

private val LightNav = NavColors(
    panel = Color(0xCCE6E6E6), tile = Color(0xCCF5F5F5), tilePressed = Color(0xFFD9D9D9),
    tileSelectedBorder = com.nexusui.launcher.ui.theme.Tesla.Blue, border = Color.Black.copy(alpha = 0.08f),
    text = com.nexusui.launcher.ui.theme.Tesla.N0, sub = Color(0xFF5E5E5E), faint = com.nexusui.launcher.ui.theme.Tesla.N20, badge = Color(0xFFF5F5F5),
    cta = com.nexusui.launcher.ui.theme.Tesla.Blue, onCta = Color.White, good = Color(0xFF1C9E45),
    danger = com.nexusui.launcher.ui.theme.Tesla.RedDark, star = Color(0xFFE0A21B),
)

val navColors: NavColors @Composable get() = if (T.colors.isDark) DarkNav else LightNav

/** The kit's cards and fields have barely rounded corners. */
private val PanelShape = RoundedCornerShape(4.dp)
private val TileShape = RoundedCornerShape(3.dp)
/** Width of the floating navigation cards (prototype: ~270 px of an 840 px map). */
val NAV_CARD_W = 340.dp
/** The search card is wider, so place names and addresses have room to tell results apart. */
val SEARCH_CARD_W = 380.dp

/** Floating card over the map: frosted panel, hairline border, soft shadow (none in low-performance mode). */
@Composable
fun Modifier.navPanel(): Modifier {
    val c = navColors
    val shadow = if (LocalLowPerf.current) this else this.shadow(14.dp, PanelShape, clip = false, ambientColor = Color.Black.copy(alpha = 0.4f), spotColor = Color.Black.copy(alpha = 0.4f))
    return shadow.clip(PanelShape).background(c.panel).border(1.dp, c.border, PanelShape).blockTouches()
}

/** Prototype's navigation panel entrance: drops in from just above at 98.5 % scale, 230 ms. */
private val NavEase = CubicBezierEasing(0.2f, 0.75f, 0.25f, 1f)
fun navEnter(): EnterTransition =
    fadeIn(tween(230, easing = NavEase)) + scaleIn(tween(230, easing = NavEase), initialScale = 0.985f) +
        slideInVertically(tween(230, easing = NavEase)) { -(it * 0.04f).toInt().coerceAtMost(24) }
fun navExit(): ExitTransition =
    fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.985f) + slideOutVertically(tween(150)) { -(it * 0.03f).toInt().coerceAtMost(18) }

@Composable
private fun NavIconButton(icon: ImageVector, desc: String, size: Dp = 36.dp, tint: Color = navColors.sub, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(CircleShape).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, desc, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** Round icon badge at the start of a place row. */
@Composable
private fun Badge(icon: ImageVector, tint: Color = navColors.sub) {
    Box(Modifier.size(34.dp).clip(CircleShape).background(navColors.badge), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SectionHeader(left: String, right: String? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 4.dp)) {
        Text(left, style = TType.caption, color = navColors.faint, modifier = Modifier.weight(1f))
        right?.let { Text(it, style = TType.caption, color = navColors.faint) }
    }
}

// ------------------------------------------------------------------------------------------------ search

/** Destination search: Home / Work, then favourites and recent trips, or results as you type. */
@Composable
fun SearchPanel(state: HomeUiState, actions: HomeActions, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val c = navColors
    val s = state.search
    val focus = remember { FocusRequester() }
    val preview = LocalInspectionMode.current
    LaunchedEffect(Unit) { actions.refreshEtas(); if (!preview) runCatching { focus.requestFocus() } }
    Column(modifier.widthIn(max = SEARCH_CARD_W).navPanel().padding(12.dp)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(TileShape).background(c.tile).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = c.sub, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (s.query.isEmpty()) Text("Where to?", style = TType.body, color = c.faint)
                // The text with its cursor: reopened with earlier text, the cursor sits at the end (a plain String
                // field would start it at the first character). Text changed elsewhere (cleared, fuel search) is taken in.
                var field by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(s.query, androidx.compose.ui.text.TextRange(s.query.length))) }
                if (field.text != s.query) field = androidx.compose.ui.text.input.TextFieldValue(s.query, androidx.compose.ui.text.TextRange(s.query.length))
                BasicTextField(
                    field, { v -> field = v; if (v.text != s.query) actions.searchPlaces(v.text) }, singleLine = true, textStyle = TType.body.copy(color = c.text, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(ROUTE_LINE), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            NavIconButton(Icons.Rounded.Close, "Close search", size = 44.dp) { actions.clearSearch(); onClose() }
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            if (s.query.isBlank()) SearchHome(state, actions, onClose) else SearchResults(state, actions, onClose)
        }
        SearchFooter(state)
    }
}

@Composable
private fun ColumnScope.SearchHome(state: HomeUiState, actions: HomeActions, onClose: () -> Unit) {
    val st = state.settings
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShortcutTile(Icons.Rounded.Home, "Home", st.homeAddress, state.etaMin[st.homeAddress]) { actions.navigateHome(); onClose() }
        ShortcutTile(Icons.Rounded.Work, "Work", st.workAddress, state.etaMin[st.workAddress]) { actions.navigateWork(); onClose() }
        FuelTile { actions.findFuel() }
    }
    if (state.favourites.isNotEmpty()) {
        SectionHeader("Favourites")
        state.favourites.take(4).forEach { p ->
            PlaceRow(Icons.Rounded.Star, navColors.star, p.name, p.address, distanceTo(state, p)) { actions.previewPlace(p); onClose() }
        }
    }
    if (state.recents.isNotEmpty()) {
        SectionHeader("Recent")
        state.recents.filterNot { r -> state.favourites.any { it.sameAs(r) } }.take(5).forEach { p ->
            PlaceRow(Icons.Rounded.History, navColors.sub, p.name, p.address, distanceTo(state, p)) { actions.previewPlace(p); onClose() }
        }
    }
    if (state.favourites.isEmpty() && state.recents.isEmpty()) {
        Text(
            "Places you go and ★ favourites will show here", style = TType.caption, color = navColors.faint,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), textAlign = TextAlign.Center,
        )
    }
}

/** Fuel stations nearby (ahead on the route while navigating), listed in place of the search home. */
@Composable
private fun RowScope.FuelTile(onClick: () -> Unit) {
    val c = navColors
    Row(
        Modifier.weight(0.8f).height(58.dp).clip(TileShape).background(c.tile).pressable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.LocalGasStation, null, tint = c.sub, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text("Fuel", style = TType.button, color = c.text, maxLines = 1)
            Text("Nearby", style = TType.caption, color = c.faint, maxLines = 1)
        }
    }
}

@Composable
private fun RowScope.ShortcutTile(icon: ImageVector, label: String, address: String, etaMin: Int?, onClick: () -> Unit) {
    val c = navColors
    Row(
        Modifier.weight(1f).height(58.dp).clip(TileShape).background(c.tile).pressable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.sub, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = TType.button, color = c.text, maxLines = 1)
            Text(
                when { address.isBlank() -> "Set address"; etaMin != null -> "$etaMin min"; else -> "Saved" },
                style = TType.caption, color = c.faint, maxLines = 1,
            )
        }
    }
}

@Composable
private fun ColumnScope.SearchResults(state: HomeUiState, actions: HomeActions, onClose: () -> Unit) {
    val s = state.search
    val c = navColors
    SectionHeader("Search results", if (s.loading) "Searching…" else "${s.suggestions.size} place" + if (s.suggestions.size == 1) "" else "s")
    when {
        s.error != null -> EmptyState(s.error, "Check the connection and try again", tint = c.danger)
        s.suggestions.isEmpty() && !s.loading -> EmptyState("No places found", "Try a place name, a street or an address")
        else -> s.suggestions.forEach { sg ->
            PlaceRow(Icons.Rounded.Place, c.sub, sg.title, sg.subtitle, sg.distanceM?.let { fmtDistanceShort(it, state.mph) }) { actions.pickSuggestion(sg); onClose() }
        }
    }
}

@Composable
private fun EmptyState(title: String, hint: String, tint: Color = navColors.text) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Search, null, tint = navColors.faint, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(8.dp))
        Text(title, style = TType.button, color = tint, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(hint, style = TType.caption, color = navColors.faint, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SearchFooter(state: HomeUiState) {
    val c = navColors
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val fix = state.here != null
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (fix) TRAFFIC_JAM else c.faint))
        Spacer(Modifier.width(8.dp))
        Text(if (fix) "Current location" else "Waiting for GPS…", style = TType.caption, color = c.faint, modifier = Modifier.weight(1f))
        Text(if (state.freeNav) "Photon · © OpenStreetMap" else "Powered by Google", style = TType.caption, color = c.faint)
    }
}

private fun distanceTo(state: HomeUiState, p: Place): String? =
    state.here?.let { h -> p.latLon?.let { fmtDistanceShort(RouteMath.distanceM(h, it).toInt(), state.mph) } }

@Composable
private fun PlaceRow(icon: ImageVector, iconTint: Color, title: String, subtitle: String, trailing: String?, onClick: () -> Unit) {
    val c = navColors
    Row(
        Modifier.fillMaxWidth().clip(TileShape).pressable(onClick = onClick).padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Badge(icon, iconTint); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // Two lines each: similar names ("Iglesia Ni Cristo - Lokal ng …") differ at the end.
            Text(title, style = TType.button, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank() && subtitle != title) Text(subtitle, style = TType.caption, color = c.faint, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.let { Spacer(Modifier.width(8.dp)); Text(it, style = TType.caption, color = c.faint, maxLines = 1) }
    }
}

// ------------------------------------------------------------------------------------------------ route preview

/** After picking a place: where from and to, route choices, arrival, Start navigation. */
@Composable
fun RoutePreviewCard(state: HomeUiState, r: RouteState, actions: HomeActions, modifier: Modifier = Modifier) {
    val c = navColors
    val fav = state.favourites.any { it.sameAs(r.destination) }
    val navName = if (r.guided) "NexusUI" else if (state.settings.navApp == com.nexusui.launcher.data.NavApp.WAZE) "Waze" else "Google Maps"
    Column(modifier.width(NAV_CARD_W).navPanel().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // header
        Row(verticalAlignment = Alignment.CenterVertically) {
            NavIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back to search") { actions.endRoute(); actions.openNavApp() }
            Text("Routes", style = TType.label, color = c.sub, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            NavIconButton(Icons.Rounded.Close, "Cancel route", onClick = actions::endRoute)
        }
        // from → to
        Row(Modifier.padding(start = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).border(1.5.dp, c.faint, CircleShape))
            Spacer(Modifier.width(12.dp))
            Text("Current location", style = TType.label, color = c.sub)
        }
        Column(Modifier.padding(start = 9.5.dp, top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(2) { Box(Modifier.size(1.dp, 3.dp).background(c.faint)) }
        }
        Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(ROUTE_LINE))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.destination.name, style = TType.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (r.destination.address.isNotBlank() && r.destination.address != r.destination.name)
                    Text(r.destination.address, style = TType.caption, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            NavIconButton(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (fav) "Remove favourite" else "Add to favourites",
                tint = if (fav) c.star else c.faint) { actions.toggleFavourite(r.destination) }
        }
        Spacer(Modifier.height(12.dp))
        // route choices
        val route = r.route
        val all = r.alternatives.ifEmpty { listOfNotNull(route) }
        when {
            r.error != null -> Column(Modifier.fillMaxWidth().clip(TileShape).background(c.tile).padding(12.dp)) {
                Text(r.error, style = TType.label, color = c.danger)
                Spacer(Modifier.height(8.dp))
                Text("Try again", style = TType.button, color = c.text, modifier = Modifier.clip(TileShape).pressable { actions.previewPlace(r.destination) }.padding(vertical = 4.dp))
            }
            route == null -> Box(Modifier.fillMaxWidth().height(96.dp).clip(TileShape).background(c.tile), contentAlignment = Alignment.Center) {
                Text("Finding routes…", style = TType.label, color = c.sub)
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                all.forEachIndexed { i, alt -> RouteTile(state, alt, i, selected = i == r.selected, count = all.size) { actions.selectRoute(i) } }
            }
        }
        // arrival and range
        if (route != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(arrival(route.durationS, state.now), style = TType.caption.copy(fontWeight = FontWeight.Medium), color = c.text)
                Text(" Arrival", style = TType.caption, color = c.faint, modifier = Modifier.weight(1f))
                val range = state.fuel.rangeKm
                if (range != null) {
                    val left = (range - route.distanceM / 1000).coerceAtLeast(0)
                    Text("Range at arrival ", style = TType.caption, color = c.faint)
                    Text(if (state.mph) "${(left / 1.609).toInt()} mi" else "$left km", style = TType.caption.copy(fontWeight = FontWeight.Medium), color = c.text)
                } else if (route.hasTraffic()) {
                    Text("Some slow traffic", style = TType.caption, color = TRAFFIC_SLOW)
                }
            }
        } else Spacer(Modifier.height(8.dp))
        // start
        val ready = route != null
        Row(
            Modifier.fillMaxWidth().height(48.dp).clip(TileShape).background(if (ready) c.cta else c.cta.copy(alpha = 0.35f))
                .pressable { if (ready) actions.startRoute() },
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Navigation, null, tint = c.onCta, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Start navigation", style = TType.button, color = c.onCta, maxLines = 1)
        }
        Text(
            "Voice guidance by $navName", style = TType.caption, color = c.faint,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

/** One route choice: time, distance, and "Recommended ✓" or how it differs. */
@Composable
private fun RowScope.RouteTile(state: HomeUiState, route: RouteData, index: Int, selected: Boolean, count: Int, onClick: () -> Unit) {
    val c = navColors
    val (num, unit) = durationParts(route.durationS)
    // Selected: only a border on the plain tile, so the text keeps full contrast. Traffic is called out by the
    // orange note under the tiles, so the time stays white. A single route can't be tapped, but isn't faded.
    Column(
        Modifier.weight(1f).clip(TileShape).background(c.tile)
            .then(if (selected) Modifier.border(2.dp, c.tileSelectedBorder, TileShape) else Modifier)
            .then(if (count > 1) Modifier.pressable(onClick = onClick) else Modifier).padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(num, style = TType.display.copy(fontSize = if (count > 2) 24.sp else 28.sp), color = c.text, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Text(unit, style = TType.caption, color = c.sub, modifier = Modifier.padding(bottom = 4.dp))
        }
        Text(fmtDistance(route.distanceM, state.mph), style = TType.label, color = if (selected) c.text else c.sub, maxLines = 1)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val label = when {
                index == 0 -> "Recommended"
                route.via.isNotBlank() -> "via ${route.via}"
                else -> "Alternative"
            }
            Text(label, style = TType.caption, color = if (selected) c.text else c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (selected) { Spacer(Modifier.width(4.dp)); Icon(Icons.Rounded.Check, null, tint = c.text, modifier = Modifier.size(14.dp)) }
        }
    }
}

// ------------------------------------------------------------------------------------------------ dropped pin

/** Long-pressed spot: its address (or coordinates while that loads), how far it is, Directions / favourite / close. */
@Composable
fun PinCard(state: HomeUiState, pin: Place, actions: HomeActions, modifier: Modifier = Modifier) {
    val c = navColors
    val fav = state.favourites.any { it.sameAs(pin) }
    val away = state.here?.let { h -> pin.latLon?.let { RouteMath.distanceM(h, it).toInt() } }
    Column(modifier.width(NAV_CARD_W).navPanel().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(Icons.Rounded.LocationOn, TRAFFIC_JAM); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(pin.name, style = TType.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(away?.let { fmtDistance(it, state.mph) + " away" }, pin.address.takeIf { it.isNotBlank() && it != pin.name }).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = TType.caption, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            NavIconButton(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (fav) "Remove favourite" else "Add to favourites",
                tint = if (fav) c.star else c.faint) { actions.toggleFavourite(pin) }
            NavIconButton(Icons.Rounded.Close, "Remove pin", onClick = actions::clearPin)
        }
        Spacer(Modifier.height(12.dp))
        // Pinning Home / Work from Settings: save the spot instead of asking for directions.
        val picking = state.picking
        Row(
            Modifier.fillMaxWidth().height(46.dp).clip(TileShape).background(c.cta)
                .pressable(onClick = { if (picking != null) actions.savePinAs(picking) else actions.pinDirections() }),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            when (picking) {
                null -> Icon(Icons.Rounded.Navigation, null, tint = c.onCta, modifier = Modifier.size(18.dp).rotate(45f))
                com.nexusui.launcher.data.SavedSpot.HOME -> Icon(Icons.Rounded.Home, null, tint = c.onCta, modifier = Modifier.size(18.dp))
                com.nexusui.launcher.data.SavedSpot.WORK -> Icon(Icons.Rounded.Work, null, tint = c.onCta, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(if (picking != null) "Set as ${picking.label}" else "Directions", style = TType.button, color = c.onCta, maxLines = 1)
        }
        // Any pin: offer it as Home / Work, but only for the ones not saved yet.
        val unset = if (picking != null) emptyList()
            else com.nexusui.launcher.data.SavedSpot.entries.filter { state.settings.savedPlace(it) == null }
        if (unset.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                unset.forEach { spot ->
                    Row(
                        Modifier.weight(1f).height(40.dp).clip(TileShape).background(c.tile).pressable(onClick = { actions.savePinAs(spot) }),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (spot == com.nexusui.launcher.data.SavedSpot.HOME) Icons.Rounded.Home else Icons.Rounded.Work, null, tint = c.text, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Set as ${spot.label}", style = TType.button, color = c.text, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Top of the map while Home / Work is being pinned: what to do, and Cancel (back to Settings). */
@Composable
fun PickSpotBanner(spot: com.nexusui.launcher.data.SavedSpot, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val c = navColors
    Row(modifier.width(NAV_CARD_W).navPanel().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(if (spot == com.nexusui.launcher.data.SavedSpot.HOME) Icons.Rounded.Home else Icons.Rounded.Work, c.cta); Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Pin ${spot.label}", style = TType.title, color = c.text, maxLines = 1)
            Text("Long-press the exact spot on the map", style = TType.caption, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        NavIconButton(Icons.Rounded.Close, "Cancel", onClick = onCancel)
    }
}

/** After the car starts: the trip that wasn't finished, with Continue and ✕ (forget it). */
@Composable
fun ResumeTripCard(state: HomeUiState, trip: com.nexusui.launcher.system.SavedTrip, actions: HomeActions, modifier: Modifier = Modifier) {
    val c = navColors
    val p = trip.destination
    val away = state.here?.let { h -> p.latLon?.let { RouteMath.distanceM(h, it).toInt() } }
    Column(modifier.width(NAV_CARD_W).navPanel().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(Icons.Rounded.Navigation, c.good); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Continue to ${p.name}?", style = TType.title, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull("Trip not finished", away?.let { fmtDistance(it, state.mph) + " away" }).joinToString(" · ")
                Text(sub, style = TType.caption, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            NavIconButton(Icons.Rounded.Close, "Forget this trip", onClick = actions::dismissTrip)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().height(46.dp).clip(TileShape).background(c.cta).pressable(onClick = actions::continueTrip),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Navigation, null, tint = c.onCta, modifier = Modifier.size(18.dp).rotate(45f)); Spacer(Modifier.width(8.dp))
            Text("Continue", style = TType.button, color = c.onCta, maxLines = 1)
        }
    }
}

// ------------------------------------------------------------------------------------------------ trip

/**
 * Destination summary during the trip (Tesla kit): arrival time and destination on the left; time and distance left
 * and the fuel expected on arrival on the right; End Trip and a ••• menu (Add stop, Change destination, Avoid tolls,
 * Destination weather) below.
 */
@Composable
fun TripCard(
    state: HomeUiState, r: RouteState, actions: HomeActions, modifier: Modifier = Modifier,
    /** On the dashboard (full screen, in place of the Navigate card): this colour and shape, the size given by [modifier]. */
    cardBg: Color? = null, cardShape: androidx.compose.ui.graphics.Shape = PanelShape,
    /** Tapping the arrival and destination (not End Trip or •••): full screen's card opens the map with it. */
    onOpen: (() -> Unit)? = null,
) {
    val c = navColors
    val left = r.remainingS ?: r.route?.durationS ?: 0
    val leftM = r.remainingM ?: r.route?.distanceM ?: 0
    Column(if (cardBg != null) modifier.clip(cardShape).background(cardBg) else modifier.width(NAV_CARD_W).navPanel()) {
        Row(
            Modifier.fillMaxWidth().then(if (onOpen != null) Modifier.pressable(onClick = onOpen) else Modifier)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(arrival(left, state.now), style = TType.title.copy(fontWeight = FontWeight.SemiBold), color = c.text, maxLines = 1)
                Text(r.destination.name, style = TType.body, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                val jam = r.route?.hasTraffic() == true
                Row {
                    Text(fmtDuration(left), style = TType.button, color = if (jam) TRAFFIC_SLOW else c.text, maxLines = 1)
                    Text("  ·  " + fmtDistance(leftM, state.mph), style = TType.button, color = c.sub, maxLines = 1)
                }
                FuelOnArrival(state, leftM)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        // The buttons take what's left of a dashboard card, 50 dp on the map.
        val rowH = if (cardBg != null) Modifier.weight(1f) else Modifier.height(50.dp)
        Row(Modifier.fillMaxWidth().then(rowH), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight().pressable(onClick = actions::endRoute), contentAlignment = Alignment.Center) {
                Text("End Trip", style = TType.button, color = c.text, maxLines = 1)
            }
            Box(Modifier.size(1.dp, 26.dp).background(c.border))
            TripMenu(state, actions, Modifier.width(96.dp).fillMaxHeight())
        }
    }
}

/** "≈ 35 %" and a fuel pump: the fuel left on arrival, when the fuel level and the range are known (OBD). */
@Composable
private fun FuelOnArrival(state: HomeUiState, leftM: Int) {
    val c = navColors
    val pct = state.obd.data.fuelPct?.takeIf { com.nexusui.launcher.obd.ObdDisplay.show(state.obd.status) }
    val at = com.nexusui.launcher.obd.FuelMath.arrivalPct(pct, state.fuel.rangeKm, leftM / 1000.0) ?: return
    val (text, tint) = when {
        at < 0 -> "Not enough fuel" to c.danger
        at < com.nexusui.launcher.obd.FuelMath.LOW_FUEL_PCT -> "$at%" to FUEL_AMBER
        else -> "$at%" to c.sub
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = TType.label, color = tint, maxLines = 1)
        Spacer(Modifier.width(4.dp))
        Icon(TIcons.FuelPump, "Fuel on arrival", tint = tint, modifier = Modifier.size(16.dp))
    }
}

/** The trip's ••• menu. Avoid tolls only works with Google routing, so it is greyed out on the free map. */
@Composable
private fun TripMenu(state: HomeUiState, actions: HomeActions, modifier: Modifier) {
    val c = navColors
    var open by remember { mutableStateOf(false) }
    Box(modifier.pressable { open = true }, contentAlignment = Alignment.Center) {
        Icon(TIcons.More, "More trip options", tint = c.text, modifier = Modifier.size(22.dp))
        androidx.compose.material3.DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = if (T.colors.isDark) com.nexusui.launcher.ui.theme.Tesla.N10 else com.nexusui.launcher.ui.theme.Tesla.N80,
        ) {
            @Composable
            fun item(label: String, checked: Boolean? = null, note: String? = null, enabled: Boolean = true, onClick: () -> Unit) =
                androidx.compose.material3.DropdownMenuItem(
                    text = {
                        Column {
                            Text(label, style = TType.button, color = if (enabled) c.text else c.faint)
                            note?.let { Text(it, style = TType.caption, color = c.faint) }
                        }
                    },
                    trailingIcon = checked?.let { on -> { com.nexusui.launcher.ui.components.TSwitch(on, { if (enabled) { open = false; onClick() } }) } },
                    enabled = enabled,
                    onClick = { open = false; onClick() },
                )
            item("Add stop", onClick = actions::addStop)
            item("Change destination", onClick = actions::openNavApp)
            item("Avoid tolls", checked = state.settings.avoidTolls && !state.freeNav, note = if (state.freeNav) "Google map only" else null, enabled = !state.freeNav) {
                actions.setAvoidTolls(!state.settings.avoidTolls)
            }
        }
    }
}

@Composable
fun TrafficLegend(modifier: Modifier = Modifier) {
    val c = navColors
    Row(modifier.clip(CircleShape).background(c.panel).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(TRAFFIC_SLOW)); Spacer(Modifier.width(4.dp)); Text("Slow", style = TType.caption, color = c.sub)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(8.dp).clip(CircleShape).background(TRAFFIC_JAM)); Spacer(Modifier.width(4.dp)); Text("Heavy", style = TType.caption, color = c.sub)
    }
}

/**
 * Route overlays on the map pane. The route preview sits where search was (top, on the free side); the trip card
 * sits at the bottom; the pin card at the bottom. [start] is the side away from the map buttons.
 */
@Composable
fun RouteOverlays(state: HomeUiState, actions: HomeActions, modifier: Modifier) {
    val r = state.route
    val top = Alignment.TopStart
    val bottom = Alignment.BottomStart
    Box(modifier) {
        val previewing = r?.takeIf { it.phase == RoutePhase.PREVIEW }
        val lastPreview = remember { arrayOfNulls<RouteState>(1) }
        if (previewing != null) lastPreview[0] = previewing
        AnimatedVisibility(previewing != null, enter = navEnter(), exit = navExit(),
            modifier = Modifier.align(top).padding(horizontal = 12.dp).padding(top = STATUS_H + 4.dp)) {
            lastPreview[0]?.let { RoutePreviewCard(state, it, actions) }
        }
        val active = r?.takeIf { it.phase == RoutePhase.ACTIVE }
        val lastActive = remember { arrayOfNulls<RouteState>(1) }
        if (active != null) lastActive[0] = active
        var tripCardH by remember { androidx.compose.runtime.mutableIntStateOf(0) }
        AnimatedVisibility(active != null, enter = navEnter(), exit = navExit(),
            modifier = Modifier.align(bottom).padding(12.dp).padding(bottom = 4.dp).onSizeChanged { tripCardH = it.height }) {
            lastActive[0]?.let { TripCard(state, it, actions) }
        }
        // Traffic legend on the free side, level with the map-settings button beside it (the trip card is wide).
        if (active?.route?.hasTraffic() == true)
            TrafficLegend(
                Modifier.align(Alignment.BottomEnd).padding(end = 64.dp, bottom = 35.dp),
            )
        val pin = state.pin?.takeIf { r == null }
        val lastPin = remember { arrayOfNulls<Place>(1) }
        if (pin != null) lastPin[0] = pin
        AnimatedVisibility(pin != null, enter = navEnter(), exit = navExit(), modifier = Modifier.align(bottom).padding(12.dp).padding(bottom = 4.dp)) {
            lastPin[0]?.let { PinCard(state, it, actions) }
        }
        val offer = state.tripOffer?.takeIf { r == null && pin == null && state.picking == null }
        val lastOffer = remember { arrayOfNulls<com.nexusui.launcher.system.SavedTrip>(1) }
        if (offer != null) lastOffer[0] = offer
        AnimatedVisibility(offer != null, enter = navEnter(), exit = navExit(), modifier = Modifier.align(bottom).padding(12.dp).padding(bottom = 4.dp)) {
            lastOffer[0]?.let { ResumeTripCard(state, it, actions) }
        }
        // Low fuel (OBD): find a station; while navigating it sits above the trip card and picks a stop on the way.
        val fuelPct = state.obd.data.fuelPct?.takeIf { com.nexusui.launcher.obd.ObdDisplay.show(state.obd.status) }
        val low = fuelPct != null && fuelPct < com.nexusui.launcher.obd.FuelMath.LOW_FUEL_PCT
        var fuelDismissed by remember { mutableStateOf(false) }
        LaunchedEffect(low) { if (!low) fuelDismissed = false }
        val idle = r == null && pin == null && offer == null && state.picking == null
        val showFuel = low && !fuelDismissed && (idle || active != null) && state.search.query.isBlank()
        val density = androidx.compose.ui.platform.LocalDensity.current
        val above = if (active != null) with(density) { tripCardH.toDp() } else 0.dp
        AnimatedVisibility(showFuel, enter = navEnter(), exit = navExit(), modifier = Modifier.align(bottom).padding(12.dp).padding(bottom = 4.dp + above)) {
            LowFuelCard(state, fuelPct ?: 0, active != null, actions) { fuelDismissed = true }
        }
        // (Service reminders are in the warning card above the music card.)
    }
}

/** Fuel low (OBD): range left, Find fuel (stations ahead on the route while navigating) and ✕. */
@Composable
fun LowFuelCard(state: HomeUiState, pct: Int, navigating: Boolean, actions: HomeActions, onDismiss: () -> Unit) {
    val c = navColors
    Column(Modifier.width(NAV_CARD_W).navPanel().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Badge(Icons.Rounded.LocalGasStation, FUEL_AMBER); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Fuel low", style = TType.title, color = c.text, maxLines = 1)
                val range = state.fuel.rangeKm?.let { " · about " + fmtDistance(it * 1000, state.mph) + " left" } ?: ""
                Text("$pct%$range", style = TType.caption, color = c.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            NavIconButton(Icons.Rounded.Close, "Not now", onClick = onDismiss)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth().height(46.dp).clip(TileShape).background(c.cta).pressable(onClick = actions::findFuel),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.LocalGasStation, null, tint = c.onCta, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
            Text(if (navigating) "Find fuel on the way" else "Find fuel nearby", style = TType.button, color = c.onCta, maxLines = 1)
        }
    }
}

private val FUEL_AMBER = com.nexusui.launcher.ui.theme.Tesla.Amber

// ------------------------------------------------------------------------------------------------ turn cards

/**
 * The shared look of the next-turn card (Tesla kit's street directions): big manoeuvre icon, the distance large,
 * the street below; an optional footer line, and [below] for the turn list.
 */
@Composable
fun TurnCardFrame(
    icon: @Composable () -> Unit,
    distance: String?,
    instruction: String,
    footer: String?,
    footerRight: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    /** On the dashboard (full screen, above the trip card): this colour and shape, the size given by [modifier], and a tighter layout. */
    cardBg: Color? = null,
    cardShape: androidx.compose.ui.graphics.Shape = PanelShape,
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val c = navColors
    val compact = cardBg != null
    Column(if (compact) modifier.clip(cardShape).background(cardBg!!) else modifier.width(NAV_CARD_W - 20.dp).navPanel()) {
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
                .padding(start = 16.dp, end = 16.dp, top = if (compact) 8.dp else 16.dp, bottom = if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(if (compact) 40.dp else 46.dp), contentAlignment = Alignment.Center) { icon() }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (distance != null) Text(distance, style = TType.display.copy(fontSize = if (compact) 28.sp else 32.sp, lineHeight = if (compact) 32.sp else 36.sp, fontWeight = FontWeight.Medium), color = c.text, maxLines = 1)
                Text(instruction, style = TType.button, color = c.sub, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
            trailing?.let { Spacer(Modifier.width(8.dp)); it() }
        }
        if (footer != null || footerRight != null) {
            Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(1.dp).background(c.border))
            Row(Modifier.padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(footer.orEmpty(), style = TType.caption, color = c.sub, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (footerRight != null) { Spacer(Modifier.width(8.dp)); Text(footerRight, style = TType.caption, color = c.faint, maxLines = 1) }
            }
        }
        below()
    }
}

/** What a step shows as its street: the road, or the instruction when it has no name (or it's a roundabout exit). */
private fun stepLine(s: com.nexusui.launcher.route.Step): String = when {
    s.type == "arrive" -> "Arrive at your destination"
    s.type in setOf("roundabout", "rotary", "roundabout turn") || s.road.isBlank() -> FreeNav.instruction(s)
    else -> s.road
}

private fun shownDistance(m: Int) = if (m >= 1000) m else (m / 10) * 10

/**
 * Next-turn card for NexusUI's own guidance (free map). Tap it to open the list of the turns after it, as in the
 * Tesla kit's street directions; tap again to close it.
 */
@Composable
fun FreeTurnCard(
    state: HomeUiState, r: RouteState, modifier: Modifier = Modifier,
    /** On the dashboard (full screen): this colour and shape, no turn list; a tap does [onOpen]. */
    cardBg: Color? = null, cardShape: androidx.compose.ui.graphics.Shape = PanelShape, onOpen: (() -> Unit)? = null,
) {
    val turn = r.turn ?: return
    val c = navColors
    var open by remember { mutableStateOf(false) }
    val route = r.route
    val car = r.car
    val more = remember(open, route, r.progressSeg, car) {
        if (!open || route == null || car == null) emptyList() else FreeNav.upcoming(route, r.progressSeg, car).drop(1)
    }
    TurnCardFrame(
        icon = { Icon(TIcons.turn(turn.step.type, turn.step.modifier), null, tint = c.text, modifier = Modifier.size(42.dp)) },
        distance = fmtDistance(shownDistance(turn.distanceM), state.mph),
        instruction = stepLine(turn.step),
        footer = null,
        footerRight = null,
        modifier = modifier,
        onClick = if (cardBg != null) onOpen else ({ open = !open }),
        trailing = if (cardBg != null) null else ({
            Icon(TIcons.ChevronDown, if (open) "Hide turn list" else "Show turn list", tint = c.faint,
                modifier = Modifier.size(20.dp).rotate(if (open) 180f else 0f))
        }),
        cardBg = cardBg, cardShape = cardShape,
    ) {
        androidx.compose.animation.AnimatedVisibility(open && more.isNotEmpty()) {
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                more.forEach { t ->
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                    Row(Modifier.fillMaxWidth().height(54.dp).padding(start = 24.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(TIcons.turn(t.step.type, t.step.modifier), null, tint = c.sub, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(20.dp))
                        Text(stepLine(t.step), style = TType.button, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(fmtDistance(shownDistance(t.distanceM), state.mph), style = TType.button, color = c.sub, maxLines = 1)
                    }
                }
            }
        }
    }
}
