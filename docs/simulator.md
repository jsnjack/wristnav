# Simulator

The watch app runs in the Connect IQ simulator for its unit tests and for
screenshots. The simulator always runs headless: in a Podman container with
its own X server, started through `scripts/headless-gui.sh`. Never start it on
the desktop. Use the Makefile targets.

| Target | What it does |
|--------|--------------|
| `make test-watch` (part of `make test` and `make check`) | builds `bin/wristnav-test.prg` with `--unit-test` and runs every `(:test)` function |
| `make screenshots` | runs the demo build and saves 69 screenshots, 5 s apart, in `bin/shots` |
| `make check-265` (part of `make release`) | builds the app for the Forerunner 265 and runs the same tests on it |
| `make screenshots-265` | the demo on the Forerunner 265, in `bin/shots-fr265` |

All call `scripts/sim/sim-shot.sh`, which the watchface repository
has a copy of, with an older SDK. It needs Podman and the Connect IQ SDK 9.3.1 in
`~/.Garmin/ConnectIQ/Sdks`, with the fr255 device files. The SDK is mounted
into the container, not copied into the image. The image,
`localhost/ciq-sim:9.3.1`, holds only the libraries the simulator binary needs
that Fedora lacks; `sim-shot.sh` builds it from `scripts/sim/Containerfile`
the first time. The script's header lists its options and the files it
writes (`sim.log` holds the app's `System.println` output and any crash).

## The Forerunner 265

The app is made for the Forerunner 255; the 265 is a side build of the same
source (`watch/fr265.jungle`). Pages are laid out in the 255's 260 pixels and
draw on a `Canvas` (`Canvas.mc`): on the 255 that is the screen itself, on the
265 `ScaledCanvas`, which draws everything 1.6 times larger on its 416 pixels,
with text in the 255's typeface at sizes that take the same room. So a new
page needs nothing for the 265, but:

- a `dc` method the pages have not used before must be added to
  `ScaledCanvas`, or `make check-265` fails to compile;
- text must use one of the fonts in `ScaledCanvas.FONT_SIZES`, or it shows in
  the 265's wider font.

The 265 allows 240,000 bytecodes in one call, twice the 255's. On 2027-01-02 a
demo build there drew 1,440 street points, a 240-point route and a full track.
It has never run on a real 265. Its screen is AMOLED, and nobody has checked
whether it stays lit during a walk.

## Unit tests

`SIM_TEST=1` makes `sim-shot.sh` run `monkeydo -t` and judge the run by the
`PASSED (passed=N, failed=0, errors=0)` line, because `monkeydo -t` exits 1
even when every test passes. The tests are in `watch/source/test/`:

- `BasicsTest.mc`: the grid, base64 and int16 decoding, routes and street
  records from messages, indexed a few points at a time, the street lookup by
  area and its limit per frame, the track, distance and time text.
- `GuidanceTest.mc`: turn alerts, off route after the waiting time, a short
  excursion that is forgiven, rejoining the route further on.
- `ControllerTest.mc`: phone messages and street chunks in any order, a large
  street set that is drawn only once indexed and dropped when navigation
  stops, the "New route +X m" toast, bad messages, zoom limits, `locate`
  without a fix.

Unit tests do not enforce the watchdog limit on one call; the demo walk does,
so try code that may run long with a heavy route or street set in the demo
build ([streets.md](streets.md)).
- `Fixtures.mc`: builders for route and street messages.

The simulator starts the app before it runs the tests. The app must not
transmit then: with no phone, `Communications.transmit` opens a modal "There
is no data connection" dialog and the test run waits for it forever. So
`WristnavApp.onStart` skips `controller.start()` when the
`UnitTestRun` module exists, which `Fixtures.mc` defines only in test builds
(`$ has :UnitTestRun`). Tests that need the controller call its methods
directly and pass the time in, instead of using timers or the GPS.

## The demo walk

`watch/demo.jungle` builds `bin/wristnav-demo.prg` with `(:demo)` code in
place of `(:live)` code. `Demo.start` plays the phone's part: it delivers the
route and streets of the prototype (a fictional Amsterdam neighbourhood,
origin 52.3676, 4.9041) and then walks it at 6 m per second:

1. Straight on, with the first turn alerts, then right into Lindenstraat.
2. Past the left turn into Molenpad (the missed turn): after 10 s the watch
   shows OFF ROUTE and asks for a new route.
3. The "phone" answers with a route from the walker's position; the watch
   shows "New route +40 m" and guides along it to the arrival.
4. A trip by public transport, a scene every 5 s (`Demo.trip`): the
   timetables of a train with platforms and of a tram, with UP and DOWN; then
   metro 52 without GPS, with its stops, the next-stop page, "arriving now"
   and the data page; then the phone's Stop, after which the recording
   carries on as a free walk (its numbers, then with the street the phone
   names), and the summary.

The demo build never transmits (`Demo.SIMULATED_PHONE`), so the
no-connection dialog cannot cover the screenshots, and it reports the phone
as connected (`phoneOverride`).

Screenshots crop the 260 × 260 display; `full.png` shows the whole simulator
window when something looks wrong.

## Crashes on the watch

When the app crashes on the watch (the IQ! icon), Connect IQ writes the error
and its stack to `GARMIN/Apps/LOGS/CIQ_LOG.YML` or `CIQ_LOG.BAK`; read them
with the watch connected by USB (`gio list` and `gio cat` on its `mtp://`
URI). The log is not complete: the four crashes of 2026-12-07 evening showed
the IQ! icon but left no entry, while the two of that morning did. When it
has nothing, the modification times of `Apps/DATA/wristnav.*` (the app's
storage) and `Apps/MAIL/wristnav.MBX` (phone messages that arrived while the
app was closed) show when the app last ran; their contents are encrypted.

Not every closing is a crash. An app opened from a glance, or by the phone
with `openApplication`, is closed after about 2.5 minutes without a button
press, while one opened from the activity list is not (the SDK's Core
Topics, "Application and System Modules"). The walks of 2026-12-09 ended
that way, with no crash entry. A running recording keeps such an app open
(10 minutes on 2026-12-10), so recording now starts with the route
([navigation.md](navigation.md)).

The app's own log says what happened: `Log.line` writes each line, after
the time of day, to `GARMIN/Apps/LOGS/WRISTNAV.TXT`, but only once that
file exists, so create it once on the watch (`gio copy` an empty-ish file
to that path). It notes how the app started and stopped (the start state's
keys, such as `launchedFromGlance`), GPS on and off, changes of fix
accuracy (but not between usable and good, which alternate every few
seconds), which GPS source went stale or came back, why the watch restarted
GPS (silence or events without a current position), a stuck GPS, the phone link, routes, street sets
with free memory, each turn alert (`alert:` with the turn's number, code
and distance, to trace a buzz on a straight road), off route, arrival,
reroute requests, and every minute
an `alive` line: that minute's GPS events, the fixes and frames drawn and
the battery level
([navigation.md](navigation.md#measuring-a-walk)). The watch keeps only the
last 10 KB, the older half in `WRISTNAV.BAK`; since 0.53 the phone gets the
lines after each trip (`make phone-log`), so this file matters after a crash; `make gps-log` has what GPS
did on earlier rides ([navigation.md](navigation.md#gps)). The last `alive` line
shows when the app stopped even when the system gives it no `onStop`. It
never logs a position.

Before chasing a crash, check that the watch runs the current build: the
waiting page shows its version, and the phone warns when it differs from its
own ([protocol.md](protocol.md#versions)). To reproduce a ride, replay real
route and street messages in a build like the demo: the phone's own code can
export them, and the simulator then enforces the watchdog and the 512 KB
memory limit.
