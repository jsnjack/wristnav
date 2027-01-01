# AGENTS.md

> See [AGENTS.universal.md](./AGENTS.universal.md) and [AGENTS.android.md](./AGENTS.android.md) for shared conventions.
> Refresh: `make standards`

---

## Overview

Wristnav is walking and cycling navigation for a Garmin Forerunner 255, built
for walks in town and in nature, for city-bike rides in town at about
25 km/h (`TravelMode`, sent to the watch as `cfg[4]`), and for walks with
public transport between (`TravelMode.TRANSIT`, planned by Transitous). The Android app
plans a route (BRouter, Valhalla and OSRM in the order set in
Settings, each the fallback of the one before), takes the
streets around it from OpenFreeMap's vector tiles, and sends both
to the Connect IQ watch app. The watch draws a heading-up street view with the
route, buzzes before each turn, notices when the walker leaves the route, and
asks the phone for a new route. The usual start is two taps: Share on a place
in Google Maps, then Send to watch. Every service is free and keyless
(BRouter, FOSSGIS Valhalla and OSRM, Transitous, OpenOV, Photon, Nominatim, OpenFreeMap): never add one
that needs an account or an API key.

The watch guides on its own: it matches GPS fixes to the route, times the
alerts and records the walk. The phone is needed only to deliver routes and
departures, to answer reroute requests, and as a last resort for its position
while the watch's GPS has no fix. The approved design is
[docs/prototypes.html](docs/prototypes.html); it is the spec for both screens.

---

## Layout

```
watch/                     Connect IQ watch app (Monkey C, API 5.0+, for fr255; fr265 is a side build)
  manifest.xml             app id 04122e9a-…, which the phone's WatchLink.WATCH_APP_ID must match; manifest-fr265.xml has the same id
  monkey.jungle            live build; demo.jungle builds the demo walk instead; fr265.jungle and fr265-demo.jungle the same for the Forerunner 265
  source/
    WristnavApp.mc         entry; skips start-up under unit tests
    NavController.mc       owns all state: GPS, phone messages, guidance, reroute and departure requests, storage, the walk's summary
    Guidance.mc            route matching, turn alerts, off-route and arrival, rides on public transport (pure logic)
    Route.mc Streets.mc    decode the phone's messages (Route.mc also chooses among a ride's departures); Codec.mc base64 and int16, Geo.mc the grid
    Station.mc             the way through a station step by step, and the way back after a missed stop
    Feel.mc                steps, floors and stops by the watch's sensors where GPS is gone (on trial)
    Track.mc               the walked path with its times, thinned to 400 points
    MapView.mc Draw.mc     the map page, data page, free ride and waiting page; arrows, flag, icons
    Canvas.mc              what the pages draw on: the 255's screen itself, or on the 265 the same page 1.6 times larger
    Buttons.mc             the button needed now, lit with a word, and the names of all
    NavDelegate.mc         buttons and the menus
    Recorder.mc Buzz.mc    activity recording and vibration patterns
    PhoneLink.mc Format.mc phone transmit/receive; distance, time and pace text
    GpsTimeline.mc         bounded event text sent with the recording for the phone's gps.log
    RideDiagnostics.mc     battery, GPS and screen counters for the recording, decoded by watch/RideDiagnostics.kt
    Log.mc LogBook.mc      the app log, GARMIN/Apps/LOGS/WRISTNAV.TXT on the watch (docs/simulator.md); its lines kept for the phone
    Demo.mc                (:demo) walk with a missed turn and reroute; (:live) empty stub
    test/                  (:test) unit tests and fixtures, run in the simulator
android/                   companion app (Kotlin, Compose), its own Gradle build
  app/src/main/java/io/github/jsnjack/wristnav/
    geo/                   LatLon, the shared Grid, polyline codec, Douglas–Peucker
    route/                 Router, TravelMode, BRouterRouter, ValhallaRouter, OsrmRouter, FallbackRouter (Provider order), Turns (which turns buzz)
    transit/               Transitous (public transport trips, the stops' departure boards and options), TripRoute (a trip as one route with rides), StationGuide (stairs, floors, entrance, part of the train), LineTimes (learned seconds between stops), LivePlatforms (changed platforms of Dutch trains, OpenOV)
    search/SavedPlaces.kt  favourites, recent destinations, saved routes (start, destination, mode)
    search/Photon.kt       place suggestions, near-first search and naming a tapped point (Photon)
    search/PlaceFinder.kt  who answers when Photon fails: Nominatim (search only, never as you type), the geocoder
    streets/               TileStreets (OpenFreeMap tiles, VectorTile) and StreetEncoder (watch street records)
    explore/               Surroundings: a free ride's street, area and landmarks from the tiles
    watch/Protocol.kt      every message to and from the watch, with recording diagnostics in RideDiagnostics.kt
    share/                 Google Maps share text, map URLs, geo: URIs, short-link resolver
    track/                 GPX files (Gpx) and walking a track: join point, lead-in, turns at junctions (TrackRoute)
    nav/                   NavigationSession: plan, send (from a chosen start too), hello, reroute, departures, street retries; ModePlans (the way and time by every mode); PhoneGps (the phone's position for a watch without GPS); PhoneLog (phone.log, written through AppLog) and TripLog (its words for plans and journeys); GpsLog (gps.log); FeelLog (feel.log); HistoryLog
    history/               History: Journey, HistoryBook (one JSON file each), Totals, Stops, Speeds, Heatmap, Estimate, Sketch (the map behind a journey in the list), FreeNames (a free ride named by where it went); the watch's summary completes a journey
    net/                   Http interface and the HttpURLConnection implementation
    ui/                    MainScreen (map, search bar, bottom panel), RouteMap (MapLibre), Settings, HistoryUi, Sketches (drawn and kept), SavedRoutesUi
    Navigator.kt           wires session, watch link, location, search; one per process
    PowerSaving.kt         whether power saving stops the phone's GPS with the screen off
    WatchLink.kt           Connect IQ SDK: device status, send queue with retries
    NavigationService.kt   connectedDevice and location foreground service and its notification
    WatchCompanion.kt      the watch as Android's companion device; WatchCompanionService starts the app when it connects
  app/src/main/resources/brouter/  the BRouter ride profile the phone uploads
  app/src/main/resources/stations/  Dutch metro platforms, made by scripts/metro-platforms.py
scripts/                   headless-gui.sh (from standards), install-watch.sh, sim/ (simulator container)
docs/                      protocol, navigation, routing, streets, sharing, simulator, prototypes.html
```

