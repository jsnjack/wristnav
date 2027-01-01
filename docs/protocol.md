# Phone–watch protocol

The phone app and the watch app exchange Connect IQ messages through Garmin
Connect. Every message is a dictionary with a type in `"t"`. The phone side is
`android/.../watch/Protocol.kt` and `WatchLink.kt`; the watch side is
`NavController.onMessage`, `Route.fromMessage`, `Streets` and `PhoneLink`.
Change both sides and this file together.

## The grid

All coordinates are whole metres east (`x`) and north (`y`) of the walk's
origin, which is the first point of the first route:

```
x = (lon − lon0) × 111195.08 × cos(lat0)
y = (lat − lat0) × 111195.08
```

111195.08 m is one degree of latitude on a sphere of radius 6,371,008.8 m.
Points are stored as big-endian signed 16-bit numbers, so a walk can reach
about 32 km from its origin; the phone refuses longer routes (`TooFarException`).
The origin stays fixed for the whole walk, across reroutes, so the track and
the streets stay valid. The watch starts a new walk (and clears its track and
streets) only when a route arrives with a different `lat0`/`lon0`; it compares
the doubles exactly, so the phone always sends the same values. A walk that
replaces another (a place shared during a walk) keeps the old origin when it
fits, and the watch, which keeps its track after `stop` without growing it,
carries the track on into it.

## Phone to watch

