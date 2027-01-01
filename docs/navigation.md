# Navigation

## Who does what

Wristnav is built for two uses: walking in town or out in nature, and riding
a city bike in town at about 25 km/h. The mode is chosen on the phone for each
route (Walk or Cycle) and reaches the watch in `cfg`. The words "walker" and
"walk" below cover a rider and a ride too. A third mode, Public transport,
is a walk with rides on buses, trams, metros, trains or ferries in between
(see "Public transport" below); the watch guides its walking parts as a walk.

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

That search runs on every fix while off route, and in the same call as a
route message, so it must stay well inside the watchdog's 120,000 bytecodes
(docs/simulator.md). It allocates nothing per segment and compares squared
distances. From a route point that lies far from the walker, it jumps ahead:
the route is never shorter than a straight line, so a point s metres further
along is at least (distance − s) metres away, and every segment that ends
before that could reach the off-route distance is skipped. The result is the
same as checking every segment.

A bike at 25 km/h covers 7 m a second, five times a walker's pace, so a ride
alerts earlier and notices a wrong way sooner:

| Rule | Walking | Cycling | Where |
|------|---------|---------|-------|
| Off route | farther than 30 m for 10 s | farther than 30 m for 5 s | phone settings, sent as `cfg`; `Guidance.update` |
| First turn alert, two short buzzes | 50 m before the turn (36 s), or 22 s of travel when that is farther | 120 m before, or 22 s: 153 m at 25 km/h | phone settings, `cfg`; `Guidance.firstAlertMetres` |
| Second turn alert, three buzzes | 12 m before (9 s) | 35 m before (5 s) | `TURN_NOW_METRES`, `RIDE_TURN_NOW_METRES` |
| Turn passed | 2 m beyond it | the same | `PASSED_METRES` |
| Missed turn | at the turn but farther than half the off-route distance (15 m) from the route: "Past the turn", three buzzes once | the same | `Guidance.checkMissed` |
| Arrival, one long buzz | 20 m before the end | 30 m before | `ARRIVE_METRES`, `RIDE_ARRIVE_METRES` |
| Reroute requests | at most one every 20 s while off route; 40 s, 80 s, then 2 minutes while the phone does not answer | the same | `NavController.rerouteWait` |

The first alert scales with the GPS speed as OsmAnd's does (speeds above
12 m/s count as 12, against GPS glitches), so a faster rider is warned
earlier and the configured distance stays the minimum. A first alert that
would fire within 5 s of travel before the turn-now alert is skipped, so the
two never run together; that happens at a turn just after another one, or
the first turn of a new route.

While off route the watch counts the metres walked since leaving the route.
When a new route arrives it shows "New route +X m": the metres walked off the
route plus the new route's length, minus what was left of the old route when
the walker left it.

The track keeps a point every 8 m and at most 400 points, dropping every other
point when full. The GPS heading is used above 0.8 m/s; slower, the last
heading is kept. When the GPS gives no heading, it comes from the last movement.
A GPS course wanders by a few degrees from fix to fix, so on the route (within
15 m) the map faces along the matched segment while the course is within 30°
of it, and turns only where the route turns. Elsewhere, or when the course
differs more (a wrong way, a U-turn), each fix turns the map half way to the
course (`NavController.steerHeading`).

## Screens and buttons

The map is heading-up. The walker sits low on the map (y = 168) to show more
ahead, and higher (y = 120) while off route. The route ahead is magenta with
an edge in the background's colour that sets it off from the streets, the
walked track light blue dots, main streets white, minor streets light grey,
paths thin. The turn panel, white on dark green across the bottom of the
screen below y = 190, shows the next turn's arrow and distance, and the street
below them, cut with "…" to fit. The panel sits at the bottom, where the map
shows only the way already walked, so the streets ahead, where the turn is,
stay clear. At a roundabout the arrow is a ring (`Draw.roundabout`): a thin
circle, with a thick line from below, round it the way traffic goes, and out
in the exit's direction; the street line starts with the exit ("Exit 2 ·
Overtoom"). When the turn after it follows within 30 m on foot or 100 m by
bike (about 20 s and 15 s), a smaller "then" sign stands after the distance,
behind a thin bar (`Guidance.thenTurn`), so two quick turns, such as at a
canal bridge, are no surprise. After a missed turn it shows a U-turn arrow,
"Past the turn" and the distance back to the turn, until the walker returns or the
off-route wait ends. Off route it turns red ("OFF ROUTE", "Rerouting…") or
orange without the phone ("40 m to the route", with a dashed line to the
route). Above the map stand the time of day and, below it, the
arrival time and the distance left ("ETA 09:55 · 1.1 km",
`MapView.arrivalTime`), or "No GPS", "GPS lost" or, off route, "No phone".
From 0.26 to 0.38.2 the map showed neither the arrival nor the time left,
which riders missed; the minutes left are on the data page. The
time of day stands on every page, in the watch's 12 or 24 hour format, and
redraws when the minute changes. Beside it a phone icon shows only when the
phone is out of reach. Left of the time one sign shows only when the watch's own
GPS does not guide (`MapView.drawSource`): a phone while the phone's GPS does,
or a crossed-out pin without any GPS, except where the page says that in words, as the map does.
No dot shows the recording: a red one would look like an error. The
first route's toast names what the recording counts as ("Route received:
walk" or "Route received: ride", `NavController.recordsRide`), so a walk sent
as a ride shows at the start.

The time left starts at the speed the phone timed the route at: the
walker's own average from History, or else the mode's (4.5 km/h walking,
15 km/h cycling; see "Your own speed" under History). The phone sends it as
the eighth `cfg` value (`NavController.usualSpeed`); a phone before 0.24
sends none, and the watch takes the mode's. The time left then follows the
walker's speed on this walk: the recording's distance over its timer, so
stops count and pauses do not, begun as if the walker had already gone ten
minutes at the speed the phone sent (`Format.travelSpeed`). After ten
minutes the two count equally; the estimate stays between half and twice
the speed the phone sent.

The data page (BACK) is about the end of the walk: under the next-turn strip
it shows the time of arrival, the kilometres and minutes left, and the
recording's timer, with the time of day at the bottom and the part of the
walk done as a green arc round the edge (`MapView.drawData`). The part done is the recorded distance against
that distance plus what is left, so a reroute keeps it. Pace, heart rate
and the distance walked are in the recording, in Garmin Connect.

From the first turn alert (`Guidance.firstAlertMetres`) the map zooms in so
the turn sits 100 px above the walker, up to 2.4 px per metre, and holds
that until 20 m past the turn; then it returns to the chosen zoom, which the
junction view never changes (`NavController.junctionScale`). Not off route,
after a missed turn, or before the destination.

Each turn alert, off route and arrival also turn the backlight on
(`Buzz.light`), for as long as the watch's own backlight timeout.

The colours follow the phone's "Watch colours" setting (the seventh `cfg`
value): Auto, the default, is light from sunrise to sunset at the walk's
start (the watch's weather data, or 7:00 to 19:00 by the clock when it has
none) and dark at night; Dark and Light keep one. Light draws black and dark
grey streets on white, with a darker route and track. The watch checks the
time once a minute (`NavController.updateColours`).

Text has a WCAG contrast of at least 4.5 on its background in both, and lines
and marks at least 3 (`Draw.contrast`, on the 64 colours the screen shows).
The route needs that against the main streets as well as the background: from
0.26 to 0.29 it was a lighter pink on dark (0xFF55FF, 2.6 on white streets),
which was hard to see on the watch's reflective screen, so it is pure magenta
again (`Draw.ROUTE_ON_DARK`).
A public transport line's number is black or white on the line's own colour,
whichever has the higher contrast, on the watch (`Draw.inkOn`) and on the
phone (`inkOn` in `Theme.kt`), because an operator's own choice can be too
faint: white on metro 52's blue has 2.6, black 8.2.

### Buttons

Each button does one thing on every page (`NavDelegate`). Until 0.47 START
paused, resumed, opened a menu or closed the app depending on the page, and
nothing on the screen said which; opening the menu of a walk just to look
left it paused.

| Button | Action |
|--------|--------|
| START | open the menu; nothing changes until the walker chooses. On a walk: Pause or Resume, End walk ("ride" for a ride), Save to Garmin, so START twice pauses or resumes; once arrived the endings come first. On a trip by public transport the menu has more (see "Public transport"), with Resume first while paused. On the waiting page: Free ride, Free walk |
| BACK | open the next page (`NavController.pageAfter`): the map, on a trip the station's steps and the departures or stops, and the data page; on the arrival page, the map; on the waiting page, exit; nothing during a free ride |
| UP / DOWN | move within the page: the departure before / after, the stops while aboard, the steps through a station; on the map zoom in / out (0.35 to 2.4 px per metre), remembered separately for walking (default 1.1, about 100 m ahead) and cycling (default 0.75, about 150 m ahead). Nothing on the other pages |
| Hold UP | show what each button does on this page, for 3 seconds |