---

## Commands

```bash
make check          # vet -> build -> test -> lint -> agents-size; run after every change
make android-check  # debug APK + JVM tests + Android lint
make lock           # rewrite the Gradle lockfiles after a dependency or toolchain change
make build          # bin/wristnav.prg, bin/wristnav-demo.prg and bin/wristnav.apk
make test           # watch unit tests in the headless simulator, then Android JVM tests
make screenshots    # demo walk in the headless simulator -> bin/shots
make check-265      # build and test the Forerunner 265 side build (part of make release); screenshots-265 for its pages
make phone-screenshots  # phone screens via Robolectric/Roborazzi -> bin/phone-shots
make route-check    # BRouter profiles on 18 Amsterdam trips, live brouter.de (docs/routing.md)
make phone-maps     # real OpenFreeMap maps for those screens (headless Chrome), then retake them
make install        # adb install -r bin/wristnav.apk
make install-watch  # copy bin/wristnav.prg to a watch connected by USB
make logs           # adb logcat -s Wristnav
make phone-log      # the phone's own log of the last weeks with the watch's (docs/navigation.md, "Measuring a walk"); read it first on any complaint
make gps-log        # what GPS did on the last walks and rides, watch and phone; read it first on a GPS complaint
make feel-log       # what the watch felt in stations (trial) against the real stops
make release        # validate, GitHub release (APK + both PRGs), then the APK on the install page
make publish-apk    # put the signed APK on the install page again (retry)
make standards      # refresh AGENTS.*.md and scripts/headless-gui.sh
```

`make vet` is the strict type check (`monkeyc -l 3`) of the watch app with its
tests. `make lint` runs Android lint and fails on any monkeyc warning. There is
no Monkey C formatter and no Kotlin formatter configured; match the
surrounding style (4-space indent, `//!` doc comments on public Monkey C
symbols, KDoc on public Kotlin symbols).

