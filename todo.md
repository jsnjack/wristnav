# To do

What is left from the battery, performance and UX review of December 2026.
Its 10 bugs and 16 ranked improvements are done (v0.12.1). The review report
itself is not in git.

## Measure first

These five measurements decide whether the ideas below are worth doing. They
need the real FR255 and phone, so a test walk or ride. Both apps now log
what each needs (docs/navigation.md, "Measuring a walk"). Use History's
**Show recording diagnostics** or `make gps-log` for battery, GPS, frames
and drawing times by page. For the other measurements run `adb logcat -G 16M`
before the walk, then save `adb logcat -d -s Wristnav` and copy
`GARMIN/Apps/LOGS/WRISTNAV.TXT` from the watch.

- [ ] **Redraw rate** while walking and riding: the watch's `alive: N fixes,
  M redrew` lines. This shows what the steady heading and the redraw trims
  actually save.
- [ ] **Time per frame** on the FR255, with anti-aliasing and street joints
  on and off: the `alive` lines' frame times, from one build as it is and one
  with `setAntiAlias(false)` and no joints. The simulator's profiler
  (`monkeyc -k`) counts the bytecodes, which the watchdog limits. This
  decides the anti-aliasing and joint ideas below.
- [ ] **Seconds per KB over the watch link:** the phone's `link:` lines.
  Routes and the last chunk of each set are smaller than full chunks, so the
  times show the cost of each message and of each KB; to try 4.8 and 9.6 KB
  chunks, build with a larger `Protocol.CHUNK_BYTES`. This decides the chunk
  size and whether a compact street encoding is worth a protocol change.
- [ ] **GPS starts** since 0.40 (docs/navigation.md, "GPS"): on each walk or
  ride, the seconds from `gps: on` to `gps: ready` in the watch's log, and
  whether any start stays silent. Also whether GPS holds to the end of a ride
  now that the app asks for all systems on both bands again: about 60 events
  in each `alive` line.
- [ ] **The phone's GPS** (docs/navigation.md, "The phone's GPS"): it took
  over within 19 s on the ride with a route of 23 December 2026. Check how late
  its positions are, and that they keep coming with the phone's screen off.
- [ ] **GPS losses and recovery.** Compare losses per hour and time without
  fixes on similar rides with Wristnav and Garmin's Bike activity. In
  `make gps-log`, check that every restart keeps L1+L5, a second loss after
  recovery retries after 30 s and phone guidance covers the gap. Check
  "Phone saves power" with power saving on and the phone screen off.
- [ ] **Phone GPS set-up:** not yet tried on the real phone. Check that Android
  links the FR255, that `companion: the watch is connected` shows in the log
  after the app was swiped away, and that a free ride started on the watch then
  gets the phone's position without opening the app.
- [ ] **Delays:** the time from sharing a place to guidance (`find:`,
  `plan:`, `watch: route … delivered`), and the reroute delay with the phone
  screen off (`reroute:` lines on both sides). This shows whether reroutes
  need a short wakelock.

## Check on a test ride

- [ ] The map heading feels steady on the route and follows off it.
- [ ] The watch link starts again on its own after Garmin Connect restarts.
- [ ] Street names on BRouter routes are right outside central Amsterdam,
  especially at complex junctions.
- [ ] The data page's arrival time: does the learned speed (`Format.travelSpeed`)
  get closer to the real arrival than 4.5 and 15 km/h did?
- [ ] No buzz where the road runs straight (`Turns.tidy` drops turns that
  bend less than 15°). Any that still come show in the watch log as
  `alert:` lines with the turn's code; check too that no fork was missed.

## Next

- [ ] Public transport, built 2026-12-10 (`reports/walk-and-transit.html`,
  "Build plan"): ride it in Amsterdam once by metro (GPS lost underground)
  and once by tram or bus (GPS all the way). Check in `make logs` and
  WRISTNAV.TXT: when "ride 1: at the stop", "aboard", "next stop" and "get
  off" came against the real vehicle, whether they went "by GPS" or "by the
  timetable", and whether any reroute was asked during the ride.
- [ ] Public transport, the timetable at the stop and live times, built
  2026-12-17 (docs/navigation.md, "Public transport"): on a trip by metro,
  check that the departures match the signs in the station, when "aboard",
  "next stop" and "get off" came without GPS against the real vehicle, that
  a late one takes the boarding back, and that History lists the lines ridden.
- [ ] Stations and rides without GPS, built 2026-12-28 (docs/navigation.md,
  "Inside stations"), on a real trip by metro 52 with a change: do the stairs,
  floors, entrance and "board at the front" match the station; does "I'm on
  board" bring "next stop" and "get off" within 20 s of the real stops; does
  nothing buzz while changing (on 2026-12-17 "turn now", "missed turn" and a
  reroute did); does Stop on the phone pause the watch.
- [ ] Trips that do not go to plan, built 2026-12-29 after a trip from
  Sloterdijk by IC22 and tram 26 (docs/navigation.md, "Public transport"): do
  the departures open before the station with every train on the signs; are
  the orange minutes right about what can still be caught; does "To tram 26" lead
  out of Centraal; do "I took another" and "Other ways" work on the way.
- [ ] Buttons and platforms, built 2026-12-29 (docs/navigation.md, "Buttons";
  docs/routing.md, "Changed platforms"): does the right button light up in time;
  does "Now platform" match the signs, and how much data does a train ride use.
- [ ] What the watch feels, on trial: after five metro rides run `make
  feel-log`. Let it count by default only when the floors are right and at
  least 9 of 10 stops were felt. Check the battery use of those rides too.
- [ ] With enough recordings: tell the tunnels apart by their pressure curves.
- [ ] Public transport, later: check-in and check-out reminders, trips beyond
  32 km.
- [ ] History, built 2026-12-10, on a test walk and ride (docs/navigation.md,
  "History"): End walk and Save to Garmin end navigation on the phone too;
  the summary page closes 10 s after the phone has the walk; only Save to
  Garmin leaves an activity in Garmin Connect; the arrival card shows the
  numbers; the journey's timer, distance and way walked match the watch.
  Then end a walk with Bluetooth off: "Phone not connected", and the walk
  reaches History once the watch app next connects. A day after the walk,
  Settings → Google → Backup lists Wristnav (or run `adb shell bmgr
  backupnow io.github.jsnjack.wristnav`).
- [ ] Try GPX import on a real downloaded track: a walk in nature and one in
  town, checking that bends without a junction stay quiet.

## Later, in rough order

- [ ] Fewer joint circles and no anti-aliasing on streets (S; compare on the
  device).
- [ ] Larger street chunks, then a compact street encoding (M–L).
- [ ] Packed street coordinates (M).
- [ ] Recovery after Android stops the phone app's process (M).
- [ ] Small cues, S each: pause guidance, confirm a correct turn, a buzz for
  the last stretch, and "To start: 120 m".
- [ ] History heatmap, as in Beeline (M): every way walked and ridden on one
  map, from the tracks History already keeps. Splits and a pace chart need
  times on the track points, which the watch does not send yet (M).

## Left out on purpose

- Opening the watch app as soon as the preview appears: it would put a prompt
  on the watch even for a preview you then cancel.
- A cached street bitmap, until the measurements above justify it.
- Changes to the routing profile (such as BRouter's 40 m turn merging), until
  an A/B test of 5–10 Amsterdam rides supports them.
- Left/right vibration codes: the evidence argues against them.
