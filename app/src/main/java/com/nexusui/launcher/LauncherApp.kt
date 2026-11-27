package com.nexusui.launcher

import android.app.Application
import com.nexusui.launcher.data.Prefs
import com.nexusui.launcher.launcher.AppRepository
import com.nexusui.launcher.obd.ObdManager
import com.nexusui.launcher.system.LocationTracker
import com.nexusui.launcher.system.VolumeController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LauncherApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var prefs: Prefs; private set
    lateinit var apps: AppRepository; private set
    lateinit var obd: ObdManager; private set
    lateinit var location: LocationTracker; private set
    lateinit var volume: VolumeController; private set
    lateinit var weather: com.nexusui.launcher.system.WeatherRepository; private set
    lateinit var placeName: com.nexusui.launcher.system.PlaceNameRepository; private set
    lateinit var lights: com.nexusui.launcher.system.LightsMonitor; private set
    lateinit var calls: com.nexusui.launcher.system.CallControl; private set
    lateinit var fuel: com.nexusui.launcher.obd.FuelTracker; private set
    @Volatile private var fuelSettings = com.nexusui.launcher.data.Settings()
    lateinit var routes: com.nexusui.launcher.route.RouteManager; private set
    lateinit var voice: com.nexusui.launcher.system.Voice; private set
    /** Free search and routes in use (no Google key, or Free chosen): free routing + NexusUI's own guidance. */
    @Volatile var freeMap = true
    /** The user's Google API key from Settings (blank = none). */
    @Volatile var googleKey = ""
    /** The dashboard (MainActivity) is in the foreground. */
    @Volatile var dashboardVisible = false
    lateinit var lastMedia: com.nexusui.launcher.notify.LastMedia; private set
    lateinit var brightness: com.nexusui.launcher.system.BrightnessControl; private set
    lateinit var updater: com.nexusui.launcher.update.Updater; private set
    lateinit var carModels: com.nexusui.launcher.car.CarModelStore; private set
    lateinit var resumeOnStart: com.nexusui.launcher.system.ResumeOnStart; private set
    lateinit var carCare: com.nexusui.launcher.system.CarCare; private set
    lateinit var offlineMaps: com.nexusui.launcher.map.OfflineMaps; private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        apps = AppRepository(this, appScope)
        obd = ObdManager(this, appScope, prefs.settings)
        location = LocationTracker(this)
        // GPS from the start (the trip log runs even before the dashboard is first shown); 1 s updates throughout.
        location.start(); location.setFast(true)
        volume = VolumeController(this)
        weather = com.nexusui.launcher.system.WeatherRepository(appScope, location.location)
        placeName = com.nexusui.launcher.system.PlaceNameRepository(appScope, location.location)
        lights = com.nexusui.launcher.system.LightsMonitor(this)
        calls = com.nexusui.launcher.system.CallControl(this)
        brightness = com.nexusui.launcher.system.BrightnessControl(this)
        lastMedia = com.nexusui.launcher.notify.LastMedia(this, appScope)
        voice = com.nexusui.launcher.system.Voice(this)
        routes = com.nexusui.launcher.route.RouteManager(
            appScope, com.nexusui.launcher.route.GoogleWeb(this) { googleKey }, location.location, prefs.placesStore,
            freeMode = { freeMap },
            speak = { voice.speak(it) }, stopSpeaking = { voice.stop() },
            mph = { fuelSettings.speedUnit == com.nexusui.launcher.data.SpeedUnit.MPH },
            onTripStarted = { p -> appScope.launch { prefs.saveTrip(p, System.currentTimeMillis()) } },
            onTripFinished = { appScope.launch { prefs.clearTrip() } },
            onStopReached = { p -> resumeOnStart.offerNow(p) },
        )
        fuel = com.nexusui.launcher.obd.FuelTracker(
            appScope, obd.state, tankL = { fuelSettings.tankL }, displacementL = { fuelSettings.engineCc / 1000.0 }, store = prefs.fuelStore,
        )
        appScope.launch {
            prefs.settings.collect { s ->
                fuelSettings = s
                routes.avoidTolls = s.avoidTolls
                lights.setSource(com.nexusui.launcher.system.LightsSource.decode(s.lightsSource))
            }
        }
        // A new Google Maps / Waze instruction (often their reroute): the dashboard's route may follow at once.
        appScope.launch {
            var last: String? = null
            com.nexusui.launcher.notify.NotificationHub.nav.collect { n ->
                val now = n?.info?.instruction
                if (now != null && last != null && now != last) routes.onNavInstruction()
                last = now
            }
        }
        updater = com.nexusui.launcher.update.Updater(this, appScope).also { it.startPeriodicChecks() }
        carModels = com.nexusui.launcher.car.CarModelStore(this, appScope)
        carCare = com.nexusui.launcher.system.CarCare(this, appScope)
        resumeOnStart = com.nexusui.launcher.system.ResumeOnStart(this, appScope)
        offlineMaps = com.nexusui.launcher.map.OfflineMaps(this, appScope)
    }
}