Android builds use Gradle 9.8.1, AGP 9.4.1 with Kotlin 2.4.21, SDK 37 and build
tools 37.0.0; minimum SDK 33, target 37. It must work on Android 16 (One UI
8.5), so it uses no Android 17-only APIs. The APK version comes from `monova`
through `-PappVersion`; the code is `major * 1,000,000 + minor * 1,000 + patch`,
and 0.0.1 without it. The watch app signs with the Connect IQ developer key
`CIQ_KEY` (default: the watchface repository's key).

Signing is a deliberate exception to AGENTS.android.md's dedicated-key rule
(decided 2026-12-06): every APK, debug and release, is signed with the
personal key Wallet and Weather Widget use, `~/.android/debug.keystore`
(alias `androiddebugkey`, certificate SHA-256 `53d59ccc…13ebf`, pinned in
`APP_CERT_SHA256`), so `make install` builds and releases update each other.
`make release` uploads `wristnav.apk` and `wristnav.prg` to the GitHub release
and the APK to the install page (`make publish-apk` retries that step).

---

## Rules that cross the two apps

- **One grid formula.** Coordinates travel as int16 metres east and north of
  the walk's origin: `x = (lon − lon0) × 111195.08 × cos(lat0)`,
  `y = (lat − lat0) × 111195.08`. `Grid` (Kotlin) and `Geo.Projection` (Monkey C)
  must stay identical, and the origin stays fixed across reroutes. When
  `lat0`/`lon0` change the watch drops its streets and moves the track of a
  running recording to the new grid. A free ride (no route) takes its first
  fix as the origin.
- **One protocol.** Message keys, turn codes (`TurnCode`) and street kinds
  (`StreetKind`) are defined twice, in `watch/Protocol.kt` and in the watch's
  `Route.mc`, `Streets.mc` and `NavController.mc`. Change both sides and
  [docs/protocol.md](docs/protocol.md) together.
- **The hello resyncs everything.** Messages are best effort. The watch says
  hello on start-up and whenever the phone reconnects, with the route and
  street ids it holds, and the phone resends what differs. Do not add
  acknowledgements or persistent queues instead. The one exception is the
  walk's summary, which the watch keeps until the phone answers `got`:
  Connect IQ reports a message delivered once Garmin Connect has it, even
  when the phone app is not running. Between hellos the phone
  sends again only the street chunks its own link gave up.
- **One version.** Both apps carry monova's version: the APK through
  `-PappVersion`, the watch through `bin/version/version.xml`, which the
  Makefile writes and the jungles read (so build the watch through make). The
  watch sends it in its hello and the phone warns when it differs: the phone
  updates from the install page, the watch only by `make install-watch`.
- **No wrong directions in stations.** `StationGuide` says only what the map
  proves; where floors do not add up it leaves the platform or exit alone, with
  at most a long passage's name.
- **Every departure, not the best ones.** The watch's lists come from the stop's
  departure board; a trip search drops trains that others match or overtake.
- **Ids are unique across walks** (`Settings.nextId`), so a watch that kept an
  old route never mistakes it for the current one.
- **The watch decides when to reroute.** Off-route detection, the request
  limit (20 s, growing to 2 minutes while unanswered) and the alerts run on the watch with the `cfg` values from the
  phone's settings. The phone only answers requests (and "Reroute now" asks the
  watch for its position with `locate`).
- **Build variants by annotation.** `monkey.jungle` excludes `(:demo)` code,
  `demo.jungle` excludes `(:live)` code, the fr265 jungles exclude `(:native)`
  and all others `(:scaled)` (`Canvas.mc`), and `(:test)` code exists only in
  unit-test builds. `(:release)` and `(:debug)` are monkeyc's own; do not use them.
- **The Forerunner 255 comes first.** Lay pages out in its 260 pixels and draw
  on the `Canvas` passed in, never on a `Dc` of your own; the 265 scales it
  (docs/simulator.md, "The Forerunner 265").
