package com.nexusui.launcher.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.nexusui.launcher.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("launcher_prefs")

enum class SpeedUnit { KMH, MPH }
enum class TempUnit { C, F }
enum class ObdSourceType { DEMO, BLUETOOTH }
enum class NavApp { MAPS, WAZE, ASK }
/** Search and routes: Google (with the user's own API key) or the free services (Photon, OSRM). The map is always OpenFreeMap. */
enum class MapEngine { GOOGLE, OPENFREEMAP }
/** Low-performance mode: Auto turns it on for low-end head units. */
enum class PerfMode { AUTO, ON, OFF }
/** Developer mode: the headlights as the car reports them, or forced on / off for testing. */
enum class HeadlightTest { CAR, ON, OFF }
/** Saved places with their own shortcut: Home and Work. */
enum class SavedSpot(val label: String) { HOME("Home"), WORK("Work") }
/** Status bar clock: Android's own 12/24-hour choice, or a fixed one. */
enum class TimeFormat { SYSTEM, H12, H24 }
/** Status bar date. [pattern] is a java.time pattern. */
enum class DateFormat(val pattern: String) { DAY_MONTH("EEE d MMM"), MONTH_DAY("EEE, MMM d"), NUMERIC("dd/MM/yyyy") }

/**
 * Paint of the 3D car's body. [rgb] is the colour as seen (sRGB); [metallic] and [roughness] shape the
 * finish under the clear coat (low roughness = glossier).
 */
enum class CarPaint(val label: String, val rgb: Long, val metallic: Float, val roughness: Float) {
    WHITE("Metallic white", 0xE8E9E6, 0.35f, 0.32f),
    SILVER("Silver", 0xB4B7BA, 0.9f, 0.34f),
    GREY("Grey", 0x575B60, 0.85f, 0.36f),
    BLACK("Black", 0x111214, 0.6f, 0.3f),
    RED("Red", 0x8E141B, 0.55f, 0.34f),
    BLUE("Blue", 0x14306E, 0.6f, 0.34f),
}

