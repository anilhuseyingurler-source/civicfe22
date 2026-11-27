package com.nexusui.launcher.ui.home

import com.nexusui.launcher.data.Settings
import com.nexusui.launcher.launcher.AppEntry
import com.nexusui.launcher.notify.MediaInfo
import com.nexusui.launcher.notify.NavCardState
import com.nexusui.launcher.obd.ObdState
import com.nexusui.launcher.system.VolumeState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDateTime

/** The call shown on the dashboard. */
data class CallUi(
    val ringing: Boolean,
    val caller: String,
    /** When the call was answered (epoch ms), for the timer. */
    val startedAtMs: Long?,
    val muted: Boolean = false,
    val canSwitchAudio: Boolean = false,
)

/**
 * Values that change several times a second: engine data, GPS and trip fuel. They live in snapshot
 * state instead of [HomeUiState], so a new reading only redraws the widgets that show it (speed,
 * callouts, map camera), not the whole home screen. The same instance is kept for the app's life.
 */
@Stable
class LiveState(
    obd: ObdState = ObdState(),
    fuel: com.nexusui.launcher.obd.FuelStats = com.nexusui.launcher.obd.FuelStats(),
    gpsSpeedKmh: Int? = null,
    locationLat: Double? = null,
    locationLon: Double? = null,
    locationBearing: Float? = null,
) {
    var obd by mutableStateOf(obd)
    var fuel by mutableStateOf(fuel)
    var gpsSpeedKmh by mutableStateOf(gpsSpeedKmh)
    var locationLat by mutableStateOf(locationLat)
    var locationLon by mutableStateOf(locationLon)
    var locationBearing by mutableStateOf(locationBearing)
}

