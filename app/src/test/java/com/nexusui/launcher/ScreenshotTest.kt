package com.nexusui.launcher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import com.nexusui.launcher.data.Settings
import com.nexusui.launcher.launcher.AppEntry
import com.nexusui.launcher.notify.MediaInfo
import com.nexusui.launcher.notify.NavCardState
import com.nexusui.launcher.notify.NavInfo
import com.nexusui.launcher.obd.ObdData
import com.nexusui.launcher.obd.ObdState
import com.nexusui.launcher.obd.ObdStatus
import com.nexusui.launcher.ui.home.HomeScreen
import com.nexusui.launcher.ui.home.HomeUiState
import com.nexusui.launcher.ui.home.NoopActions
import com.nexusui.launcher.ui.home.Overlay
import com.nexusui.launcher.ui.theme.NexusUITheme
import org.junit.Rule
import org.junit.Test
import java.time.LocalDateTime

/** Renders the dashboard on head-unit sized screens. Run: ./gradlew recordPaparazziDebug */
class ScreenshotTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5.copy(
            screenWidth = 1024, screenHeight = 600, xdpi = 160, ydpi = 160,
            density = Density.MEDIUM, orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
        ),
        showSystemUi = false,
        maxPercentDifference = 0.5,
    )


    private fun fakeApp(label: String, color: Long): AppEntry {
        val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color.toInt() }
        c.drawRoundRect(0f, 0f, 96f, 96f, 22f, 22f, p)
        p.color = 0xFFFFFFFF.toInt(); p.textSize = 44f; p.textAlign = Paint.Align.CENTER
        c.drawText(label.take(1), 48f, 63f, p)
        return AppEntry("pkg.$label/.Main", label, "pkg.$label", android.content.ComponentName("pkg.$label", ".Main"), b.asImageBitmap())
    }

    private val apps by lazy {
        listOf(
            fakeApp("Maps", 0xFF34A853), fakeApp("Waze", 0xFF33CCFF), fakeApp("Spotify", 0xFF1DB954),
            fakeApp("YouTube Music", 0xFFFF0000), fakeApp("Phone", 0xFF1A73E8), fakeApp("Settings", 0xFF5F6368),
            fakeApp("Camera", 0xFF444444), fakeApp("Chrome", 0xFFFBBC04), fakeApp("Files", 0xFF4285F4),
            fakeApp("Radio", 0xFFE91E63), fakeApp("Gallery", 0xFF9C27B0), fakeApp("Calendar", 0xFF0B8043),
        )
    }

    private fun art(): Bitmap = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint()
        for (y in 0 until 120) { p.color = android.graphics.Color.rgb(200 - y, 80 + y / 2, 60 + y); c.drawLine(0f, y.toFloat(), 120f, y.toFloat(), p) }
    }

    private fun state(nav: Boolean = false, access: Boolean = true) = HomeUiState(
        settings = Settings(pinnedApps = apps.take(5).map { it.key }, recentApps = listOf(apps[0], apps[7], apps[9], apps[10]).map { it.key }),
        live = com.nexusui.launcher.ui.home.LiveState(
            obd = ObdState(ObdStatus.DEMO, ObdData(speedKmh = 62, rpm = 2340, coolantC = 86, batteryV = 14.1, fuelPct = 62)),
            fuel = com.nexusui.launcher.obd.FuelStats(tripKm = 23.4, tripLitres = 1.9, avgKmPerL = 12.6, rangeKm = 335),
        ),
        media = MediaInfo("com.spotify.music", "Midnight Drive", "The Night Lines", art(), true, 95_000, 214_000, 0, 1f),
        nav = if (nav) NavCardState(NavInfo("com.google.android.apps.maps", "Google Maps", "300 m", "Turn right onto Ayala Ave", null, "12 min · 4.3 km · 10:42 ETA"), null, null) else null,
        notificationAccess = access,
        apps = apps,
        now = LocalDateTime.of(2026, 11, 13, 21, 41),
        locationPermission = true,
        bluetoothOn = true,
        bluetooth = com.nexusui.launcher.system.BtStatus.CONNECTED,
        wifi = com.nexusui.launcher.system.WifiStatus(true, true, 3),
        placeName = "Ayala Avenue, Makati",
    )

    private fun shot(name: String, dark: Boolean = true, content: @Composable () -> Unit) {
        paparazzi.snapshot(name) {
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalInspectionMode provides true) {
                NexusUITheme(dark = dark) { ScaledCanvas { content() } }
            }
        }
    }

    @Test fun carDark() = shot("car_full_dark") { HomeScreen(state(), NoopActions, initialMapVisible = false) }
    @Test fun carLight() = shot("car_full_light", dark = false) { HomeScreen(state(), NoopActions, initialMapVisible = false) }
    @Test fun carFullNavigating() = shot("car_full_navigating") { HomeScreen(state(nav = true), NoopActions, initialMapVisible = false) }
    @Test fun noObdGps() = shot("no_obd_gps_speed") { HomeScreen(state().withLive(obd = ObdState(ObdStatus.DISCONNECTED), gpsSpeedKmh = 47), NoopActions) }
    @Test fun noObdNoFix() = shot("no_obd_no_fix", dark = false) { HomeScreen(state().withLive(obd = ObdState(ObdStatus.DISCONNECTED), gpsSpeedKmh = null), NoopActions, initialMapVisible = false) }
    @Test fun updateToast() = shot("update_available") {
        HomeScreen(state().copy(update = com.nexusui.launcher.update.UpdateState.Available(com.nexusui.launcher.update.RemoteVersion(12, "1.0.12"))), NoopActions)
    }
    @Test fun homeDark() = shot("home_dark") { HomeScreen(state(), NoopActions) }
    /** The car panel's extra cards (trip, engine, fuel) at split-view and full-screen widths. */
    @Test fun panelCards() = shot("panel_cards") {
        val now = state().now.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val trips = listOf(
            com.nexusui.launcher.system.Trip(now - 26 * 3_600_000L, now - 25 * 3_600_000L, 31.2, 2.6),
            com.nexusui.launcher.system.Trip(now - 3 * 3_600_000L, now - 3 * 3_600_000L + 1_380_000L, 12.4, 1.1),
        )
        val st = state().copy(trips = trips, diag = com.nexusui.launcher.obd.DiagState(stored = listOf("P0171")))
        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().background(com.nexusui.launcher.ui.theme.T.colors.appBg).padding(16.dp)) {
            androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.width(300.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    com.nexusui.launcher.ui.home.TripCard(st, false); com.nexusui.launcher.ui.home.EngineCard(st, NoopActions); com.nexusui.launcher.ui.home.FuelCard(st, NoopActions)
                }
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.width(620.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    com.nexusui.launcher.ui.home.TripCard(st, true); com.nexusui.launcher.ui.home.EngineCard(st, NoopActions); com.nexusui.launcher.ui.home.FuelCard(st, NoopActions)
                }
            }
        }
    }
    @Test fun destinationWeather() = shot("status_destination_weather") {
        val now = System.currentTimeMillis()
        HomeScreen(state().copy(
            weather = com.nexusui.launcher.system.Weather(31.0, com.nexusui.launcher.system.WeatherKind.PARTLY_CLOUDY, true, now),
            settings = state().settings.copy(fuelAsRange = true),
        ), NoopActions)
    }
    @Test fun homeLight() = shot("home_light", dark = false) { HomeScreen(state(), NoopActions) }
    @Test fun homeNavigatingDark() = shot("home_navigating_dark") { HomeScreen(state(nav = true), NoopActions) }
    @Test fun homeNoAccess() = shot("home_first_run") { HomeScreen(state(access = false).copy(media = null), NoopActions) }
    @Test fun appDrawer() = shot("app_drawer") { HomeScreen(state(), NoopActions, initialOverlay = Overlay.APPS) }
    @Test fun musicPanel() = shot("music_panel") { HomeScreen(state(), NoopActions, initialOverlay = Overlay.MUSIC) }
    @Test fun settings() = shot("settings_display") { HomeScreen(state(), NoopActions, initialOverlay = Overlay.SETTINGS) }
    @Test fun weatherAndViews() = shot("weather_single_view", dark = false) {
        val s = state()
        HomeScreen(
            s.copy(
                weather = com.nexusui.launcher.system.Weather(31.4, com.nexusui.launcher.system.WeatherKind.PARTLY_CLOUDY, true, 0),
            ),
            NoopActions, initialMapVisible = false,
        )
    }
    @Test fun diagnostics() = shot("settings_car") {
        val s = state()
        HomeScreen(
            s.withLive(
                obd = s.obd.copy(data = s.obd.data.copy(loadPct = 34, throttlePct = 18, intakeC = 34, mafGs = 6.2, timingDeg = 21.5, stftPct = -1.6, unsupported = setOf("07"))),
            ).copy(
                diag = com.nexusui.launcher.obd.DiagState(milOn = true, stored = listOf("P0171", "P1349"), pending = emptyList()),
            ),
            NoopActions, initialOverlay = Overlay.SETTINGS, initialSettings = com.nexusui.launcher.ui.settings.Section.SERVICE,
        )
    }
    @Test fun incomingCall() = shot("call_incoming") {
        HomeScreen(state().copy(call = com.nexusui.launcher.ui.home.CallUi(ringing = true, caller = "Maria Santos", startedAtMs = null)), NoopActions)
    }
    @Test fun activeCall() = shot("call_active", dark = false) {
        HomeScreen(state().copy(call = com.nexusui.launcher.ui.home.CallUi(ringing = false, caller = "+63 917 123 4567", startedAtMs = null, muted = true, canSwitchAudio = true)), NoopActions, initialMapVisible = false)
    }
    @Test fun headlights() = shot("headlights") {
        HomeScreen(
            state().withLive(obd = ObdState(ObdStatus.DISCONNECTED), gpsSpeedKmh = 38).copy(
                lights = com.nexusui.launcher.system.LightsState(on = true),
            ),
            NoopActions,
        )
    }
    // Headlight detection set up, lights off: the grey "lights" lamp.
    @Test fun headlightsOff() = shot("headlights_off", dark = false) {
        val st = state().withLive(obd = ObdState(ObdStatus.DISCONNECTED), gpsSpeedKmh = 38)
        HomeScreen(st.copy(settings = st.settings.copy(lightsSource = com.nexusui.launcher.system.LightsSource.NightMode.encode())), NoopActions)
    }
    @Test fun settingsPermissions() = shot("settings_permissions") {
        HomeScreen(state(), NoopActions, initialOverlay = Overlay.SETTINGS, initialSettings = com.nexusui.launcher.ui.settings.Section.SOFTWARE)
    }
    @Test fun lowFuel() = shot("fuel_low", dark = false) {
        val st = state()
        HomeScreen(st.withLive(obd = st.obd.copy(data = st.obd.data.copy(fuelPct = 9)), fuel = st.fuel.copy(rangeKm = 48)), NoopActions)
    }
    @Test fun musicQueue() = shot("music_queue") {
        val st = state()
        val titles = listOf("Midnight Drive" to "The Night Lines", "Coastal Highway" to "Paper Lanterns", "Slow Burn" to "Mira Vale",
            "静かな夜" to "Kumo", "Long Way Home" to "The Night Lines", "Afterglow" to "Sun Theory")
        val colors = listOf(0xFFB0524A, 0xFF3E6AE1, 0xFF25A06B, 0xFF8E5BD8, 0xFFD89B2B, 0xFF2B8FD8)
        val queue = titles.mapIndexed { i, (t, a) ->
            com.nexusui.launcher.notify.QueueEntry(i + 1L, t, a, android.graphics.Bitmap.createBitmap(40, 40, android.graphics.Bitmap.Config.ARGB_8888).also { it.eraseColor(colors[i].toInt()) }, null, 180_000L + i * 23_000L)
        }
        HomeScreen(st.copy(media = st.media!!.copy(queue = queue, activeQueueId = 1, shuffleOn = false, repeatMode = 2)), NoopActions, initialOverlay = Overlay.MUSIC)
    }
    @Test fun settingsNavigation() = shot("settings_navigation") {
        HomeScreen(state().copy(hasGoogleKey = true), NoopActions, initialOverlay = Overlay.SETTINGS, initialSettings = com.nexusui.launcher.ui.settings.Section.NAVIGATION)
    }
    private fun routeState() = state().copy(
        hasGoogleKey = true,
        settings = state().settings.copy(homeAddress = "123 Mabini St, Makati", workAddress = "Ayala Ave, Makati"),
        etaMin = mapOf("123 Mabini St, Makati" to 22, "Ayala Ave, Makati" to 35),
        favourites = listOf(com.nexusui.launcher.route.Place("Gym", "Bonifacio Global City")),
        recents = listOf(com.nexusui.launcher.route.Place("SM Megamall", "Ortigas Center, Mandaluyong"), com.nexusui.launcher.route.Place("NAIA Terminal 3", "Pasay City")),
    )
    private val demoRoute = com.nexusui.launcher.route.RouteData(
        listOf(com.nexusui.launcher.route.LatLon(14.55, 121.02), com.nexusui.launcher.route.LatLon(14.585, 121.056)), 1080, 7400, "EDSA",
        listOf(com.nexusui.launcher.route.TrafficSpan(0, 1, com.nexusui.launcher.route.Traffic.SLOW)),
    )
    @Test fun routeSearch() = shot("route_search") {
        HomeScreen(routeState().copy(search = com.nexusui.launcher.route.SearchState("sm mega", listOf(
            com.nexusui.launcher.route.Suggestion("a", "SM Megamall", "EDSA cor. Doña Julia Vargas Ave, Mandaluyong", 7400),
            com.nexusui.launcher.route.Suggestion("b", "SM Megamall Cinema", "Building A, SM Megamall, Mandaluyong", 7500),
        ))), NoopActions, initialOverlay = Overlay.SEARCH)
    }
    @Test fun routeRecents() = shot("route_search_recents", dark = false) { HomeScreen(routeState(), NoopActions, initialOverlay = Overlay.SEARCH) }
    private val altRoute = com.nexusui.launcher.route.RouteData(demoRoute.points, 1260, 9100, "C-5", emptyList())
    private fun previewState() = routeState().copy(route = com.nexusui.launcher.route.RouteState(
        com.nexusui.launcher.route.Place("SM Megamall", "Ortigas Center, Mandaluyong", placeId = "a"), com.nexusui.launcher.route.RoutePhase.PREVIEW, demoRoute,
        alternatives = listOf(demoRoute, altRoute), loading = false))
    // Settings → Home → pin: banner on the map, and the pin card saves the spot as Home.
    @Test fun pinHomeOnMap() = shot("pin_home_on_map") {
        HomeScreen(routeState().copy(picking = com.nexusui.launcher.data.SavedSpot.HOME,
            pin = com.nexusui.launcher.route.Place("123 Mabini St", "Makati, Metro Manila", 14.55, 121.02)), NoopActions)
    }
    // Any dropped pin offers Home / Work while they aren't saved yet.
    @Test fun pinOffersHomeWork() = shot("pin_offers_home_work", dark = false) {
        HomeScreen(state().copy(hasGoogleKey = true,
            pin = com.nexusui.launcher.route.Place("123 Mabini St", "Makati, Metro Manila", 14.55, 121.02)), NoopActions)
    }
    @Test fun settingsHomePinned() = shot("settings_home_pinned", dark = false) {
        HomeScreen(routeState().copy(settings = routeState().settings.copy(homePos = com.nexusui.launcher.route.LatLon(14.55, 121.02))),
            NoopActions, initialOverlay = Overlay.SETTINGS, initialSettings = com.nexusui.launcher.ui.settings.Section.NAVIGATION)
    }
    // Only one route, with slow traffic: full-contrast text, border-only highlight.
    @Test fun routePreviewSingle() = shot("route_preview_single") {
        HomeScreen(routeState().copy(route = com.nexusui.launcher.route.RouteState(
            com.nexusui.launcher.route.Place("Home", "123 Mabini St, Makati"), com.nexusui.launcher.route.RoutePhase.PREVIEW, demoRoute,
            alternatives = listOf(demoRoute), loading = false)), NoopActions)
    }
    @Test fun routePreview() = shot("route_preview") { HomeScreen(previewState(), NoopActions) }
    @Test fun routePreviewLight() = shot("route_preview_light", dark = false) { HomeScreen(previewState(), NoopActions) }
    @Test fun routeNoResults() = shot("route_search_empty") {
        HomeScreen(routeState().copy(search = com.nexusui.launcher.route.SearchState("asdasdasd")), NoopActions, initialOverlay = Overlay.SEARCH)
    }
    @Test fun routeActive() = shot("route_active", dark = false) {
        HomeScreen(state(nav = true).copy(hasGoogleKey = true, route = com.nexusui.launcher.route.RouteState(
            com.nexusui.launcher.route.Place("SM Megamall", "Ortigas Center"), com.nexusui.launcher.route.RoutePhase.ACTIVE, demoRoute, loading = false, remainingM = 6100, remainingS = 900)), NoopActions)
    }
    // Full screen during a trip: the destination card (End Trip) in the Navigate card's place.
    @Test fun routeActiveFull() = shot("route_active_full", dark = false) {
        HomeScreen(state(nav = true).copy(hasGoogleKey = true, route = com.nexusui.launcher.route.RouteState(
            com.nexusui.launcher.route.Place("SM Megamall", "Ortigas Center"), com.nexusui.launcher.route.RoutePhase.ACTIVE, demoRoute, loading = false, remainingM = 6100, remainingS = 900)),
            NoopActions, initialMapVisible = false)
    }
    // Customize: the window says what to do, the dock shows My Apps (with ×) and Recent Apps.
    @Test fun appsCustomize() = shot("apps_customize") {
        val st = state()
        HomeScreen(st.copy(settings = st.settings.copy(pinnedApps = listOf(apps[0].key, apps[2].key), recentApps = listOf(apps[4].key))), NoopActions,
            initialOverlay = Overlay.APPS, initialCustomising = true)
    }
    @Test fun lastPlayed() = shot("music_last_played") {
        val st = state()
        HomeScreen(st.copy(media = null, lastMedia = st.media!!.copy(packageName = "com.google.android.apps.youtube.music", isPlaying = false)), NoopActions)
    }
    @Test fun quickTrayCustomise() = shot("app_drawer_customise") {
        com.nexusui.launcher.ui.home.AppDrawer(
            apps = apps, pinned = listOf(apps[0].key), onLaunch = {}, onTogglePin = {}, onClose = {},
            tray = listOf(com.nexusui.launcher.ui.home.QuickAction.NAVIGATE, com.nexusui.launcher.ui.home.QuickAction.FUEL, com.nexusui.launcher.ui.home.QuickAction.MUSIC),
            customise = true, modifier = androidx.compose.ui.Modifier.size(760.dp, 430.dp),
        )
    }
    @Test fun brightness() = shot("brightness_popup") { HomeScreen(state().copy(brightness = 72), NoopActions, initialOverlay = Overlay.BRIGHTNESS) }
    @Test fun appMenu() = shot("app_drawer_menu") {
        com.nexusui.launcher.ui.home.AppDrawer(
            apps = apps.map { it.copy(removable = true) }, pinned = listOf(apps[0].key), onLaunch = {}, onTogglePin = {}, onClose = {},
            initialMenu = apps[2].copy(removable = true),
            modifier = androidx.compose.ui.Modifier.size(760.dp, 430.dp),
        )
    }
    private fun queued(): HomeUiState {
        val st = state()
        val q = listOf("Midnight Drive" to "The Night Lines", "Coastal Highway" to "Paper Lanterns", "Slow Burn" to "Mira Vale", "Afterglow" to "Sun Theory")
            .mapIndexed { i, (t, a) -> com.nexusui.launcher.notify.QueueEntry(i + 1L, t, a, null, null, 200_000L + i * 17_000L) }
        return st.copy(media = st.media!!.copy(queue = q, activeQueueId = 1))
    }
    @Test fun cardPlayerSplit() = shot("music_card_player") { HomeScreen(queued(), NoopActions, initialOverlay = Overlay.MUSIC) }
    // Full screen's music card: shuffle and repeat beside the song.
    @Test fun musicCardFull() = shot("music_card_full", dark = false) {
        val st = queued()
        HomeScreen(st.copy(media = st.media!!.copy(shuffleOn = true, repeatMode = 0)), NoopActions, initialMapVisible = false)
    }
    @Test fun musicPlayerLight() = shot("music_player_light", dark = false) { HomeScreen(queued(), NoopActions, initialOverlay = Overlay.MUSIC) }
    @Test fun freeGuidance() = shot("free_nav_turn") {
        val pts = listOf(com.nexusui.launcher.route.LatLon(14.55, 121.02), com.nexusui.launcher.route.LatLon(14.56, 121.03), com.nexusui.launcher.route.LatLon(14.585, 121.056))
        val step = com.nexusui.launcher.route.Step("turn", "right", "EDSA", 1)
        HomeScreen(state().copy(freeNav = true, route = com.nexusui.launcher.route.RouteState(
            com.nexusui.launcher.route.Place("SM Megamall", "Ortigas Center"), com.nexusui.launcher.route.RoutePhase.ACTIVE,
            com.nexusui.launcher.route.RouteData(pts, 1080, 7400, "EDSA", emptyList(), listOf(step)), loading = false,
            remainingM = 6100, remainingS = 900, guided = true, turn = com.nexusui.launcher.route.Turn(step, 320))), NoopActions)
    }
    @Test fun notifications() = shot("notifications") {
        val now = java.time.LocalDateTime.of(2026, 11, 13, 21, 41).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        HomeScreen(state().copy(
            cell = com.nexusui.launcher.system.CellStatus(3, "4G"),
            inbox = listOf(
                com.nexusui.launcher.notify.InboxItem("a", apps[1].packageName, "Maria", "On my way, see you at 7", now - 4 * 60_000, null),
                com.nexusui.launcher.notify.InboxItem("b", apps[5].packageName, "Car wash reminder", "Tomorrow 9:00", now - 2 * 3_600_000, null),
            ),
        ), NoopActions, initialOverlay = Overlay.NOTIFICATIONS)
    }
    // Full screen status bar with everything on: notifications · profile · Wi-Fi · hotspot · Bluetooth · signal.
    @Test fun statusProfile() = shot("status_profile") {
        val st = state()
        HomeScreen(st.copy(
            settings = st.settings.copy(profileName = "Fer"),
            wifi = com.nexusui.launcher.system.WifiStatus(true, true, 3, hotspot = true),
            cell = com.nexusui.launcher.system.CellStatus(3, "4G"),
            inbox = listOf(com.nexusui.launcher.notify.InboxItem("a", apps[1].packageName, "Maria", "On my way", 0L, null)),
        ), NoopActions, initialMapVisible = false)
    }
    @Test fun settingsProfile() = shot("settings_profile", dark = false) {
        val st = state()
        HomeScreen(st.copy(settings = st.settings.copy(profileAccount = "someone@gmail.com")), NoopActions,
            initialOverlay = Overlay.SETTINGS, initialSettings = com.nexusui.launcher.ui.settings.Section.PROFILE)
    }
    @Test fun settingsLight() = shot("settings_display_light", dark = false) { HomeScreen(state(), NoopActions, initialOverlay = Overlay.SETTINGS) }

    // Status bar popups. The home screen shows where they open; the details (read from Android
    // at runtime) are rendered through each popup's content with sample data.
    private val fetched = LocalDateTime.of(2026, 11, 13, 21, 20).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val sampleWeather = com.nexusui.launcher.system.Weather(
        27.6, com.nexusui.launcher.system.WeatherKind.PARTLY_CLOUDY, false, fetched,
        feelsC = 30.9, humidityPct = 84, windKmh = 9.4,
        hourly = listOf(22 to 27.1, 23 to 26.8, 0 to 26.4, 1 to 26.0, 2 to 25.7, 3 to 25.5).mapIndexed { i, (h, t) ->
            com.nexusui.launcher.system.HourForecast(h, t, if (i in 2..3) com.nexusui.launcher.system.WeatherKind.RAIN else com.nexusui.launcher.system.WeatherKind.CLOUDY, false, listOf(5, 20, 60, 45, 10, 0)[i])
        },
    )
    @Test fun weatherPopup() = shot("status_weather") { HomeScreen(state().copy(weather = sampleWeather), NoopActions, initialOverlay = Overlay.WEATHER) }
    @Test fun weatherPopupFull() = shot("status_weather_full", dark = false) {
        HomeScreen(state().copy(weather = sampleWeather), NoopActions, initialOverlay = Overlay.WEATHER, initialMapVisible = false)
    }
    @Test fun bluetoothPopup() = shot("status_bluetooth") {
        com.nexusui.launcher.ui.home.BluetoothPageContent(
            com.nexusui.launcher.system.BtStatus.CONNECTED,
            com.nexusui.launcher.system.BtDetails(
                com.nexusui.launcher.system.BtStatus.CONNECTED,
                listOf(
                    com.nexusui.launcher.system.BtDevice("Pixel 8", true),
                    com.nexusui.launcher.system.BtDevice("Galaxy A54", false),
                    com.nexusui.launcher.system.BtDevice("OBDII", false),
                ),
            ),
            openSettings = {},
        )
    }
    @Test fun wifiPopup() = shot("status_wifi") {
        com.nexusui.launcher.ui.home.WifiPageContent(
            com.nexusui.launcher.system.WifiStatus(true, true, 3),
            com.nexusui.launcher.system.WifiDetails(
                com.nexusui.launcher.system.WifiStatus(true, true, 3), "Avanza Hotspot",
                listOf(
                    com.nexusui.launcher.system.WifiNetwork("Jollibee Free WiFi", 3, false),
                    com.nexusui.launcher.system.WifiNetwork("PLDTHOMEFIBR_5G", 2, true),
                    com.nexusui.launcher.system.WifiNetwork("Globe_LTE_ABCD", 1, true),
                ),
            ),
            openSettings = {},
        )
    }
    @Test fun wifiPopupNoLocation() = shot("status_wifi_no_location", dark = false) {
        com.nexusui.launcher.ui.home.WifiPageContent(
            com.nexusui.launcher.system.WifiStatus(true, true, 2),
            com.nexusui.launcher.system.WifiDetails(com.nexusui.launcher.system.WifiStatus(true, true, 2), canScan = false),
            openSettings = {},
        )
    }
    @Test fun cellPopup() = shot("status_mobile") {
        com.nexusui.launcher.ui.home.CellPageContent(
            com.nexusui.launcher.system.CellStatus(3, "4G"),
            com.nexusui.launcher.system.CellDetails(com.nexusui.launcher.system.CellStatus(3, "4G"), "Smart", roaming = false),
            openSettings = {},
        )
    }
}
