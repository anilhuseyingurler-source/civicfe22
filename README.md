<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/nexusui-wordmark-on-dark.png">
    <img alt="NexusUI" src="docs/brand/nexusui-wordmark-on-light.png" width="420">
  </picture>
</p>

<p align="center"><b>A Tesla-style home screen for Android head units.</b><br>
A 3D car that drives with you, live engine data from an OBD-II adapter, and turn-by-turn on the dashboard.</p>

<p align="center">
  <a href="https://github.com/iamfercatapang/NexusUI/releases/latest/download/NexusUI.apk"><b>Download NexusUI.apk</b></a>
  ·
  <a href="https://github.com/iamfercatapang/NexusUI/releases/latest">Release notes</a>
</p>

![NexusUI at night: the car with its headlights on](screenshots/home-night.png)

| Day | Driving |
|---|---|
| ![The car and the map by day](screenshots/split-day.png) | ![The chase view while driving at night](screenshots/chase-night.png) |
| ![The car by day](screenshots/home-day.png) | ![Navigating with the route on the road](screenshots/navigate-night.png) |

## Features

**The car**
- A **3D car** as the home screen's centrepiece: a Tesla Model 3 built in, with a floor reflection and a lit studio
  floor. Drag it round to look at it from any side.
- **Driving view:** above about 8 km/h the camera glides behind the car (Tesla's chase view), the lane lines run past
  at your real speed, the wheels turn and the car leans into bends. It glides back when you stop.
- **Lamps that follow your headlights:** when the head unit reports the lights on, the 3D car's headlights and tail
  lights glow and their beams light the night floor.
- **Paint and cars:** choose a paint colour (or any colour from the wheel), the floor colour, and download other cars
  (a Toyota Avanza and a Toyota Corolla so far) from Settings → Car.

**Navigation**
- A **vector map** (OpenFreeMap, no account needed) beside the car: north-up when parked, heading-up and close in
  while driving. Swipe the car panel to switch between the full-screen car and the car + map.
- **Search, routes and voice guidance** built in: search places, drop a pin, compare up to three routes, then follow
  the turn card and the route drawn on the road in front of the 3D car.
- **Google Maps and Waze on the dashboard:** while either app navigates, its next turn, distance and arrival time
  show on NexusUI's map. Navigate / Home / Work open the app you prefer.
- **Optional Google search and routes** with your own API key (see below). Without one, everything uses free services.
- **Offline maps:** save the map around you so it still shows without a data connection.

**The car's data (OBD-II)**
- Pair a Bluetooth **ELM327 OBD-II adapter** for **live speed, RPM, coolant temperature and battery voltage** on the
  dashboard, plus engine load, throttle, intake air, air flow, timing and fuel trims in Settings → Service.
- **Warnings** under the speed: engine hot or cold, battery voltage out of range, low fuel.
- **Trouble codes:** read and clear the engine's fault codes, with a plain-English description of common ones.
- **Fuel:** the tank level and range when the car reports it. For cars that don't, NexusUI estimates it from your
  fill-ups and the fuel the engine burns.
- Without an adapter, the speed comes from GPS.

**Everyday**
- **Music card** for whatever is playing (YouTube Music, Spotify, radio apps), with its queue.
- **Dock** with up to six pinned apps and your recent ones, and a searchable **app drawer**.
- **Day and night themes** that follow sunrise and sunset, and a brightness level for each.
- **Phone calls** on screen when your phone is connected, **weather**, a **trip log** and **maintenance reminders**.
- **Updates itself** from this page.

| | |
|---|---|
| ![Route choices](screenshots/route-night.png) | ![Navigating by day](screenshots/navigate-day.png) |
| ![Downloadable car models](screenshots/car-models-day.png) | ![Live engine data](screenshots/service-day.png) |

## Install

1. On the head unit's browser, open
   **[github.com/iamfercatapang/NexusUI/releases/latest/download/NexusUI.apk](https://github.com/iamfercatapang/NexusUI/releases/latest/download/NexusUI.apk)**
   and open the downloaded file. Android asks to allow installing from the browser once.
2. Open NexusUI and allow what it asks for: location (map, GPS speed), Bluetooth (the OBD adapter), notification
   access (music and Google Maps / Waze turns) and, if you like, calls.
3. Press the head unit's Home button and choose **NexusUI** as the default home app ("Always").
4. Optional: Settings → Service → OBD adapter to pair your ELM327 adapter, and Settings → Lights to teach NexusUI how
   your head unit reports the headlights.

NexusUI checks for new versions every few hours and installs them with one tap (Settings → Software).

**Needs** Android 8.0 or newer. The 3D car needs OpenGL ES 3 (almost every head unit has it); otherwise photos of the
car are shown. Units with less than 2.5 GB of memory start in a low-performance mode that keeps everything smooth.

## Google search and routes (optional)

The map is always OpenFreeMap, and search, routes and addresses use free services (Photon, OSRM, OpenStreetMap). To
use Google's instead, with live traffic and voice guidance handed to Google Maps or Waze:

1. In [Google Cloud Console](https://console.cloud.google.com/), create a project, enable **Routes API**,
   **Places API (New)** and **Geocoding API**, and create an API key. Google bills these APIs past a free monthly
   allowance, so set a budget alert.
2. Restrict the key to those three APIs.
3. In NexusUI, Settings → Navigation → **Google API key**: paste it and save. It stays on the head unit.
4. Choose **Google** under *Search and routes*.

## Credits

NexusUI isn't affiliated with Tesla, Inc., Toyota or Google. Tesla and Model 3 are trademarks of Tesla, Inc.; Toyota,
Avanza and Corolla are trademarks of Toyota Motor Corporation. The look is inspired by modern in-car screens.

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors; map tiles by
  [OpenFreeMap](https://openfreemap.org) / OpenMapTiles; free search by [Photon](https://photon.komoot.io) (komoot);
  free routes by [OSRM](https://project-osrm.org) on FOSSGIS servers; weather by [Open-Meteo](https://open-meteo.com).
- 3D car (built in): ["Tesla Model 3 (Realistic Graphics)"](https://sketchfab.com/3d-models/tesla-model-3-realistic-graphics-4cf4fa457fbe4f32808348d7b8a13939)
  by [ChoochooLi](https://sketchfab.com/ChoochooLi-sketchfab), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/),
  simplified and recoloured, its lamps and wheels made separate parts
  ([details](licenses/Tesla-Model-3-3D-model-CC-BY-4.0.txt)).
- Downloadable cars:
  ["2015 Toyota Avanza G 1.3"](https://sketchfab.com/3d-models/2015-toyota-avanza-g-13-711adccbd846427b9dbca71e27fee50b)
  by [Raysh](https://sketchfab.com/Ray2007ben) with
  ["Volk Racing CE28 Rims"](https://sketchfab.com/3d-models/volk-racing-ce28-rims-a24d5298b8cc44a3aae37fe2864ae2b5)
  by [MrDogeSuper](https://sketchfab.com/MrDogeSuper) and tyres from
  ["Car wheels and tire"](https://sketchfab.com/3d-models/car-wheels-and-tire-ad9408b064944521975c9934cf184408)
  by [Márcio Meireles](https://sketchfab.com/marciomeireles);
  ["Toyota Corolla"](https://sketchfab.com/3d-models/toyota-corolla-723da379600d4fb9a3e9687e99ca68d5)
  by [Nieve5677](https://sketchfab.com/niev). All [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), changed
  for NexusUI as described in [`licenses/`](licenses/).
- [Inter](https://rsms.me/inter/) typeface © The Inter Project Authors, [SIL Open Font License 1.1](licenses/Inter-OFL.txt).
- 3D rendering with [Filament](https://github.com/google/filament) and maps with
  [MapLibre](https://maplibre.org) (Apache 2.0 / BSD).

## Source code and licence

NexusUI is free software. Its full source code is in this repository, under the
[GNU General Public License v3.0](LICENSE): you can read it, build it, change it and share it. If you share a changed
version, it has to stay under the GPL with its source code published as well, and keep the credits.

Copyright © 2026 iamfercatapang.

**What each release was built from.** Every release names the exact commit of this repository it was built from,
and the SHA-256 of its `NexusUI.apk`. Every push here is also built by GitHub Actions (*Actions* tab), so you can see
the code compiles as published.

**Build it yourself.** With JDK 17 and the Android SDK 35:

```
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

A build of your own is signed with your own key, so uninstall the release version before installing it.