data class Settings(
    val themeMode: ThemeMode = ThemeMode.AUTO,
    val speedUnit: SpeedUnit = SpeedUnit.KMH,
    val tempUnit: TempUnit = TempUnit.C,
    val pinnedApps: List<String> = emptyList(),
    /** Apps opened from NexusUI, most recent first (the dock shows the ones that aren't pinned). */
    val recentApps: List<String> = emptyList(),
    /** Status bar shows the fuel left as range instead of percent. Tap it to switch. */
    val fuelAsRange: Boolean = false,
    /** Shortcuts in the app drawer's quick tray (QuickAction names, in order); null = the default set. */
    val quickTray: List<String>? = null,
    /** Map stays north-up while driving (compass button); heading-up otherwise. */
    val mapNorthUp: Boolean = false,
    /** Routes avoid toll roads (Google routing only: the free router can't). */
    val avoidTolls: Boolean = false,
    /** Profile in the status bar: the Google account picked once (its email), a name and a photo (content URI). */
    val profileAccount: String = "",
    val profileName: String = "",
    val profilePhoto: String = "",
    val homeAddress: String = "",
    val workAddress: String = "",
    /** Exact spot pinned on the map for Home / Work; null = find the typed address. */
    val homePos: com.nexusui.launcher.route.LatLon? = null,
    val workPos: com.nexusui.launcher.route.LatLon? = null,
    val obdSource: ObdSourceType = ObdSourceType.BLUETOOTH,
    val obdDeviceAddress: String = "",
    val obdDeviceName: String = "",
    /** The chosen adapter is Bluetooth LE (found by a search, not paired). */
    val obdDeviceBle: Boolean = false,
    /** User-chosen photo per view (content:// URI); empty = built-in image. */
    /** 3D model of the car in the car panel; false = photos (also the fallback without OpenGL ES 3). */
    val car3d: Boolean = true,
    /** Which 3D car (Settings → Car → 3D model): the built-in Tesla Model 3 or a downloaded one, by id. */
    val carModel: String = com.nexusui.launcher.car.CarCatalog.BUILT_IN_ID,
    /** Settings → Service → Show frame rate: a small readout of how smoothly the dashboard draws. */
    val showFps: Boolean = false,
    /** Developer mode (8 taps on the profile in Settings): shows Settings → Developer. */
    val developerMode: Boolean = false,
    /** Developer mode → Headlights: forced on / off, or [HeadlightTest.CAR] (the head unit's signal). */
    val headlightTest: HeadlightTest = HeadlightTest.CAR,
    val carPaint: CarPaint = CarPaint.WHITE,
    /** A custom paint colour from the colour wheel (ARGB, metallic), used instead of [carPaint]; null = [carPaint]. */
    val carPaintCustom: Int? = null,
    /** Views shown on the dashboard (tap the car to cycle); at least one. */
    val navApp: NavApp = NavApp.MAPS,
    /** How the head unit reports its ILL (lights-on) wire, see LightsSource.encode(). */
    val lightsSource: String = "off",
    /** Look for the phone's Android Auto head unit server on Wi-Fi. */
    /** Fuel tank capacity in litres (2018 Avanza: 43 L), for the range estimate. */
    val tankL: Int = 43,
    /** Google is used when available (key + Play services); OpenFreeMap otherwise. */
    val mapEngine: MapEngine = MapEngine.GOOGLE,
    /** The user's own Google API key (Places, Routes, Geocoding). Blank = free search and routes only. */
    val googleKey: String = "",
    /** Screen brightness % for day and night (sunset to sunrise); -1 = not set yet. */
    val brightDay: Int = -1,
    val brightNight: Int = -1,
    /** Engine size in cc (1.3 = 1329, 1.5 = 1496); only used when the car has no MAF sensor. */
    val engineCc: Int = 1496,
    val pinnedSeeded: Boolean = false,
    val perfMode: PerfMode = PerfMode.AUTO,
    /** When the car starts: play the last song again if it was playing when the car was switched off. */
    val resumeMusic: Boolean = true,
    /** When the car starts: offer to continue a trip that wasn't finished. */
    val offerTrip: Boolean = true,
    /** When the car starts: bring the dashboard to the front, even if the head unit restored another app. */
    val openOnStart: Boolean = true,
    /** Status bar clock and date: shown or not, and their formats. */
    val showTime: Boolean = true,
    val showDate: Boolean = true,
    val timeFormat: TimeFormat = TimeFormat.SYSTEM,
    val dateFormat: DateFormat = DateFormat.DAY_MONTH,
    /** The chase view while driving: the blue lane dashes either side of the car, and the route path while navigating. */
    val driveLanes: Boolean = true,
    val drivePath: Boolean = true,
    /** The camera glides behind the car while driving (Tesla's chase view); off: the parked view, wheels still turning. */
    val driveChase: Boolean = true,
    /** The car turns into the route's curves in the chase view (front wheels steer, body leans). */
    val driveSteer: Boolean = true,
    /** The user's own camera angle for split view, full screen and the chase view (long-press the car). */
    val carAngles: com.nexusui.launcher.ui.home.CarFraming.CarAngles = com.nexusui.launcher.ui.home.CarFraming.CarAngles.DEFAULT,
    /** The 3D floor's colour (ARGB); the default grey leaves it as designed. */
    val floorColor: Int = com.nexusui.launcher.ui.home.CarFraming.DEFAULT_FLOOR,
)

/** Recent apps remembered (more than the dock shows, so pinned ones can be skipped). */
const val RECENT_APPS_KEPT = 10

