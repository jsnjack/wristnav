# Routing

The phone asks up to three public routing servers for a walking or cycling
route, in the order set in Settings → Route servers (`FallbackRouter` in
`route/Route.kt`, `Provider.DEFAULT_ORDER`): by default BRouter, the server
wahoo-share uses, then Valhalla, then OSRM. The next one is asked when one
fails for any reason, and also when there is no answer after 1 s
(`FallbackRouter.HEAD_START_MS`); the first route to arrive is taken and the
slower request closed (`UrlConnectionHttp` disconnects when its coroutine is
cancelled). BRouter answers in about 0.25 s, but when it is busy a request
waits up to 2 s for a free slot, and on 2026-12-17 the same walk took between
0.2 and 8 s; Valhalla and OSRM always took under 0.2 s. So a busy BRouter
costs a second, and then the route is Valhalla's. All three are free, need no account or key, and route
on OpenStreetMap data, the same data the watch's streets come from, so the
route line sits on the drawn streets.

| | BRouter | Valhalla | OSRM |
|--|--|--|--|
| Server | `brouter.de`, run by BRouter's author | `valhalla1.openstreetmap.de`, FOSSGIS | `routing.openstreetmap.de/routed-foot` and `/routed-bike`, FOSSGIS |
| Walking profile | `hiking-mountain` | `costing: pedestrian` | the foot server (the profile in the path is ignored) |
| Cycling profile | Wristnav's own (`wristnav-ride.brf`, uploaded), else `fastbike-lowtraffic` | `costing: bicycle`, `bicycle_type: City`, `cycling_speed: 25` | the bike server |
| Request | GET `/brouter?lonlats=…&format=geojson&timode=2` | GET `/route?json={…}` | GET `/route/v1/foot/{lon},{lat};{lon},{lat}?steps=true…` (`/v1/bike/` by bike) |
| Geometry | GeoJSON line; voice hints index into it | polyline6, one shape per leg; maneuvers index into it | polyline6 per step, joined end to end |
| Street names | none; the phone takes them from the tiles | named ways | named ways |
| Longest walk | none; the app stops at 100 km | 100 km (error 154) | none: see "Snapping" below |
| Code | `route/BRouter.kt` | `route/Valhalla.kt` | `route/Osrm.kt` |

The servers ask for light use and a User-Agent that says who is calling:
the app sends `Wristnav/<version> (Android; +https://github.com/jsnjack/wristnav)`.
Two walks a day with a few reroutes are a few dozen requests, far below what
the policies allow, also with the other modes' times (below). There is no
allowance to count, but brouter.de turns away bursts with HTTP 403 or 400,
and became slow after about 100 requests in 15 minutes from one address
(2026-12-17), so a plan sends it one request.

The order is stored as `route_order` (`BROUTER,VALHALLA,OSRM`) and read for
every route, so a change in Settings counts for the next reroute.

## The time by each mode

Once the destination is known, the mode switch shows how long it takes on
foot, by bike and by public transport (`nav/ModePlans.kt`). `ModePlans`
stands between the session and the services: the Navigator's `begin` asks for
every mode at once, and the session's own request joins the one for its mode.
The aim is all three within 2 s: on 2026-12-17 eight trips in Amsterdam took
1.1 to 1.2 s each, while BRouter was too slow to answer any of them.

- The mode on the screen gets its route from the servers in Settings, and
  public transport its trips. Walking or cycling, when it is not on the
  screen, gets an estimate: the same time from OSRM's route, or Valhalla's
  when OSRM fails (the other way round when OSRM comes first in Settings, so
  one server does not get both requests). Against BRouter's routes on 8
  trips OSRM's rides were 1.0 minute off on average and 2.6 at most, and its
  walks about 1 minute, but 12 on a walk with a ferry. Choosing the mode asks
  for its route, whose time replaces the estimate.
- The times are those the route card shows: `WalkRoute.timedFor` at the
  walker's own speeds, and for public transport the length of the
  recommended trip, or of the best one that rides when a walk is recommended.