- **Time on the watch comes from `NavController.millis`**, never
  `System.getTimer`, which turns negative 25 days after a restart.
- **No positions in logs** on either side, with one exception: the phone's own
  file holds them, written only through `AppLog.position`, never in Android's log. No names anywhere. Photon and Nominatim get the position rounded
  to two decimals (about 1 km), never the exact one.

---

## Traps

- The simulator stops at a modal "There is no data connection" dialog when the
  app transmits with no phone. Unit tests therefore skip `controller.start()`
  (`$ has :UnitTestRun`, defined only in test builds), and the demo build never
  transmits (`Demo.SIMULATED_PHONE`).
- `monkeydo -t` exits 1 even when every test passes; `sim-shot.sh` decides by
  the `PASSED (... failed=0, errors=0)` line.
- Under `scripts/headless-gui.sh` there is no systemd session bus, so Podman
  needs `--cgroup-manager=cgroupfs` (inside `sim-shot.sh`) and the wrapper
  needs `HEADLESS_SHARE_RUNTIME=1` (in the Makefile). Never run the simulator
  on the desktop.
- `Geo.Projection.hasOrigin` compares doubles exactly: always send the same
  `lat0`/`lon0` values for one walk.
- Street tiles come from the URL in OpenFreeMap's TileJSON, which changes
  weekly: never hard-code a tile URL. Overpass was dropped for being too slow
  (45 s for 1 km); do not bring it back as the main source.
- OSRM steps are joined end to end to form the route, so every maneuver sits
  exactly on a route point; do not switch to the overview geometry. OSRM also
  snaps an unreachable point to the nearest path however far away (1,353 km
  seen), so `Osrm.parse` rejects a waypoint more than 1 km from its point.
- MapLibre's renderer is a native library: it does not load under Robolectric,
  so `MapLibre.getInstance` runs inside `RouteMap` (never in `Application`),
  and the screenshot tests draw a map rendered by `make phone-maps` (or a
  stand-in). R8 keeps `org.maplibre.**`.
- Read shares with `getCharSequenceExtra`: Google Maps sends formatted text,
  for which `getStringExtra` returns null. Short links need a desktop browser
  User-Agent, or Google redirects to `intent://` and the Play Store.
- A GPS fix redraws the watch only when the view or the guidance changed
  (`NavController.changedOnScreen`, to save battery). Anything new the map
  shows must be part of `guidanceState` or call `WatchUi.requestUpdate`
  itself, or it appears late.
- A street record holds at most 255 points (one count byte); `StreetEncoder`
  splits longer streets.
- The watchdog closes the watch app ("Code Executed Too Long") when one call
  runs more than 120,000 bytecodes (the FR255's `watchdogCount`); the demo
  build enforces it, unit tests do not. Street sets are indexed in steps
  (`Streets.index`) and each frame draws within `MapView.STREET_BUDGET`
  and `ROUTE_BUDGET` (docs/streets.md): never loop over every street or route
  point in one call.
- Monkey C `as` casts are compile-time only. Values from phone messages are
  checked with `instanceof` before use where a wrong type would crash.

---

## Where the details are

| Read this | Before working on |
|-----------|-------------------|
| [docs/setup.md](docs/setup.md) | setting up a new machine, or a build or simulator that fails before any code runs |
| [docs/protocol.md](docs/protocol.md) | any message between phone and watch, ids, chunking, the grid |
| [docs/navigation.md](docs/navigation.md) | guidance on the watch, the screens and buttons, the session and screen on the phone, History |
| [docs/routing.md](docs/routing.md) | BRouter, Valhalla and OSRM, their order, turn mapping, snapping, errors, GPX tracks |
| [docs/streets.md](docs/streets.md) | the street tiles and their classes, clipping, the street size budget |
| [docs/sharing.md](docs/sharing.md) | Google Maps shares, map URLs, geo: links, Photon search and suggestions |
| [docs/simulator.md](docs/simulator.md) | the headless simulator, watch unit tests, the demo walk, screenshots, crashes on the watch |
| [docs/prototypes.html](docs/prototypes.html) | the approved screens and decisions |
| [README.md](README.md) | setup, services and privacy, installing on the phone and watch, releases |
