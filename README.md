# Wristnav

Walking navigation on a Garmin Forerunner 255. Share a place from Google Maps
to the Wristnav app on your phone, tap **Send to watch**, and the watch
shows a heading-up street map with the route, buzzes before each turn, and
finds a new route when you leave it.

The phone plans: it gets the walking route from Mapbox (or OpenRouteService
when Mapbox fails) and the streets around it from OpenStreetMap. The watch
guides: it follows the route with its own GPS and keeps working when the
phone is out of range. The approved design is
[docs/prototypes.html](docs/prototypes.html).

## Installing

Each release on https://github.com/jsnjack/wristnav/releases has two files:
`wristnav.prg` for the watch and `wristnav.apk` for the phone. Install both,
from the same release. **The first release isn't out yet;** until then, build
both apps from source (see [Building](#building)).

### What you need

- A Garmin **Forerunner 255** (the 260 × 260 model). Other watches, including
  the Forerunner 255S, are not supported.
- An Android phone with **Android 13 or later** and the **Garmin Connect** app,
  logged in and paired with the watch. All messages between Wristnav on the
  phone and the watch pass through Garmin Connect. Wristnav is built for a
  Galaxy A56 on One UI 9 (Android 17) and also supports One UI 8.5
  (Android 16).
- A computer and the watch's USB cable, to copy the watch app once per
  release. Garmin Connect can't install apps from outside the Connect IQ store.
- A free Mapbox token or OpenRouteService key ([Routing keys](#routing-keys)).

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
   **Wristnav** and press **START** again. It shows "Send a route from the
   phone" and waits for GPS. To open it faster later, add it to your
   favourites in the watch's apps list.

To remove it, delete `wristnav.prg` from `GARMIN/Apps`.

### On the phone

1. On the phone, open the [latest release](https://github.com/jsnjack/wristnav/releases/latest)
   and tap `wristnav.apk`, or open the install page
   https://jsnjack.github.io/android-apps/ and tap **Install** under Wristnav.
2. Open the downloaded file. Android asks you to allow installs from your
   browser ("Install unknown apps"): allow it, go back, and tap **Install**.
   If Play Protect warns about an unknown app, choose to install anyway.
3. Open Wristnav, tap **Settings**, and paste your Mapbox token,
   OpenRouteService key, or both.
4. Allow location when Wristnav asks (it is used to start the route where you
   are, only while the app is open), and allow notifications when you first
   tap Send to watch (they show the navigation and its Stop button). The app
   needs no Bluetooth permission, because it talks to Garmin Connect.
5. Recommended on Samsung phones: Settings → Apps → Wristnav → Battery →
   **Unrestricted**, so One UI doesn't stop the app during a long walk.

The top of the Wristnav screen says whether it can see the watch. If it says
Garmin Connect is missing or the watch isn't connected, open Garmin Connect
and check that the watch is paired.

### Updating

Install both files from the new release the same way. The new APK installs
over the old one and keeps your keys and settings. Copy the new
`wristnav.prg` over the old file on the watch; sideloaded watch apps don't
update by themselves.

Not tested on a real phone and watch yet: messaging through Garmin Connect,
opening the watch app from the phone for a sideloaded app, and the formats of
Google Maps share links. Everything else is covered by the tests and the
simulator ([docs/simulator.md](docs/simulator.md)).

## Using it

1. In Google Maps, open a place and tap **Share → Wristnav**. You can also
   type a name or an address in the app, or open a `geo:` link with it.
2. The app finds a walking route from where you are and shows its length,
   time and turns. Tap **Send to watch**.
3. The watch asks to open Wristnav (or opens it, if it is already running).
   The route appears at once; the streets follow within a minute.
4. Walk. Two buzzes 50 m before a turn, three at the turn. If you walk past
   it, three more buzzes and "Turn back". If you are more than 30 m off the
   route for 10 seconds, the watch says OFF ROUTE and the phone sends a new
   route, shown as "New route +40 m".
5. At the destination the watch buzzes once, shows Arrived and offers to save
   the walk with START; the phone says you have arrived.

On the watch, UP and DOWN zoom, BACK switches between the map and the data
page, START records the walk as an activity, and holding UP opens the menu
(save or discard the walk, stop navigation). While navigating, the phone
shows a notification with **Stop** and **Reroute now**.

Settings on the phone hold the routing keys (next section), automatic
rerouting (on), when you count as off route (30 m for 10 s), the first turn
alert (50 m) and how far around the route streets are drawn (150 m).

## Routing keys

The app needs at least one of these; both is best. Paste them in Settings.
They stay in the app's private storage and are left out of backups.

- **Mapbox access token** (main): create an account at
  https://account.mapbox.com and copy the **Default public token**
  (`pk.…`). The free allowance is 100,000 route requests a month; Settings
  shows how many this phone has used this month.
- **OpenRouteService key** (fallback): sign up at
  https://openrouteservice.org/dev/#/signup and create a token in the
  dashboard (Standard, free). The free allowance is 2,000 requests a day.

Two walks a day with a few reroutes come to a few hundred requests a month,
well inside both. The streets come from the public Overpass API and need no
key. [docs/routing.md](docs/routing.md) and [docs/streets.md](docs/streets.md)
describe both services and their failures.

Privacy: the start, the destination and the walker's position at a reroute go
to Mapbox or OpenRouteService; the route line goes to the Overpass server.
Nothing else leaves the phone, and neither app logs positions or keys.

## Building

```bash
make check          # everything: strict type check, builds, tests, lint
make build          # bin/wristnav.prg, bin/wristnav-demo.prg, bin/wristnav.apk
make install        # build the APK and install it over adb (adb install -r)
make install-watch  # copy bin/wristnav.prg to the watch connected by USB
make screenshots    # the demo walk in the headless simulator -> bin/shots
make logs           # the phone app's log (tag Wristnav)
```

Prerequisites (the Makefile prints the install command when one is missing):

- **Connect IQ SDK 8.4.0** with the fr255 device, installed with Garmin's SDK
  Manager into `~/.Garmin/ConnectIQ`. Another SDK can be chosen with
  `make SDK=…`.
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
target SDK 37, minimum SDK 33. The phone app is `io.github.jsnjack.wristnav`;
the watch app id is `04122e9a-6619-459b-aa75-bd48b4c9b5ff`, which the phone app
uses to find it. Neither may change once installed: a new id is a new app.

## Versions and signing

The APK version comes from `monova` through `-PappVersion`; the version code
is `major * 1,000,000 + minor * 1,000 + patch`. Without monova or without
commits it is 0.0.1 (code 1), for local use only. The watch app has no version
of its own; each GitHub release carries the PRG built from the same commit.

Release APKs are signed with Wristnav's own key,
`~/.android/wristnav.keystore` (alias `wristnav`, password in
`~/.android/wristnav.keystore.pass`). **The key does not exist yet.** The
first `make release-apk` prints the `keytool` command to create it; back it up
in encrypted storage, because Android refuses updates signed with any other
key. Then set `APP_CERT_SHA256` in the Makefile to the certificate digest that
`make release-apk` prints, so a release signed with the wrong key is refused.
Local `make install` builds are debug builds signed with the debug key, so
uninstall a debug build before installing a release (you lose only the
settings and keys).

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

**Not set up yet.** Before the first release:

1. Create the Git repository `jsnjack/wristnav` and push `master`.
2. Create the signing key and set `APP_CERT_SHA256` (above).
3. Add a Wristnav card to `index.html` in `jsnjack/android-apps`, so the
   install page offers the APK.

## Documentation

| File | About |
|------|-------|
| [AGENTS.md](AGENTS.md) | the layout, commands and rules for working on the code |
| [docs/protocol.md](docs/protocol.md) | the messages between phone and watch |
| [docs/navigation.md](docs/navigation.md) | guidance on the watch, the screens, the session on the phone |
| [docs/routing.md](docs/routing.md) | Mapbox, OpenRouteService, errors and fallback |
| [docs/streets.md](docs/streets.md) | Overpass, the street encoding and its size limit |
| [docs/sharing.md](docs/sharing.md) | Google Maps shares, map links, place search |
| [docs/simulator.md](docs/simulator.md) | the headless simulator, watch tests, the demo walk |

Map data © OpenStreetMap contributors, under the Open Database Licence.
Routes by Mapbox or openrouteservice.org.
