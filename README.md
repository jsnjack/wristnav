# Wristnav

Walking and cycling navigation for the Garmin Forerunner 255: plan a route on
your Android phone, then follow a street map with turn alerts on your watch.

The Forerunner 255 has no maps; its own navigation draws only a line to follow.
Wristnav shows the streets around you, buzzes before each turn, and finds a new
route when you take a wrong one. Use it to walk from the station to your hotel,
cycle to an unfamiliar address, or explore a city with public transport in
between. The phone keeps a history of every walk, ride and trip.

| Turn ahead | Missed turn | New route | On the tram |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/watch-turn.png" width="180" alt="Watch map zoomed in on a junction, with a right turn into Lindenstraat in 20 m, the arrival time and 950 m left"> | <img src="docs/screenshots/watch-turn-back.png" width="180" alt="Watch map after a missed left turn, showing Turn back, 40 m to Molenpad"> | <img src="docs/screenshots/watch-new-route.png" width="180" alt="Watch map showing New route +40 m and a left turn into Kerkstraat in 25 m"> | <img src="docs/screenshots/watch-ride.png" width="180" alt="Watch page aboard tram 52 to Noord: Vijzelgracht, Rokin and Noorderpark with their times, 4 stops, 8 min"> |

| Pick a place | Check the route | Public transport | History |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/phone-start.png" width="180" alt="Phone start screen with favourites, Walk, Cycle and Public transport, saved routes, Free walk and History"> | <img src="docs/screenshots/phone-route.png" width="180" alt="Phone route preview to Amsterdam Centraal: times by foot, bike and public transport, 970 m, 5 turns, Send walk to watch"> | <img src="docs/screenshots/phone-transit.png" width="180" alt="Phone public transport trip to Noorderpark: walk, tram 52 from Vijzelgracht, walk, drawn on the map"> | <img src="docs/screenshots/phone-history.png" width="180" alt="Phone History: a heatmap of the ways walked and this week's time walking, cycling and on public transport"> |

The watch screens come from the demo walk in the Connect IQ simulator, and
the phone screens from the app's screenshot tests over real OpenFreeMap maps.

## What you need

- A Garmin **Forerunner 255** (the 260 × 260 model). The Forerunner 255S and
  other watches are not supported.
- An Android phone with **Android 13 or later** and a 64-bit ARM processor
  (almost every phone since 2019).
- The **Garmin Connect** app on the phone, signed in and paired with the watch.
  Wristnav talks to the watch through it.
- A computer and the watch's USB cable, to copy the watch app. The Connect IQ
  store does not carry Wristnav.