data class HomeUiState(
    val settings: Settings = Settings(),
    /** Fast-changing values; read them through [obd], [fuel], [gpsSpeedKmh] and the location fields. */
    val live: LiveState = LiveState(),
    val media: MediaInfo? = null,
    /** Last YouTube Music / Spotify song, shown when nothing is playing (e.g. after the head unit restarts). */
    val lastMedia: MediaInfo? = null,
    /** Play was pressed on the last song and we're waiting for the app to start. */
    val resumingMedia: Boolean = false,
    val nav: NavCardState? = null,
    val notificationAccess: Boolean = false,
    val apps: List<AppEntry> = emptyList(),
    val volume: VolumeState = VolumeState(7, 15, false),
    /** Updated once a minute (the clock shows hours and minutes). */
    val now: LocalDateTime = LocalDateTime.now(),
    /** Google map can run: API key built in and Google Play services present. */
    /** The user added a Google API key in Settings. */
    val hasGoogleKey: Boolean = false,
    val locationPermission: Boolean = false,
    val bluetoothOn: Boolean = false,
    val bluetooth: com.nexusui.launcher.system.BtStatus = com.nexusui.launcher.system.BtStatus.OFF,
    val wifi: com.nexusui.launcher.system.WifiStatus = com.nexusui.launcher.system.WifiStatus(false, false, 0),
    val isDefaultLauncher: Boolean = true,
    val update: com.nexusui.launcher.update.UpdateState = com.nexusui.launcher.update.UpdateState.Idle,
    /** Downloadable 3D cars (Settings → Car → 3D model). */
    val carModels: com.nexusui.launcher.car.CarModelsState = com.nexusui.launcher.car.CarModelsState(),
    /** Update toast hidden for this versionCode (user tapped Later). */
    val updateDismissedCode: Int = 0,
    val appVersion: String = "",
    val weather: com.nexusui.launcher.system.Weather? = null,
    val diag: com.nexusui.launcher.obd.DiagState = com.nexusui.launcher.obd.DiagState(),
    val lights: com.nexusui.launcher.system.LightsState = com.nexusui.launcher.system.LightsState(),
    val call: CallUi? = null,
    val callPermission: Boolean = false,
    /** "Display over other apps": lets the dashboard come back after Start opens Google Maps. */
    val returnPermission: Boolean = false,
    /** Current screen brightness %, whether it's the night level, and whether NexusUI may change it. */
    val brightness: Int = 50,
    val brightnessNight: Boolean = false,
    val brightnessAllowed: Boolean = true,
    /** Package that last posted a call notification (Settings readout). */
    val callSource: String? = null,
    // dashboard route (Google search + Routes)
    val route: com.nexusui.launcher.route.RouteState? = null,
    val search: com.nexusui.launcher.route.SearchState = com.nexusui.launcher.route.SearchState(),
    val recents: List<com.nexusui.launcher.route.Place> = emptyList(),
    val favourites: List<com.nexusui.launcher.route.Place> = emptyList(),
    /** Spot long-pressed on the map (pin card shown), null when none. */
    val pin: com.nexusui.launcher.route.Place? = null,
    /** Home / Work being pinned on the map (from Settings), null otherwise. */
    val picking: com.nexusui.launcher.data.SavedSpot? = null,
    /** Drive minutes to Home / Work, keyed by address. */
    val etaMin: Map<String, Int> = emptyMap(),
    /** Free map: OpenStreetMap search/routing and NexusUI's own spoken guidance. */
    val freeNav: Boolean = false,
    /** The unit has an equaliser to open (Android's panel or its own sound app): the music player shows the button. */
    val equalizerAvailable: Boolean = false,
    /** Mobile signal (SIM head units only). */
    val cell: com.nexusui.launcher.system.CellStatus? = null,
    /** Notifications for the status-bar bell. */
    val inbox: List<com.nexusui.launcher.notify.InboxItem> = emptyList(),
    /** Low-performance mode is on (set, or detected for this head unit). */
    val lowPerf: Boolean = false,
    /** RAM and cores of this head unit, for Settings. */
    val deviceSpec: com.nexusui.launcher.system.DeviceSpec? = null,
    /** Unfinished trip offered after the car starts ("Continue to X?"), null when none. */
    val tripOffer: com.nexusui.launcher.system.SavedTrip? = null,
    /** Saved offline map areas (free map). */
    val offlineAreas: List<com.nexusui.launcher.map.OfflineArea> = emptyList(),
    /** Trip log (oldest first), all distance ever logged (km), and the drive under way (km so far). */
    val trips: List<com.nexusui.launcher.system.Trip> = emptyList(),
    val loggedKm: Double = 0.0,
    val currentTripKm: Double? = null,
    /** Maintenance: odometer (null until read once), tracked items soonest first, and those put off until the next start. */
    val odometerKm: Int? = null,
    val maintenance: com.nexusui.launcher.system.Maintenance = com.nexusui.launcher.system.Maintenance(),
    val serviceDue: List<com.nexusui.launcher.system.ServiceDue> = emptyList(),
    val serviceSnoozed: Set<com.nexusui.launcher.system.ServiceItem> = emptySet(),
    /** Bumped to open the destination search (e.g. "find a gas station" said by voice). */
    val searchRequest: Int = 0,
    /** Street and town the car is in (OpenStreetMap), for the map's corner; null until known. */
    val placeName: String? = null,
) {
    // Reading these in a composable redraws only that composable when they change.
    val obd: ObdState get() = live.obd
    val fuel: com.nexusui.launcher.obd.FuelStats get() = live.fuel
    /** Speed from GPS (km/h), null without a fresh fix. Used when no OBD adapter is connected. */
    val gpsSpeedKmh: Int? get() = live.gpsSpeedKmh
    val locationLat: Double? get() = live.locationLat
    val locationLon: Double? get() = live.locationLon
    /** GPS course over ground (degrees), for the heading-up Google map. */
    val locationBearing: Float? get() = live.locationBearing

    /** A copy with its own live values (previews and tests). */
    fun withLive(
        obd: ObdState = this.obd,
        fuel: com.nexusui.launcher.obd.FuelStats = this.fuel,
        gpsSpeedKmh: Int? = this.gpsSpeedKmh,
        locationLat: Double? = this.locationLat,
        locationLon: Double? = this.locationLon,
        locationBearing: Float? = this.locationBearing,
    ) = copy(live = LiveState(obd, fuel, gpsSpeedKmh, locationLat, locationLon, locationBearing))
}

/** Route search and drawing: free services, or Google with the user's key. */
val HomeUiState.routesEnabled: Boolean
    get() = freeNav || (hasGoogleKey && settings.mapEngine == com.nexusui.launcher.data.MapEngine.GOOGLE)

/** Second line under the song title: artist, or "Last played" / "Starting …" for a remembered song. */
fun HomeUiState.musicSubtitle(appLabel: String?): String? {
    val live = media
    val last = lastMedia
    return when {
        live != null -> live.artist.ifBlank { null }
        last == null -> null
        resumingMedia -> "Starting ${appLabel ?: "music"}…"
        else -> "Last played" + (last.artist.ifBlank { null }?.let { " · $it" } ?: "")
    }
}

/** A route is being followed: NexusUI's own guidance, or Google Maps / Waze navigating (their turn card shows). */
val HomeUiState.isNavigating: Boolean
    get() = route?.phase == com.nexusui.launcher.route.RoutePhase.ACTIVE || (nav != null && route?.phase != com.nexusui.launcher.route.RoutePhase.PREVIEW)

/** Speed shown on screen and used by the map: OBD when it has live data, otherwise GPS. */
val HomeUiState.displaySpeedKmh: Int?
    get() = (if (com.nexusui.launcher.obd.ObdDisplay.show(obd.status)) obd.data.speedKmh else null) ?: gpsSpeedKmh

