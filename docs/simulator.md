# Simulator

The watch app runs in the Connect IQ simulator for its unit tests and for
screenshots. The simulator always runs headless: in a Podman container with
its own X server, started through `scripts/headless-gui.sh`. Never start it on
the desktop. Use the Makefile targets.

| Target | What it does |
|--------|--------------|
| `make test-watch` (part of `make test` and `make check`) | builds `bin/wristnav-test.prg` with `--unit-test` and runs every `(:test)` function |
| `make screenshots` | runs the demo build and saves 24 screenshots, 5 s apart, in `bin/shots` |

Both call `scripts/sim/sim-shot.sh`, the same script the watchface repository
uses. It needs Podman and the Connect IQ SDK 8.4.0 in
`~/.Garmin/ConnectIQ/Sdks`, with the fr255 device files. The SDK is mounted
into the container, not copied into the image. The image,
`localhost/ciq-sim:8.4.0`, holds only the libraries the simulator binary needs
that Fedora lacks; `sim-shot.sh` builds it from `scripts/sim/Containerfile`
the first time. The script's header lists its options and the files it
writes (`sim.log` holds the app's `System.println` output and any crash).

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

The demo build never transmits (`Demo.SIMULATED_PHONE`), so the
no-connection dialog cannot cover the screenshots, and it reports the phone
as connected (`phoneOverride`).

Screenshots crop the 260 × 260 display; `full.png` shows the whole simulator
window when something looks wrong.