- The answers are kept for 5 minutes (`KEPT_MS`) by place: the same
  destination, from within 25 m of the same start (`SAME_PLACE_METRES`), takes
  the route shown before, or joins a request under way, and starts where that
  one did. This goes for a switch of mode, and for a destination chosen or
  shared again. A start the walker chose must be the same to the metre, and
  another order of the servers in Settings asks for everything again.
- A switch of mode within a minute (`FRESH_MS`) does not ask for the phone's
  position either. Trips older than a minute are asked for again when they are
  to be shown, since some have left. New public transport options ask for the
  trips alone.
- Choosing a mode that has only an estimate still asks the servers in
  Settings for its route, once: OSRM's is not the one to follow.
- "–" means no time: no way, no answer, or a way that leaves the watch's grid
  (about 32 km), which for a mode not on the screen is not even asked for when
  the destination itself lies outside. A failure is not kept, so choosing the
  mode asks again and says why.
- A GPX track has its own way and shows no times. Reroutes, the way to a
  chosen start and earlier or later trips pass through `ModePlans` unchanged.
- `times: …` in the phone's log says how long each answer took
  ([navigation.md](navigation.md#measuring-a-walk)).

## Walking and cycling

The mode (`TravelMode`) is chosen on the phone and passed to every router; a
walk's reroutes use the mode it was planned with. The profiles are made for
the two uses Wristnav serves. Walking (`hiking-mountain`) takes footpaths,
steps and trails, in town and out in nature. Cycling (Wristnav's ride profile
on BRouter, Valhalla's "City" bike, OSRM's bike server) suits a city bike in
town: cycleways and quiet streets, paved or good tracks, no stairs, and the
ferries across the IJ. "The profiles" below says why these two, and
`make route-check` checks them.

The servers time a ride at 12–22 km/h (Dam → Rijksmuseum, 1.9 km, on
2026-12-07: OSRM 12.6, BRouter 21, Valhalla 22.6 km/h with `cycling_speed`
25), each its own way. A city bike in town rides at about 25 km/h between
traffic lights but averages about 15: 10.5 km from the centre to Sloterdijk
takes 40–45 minutes (2026-12-10). So a ride's time is its length at 15 km/h
for every server (`WalkRoute.timedFor`), and the watch's time left starts
at the same speed (`Format.RIDING_SPEED`) before it learns the rider's own
([navigation.md](navigation.md)).

The servers time a walk at 4.5–5 km/h (Dam → Centraal, 0.9 km: BRouter and
Valhalla 5.0, OSRM 4.5), as if no crossing made the walker wait. About 5 km/h
on the move with a 30 s wait every 400 m averages 4.5, so a walk's time is
its length at 4.5 km/h, or the server's time where that is longer, as on a
climb the server counts; the watch's time left starts at 4.5 km/h too
(`Format.WALKING_SPEED`).

Each walk that ends logs the phone's time against the walk's own (the
`estimate:` line in [navigation.md](navigation.md#history-history-uihistoryuikt)),
and each journey in History keeps it, so these speeds can be checked
against real walks and rides. Since 0.24 they are only where History starts:
once it has 3 walks (or rides) that arrived, the phone times new ones at the
walker's own average over the latest 20, leaving out those more than a
quarter off the median, and sends that speed to the watch to start its time
left ([navigation.md](navigation.md#your-own-speed)). The first five rides
across Amsterdam (5.3–9.2 km, December 2026) took 17.4–20.1 km/h from start
to arrival, 18.6 km/h together, so a 5.3 km ride timed at 21 minutes took 18.

Cycling covers more ground, but the limit is the same: the watch's grid
reaches about 32 km from the start (int16 metres, [protocol.md](protocol.md)),
so a ride that leaves that range fails as TOO_FAR once the server has
answered (see "Errors"). At 15 km/h that is two hours of riding.

## Turns the watch announces

Each turn buzzes the watch twice, so the phone keeps only the turns where the
walker has something to do (`route/Turns.kt`, applied to every router's
answer before the arrival is added):

- Turns closer than 10 m (`Turns.MERGE_METRES`) are one turn at the first,
  named after the street the second leads into. OSRM and Valhalla give a
  crossing offset by a few metres as "left, then right 5 m later"; BRouter's
  own merge (below) catches most of its pairs first.
- A turn where the route bends less than 15° (`Turns.STRAIGHT_DEGREES`),
  measured 20 m before and after it (across both turns of a merged pair), is
  dropped: the walker goes on straight. All three routers name such
  "slight" or "keep" turns, at forks and where nothing branches off at all.
  The limit stays below the 25° at which `TurnCode.fromAngle` starts a turn,
  because a fork that bends a little is still worth a buzz. At a fork where
  the route runs straight on, the line on the map shows the way, and the
  missed-turn alert follows a wrong choice.
- A roundabout, a U-turn and the arrival always stay, and so does a turn
  within 5 m of either end of the route, where the bend cannot be measured.

On 18 real routes in Amsterdam on 2026-12-10 (six walks and rides, each from
all three routers), this left 240 of 289 turns: OSRM's walk from Dam to the
Rijksmuseum went from 12 turns to 6. In the Dam → Centraal fixtures it drops
the "keep right" by the station where the route runs straight on (−3° with
BRouter, −2° with OSRM, and a left and a right 9 m apart with Valhalla).

## BRouter

The request is
`https://brouter.de/brouter?lonlats={lon},{lat}%7C{lon},{lat}&profile=hiking-mountain&alternativeidx=0&format=geojson&timode=2`,
plus `&direction={heading}` on a reroute: a preference for the start, where
`heading` would force it. By bike the profile is `custom_<id>`, Wristnav's
own (below). BRouter answers a city walk in well under a second.

### The profiles

On 2026-12-10 BRouter's walking and cycling profiles were compared on 9
walks and 9 rides in Amsterdam: the length against the shortest route, the
turns the watch would buzz for, and what the ways are, from BRouter's own
tags (`profile:processUnusedTags=1`, which adds its estimates of traffic,
noise and greenery).

Walks keep `hiking-mountain`. Its bonus for marked walking routes makes walks
2.4% longer than the shortest route, against 1.4% without it, but keeps them
on footpaths (64% against 60%) and halves the stretches along loud roads (4%
against 8%). It takes the free ferries across the IJ. `hiking-beta` gives no
turn instructions, and `shortest` is meant for bikes as well as feet.

Rides use Wristnav's own profile, BRouter's `trekking` with four changes
(`app/src/main/resources/brouter/wristnav-ride.brf`, each line marked
`Wristnav:`). `trekking` was right for the ways it picks but wrong for the
city:

- It treats any way on a marked cycle route as perfect, so rides detoured
  to follow the cycle-junction network: 5.7% longer than the shortest route
  on rides that stay on one side of the IJ. `ignore_cycleroutes` drops that
  bonus (1.1%), and BRouter's own documentation recommends it for a ride from
  A to B.
- It avoids ferries (10,000 once and 5.67 a metre), so all 4 rides across the
  IJ went round by the Schellingwouderbrug: Buikslotermeerplein → Centraal
  was 11.3 km instead of 3.8 km. A ferry now costs 1,000 once and 2.5 a
  metre, about what the wait and the crossing take.
- `consider_traffic` makes roads with heavy traffic cost more: 1% of the
  distance in busy traffic, against 4% with `trekking` and 6% with
  `fastbike-lowtraffic`.

The ride profile also keeps 75% of the distance on cycle paths (68% with
`trekking`) and buzzes for 12% fewer turns. `safety` routes as `trekking` does
in Amsterdam, and `trekking-ignore-cr` still goes round by the bridge on 3 of
the 4 crossings.

A standard profile is chosen by name; a custom one is uploaded first. The
router POSTs the profile text to `/brouter/profile` when the app starts
(`BRouterRouter.uploadRideProfile`), unless brouter.de has this version of it
already. brouter.de answers `{"profileid": "custom_<id>"}`; the phone keeps
the id and the text's hash (`brouter_profile`, `brouter_profile_version`), and
uploads another version to `/brouter/profile/custom_<id>`, which replaces the
file instead of adding one. An upload takes 2 to 3.5 s, because the server
waits a second for more data, so no ride waits for it: it runs beside the
routes, and is not cancelled when another server answers first. Routing with
the profile is as fast as with a standard one. How long brouter.de keeps an
upload is not documented: a route for a profile it no longer has answers HTTP
500, and the router uploads it again. Until it is there, a ride uses
`fastbike-lowtraffic`, which takes the ferries and avoids traffic but stays
on cycle paths less (61%). The profile holds no data about the walker, and
its id is a time stamp that anyone could guess.

### Checking the profiles

`make route-check` plans the same 9 walks and 9 rides with the app's own
`BRouterRouter` against the live brouter.de (`live/RouteQualityTest`, 2 s
between requests, about a minute) and prints a table of lengths, turns,
ferries and ways to `bin/route-check/report.md`. It fails when:

- a route is more than 10% longer than on 2026-12-10, or the walks' or
  rides' turns grow by more than 10% together;
- a walk or ride that took a ferry across the IJ no longer does;
- walks are under 50% on footpaths or over 4% along busy roads (primary,
  secondary, tertiary);
- rides are under 60% on cycle paths, or over 4% in busy traffic or on
  footways where the bike is walked.

It needs the network, so it is not part of `make check`. Run it after
changing a profile or the router, and now and then: brouter.de updates its
map data weekly and its profiles with each release. A failure is a reason to
look at the routes, not proof of a bug: a closed ferry or a new cycle path
can change them. Update the reference lengths in the test when a change is
right. Plain `trekking` fails it with 9 problems: the 4 crossings over 10%
longer and without a ferry, and 40% more turns.

The route line is the feature's coordinates without repeated points. Each
voice hint is `[point index, command, exit number, metres to the next hint,
angle]`, with a positive angle to the right; the index is the turn's own
route point. Commands (`btools.router.VoiceHint`) map to turn codes:

| Command | Meaning | Turn code |
|---------|---------|-----------|
| 2, 3, 4 | left, slight left, sharp left | LEFT, SLIGHT_LEFT, SHARP_LEFT |
| 5, 6, 7 | right, slight right, sharp right | RIGHT, SLIGHT_RIGHT, SHARP_RIGHT |
| 8, 17 / 9, 18 | keep or exit left / right | SLIGHT_LEFT / SLIGHT_RIGHT |
| 10, 11, 15 | U-turns | U_TURN |
| 13, 14 | roundabout (14 where traffic keeps left) | from the angle, STRAIGHT when the way out is in line with the way in |
| 1, 12, 16 | continue, off route, beeline | none |

A roundabout is always a decision point, so it is always a turn: one taken
straight through is STRAIGHT rather than no turn (`TurnCode.atRoundabout`),
and its name on the watch is the exit to take, "Exit 2", from the hint's exit
number (`Turn.roundaboutName`). The turn also carries a `Roundabout` (the exit,
and whether traffic goes round clockwise: command 14), which the watch draws
as a ring with the way round to the exit (docs/protocol.md). Valhalla's roundabouts are named the same way
from `roundabout_exit_count`, followed by the street of the way out ("Exit 2 ·
Overtoom"), and OSRM's from the step's `exit`.

BRouter reports every bend at a junction, so a crossing that is offset by a
few metres comes as "left, then right 4 m later". Turns closer than 10 m
(`MERGE_METRES`) become one turn from their summed angles, or none when they
cancel out (but a roundabout stays a turn); otherwise the watch would buzz
twice for one crossing.

BRouter has no street names. The phone names its turns from the
`transportation_name` layer of the street tiles it downloads anyway
(`StreetNames`): the street a turn leads into is the named line within 12 m
of the route 15 m and 35 m after the turn and within 30° of its direction
there, so a crossing street or one beside the route does not name it. Any
router's unnamed turn is named the same way, and a roundabout's bare "Exit 2"
becomes "Exit 2 · Overtoom". Names usually arrive while the preview shows;
when the streets come after Send, the route goes to the watch again under
the same id (docs/protocol.md). A reroute is named at once from the streets
already downloaded. On the real walk from Dam to Centraal both turns onto
Damrak get its name, and the four at the station, on unnamed paths, stay
blank as with OSRM and Valhalla (`StreetNamesTest`). BRouter also
has no distance limit (Amsterdam to Paris took 12.8 s and 534 km), so the app
refuses a place more than 100 km away in a straight line without asking.
Errors come as plain text with HTTP 400: "not mapped in existing datafile"
(no path near a point), "no track found" and "target island" become
NO_ROUTE; anything else is SERVICE_DOWN.

## Valhalla

The request is
`{"locations":[{"lat":…,"lon":…},{"lat":…,"lon":…}],"costing":"pedestrian","directions_options":{"units":"kilometers","language":"en-US"}}`
(by bike `"costing":"bicycle","costing_options":{"bicycle":{"bicycle_type":"City","cycling_speed":25}}`),
URL-encoded into `json=`. On a reroute the start also gets
`"heading":{degrees},"heading_tolerance":60`, so the route prefers to
continue in the walker's direction rather than turn back.

The route line is the leg's decoded shape without repeated points. Each
maneuver's `begin_shape_index` is its turn index, mapped past any dropped
repeats, so every turn sits exactly on a route point. Maneuver types map to
turn codes:

| Valhalla type | Meaning | Turn code |
|---------------|---------|-----------|
| 9, 10, 11 | slight right, right, sharp right | SLIGHT_RIGHT, RIGHT, SHARP_RIGHT |
| 14, 15, 16 | sharp left, left, slight left | SHARP_LEFT, LEFT, SLIGHT_LEFT |
| 12, 13 | U-turn | U_TURN |
| 18, 20, 23, 37 | ramp, exit, keep or merge right | SLIGHT_RIGHT |
| 19, 21, 24, 38 | ramp, exit, keep or merge left | SLIGHT_LEFT |
| 26 | roundabout | from the heading into it to the heading out of its exit (27), STRAIGHT when the two are in line |
| 4, 5, 6 | destination | ARRIVE |
| others | start, continue, keep straight, lift, stairs, ferry | none |

Valhalla does not say which way traffic goes round a roundabout, but the turn
onto the ring does: right (bearing_after − bearing_before above −20°) where
traffic keeps right and goes round anticlockwise, left where it keeps left.

Valhalla gives `street_names` only for named ways; a footpath has none and the
watch shows no name. Its errors arrive as HTTP 400 with an `error_code`: 154
(too far) becomes TOO_FAR; 170, 171, 442 and 443 (no path, no road near a
point) become NO_ROUTE.

## OSRM

The request is
`…/route/v1/foot/{lon},{lat};{lon},{lat}?alternatives=false&geometries=polyline6&overview=false&steps=true`,
plus `&bearings={heading},60;` on a reroute. The route line is the steps'
geometries joined end to end, skipping a point that repeats the previous one,
so each maneuver sits exactly on a route point and the turn's index is the
index of its step's first point. Do not use the `overview` geometry: its points
do not include the maneuver locations.

A step becomes a turn on the watch unless it is the departure, a notification,
straight on, or a slight bend on a `continue` or `new name` step (where the
road just curves). The arrival is always the last turn. Modifiers map to turn
codes with `TurnCode.fromModifier`.

A `roundabout` or `rotary` step is always a turn, but its modifier is the turn
onto the ring, not off it, and OSRM follows it with an `exit roundabout` (or
`exit rotary`) step whose modifier is the turn off the ring. A real bike route
through a roundabout in Münster (`osrm-muenster-roundabout.json`) came in at
46° and left at 35°, straight across, yet said "right" and then "slight
right". So the turn comes from the step's `bearing_before` to the exit step's
`bearing_after` (or, without them, from the bearings of the lines before and
through the roundabout), its name from the exit step's street, and the exit
step itself is no turn: one alert per roundabout. A `roundabout turn` (a small
roundabout OSRM treats as a junction) keeps its modifier. All three are drawn
as a ring, going round clockwise where the step's `driving_side` is "left".

### Snapping

OSRM never says a place is unreachable. It moves the start and the
destination to the nearest path, however far away, and answers 200 with a
route there: a destination in the Atlantic got a route to a road in Ireland,
1,353 km from the point. `Osrm.parse` therefore reads each waypoint's
`distance` and treats more than 1 km as NO_ROUTE.

## Errors

Each router throws a `RouteException` with one reason:

| Reason | Cause | The app says |
|--------|-------|--------------|
| NETWORK | no connection, timeout | "No internet connection." |
| NO_ROUTE | BRouter "not mapped", "no track found" or "island"; Valhalla 170/171/442/443; OSRM `NoRoute`, `NoSegment`, `InvalidInput` or a point snapped more than 1 km; a line with fewer than 2 points | "No route found." |
| TOO_FAR | more than 100 km in a straight line (BRouter); Valhalla 154 (more than 100 km) | "Too far: the limit is 30 km." |
| LIMIT_REACHED | HTTP 429 | "Routing servers are busy. Try again in a minute." |
| SERVICE_DOWN | HTTP 401, 403 or 5xx, another 4xx, an answer that does not parse | "Routing servers are not answering. Try again in a minute." |

A failed reroute shows "Reroute failed; the watch will ask again." and keeps
the walk going; the watch asks again within 2 minutes.

TOO_FAR stops `FallbackRouter` at once, since no other server makes the walk
shorter. When every server fails, it reports the first NO_ROUTE, because that
is about the walk rather than the server; otherwise the last server's error.

The route must stay within about 32 km of the walk's origin (the int16 grid
limit); a longer one fails with `TooFarException` before anything is sent,
with the same TOO_FAR message.

## GPX tracks

A track from a GPX file is walked as it was drawn (`track/`): routers plan
only the way to it and back to it. Files arrive three ways: opened from
Files, Downloads or a browser (`application/gpx+xml`, `application/gpx`,
`application/x-gpx+xml`), shared to Wristnav, or picked with **Import GPX
track** in the search bar's ⋮ menu, which offers every file, since apps label
`.gpx` files differently. `Gpx.parse` reads GPX 1.0 and 1.1 with SAX: the points of every
track segment in order, or the route points of a file without a track; a
file of waypoints alone has no track. The name is the file's, its first
track's or route's, and else the file name. It reads no document type and
no outside entity, and refuses files over 30 MB or 200,000 points. During a
walk a file waits for the walker's answer, as a shared place does.

`TrackRoute.prepare` thins the track to 2 m and then adds points so none is
more than 10 m from the next. The walk joins the track at the point
`TrackRoute.joinIndex` picks: the nearest, but each metre of track skipped
counts 1 cm, so a loop that passes its start again is joined at the start,
and a point where the track runs against the walker's heading counts 500 m
more, so an out-and-back track is joined on the leg the walker is on. More
than 25 m from it, the routers plan a lead-in to that point; a lead-in that
none finds is left out and the watch points the way to the track instead. A
track more than 30 km away is TOO_FAR. The walk ends at the track's end and
is timed at the walker's own average speed from History, or else the mode's
(4.5 or 15 km/h).

A track has no instructions, so `TrackRoute.bends` makes turns of its
bends: the points that survive a 6 m Douglas–Peucker, measured 20 m before
and after, with the angles of `TurnCode.fromAngle`; bends within 25 m of
each other are one turn, the sharpest. A winding path would buzz at every
curve, so once the streets are in, `TrackRoute.atJunctions` keeps only the
turns at a junction (three or more ways leave a 15 m circle around it) or
where the track leaves or joins the mapped ways, and any turn with no way
near it. The street tiles then name them like BRouter's. Where the streets
arrive after Send, the watch gets the checked turns as a new route.

A reroute on a track goes back to it: to the point `joinIndex` picks from
where the current route joined the track on, then along the rest of the
track, with the bends checked once.

## Public transport

Public transport comes from Transitous (`transit/Transitous.kt`), a
community-run server of the MOTIS 2 planner with the timetables of most of
Europe and live times where operators publish them. It is free and needs no
key; its terms ask open-source apps for light use (more than 720 requests a
day needs an agreement), a User-Agent that names the app, which the app
sends as for the routers, and a link to its sources, which the trip list
and the trip show ("Public transport by Transitous", to
transitous.org/sources). Its logs keep request URLs for two days, so both
ends go rounded to 4 decimals, about 10 m.

The request is a GET of `api.transitous.org/api/v6/plan` with
`fromPlace`, `toPlace`, five trips (`numItineraries`, `maxItineraries`) and
`detailedLegs`, plus the options: `time` and `arriveBy`; `transitModes`
when not every mode is chosen (Bus is BUS and COACH, Metro SUBWAY, Tram
TRAM, Train the five rail modes, Ferry FERRY); `pedestrianProfile=WHEELCHAIR`;
and for Less walking 10 minutes at most to the first stop and from the last
(`maxPreTransitTime`, `maxPostTransitTime`) instead of 15. Fewer transfers
and Less walking also sort the trips on the phone; Best route keeps the
planner's order. `pageCursor` with the answer's `previousPageCursor` or
`nextPageCursor` asks for earlier or later trips with the same options.
The POST form of the endpoint takes only offsets in its body, so it does not
hide the positions.

One trip of the answer is recommended (`Transitous.recommended`): the one
with the least of its length, 10 minutes for each change, and half the wait
before it leaves (or, for an arrival time, after it arrives). So a trip with
one more change is recommended only when it saves more than 10 minutes. With
Fewer transfers a change counts as 30 minutes, and with Less walking a minute
on foot as three. A walk all the way is recommended only when no trip gets
there sooner, and never with Less walking; a cancelled trip never is. Earlier
and Later keep the recommendation where it is.

`Transitous.parse` reads each itinerary's legs: a walk's line, length and
time, and a ride's mode, line, headsign, agency, colour, trip id, stops with
their ids, times and the platform (`track`). Stop names lose the town the Dutch feed
puts first ("Amsterdam, Vijzelgracht" becomes "Vijzelgracht"). A walk the
planner finds quicker (`direct`) comes first. A walk's steps are raw (mostly
"continue"), so only the way through stations uses them (below); `TripRoute.of` turns
the trip into one route instead: every leg's line end to end, turns at the
walks' bends as on a GPX track (`TrackRoute.bends`, named from the tiles),
a turn 9 at each boarding stop and 10 at each stop to get off at, and the
rides with their stops on the route's points. The streets come only along
the walks (`StreetSource.fetchAll`, `StreetEncoder.encode` with the walked
parts), so a long ride does not use up the watch's street budget.

The departures the watch lists at a stop come from the stop's own departure
board (`Transitous.board`, `/api/v6/stoptimes`), which with `fetchStops=true`
names the stops each vehicle goes on to: those that call at the walker's stop
(the same id, or its name nearby) stay, from any platform of the station, or
within 250 m in the street. Until 0.46 they came from a trip search. That
answers with the best trips only, so it leaves out a train that another one
matches or overtakes: on 29 December 2026 at Sloterdijk 5 of 13 trains to
Centraal within 25 minutes were missing, the IC22 the walker took among them.

The board has every vehicle of the station, so the request asks for the ride's
kind only (buses and trams together, as they share stops) and for seven entries
per departure wanted (`BOARD_SHARE`): 8 for an update, 20 at first and when
the walker scrolls to the end (`DEPARTURES`, `MORE_DEPARTURES`). It answers in
0.1 to 0.3 s with 20 to 100 KB, compressed, and holds no position. A trip search from stop
to stop (`departuresUrl`, `maxTransfers=0`) fills in what comes after the
board's end, and does all the work with Wheelchair accessible, which the board
knows nothing about. Cancelled vehicles are left out. Two feeds can list the
same train ("ICE" and "ICE 123" at the same times and platform), so one of
them stays, the planned one first. A trip with two rides of 20 minutes makes
about 80 of these requests, within the light use the terms ask for. An answer
replaces the departures of its own time span and leaves the earlier and later
ones (`Transitous.merged`), so it never ends halfway a minute
(`wholeMinutes`): the other trains of that minute would vanish. Times go in whole
seconds, for the planner reads a fraction as another time of day.

For each ride by metro or train the phone also asks once for the vehicle's
whole run (`/api/v6/trip`) and for the departures from the stop after the
walker's back to it (`TransitousPlanner.wayBack`), so the watch can help
underground when the walker misses the stop.

A reroute plans again from the walker, leaving now, and takes the trip
that arrives first. "Other ways" on the watch makes the same request and lets
the walker choose (`NavigationSession.offerWays`). A trip is on the walk's grid like any route, so one
whose points reach more than 32 km from its start is TOO_FAR.

### Changed platforms

The planner has live times but never shows that a train leaves from another platform. On
29 December 2026, 13 of about 300 trains at five stations did. The Dutch feed
that Transitous reads has them, in an extension of OVapi's that MOTIS does not use
(field 1003 of a stop's update: 2 the planned platform, 3 the real one, 4 the
station). So the phone reads that feed itself
(`transit/LivePlatforms.kt`): `gtfs.openov.nl/gtfs-rt/trainUpdates.pb`, free,
CC0 and without a key.

The feed has every train of the country in one file of 1.8 MB (compressed),
so it is read only while a Dutch train the walker can take leaves within 20
minutes, and at most every 110 seconds: up to about 18 MB for a train ride, and
nothing for a metro, tram or bus. The planner's departures go to the watch
first; when the feed then changes a platform they go again.

A train is matched by its day and trip id, which the planner takes from the
same source (`nl-OpenOV_`), and by the station rather than the stop id, for
a moved train has the new platform's stop id. A change counts only when the
feed's planned platform is the planner's too, so a wrong match cannot send the walker
to a wrong platform.

It is not complete: that evening the IC5, IC6 and IC15 left Utrecht from
platforms 8 and 9 while the feed kept 11 and 12, and 4 of 6 cancelled trains
looked normal. Checked live against the railway's own board, 62 of 67 platforms
were right, 58 without the feed. The board on the station decides.

### Inside stations

`StationGuide` reads the way through each metro and train station from the
planner's walk, whose steps carry OpenStreetMap's floors, stairs, lifts and
passage names. The plan request has `useRoutedTransfers=true`, so a change is
timed by that way; by default the planner took the operator's fixed time, 2
minutes for the 600 m from the tram to a train at Amsterdam Centraal.

Wrong directions are worse than none, so a way counts only when it adds up:

- The floors must join up from the street or platform to the platform's own
  floor. More than four changes of floor are the planner lost in the station
  (Amsterdam Centraal gave twelve), and being on another floor at the start in
  the street is its mistake too (Rotterdam Beurs).
- A map way's floors may run against the walker, so the walker's own floor
  decides up or down. Level 0 without stairs means "not tagged".
- Stairs without floors show as "Take the stairs", without up or down, and off
  a train only within 70 m of the stop.
- Otherwise only the platform or "Way out" stays, and the walker follows the
  signs. The one named passage on the way is told too when it is long
  (`longPassage`, from 40 m) and there is no other, without stairs or distances: "Oosttunnel" from the trains to tram 26 at Amsterdam
  Centraal, whose floors do not add up.

Entrance names come from the map tiles the phone has anyway (the `poi` layer's
station entrances, `TileStreets.entrances`): the one within 20 m of the
stairs, unless another is about as close. The route goes first, and again with
the same id once the tiles are in.

The part of the train to board (`partToBoard`) needs the platform's ends, which
the tiles lack. The app ships those of the 149 Dutch metro platforms in
OpenStreetMap (`stations/metro-platforms.txt`, 5 KB), made once by
`scripts/metro-platforms.py`; run it again when a station opens. It is told only
for a metro, where the way out is known in full and begins with stairs, on a
platform of 85 to 150 m, about a train's length. De Pijp, Ganzenhoef,
Isolatorweg, Lelylaan and Venserpolder have no platform outline there.

**Learned times** (`LineTimes`). Timetables have whole minutes. When the watch
reports where a vehicle was for certain (`at`, [protocol.md](protocol.md)), the
phone keeps the seconds from the walker's stop to that one, the last nine for
each line and pair of stops, and after three rides sends their median in place
of the timetable's time. Live times win, and anything over 90 s off the
timetable is a delay, not the line. They stay in the app's private files.

The fixtures in `src/test/resources/routes` are real answers from all three
servers for a walk from Dam Square to Amsterdam Centraal, trimmed to the
fields the app reads, and Transitous's answers for the Rijksmuseum to
Noorderpark (metro 52, tram 1, bus 36), for Dam to Centraal, which a walk
wins, for the trains from Amsterdam Centraal to Utrecht Centraal, and for the
stations of 28 December 2026 (`transitous-stations.json`). When a server changes its format, capture a new answer for the same
walk and compare.
