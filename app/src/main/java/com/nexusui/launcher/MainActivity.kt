package com.nexusui.launcher

import android.Manifest
import android.app.ActivityOptions
import android.app.role.RoleManager
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.nexusui.launcher.data.NavApp
import com.nexusui.launcher.data.ObdSourceType
import com.nexusui.launcher.data.SpeedUnit
import com.nexusui.launcher.data.TempUnit
import com.nexusui.launcher.data.savedPlace
import com.nexusui.launcher.launcher.AppEntry
import com.nexusui.launcher.notify.NavParser
import com.nexusui.launcher.notify.NotificationHub
import com.nexusui.launcher.ui.home.CANVAS_H
import com.nexusui.launcher.ui.home.CANVAS_W
import com.nexusui.launcher.ui.home.HomeActions
import com.nexusui.launcher.ui.home.HomeScreen
import com.nexusui.launcher.ui.home.HomeUiState
import com.nexusui.launcher.ui.home.LiveState
import com.nexusui.launcher.ui.theme.DayNight
import com.nexusui.launcher.ui.theme.LocalLowPerf
import com.nexusui.launcher.ui.theme.NexusUITheme
import com.nexusui.launcher.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.ZonedDateTime
import kotlin.math.min

class MainActivity : ComponentActivity(), HomeActions {
    private val app get() = application as LauncherApp
    private var resumeTick by mutableStateOf(0)

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        app.location.start(); resumeTick++
    }
    private val bluetoothPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { resumeTick++ }
    /** Searching for Bluetooth LE OBD adapters: Nearby devices (Android 12+), location before that. */
    private val bleScanPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }
    /** Profile: the Google account picked in Android's chooser (its email), and a photo from the files. */
    private val pickAccount = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val email = res.data?.getStringExtra(android.accounts.AccountManager.KEY_ACCOUNT_NAME)
        if (!email.isNullOrBlank()) lifecycleScope.launch { app.prefs.setProfileAccount(email) }
    }
    /** The picked photo goes to the crop step first ([cropPhoto]); the square saved from it becomes the avatar. */
    private val pickProfileImage = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) cropPhoto = uri
    }
    private var cropPhoto by mutableStateOf<android.net.Uri?>(null)

    /** Saves the cropped avatar in the app's own files (a new name each time, so the image cache can't show the old one). */
    private fun saveCroppedPhoto(bmp: android.graphics.Bitmap) {
        cropPhoto = null
        lifecycleScope.launch {
            val uri = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val dir = java.io.File(filesDir, "profile").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val f = java.io.File(dir, "avatar_${System.currentTimeMillis()}.jpg")
                    f.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                    android.net.Uri.fromFile(f).toString()
                }.getOrNull()
            }
            if (uri != null) app.prefs.setProfilePhoto(uri)
            else android.widget.Toast.makeText(this@MainActivity, "Couldn't save the photo", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    private val phonePermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { resumeTick++ }
    private var lightsOffSnapshot: com.nexusui.launcher.system.LightsSnapshot? = null
    private var callMuted by mutableStateOf(false)
    private var callAnsweredAt by mutableStateOf<Long?>(null)
    private var brightnessNow by mutableStateOf(50)
    private var brightnessIsNight = false
    private var brightSaveJob: kotlinx.coroutines.Job? = null
    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { resumeTick++ }
    /** Spoken command from the system speech recogniser. */
    private val voiceRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val heard = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (res.resultCode == RESULT_OK && !heard.isNullOrBlank()) runVoice(heard)
    }
    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val who = pendingCall; pendingCall = null
        if (ok && who != null) callByName(who)
    }
    private var pendingCall: String? = null
    private var searchRequest by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        if (!app.location.hasPermission()) {
            locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        } else app.location.start()

        // Seed the dock on first run once the app list has loaded.
        lifecycleScope.launch {
            val s = app.prefs.settings.first()
            if (!s.pinnedSeeded) {
                val apps = app.apps.apps.first { it.isNotEmpty() }
                if (apps.isNotEmpty()) app.prefs.setPinned(app.apps.defaultPins())
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) { NotificationHub.refresh(this@MainActivity) }
        }

        setContent { Root() }
    }

    override fun onResume() {
        super.onResume()
        app.dashboardVisible = true
        hideSystemBars()
        NotificationHub.refresh(this)
        app.location.start()
        app.location.setFast(true)
        app.updater.checkIfStale()
        app.lights.refresh()
        resumeTick++
        // Back from the "Display over other apps" page: carry on with the trip.
        if (pendingRouteStart) { pendingRouteStart = false; launchRoute() }
    }

    override fun onPause() {
        super.onPause()
        app.dashboardVisible = false
        // GPS stays at 1 s updates in the background too: the head unit runs on car power, and the trip log and
        // reroutes need regular fixes while Google Maps or another app is in front.
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Suppress("OVERRIDE_DEPRECATION", "MissingSuperCall")
    override fun onBackPressed() { /* Home screen: back does nothing (overlays handle their own back). */ }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /**
     * Builds the home screen state. Only slow-changing values go into [HomeUiState] (Root re-runs at most
     * about once a minute while nothing is touched). Engine data, GPS and trip fuel go into [LiveState],
     * which only the widgets that show them read. All collection pauses while the launcher is hidden.
     */
    @Composable
    private fun Root() {
        val settings by app.prefs.settings.collectAsStateWithLifecycle(initialValue = com.nexusui.launcher.data.Settings())
        val media by NotificationHub.media.collectAsStateWithLifecycle()
        val nav by NotificationHub.nav.collectAsStateWithLifecycle()
        val access by NotificationHub.accessGranted.collectAsStateWithLifecycle()
        val apps by app.apps.apps.collectAsStateWithLifecycle()
        val volume by app.volume.state.collectAsStateWithLifecycle()
        val update by app.updater.state.collectAsStateWithLifecycle()
        val carModels by app.carModels.state.collectAsStateWithLifecycle()
        val weather by app.weather.weather.collectAsStateWithLifecycle()
        val diag by app.obd.diag.collectAsStateWithLifecycle()
        val lights by app.lights.state.collectAsStateWithLifecycle()
        val notifCall by NotificationHub.call.collectAsStateWithLifecycle()
        val route by app.routes.route.collectAsStateWithLifecycle()
        val search by app.routes.search.collectAsStateWithLifecycle()
        val recents by app.routes.recents.collectAsStateWithLifecycle()
        val favourites by app.routes.favourites.collectAsStateWithLifecycle()
        val pin by app.routes.pin.collectAsStateWithLifecycle()
        val picking by app.routes.picking.collectAsStateWithLifecycle()
        val etaMin by app.routes.etaMin.collectAsStateWithLifecycle()
        val lastMedia by app.lastMedia.last.collectAsStateWithLifecycle()
        val resumingMedia by app.lastMedia.resuming.collectAsStateWithLifecycle()
        val inbox by NotificationHub.inbox.collectAsStateWithLifecycle()
        val tripOffer by app.resumeOnStart.offer.collectAsStateWithLifecycle()
        val offlineAreas by app.offlineMaps.areas.collectAsStateWithLifecycle()
        val trips by app.carCare.trips.collectAsStateWithLifecycle()
        val loggedKm by app.carCare.loggedKm.collectAsStateWithLifecycle()
        val maintenance by app.carCare.maintenance.collectAsStateWithLifecycle()
        val serviceSnoozed by app.carCare.snoozed.collectAsStateWithLifecycle()
        val placeName by app.placeName.name.collectAsStateWithLifecycle()
        // "Continue" on the trip offer: start as soon as the route is found.
        LaunchedEffect(route, autoStartTrip) {
            val r = route
            if (!autoStartTrip || r == null || r.phase != com.nexusui.launcher.route.RoutePhase.PREVIEW || r.loading) return@LaunchedEffect
            autoStartTrip = false
            if (r.route != null) startRoute()
        }

        // Low-performance mode: set in Settings, or Auto from this unit's RAM and cores.
        val spec = remember { com.nexusui.launcher.system.DeviceSpec.read(this) }
        val lowPerf = com.nexusui.launcher.system.PerfPolicy.active(settings.perfMode, spec)
        val live = remember { LiveState() }
        LaunchedEffect(live, lowPerf) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { feedLive(live, lowPerf) } }

        // The trip stays until the car arrives or End Trip is pressed. It used to end when Google Maps / Waze's turn
        // notification went quiet for 20 s, which dropped trips that were still being guided.
        val dismissedCode by app.updater.dismissedCode.collectAsStateWithLifecycle()
        // The clock only shows minutes, so it ticks on the minute.
        val now by produceState(LocalDateTime.now()) {
            while (true) { value = LocalDateTime.now(); delay(60_000 - (System.currentTimeMillis() % 60_000)) }
        }
        val tick = resumeTick
        // Status bar indicators, read off the main thread while the launcher is on screen.
        // Bluetooth: re-read on every Bluetooth broadcast (adapter, device, audio/call profile), and every 15 s in case one is missed.
        val bt by produceState(com.nexusui.launcher.system.BtStatus.OFF, tick) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                kotlinx.coroutines.flow.merge(
                    com.nexusui.launcher.system.Connectivity.bluetoothChanges(this@MainActivity),
                    kotlinx.coroutines.flow.flow { while (true) { delay(15_000); emit(Unit) } },
                ).collectLatest {
                    // Profiles connect a moment after the device itself: read now and once more shortly after.
                    value = withContext(Dispatchers.IO) { com.nexusui.launcher.system.Connectivity.bluetoothStatus(this@MainActivity) }
                    delay(1_500)
                    value = withContext(Dispatchers.IO) { com.nexusui.launcher.system.Connectivity.bluetoothStatus(this@MainActivity) }
                }
            }
        }
        val btOn = bt != com.nexusui.launcher.system.BtStatus.OFF
        val wifi by polled(com.nexusui.launcher.system.WifiStatus(false, false, 0), tick, 5_000) { com.nexusui.launcher.system.Connectivity.wifi(this) }
        val cell by polled<com.nexusui.launcher.system.CellStatus?>(null, tick, 10_000) { com.nexusui.launcher.system.Connectivity.cell(this) }
        val isDefault = remember(tick) { isDefaultLauncher() }
        val locPerm = remember(tick) { app.location.hasPermission() }

        // Day/night only needs a rough position (0.1° ≈ 11 km), so GPS fixes don't redraw the screen.
        val roughPlace by remember {
            app.location.location.map { l -> l?.let { Math.round(it.latitude * 10) to Math.round(it.longitude * 10) } }.distinctUntilChanged()
        }.collectAsStateWithLifecycle(null)
        val lat = roughPlace?.first?.div(10.0)
        val lon = roughPlace?.second?.div(10.0)
        val dark = remember(now, settings.themeMode, roughPlace) { DayNight.isDark(settings.themeMode, ZonedDateTime.now(), lat, lon) }
        LaunchedEffect(dark) {
            WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = !dark
        }

        // Calls: the phone app's notification if there is one, else Android's call system (polled each second).
        val telecom by polled(com.nexusui.launcher.system.TelecomCall.NONE, tick, 1_000) { app.calls.telecomState() }
        val n = notifCall
        val ringing = n?.info?.phase == com.nexusui.launcher.notify.CallPhase.RINGING || (n == null && telecom == com.nexusui.launcher.system.TelecomCall.RINGING)
        val callActive = n != null || telecom != com.nexusui.launcher.system.TelecomCall.NONE
        LaunchedEffect(callActive, ringing) {
            if (!callActive) { callAnsweredAt = null; callMuted = false }
            else if (!ringing && callAnsweredAt == null) callAnsweredAt = n?.info?.chronometerBaseMs ?: System.currentTimeMillis()
        }
        val call = if (!callActive) null else com.nexusui.launcher.ui.home.CallUi(
            ringing = ringing,
            caller = n?.info?.caller ?: if (ringing) "Incoming call" else "Call in progress",
            startedAtMs = if (ringing) null else callAnsweredAt ?: n?.info?.chronometerBaseMs,
            muted = callMuted,
            canSwitchAudio = n?.info?.actions?.containsKey(com.nexusui.launcher.notify.CallAction.AUDIO_SWITCH) == true,
        )
        val callPerm = remember(tick) { app.calls.hasPermissions() }
        val returnPerm = remember(tick) { canReturnToFront() }
        // Brightness: one level for day, one for night (sunset to sunrise, same as the auto dark theme).
        val brightAllowed = remember(tick) { app.brightness.canWrite() }
        val night = remember(now, roughPlace) { DayNight.isDark(ThemeMode.AUTO, ZonedDateTime.now(), lat, lon) }
        LaunchedEffect(night, brightAllowed, settings.brightDay, settings.brightNight) {
            val level = if (night) settings.brightNight else settings.brightDay
            if (brightAllowed && level > 0 && level != brightnessNow) { app.brightness.set(level); brightnessNow = level }
        }
        LaunchedEffect(tick) { brightnessNow = app.brightness.get() }
        brightnessIsNight = night
        val hasGoogleKey = settings.googleKey.isNotBlank()
        app.googleKey = settings.googleKey
        val freeMap = !(hasGoogleKey && settings.mapEngine == com.nexusui.launcher.data.MapEngine.GOOGLE)
        app.freeMap = freeMap
        val state = HomeUiState(
            settings = settings, live = live, media = media, nav = nav, notificationAccess = access,
            apps = apps, volume = volume, now = now,
            hasGoogleKey = hasGoogleKey, locationPermission = locPerm,
            bluetoothOn = btOn, bluetooth = bt, wifi = wifi, isDefaultLauncher = isDefault,
            update = update, updateDismissedCode = dismissedCode, appVersion = BuildConfig.VERSION_NAME, carModels = carModels,
            weather = weather?.takeIf { System.currentTimeMillis() - it.fetchedAtMs < com.nexusui.launcher.system.WeatherParser.MAX_AGE_MS },
            diag = diag,
            lastMedia = if (media == null) lastMedia else null, resumingMedia = resumingMedia,
            route = route, search = search, freeNav = freeMap, cell = cell, inbox = inbox, recents = recents, favourites = favourites, pin = pin, picking = picking, etaMin = etaMin,
            // Developer mode can force the headlights on or off (lamps, floor beams and tell-tale follow).
            lights = if (!settings.developerMode) lights else when (settings.headlightTest) {
                com.nexusui.launcher.data.HeadlightTest.ON -> lights.copy(on = true)
                com.nexusui.launcher.data.HeadlightTest.OFF -> lights.copy(on = false)
                com.nexusui.launcher.data.HeadlightTest.CAR -> lights
            },
            call = call, callPermission = callPerm, returnPermission = returnPerm,
            brightness = brightnessNow, brightnessNight = night, brightnessAllowed = brightAllowed, callSource = remember(notifCall) { NotificationHub.lastCallPackage },
            lowPerf = lowPerf, deviceSpec = spec,
            tripOffer = tripOffer, offlineAreas = offlineAreas,
            trips = trips, loggedKm = loggedKm, currentTripKm = remember(trips, now) { app.carCare.currentKm() },
            odometerKm = com.nexusui.launcher.system.MaintenanceMath.odometer(maintenance, loggedKm), maintenance = maintenance,
            serviceDue = remember(maintenance, loggedKm, now.toLocalDate()) {
                com.nexusui.launcher.system.MaintenanceMath.all(maintenance, loggedKm, now.toLocalDate())
            },
            serviceSnoozed = serviceSnoozed, searchRequest = searchRequest, placeName = placeName,
            equalizerAvailable = remember(apps) { com.nexusui.launcher.system.SoundSettings.intent(this, apps) != null },
        )
        CompositionLocalProvider(LocalLowPerf provides lowPerf) {
            NexusUITheme(dark = dark, animate = !lowPerf) {
                ScaledCanvas {
                    HomeScreen(state, this@MainActivity, initialMapVisible = false)
                    cropPhoto?.let { uri ->
                        androidx.activity.compose.BackHandler { cropPhoto = null }
                        com.nexusui.launcher.ui.settings.PhotoCropScreen(uri, onCancel = { cropPhoto = null }, onSave = ::saveCroppedPhoto)
                    }
                }
            }
        }
    }

    /**
     * Copies engine data, trip fuel and GPS into [live] while the launcher is visible. OBD readings that
     * change nothing on screen are skipped; low-performance mode passes at most two a second.
     */
    private suspend fun feedLive(live: LiveState, lowPerf: Boolean): Unit = coroutineScope {
        val gap = if (lowPerf) com.nexusui.launcher.system.PerfPolicy.LOW_PERF_UI_MS else 0L
        launch {
            // The tank estimate stands in for the fuel level on cars that don't report one; it moves by whole percents.
            val estimate = app.fuel.stats.map { f -> f.tankLitres?.let { it to app.fuel.tankSizeL } }.distinctUntilChanged { a, b ->
                a?.let { com.nexusui.launcher.obd.FuelMath.tankPct(it.first, it.second) } == b?.let { com.nexusui.launcher.obd.FuelMath.tankPct(it.first, it.second) }
            }
            kotlinx.coroutines.flow.combine(app.obd.state, estimate) { s, e -> com.nexusui.launcher.obd.ObdDisplay.withFuelEstimate(s, e?.first, e?.second ?: 1) }.collect { s ->
                if (com.nexusui.launcher.obd.ObdDisplay.visiblyChanged(live.obd, s)) { live.obd = s; if (gap > 0) delay(gap) }
            }
        }
        // Trip totals and range: once a second is plenty.
        launch { app.fuel.stats.collect { live.fuel = it; delay(maxOf(gap, 1_000L)) } }
        launch {
            app.routes.shown.collectLatest { l ->
                live.locationLat = l?.latitude
                live.locationLon = l?.longitude
                live.locationBearing = l?.takeIf { it.hasBearing() }?.bearing
                live.gpsSpeedKmh = l?.let(::gpsKmh)
                // No new fix: the GPS speed goes stale (and blank) after 10 s.
                if (l != null) { delay(10_500); live.gpsSpeedKmh = gpsKmh(l) }
            }
        }
        Unit
    }

    private fun gpsKmh(l: android.location.Location): Int? {
        val age = (android.os.SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        return com.nexusui.launcher.obd.GpsSpeed.kmh(l.hasSpeed(), l.speed, age)
    }

    /** A value read every [everyMs] on a background thread while the launcher is on screen; re-read when [key] changes. */
    @Composable
    private fun <T> polled(initial: T, key: Any?, everyMs: Long, read: () -> T): State<T> {
        val r = rememberUpdatedState(read)
        return produceState(initial, key) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = withContext(Dispatchers.IO) { runCatching { r.value() }.getOrDefault(value) }
                    delay(everyMs)
                }
            }
        }
    }

    // ---------------- HomeActions ----------------

    override fun launch(app: AppEntry) {
        if (!this.app.apps.launch(app)) { toastMissing(app.label); return }
        // The dock shows recently used apps next to the pinned ones, like Tesla's.
        lifecycleScope.launch { this@MainActivity.app.prefs.addRecentApp(app.key) }
    }

    override fun toggleFuelDisplay() {
        lifecycleScope.launch { app.prefs.setFuelAsRange(!app.prefs.settings.first().fuelAsRange) }
    }

    override fun setQuickTray(names: List<String>) {
        lifecycleScope.launch { app.prefs.setQuickTray(names) }
    }


    override fun setBrightness(percent: Int) {
        if (!app.brightness.canWrite()) { requestBrightnessPermission(); return }
        brightnessNow = percent
        app.brightness.set(percent)
        // Remember it as the level for the current time of day (saved once the slider settles).
        val night = brightnessIsNight
        brightSaveJob?.cancel()
        brightSaveJob = lifecycleScope.launch { delay(600); app.prefs.setBrightness(night, percent) }
    }

    override fun requestBrightnessPermission() {
        android.widget.Toast.makeText(this, "Turn on \"Modify system settings\" so NexusUI can change the brightness", android.widget.Toast.LENGTH_LONG).show()
        startSafely(Intent(AndroidSettings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
    }

    override fun appInfo(app: AppEntry) {
        startSafely(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")))
    }

    /** Android shows its own "Do you want to uninstall this app?" confirmation. */
    override fun uninstallApp(app: AppEntry) {
        @Suppress("DEPRECATION")
        val i = Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:${app.packageName}"))
        if (!startSafely(i)) startSafely(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")))
    }

    override fun togglePin(app: AppEntry) {
        lifecycleScope.launch {
            val cur = this@MainActivity.app.prefs.settings.first().pinnedApps
            this@MainActivity.app.prefs.setPinned(if (app.key in cur) cur - app.key else (cur + app.key).takeLast(com.nexusui.launcher.ui.home.MAX_DOCK_APPS))
        }
    }

    override fun pinAt(key: String, index: Int) {
        lifecycleScope.launch {
            val cur = app.prefs.settings.first().pinnedApps
            app.prefs.setPinned(com.nexusui.launcher.ui.home.DockPins.insert(cur, key, index, com.nexusui.launcher.ui.home.MAX_DOCK_APPS))
        }
    }

    override fun movePin(key: String, delta: Int) {
        lifecycleScope.launch {
            val cur = app.prefs.settings.first().pinnedApps.toMutableList()
            val i = cur.indexOf(key); val j = i + delta
            if (i >= 0 && j in cur.indices) { cur.removeAt(i); cur.add(j, key); app.prefs.setPinned(cur) }
        }
    }

    override fun openInbox(item: com.nexusui.launcher.notify.InboxItem) = NotificationHub.openInbox(item)
    override fun dismissInbox(item: com.nexusui.launcher.notify.InboxItem) = NotificationHub.dismissInbox(item)
    override fun dismissAllInbox() = NotificationHub.dismissAllInbox()

    override fun playPause() {
        // Nothing running (e.g. after the engine was off): wake the last music app up.
        if (NotificationHub.media.value == null) app.lastMedia.resume { pkg -> if (!app.apps.launchPackage(pkg)) toastMissing(pkg) }
        else NotificationHub.playPause()
    }
    override fun next() = NotificationHub.next()
    override fun previous() = NotificationHub.previous()
    override fun seekTo(ms: Long) = NotificationHub.seekTo(ms)
    override fun toggleShuffle() = NotificationHub.toggleShuffle()
    override fun cycleRepeat() = NotificationHub.cycleRepeat()
    override fun playQueueItem(id: Long) = NotificationHub.playQueueItem(id)

    override fun openMediaApp() {
        val pi = NotificationHub.mediaSessionActivity()
        if (pi != null) { runCatching { pi.send(this, 0, null, null, null, null, activityOptionsBundle()) }; return }
        val pkg = NotificationHub.media.value?.packageName
        if (pkg != null && app.apps.launchPackage(pkg)) return
        listOf("com.spotify.music", "com.google.android.apps.youtube.music").firstOrNull { app.apps.launchPackage(it) }
    }

    override fun openNavApp() {
        lifecycleScope.launch {
            val pref = app.prefs.settings.first().navApp
            val pkg = when (pref) { NavApp.MAPS -> NavParser.MAPS; NavApp.WAZE -> NavParser.WAZE; NavApp.ASK -> null }
            if (pkg != null && app.apps.launchPackage(pkg)) return@launch
            startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
        }
    }

    override fun navigateHome() = navigateTo(com.nexusui.launcher.data.SavedSpot.HOME)
    override fun navigateWork() = navigateTo(com.nexusui.launcher.data.SavedSpot.WORK)

    @Suppress("UNUSED_PARAMETER")
    private fun routesOn(s: com.nexusui.launcher.data.Settings) = app.routes.available

    private fun navigateTo(spot: com.nexusui.launcher.data.SavedSpot) {
        lifecycleScope.launch {
            val s = app.prefs.settings.first()
            val place = s.savedPlace(spot)
            if (place == null) {
                android.widget.Toast.makeText(this@MainActivity, "Set the address in Settings → Navigation", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            // With the Google map: show the route first; Start hands it to Google Maps / Waze.
            if (routesOn(s)) { app.routes.preview(place); return@launch }
            // A spot pinned on the map goes by its coordinates, a typed address by its text.
            val at = place.latLon?.let { String.format(java.util.Locale.US, "%.6f,%.6f", it.lat, it.lon) }
            val q = Uri.encode(at ?: place.address)
            val intent = when (s.navApp) {
                NavApp.MAPS -> Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")).setPackage(NavParser.MAPS)
                NavApp.WAZE -> Intent(Intent.ACTION_VIEW, Uri.parse(if (at != null) "https://waze.com/ul?ll=$q&navigate=yes" else "https://waze.com/ul?q=$q&navigate=yes")).setPackage(NavParser.WAZE)
                NavApp.ASK -> Intent(Intent.ACTION_VIEW, Uri.parse(if (at != null) "geo:$at?q=$q(${Uri.encode(spot.label)})" else "geo:0,0?q=$q"))
            }
            if (!startSafely(intent)) startSafely(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$q")))
        }
    }

    // ---- dashboard route
    override fun searchPlaces(query: String) = app.routes.search(query)
    override fun clearSearch() = app.routes.clearSearch()
    override fun pickSuggestion(s: com.nexusui.launcher.route.Suggestion) = app.routes.pick(s)
    override fun previewPlace(p: com.nexusui.launcher.route.Place) = app.routes.preview(p)
    /** End: clear the dashboard route and stop Google Maps / Waze too (via its "Exit navigation" button). */
    override fun endRoute() {
        val wasActive = app.routes.route.value?.phase == com.nexusui.launcher.route.RoutePhase.ACTIVE
        app.routes.end()
        if (!wasActive) return // Cancel on the preview: nothing is navigating yet
        val seen = NotificationHub.nav.value?.info
        if (NotificationHub.exitNavigation()) return
        // Its Exit button couldn't be pressed. If Maps / Waze is navigating, or might be (the trip was handed to it
        // and NexusUI can't read notifications right now), open it so the trip can be stopped there.
        val handedOver = !app.freeMap
        val unknown = NotificationHub.listener == null
        if (!NotificationHub.navigating() && !(handedOver && unknown)) return
        lifecycleScope.launch {
            val pkg = seen?.packageName ?: if (app.prefs.settings.first().navApp == NavApp.WAZE) NavParser.WAZE else NavParser.MAPS
            val name = seen?.appLabel ?: if (pkg == NavParser.WAZE) "Waze" else "Google Maps"
            android.widget.Toast.makeText(this@MainActivity, "Stop navigation in $name too", android.widget.Toast.LENGTH_LONG).show()
            packageManager.getLaunchIntentForPackage(pkg)?.let { startSafely(it) }
        }
    }
    override fun toggleFavourite(p: com.nexusui.launcher.route.Place) = app.routes.toggleFavourite(p)
    override fun dropPin(lat: Double, lon: Double) = app.routes.dropPin(lat, lon)
    override fun clearPin() = app.routes.clearPin()
    override fun pinDirections() = app.routes.pinDirections()
    override fun selectRoute(index: Int) = app.routes.selectRoute(index)
    override fun refreshEtas() {
        lifecycleScope.launch {
            val s = app.prefs.settings.first()
            app.routes.refreshEtas(com.nexusui.launcher.data.SavedSpot.entries.mapNotNull { s.savedPlace(it) })
        }
    }
    override fun pickOnMap(spot: com.nexusui.launcher.data.SavedSpot): Boolean {
        if (app.routes.startPicking(spot)) return true
        android.widget.Toast.makeText(this, "End the trip first, then pin ${spot.label}", android.widget.Toast.LENGTH_LONG).show()
        return false
    }
    override fun cancelPicking() = app.routes.cancelPicking()
    override fun savePinAs(spot: com.nexusui.launcher.data.SavedSpot) {
        val p = app.routes.takePinFor(spot) ?: return
        lifecycleScope.launch {
            app.prefs.setSavedSpot(spot, com.nexusui.launcher.route.RouteMath.savedAddress(p), p.lat!!, p.lon!!)
            android.widget.Toast.makeText(this@MainActivity, "${spot.label} saved", android.widget.Toast.LENGTH_SHORT).show()
            refreshEtas()
        }
    }

    /** Start: voice guidance in Google Maps / Waze, then bring the dashboard (with the route) back to the front. */
    override fun startRoute() {
        // Android only lets an app return to the front from the background with "Display over other apps".
        // Ask once; if the user declines, the trip still starts and they press Home to come back.
        if (!app.freeMap && !canReturnToFront() && !overlayAsked) {
            overlayAsked = true
            pendingRouteStart = true
            android.widget.Toast.makeText(this, "Turn on \"Display over other apps\" so NexusUI can come back after Google Maps starts", android.widget.Toast.LENGTH_LONG).show()
            if (startSafely(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))) return
            pendingRouteStart = false
        }
        launchRoute()
    }

    private var overlayAsked = false
    private var pendingRouteStart = false
    private fun canReturnToFront() = AndroidSettings.canDrawOverlays(this)

    override fun requestReturnPermission() {
        startSafely(Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun launchRoute() {
        // Free map: NexusUI guides the trip itself; nothing to hand over.
        if (app.freeMap) { app.routes.start(); return }
        val p = app.routes.start() ?: return
        lifecycleScope.launch {
            val nav = app.prefs.settings.first().navApp
            val dest = p.latLon?.let { "${it.lat},${it.lon}" } ?: Uri.encode(p.address)
            val intent = when (nav) {
                NavApp.WAZE -> Intent(Intent.ACTION_VIEW, Uri.parse(p.latLon?.let { "https://waze.com/ul?ll=$dest&navigate=yes" } ?: "https://waze.com/ul?q=$dest&navigate=yes")).setPackage(NavParser.WAZE)
                else -> Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$dest")).setPackage(NavParser.MAPS)
            }
            if (!startSafely(intent)) {
                android.widget.Toast.makeText(this@MainActivity, "Couldn't open ${if (nav == NavApp.WAZE) "Waze" else "Google Maps"} for voice guidance", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            if (!canReturnToFront()) {
                android.widget.Toast.makeText(this@MainActivity, "Press Home to see the route on the dashboard", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            // Give the navigation app time to start guiding, then return (it keeps talking in the background).
            delay(2_500)
            runCatching {
                startActivity(Intent(this@MainActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
        }
    }

    override fun openNavCard() {
        val n = NotificationHub.nav.value ?: return
        val sent = n.contentIntent?.let { runCatching { it.send(this, 0, null, null, null, null, activityOptionsBundle()) }.isSuccess } ?: false
        if (!sent) app.apps.launchPackage(n.info.packageName)
    }

    /** Android 14+ blocks background activity starts from PendingIntents unless the sender opts in. */
    private fun activityOptionsBundle(): Bundle? = if (Build.VERSION.SDK_INT >= 34) {
        ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
    } else null

    override fun volumeStep(up: Boolean) = app.volume.step(up)
    override fun setVolume(level: Int) = app.volume.set(level)
    override fun toggleMute() = app.volume.toggleMute()

    override fun requestNotificationAccess() {
        startSafely(NotificationHub.accessSettingsIntent())
    }

    override fun requestLocation() {
        locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    override fun setDefaultLauncher() {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                runCatching { roleRequest.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME)) }.onSuccess { return }
            }
        }
        if (!startSafely(Intent(AndroidSettings.ACTION_HOME_SETTINGS))) startSafely(Intent(AndroidSettings.ACTION_SETTINGS))
    }

    override fun openAndroidSettings() { startSafely(Intent(AndroidSettings.ACTION_SETTINGS)) }

    override suspend fun bluetoothDetails(): com.nexusui.launcher.system.BtDetails {
        val d = com.nexusui.launcher.system.Connectivity.bluetoothDetails(this)
        // Android 12+: listing paired devices needs "Nearby devices". Ask once while the launcher runs.
        if (!d.permitted && d.status != com.nexusui.launcher.system.BtStatus.OFF && !askedBtForPopup) {
            askedBtForPopup = true
            bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
        return d
    }
    private var askedBtForPopup = false
    override fun wifiDetails(scan: Boolean) = com.nexusui.launcher.system.Connectivity.wifiDetails(this, scan)
    override fun cellDetails() = com.nexusui.launcher.system.Connectivity.cellDetails(this)
    override fun openBluetoothSettings() { openFirst(AndroidSettings.ACTION_BLUETOOTH_SETTINGS) }
    override fun openWifiSettings() { openFirst(AndroidSettings.ACTION_WIFI_SETTINGS) }
    override fun openMobileSettings() {
        openFirst(AndroidSettings.ACTION_NETWORK_OPERATOR_SETTINGS, AndroidSettings.ACTION_DATA_ROAMING_SETTINGS, AndroidSettings.ACTION_WIRELESS_SETTINGS)
    }

    /** Opens the first settings page this head unit has, else Android's main settings. */
    private fun openFirst(vararg actions: String) {
        if (actions.none { startSafely(Intent(it)) } && !startSafely(Intent(AndroidSettings.ACTION_SETTINGS))) toastMissing("Settings")
    }
    override fun startUpdate() = app.updater.install()
    override fun dismissUpdate() = app.updater.dismiss()
    override fun checkForUpdates() { lifecycleScope.launch { app.updater.check(manual = true) } }

    override fun setTheme(mode: ThemeMode) { lifecycleScope.launch { app.prefs.setTheme(mode) } }
    override fun setSpeedUnit(u: SpeedUnit) { lifecycleScope.launch { app.prefs.setSpeedUnit(u) } }
    override fun setTempUnit(u: TempUnit) { lifecycleScope.launch { app.prefs.setTempUnit(u) } }
    override fun setShowTime(on: Boolean) { lifecycleScope.launch { app.prefs.setShowTime(on) } }
    override fun setShowDate(on: Boolean) { lifecycleScope.launch { app.prefs.setShowDate(on) } }
    override fun setTimeFormat(f: com.nexusui.launcher.data.TimeFormat) { lifecycleScope.launch { app.prefs.setTimeFormat(f) } }
    override fun setDateFormat(f: com.nexusui.launcher.data.DateFormat) { lifecycleScope.launch { app.prefs.setDateFormat(f) } }
    override fun setDriveLanes(on: Boolean) { lifecycleScope.launch { app.prefs.setDriveLanes(on) } }
    override fun setDrivePath(on: Boolean) { lifecycleScope.launch { app.prefs.setDrivePath(on) } }
    override fun setDriveChase(on: Boolean) { lifecycleScope.launch { app.prefs.setDriveChase(on) } }
    override fun setDriveSteer(on: Boolean) { lifecycleScope.launch { app.prefs.setDriveSteer(on) } }
    override fun setCarAngles(a: com.nexusui.launcher.ui.home.CarFraming.CarAngles) { lifecycleScope.launch { app.prefs.setCarAngles(a) } }
    override fun setFloorColor(argb: Int) { lifecycleScope.launch { app.prefs.setFloorColor(argb) } }
    override fun setNavApp(a: NavApp) { lifecycleScope.launch { app.prefs.setNavApp(a) } }
    override fun setPerfMode(m: com.nexusui.launcher.data.PerfMode) { lifecycleScope.launch { app.prefs.setPerfMode(m) } }
    override fun setCar3d(on: Boolean) {
        if (on) com.nexusui.launcher.ui.home.Car3d.resetCrashGuard(this)
        lifecycleScope.launch { app.prefs.setCar3d(on) }
    }
    override fun setCarModel(id: String) { lifecycleScope.launch { app.prefs.setCarModel(id) } }
    override fun setShowFps(on: Boolean) { lifecycleScope.launch { app.prefs.setShowFps(on) } }
    override fun setDeveloperMode(on: Boolean) { lifecycleScope.launch { app.prefs.setDeveloperMode(on) } }
    override fun setHeadlightTest(t: com.nexusui.launcher.data.HeadlightTest) { lifecycleScope.launch { app.prefs.setHeadlightTest(t) } }
    override fun refreshCarModels() = app.carModels.refresh()
    override fun fetchCarPictures(carId: String, paint: com.nexusui.launcher.data.CarPaint) = app.carModels.fetchPictures(carId, paint)
    override fun downloadCarModel(m: com.nexusui.launcher.car.CarModel) = app.carModels.download(m)
    override fun cancelCarModel(id: String) = app.carModels.cancel(id)
    override fun deleteCarModel(id: String) {
        // The car showing goes back to the built-in one first.
        lifecycleScope.launch {
            if (app.prefs.settings.first().carModel == id) app.prefs.setCarModel(com.nexusui.launcher.car.CarCatalog.BUILT_IN_ID)
            app.carModels.delete(id)
        }
    }
    override fun setCarPaint(p: com.nexusui.launcher.data.CarPaint) { lifecycleScope.launch { app.prefs.setCarPaint(p) } }
    override fun setCarPaintCustom(argb: Int) { lifecycleScope.launch { app.prefs.setCarPaintCustom(argb) } }
    override fun setHome(addr: String) { lifecycleScope.launch { app.prefs.setHome(addr) } }
    override fun setWork(addr: String) { lifecycleScope.launch { app.prefs.setWork(addr) } }

    override fun setObdSource(s: ObdSourceType) {
        if (s == ObdSourceType.BLUETOOTH && Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT)
        lifecycleScope.launch { app.prefs.setObdSource(s) }
    }

    override fun pickObdDevice(addr: String, name: String, ble: Boolean) { lifecycleScope.launch { app.prefs.setObdDevice(addr, name, ble) } }

    override fun scanBleObd(): kotlinx.coroutines.flow.Flow<List<Pair<String, String>>>? {
        val needed = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        val missing = needed.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) { bleScanPermission.launch(missing.toTypedArray()); return null }
        return com.nexusui.launcher.obd.ElmBleLink.scan(this)
    }

    @android.annotation.SuppressLint("MissingPermission")
    override fun bondedDevices(): List<Pair<String, String>> {
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) { bluetoothPermission.launch(Manifest.permission.BLUETOOTH_CONNECT); return emptyList() }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty().map { it.address to (it.name ?: it.address) }
                .sortedByDescending { (_, n) -> n.contains("OBD", true) || n.contains("ELM", true) || n.contains("V-LINK", true) }
        }.getOrDefault(emptyList())
    }

    // ---- headlights (ILL)
    override fun lightsLearnOff() { lightsOffSnapshot = app.lights.snapshot() }
    override fun lightsLearnOn(): String {
        val off = lightsOffSnapshot ?: return "Start again: switch the lights off first."
        val src = com.nexusui.launcher.system.LightsLogic.learn(off, app.lights.snapshot())
        lightsOffSnapshot = null
        if (src == null) return "No signal changed. Your head unit doesn't seem to share the ILL wire with apps."
        lifecycleScope.launch { app.prefs.setLightsSource(src.encode()) }
        return "Found: ${src.label()}"
    }
    override fun lightsDisable() { lifecycleScope.launch { app.prefs.setLightsSource("off") } }

    // ---- calls
    override fun answerCall() = app.calls.answer()
    override fun endCall() = app.calls.end(ringing = NotificationHub.call.value?.info?.phase == com.nexusui.launcher.notify.CallPhase.RINGING ||
        (NotificationHub.call.value == null && app.calls.telecomState() == com.nexusui.launcher.system.TelecomCall.RINGING))
    override fun toggleCallMute() { callMuted = app.calls.toggleMute(callMuted) }
    override fun switchCallAudio() { app.calls.switchAudio() }
    override fun requestCallPermission() {
        phonePermission.launch(arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS))
    }

    override fun setObdExtended(on: Boolean) = app.obd.setExtended(on)
    override fun readObdCodes() = app.obd.readCodes()
    override fun clearObdCodes() = app.obd.clearCodes()
    override fun resetTrip() = app.fuel.resetTrip()
    override fun filledUp(addedLitres: Double?) = app.fuel.filledUp(addedLitres)
    override fun setMapEngine(e: com.nexusui.launcher.data.MapEngine) { lifecycleScope.launch { app.prefs.setMapEngine(e) } }
    override fun setGoogleKey(key: String) { lifecycleScope.launch { app.prefs.setGoogleKey(key) } }
    override fun setResumeMusic(on: Boolean) { lifecycleScope.launch { app.prefs.setResumeMusic(on) } }
    override fun setOfferTrip(on: Boolean) { lifecycleScope.launch { app.prefs.setOfferTrip(on) } }
    override fun setOpenOnStart(on: Boolean) { lifecycleScope.launch { app.prefs.setOpenOnStart(on) } }
    override fun loadOfflineAreas() = app.offlineMaps.load()
    override fun saveOfflineArea(name: String, lat: Double, lon: Double, radiusKm: Int) = app.offlineMaps.save(name, lat, lon, radiusKm)
    override fun updateOfflineArea(id: Long) = app.offlineMaps.update(id)
    override fun deleteOfflineArea(id: Long) = app.offlineMaps.delete(id)
    private var autoStartTrip by mutableStateOf(false)
    override fun continueTrip() {
        val t = app.resumeOnStart.take() ?: return
        lifecycleScope.launch {
            // Right after the car starts there may be no GPS fix yet; the route needs one.
            kotlinx.coroutines.withTimeoutOrNull(20_000) { app.location.location.first { it != null } }
            autoStartTrip = true
            app.routes.preview(t.destination)
        }
    }
    override fun dismissTrip() = app.resumeOnStart.dismiss()
    override fun setTankL(l: Int) { lifecycleScope.launch { app.prefs.setTankL(l) } }
    override fun setEngineCc(cc: Int) { lifecycleScope.launch { app.prefs.setEngineCc(cc) } }

    // ---------------- helpers ----------------

    @android.annotation.SuppressLint("MissingPermission")
    private fun isDefaultLauncher(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    // ---- trip log, maintenance, fuel
    override fun clearTrips() = app.carCare.clearTrips()
    override fun setOdometer(km: Int) = app.carCare.setOdometer(km)
    override fun markServiceDone(item: com.nexusui.launcher.system.ServiceItem) = app.carCare.markDone(item)
    override fun setServiceInterval(item: com.nexusui.launcher.system.ServiceItem, km: Int) = app.carCare.setInterval(item, km)
    override fun stopService(item: com.nexusui.launcher.system.ServiceItem) = app.carCare.stopTracking(item)
    override fun snoozeService(item: com.nexusui.launcher.system.ServiceItem) = app.carCare.snooze(item)
    override fun findFuel() = app.routes.findFuel()
    override fun addStop() = app.routes.addStop()

    override fun openEqualizer() {
        val i = com.nexusui.launcher.system.SoundSettings.intent(this, app.apps.apps.value)
        if (i == null || !startSafely(i)) android.widget.Toast.makeText(this, "No equaliser found on this unit", android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun openMusicSearch() {
        val pkg = NotificationHub.media.value?.packageName ?: app.lastMedia.last.value?.packageName
        if (pkg == null) { openMediaApp(); return }
        if (com.nexusui.launcher.system.SoundSettings.searchIntents(pkg).none { startSafely(it) }) openMediaApp()
    }

    override fun pickGoogleAccount() {
        val i = android.accounts.AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
        if (runCatching { pickAccount.launch(i) }.isFailure) android.widget.Toast.makeText(this, "This unit can't show its accounts", android.widget.Toast.LENGTH_SHORT).show()
    }
    override fun clearGoogleAccount() { lifecycleScope.launch { app.prefs.setProfileAccount("") } }
    override fun setProfileName(name: String) { lifecycleScope.launch { app.prefs.setProfileName(name) } }
    override fun pickProfilePhoto() { runCatching { pickProfileImage.launch(arrayOf("image/*")) } }
    override fun clearProfilePhoto() {
        lifecycleScope.launch {
            app.prefs.setProfilePhoto("")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { java.io.File(filesDir, "profile").listFiles()?.forEach { it.delete() } }
        }
    }
    override fun setMapNorthUp(on: Boolean) { lifecycleScope.launch { app.prefs.setMapNorthUp(on) } }
    override fun setAvoidTolls(on: Boolean) {
        lifecycleScope.launch { app.routes.avoidTolls = on; app.routes.recompute(); app.prefs.setAvoidTolls(on) }
    }

    // ---- voice commands
    override fun voiceCommand() {
        val i = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "en-US")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a command, like \"Navigate home\" or \"Next song\"")
            .putExtra(android.speech.RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        try { voiceRequest.launch(i) } catch (_: ActivityNotFoundException) {
            android.widget.Toast.makeText(this, "This head unit has no speech recognition (install the Google app)", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun runVoice(heard: String) {
        val V = com.nexusui.launcher.system.VoiceCommand
        fun say(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_SHORT).show()
        when (val c = V.parse(heard)) {
            is com.nexusui.launcher.system.VoiceCommand.Navigate -> {
                say("Finding ${c.query}…")
                lifecycleScope.launch { if (!app.routes.searchAndPreview(c.query)) say("Couldn't find \"${c.query}\"") }
            }
            com.nexusui.launcher.system.VoiceCommand.Home -> navigateHome()
            com.nexusui.launcher.system.VoiceCommand.Work -> navigateWork()
            com.nexusui.launcher.system.VoiceCommand.FindFuel -> { app.routes.findFuel(); searchRequest++ }
            com.nexusui.launcher.system.VoiceCommand.StopNavigation -> if (app.routes.route.value != null) endRoute() else say("Not navigating")
            com.nexusui.launcher.system.VoiceCommand.Play -> if (NotificationHub.media.value?.isPlaying != true) playPause()
            com.nexusui.launcher.system.VoiceCommand.Pause -> if (NotificationHub.media.value?.isPlaying == true) playPause()
            com.nexusui.launcher.system.VoiceCommand.Next -> next()
            com.nexusui.launcher.system.VoiceCommand.Previous -> previous()
            com.nexusui.launcher.system.VoiceCommand.VolumeUp -> repeat(2) { volumeStep(true) }
            com.nexusui.launcher.system.VoiceCommand.VolumeDown -> repeat(2) { volumeStep(false) }
            com.nexusui.launcher.system.VoiceCommand.Mute -> toggleMute()
            is com.nexusui.launcher.system.VoiceCommand.Call -> call(c.who)
            is com.nexusui.launcher.system.VoiceCommand.Open -> {
                val want = c.app.lowercase()
                val hit = app.apps.apps.value.let { all -> all.firstOrNull { it.label.lowercase() == want } ?: all.firstOrNull { it.label.lowercase().contains(want) } }
                if (hit != null) launch(hit) else say("No app called \"${c.app}\"")
            }
            is com.nexusui.launcher.system.VoiceCommand.Unknown -> say("Didn't catch that: \"$heard\"")
        }
    }

    /** A number is dialled as is; a name is looked up in the contacts (the call itself is one tap in the phone app). */
    private fun call(who: String) {
        com.nexusui.launcher.system.VoiceCommand.phoneNumber(who)?.let { dial(it); return }
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            pendingCall = who; contactsPermission.launch(Manifest.permission.READ_CONTACTS); return
        }
        callByName(who)
    }

    private fun callByName(who: String) {
        val number = runCatching {
            contentResolver.query(
                android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$who%"), null,
            )?.use { c ->
                var best: String? = null
                while (c.moveToNext()) {
                    val name = c.getString(0).orEmpty(); val num = c.getString(1)
                    if (name.equals(who, ignoreCase = true)) return@use num
                    if (best == null) best = num
                }
                best
            }
        }.getOrNull()
        if (number != null) dial(number)
        else android.widget.Toast.makeText(this, "\"$who\" isn't in this head unit's contacts. Open the phone app to call.", android.widget.Toast.LENGTH_LONG).show()
    }

    private fun dial(number: String) {
        if (!startSafely(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))) {
            android.widget.Toast.makeText(this, "No phone app to call $number", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun startSafely(i: Intent): Boolean = try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: ActivityNotFoundException) { false } catch (_: SecurityException) { false }

    private fun toastMissing(label: String) =
        android.widget.Toast.makeText(this, "Couldn't open $label", android.widget.Toast.LENGTH_SHORT).show()
}

/**
 * Lays the UI out on a fixed 1024×600 dp design canvas and scales it to the real screen,
 * like a vehicle display. Extra aspect-ratio space widens/heightens the canvas rather than letterboxing.
 */
@Composable
fun ScaledCanvas(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = LocalDensity.current
        val wDp = maxWidth.value; val hDp = maxHeight.value
        val scale = min(wDp / CANVAS_W, hDp / CANVAS_H)
        val w = wDp / scale; val h = hDp / scale
        CompositionLocalProvider(LocalDensity provides Density(d.density * scale, fontScale = 1f)) {
            androidx.compose.foundation.layout.Box(Modifier.requiredSize(w.dp, h.dp)) { content() }
        }
    }
}

@Composable
private fun <T> remember(vararg keys: Any?, calc: () -> T): T = androidx.compose.runtime.remember(*keys) { calc() }
