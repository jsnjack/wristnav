# Navigation

## Who does what

The watch guides. It matches GPS fixes to the route, gives the turn alerts,
decides when the walker is off route, records the walk and draws the map. The
phone plans: it finds routes, downloads streets, and answers the watch's
reroute requests. With the phone out of range the watch keeps guiding on the
last route, and when the walker leaves it, shows the way back to the route
instead of asking for a new one.

## Guidance on the watch (`Guidance.mc`)

On each fix the watch looks for the closest route segment from 3 segments
behind to 40 ahead of the last match. When that is more than the off-route
distance away, it also searches the rest of the route, so a shortcut that
rejoins the route further on is followed.

| Rule | Value | Where |
|------|-------|-------|
| Off route | farther than 30 m for 10 s (phone settings, sent as `cfg`) | `Guidance.update` |
| First turn alert | 50 m before the turn (setting), two short buzzes | `checkTurns` |
| Second turn alert | 12 m before the turn, three buzzes | `TURN_NOW_METRES` |
| Turn passed | 2 m beyond it | `PASSED_METRES` |
| Missed turn | at the turn but farther than half the off-route distance (15 m) from the route: "Turn back", three buzzes once | `Guidance.checkMissed` |
| Arrival | 20 m before the end, one long buzz | `ARRIVE_METRES` |
| Reroute requests | at most one every 20 s while off route | `NavController.REROUTE_INTERVAL_SECONDS` |

While off route the watch counts the metres walked since leaving the route.
When a new route arrives it shows "New route +X m": the metres walked off the
route plus the new route's length, minus what was left of the old route when
the walker left it.

The track keeps a point every 8 m and at most 400 points, dropping every other
point when full. The GPS heading is used above 0.8 m/s; slower, the last
heading is kept. When the GPS gives no heading, it comes from the last movement.

## Screens and buttons

The map is heading-up. The walker sits low on the screen (y = 184) to show
more ahead, and in the middle while off route. The route ahead is magenta,
the walked track light blue dots, main streets light grey, minor streets dark
grey, paths thin. The top banner shows the next turn's arrow, distance and
street. After a missed turn it shows a U-turn arrow, "Turn back" and the
distance back to the turn, until the walker returns or the off-route wait
ends. Off route it turns red ("OFF ROUTE", "Rerouting…") or orange without
the phone ("Back to route: 40 m", with a dashed line to the route). The bottom
strip shows the distance and time left at 5 km/h, the phone icon and the
recording dot.

| Button | Action |
|--------|--------|
| UP / DOWN | zoom in / out (0.35 to 1.6 px per metre, remembered) |
| BACK | switch between the map and the data page (timer, distance, pace, heart rate); on the waiting page, exit |
| START | start, pause or resume recording the walk |
| hold UP | menu: Save walk, Discard walk, Stop navigation, Exit (saves the walk) |

Without a route the watch shows a waiting page that says to share a place on
the phone, with "BACK: exit". BACK exits only there: while navigating it
switches pages, so a stray press doesn't end the walk. At the destination it shows the arrival page: the flag, "Arrived"
and the destination, and when the walk is recorded, its distance and time
with "START: save walk". BACK returns to the map; the next route closes the
page (`NavController.showsArrival`).

## The session on the phone (`NavigationSession.kt`)

| Phase | Entered by | Leaves to |
|-------|-----------|-----------|
| IDLE | start, Stop, Done, a failed plan | PLANNING |
| PLANNING | a chosen or shared place | PREVIEW, or IDLE with a problem |
| PREVIEW | a route found; streets start downloading | NAVIGATING (Send to watch) or IDLE (Cancel) |
| NAVIGATING | Send to watch: route, streets when ready, open the watch app | ARRIVED, IDLE |
| ARRIVED | `arrived` from the watch | IDLE (Done) |

- **Plan:** the phone's position is the start (`PhoneLocation`, 20 s at most).
  The route's first point becomes the grid origin for the whole walk.
- **Send:** the route goes first, so guidance starts while the streets are
  still downloading. `openApplication` asks the watch to open the app; the
  watch shows a prompt when it is closed.
- **Reroute:** the phone routes from the watch's position, with its heading so
  Mapbox prefers to continue ahead. One reroute runs at a time; requests that
  arrive meanwhile are dropped, and the watch asks again after 20 s. When the
  new route leaves the street corridor (any point more than radius − 40 m from
  the old route), new streets are downloaded and sent with a new `sid`.
- **Streets:** the download retries after 15 s, 30 s, 60 s … up to 5 minutes
  while the walk lasts (`retryDelay`).
- **Stop:** from the phone it sends `stop` to the watch; from the watch it
  just ends the session.

`NavigationService` is a foreground service of type `connectedDevice` that
lives exactly as long as the NAVIGATING phase. It keeps Android from stopping
the app with the screen off, and its notification shows "Rerouted N× · X left"
with Stop and Reroute now. It needs no background location: positions come
from the watch. If Android still kills the app, the watch keeps guiding on its
last route and reroute requests go unanswered until the app is opened again.
