# Wristnav

Walking and cycling navigation on a Garmin Forerunner 255, made for walks in
town and out in nature, and for rides on a city bike in town. Share a place
from Google Maps to the Wristnav app on your phone, tap **Send walk to watch**
(or **Send ride to watch**), and the watch shows a heading-up street map with
the route, buzzes before each turn, and finds a new route when you leave it.

The phone plans: it finds the place, gets a walking or cycling route and the streets
around it, all from free OpenStreetMap services that need no account or key.
The watch guides: it follows the route with its own GPS and keeps working when the
phone is out of range. The approved design is
[docs/prototypes.html](docs/prototypes.html).

## Installing

Each release on https://github.com/jsnjack/wristnav/releases has two files:
`wristnav.prg` for the watch and `wristnav.apk` for the phone. Install both,
from the same release.

### What you need

- A Garmin **Forerunner 255** (the 260 × 260 model). Other watches, including
  the Forerunner 255S, are not supported.
- An Android phone (64-bit ARM, as almost every phone since 2019) with
  **Android 13 or later** and the **Garmin Connect** app,
  logged in and paired with the watch. All messages between Wristnav on the
  phone and the watch pass through Garmin Connect. Wristnav is built for a
  Galaxy A56 on One UI 9 (Android 17) and also supports One UI 8.5
  (Android 16).
- A computer and the watch's USB cable, to copy the watch app once per
  release. Garmin Connect can't install apps from outside the Connect IQ store.

