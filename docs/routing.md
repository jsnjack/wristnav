# Routing

The phone asks Valhalla for a walking route and, when that fails for any
reason, OSRM (`FallbackRouter` in `route/Route.kt`). Both are public servers
that FOSSGIS runs for the directions on openstreetmap.org: free, without an
account or a key. Both route on OpenStreetMap data, the same data the watch's
streets come from, so the route line sits on the drawn streets.

| | Valhalla | OSRM |
|--|--|--|
| Server | `valhalla1.openstreetmap.de` | `routing.openstreetmap.de/routed-foot` |
| Profile | `costing: pedestrian` | the foot server (the profile in the path is ignored) |
| Request | GET `/route?json={…}` | GET `/route/v1/foot/{lon},{lat};{lon},{lat}?steps=true…` |
| Geometry | polyline6, one shape per leg; maneuvers index into it | polyline6 per step, joined end to end |
| Longest walk | 100 km (error 154) | none: see "Snapping" below |
| Code | `route/Valhalla.kt` | `route/Osrm.kt` |

Both servers ask for light use and a User-Agent that says who is calling:
the app sends `Wristnav/<version> (Android; +https://github.com/jsnjack/wristnav)`.
Two walks a day with a few reroutes are a few dozen requests, far below what
the policies allow. There is no allowance to count and nothing to configure.

## Valhalla

The request is
`{"locations":[{"lat":…,"lon":…},{"lat":…,"lon":…}],"costing":"pedestrian","directions_options":{"units":"kilometers","language":"en-US"}}`,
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
| 26 | roundabout | from the heading into it to the heading out of its exit (27) |
| 4, 5, 6 | destination | ARRIVE |
| others | start, continue, keep straight, lift, stairs, ferry | none |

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
| NO_ROUTE | Valhalla 170/171/442/443; OSRM `NoRoute`, `NoSegment`, `InvalidInput` or a point snapped more than 1 km; a line with fewer than 2 points | "There is no walking route to that place." |
| TOO_FAR | Valhalla 154 (more than 100 km) | "That place is too far for a walk on the watch (more than 30 km)." |
| LIMIT_REACHED | HTTP 429 | "The routing servers are busy. Try again in a minute." |
| SERVICE_DOWN | HTTP 401, 403 or 5xx, another 4xx, an answer that does not parse | "The routing servers are not answering. Try again in a minute." |

A failed reroute shows "The last reroute failed; the watch asks again in 20
seconds." and keeps the walk going.

When both routers fail, `FallbackRouter` reports Valhalla's NO_ROUTE or
TOO_FAR, because those are about the walk rather than the server; otherwise
it reports OSRM's error.

The route must stay within about 32 km of the walk's origin (the int16 grid
limit); a longer one fails with `TooFarException` before anything is sent,
with the same TOO_FAR message.

The fixtures in `src/test/resources/routes` are real answers from both
servers for a walk from Dam Square to Amsterdam Centraal, trimmed to the
fields the app reads. When a server changes its format, capture a new answer
for the same walk and compare.
