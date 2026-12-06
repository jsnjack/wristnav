# Routing

The phone asks Mapbox for a walking route and, when that fails for any reason,
OpenRouteService (`FallbackRouter` in `route/Route.kt`). Both route on
OpenStreetMap data, the same data the watch's streets come from, so the route
line sits on the drawn streets.

| | Mapbox Directions | OpenRouteService |
|--|--|--|
| Profile | `mapbox/walking` | `foot-walking` |
| Request | GET, token in `access_token` | POST JSON, key in `Authorization` |
| Free allowance (December 2026) | 100,000 requests a month, then $2 per 1,000 | 2,000 requests a day, 40 a minute |
| Geometry | polyline6, joined from the steps | polyline5 |
| Code | `route/Mapbox.kt` | `route/OpenRouteService.kt` |

Two walks a day with five reroutes each come to about 360 requests a month, so
both stay free. Settings shows how many Mapbox requests the phone has made
this month (`Settings.countMapboxRequest`), counted when a request is sent.
Without a Mapbox token the phone uses OpenRouteService alone, and the reverse.

## Mapbox

The request is
`…/directions/v5/mapbox/walking/{lon},{lat};{lon},{lat}?alternatives=false&geometries=polyline6&overview=false&steps=true&language=en`.
On a reroute it adds `bearings={heading},60;` so the route prefers to continue
in the walker's direction (within ±60°) rather than turn back.

The route line is the steps' geometries joined end to end, skipping a point
that repeats the previous one. Each maneuver therefore sits exactly on a route
point, and the turn's index is the index of its step's first point. Do not use
the `overview` geometry: its points do not include the maneuver locations.

A step becomes a turn on the watch unless it is the departure, a notification,
straight on, or a slight bend on a `continue` or `new name` step (where the
road just curves). The arrival is always the last turn. Modifiers map to turn
codes with `TurnCode.fromModifier`.

## OpenRouteService

`POST /v2/directions/foot-walking` with
`{"coordinates": [[lon, lat], [lon, lat]], "instructions": true, "language": "en"}`
and the key in the `Authorization` header. Each step's `way_points[0]` is its
turn index into the route line. Step types map to turn codes:

| ORS type | Meaning | Turn code |
|----------|---------|-----------|
| 0, 1 | left, right | LEFT, RIGHT |
| 2, 3 | sharp left, sharp right | SHARP_LEFT, SHARP_RIGHT |
| 4, 12 | slight left, keep left | SLIGHT_LEFT |
| 5, 13 | slight right, keep right | SLIGHT_RIGHT |
| 9 | U-turn | U_TURN |
| 10 | arrive | ARRIVE |
| 6, 7, 8, 11 | straight, roundabout, exit, depart | none |

ORS writes `-` for a step without a street name; the app shows no name.

## Errors

Each router throws a `RouteException` with one reason:

| Reason | Cause | The app says |
|--------|-------|--------------|
| NO_KEY | no token or key in Settings | "Add a Mapbox token or an OpenRouteService key in Settings to find routes." |
| NETWORK | no connection, timeout | "No internet connection." |
| NO_ROUTE | Mapbox `NoRoute`, `NoSegment`, `InvalidInput`; other ORS 4xx answers; a line with fewer than 2 points | "There is no walking route to that place." |
| KEY_REJECTED | HTTP 401 or 403 | "The routing service refused the token. Check it in Settings." |
| LIMIT_REACHED | HTTP 429 | "The free allowance of the routing services is used up." |
| SERVICE_DOWN | HTTP 5xx, other Mapbox codes, an answer that does not parse | "The routing services are not answering. Try again in a minute." |

A failed reroute shows "The last reroute failed; the watch asks again in 20
seconds." and keeps the walk going.

When both routers fail, `FallbackRouter` reports the more useful error: the
other router's error when one of them has no key; Mapbox's when Mapbox found
no route; otherwise OpenRouteService's.

The route must stay within about 32 km of the walk's origin (the int16 grid
limit); a longer one fails with `TooFarException` before anything is sent.