No accounts and no API keys: the phone app uses free public services
([Services](#services)).

### On the watch

1. On a computer, download `wristnav.prg` from the
   [latest release](https://github.com/jsnjack/wristnav/releases/latest).
2. Connect the watch with its USB cable and copy the file into the folder
   `GARMIN/Apps` on the watch:
   - **Windows:** File Explorer shows the watch as "Forerunner 255"; open
     Internal Storage → GARMIN → Apps.
   - **macOS:** macOS can't open the watch's storage by itself (it is an MTP
     device). Use a free MTP app such as OpenMTP.
   - **Linux:** GNOME Files shows the watch. From a checkout of this repository,
     `scripts/install-watch.sh path/to/wristnav.prg` mounts it and copies the
     file for you.
3. Unplug the watch. Press **START** on the watch face, scroll to
   **Wristnav** and press **START** again. It shows its version, "Send a
   route from the phone", and waits for GPS. To open it faster later, add it to your
   favourites in the watch's apps list.

Install the watch app again with every new release: the phone app updates
from the install page, but the watch app does not. The phone warns when the
watch app's version differs from its own.

To remove it, delete `wristnav.prg` from `GARMIN/Apps`.

### On the phone

1. On the phone, open the [latest release](https://github.com/jsnjack/wristnav/releases/latest)
   and tap `wristnav.apk`, or open the install page
   https://jsnjack.github.io/android-apps/ and tap **Install** under Wristnav.
2. Open the downloaded file. Android asks you to allow installs from your
   browser ("Install unknown apps"): allow it, go back, and tap **Install**.
   If Play Protect warns about an unknown app, choose to install anyway.
3. Allow location when Wristnav asks (it is used to start the route where you
   are, only while the app is open), and allow notifications when you first
   send a route to the watch (they show the navigation and its Stop button). The app
   needs no Bluetooth permission, because it talks to Garmin Connect.
4. Recommended on Samsung phones: Settings → Apps → Wristnav → Battery →
   **Unrestricted**, so One UI doesn't stop the app during a long walk.

The panel at the bottom of the Wristnav screen says whether it can see the
watch. If it says
Garmin Connect is missing or the watch isn't connected, open Garmin Connect
and check that the watch is paired.

### Updating

Install both files from the new release the same way. The new APK installs
over the old one and keeps your settings. Copy the new
`wristnav.prg` over the old file on the watch; sideloaded watch apps don't
update by themselves.

Not tested on a real phone and watch yet: messaging through Garmin Connect,
opening the watch app from the phone for a sideloaded app, the formats of
Google Maps share links, and the map on the phone (MapLibre draws it only on
a device, so the screenshot tests show a stand-in). Everything else is covered by the tests and the
simulator ([docs/simulator.md](docs/simulator.md)).

## Using it

1. In Google Maps, open a place and tap **Share → Wristnav**. You can also
   type in the search bar at the top of the app, which suggests places near
   you first as you type, tap a point on the map, or open a `geo:` link with it.
   To walk a downloaded track, open its GPX file with Wristnav, share it to
   Wristnav, or choose **Import GPX track** in the ⋮ menu of the search bar:
   the watch guides you from where you are to the nearest point of the track
   and along it, and a reroute takes you back to the track.
2. Choose **Walk**, **Cycle** or **Public transport**: each shows how long it
   takes. The app finds a route from where you are,
   draws it on the map and shows its length, time and turns. Tap **Send to
   watch**. With **Public transport** it lists trips instead, as Google Maps
   does: choose when to leave or arrive and which modes to ride under
   **Options**, then tap a trip to see its steps and send it.
   To start somewhere else, tap **From: My location** and search for a place
   or choose it on the map. If you are not there when you send the route, the
   app asks whether the watch takes you to the start first or straight to the
   destination. **Save route** keeps the start, the destination and the mode
   under **Saved routes** on the start panel; opening one plans it again.
3. The watch asks to open Wristnav (or opens it, if it is already running).
   The route appears at once; the streets follow within a minute.
4. Walk. Two buzzes 50 m before a turn, three at the turn. If you walk past
   it, three more buzzes and "Turn back". If you are more than 30 m off the
   route for 10 seconds, the watch says OFF ROUTE and the phone sends a new
   route, shown as "New route +40 m". On a bike the first buzz comes 120 m
   before the turn, the second 35 m before, and off route counts after
   5 seconds.
5. At the destination the watch buzzes once and shows Arrived; the phone says
   you have arrived. Press START and choose Save to keep the walk in your
   activities, or Discard; either closes Wristnav and ends navigation on the
   phone.

On a public transport trip the watch guides the walks as usual. From the
stop it shows the line, the departure and then the stops left, buzzes twice
when the next stop is yours and three times to get off, and pauses the
recording while you ride. Underground, without GPS, it counts the stops by
the timetable.

On the watch, UP and DOWN zoom, BACK switches between the map and the data
page, and START pauses: Resume, End walk or Save to Garmin. Either way the walk
goes to the phone's History, with its distance, time, pace, heart rate and
the way walked; only Save to Garmin also keeps it as a Garmin activity. The
walk (or ride) records from the moment the route arrives. Near each turn the map zooms in on the junction. On a
ride the map starts zoomed out further and the data page shows speed
instead of pace. Before a route arrives, BACK exits the app. While navigating, the phone
shows a notification with **Stop** and **Reroute now**.

Settings on the phone (the gear in the search bar) hold the order of the
route servers (BRouter, Valhalla, OSRM), automatic rerouting (on), when you count as off route (30 m, for 10 s walking
and 5 s cycling), the first turn alert (50 m walking, 120 m cycling), how
far around the route streets are drawn (150 m walking, 100 m cycling), and whether the watch saves
battery with GPS alone (off: it adds other satellite systems where they help).

## Services

Everything the phone asks for comes from free public services built on
OpenStreetMap. None needs an account or a key, and there is nothing to set up:

| What | Service |
|------|---------|
| Walking and cycling routes | BRouter (brouter.de), Valhalla and OSRM (FOSSGIS, for openstreetmap.org), tried in the order set in Settings |
| Public transport | Transitous (transitous.org), community-run, with timetables from the operators |
| Search, suggestions, naming a tapped point | Photon by komoot, with Android's geocoder answering suggestions until Photon does; when Photon fails, Nominatim (openstreetmap.org) for a search you ask for, and the geocoder alone for suggestions or when Nominatim fails too |
| The map on the phone | OpenFreeMap |
| Streets for the watch | OpenFreeMap, the same tiles as the map |

They ask for fair use, which two walks a day with a few reroutes are by a
wide margin, also with the times by every mode for each place you choose. [docs/routing.md](docs/routing.md),
[docs/sharing.md](docs/sharing.md) and [docs/streets.md](docs/streets.md)
describe them and their failures.

Privacy: the start and the destination go to the routing servers and, rounded
to about 10 m, to Transitous, whichever mode you choose, because the app shows
the time by each; your position at a reroute goes to the routing servers,
or on a public transport trip to Transitous. During a trip the phone asks Transitous for the departures
between your two stops about once a minute; what you type in the search bar goes to Photon with
your position (or the destination's, when you search for a start) rounded to about 1 km, and at the same time to Android's
geocoder (Google's on most phones, through Play services) with a box of
about 30 km around you, because it answers in well under a second (to
Nominatim instead of Photon when Photon fails); a point you tap on the map
goes to Photon to be named; the map tiles you look at come from
OpenFreeMap, and so do the tiles around the route for the watch's streets.
After an install or an update, the phone uploads its BRouter ride profile,
which holds no data about you. Your favourites, last 10 destinations, saved routes and History (each
walk's route, the way walked and the watch's numbers, which the watch sends
the phone when the walk ends) stay on the phone and in its Google backup
(below). A walk's GPX file leaves the phone only when you share it. Nothing
else leaves the phone, and neither app logs positions.

### Backup

Your phone's Google backup includes History, the favourites, the saved routes
and the recent destinations with no setup: they go to your Google account about once a day
(when the phone is idle, charging and on Wi-Fi) and come back by themselves
when you set up a new phone or reinstall Wristnav. `adb shell bmgr backupnow
io.github.jsnjack.wristnav` runs it at once. The settings are not backed up.
A backup only restores into a Wristnav signed with the same key
(`~/.android/debug.keystore`, see [Versions and signing](#versions-and-signing)).

## Building

```bash
make check          # everything: strict type check, builds, tests, lint
make build          # bin/wristnav.prg, bin/wristnav-demo.prg, bin/wristnav.apk
make install        # build the APK and install it over adb (adb install -r)
make install-watch  # copy bin/wristnav.prg to the watch connected by USB
make screenshots    # the demo walk in the headless simulator -> bin/shots
make phone-screenshots  # the phone screens, rendered on the JVM -> bin/phone-shots
make logs           # the phone app's log (tag Wristnav)
```

Prerequisites (the Makefile prints the install command when one is missing).
To set up a new machine step by step, including the files to copy from an
existing one, follow [docs/setup.md](docs/setup.md).

- **Connect IQ SDK 8.4.0** in `~/.Garmin/ConnectIQ/Sdks`, and the fr255
  device files in `~/.Garmin/ConnectIQ/Devices`. The simulator accepts only
  8.4.0, so the Makefile builds with it; `make SDK=…` chooses another.
- **A Connect IQ developer key** to sign the watch app. `CIQ_KEY` defaults to
  the watchface repository's key, `~/workspace/watchface/developer_key`. To make
  one:
  `openssl genrsa -out developer_key.pem 4096 && openssl pkcs8 -topk8 -inform PEM -outform DER -in developer_key.pem -out developer_key -nocrypt`.
  Keep it out of Git.
- **Android SDK** with platform 37.0 and build tools 37.0.0. With the Android
  CLI: `android --no-metrics --sdk="$HOME/Android/Sdk" sdk install platform-tools`,
  then `echo "sdk.dir=$HOME/Android/Sdk" > android/local.properties` (the file
  is ignored by Git). Gradle installs the pinned platform and build tools
  once the SDK licence is recorded.
- **Java**: any Java 17+ runtime starts the Gradle wrapper; Gradle downloads
  the JDK 25 it builds with (`android/gradle/gradle-daemon-jvm.properties`).
- **Podman**, for the watch unit tests and screenshots in the headless
  simulator ([docs/simulator.md](docs/simulator.md)). The container image is
  built on first use.
- **adb** for `make install`, and `gio` with `gvfs-mtp` for
  `make install-watch`.

After `make install-watch`, unplug the watch, press START on the watch face
and pick Wristnav from the list.

The Android build uses Gradle 9.8.1, AGP 9.4.1 with Kotlin 2.4.21, compile and
target SDK 37, minimum SDK 33. The map is MapLibre Native, whose renderer is
a native library; the APK carries it for arm64 phones only, which is why the
APK is about 17 MB. The phone app is `io.github.jsnjack.wristnav`;
the watch app id is `04122e9a-6619-459b-aa75-bd48b4c9b5ff`, which the phone app
uses to find it. Neither may change once installed: a new id is a new app.

## Versions and signing

The APK version comes from `monova` through `-PappVersion`; the version code
is `major * 1,000,000 + minor * 1,000 + patch`. Without monova or without
commits it is 0.0.1 (code 1), for local use only. The watch app has no version
of its own; each GitHub release carries the PRG built from the same commit.

Every APK, local or released, is signed with the personal key that Wallet
and Weather Widget also use: `~/.android/debug.keystore`, alias
`androiddebugkey`, certificate SHA-256 `53d59ccc…13ebf`. Android refuses an
update signed with another key, so every machine that releases needs that
same keystore, and `make release-apk` refuses an APK whose certificate
differs from `APP_CERT_SHA256` in the Makefile. Because local builds use the
same key, `make install` updates a released install in place, as long as its
version code is at least as high (build from a checkout with monova
installed).

## Releases

`make release` publishes the pushed `master` commit: it checks that the tree is
clean and pushed and that `gh` is logged in, runs `make check` and
`make android-check`, builds and signs `bin/release/wristnav.apk`, and uploads
it with `bin/release/wristnav.prg` to the GitHub release `v<monova version>`
with `grm`. Last, `make publish-apk` replaces Wristnav's APK on the shared
install page https://jsnjack.github.io/android-apps/ (the `apps` release of
`jsnjack/android-apps`), where the phone installs or updates it with one tap.
If only that last step failed, run `make publish-apk` again from the same
commit.

## Documentation

| File | About |
|------|-------|
| [AGENTS.md](AGENTS.md) | the layout, commands and rules for working on the code |
| [docs/setup.md](docs/setup.md) | setting up a new machine: SDK, device files, keys, simulator, Android |
| [docs/protocol.md](docs/protocol.md) | the messages between phone and watch |
| [docs/navigation.md](docs/navigation.md) | guidance on the watch, the screens, the session on the phone |
| [docs/routing.md](docs/routing.md) | BRouter, Valhalla, OSRM, their order, errors and fallback; GPX tracks |
| [docs/streets.md](docs/streets.md) | the street tiles, the street encoding and its size limit |
| [docs/sharing.md](docs/sharing.md) | Google Maps shares, map links, search and suggestions |
| [docs/simulator.md](docs/simulator.md) | the headless simulator, watch tests, the demo walk |

Map data © OpenStreetMap contributors, under the Open Database Licence.
Routes by BRouter (brouter.de), and Valhalla and OSRM on the FOSSGIS servers, public transport
by Transitous (transitous.org/sources), search by Photon
(komoot) and Nominatim (openstreetmap.org), map tiles by OpenFreeMap.