class Prefs(private val context: Context) {
    private object K {
        val theme = stringPreferencesKey("theme")
        val speedUnit = stringPreferencesKey("speed_unit")
        val tempUnit = stringPreferencesKey("temp_unit")
        val pinned = stringPreferencesKey("pinned")
        val home = stringPreferencesKey("home_addr")
        val work = stringPreferencesKey("work_addr")
        val homePos = stringPreferencesKey("home_pos")
        val workPos = stringPreferencesKey("work_pos")
        val obdSource = stringPreferencesKey("obd_source")
        val obdAddr = stringPreferencesKey("obd_addr")
        val obdName = stringPreferencesKey("obd_name")
        val obdBle = booleanPreferencesKey("obd_ble")
        val car3d = booleanPreferencesKey("car_3d")
        val carModel = stringPreferencesKey("car_model")
        val showFps = booleanPreferencesKey("show_fps")
        val developerMode = booleanPreferencesKey("developer_mode")
        val headlightTest = stringPreferencesKey("headlight_test")
        val carPaint = stringPreferencesKey("car_paint")
        val carPaintCustom = androidx.datastore.preferences.core.intPreferencesKey("car_paint_custom")
        val navApp = stringPreferencesKey("nav_app")
        val lights = stringPreferencesKey("lights_source")
        val mapEngine = stringPreferencesKey("map_engine")
        val googleKey = stringPreferencesKey("google_api_key")
        val recents = stringPreferencesKey("recent_places")
        val brightDay = androidx.datastore.preferences.core.intPreferencesKey("bright_day")
        val brightNight = androidx.datastore.preferences.core.intPreferencesKey("bright_night")
        val favourites = stringPreferencesKey("favourite_places")
        val tankL = androidx.datastore.preferences.core.intPreferencesKey("tank_l")
        val engineCc = androidx.datastore.preferences.core.intPreferencesKey("engine_cc")
        val fuelKm = androidx.datastore.preferences.core.doublePreferencesKey("fuel_long_km")
        val fuelL = androidx.datastore.preferences.core.doublePreferencesKey("fuel_long_l")
        val fuelTank = androidx.datastore.preferences.core.doublePreferencesKey("fuel_tank_l")
        val pinnedSeeded = booleanPreferencesKey("pinned_seeded")
        val perfMode = stringPreferencesKey("perf_mode")
        val resumeMusic = booleanPreferencesKey("resume_music")
        val offerTrip = booleanPreferencesKey("offer_trip")
        val openOnStart = booleanPreferencesKey("open_on_start")
        val recentApps = stringPreferencesKey("recent_apps")
        val fuelAsRange = booleanPreferencesKey("fuel_as_range")
        val quickTray = stringPreferencesKey("quick_tray")
        val mapNorthUp = booleanPreferencesKey("map_north_up")
        val avoidTolls = booleanPreferencesKey("avoid_tolls")
        val profileAccount = stringPreferencesKey("profile_account")
        val profileName = stringPreferencesKey("profile_name")
        val profilePhoto = stringPreferencesKey("profile_photo")
        val showTime = booleanPreferencesKey("show_time")
        val showDate = booleanPreferencesKey("show_date")
        val timeFormat = stringPreferencesKey("time_format")
        val dateFormat = stringPreferencesKey("date_format")
        val driveLanes = booleanPreferencesKey("drive_lanes")
        val drivePath = booleanPreferencesKey("drive_path")
        val driveChase = booleanPreferencesKey("drive_chase")
        val driveSteer = booleanPreferencesKey("drive_steer")
        val carAngles = stringPreferencesKey("car_angles")
        val floorColor = androidx.datastore.preferences.core.intPreferencesKey("floor_color")
        val trips = stringPreferencesKey("trip_log")
        val loggedKm = androidx.datastore.preferences.core.doublePreferencesKey("trip_log_km")
        val maintenance = stringPreferencesKey("maintenance")
        val tripPlace = stringPreferencesKey("trip_place")
        val tripStarted = androidx.datastore.preferences.core.longPreferencesKey("trip_started")
    }

    val settings: Flow<Settings> = context.store.data.map { p -> p.toSettings() }