/** Everything the UI can ask for. Default no-ops keep previews and screenshot tests simple. */
interface HomeActions {
    fun launch(app: AppEntry) {}
    fun togglePin(app: AppEntry) {}
    fun appInfo(app: AppEntry) {}
    fun setBrightness(percent: Int) {}
    fun requestBrightnessPermission() {}
    fun uninstallApp(app: AppEntry) {}
    fun movePin(key: String, delta: Int) {}
    /** Customize: pin [key] at [index] in the dock (moved there if already pinned). */
    fun pinAt(key: String, index: Int) {}
    fun playPause() {}
    fun next() {}
    fun previous() {}
    fun seekTo(ms: Long) {}
    fun toggleShuffle() {}
    fun cycleRepeat() {}
    fun playQueueItem(id: Long) {}
    fun openMediaApp() {}
    fun openNavApp() {}
    fun navigateHome() {}
    fun navigateWork() {}
    fun openNavCard() {}
    /** Gear on the map: Settings → Navigation (handled by the home screen). */
    fun openMapSettings() {}
    /** Tap on the music card: player over the car panel (handled by the home screen). */
    fun openCardPlayer() {}
    fun openInbox(item: com.nexusui.launcher.notify.InboxItem) {}
    fun dismissInbox(item: com.nexusui.launcher.notify.InboxItem) {}
    fun dismissAllInbox() {}
    fun volumeStep(up: Boolean) {}
    fun setVolume(level: Int) {}
    fun toggleMute() {}
    fun requestNotificationAccess() {}
    fun requestLocation() {}
    fun setDefaultLauncher() {}
    fun openAndroidSettings() {}
    // Status bar popups: details are read when a popup is open; the settings pages are Android's own.
    suspend fun bluetoothDetails(): com.nexusui.launcher.system.BtDetails? = null
    fun wifiDetails(scan: Boolean): com.nexusui.launcher.system.WifiDetails? = null
    fun cellDetails(): com.nexusui.launcher.system.CellDetails? = null
    fun openBluetoothSettings() {}
    fun openWifiSettings() {}
    fun openMobileSettings() {}
    fun startUpdate() {}
    fun dismissUpdate() {}
    fun checkForUpdates() {}
    // settings
    fun setTheme(mode: com.nexusui.launcher.ui.theme.ThemeMode) {}
    fun setSpeedUnit(u: com.nexusui.launcher.data.SpeedUnit) {}
    fun setTempUnit(u: com.nexusui.launcher.data.TempUnit) {}
    fun setShowTime(on: Boolean) {}
    fun setShowDate(on: Boolean) {}
    fun setTimeFormat(f: com.nexusui.launcher.data.TimeFormat) {}
    fun setDateFormat(f: com.nexusui.launcher.data.DateFormat) {}
    fun setDriveLanes(on: Boolean) {}
    fun setDrivePath(on: Boolean) {}
    fun setDriveChase(on: Boolean) {}
    fun setDriveSteer(on: Boolean) {}
    fun setCarAngles(a: com.nexusui.launcher.ui.home.CarFraming.CarAngles) {}
    fun setFloorColor(argb: Int) {}
    fun setNavApp(a: com.nexusui.launcher.data.NavApp) {}
    fun setPerfMode(m: com.nexusui.launcher.data.PerfMode) {}
    fun setHome(addr: String) {}
    fun setWork(addr: String) {}
    fun setObdSource(s: com.nexusui.launcher.data.ObdSourceType) {}
    fun pickObdDevice(addr: String, name: String, ble: Boolean = false) {}
    /** Nearby Bluetooth LE devices (address to name) while collected; null = a permission was asked for, search again after. */
    fun scanBleObd(): kotlinx.coroutines.flow.Flow<List<Pair<String, String>>>? = null
    fun bondedDevices(): List<Pair<String, String>> = emptyList()
    fun setCar3d(on: Boolean) {}
    // 3D car models
    fun setCarModel(id: String) {}
    fun setShowFps(on: Boolean) {}
    /** Developer mode: 8 taps on the profile in Settings turn it on; off in Settings → Developer. */
    fun setDeveloperMode(on: Boolean) {}
    /** Developer mode: headlights forced on / off, or as the car reports them. */
    fun setHeadlightTest(t: com.nexusui.launcher.data.HeadlightTest) {}
    fun refreshCarModels() {}
    /** The car's pictures in [paint] (for head units that show pictures instead of the 3D car). */
    fun fetchCarPictures(carId: String, paint: com.nexusui.launcher.data.CarPaint) {}
    fun downloadCarModel(m: com.nexusui.launcher.car.CarModel) {}
    fun cancelCarModel(id: String) {}
    fun deleteCarModel(id: String) {}
    fun setCarPaint(p: com.nexusui.launcher.data.CarPaint) {}
    fun setCarPaintCustom(argb: Int) {}
    // OBD diagnostics
    fun setObdExtended(on: Boolean) {}
    fun readObdCodes() {}
    fun clearObdCodes() {}
    fun resetTrip() {}
    /** A fill-up for the tank estimate: [addedLitres] put in, or null for a full tank. */
    fun filledUp(addedLitres: Double?) {}
    fun setTankL(l: Int) {}
    fun setMapEngine(e: com.nexusui.launcher.data.MapEngine) {}
    /** Settings → Navigation: the user's own Google API key (blank removes it). */
    fun setGoogleKey(key: String) {}
    fun setResumeMusic(on: Boolean) {}
    fun setOfferTrip(on: Boolean) {}
    fun setOpenOnStart(on: Boolean) {}
    // offline maps (free map)
    fun loadOfflineAreas() {}
    fun saveOfflineArea(name: String, lat: Double, lon: Double, radiusKm: Int) {}
    fun updateOfflineArea(id: Long) {}
    fun deleteOfflineArea(id: Long) {}
    /** "Continue to X?" after the car starts: route there and start. */
    fun continueTrip() {}
    fun dismissTrip() {}
    // route
    fun searchPlaces(query: String) {}
    fun clearSearch() {}
    fun pickSuggestion(s: com.nexusui.launcher.route.Suggestion) {}
    fun previewPlace(p: com.nexusui.launcher.route.Place) {}
    /** Route tile tapped in the preview (0 = recommended). */
    fun selectRoute(index: Int) {}
    fun startRoute() {}
    fun requestReturnPermission() {}
    fun endRoute() {}
    fun toggleFavourite(p: com.nexusui.launcher.route.Place) {}
    /** Long-press on the map: drop a pin there. */
    fun dropPin(lat: Double, lon: Double) {}
    fun clearPin() {}
    /** Pin card's Directions: preview the route to the pin. */
    fun pinDirections() {}
    fun refreshEtas() {}
    /** "Pin on map" next to Home / Work in Settings: the next long-press sets it. False when a trip is running. */
    fun pickOnMap(spot: com.nexusui.launcher.data.SavedSpot): Boolean = false
    fun cancelPicking() {}
    /** Pin card while picking: save the pin as Home / Work. */
    fun savePinAs(spot: com.nexusui.launcher.data.SavedSpot) {}
    fun setEngineCc(cc: Int) {}
    // headlights (ILL)
    fun lightsLearnOff() {}
    /** Returns a message describing the result. */
    fun lightsLearnOn(): String = ""
    fun lightsDisable() {}
    // calls
    fun answerCall() {}
    fun endCall() {}
    fun toggleCallMute() {}
    fun switchCallAudio() {}
    fun requestCallPermission() {}
    // trip log and maintenance
    fun clearTrips() {}
    fun setOdometer(km: Int) {}
    fun markServiceDone(item: com.nexusui.launcher.system.ServiceItem) {}
    fun setServiceInterval(item: com.nexusui.launcher.system.ServiceItem, km: Int) {}
    fun stopService(item: com.nexusui.launcher.system.ServiceItem) {}
    /** "Later" on a service item in the warning card: hidden until the next car start. */
    fun snoozeService(item: com.nexusui.launcher.system.ServiceItem) {}
    /** Fuel stations near the car (ahead on the route while navigating), shown in the search panel. */
    fun findFuel() {}
    /** Mic in the dock: listen for a spoken command. */
    fun voiceCommand() {}
    /** Engine card: Settings → Car (handled by the home screen). */
    fun openCarSettings() {}
    /** Tap on the status bar's fuel: switch between percent and range. */
    fun toggleFuelDisplay() {}
    /** Customise in the quick tray: the shortcuts kept, in order (QuickAction names). */
    fun setQuickTray(names: List<String>) {}
    /** Compass button: keep the map north-up while driving, or heading-up. */
    fun setMapNorthUp(on: Boolean) {}
    fun setAvoidTolls(on: Boolean) {}
    /** Trip menu: the next place picked in search is a stop on the way. */
    fun addStop() {}
    /** Music player: the head unit's equaliser / sound settings, and the playing app's search. */
    fun openEqualizer() {}
    fun openMusicSearch() {}
    /** Profile: pick the Google account (Android's chooser), or forget it; the name and photo set in Settings. */
    fun pickGoogleAccount() {}
    fun clearGoogleAccount() {}
    fun setProfileName(name: String) {}
    fun pickProfilePhoto() {}
    fun clearProfilePhoto() {}
    /** Status bar profile tapped: Settings at the profile. */
    fun openProfile() {}
}

object NoopActions : HomeActions