On the summary page any button closes the app.

**The button needed now** lights up green beside its place, with a word
(`NavController.suggestion`, `Buttons.light`); otherwise the screen says nothing about
buttons:

| Moment | Button | Word |
|--------|--------|------|
| on the map within 1 km of a stop | BACK | what it opens: Trains, Trams, Metros, Buses, or Station for the way through it |
| at the stop, or near one in the street once its list opened, from a minute before any departure until it has left, or for 5 minutes without live times | START | I'm on board |
| from the last stop before the walker's | START | I got off |
| the recording is paused | START | Resume |

START's word is the first line of the menu it opens, so START twice does it, and a
stray press still changes nothing. On the departures and the data page the lit
button is named ("START: I'm on board") at the bottom or in the green strip, because there is no
room beside its place. On the map it waits for a toast to go. The first page, the arrival page and a free ride say
it in their own lines. Version 0.48 marked every working button with a thin grey
line instead, which said that a button worked but not what it did.

The names of all buttons cover a part of the page, so they come by themselves only the first three
times a button opens that kind of page, counted in storage, and never over a
toast, an alert or a list that opened by itself. While the recording is paused, "Paused"
stands where a toast would (`NavController.notice`), and over the timer on the data page.

The controls follow the watch's own activities. Recording starts when the
route arrives: a walk (`SPORT_WALKING`) or, on a bike route, a ride
(`SPORT_CYCLING`), and a reroute or the next walk carries on with it
(`NavController.startRecording`). A recording also keeps the app open: the
watch closes an app the phone opened after about 2.5 minutes without a
button press, but not while it records (seen on 2026-12-10). End walk
and Save to Garmin end the walk without asking first
(`NavController.finishWalk`): every walk goes to the phone's History, and
only Save to Garmin also keeps the Garmin activity, which then syncs to
Garmin Connect. Both end navigation on the phone too: the watch sends
`stop` with the walk's summary and the way walked
([protocol.md](protocol.md#the-walks-summary)). BACK in the
menu changes nothing. During
a manual pause the receiver stays on. Guidance, turn alerts, reroutes,
arrival and the saved track wait for resume. The first new position starts
a new distance measurement. When the
system closes the app the recording ends as with End walk, and its summary
reaches the phone with the next hello (`NavController.stop`). When the phone
stops the walk the recording carries on as a free one (see "Free ride").
This clears the transit screen and resumes a recording paused automatically
for a vehicle. A manual pause stays in effect.

The walk's summary page follows: a tick, "Walk ended" ("Ride ended", or
"Saved to Garmin"), the destination, the start and end times, and the
distance, timer, pace (km/h for a ride) and average heart rate, as on the
data page. "Phone not connected" stands below them only while the phone is
out of reach and History does not have the walk yet, and "Phone app not
open" while the phone is in reach but its History has not answered for 15 s:
Garmin Connect takes the walk even when the phone app is not running
([protocol.md](protocol.md#the-walks-summary)). Any button closes the app; so does the page itself 10 s after History has the walk, or up to 60 s while the
watch sends its log ([protocol.md](protocol.md#watch-to-phone)). A new route
from the phone replaces the page and starts a new recording. The timer is
the recording's own: it leaves out pauses and rides on public transport,
whose time the summary counts apart.

Without a route the watch shows a waiting page (`MapView.drawWaiting`): the
time, the app's name and version ([protocol.md](protocol.md#versions)), one
line with the phone icon, crossed out without the phone, and the GPS ("Finding
GPS…", "GPS ready"). BACK exits only there: while navigating it
switches pages, so a stray press doesn't end the walk. At the destination it shows the arrival page: the flag, "Arrived"
and the destination, and when the walk is recorded, its distance and time
with "START: end walk", the first choice of its menu. BACK returns to the map; the next route closes the
page (`NavController.showsArrival`).

### Free ride

A free ride or free walk is a recording without a route, for when the
walker only wants it recorded (`NavController.startFree`). START on the
waiting page, which says "START: ride or walk", opens the free menu, Free ride and Free walk, with the last
choice first (`showFreeMenu`); the recording starts at once, as a Garmin
ride or walk. **Free ride** on the phone's start panel (**Free walk**
outside cycle mode) starts one too (`free`, below). The watch
shows one page then (`MapView.drawFree`): the time of day large in the right
column, hours over minutes, as on the Orbit watch face and in its digits
(`MapView.drawColumnTime`); on the left the speed now, for a walk the pace,
over the distance; the timer small at the top; and a bar across the bottom.

The bar (`NavController.freeLine`) shows the first of these that holds: a
toast; "App not open" or "Phone power save", with "No GPS" at the top instead
of the timer; "No GPS" when the rider can do nothing about it; "START: resume" while paused, with "Paused" beside the timer; "Finding GPS…", with the GPS ring; the street
the phone named; "Phone GPS"; the way back to the start in a straight line
from 50 m on ("810 m to start"); "Free ride". It is green, amber when the
rider has something to do, and black on a light screen (white on a dark one)
for a toast. A long name gets smaller letters before it is cut.

Until 0.40 there were three more pages: a map of the track, Explore (the way
back with an arrow, the wind or the sunset) and Nearby (water, toilets, bike
shop, café). They went to keep the ride simple. When the time back to the
start, at the pace so far, would end after sunset, the watch still buzzes
once with "Back after sunset" (`NavController.checkSunset`, once a minute).

The page redraws every second (`NavController.tick`). START opens
the walk's menu, which pauses or ends it as any walk; UP, DOWN and
BACK do nothing, so a stray press does not end the recording. The page
shows whenever a recording runs without a route, so also after the phone's
Stop. The summary of a recording without a destination has the same layout
(`MapView.drawFreeEnded`): the distance, the timer and the average speed or
pace, with "In History", "Sending to phone", "App not open" or "No phone"
in the bar.

The street, the area and the landmarks come from the phone: the watch asks
`here` every 100 m and after a turn, and the phone answers from the map
tiles it already downloads for routes (`explore.Surroundings`,
[protocol.md](protocol.md#a-free-rides-surroundings)). A new area shows as
a toast, "Now in Jordaan". On a walk the phone also lists the landmarks
within 300 m (museums, attractions, castles, monuments, places of
worship), and the watch names each it passes within 40 m with a toast and
a short buzz, once (`NavController.passLandmarks`). Without the phone the
numbers and the way back still work. The phone app answers only
while it runs: a free ride started on the phone keeps it running, as Send
does; one started on the watch gets answers only while the phone app
happens to be open or navigating.

The watch still keeps the track, because History places a recording by it
(`HistoryBook.ownJourney`). Without a route the first fix becomes the grid's
origin, so the summary carries `lat0` and `lon0`; after the phone's Stop the
track stays on the stopped walk's grid. Beyond 30 km from the origin
(`NavController.FREE_REACH_METRES`) the grid moves to the rider before int16
metres run out, and the track moves with it. A route that comes during a
free ride, or any route on another grid while a recording carries on, moves
the track to its grid too, so the summary keeps the whole recording; only
a route without a recording starts a new track. On the phone a recording
without a destination is named by where it went (see "History").

## Public transport

A public transport trip reaches the watch as one route: the walks and the
vehicles' lines end to end, a turn 9 "board" where each ride starts ("52 to
Noord"), a turn 10 "get off" at the walker's stop, and in `legs` each
ride's line, colour, platform, timetable and stops ([protocol.md](protocol.md)).
The walking parts are guided as any walk. The ride has a phase of its own
(`Guidance.updateRide`, `RidePhase`), which the watch updates after each
fix and once a second:

| Phase | From | The watch |
|-------|------|-----------|
| WAITING | 40 m before the stop; 300 m when GPS is lost on the way, as on the stairs to a metro | the timetable of that stop (below) |
| ABOARD | the vehicle is 50 m past the stop; without a fix on the line, 20 s after its departure time, or up to 35 s later while the walker still walks; or "I'm on board" | the next stop and when, a line with the stops behind and ahead, "Your stop: Noorderpark", "3 stops · 6 min · 11:12", and what comes after: the next vehicle's departures or the walk (`MapView.drawAboard`); the recording pauses |
| NEXT_OFF | the vehicle left the stop before the walker's (50 m past it, or 20 s after its time) | two buzzes and the light; "Your stop is next", its name and time ("about" without GPS), and how far the vehicle is on the way there |
| GET_OFF | 100 m before the walker's stop, or 20 s before its time | three buzzes and the light; "Your stop", its name and "arriving now" only when GPS shows the stop near, else the NEXT_OFF page stays |

The ride ends when the walker is 40 m along the walk after the stop, or
without GPS 2 minutes after the arrival time, or as soon as it has passed and
the walker has taken 25 steps in half a minute; the way out of the station or the map shows and the
recording goes on, so the walk in Garmin Connect has no stretch at 30 km/h.
A position on the route always decides; only without one (no fix for
10 s, as underground, or a fix more than the off-route distance from the
line the planner drew) the times of the vehicle the watch follows do, and the
page says "No GPS · by time".

**Before the stop.** On 29 December 2026 the walker did not know the platform
until they stood in the station, and had to run. So the ride has a page of
its own (`NavController.ridePage`), which BACK opens from the start of the
trip. It opens by itself, with a buzz, 200 m before the stop of a metro or
train, which lies at the platform, and at every stop. Within 1 km of the stop the map's
top line names the departure followed instead of the arrival time: "IC22 ·
platf. 8 · 4 min". In the street it names all from the one at the stop now on,
"tram 26 · now, 8, 19 min", also those the walker cannot reach at their pace:
whether to run is theirs to decide. There the page opens by itself once the
walker stands still for 8 s within 150 m of the stop in a straight line: on
31 December 2026 the walker waited for a tram that the watch never found them
at, for along the route they never came within 40 m of it. Above the list
stands how long the walk to the platform takes, with a minute more for a station's gates and stairs
(`Guidance.STATION_SECONDS`), and a departure that leaves sooner than that has
its minutes in orange.

The timetable (`MapView.drawDepartures`) lists every vehicle that stops where
the walker gets off without a change, of any line and from any platform of
the station: the line's number on its colour, the platform (or, at stops
without one, the direction) and the minutes until it leaves, four rows at a
time. The row on green is the one the watch follows: its times decide when
the walker is aboard and when to get off. The watch picks the one that
arrives first of those the walker can still catch at their speed
(`Ride.choose`). Below the rows stands where the chosen one goes and when it
is at the walker's stop. UP and DOWN choose another, which then stays
(`Ride.take`). The rows begin with the one that left last, then everything at the stop now,
then the later ones (`Ride.firstRow`), moved down only as far as it takes to
show the one followed and the one after it. "I'm on board" means what leaves now, also
while the watch follows a later one (`Ride.boarding`). A departure can be
chosen until a minute after its time; then it stays for ten minutes in grey
as "left 10:52" (`Ride.listed`). Without live times it is "due 10:52", and for
five minutes it counts as still to come on the map, in the list and for "I'm
on board" (`Ride.hasLeft`): on 31 December 2026 a tram due at 18:28 took the
walker at 18:30. A walker who comes down to the platform sees which one just went. The phone sends 20 departures at first, about two hours
of a metro line, and 20 more each time the walker scrolls within three of the
end (`NavController.askMoreDepartures`); the watch keeps 40. When the platform
of the followed departure changes, the watch buzzes and says "Now platform 7"; for Dutch trains the phone
reads the real platforms itself ([routing.md](routing.md#changed-platforms)). With
live times the rows move with the vehicles; a departure without them keeps
the timetable's. In Transitous, metro 52 had live times for the departures of
the next 20 minutes and not for later ones (17 December 2026), so asking
again near the departure matters.

The phone asks Transitous for the departures of every ride when the trip goes
to the watch, so they are there before the walker goes underground, and
again each time the watch asks ([protocol.md](protocol.md)). When that fails,
the list stays as it is and the watch asks again within a minute. With a
phone before 0.26 the list holds the planned vehicle alone.

Boarding is automatic. Without GPS it can come too early, when a vehicle
runs late: on 17 December 2026 the watch said to get off before the walker
had got on, on a ride of one stop, because only the planned times counted.
Three things now take a boarding back, and the timetable returns: a fix that
still finds the walker at the stop, a later live time for the vehicle, and
"Not on board" in START's menu, which goes on to the next departure. A fix
on the route 80 m or more before the stop does so too, for a walker whose GPS
dropped out in the street. "I got off" in the same menu ends the ride where
the times have it wrong the other way. Once GPS shows which vehicle left with
the walker, the watch follows that one (`Ride.chooseNearest`).

Without GPS the alerts count from the last place the vehicle was for certain
(`Guidance.shift`), not from the timetable alone. "I'm on board" in START's
menu says when it left, "We are at..." which stop it is at, and GPS above
ground does the same by itself; from then on every stop's time moves by the
same seconds, and the pages show those times. Each such stop also goes to the
phone, which learns how long the line really takes
([routing.md](routing.md#inside-stations)).

"Passed my stop" in the menu shows the next stop and what goes back from there, with
its platform and time, as the phone sent it before the walker went
underground. The page stays, also above ground, until the walker chooses
"I'm back at" the stop or "Walk from here", or GPS finds them back on the
route.

On board, UP and DOWN show the list of stops and scroll it; 15 s after the
last press the page returns to the next stop (`NavController.moveOnRide`).

**When it goes another way.** Trips seldom go to plan, so START shows a menu
until the last ride is over (`showRideMenu`):

- **I'm on board** starts the ride with the departure followed, also when the
  watch never saw the walker reach the stop. For two minutes a fix that says
  otherwise does not take it back.
- **I took another** lists what left in the last ten minutes or leaves in the
  next five, with line, platform, time and direction; on board it corrects a
  wrong guess. The next ride then follows from that vehicle's own arrival.
- **Other ways** asks the phone for the trips that leave from here now, lists
  up to five with their times, lines and first platform, and makes the chosen
  one the route. It needs the phone's connection; without an answer in 30 s
  the watch says so. It is there on foot and at a stop, not on board.

From the stop until the walker gets off, the watch never calls the walker
off route or past a turn, and asks for no reroute: a vehicle often runs
beside the line the planner drew. The phone answers a reroute on a walking
part with a new trip from the walker, leaving now, the one that arrives
first, which also covers a missed vehicle. The time left (the arrival
time above the map, and the data page) runs by the timetable to the end of
the last ride and then at
the walker's speed; the arc on the data page shows the part of the route
behind the walker, since the recording leaves out the rides. The walked
path leaves out the rides too.

### Inside stations

GPS does not reach a platform, so the watch shows the way through the station
as steps (`MapView.drawStation`, `Station.mc`): the entrance, stairs or lift
with the floor they lead to, a named passage, the platform with the part of
the train to board, or the exit. A page has one step: what to do, how far, what
comes after, and "leaves in 4 min · 3 min walk" for the departure followed, in the
warning colour with the next departure when the walk takes longer. UP and DOWN
move between the steps, and DOWN past the last one leaves for the departures or
the map. BACK goes round the map, the way through the station, the departures and
the data page; without GPS in a station it leaves out the map (`NavController.nextPage`). At the first stop the timetable
comes first; after a ride the way out or to the next platform comes by itself.
The metres count down with the walker's steps, 0.7 m each. On the way to a
tram or bus the last step says "To tram 26" with its stop, and every step
shows the next departures ("26 · 5, 11, 19 min"). After another train than
planned only a named passage and the exit stay (`StationWay.onlyPassage`),
for it may have stopped at another platform.

The steps come from the phone, which leaves out what the map does not know
for certain ([routing.md](routing.md#inside-stations)). When the train leaves
from another platform than planned, only that platform stays, since the
stairs led to the old one. The page says "stairs" for stairs and escalators
alike.

In a station the walker is *held* (`Guidance.held`): a stray fix there gives no
turn alert, no "off route" and no reroute. That ends when GPS has held for
10 s on the route, or 30 s anywhere.

**What the watch feels** (`Feel.mc`). From 300 m before a metro or train stop
until the walker is outside, the watch reads its step counter, air pressure and
accelerometer once a second (the accelerometer at 25 Hz). The steps count in
guidance, as above. From the pressure, about 12 Pa a metre, it notices a
floor climbed once the height holds still for 4 s. From the shaking it
notices a stop: 8 s of calm after at least 25 s of movement. Both are on
trial: they only go to the phone's `feel.log`, next to the stops by time and
by the walker's word, unless **Feel stops and floors (trial)** is on in the
phone's settings. Then a floor moves the page on, and a felt stop sets the
times when it is within 90 s of one stop and of no other; the watch taps
lightly for each. The method comes from research with phones in other
cities' metros, so nothing is known yet about a wrist in Amsterdam. `make
feel-log` compares them: trust it when the floors are right and at least 9 of
10 stops were felt.

## GPS

Until the first fix a ring turns round the screen's edge, a quarter of it
moving on each second (`MapView.drawGpsRing`), and the first fix buzzes once,
as the watch's own activities do. A watch fix expires after 10 s and a phone
fix after 20 s from measurement. On expiry the line under the clock says
"GPS lost", the walker turns grey and the ring turns again. The waiting
page goes back to "Finding GPS…". A stale position cannot start a reroute
or advance guidance on a new route. The next fix redraws at once.
`NavController.tick` runs every second and checks the phone link every
fifth tick.

GPS runs from the app's start until the app closes after the walk, also
while the recording is paused, as in the watch's own activities. The summary
page follows no fix, and GPS goes off there only when the page stays open
for 2 minutes (`GPS_SUMMARY_MS`). GPS starts before anything that can start
a recording, the stored route or one the phone sent while the app was
closed, as in the SDK's RecordSample. The app changes it through one place
(`NavController.applyGps`), at most once every 2 s (`GPS_SETTLE_MS`), and
not in the moment a recording ends: a change that comes sooner waits for a
later tick. On 13 December 2026 the end of a ride switched GPS off, on and off
within the same second, right after the recording was discarded. When the
app was opened ten minutes later, the FR255 sent no location event at all,
and the watch seemed to need a restart. A developer on Garmin's forum
reported a similar race on the fenix 7, where waiting 1 s between
switching off and on again helped.

On 19 December 2026 it happened again. A walk was saved, the summary page
switched GPS off, and the app closed 15 s later. When the app opened
2.5 minutes later for a ride, the FR255 sent no location event, the watch's
own position stayed "last known", and a restart of the location events did
not help; only a restart of the watch did. Both times the app had switched
its location events off twice at the end, once on the summary page and once
as it closed, while a start that worked that evening had closed with GPS
still on. Since 0.30 the app switches them off as it closes only when they
are on (`NavController.stop`).

That was not the cause: on 22 December 2026 it happened a third time. A ride
ended at 12:20:47, GPS went off once, two seconds later, and the app closed
at 12:21:02. At 12:47:57 the FR255 (firmware 29.52) sent no location event,
and the watch's own activity found no GPS either, so the watch's GPS itself
had stopped, not only the app's location events. After a restart of the
watch the first fix came in 15 s. What sets it off is not known. All three
times GPS had gone off on the summary page, seconds before the app closed,
but other walks ended the same way and the next start worked. As a trial the
app now leaves GPS on there and switches it off only as it closes, as the
SDK's RecordSample does. If GPS stops again after a log that ends in
"gps: off as the app stops", this was not the cause either. Garmin's acknowledged bug CIQQA-3357, where a
recording on the FR255, FR265 and FR955 leaves the watch's sensors on after
the app closes until the watch restarts, may be behind it.

The evening of 22 December it happened a fourth time, still with 0.38.2,
which has no trial: GPS was switched on at 18:39:31 in the open and sent no
event until 18:46:28, when a good fix came without a restart of the watch.
The app had restarted its location events at 18:40:31, 18:42:31 and
18:44:31, each time ending the search, and the fix came 3 s before the next
restart. So the log cannot tell a dead GPS from a slow one: this watch sends
no event while it searches.

Version 0.40 used the default satellite configuration and allowed only
one restart every 10 minutes. On 23 December 2026 both rides with that
version found GPS within 10 s. Events stopped after about 1.5 minutes and
50 s respectively and never resumed during the remaining 5 and 10 minutes.
Earlier versions also lost GPS mid-ride, including 0.38 at 20:51 and 21:18
on 21 December. The logs cannot isolate the effect of satellite choice.

The evening of 23 December, with 0.42, the watch's GPS stopped on both
rides again: from 18:46:59 to the end or nearly, 5 minutes later; and from
23:42:45 to 00:00:54 and 00:03:44 to the end. Each time a usable fix every
second gave way to silence, 4 to 14 minutes into the ride. The second ride's
first loss outlasted five restarts, with all systems and with GPS alone in
turn, and ended 157 s after the sixth, with GPS alone. The satellite data
was up to date (Settings, System, About: "Ephemeris: Current"), so that is
not the cause. Owners of the FR255 report the same with the watch's own
activities ([one of the
threads](https://forums.garmin.com/sports-fitness/running-multisport/f/forerunner-255-series/375069/19-18-forerunner-255-permanently-loosing-gps-during-bike-rides)).

### Recovering a watch fix

- **Keep the same satellites.** On the FR255, every start and retry requests
  GPS, GLONASS, Galileo and BeiDou on L1 and L5. If the device lacks that
  configuration, `NavController.gpsConfiguration` tries all systems on L1,
  then the system default. Loading a route never changes the selection.
- **Give a new loss a prompt retry.** After a usable fix, 30 s without a
  position restarts the location events. A continuous outage then gets
  one retry every 5 minutes, giving a slow search time to finish. Before
  the first usable fix the intervals are 60 s and 10 minutes. Each retry
  leaves at least 2 s between switching off and on. A poor but live fix
  keeps the search running. A cached position or an empty event cannot
  postpone a restart (`NavController.restartGpsIfQuiet`).
- **Confirm recovery.** Three consecutive usable or good fixes at most
  2.5 s apart reset the retry timer. Poor, cached or empty events interrupt
  the sequence. In a simulator replay, 11 good fixes ended 20 s after the
  previous restart. Version 0.44 waited another 280 s to retry after that
  second loss. The same replay now takes 30 s. The second loss on the
  overnight ride came long enough after the previous restart that both
  versions would retry after 30 s.
- **Warn during a ride too.** After 8 minutes since the last usable watch
  fix or the first start, if neither device has a fresh position, the watch
  buzzes once and says "No GPS" (`NavController.checkStuck`). Until 0.48 it
  said "Restart the watch", which is no advice for someone on the way.
  Phone setup and power warnings take priority. A fresh phone fix hides
  the warning. A usable watch fix clears it. The check skips pauses and
  public transport.
- **Use time since app start.** `NavController.millis` handles the watch
  timer turning negative after about 25 days of uptime. This matters for
  timers that use negative values for "never".

**`make gps-log`** reads GPS history from the phone. Since 0.43 the watch
sends `GpsTimeline` with the recording's summary
([protocol.md](protocol.md#the-walks-summary)). It records watch losses
even while the phone guides. The event count and quality at loss help
distinguish silence from callbacks without a usable fix. Each retry says
whether the receiver was silent or sent events without a position.
Switches to phone guidance include the age of the fix. The phone adds
its link state, SDK interruptions, backup requests, maximum queue and send
delays, rejected fixes, power restrictions and provider availability.
Each summary lists the watch build and the phone build that received it.
The existing backup requests carry the current loss count and cause, so
the phone can retain some evidence if the watch crashes before saving.

`Android/data/io.github.jsnjack.wristnav/files/gps.log` holds no locations,
names or raw messages and stays out of Android backup. The phone keeps up
to 90 days and 2 MiB. It checks age on first use, then daily on writes,
and when adding or viewing a recording. Size rotation frees a quarter of
the log at a time, keeping complete recordings. Recording start times in
UTC identify duplicates across time zones. The phone attempts to write
the details before `got`, including for a free ride without a track that
has no entry in History. Storage failures leave navigation working.

### The phone's GPS

After 15 s without a usable watch fix during a recording, the watch asks
the phone for its position (`NavController.checkPhoneGps`, `pos` in
[protocol.md](protocol.md#the-phones-position)). It keeps searching.
Requests stop during pauses, at a public transport stop (within 40 m)
and aboard the vehicle. If GPS disappears on the approach, the timetable
can appear up to 300 m away. Backup and warnings still work there.

"Phone GPS" means the phone now supplies the map, guidance, track and
reroutes. A fresh phone position stays in use until the watch confirms
recovery with three fixes ("Watch GPS is back"). If the phone is unavailable
or its fix expires, even a poor live watch fix can guide while the watch
keeps asking for help. If the phone expires during recovery, the newest
usable watch fix can take over immediately if it is newer and less than
10 seconds old. It keeps its original timestamp. A late phone position
cannot rewind a poor watch fix already used for guidance or distance.
After such a reply the watch gives the phone time to catch up, accepting
usable fixes immediately and poor ones again once the displayed point
is eight seconds old.

- **Delay.** The watch measures the age of each fix from the phone's
  timestamp in whole seconds. It advances both turn alerts by the distance
  travelled during that delay (`Guidance.lagSeconds`), even when the first
  alert uses the configured minimum distance. The track uses measurement
  time. The phone queues its newest position separately from its newest
  status, so a power warning cannot displace a waiting fix.
- **Distance:** Connect IQ cannot give the activity a position, so its own
  distance leaves the stretch out. The watch measures it by the positions
  and adds what the activity missed (`NavController.recordedMetres`) on its
  pages and in the summary for History. The activity in Garmin Connect
  keeps the gap.
- **The phone app must run, and Android must allow the position.** Android
  gives an app its position with the screen off only through a service
  (`NavigationService`, type location). A walk or ride started on the phone
  has one. For one started on the watch there are two cases:
  - **Phone GPS is set up** (Settings, "Phone GPS"): the phone takes over by
    itself. The watch is the app's companion device (`WatchCompanion`), so
    Android binds `WatchCompanionService` while the watch is connected. That
    starts the app, which only then listens to the watch, and lets it start
    the service from the background. The service gets the position because
    location is allowed "all the time".
  - **It is not, or Android refuses the service** (`Navigator.serviceRefused`):
    the watch buzzes and says "Phone app not open". Opening it once starts the
    service, and the phone can go back in the pocket.

  On 23 December 2026 the phone answered a free ride's request only after 2
  minutes, and then had to say that its app must be opened. Set-up asks for
  "Nearby devices" to find the watch by its address among the paired ones,
  since a connected watch does not advertise and a scan would miss it. The
  set-up has not been tried on the real phone yet (todo.md).
- **Power saving stops it.** With power saving on, Android keeps the GPS off
  while the screen is off, also for a foreground service, and no app can
  change that. Only rough positions from Wi-Fi and the mobile network come,
  about every 9 s, and those less accurate than 50 m are left out. On 24
  December 2026 a Samsung routine switched it on at midnight, during a ride,
  and the map stood still for 36 s. `PowerSaving` watches for it: the phone
  shows a card before and during a walk and says so in the notification, and
  the watch buzzes once and says "Phone saves power" while no position comes.
- **Battery:** the phone's GPS runs only while the watch asks. It stops when
  the watch says so, or 60 s after its last request (`nav.PhoneGps`).

## Battery

GPS uses most of the watch's power during a walk or ride. The app asks for
all satellite systems on both bands, L1 and L5, throughout the recording
(see [Recovering a watch fix](#recovering-a-watch-fix)).

Besides GPS, drawing the map is the app's main work, so it draws as little
as it can (`NavController.updatePosition`, `MapView`):

- A fix redraws the screen only when the map would move 1.5 px or turn 2°,
  or the guidance changed (the next turn, off route, "Past the turn", arrival,
  rerouting), or a toast is showing. On the route the map faces along it, so
  GPS course noise does not turn it. While the next turn lies beyond the top
  of the map (111 px ahead), a move must reach 3 px; standing still (under
  0.8 m/s), GPS wander must reach 4 m. At 1.1 px per metre a walker's map
  redraws about every second near a turn and every other second far from
  one, and standing at a traffic light costs no drawing. Near a turn the
  junction view zooms on each fix, which redraws too.
- While cycling straight on the route with watch GPS, the display can wait
  one more fix if the movement is under 6 px and the rounded turn distance
  stays the same. This applies only beyond 250 m and outside the first
  alert distance. The next fix draws immediately. If it never comes,
  the timer catches up the map. Every accepted fix still reaches guidance,
  recording and alert checks. Phone positions use the normal movement
  thresholds and switching sources redraws immediately.
- The data, arrival and free pages refresh their timers every second
  while recording, even when GPS is lost. Transit pages refresh when
  countdown text, departures, stop progress or other visible state changes.
  Each frame reads the activity at most once and uses the same estimate
  for arrival time and remaining minutes.
- Each drawing reads only what can be on the screen: the grid box around the
  visible map between the clock strip and the turn panel.
  Route and track segments wholly beyond one side of it are skipped, and
  where the route lies more than 100 m beyond the box, `drawRoute` skips ahead along it to the first
  point that may be on it, so a 10 km route costs about as much to draw as a
  short one. Streets come from a lookup by area with a limit per frame
  ([streets.md](streets.md)), because a call that runs too long closes the
  app.
- The waiting page redraws once when GPS becomes ready. While GPS searches
  or is lost, only the map, waiting and free pages animate a GPS ring.
- A street chunk redraws the map only when visible. The data and free pages
  still repaint every second while recording. A pending routine request
  covers both a fix and timer tick in that second. Controls, guidance events,
  source changes and warnings can request an immediate update. The watch
  reuses clock and ETA text while the displayed minutes and clock format
  match, the turn layout while the name and displayed distance match, and
  the free page's fitted bottom line while its text matches. Each frame
  repaints the whole page, including after menus and theme changes. A frame reads the phone link from the last 5-second check
  instead of asking the system.

The phone reads its position for planning and for GPS backup when the
watch requests it. It retries failed street downloads after 15 s, 30 s,
60 s and so on up to 5 minutes while the walk lasts.

### Measuring a walk

Open a journey in **History** to see each recording's watch battery
readings and GPS coverage. The gauge covers the whole watch from recording
start through finish, including pauses. It excludes any earlier time waiting
for GPS. Wristnav samples it at both ends and on the existing minute check.
A detected charge, rising gauge or missing reading suppresses the estimate.
At least 30 minutes and two percentage points of drain are needed for a
rate. Compare several similar rides with the same page, GPS mode, zoom
and backlight use. A single short ride can hide a change between gauge steps.

**Show recording diagnostics** opens local events for just that recording.
Before its first usable fix the watch counts acquisition separately. After
that, 10 seconds without a usable watch position starts a loss, even if a
poor fix or phone position still guides. One usable fix ends the measured
loss. Stable recovery takes three usable fixes at most 2.5 seconds apart.
Phone time counts only fresh phone positions in use. Time without a fresh
position includes the initial wait. Neither total includes manual pauses
or phases of transit that need no position. Totals survive event truncation.
The phone also shows callbacks, the longest tick delay and time spent
drawing each page. Times on the simulator do not predict hardware drain.

Both apps log what a test walk or ride needs to measure the cost of GPS,
drawing and the watch link, and the delays the walker waits through. No
line holds a position.

On the watch (`WRISTNAV.TXT`, [simulator.md](simulator.md#crashes-on-the-watch)),
every minute:

- `alive: 60 gps, accuracy 4/4, 60 fixes 22 redrew, 25 frames 41/120 ms,
  382 KB, 87.5%`: the GPS events; the accuracy of the last one and the one
  the watch itself reports; how many fixes redrew the screen; the average
  and the longest time `MapView.onUpdate` took on the watch itself, where
  simulator timings mean nothing; free memory; and the battery level, to
  measure battery use per hour. "gps off", "no fix", "phone
  gps" and "not recording" show only when true.

A route that answers a reroute request says `…, 6 s after the reroute request`.

On the phone (`make phone-log`, or `make logs` to follow it live):

- `find: …`, `plan: …`, `streets: …`: the steps from a share or search to
  the preview, with seconds since the search began, the router and its
  time, and the street set's size.
- `times: cycle estimate after 0.2 s`: how long the route, the trips and the
  estimate for the mode switch took, counted from the phone's position on;
  `find: phone position known after …` says how long that took.
- `send: walk started`, then `watch: route 12 delivered 3.1 s after the walk
  started` and `watch: street set 13 complete …`; the same after `reroute:
  asked by the watch`, which shows how long a reroute takes with the screen
  off.
- `link: queued deps of route 414 ride 1, 8 from 18:28:00 to 19:03:00, 2
  waiting, route 414 on its way, CONNECTED`, then `link: sending …`: when a
  message was ready and when its turn came. `interrupted`, `failed` and `gave
  up` say why one did not arrive.
- `watch says: departures of route 414 ride 1 from 18:28:00`: each message
  from the watch.
- `departures: 20 for ride 1, 6 live, in 0.8 s: 18:28 timetable, 18:31 live,
  …`: what the phone knew of each departure.
- `plan: trip 2 of 5, recommended: …`, `plan: chose trip 1, …`: every trip
  offered with its legs, and the one taken (`TripLog`). `router: VALHALLA,
  WALK, 1204 m, 903 s by its own time, after 640 ms`: each router that
  answered or failed, also for the mode switch.
- `send: route 414, TRANSIT, …, SessionConfig(…)` and `settings: …`: the
  numbers that decide when the watch alerts.
- `ride 1: got on, 130 s after the expected 18:28:00, timetable`: how the
  vehicle kept to its time, at each stop the watch reports.
- `reroute: asked by the watch, 45 m from the route, 1204 m long`.
- `watch: walk 18:27:38 to 18:45:30, 0.50 km in 6.7 min, 4.5 km/h, …`: the
  recording against the last route, to judge the estimate.
- `tap: …`, `state: …`: what the walker chose on the phone and what it showed,
  with the phone's battery.
- `position: …`, `phone gps: fix, fused, accuracy 6 m, 0 s old`: how good the
  phone's position was, never where.
- `http: GET api.transitous.org answered 200, 48.2 KB after 0.8 s`: each
  request, by its server; the address can hold a position.
- `app: start …`, `app: ended before at …, killed by Android`, `crash: …`,
  `service: …`, `phone: screen off`, `phone: power saving …`: what Android did
  to the app.
- `link: streets 13 chunk 2 of 7, 3.2 KB, delivered in 2.4 s after 0.3 s in
  the queue`: one line for each message the watch received. Routes and the
  last, shorter chunk of a set differ in size, so these times give both the
  cost of each message and the cost of each KB.

`AppLog` writes every line to Android's log and to
`Android/data/io.github.jsnjack.wristnav/files/phone.log`. Android shares its
log among all apps, and lost the ride of 31 December 2026 within a day. At
8 MiB the file becomes `phone.log.1` and replaces the one before, so the two
hold at most 16 MiB. They name no place, street, line or stop, and stay out of
Android's backup. `make phone-log` sorts the lines by time, for some come later:

- Level `F`: the watch's own log, which it sends after the trip.
- Level `P`: positions, never in Android's log: each route's points and its turns by the numbers of
  the watch's `alert:` lines, where a reroute began, the phone's fixes, and the
  way walked with the time of each point. So an alert can be placed on the
  map.

## The session on the phone (`NavigationSession.kt`)

| Phase | Entered by | Leaves to |
|-------|-----------|-----------|
| IDLE | start, Stop, Done, a failed plan | PLANNING |
| PLANNING | a chosen or shared place | PREVIEW, TRIPS, or IDLE with a problem |
| TRIPS | public transport trips found (`planTrips`) | PREVIEW (a trip chosen), IDLE (Cancel) |
| PREVIEW | a route found or a trip chosen; streets start downloading | NAVIGATING (Send to watch), TRIPS (All trips) or IDLE (Cancel) |
| NAVIGATING | Send to watch: route, streets when ready, open the watch app | ARRIVED, IDLE |
| ARRIVED | `arrived` from the watch; the walk's numbers join once it ends there | IDLE (Done) |
| FREE | **Free ride** on the start panel (`startFree`): `free`, open the watch app | IDLE (Stop, or the ride ended on the watch), PLANNING (a new place) |

- **Plan:** the phone's position is the start (`PhoneLocation`, 20 s at most).
  For a share, a link, coordinates or a tapped point, the phone asks for it
  as the search starts, so the fix comes while the link resolves and the
  place is found, not after (`Navigator.startFix`). A typed search that
  shows suggestions asks only once a place is chosen.
  The route's first point becomes the grid origin for the whole walk.
- **Send:** the route goes first, so guidance starts while the streets are
  still downloading. `openApplication` asks the watch to open the app; the
  watch shows a prompt when it is closed. When no hello has come 60 s after
  Send, the phone asks once more (`NavigationSession.send`): on 19 December
  2026 the walker missed the prompt and rode two minutes without the app.
  While the app runs, Connect IQ shows no prompt.
- **Reroute:** the phone routes from the watch's position, with its heading so
  the route prefers to continue ahead. One reroute runs at a time; requests that
  arrive meanwhile are dropped, and the watch asks again after 20 s, waiting
  longer while no route comes (`rerouteWait`). When the
  new route leaves the street corridor (any point more than radius − 40 m from
  the old route), new streets are downloaded and sent with a new `sid`.
- **Streets:** the download retries after 15 s, 30 s, 60 s … up to 5 minutes
  while the walk lasts (`retryDelay`).
- **Stop:** from the phone it sends `stop` to the watch; from the watch it
  just ends the session. The watch then pauses its recording, buzzes and shows
  the menu, so the walker resumes, ends or saves it there; nothing is
  thrown away. In FREE it does the same for the free ride of that id. A
  watch out of reach hears it again with its next hello (`repeatStop`). A new
  plan during a walk sends the plain `stop`, and the recording carries on into
  the new walk.
- **Free ride:** `free` goes to the watch at once and again with each
  hello until the watch's first `here` shows the ride runs, and the phone
  asks the watch to open the app, a second time after 60 s without a hello.
  The phone answers `here` in every phase, one at a time; of requests that
  come meanwhile only the latest is answered next (`NavigationSession.answer`).
  The answer's tiles come through the disk cache, and the last 12 tiles stay
  read in memory. The log says what an answer held ("a street, an area,
  0 landmarks"), never a name or a tile, which tell where the rider
  is.
- **History:** the session tells `HistoryLog` each walk sent, each new route
  and its reason, the arrival and a stop on the phone, by route id. A
  summary from the watch, in `stop` or in a hello, goes to History in every
  phase; in ARRIVED, when it names the current route, the panel shows its
  numbers (`NavState.ended`).

`NavigationService` is a foreground service of the types `connectedDevice` and
`location` that lives as long as the NAVIGATING or FREE phase, or while the
watch uses the phone's GPS (in FREE its
notification says "Recording on your watch · naming streets and places",
with Stop only). It keeps Android from stopping
the app with the screen off, and its notification shows "Rerouted N× · new
route X" with Stop and Reroute now. X is the length of the latest route as
planned, not what is left: the phone does not follow the walk. Positions come
from the watch, except in "The phone's GPS". If Android still kills the app, the watch keeps guiding on its
last route and reroute requests go unanswered until the app is opened again.

## The phone screen (`ui/MainScreen.kt`)

The phone shows one screen: a full-screen map (`RouteMap`, MapLibre with
OpenFreeMap's Liberty style, or its dark style when the phone is in dark
mode), a search bar floating at the top, and a panel at the bottom whose
content follows the phase:

| Phase | The panel shows |
|-------|-----------------|
| IDLE | "Where are you going?", the favourites as chips (a tap plans the way there; a long press offers Change and Remove), then "Add home" and "Add work" while those are not saved, the Walk/Cycle/Public transport switch (each mode's icon over its name), the tip (search, tap the map or share), **Saved routes** with their names once there are any, **Free ride** (**Free walk** outside cycle mode), **History** with the last walk, ride or trip (its mode's icon, destination and distance), and the watch when it needs attention |
| IDLE after a plan failed | the place, where the route starts, the switch and the problem, so another start or mode plans again |
| PLANNING | the place, where the route starts ("From: My location"; see "A start of your own"), the switch, with the time by each mode beside its icon as it comes in ("…" until then, "–" for none; [routing.md](routing.md#the-time-by-each-mode)), also in the phases below that have the switch, and "Finding a route…" (or "Finding trips…") with a spinner |
| TRIPS | the place; where the trips start, with **Save route**; the switch; **Leave now** (or Depart at, Arrive by: today or tomorrow) and **Options** (preferred modes, Best route, Fewer transfers or Less walking, Wheelchair accessible); up to five trips with their times, length, legs as chips (walk 9 min › 52 › walk 11 min, each line in its colour) and where the first ride leaves, the recommended one outlined and marked **Recommended** ([routing.md](routing.md)); **Earlier** and **Later**; "Public transport by Transitous", linked to its sources |
| PREVIEW of a trip | **All trips**, the trip's times and length as its title, and under a line its steps as a timetable (`TripSteps`): the times in a column, each ride a line in its colour from the stop and platform to get on to the stop to get off, with the vehicle and the number of stops, the walks between, and the destination; a long trip's steps scroll; a failed street download, the watch when it needs attention, **Send trip to watch** |
| PREVIEW | the place; where the route starts, with **Save route**; the switch; distance, time (at the walker's own average from History, or else 4.5 km/h walking and 15 km/h cycling; on foot the server's time where longer) and turns; a failed street download; the watch when it needs attention; **Send walk to watch** (**Send ride to watch** for a bike), so the last tap names the mode the watch records |
| NAVIGATING | "On your watch"; on the way to a chosen start, that start, "Then to" the destination and **Skip the start**; the route's distance and time (the new route's after a reroute), a failed street download, what reached the watch ("The route is on the watch. Sending the map…" with a bar for the street chunks, `NavState.delivery`), a failed reroute, the watch when it needs attention, **Reroute now** and **Stop** |
| FREE | "On your watch", "Free ride" or "Free walk", what the phone does for it, the watch when it needs attention, and **Stop** |
| ARRIVED | "You have arrived" and **Done**; once the walk ends on the watch, also its distance, avg pace (avg speed for a ride), total time and moving time (not for a trip), with **History** beside **Done**; a ride at a walking speed adds "4.5 km/h is a walking speed" and **Change to walk**, a walk at a running pace "9.0 km/h is a running pace" and **Change to run** (see History) |

### A start of your own

A route starts where the phone is. "From: My location" under the place
changes that: a tap opens the search with "Search for a start", whose first
rows are **My location** and **Choose on the map** (the next tap there is the
start), then the favourites and recent destinations. The place chosen plans
the same destination again from there (`Navigator.startFrom`,
`NavState.from`), as do a new mode and new public transport options. A new
destination starts at the phone again. A chosen start needs no position, so
it also works with location off, and after "Too far" for a walk in another
town. The map marks it with a ring in the route's colour and leaves the
walker's dot out of the view, which may be far away. A GPX track starts where
it is drawn and has no such row.

A walker away from that start would be off route within seconds, and the
reroute would lead straight to the destination, so Send to watch first asks
for the phone's position (`Navigator.sendToWatch`). Within 50 m of the start,
or without a position, the route goes as it is. Otherwise the phone says
"You are 1.2 km from Dam" and offers:

- **Go to the start first** (`NavigationSession.sendFrom`): the watch gets a
  route to the start, walked also for a public transport trip, and the phone
  keeps the planned route (`NavState.next`, dashed on the map). When the watch
  says it arrived there, or at **Skip the start**, the planned route follows
  (`startNext`). Until then a reroute leads to the start. Both routes use one
  grid, so the watch keeps its track, and one recording covers both.
- **Go straight to the destination**: a new route from here, sent at once.
  By public transport the trips from here are listed instead.

When no way is found the plan stays, with the problem. The two routes are
not joined into one, as a GPX track's lead-in is: the watch matches a position
to the nearest segment without looking at the direction, so where the way to
the start and the route from it share a street, as on a walk that ends at
home, it would jump past the start.

### Saved routes

**Save route** keeps the start, the destination and the mode
(`SavedRoute`, [sharing.md](sharing.md)); **Saved** takes it back. Opening
one from **Saved routes** plans it afresh in its mode, so the way can differ
from last time, and public transport lists the trips of that moment with the
options set then. A route saved from "My location" starts where the phone is
when it is opened. ⋮ on a saved route holds **Rename** and **Remove**.

### The map and the search

The map shows the walker (blue dot), the route (magenta, as on the watch;
blue for a bike, History's cycling colour, so a route planned for the wrong
mode shows before it is sent) and the destination pin in the route's colour, and fits the route between the search bar and the panel.
Once the walk ended on the watch, the arrival's map shows the whole way
walked (light blue, as in History) from the watch's summary instead of the
route, which after a reroute starts where the walker left the old one
(`MainUi.mapModel`).
Typing in the search bar lists suggestions under it (`Navigator.suggest`,
[sharing.md](sharing.md)); Enter picks the first. BACK closes the suggestions,
then cancels a preview. The search bar's ⋮ menu holds **Import GPX track**
and **Settings**; History opens from its row on the start panel (a clock
icon in a search bar reads as recent searches) and from the arrival card.

The place's card in TRIPS and both PREVIEWs has a star before its close
button, to save the place as a favourite ([sharing.md](sharing.md),
"Favourites and recent destinations"); a GPX track has none.

The panel says only what the walker can act on. A connected watch takes no
room: a watch out of reach is one grey line, and Garmin Connect missing or
too old, no paired watch or an SDK error is a red card. The streets are named
only when their download failed (the watch then shows the route alone until
a retry); which server planned the route is in the log, not on the screen.

A tap or a long press on the map picks that point as the destination, except
during a walk; while the keyboard is open a tap only closes it. A pin appears
at once, Photon names the point after what is there (`Navigator.pick`,
[sharing.md](sharing.md)), and the route is planned as for a search.

A place shared or a GPX track opened during a walk asks first, "Start a
new walk?" (`Navigator.open`, `heldShare`): "Go there" stops the walk on the watch and
plans the new place on the old walk's grid, when the new route fits in it
(`NavigationSession.endForReplacement`), so the watch carries its track on
into the new walk; "Keep going", BACK or a tap outside drops the share. A
recording is not touched either way: it runs until the walker stops it. A
share that waits while the walk ends is planned at once. Planning always ends
a walk in progress on the watch too (`NavigationSession.plan` sends `stop`):
the phone answers hello and reroute requests only while NAVIGATING, so a
watch left guiding on its own would get no reroutes.

The Walk/Cycle/Public transport switch is kept in Settings and used for
every new route. A change while a route is planning, on preview or the trips
are listed, or after a plan failed, plans the same place again for the new
mode (`Navigator.setMode`); a walk on the watch keeps its mode, and its
reroutes use it too. The public transport options are kept in Settings
too, except the time, which goes back to "Leave now" when the app starts;
a change plans the trips again (`Navigator.setTransitOptions`). On a trip
the map draws each ride in its line's colour over the route. A GPX track
is walked, also when Public transport is chosen.

`make phone-screenshots` renders every state into `bin/phone-shots` with
Robolectric and Roborazzi (`screenshots/ScreenshotTest.kt`). MapLibre's
renderer is a native library that does not load on the JVM, so the map in
those images is a picture. `make phone-maps` makes the pictures: each
screenshot saves the map views on screen (RouteMap's model and colours, the
padding the search bar and the sheet cover, light or dark) to
`bin/phone-maps/<view>.json`, named by a hash of the view;
`scripts/phone-maps.mjs` draws each with MapLibre GL JS, OpenFreeMap's
styles and a copy of RouteMap's layers and camera in headless Chrome (Node 22
and the network needed); and the tests draw `<view>.png`. A view without a
picture gets a drawn stand-in map. A change to RouteMap's layers or camera
belongs in the script too, and then `bin/phone-maps` is deleted so every
view is drawn again.

## History (`history/`, `ui/HistoryUi.kt`)

History keeps every walk, ride and public transport trip sent to the watch:
one JSON file per journey in the app's private storage (`FileJourneyStore`),
with routes and the way walked as encoded polylines. It is never logged;
Android's Google backup copies `files/history/` and the saved places
(`res/xml/data_extraction_rules.xml`, README "Backup"), and the GPX button
shares one journey's way walked only when the walker picks an app for it.
Walks from before 0.19 are not in it: the watch never reported them.

The settings, and with them the route id counter, are not backed up: a
restored counter could repeat ids an old watch still holds. After a restore
or a reinstall the counter would begin at 1 again, so the Navigator moves it
past the highest route id in History (`Settings.continueIdsAfter`), and a
summary joins only a journey sent within the 7 days before its recording
began (`HistoryBook.RECORDING_REACH`), for ids that repeat anyway once the
counter wraps.

A journey begins at Send to watch (`HistoryBook.sent`) with the destination,
the route as planned and its rides, and the router. Reroutes, the arrival and
Stop on the phone are added by route id. When the walk ends on the watch, its
summary names every route the recording followed
([protocol.md](protocol.md#the-walks-summary)), so the phone finds the
journey in any phase, even days later. Journeys the same recording followed,
as when a place shared during a walk replaced it, become one, to the last
destination ("New destination" in its timeline). The way to a chosen start
and the route from there join the same way; arriving at the start is no
arrival (`HistoryBook.ARRIVAL_SLACK`), though the watch reports it. A second recording of the
same journey, after the watch app restarted, adds up; a summary sent twice
counts once, by the time its recording began (`Recorded.recordings`), also
for a free ride, which names no route. Up to 0.38.1 each resent summary of a
free ride made another journey; reading History removes those copies, keeping
the first (`HistoryBook.dropCopies`). A recording the phone has no journey for (its data cleared)
gets one of its own, named after the watch's destination, when it has a
track.

Since 0.26 the summary also names the rides on public transport the watch
followed (`RideTaken`): the line and its direction, the stops, the platform
and the times. A missed vehicle or a reroute can make them differ from the
plan. The journey's page lists them in its timeline and the list shows their
lines; a trip without them, such as one from before 0.26, shows the planned
lines in the list (`Journey.lines`). Without GPS the times are those of the
followed departure.

Since 0.20 the way walked comes with the time each point was reached
(`trkt`, [protocol.md](protocol.md#the-walks-summary)), kept with the
journey as `walkedAt`. The watch keeps a point only 8 m from the one before,
so a stop, paused or standing, shows as a stretch between two points much
slower than the walk's usual speed (`Stops`): below 40% of the median speed
over its stretches. Slow stretches in a row are one stop, which counts when
it took a minute longer than its distance takes at the usual speed, and only
with moving before and after it, so waiting for GPS at the start and
standing at the end are no stops. Walks from before 0.20 have no times and
show no stops.

A walk or ride shows two times on its page and the arrival card: the total, from its start to its end on the
watch, and the time moving (`Stops.movingSeconds`), which leaves out every
wait, also at traffic lights, at the door and at the end: a slow stretch
counts only the time its distance takes at the usual speed. A wait shorter
than about one and a half times what its stretch usually takes (5 to 10 s by
bike, 20 s on foot) cannot be told from slow riding and counts as moving. A
public transport trip and a walk from before 0.20 show the total alone. The
averages, History's totals and the estimates keep to the watch's timer, which
leaves out pauses but not waits.

The times split into walking, cycling and public transport: a walk's timer
is walking, a ride's is cycling (also a walk the watch recorded as a ride),
and a public transport trip counts its walks as walking and the time aboard
as public transport (`Totals`). A walk sent as a ride, or the other way
round, is corrected on its page (`HistoryBook.changeMode`), which sets the
mode and the watch's ride flag together. A ride slower than 8 km/h on the
timer over 5 minutes or more (`Journey.slowForARide`: a city ride averages
12–20 km/h with its stops, a walk 4–6) was most likely a walk: its page and
the arrival card say "4.5 km/h is a walking speed" with **Change to walk**.

Since 0.38 a walk can be a run. A walk at 7.5 km/h or more while moving,
over 5 minutes or more (`Journey.fastForAWalk`: a brisk walk is 6 km/h, an
easy run 8 to 10), says "9.0 km/h is a running pace" with **Change to run**
on its page and the arrival card (`HistoryBook.changeRun`). A run keeps the
walk's mode: its time counts as walking in the totals and the heatmap, and
it shows a runner instead of a walker. It teaches no walking speed
(`Estimate.sample`). ⋮ on a run's page holds **Change to walk** to undo it.
Garmin cannot change a recording's sport once it started, so a walk saved to
Garmin stays a walk there, and the change asks first, as Change to ride
does.

The totals cover the calendar week (from
the locale's first day), month or year, and compare with the same days of
the one before (last week from its first day up to today's weekday).

History shows a heatmap of the period's ways, as Beeline draws its rides
(`Heatmap`): each part of a way walked is a faint line, green on foot and
blue by bike (also a walk the watch recorded as a ride), and each ride on
public transport an orange one along the plan (brown on the light theme until
0.49, too close to the walking green for red-blind eyes), which the watch does not
record; where lines overlap the street turns solid. In the light theme it
lies on OpenFreeMap's grey Positron map, so the colours stand out against
coloured roads and blue water. Only what the watch recorded counts, so a
journey sent and never walked draws nothing. The map
opens on the journeys whose middle is within 25 km of the usual middle
(`Heatmap.FOCUS_METRES`), so a walk on holiday does not zoom it out to half
a continent. The mode filter applies to the heatmap and the list.

Until 0.49 the page began with the heatmap and totals of all time and
listed every journey ever below. A period at a time keeps the current week in
front and the list short, so it needs no pages.

Since 0.34 each journey in the list shows its way over a sketch of the map
around it (`Sketch`, `ui/Sketches.kt`): water, parks (with grass and woods)
and streets by size, from the same OpenFreeMap tiles as the streets for the
watch ([streets.md](streets.md#historys-sketches)), in muted colours so the
way stands out. The way has an edge in the background's colour, a hollow dot
where it set off and a full one where it ended; a ride on public transport
is dashed in its line's colour. The square fits the way with 8 dp to spare
and is at least 150 m across. Each sketch is drawn once per theme and kept
as a PNG file in the app's cache (`TileSketches`, the newest 400), named by
a hash, so the file names do not say where. While it loads the square stays
plain; when its tiles cannot be had, as offline, the square and the way take
the mode's colour, and the list tries again the next time it shows the
journey.

A journey's page charts its speed over time (`Speeds`): about 60 slices of
at least 15 s from the first point to the last, each the metres covered in
it at an even speed from one point to the next, smoothed over three slices.
A stop shows as a dip to about 0 km/h, and a slice the watch saw less than
half of, as aboard public transport, is a gap. A dashed line marks the
speed the phone's time for the route assumed: its length over its time.
The chart reads like a graph: lines at round speeds labelled on the left
(0, 2, 4, 6, 8 for a walk; 0, 10, 20, 30 for a ride; `Speeds.scale`), and
the clock time under it every 1, 2, 5, 10, 15 or 30 minutes, at most five
(`Speeds.timeTicks`). Its corner shows the top speed ("max 6.8 km/h"); a
tap or a sideways drag on the chart marks a moment with a line and a dot
and shows its time and speed instead ("17:35 · 6.3 km/h"). A drag up or
down still scrolls the page.

Since 0.22 a journey keeps the phone's time for the route at Send to watch
(`Journey.plannedSeconds`, from `WalkRoute.timedFor`). The timeline's
arrival then says when that time put the arrival ("Arrived · estimated
16:45"), counted from when the walker set off (`Stops.setOff`: the first
stretch at a moving speed, after any wait for GPS or at the door), or from
a new destination sent on the way. A public transport trip shows none: its
timetable decides. When a walk ends, the phone also logs the two
(`Estimate`, `make logs`), lengths and times only, to tune the speeds that
time a walk and a ride ([routing.md](routing.md)):

```
estimate: mode=walk ride=false track=false provider=brouter planned=970m estimate=776s walked=1050m timer=840s setOff=35 arrived=805 late=29 stops=240s reroutes=1
```

`setOff` is the seconds from the recording's start to setting off,
`arrived` the seconds from setting off to the arrival, and `late` the
seconds after the estimated arrival (negative when early); `-` where the
watch saw no arrival or sent no times.

⋮ › **Rename** gives a journey its own name (`Journey.title`), which History,
Go there, Same way and GPX then use instead of the destination's; a blank
name, or the destination's, gives that back.

Since 0.38 a free ride or walk, which has no destination, is named by where
it went (`FreeNames`) once History has it: "Home → Work", "To Work", "From
Home", "Loop from Home" when it ends within 150 m of its start, or "In
Centrum" when both ends are in one area. An end within 150 m of a favourite
takes its name (Home and Work by their word), else of a recent destination
or the end of a saved route, else the area the map tiles name there
(`Surroundings`, as for the watch's free ride). The name is a `title`,
so Rename changes it; Go there names the free ride's end by the saved
place there instead, since the name tells the way. Free journeys from before 0.38, and any whose area
the tiles could not give then, are named when the app starts, up to 20 at
a time. Without a name History shows "Free ride" or "Free walk".

| Screen | Shows |
|--------|-------|
| History | **Week**, **Month**, **Year** or **All**, the current week first, with arrows to the ones before and after (`Totals.of`); everything on the page follows it. The stats: activities, km and time; bars stacked in the three colours (a day each for a week or month, a month for a year, a year for all; today's label in the accent colour); the time walking (with km), cycling (with km) and on public transport; and the period before when it had any: the same days while the period still runs, else all of it. All ends with the speeds that time new walks and rides and how many journeys taught them ("Estimates: walking 4.5 km/h · cycling 18.6 km/h from 5 rides"; see "Your own speed"). Then **Activities**: chips Walk, Cycle, Public transport (one chosen filters the map and the list; tapped again, all show); the heatmap of the period's ways (a tap shows it full screen, where it pans and zooms; BACK returns); then its journeys, newest first, by month with the month's km for a year or all: the way walked over a sketch of the map around it (the planned route until the watch reports; rides dashed; without the tiles, the way on the mode's colour), its name, mode, day and time, distance and moving time (total time where there is none, as for a trip). A period without any offers the last one before it, as on a Monday morning. ⋮ holds **Delete all**, which asks first |
| A journey | The map: the route as planned (magenta, dashed), the way walked (blue), its rides, a red ring where the walker left the route, and an amber dot where they stopped. On the page the map takes no gestures, so a drag scrolls the page; a tap shows it full screen, where it pans and zooms, and BACK returns. Then the day and times; for a trip, a bar of its time walking against its time aboard, with both times; then distance (against the plan, except for a trip), total time, moving time (not for a trip: its split shows its time on foot), avg pace or avg speed, elevation gain, avg and max heart rate, and reroutes when there were any; for a ride at a walking speed, "4.5 km/h is a walking speed" and **Change to walk**, for a walk at a running pace "9.0 km/h is a running pace" and **Change to run**; **Speed**, the chart on a scale of round speeds and clock times, with the estimate's speed dashed and the top speed in its corner, or the time and speed of a moment tapped or dragged to; the timeline (sent, new destinations, "Stopped for 4 min" for each stop, arrival with its estimate, and how the walk ended; reroutes show only on the map and in the numbers); **Go there** (plans from here to the destination), **Same way** (plans the way walked as a track; not for a trip) and **GPX** (shares the way walked). ⋮ holds **Rename**, for a walk **Change to run** (**Change to walk** for a run), **Change to walk** (**Change to ride** for a walk; not for a trip), for a walk sent as a ride or the other way round, which moves its time to walking or cycling and asks first only when it was saved to Garmin, since Garmin Connect keeps its own copy; and **Delete**, which asks first and notes that Garmin Connect keeps what was saved there |

During a walk Go there and Same way wait like a share: the phone asks
whether the new walk replaces the current one.

### Your own speed

Since 0.24 the phone times new walks and rides at the walker's own average
speed from History (`Estimate.speeds`), instead of 4.5 km/h on foot and
15 km/h by bike, and the watch starts its time left there too. Each journey
that arrived where it was sent gives one speed (`Estimate.sample`): the
planned route's length over the time from setting off to the arrival, stops
included, as the phone's time for a route counts them (without times, before
0.20, from the recording's start). A journey does not count when it is a
public transport trip, did not arrive, got a new destination on the way,
took less than 5 minutes, is a ride at a walking speed, which may have
been a walk, or is a run. A walk the watch recorded as a ride counts as a ride.

Walks and rides count separately. Of the latest 20 of each, those more
than a quarter slower or faster than the median one are left out as outliers: a
stop for coffee, a wait for a ferry, a ride sent as a walk. The speed is the
rest's total length over their total time, so a long journey counts for
more. With fewer than 3 left, the mode's own speed stays; the result stays
between half and twice it. A trip's walks are timed by its timetable, but
the watch starts their time left at the walking speed.

All time shows the speeds and how many journeys taught them ("Estimates:
walking 4.5 km/h · cycling 18.6 km/h from 5 rides"), and the phone logs them
when they change, lengths and times only:

```
speeds: walk=4.50km/h walks=0 walkOutliers=0 ride=18.56km/h rides=5 rideOutliers=0
```

A journey keeps the time it was sent with (`Journey.plannedSeconds`), so its
estimated arrival in History does not change when the speeds do.