| `t` | Keys | Meaning |
|-----|------|---------|
| `route` | `id`, `sid`, `lat0`, `lon0`, `pts`, `turns`, `dest`, `cfg`, `legs`, `ways` | A route to follow from now on. |
| `deps` | `id`, `ride`, `stops`, `list`, `from`, `to` | The vehicles that take the walker where a ride of route `id` goes (since 0.26; `from` and `to` since 0.46). |
| `opts` | `id`, `list` | The answer to the watch's `opts`: up to 5 trips the walker can take instead, the first to arrive first, `[leaves, arrives, lines, platform]` each (since 0.47). Empty when there are none. |
| `miss` | `id`, `ride`, `stop`, `list` | For a walker who misses their stop: the vehicle's next `stop`, and `[line, headsign, platform, departs]` of each ride back from there (since 0.46). |
| `streets` | `sid`, `seq`, `of`, `n`, `data` | One chunk of a street set. |
| `stop` | `end`, `fid` | Without keys, navigation ends for another plan and the recording carries on. With `end` 1 the walker pressed Stop on the phone (since 0.46): the watch also pauses the recording and shows the pause menu. `fid` names the free ride it is for; the watch ignores the stop of another one. A watch before 0.46 reads every `stop` as the first kind. |
| `locate` | | "Reroute now": the watch answers with a `reroute` from where it is. |
| `free` | `ride`, `fid` | Free ride on the phone: start a free ride (`ride` 1) or walk (0) unless the watch records already (since 0.32). |
| `here` | `qid`, `st`, `ar`, `lm` | What is around a free ride, the answer to the watch's `here` (since 0.32; see [A free ride's surroundings](#a-free-rides-surroundings)). |
| `pos` | `lat`, `lon`, `spd`, `hdg`, `at`, or `st` | GPS backup for a watch without a reliable fix (since 0.40, see [The phone's position](#the-phones-position)). |
| `got` | `end` | History has stored the summary whose `end` this is, so the watch forgets it (since 0.33; see [The walk's summary](#the-walks-summary)). |

- `id`: the route id; `sid`: the street set it is drawn with (−1 when none yet).
  A route with the id the watch follows, the same number of points and the
  same number of turns changes only the turn names, `ways` and train parts
  there: the phone sends one when it found street names and entrances after
  sending the route (docs/routing.md), and a copy leaves guidance alone. A watch app before 0.12 takes it as a
  new route, which shows "Route received" and gives the next alert again.
- `pts`: base64 of int16 pairs `x, y`, one per route point. The phone
  simplifies the route to at most 800 points (Douglas–Peucker, from 1.5 m up),
  always keeping the turn points.
- `turns`: a list of `[point index, turn code, street name]`. The last entry is
  always the arrival at the last point. Names are cut to 32 characters. A turn
  at a roundabout adds two numbers, `[…, exit, clockwise]`: the exit to take,
  counted from the way in (0 when the router gives none), and 1 where traffic
  goes round clockwise (it keeps left), else 0. Its name already starts with
  the exit ("Exit 2 · Overtoom"), so a watch app before 0.9, which reads only
  the first three, still shows it. The two numbers came in 0.9; the watch draws
  a ring for them.
- `dest`: the destination name, cut to 32 characters.
- `legs`: only on a public transport trip, the rides along the route, in
  order: `[board, alight, line, headsign, colour, platform, departs, arrives,
  stops, key, board name, kind, part]`. `board` and `alight` are point indices, where a turn 9 and a
  turn 10 stand; the points between them are the vehicle's line. `line`
  ("52") is cut to 8 characters, `headsign` ("Noord") to 32. `colour` is the
  line's colour as `0xRRGGBB`, −1 for none; `platform` is "" when unknown.
  Times are seconds since 1970 from the timetable, live where the operator
  publishes live times. `stops` lists `[point index, name, arrives]` for
  each stop the vehicle makes after the walker gets on, the last one the
  walker's own. `key` is the vehicle's number in `deps`, −1 when the planner
  gave none; `board name` is the stop to get on at; `kind` is 0 bus, 1 metro,
  2 tram, 3 train, 4 ferry or 5 other (`TransitKind.code`). Those three came
  in 0.26; without them the watch shows the planned vehicle alone and asks
  for no departures. `part` is where to board for the way out at the walker's
  stop: 1 front, 2 middle, 3 rear, 0 unknown (since 0.46). The simplification keeps every point `legs` names. Legs came
  in 0.15; an older watch app ignores them, shows turns 9 and 10 as straight
  on and calls a ride off route, and the phone warns that the versions differ.
- `ways`: only with `legs`, one entry more than those (since 0.46): the way
  through the station on the walk before each ride and after the last one,
  `[seconds, [[action, name, metres], …]]`, or `[]` where the phone knows
  none ([routing.md](routing.md#inside-stations)). `seconds` is the planner's
  time for the whole walk, `metres` the distance to this step from the last.
  Actions: 0 go through (`name` is the passage), 1 stairs up, 2 stairs down,
  3 stairs, 4 lift up, 5 lift down, 6 up, 7 down (`name` is the floor
  reached), 8 entrance, 9 exit, 10 platform (`StationAction`).
- `deps`: `ride` is the ride's place in `legs`, from 0. `list` has one entry a
  vehicle, by time: `[key, kind, line, headsign, colour, platform, departs,
  live, pattern, times]`, its fields as in `legs`, and `live` 1 when the
  operator publishes its live times. `times` says when it reaches each stop
  up to the walker's, in seconds since 1970. `pattern` is an index into
  `stops`, which lists those stops once for all vehicles that share them:
  `[name, part]`, where `part` is how far along the ride the stop lies, in
  thousandths of the ride's length (1000 for the walker's own), because the
  watch knows only the planned vehicle's line. The list replaces the watch's
  departures from `from` to `to` (seconds since 1970) and leaves the earlier
  and the later ones; without those two it replaces them all, so vehicles that
  leave in the same minute always travel in the same message. One message has
  at most 8 vehicles, which the watch can read in one call, so a longer list
  goes in parts, the next departures first. Until 0.51 they went last, and on
  31 December 2026 they reached the watch 56 s after the route. A watch before
  0.46 keeps only the last message, so it then shows only later departures.
  `key` is the planner's trip id as a number (`Protocol.key`), the same in
  every message, so the watch keeps following the vehicle the walker chose.
- `cfg`: `[off-route metres, off-route seconds, first alert metres, automatic
  reroute 1/0, mode, reserved 0, colours, speed, feel]` from the phone's settings, with
  the off-route seconds and first alert of the route's mode. Mode is 0 on foot
  and 1 by bike; it came in 0.5, and a watch app reads a four-value `cfg` from
  an older phone as a walk. The former "GPS only" flag at `cfg[5]` is reserved.
  The phone sends zero for older watches. The watch ignores this slot even
  in saved routes, so colours and speed keep their indices. Colours are 0 Auto
  (light by day, dark at night), 1 Dark and 2 Light; they came in 0.13, and
  without them, or with another number, the watch uses Auto. Speed is the
  speed the phone timed the route at, in centimetres per second (515 for
  18.5 km/h): the walker's own from History, or the mode's average
  ([navigation.md](navigation.md#your-own-speed)). The watch starts its time
  left there; it came in 0.24, and without it, or at 0 or less, the watch
  starts at 4.5 or 15 km/h. Feel is 1 when the walker lets the stops and floors
  the watch feels count ([navigation.md](navigation.md#inside-stations)); it
  came in 0.46.
- `data`: base64 of whole records of the street set, up to 2,400 bytes, so
  each chunk reads on its own. The first chunk of a newer `sid` replaces the
  old set, and the watch draws each chunk, in any order, as soon as it has
  indexed it, in steps 50 ms apart ([streets.md](streets.md)). Records from
  a phone before 0.17 were cut across chunks, and a watch app before 0.17
  cannot read the records below: either way the streets show as noise, and
  the phone warns about the different versions.
- `n`: the set's point count, the same in every chunk, so the watch sets
  aside room for the whole set at the first chunk (since 0.17). Without it,
  or above 10,000, the watch sets aside 600 points a chunk.

Turn codes: 0 straight, 1 slight right, 2 right, 3 sharp right, 4 U-turn,
5 sharp left, 6 left, 7 slight left, 8 arrive, 9 board public transport
(named "52 to Noord"; the watch's fonts have no arrow), 10 get off (named
after the stop).

A street set is a sequence of records (`StreetEncoder`, `Streets.mc`):

- A header byte: `0x80`, plus the kind times 32 (0 main street, 1 minor
  street, 2 path), plus the point count when it is 1 to 31. With those five
  bits 0, a count byte follows (up to 255).
- Each point, in metres on the grid, as a step from the point before:
  signed bytes `dx, dy` (−127 to 127), or `0x80` and int16 `x, y` in full.
  The point before a chunk's first is the origin, so each chunk reads on its
  own, and a record's first point is a step from the end of the one before.

Most city records are one block between two junctions: 5 bytes, where the
format before 0.17 took 10 (a kind byte, a count byte and int16 `x, y` for
every point). The watch still reads that format, which a set stored before
0.17 has (its header byte is below `0x80`).

Records come in the order the walker reaches them along the route, so the
first chunks hold the streets around the start; the watch draws paths first
and main streets on top whatever the order.

## Watch to phone

| `t` | Keys | Meaning |
|-----|------|---------|
| `hello` | `id`, `sid`, `v`, `psid`, `have`, `sum`, `trk`, `trkt`, `gps` | The app started, or the phone connected again. Ids are −1 when the watch has none. `v` is the watch app's version (since 0.6). While a street set is still arriving, `psid` is its id and `have` the `seq` numbers already in (since 0.9). The oldest summary History does not have yet rides along as `sum`, `trk` and `trkt` (since 0.19; `trkt` since 0.20). |
| `reroute` | `id`, `lat`, `lon`, `hdg` | The walker is off route at this position, heading `hdg` degrees. |
| `deps` | `id`, `ride`, `from`, `more` | Asks for the departures of a ride, from this time on (since 0.26): every minute from 15 minutes before the departure the watch follows until the walker is off, and every 30 s within 2 minutes of it. Within 1 km of the stop it asks however long that departure still takes, and every 30 s while another one leaves, for the page shows what is there now. `from` is a minute ago while the walker waits; on board it is a minute before their vehicle left. With `more` 1 the walker scrolled near the end of the list, and `from` follows its last departure: the phone answers with up to 20 (since 0.46). |
| `opts` | `id`, `ride`, `off`, `lat`, `lon` | "Other ways": asks for the trips that leave from the walker now (since 0.47). Without a position, as in a station, they start at the stop of ride `ride`: where it leaves, or with `off` 1 where it ends. |
| `take` | `id`, `n` | The walker chose trip `n` (from 0) of the last `opts`; the phone answers with a `route` that has a new id, as after `reroute` (since 0.47). |
| `at` | `id`, `ride`, `key`, `stop`, `at` | The vehicle `key` was at stop `stop` of the ride (from 0, −1 where the walker got on) at this second, by the watch's GPS or the walker's word (since 0.46). The phone learns the line's real times from it ([routing.md](routing.md#inside-stations)). |
| `feel` | `rs`, `ride`, `at`, `p`, `d`, `ev` | Up to a minute of what the watch felt near a station or aboard, for the phone's feel.log (since 0.46, below). |
| `log` | `d` | Lines of the watch's own log for the phone's, each with its second since 1970, up to about 2,500 characters a message (since 0.53, below). |
| `arrived` | `id` | The walker is within 20 m of the end. At the start the walker chose, where the way to it ends, the phone answers with the planned `route` ([navigation.md](navigation.md#a-start-of-your-own)). |
| `here` | `qid`, `fid`, `lat`, `lon`, `hdg`, `ride` | During a free ride: the rider is at this position, heading `hdg` degrees (left out until the watch knows its heading), on a ride when `ride` is 1 (since 0.32). |
| `pos` | `on`, `rs`, `loss`, `why` | The watch requests GPS backup with `on` 1 and stops it with 0 (since 0.40). |
| `stop` | `sum`, `trk`, `trkt`, `gps` | The walker ended the walk on the watch: End walk or Save to Garmin in the menu. `sum` is what the watch recorded, `trk` the way walked (since 0.19; before, `stop` had no keys) and `trkt` when each of its points was reached (since 0.20). The watch shows the walk's summary page until a button is pressed, or for 10 s after the phone answered `got` (up to 60 s while the log goes). |

`feel` holds no position and no name. `d` is base64 of four bytes a second
from `at` on: the air pressure as int16 pascal from `p` (−32768 for none),
the shaking in mg (255 at most), and a byte with the ride's phase times 16
plus the steps in that second. `ev` lists `[second, code, value]`: 1 a stop
felt, 2 a stop by time or GPS, 3 the walker moved to a step of the way, 4 a
floor felt (decimetres climbed), 5 the walker or GPS set a stop.

`log` goes after a trip: one message a second from the phone's `got` on, when
nothing else waits for the link and the phone app is known to run. The summary
page stays open for it, 60 s at most. The watch keeps the last 24,000
characters (`LogBook`); what the phone did not get is stored as the app closes
and goes after the next trip. A watch app that crashes loses the lines
of that run, which `WRISTNAV.TXT` still has. Like that file it holds no
position.

The phone accepts `arrived` and `reroute` for the active route only. It also
accepts the previous ID while the watch may still hold the same GPX route
with its original turns. A new route or reroute closes that exception.

### A free ride's surroundings

During a free ride or walk (docs/navigation.md, "Free ride") the watch
sends `here` on its first fix, then whenever the rider has gone 100 m since
the last one, or turned by 60° and gone 25 m, at most every 5 s; only while
the phone is connected. The phone answers from the zoom-14 map tiles around
the position, the four nearest it (`Surroundings`, docs/streets.md):

- `st`: the named street within 30 m, where one crossing the rider's way
  counts 15 m farther, so at a junction the street ahead wins. Left out
  when there is none.
- `ar`: the area: the nearest quarter within 600 m, else suburb, village or
  town within 2 km, else the city within 5 km, else neighbourhood or hamlet
  within 600 m. Left out when there is none.
- `lm`: on a walk, up to 6 named museums, attractions, castles, monuments
  and places of worship within 300 m, nearest first, as `[name, lat, lon]`.
  The watch announces each within 40 m, once.

Names are cut to 32 characters. The watch keeps the street until the rider
is 150 m from where it was asked. Until 0.40 the answer also carried `nb`, the
nearest water, toilets, bike shop and café. A free ride the phone started (`free`)
gets `free` again with each hello until the first `here` shows it runs.

The watch gives each request a number (`qid`). The phone echoes it, so
the watch can discard answers to earlier requests. A phone-started free
recording also carries the phone's unique `fid` in `free`, `here` and
the final `sum`, even if the watch later takes a route. A matching summary
in a `stop` or `hello` ends that free ride on the phone. The phone saves and
acknowledges older summaries without ending the current ride. Both numbers
are optional for older versions. Without `fid`, the phone recognises a free
summary by an empty route list and a start no earlier than two seconds
before the request. Without `qid`, the watch assumes the latest request.

### The phone's position

The optional `rs` is the recording start in epoch seconds. Requests also
carry the current watch loss count in `loss` and the reason in `why`.
Values 0 through 4 mean acquiring, silent, poor, empty or cached callbacks,
and recovery in progress. The phone logs these even if no summary arrives.
These fields do not affect the backup decision or add any messages.

The watch sends `pos` with `on` 1 when it needs the phone's position
(docs/navigation.md, "The phone's GPS"), again every 10 s until the phone
answers and every 20 s after that, and `on` 0 once it needs it no more. The
phone stops by itself 60 s after the last request, so a lost `on` 0 costs
little. The phone answers with:

- a position: `lat` and `lon` in degrees, `spd` in metres per second, `hdg`,
  the course in whole degrees, left out below 0.8 m/s, and `at`, when the fix
  was measured, in seconds since 1970. The watch expires it 20 s after
  measurement. It drops a missing time, a duplicate or older sample, or
  one over 2 s in the future. A smaller clock difference counts as zero
  delay. At handover the fix must also be at least as recent as the last
  position used for guidance, including a poor watch fix. The phone sends fixes accurate to 50 m or better,
  at least 2 s apart, so street chunks get their turn.
- or `st`: 1 while it searches, 2 when Android gives it no position until the
  app is opened, 3 when the phone's power saving keeps its GPS off while the
  screen is off (since 0.44; an older watch app takes it as 1). For 2 the
  watch says "Phone app not open", or "App not open" on a free ride's
  pages; for 3 "Phone saves power", or "Phone power save" there. After 3
  rough positions may still come. The phone sends 3, and 1 once it is over,
  as soon as it changes. The queue keeps the newest status and the newest
  position separately, including on retries. A power warning can therefore
  arrive alongside a usable fix.

An older phone app does not answer, which reads the same.

### The walk's summary

`sum` is a dictionary of what one recording measured, for the phone's
History (docs/navigation.md, "History"). Times are seconds since 1970.

| Key | Meaning |
|-----|---------|
| `ids` | Every route id the recording followed, oldest first; at most 40, keeping the first and the latest. The phone finds the walk by them. |
| `dest` | The latest route's destination (`dest` of `route`). |
| `start`, `end` | When the recording began and when the walk ended. |
| `dist` | The recorded distance in metres. Rides on public transport are left out: the recording pauses while aboard. |
| `timer` | The recording's timer in seconds, without pauses and rides. |
| `aboard` | Seconds aboard public transport. |
| `hr`, `hrmax` | Average and highest heart rate; −1 when unknown. |
| `asc` | Ascent in metres; −1 when unknown. |
| `arr` | When the walker reached the destination; −1 when they did not. |
| `ride` | 1 for a bike ride, else 0. |
| `fid` | The phone request that started the free recording, when available. |
| `build` | Optional ten hex digits identifying the watch source build. |
| `diag` | Optional versioned recording measurements, described below. |
| `rides` | The rides on public transport, in order (since 0.26): `[kind, line, headsign, colour, platform, from, to, boarded, left]`, with `kind`, `colour` and `platform` as in `legs`, the names of the two stops, and when the walker got on and off. |
| `garmin` | 1 when Save to Garmin kept the Garmin activity; 0 for End walk. |
| `lat0`, `lon0` | The grid `trk` lies on: the latest route's, or for a free ride, which has no route, one centred on its first fix (since 0.30); missing when the recording never had a grid. |

`gps` is what the watch's GPS did (since 0.43), for the phone's gps.log
([navigation.md](navigation.md#gps)): the watch app's version, then
`time what` for each thing, separated by `;`, as in
`0.43.0;23:38:31 on, all systems L1+L5;23:38:40 fix;23:42:54 lost` in 0.43.
Current watches record `lost watch` 10 s after the last usable watch fix
even while the phone guides. They include the gap, event count and receiver
quality. `lost phone` marks expiry of the phone's position. The timeline
keeps the first four entries and the latest within 1000 characters, with
`…` for the entries it dropped. It never holds a position.

`diag` uses comma-separated decimal integers with `|` between sections.
Times are milliseconds on the watch's monotonic clock unless noted.
A missing measurement is −1. An unknown version or damaged field leaves
the rest of the recording readable. In version 1 the sections are as follows.

1. History keeps the header per `start`. In order it contains version,
   elapsed time, start and end battery in tenths of a percent, gauge flags
   (1 charging, 2 rose, 4 missing, combined by bitwise OR), time to the
   first usable watch fix (0 if ready at start), watch loss count, total
   and longest loss duration, subscription restart count, time using fresh
   phone fixes, time without a fresh position, manual pause, transit and
   active time acquiring the first watch fix.
2. Counts of usable, poor and empty or cached callbacks, longest callback
   silence, longest gap between timer calls, count of rejected phone fixes,
   oldest accepted and rejected phone fix ages in **seconds**.
3. For each of map, data, free, arrival, timetable and waiting, four numbers
   give visible time, frames drawn, total drawing time and slowest frame.
4. Up to three distinct incidents follow as separate sections. Each has the
   loss number, onset, cause (1–3 as in `why`), duration, backup request,
   first accepted phone fix, its age in **seconds**, first receiver retry
   and stable recovery. Event times are offsets from recording start. Keep
   the first, longest and latest incidents, counting overlaps once. The
   phone subtracts their count from the header's total to show omissions.

If five queued summaries approach the storage limit the watch retries
without the timeline text, keeping the release version, then with only
the `diag` header. The track and `got` protocol stay the same.

`trk` is the watch's track of the walk, at most 400 points thinned evenly,
as base64 of big-endian int16 `x, y` pairs on that grid, like a route's
`pts`. Both hold positions, so neither side logs them.

`trkt` holds one time for each point of `trk`: base64 of big-endian uint16
seconds since `start`, from 0 (also for points kept from before the
recording) to 65535 (18 hours and later). The watch keeps a point only 8 m
from the one before, so a stop adds no point: it shows as a long time
between two points, which History reads as the walker stopping
([navigation.md](navigation.md#history-history-uihistoryuikt)). A phone
older than 0.20 ignores it; a `trkt` whose count differs from `trk`'s counts
as missing.

When the walk ends, the watch keeps the `stop` message in its storage, sends
it if the phone is in reach, and tries again every 15 s while the summary
page shows. It forgets the summary only when the phone answers `got`, once
History has stored it (since 0.33). This is the one message the phone
confirms, because Connect IQ reports a message delivered as soon as Garmin
Connect has it, even when the phone app is not running and never gets it:
on 21 December 2026 two free rides started on the watch were lost that way,
with the phone app closed by Android. Until `got` comes, every hello
carries the oldest summary waiting, also after the app closed and started
again, and each `got` brings a hello with the next one. Up to five wait; a
sixth pushes out the oldest. While the phone is in reach but no `got` has
come for 15 s, the summary page says "Phone app not open". When the system
closes the app during a walk, the recording ends as with End walk and the
summary waits for the next hello, since a closing app cannot send. The
phone counts a summary once: History ignores a recording whose `start` it
has already, and the phone still answers `got`. A `stop` ends the walk on
the phone only when its summary follows a route the phone sent for that
walk, so a repeated `stop` of an earlier walk leaves a newer one running.

## Delivery

Messages are best effort. `WatchLink` sends one at a time, retries a failed
message twice after 2 seconds, and then drops it. A disconnect, SDK
shutdown, send exception or 15 seconds without a callback retires that
attempt. Sending resumes once the SDK and watch are connected. A late
callback cannot complete a later attempt. The link is slow (about 2–3
s a message, by developers' reports), so its queue (`SendQueue`) puts
guidance first: a route, `stop` and `locate` go ahead of any street chunks
still waiting, so a reroute never waits behind a street set. So do `deps`. A
newer route replaces any route still queued and drops the `deps` of the old
one, a newer street set replaces older chunks, newer `deps` those of the same
ride and times, `stop` drops them all, and a chunk already queued or on its way is not queued
again. Of the `here` answers only the latest waits. The watch ignores chunks of the set it already holds, so a copy is
never indexed twice. The hello repairs anything lost: the phone resends the route when the watch's `id`
differs from the current one, and the street set when `sid` differs, but for
the chunks listed in `have` when `psid` is the current set: those reached the
watch already. It also sends the latest `deps` of each ride, which the watch
does not keep when it closes. The watch sends hello 1 second after the app starts, so that
the messages that came while it was closed are read first and listed, and
whenever it sees the phone connect again (it checks every 5 seconds), so a
walk survives the phone going out of range. A chunk that arrives after the
hello left the watch may still be sent twice; the watch ignores the copy.

The hello comes only when the app starts or the phone connects again, and the
link can fail for minutes without that: on a ride of 17 December 2026 the
first chunk of a set, the streets nearest the walker, did not get through for
100 s and was dropped, and stayed missing until a reroute brought another set
4 minutes later. So when `WatchLink` drops a street chunk, the phone sends the chunks
not reported delivered again after 15 s, then after 30 s, 60 s … up to 5
minutes while none gets through (`NavigationSession.resendStreets`), until a
newer set replaces this one or the walk ends. A dropped route needs none of
this: the watch asks again while it is off route.

The phone shows what reached the watch (`Delivery`): a message counts once
Connect IQ reports it delivered, and each hello replaces the count with what
the watch says it holds, so a lost message never shows as delivered for long.

The Connect IQ SDK itself can fail or shut down, as when Garmin Connect
restarts. During a walk `WatchLink` then starts it again on its own, after
5 s, 10 s, 20 s … up to every 2 minutes (`keepConnected`, `Backoff`), so the
watch's reroute requests are answered again with the phone in a pocket.
Without a walk it starts again when the app comes to the front. Garmin
Connect missing or too old needs the user, so neither case retries then.

## Versions

The phone app updates from the install page, but the watch app only by a USB
copy of `wristnav.prg`, so the two can come from different releases. On
2026-12-07 the watch kept a build without the street-set fix after the phone
had the new release, and every ride crashed. Both apps therefore carry
monova's version: the APK through `-PappVersion`, the watch app through
`bin/version/version.xml`, a string resource the Makefile writes and both
jungles read. The watch shows its version on the waiting page and sends it as
`v` in every hello. When it differs from the phone app's, or is missing (a
watch app before 0.6), the phone shows a warning under the watch's status and
logs both versions. Settings shows the watch app's version under the phone
app's, in red when they differ, from the last hello since the phone app
started.

Ids come from one counter on the phone (`Settings.nextId`) and never repeat
across walks, so a route left on the watch from an earlier walk never matches.

The watch stores the last route message and the street chunks in
`Application.Storage` and restores them on start-up, so a restarted app shows
the walk at once. A new street set deletes the old set's key first, then
writes its chunks and its key last, so a write cut short leaves no set rather
than one set's key with another's chunks; chunks the old set had beyond the
new count are deleted. When storage is full, the route or set stays in memory
until the app closes.