No accounts or API keys: every map, route and search service is free and
public ([Services and privacy](#services-and-privacy)).

## Install

Each [release](https://github.com/jsnjack/wristnav/releases/latest) has two
files: `wristnav.apk` for the phone and `wristnav.prg` for the watch. Install
both from the same release.

### Phone

1. On the phone, open the [install page](https://jsnjack.github.io/android-apps/)
   and tap **Install** under Wristnav, or download `wristnav.apk` from the
   latest release.
2. Open the downloaded file. When Android asks, allow your browser to install
   apps, go back and tap **Install**. If Play Protect warns about an unknown
   app, choose to install anyway.
3. Open Wristnav. Allow location, so routes start where you are, and allow
   notifications when you first send a route; the notification holds the
   **Stop** and **Reroute now** buttons.
4. On Samsung phones, set Settings → Apps → Wristnav → Battery →
   **Unrestricted**, so the phone does not stop Wristnav during a long walk.
5. In Wristnav's Settings, tap **Set up** next to **Phone GPS** and follow
   Android's questions. Your phone's position then stands in by itself when
   the watch has no GPS, also on a ride you start on the watch.

The panel at the bottom of the app says when it cannot reach the watch. If it
does, open Garmin Connect and check that the watch is paired and connected.

### Watch

1. On a computer, download `wristnav.prg` from the same release.
2. Connect the watch by USB and copy the file into `GARMIN/Apps` on the watch:
   - **Windows:** File Explorer shows the watch as "Forerunner 255"; open
     Internal Storage → GARMIN → Apps.
   - **macOS:** use an MTP app such as [OpenMTP](https://openmtp.ganeshrvel.com/),
     because Finder cannot open the watch.
   - **Linux:** GNOME Files shows the watch. From a checkout of this
     repository, `scripts/install-watch.sh path/to/wristnav.prg` copies it for
     you.
3. Unplug the watch, press **START** on the watch face and choose
   **Wristnav**. It shows its version and waits for a route.
4. To open it with two presses, make it your first favourite: on the watch
   face hold **UP**, choose **Activities & Apps**, then **Wristnav**, add it
   to your favourites and move it to the top. **START**, **START** then opens
   it. The FR255 cannot give an app a button of its own.

### Update or remove

Install both files from the new release the same way: the new APK installs
over the old one and keeps your settings and History, and the new
`wristnav.prg` replaces the old file. The watch app never updates by itself,
so the phone warns when the two versions differ. To remove the watch app,
delete `wristnav.prg` from `GARMIN/Apps`.

## Go somewhere

1. **Pick a place.** In Google Maps, open a place and tap **Share →
   Wristnav**. In Wristnav you can also search (places near you come first),
   tap the map, or open a `geo:` link. Tap the empty search bar for your
   favourites and your last 10 destinations, and tap the star on a place to
   save it as Home, Work or a named favourite.
2. **Choose how.** **Walk**, **Cycle** and **Public transport** each show how
   long the way takes. Walking and cycling show the route with its length and
   turns. Public transport lists trips, with the best one marked
   Recommended; pick when to leave or arrive under **Leave now** and what to
   ride under **Options**, then tap a trip to see its steps.
3. **Start elsewhere, or save it** (optional). Tap **From: My location** to
   start at another place, chosen by search or on the map. If you are not
   there when you send the route, the phone asks whether the watch takes you
   to the start first. **Save route** keeps the start, destination and mode
   under **Saved routes** on the start panel.
4. **Send it.** Tap **Send walk to watch** (or **Send ride**, **Send trip**).
   The watch asks to open Wristnav, or opens it if it is running, and asks
   once more a minute later if you missed it. The route appears at once and
   the street map follows within a minute. The watch starts recording.
5. **Follow the watch.** The map turns with you and zooms in on each junction
   as you reach it. Put the phone away: the watch guides with its own GPS.
6. **Arrive.** The watch buzzes once and shows Arrived. Press **START** and
   choose **End walk**, or **Save to Garmin** to also keep it as an activity
   in Garmin Connect. Either way the walk goes to History on the phone.

What the watch does along the way:

| When | Walking | Cycling |
|------|---------|---------|
| A turn is coming | 2 buzzes 50 m before | 2 buzzes 120 m before |
| At the turn | 3 buzzes 12 m before | 3 buzzes 35 m before |
| You walk past a turn | "Turn back" and 3 buzzes | the same |
| You leave the route | OFF ROUTE after 30 m for 10 s | after 30 m for 5 s |
| The phone sends a new route | "New route +40 m": how much farther you go | the same |
| You arrive | 1 long buzz, 20 m before the end | 30 m before |
| The watch finds no GPS for 15 s | "Phone GPS": your phone's position stands in until the watch has its own. If it says to open the phone app, set up **Phone GPS** in Settings, or open Wristnav once; the phone can then go back in your pocket | the same |
| GPS sends nothing for 8 minutes, and the phone cannot help | "Restart the watch" and 1 long buzz (hold LIGHT, then Power Off) | the same |

Rerouting needs the phone nearby and online. If you lose it, the watch keeps
guiding along the old route. Tap **Reroute now** on the phone to ask for a new
route at any time, and **Stop** to end the navigation.

### Watch buttons

| Button | What it does |
|--------|--------------|
| UP / DOWN | zoom in and out; at a stop, pick an earlier or later departure |
| BACK | switch between the map and the data page (arrival time, distance and time left, activity timer); before a route arrives, exit |
| START | pause, then Resume, End walk or Save to Garmin; aboard public transport the menu also has I got off and Not on board; before a route arrives, Free ride or Free walk |

### Free ride

To only record a ride or a walk, tap **Free ride** on the phone's start panel
(**Free walk** outside cycle mode), or press **START** on the watch's waiting
page and choose **Free ride** or **Free walk**. The watch records at once,
on four pages that **DOWN** and **UP** switch between:

| Page | Shows |
|------|-------|
| Numbers | large, the time of day and your speed now (pace on foot); below, the timer, the distance and the average speed (climb on foot); at the top, the street you are on |
| Map | your track so far, and a dashed line back to where you started with its distance; it zooms by itself to fit them |
| Explore | the neighbourhood or town, an arrow back to where you started with its distance and the time back at your pace so far, and the wind (headwind, tailwind or crosswind) from Garmin's weather; in the two hours before sunset, the sunset instead |
| Nearby | the nearest drinking water, toilets, bike shop and café, each with its distance and an arrow |

| Numbers | Map | Explore | Nearby |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/watch-free.png" width="180" alt="Free walk numbers: Prins Hendrikkade in the top strip, the time of day and the pace large, and timer, distance and climb below"> | <img src="docs/screenshots/watch-free-map.png" width="180" alt="Free walk map: the track so far, the start's flag with a dashed line back to it, and 790 m to start"> | <img src="docs/screenshots/watch-explore.png" width="180" alt="Explore page in Centrum: an arrow 810 m back to the start, and a crosswind of 13 km/h"> | <img src="docs/screenshots/watch-nearby.png" width="180" alt="Nearby page: café 35 m, water 180 m, bike shop 180 m and toilets 400 m, each with an arrow"> |

A new neighbourhood shows as "Now in Jordaan". On a walk the watch also names
the museums, monuments and other landmarks you pass, with a short buzz. The
street, the area and the places come from the phone, from the same
OpenFreeMap tiles as the routes, so they need the phone app running: a free
ride started on the phone keeps it running. Without the phone the map, the
numbers, the way back and the wind still work. If the way back at your pace
would end after sunset, the watch buzzes once.

**BACK** switches between the numbers and the map, and **START** pauses
the recording; end it as any walk with **End ride** or
**Save to Garmin**. History names it by where it went, such as "Home →
Work" or "Loop from Home". If you send a route
from the phone during a free ride, the watch guides you and the recording
carries on.

### Public transport

The watch guides the walks to and from each stop as usual. At the stop it
lists the departures that take you to your stop, with line, platform and
minutes left, and marks the one it follows. Aboard, it shows the stops left
with their times, buzzes twice when your stop is next and three times when it
is time to get off. Underground, without GPS, it follows the timetable.

### GPX tracks

To walk a track you downloaded, open the GPX file with Wristnav, share it to
Wristnav, or choose **⋮ → Import GPX track** in the search bar. The watch
guides you to the nearest point of the track and then along it; a reroute
takes you back to the track.

### History

**History** on the start panel keeps every walk, ride and trip you end on the
watch. It opens on a heatmap of every way you walked or rode, with your time
walking, cycling and on public transport by week, month or year. Each
journey shows the route as planned against the way you went, where you
stopped or left the route, its times, pace, heart rate and a speed chart. From
there, **Go there** plans the same destination again, **Same way** follows the
way you walked, and **GPX** shares it. A walk at a running pace offers
**Change to run**. Once you have a few walks and rides, the phone times new
routes at your own average speed.

### Backup

History, favourites, saved routes and recent destinations are included in the
phone's Google backup, so they come back on a new phone or after a reinstall.
The settings are not backed up.

### Settings

Tap the gear in the search bar. Changes apply from the next route.

| Setting | Default |
|---------|---------|
| Automatic reroute when you leave the route | on |
| GPS only (saves battery, less accurate) | off |
| Watch colours | Auto: light by day, dark at night |
| Off route beyond | 30 m |
| Off route after | 10 s walking, 5 s cycling |
| First turn alert | 50 m walking, 120 m cycling |
| Streets around the route | 150 m walking, 100 m cycling |
| Route servers, tried in this order | BRouter, Valhalla, OSRM |

## Services and privacy

| What | Service |
|------|---------|
| Walking and cycling routes | [BRouter](https://brouter.de), and Valhalla and OSRM on the FOSSGIS servers, in the order set in Settings |
| Public transport | [Transitous](https://transitous.org), with timetables from the operators |
| Search and place names | Photon by komoot, with Android's geocoder for quick suggestions and Nominatim when Photon fails |
| The map on the phone and the streets on the watch | [OpenFreeMap](https://openfreemap.org) |

What leaves the phone:

- The routing servers and Transitous receive the start and the destination
  for every place you choose, because the phone shows the time by each mode;
  Transitous gets them rounded to about 10 m. When the watch asks for a new
  route, your position goes to the routing servers, or on a public transport
  trip to Transitous, which the phone also asks about once a minute for the
  departures between your stops.
- What you type in the search bar goes to Photon with your position (or the
  destination's, when you search for a start) rounded to about 1 km, and to
  Android's geocoder (Google's on most phones) with an area of about 30 km
  around you. A point you tap on the map goes to Photon to be named.
- OpenFreeMap serves the map tiles you look at, the tiles around the route,
  and once those around each journey in History's list and the ends of each
  free ride, to name it.
- After an install or update, the phone uploads Wristnav's cycling profile to
  BRouter; it holds no data about you.
- Favourites, recent destinations, saved routes and History stay on the phone
  and in its Google backup. A walk's GPX file leaves the phone only when you
  share it. Neither app logs your position.
- With **Phone GPS** set up, Android starts Wristnav when the watch connects.
  In the background it reads your location only while the watch has no GPS,
  with a notification, and sends it to the watch.

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright),
under the Open Database Licence. Public transport data:
[Transitous sources](https://transitous.org/sources).

## Build from source

You need the Connect IQ SDK 8.4.0 with the `fr255` device files, a Connect IQ
developer key, the Android SDK, Java 17 or later, and Podman for the headless
simulator. [docs/setup.md](docs/setup.md) sets up a new machine step by step.

```bash
make build              # bin/wristnav.apk, bin/wristnav.prg and bin/wristnav-demo.prg
make check              # strict watch type check, builds, tests and lint
make install            # build the APK and install it with adb
make install-watch      # copy bin/wristnav.prg to the watch over USB
make screenshots        # demo walk in the headless simulator -> bin/shots
make phone-screenshots  # phone screens rendered on the JVM -> bin/phone-shots
make phone-maps         # real maps for those screens (Node, Chrome, network), then retake them
```

The `*.lockfile`s under `android/` pin every library and Gradle plugin,
transitive ones included, and the build fails when a resolved version differs
from them. After changing a dependency or the toolchain, run `make lock` from
the repository root and commit the lockfiles with the change.

The watch app is signed with `CIQ_KEY`, which defaults to
`~/workspace/watchface/developer_key`. To make your own key:

```bash
openssl genrsa -out developer_key.pem 4096
openssl pkcs8 -topk8 -inform PEM -outform DER -in developer_key.pem -out developer_key -nocrypt
make build CIQ_KEY="$PWD/developer_key"
```

### Versions and signing

Every APK is signed with `~/.android/debug.keystore` (alias `androiddebugkey`),
so a local `make install` updates a released install, and a Google backup
restores only into a Wristnav signed with that key. `make release-apk`
refuses an APK whose certificate differs from `APP_CERT_SHA256` in the
Makefile. Both apps take their version from `monova`; without it the APK is
0.0.1. `adb shell bmgr backupnow io.github.jsnjack.wristnav` runs the backup
at once.

### Releases

`make release` checks that the pushed `master` commit is clean, runs all
checks, uploads `wristnav.apk` and `wristnav.prg` to a GitHub release, and
updates the [install page](https://jsnjack.github.io/android-apps/). If only
that last step fails, run `make publish-apk`.

## Documentation

| File | About |
|------|-------|
| [docs/navigation.md](docs/navigation.md) | guidance on the watch, its screens and buttons, the phone's screens, History |
| [docs/routing.md](docs/routing.md) | the route servers, their order and errors, GPX tracks, public transport |
| [docs/sharing.md](docs/sharing.md) | Google Maps shares, map links, search and suggestions |
| [docs/streets.md](docs/streets.md) | the street map for the watch and its size limit |
| [docs/protocol.md](docs/protocol.md) | the messages between phone and watch |
| [docs/simulator.md](docs/simulator.md) | the headless simulator, watch tests, the demo walk, crashes |
| [docs/setup.md](docs/setup.md) | setting up a machine to build and test |
| [docs/prototypes.html](docs/prototypes.html) | the approved screen designs |
| [AGENTS.md](AGENTS.md) | the code layout and the rules for working on it |