    private fun Preferences.toSettings() = Settings(
        themeMode = enumOr(this[K.theme], ThemeMode.AUTO),
        speedUnit = enumOr(this[K.speedUnit], SpeedUnit.KMH),
        tempUnit = enumOr(this[K.tempUnit], TempUnit.C),
        pinnedApps = this[K.pinned]?.split('\n')?.filter { it.isNotBlank() } ?: emptyList(),
        homeAddress = this[K.home] ?: "",
        workAddress = this[K.work] ?: "",
        homePos = com.nexusui.launcher.route.RouteMath.decodeLatLon(this[K.homePos]),
        workPos = com.nexusui.launcher.route.RouteMath.decodeLatLon(this[K.workPos]),
        obdSource = enumOr(this[K.obdSource], ObdSourceType.BLUETOOTH)
            // (Demo is a developer option: without developer mode, a unit saved on it uses Bluetooth.)
            .let { if (it == ObdSourceType.DEMO && this[K.developerMode] != true) ObdSourceType.BLUETOOTH else it },
        obdDeviceAddress = this[K.obdAddr] ?: "",
        obdDeviceName = this[K.obdName] ?: "",
        obdDeviceBle = this[K.obdBle] ?: false,
        car3d = this[K.car3d] ?: true,
        carModel = this[K.carModel] ?: com.nexusui.launcher.car.CarCatalog.BUILT_IN_ID,
        showFps = this[K.showFps] ?: false,
        developerMode = this[K.developerMode] ?: false,
        headlightTest = enumOr(this[K.headlightTest], HeadlightTest.CAR),
        carPaint = enumOr(this[K.carPaint], CarPaint.WHITE),
        carPaintCustom = this[K.carPaintCustom],
        navApp = enumOr(this[K.navApp], NavApp.MAPS),
        lightsSource = this[K.lights] ?: "off",
        tankL = this[K.tankL] ?: 43,
        mapEngine = enumOr(this[K.mapEngine], MapEngine.GOOGLE),
        googleKey = this[K.googleKey] ?: "",
        brightDay = this[K.brightDay] ?: -1,
        brightNight = this[K.brightNight] ?: -1,
        engineCc = this[K.engineCc] ?: 1496,
        pinnedSeeded = this[K.pinnedSeeded] ?: false,
        perfMode = enumOr(this[K.perfMode], PerfMode.AUTO),
        resumeMusic = this[K.resumeMusic] ?: true,
        offerTrip = this[K.offerTrip] ?: true,
        openOnStart = this[K.openOnStart] ?: true,
        recentApps = this[K.recentApps]?.split('\n')?.filter { it.isNotBlank() } ?: emptyList(),
        fuelAsRange = this[K.fuelAsRange] ?: false,
        quickTray = this[K.quickTray]?.split(',')?.filter { it.isNotBlank() },
        mapNorthUp = this[K.mapNorthUp] ?: false,
        avoidTolls = this[K.avoidTolls] ?: false,
        profileAccount = this[K.profileAccount] ?: "",
        profileName = this[K.profileName] ?: "",
        profilePhoto = this[K.profilePhoto] ?: "",
        showTime = this[K.showTime] ?: true,
        showDate = this[K.showDate] ?: true,
        timeFormat = enumOr(this[K.timeFormat], TimeFormat.SYSTEM),
        dateFormat = enumOr(this[K.dateFormat], DateFormat.DAY_MONTH),
        driveLanes = this[K.driveLanes] ?: true,
        drivePath = this[K.drivePath] ?: true,
        driveChase = this[K.driveChase] ?: true,
        driveSteer = this[K.driveSteer] ?: true,
        carAngles = com.nexusui.launcher.ui.home.CarFraming.CarAngles.decode(this[K.carAngles]),
        floorColor = this[K.floorColor] ?: com.nexusui.launcher.ui.home.CarFraming.DEFAULT_FLOOR,
    )

    suspend fun setTheme(m: ThemeMode) = context.store.edit { it[K.theme] = m.name }
    suspend fun setSpeedUnit(u: SpeedUnit) = context.store.edit { it[K.speedUnit] = u.name }
    suspend fun setTempUnit(u: TempUnit) = context.store.edit { it[K.tempUnit] = u.name }
    suspend fun setPinned(list: List<String>) = context.store.edit {
        it[K.pinned] = list.joinToString("\n"); it[K.pinnedSeeded] = true
    }
    /** A typed address replaces any spot pinned on the map. */
    suspend fun setHome(a: String) = context.store.edit { it[K.home] = a; it.remove(K.homePos) }
    suspend fun setWork(a: String) = context.store.edit { it[K.work] = a; it.remove(K.workPos) }
    /** Home / Work set from a spot pinned on the map: its address for display, its position for routing. */
    suspend fun setSavedSpot(spot: SavedSpot, address: String, lat: Double, lon: Double) = context.store.edit {
        val pos = com.nexusui.launcher.route.RouteMath.encodeLatLon(com.nexusui.launcher.route.LatLon(lat, lon))
        when (spot) {
            SavedSpot.HOME -> { it[K.home] = address; it[K.homePos] = pos }
            SavedSpot.WORK -> { it[K.work] = address; it[K.workPos] = pos }
        }
    }
    suspend fun setObdSource(s: ObdSourceType) = context.store.edit { it[K.obdSource] = s.name }
    suspend fun setObdDevice(addr: String, name: String, ble: Boolean = false) = context.store.edit {
        it[K.obdAddr] = addr; it[K.obdName] = name; it[K.obdBle] = ble
    }
    suspend fun setCar3d(on: Boolean) = context.store.edit { it[K.car3d] = on }
    suspend fun setCarModel(id: String) = context.store.edit { it[K.carModel] = id }
    suspend fun setShowFps(on: Boolean) = context.store.edit { it[K.showFps] = on }
    suspend fun setHeadlightTest(t: HeadlightTest) = context.store.edit { it[K.headlightTest] = t.name }
    /** Off also takes the OBD data source back from Demo to Bluetooth, and the headlights back to the car's signal. */
    suspend fun setDeveloperMode(on: Boolean) = context.store.edit {
        it[K.developerMode] = on
        if (!on) it[K.headlightTest] = HeadlightTest.CAR.name
        if (!on && it[K.obdSource] == ObdSourceType.DEMO.name) it[K.obdSource] = ObdSourceType.BLUETOOTH.name
    }
    suspend fun setCarPaint(p: CarPaint) = context.store.edit { it[K.carPaint] = p.name; it.remove(K.carPaintCustom) }
    suspend fun setCarPaintCustom(argb: Int) = context.store.edit { it[K.carPaintCustom] = argb }
    suspend fun setLightsSource(s: String) = context.store.edit { it[K.lights] = s }
    /** Recent and favourite destinations for the route search. */
    val placesStore = object : com.nexusui.launcher.route.PlacesStore {
        override suspend fun recents() = com.nexusui.launcher.route.RouteMath.decodePlaces(context.store.data.first()[K.recents])
        override suspend fun favourites() = com.nexusui.launcher.route.RouteMath.decodePlaces(context.store.data.first()[K.favourites])
        override suspend fun saveRecents(list: List<com.nexusui.launcher.route.Place>) { context.store.edit { it[K.recents] = com.nexusui.launcher.route.RouteMath.encodePlaces(list) } }
        override suspend fun saveFavourites(list: List<com.nexusui.launcher.route.Place>) { context.store.edit { it[K.favourites] = com.nexusui.launcher.route.RouteMath.encodePlaces(list) } }
    }
    suspend fun setBrightness(night: Boolean, percent: Int) = context.store.edit { if (night) it[K.brightNight] = percent else it[K.brightDay] = percent }
    suspend fun setMapEngine(e: MapEngine) = context.store.edit { it[K.mapEngine] = e.name }
    suspend fun setGoogleKey(key: String) = context.store.edit { it[K.googleKey] = key.trim() }
    suspend fun setTankL(l: Int) = context.store.edit { it[K.tankL] = l.coerceIn(20, 120) }
    suspend fun setEngineCc(cc: Int) = context.store.edit { it[K.engineCc] = cc }
    /** Long-term fuel totals (km, litres). */
    val fuelStore = object : com.nexusui.launcher.obd.FuelStore {
        override suspend fun load(): Pair<Double, Double> = context.store.data.first().let { (it[K.fuelKm] ?: 0.0) to (it[K.fuelL] ?: 0.0) }
        override suspend fun save(km: Double, litres: Double) { context.store.edit { it[K.fuelKm] = km; it[K.fuelL] = litres } }
        override suspend fun loadTank(): Double? = context.store.data.first()[K.fuelTank]
        override suspend fun saveTank(litres: Double?) { context.store.edit { if (litres == null) it.remove(K.fuelTank) else it[K.fuelTank] = litres } }
    }
    suspend fun setNavApp(a: NavApp) = context.store.edit { it[K.navApp] = a.name }
    suspend fun setPerfMode(m: PerfMode) = context.store.edit { it[K.perfMode] = m.name }
    suspend fun setResumeMusic(on: Boolean) = context.store.edit { it[K.resumeMusic] = on }
    suspend fun setOfferTrip(on: Boolean) = context.store.edit { it[K.offerTrip] = on }
    suspend fun setOpenOnStart(on: Boolean) = context.store.edit { it[K.openOnStart] = on }
    /** Puts [key] first in the recent apps (the last [RECENT_APPS_KEPT] are kept). */
    suspend fun addRecentApp(key: String) = context.store.edit {
        val cur = it[K.recentApps]?.split('\n')?.filter { k -> k.isNotBlank() } ?: emptyList()
        it[K.recentApps] = (listOf(key) + (cur - key)).take(RECENT_APPS_KEPT).joinToString("\n")
    }
    suspend fun setFuelAsRange(on: Boolean) = context.store.edit { it[K.fuelAsRange] = on }
    suspend fun setQuickTray(names: List<String>) = context.store.edit { it[K.quickTray] = names.joinToString(",") }
    suspend fun setMapNorthUp(on: Boolean) = context.store.edit { it[K.mapNorthUp] = on }
    suspend fun setAvoidTolls(on: Boolean) = context.store.edit { it[K.avoidTolls] = on }
    suspend fun setProfileAccount(email: String) = context.store.edit { it[K.profileAccount] = email }
    suspend fun setProfileName(name: String) = context.store.edit { it[K.profileName] = name.trim().take(24) }
    suspend fun setProfilePhoto(uri: String) = context.store.edit { it[K.profilePhoto] = uri }
    suspend fun setShowTime(on: Boolean) = context.store.edit { it[K.showTime] = on }
    suspend fun setShowDate(on: Boolean) = context.store.edit { it[K.showDate] = on }
    suspend fun setTimeFormat(f: TimeFormat) = context.store.edit { it[K.timeFormat] = f.name }
    suspend fun setDateFormat(f: DateFormat) = context.store.edit { it[K.dateFormat] = f.name }
    suspend fun setDriveLanes(on: Boolean) = context.store.edit { it[K.driveLanes] = on }
    suspend fun setDrivePath(on: Boolean) = context.store.edit { it[K.drivePath] = on }
    suspend fun setDriveChase(on: Boolean) = context.store.edit { it[K.driveChase] = on }
    suspend fun setDriveSteer(on: Boolean) = context.store.edit { it[K.driveSteer] = on }
    suspend fun setCarAngles(a: com.nexusui.launcher.ui.home.CarFraming.CarAngles) = context.store.edit { it[K.carAngles] = a.encode() }
    suspend fun setFloorColor(argb: Int) = context.store.edit { it[K.floorColor] = argb }

    /** Trip log and maintenance: kept outside [Settings] (they change during drives). */
    suspend fun loadTrips(): Pair<List<com.nexusui.launcher.system.Trip>, Double> =
        context.store.data.first().let { com.nexusui.launcher.system.TripMath.decode(it[K.trips]) to (it[K.loggedKm] ?: 0.0) }
    suspend fun saveTrips(trips: List<com.nexusui.launcher.system.Trip>, loggedKm: Double) = context.store.edit {
        it[K.trips] = com.nexusui.launcher.system.TripMath.encode(trips); it[K.loggedKm] = loggedKm
    }
    suspend fun loadMaintenance(): com.nexusui.launcher.system.Maintenance =
        com.nexusui.launcher.system.MaintenanceMath.decode(context.store.data.first()[K.maintenance])
    suspend fun saveMaintenance(m: com.nexusui.launcher.system.Maintenance) = context.store.edit { it[K.maintenance] = com.nexusui.launcher.system.MaintenanceMath.encode(m) }

    /** The trip in progress, kept so it can be offered again after the car is switched off mid-trip. */
    suspend fun savedTrip(): com.nexusui.launcher.system.SavedTrip? = context.store.data.first().let { p ->
        val place = com.nexusui.launcher.route.RouteMath.decodePlaces(p[K.tripPlace]).firstOrNull() ?: return null
        com.nexusui.launcher.system.SavedTrip(place, p[K.tripStarted] ?: 0L)
    }
    suspend fun saveTrip(place: com.nexusui.launcher.route.Place, atMs: Long) = context.store.edit {
        it[K.tripPlace] = com.nexusui.launcher.route.RouteMath.encodePlaces(listOf(place)); it[K.tripStarted] = atMs
    }
    suspend fun clearTrip() = context.store.edit { it.remove(K.tripPlace); it.remove(K.tripStarted) }

    private inline fun <reified E : Enum<E>> enumOr(v: String?, def: E): E =
        v?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: def
}
