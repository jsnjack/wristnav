import Toybox.Lang;
import Toybox.Math;

//! What changed on a position update, for the controller to act on.
module GuidanceEvent {
    enum {
        NONE = 0,
        TURN_SOON = 1,
        TURN_NOW = 2,
        OFF_ROUTE = 3,
        BACK_ON_ROUTE = 4,
        ARRIVED = 5,
        MISSED_TURN = 6,
        //! Public transport: the vehicle left the stop before the walker's.
        NEXT_STOP_OFF = 7,
        //! Public transport: get off now.
        GET_OFF = 8,
        //! Public transport: the vehicle left with the walker on it.
        BOARDED = 9,
        //! Public transport: the ride is over, or did not happen after all.
        RIDE_ENDED = 10,
        //! Public transport: at the stop, or on the way down to it.
        AT_STOP = 11,
        //! Public transport: the walker is not on board after all.
        NOT_ABOARD = 12
    }
}

//! Where the walker is on a ride on public transport (Guidance.ridePhase).
module RidePhase {
    enum {
        //! Walking, or no ride on the route.
        NONE = 0,
        //! At the stop, or on the way down to it without GPS.
        WAITING = 1,
        ABOARD = 2,
        //! The next stop is the walker's.
        NEXT_OFF = 3,
        GET_OFF = 4
    }
}

//! Follows the walker along a route: progress, turn alerts, leaving and
//! rejoining the route, and arrival (docs/navigation.md).
class Guidance {
    //! At the turn: the second vibration fires this close to it, about 9 s
    //! ahead on foot and 5 s ahead on a bike at 25 km/h.
    const TURN_NOW_METRES = 12.0f;
    const RIDE_TURN_NOW_METRES = 35.0f;
    //! The walk or ride ends this close to the destination.
    const ARRIVE_METRES = 20.0f;
    const RIDE_ARRIVE_METRES = 30.0f;
    //! A turn counts as passed once the walker is this far beyond it.
    const PASSED_METRES = 2.0f;
    //! Segments searched behind and ahead of the last match on each fix.
    const LOOK_BACK = 3;
    const LOOK_AHEAD = 40;
    //! The scan of the rest of the route jumps ahead from a point at least
    //! this much farther from the walker than the off-route distance.
    const SKIP_METRES = 50.0f;
    //! The first alert comes at least this many seconds of travel before the
    //! turn, never later than alertMetres, as in OsmAnd: 153 m at 25 km/h.
    const ALERT_SECONDS = 22.0f;
    //! Faster than this (43 km/h) a GPS speed is taken for a glitch.
    const MAX_SPEED = 12.0f;
    //! A first alert this close in time to the turn-now alert is skipped, so
    //! two alerts never run together (at a turn just after another one).
    const ALERT_GAP_SECONDS = 5.0f;
    //! The banner shows the turn after next when it follows the next one
    //! this closely: about 20 s on foot and 15 s at 25 km/h.
    const THEN_METRES = 30.0f;
    const RIDE_THEN_METRES = 100.0f;
    //! Public transport (docs/navigation.md, "Public transport"): the ride
    //! page shows from this far before the stop, or from NEAR_STOP_METRES
    //! when GPS is lost on the way, as in a metro station.
    const AT_STOP_METRES = 40.0f;
    const NEAR_STOP_METRES = 300.0f;
    //! By GPS, the vehicle has left a stop once it is this far beyond it,
    //! and "get off" comes GET_OFF_METRES before the walker's stop.
    const LEFT_STOP_METRES = 50.0f;
    const GET_OFF_METRES = 100.0f;
    //! By the timetable, the vehicle leaves a stop this long after its time
    //! there, and the last alert comes GET_OFF_SECONDS before arriving.
    const DWELL_SECONDS = 20;
    const GET_OFF_SECONDS = 20;
    //! Without GPS on the way out, the ride ends this long after arriving.
    const RIDE_DONE_SECONDS = 120;
    //! On the way to a stop, the planned departure still counts with the
    //! walker this much too slow for it; at the stop, any that has not left.
    const TIGHT_SECONDS = 60;
    const AT_STOP_TIGHT_SECONDS = 600;
    //! A walk into a station takes this much longer than its metres say.
    const STATION_SECONDS = 60;
    //! After GPS was gone in a station the walker counts as outside once it
    //! has held this long on the route, or longer anywhere: indoors a fix
    //! comes and goes, and lies tens of metres off.
    const OUTSIDE_SECONDS = 10;
    const OUTSIDE_OFF_ROUTE_SECONDS = 30;
    //! Whoever still walks when the vehicle leaves is not on it yet: the
    //! timetable waits this much longer for them to stand still.
    const WALKING_SECONDS = 35;
    //! This many steps within half a minute after arriving are the way out.
    const GOT_OFF_STEPS = 25;
    //! This many within 10 seconds are walking.
    const WALKING_STEPS = 8;
    //! The walker's word that they are on board stands this long against a
    //! fix that finds them on the way to the stop: in a station it is often off.
    const SAID_SECONDS = 120;
    //! "I'm on board" means the departure followed while it is this close to its time.
    const ON_TIME_SECONDS = 180;
    //! A stop the watch felt is one that was due this close to it.
    const FELT_SECONDS = 90;
    //! No stop is set by the walker or GPS (anchorStop).
    const NO_ANCHOR = -2;
    const BOARDING = -1;

    public var offRouteMetres as Float = 30.0f;
    public var offRouteSeconds as Number = 10;
    public var alertMetres as Float = 50.0f;
    public var turnNowMetres as Float = TURN_NOW_METRES;
    public var arriveMetres as Float = ARRIVE_METRES;
    public var thenMetres as Float = THEN_METRES;
    //! The GPS speed in metres per second at the last fix.
    public var speed as Float = 0.0f;
    //! Age in seconds of the phone's last position on receipt, zero on watch GPS.
    public var lagSeconds as Float = 0.0f;

    public var route as Route? = null;
    //! Index of the route segment matched at the last fix.
    public var segment as Number = 0;
    //! Metres along the route at the last fix that was on the route.
    public var along as Float = 0.0f;
    //! Metres between the last fix and the route.
    public var offset as Float = 0.0f;
    //! The point on the route closest to the last fix.
    public var nearestX as Float = 0.0f;
    public var nearestY as Float = 0.0f;
    public var isOffRoute as Boolean = false;
    //! The walker went past the next turn and is moving away from the route,
    //! but is not off route yet: the banner says "Turn back".
    public var missedTurn as Boolean = false;
    public var hasArrived as Boolean = false;
    //! Index into route.turns of the next turn.
    public var nextTurn as Number = 0;
    //! Metres left on the route when the walker was confirmed off it.
    public var remainingWhenLeft as Float = 0.0f;
    //! Metres walked since the last fix that was on the route.
    public var walkedOffRoute as Float = 0.0f;

    //! The ride the walker waits for or is on, as an index into
    //! route.rides; -1 while walking.
    public var rideIndex as Number = -1;
    public var ridePhase as Number = RidePhase.NONE;
    //! Stops the vehicle has left on this ride.
    public var rideStopsPassed as Number = 0;
    //! When the walker last said they are on board.
    private var _saidAt as Number = 0;
    //! The last ride update went by the timetable, without a GPS fix on the route.
    public var rideByClock as Boolean = false;
    //! GPS says the walker's stop is here. By the timetable alone the screen
    //! never says "Get off now": it has whole minutes, and vehicles run late.
    public var getOffSure as Boolean = false;
    //! The timetable, not GPS, put the walker on board.
    public var boardedByClock as Boolean = false;
    //! Inside a station, or just out of it: no turn alerts and nothing about
    //! leaving the route until GPS has held for a while.
    public var held as Boolean = false;
    //! Steps in the last 10 and 30 seconds, from the controller; 0 without a counter.
    public var steps10 as Number = 0;
    public var steps30 as Number = 0;
    //! Rides finished on this route: the index of nextRide.
    public var ridesDone as Number = 0;
    //! When the walker waiting for a ride gets to its stop, as far as their
    //! last position tells; -1 before chooseDepartures worked it out.
    private var _stopAt as Number = -1;
    //! Only from this time on may the timetable alone put the walker on
    //! board: GPS that comes and goes in a station must not do it twice.
    private var _clockFrom as Number = 0;

    //! The walker missed their stop: they stay held, wherever GPS finds them,
    //! until they are back on the route.
    public var away as Boolean = false;
    //! When GPS began to hold while held; -1 without a fix.
    private var _freshFrom as Number = -1;
    //! Where the vehicle was for certain, a stop of the ride (BOARDING where
    //! the walker got on), and when: the times count from there (shift).
    public var anchorStop as Number = NO_ANCHOR;
    public var anchorAt as Number = 0;
    //! The walker or GPS said so, rather than what the watch felt.
    public var anchorSure as Boolean = false;
    //! When the last finished ride was due at its stop.
    public var arrivedAt as Number = 0;

    private var _alerted as Array<Number> = [] as Array<Number>;
    private var _offSince as Number = -1;
    private var _hasLast as Boolean = false;
    private var _lastX as Float = 0.0f;
    private var _lastY as Float = 0.0f;
    private var _bestIndex as Number = -1;
    private var _bestDist as Float = 0.0f;
    private var _bestT as Float = 0.0f;

    function initialize() {
    }

    //! Sets the distances that depend on the speed: a bike needs the turn
    //! alert and the arrival sooner than a walker.
    function setRiding(riding as Boolean) as Void {
        turnNowMetres = riding ? RIDE_TURN_NOW_METRES : TURN_NOW_METRES;
        arriveMetres = riding ? RIDE_ARRIVE_METRES : ARRIVE_METRES;
        thenMetres = riding ? RIDE_THEN_METRES : THEN_METRES;
    }

    //! Starts following a new route from its first point.
    function setRoute(newRoute as Route) as Void {
        route = newRoute;
        resetProgress();
        nearestX = newRoute.xs[0];
        nearestY = newRoute.ys[0];
        _alerted = new Array<Number>[newRoute.turns.size()];
        for (var i = 0; i < _alerted.size(); i++) {
            // The ride's own alerts tell the walker where to get off.
            _alerted[i] = newRoute.turns[i].code == TurnCode.ALIGHT ? 3 : 0;
        }
    }

    //! Stops following any route.
    function clear() as Void {
        route = null;
        resetProgress();
    }

    //! Never count a jump across a manual pause as walking off route.
    function resetMovement() as Void {
        _hasLast = false;
        _offSince = -1;
    }

    private function resetProgress() as Void {
        segment = 0;
        along = 0.0f;
        offset = 0.0f;
        nearestX = 0.0f;
        nearestY = 0.0f;
        isOffRoute = false;
        missedTurn = false;
        hasArrived = false;
        nextTurn = 0;
        remainingWhenLeft = 0.0f;
        walkedOffRoute = 0.0f;
        resetMovement();
        rideIndex = -1;
        ridePhase = RidePhase.NONE;
        rideStopsPassed = 0;
        rideByClock = false;
        getOffSure = false;
        boardedByClock = false;
        ridesDone = 0;
        _stopAt = -1;
        _clockFrom = 0;
        _saidAt = 0;
        held = false;
        away = false;
        _freshFrom = -1;
        anchorStop = NO_ANCHOR;
    }

    //! The timetable may appear before the walker has reached the stop.
    function needsPosition() as Boolean {
        var ride = currentRide();
        return ridePhase == RidePhase.NONE || (ridePhase == RidePhase.WAITING
            && ride != null && ride.boardAlong - along > AT_STOP_METRES);
    }

    //! Metres left to the destination from the last match.
    function remaining() as Float {
        var current = route;
        return current == null ? 0.0f : current.length - along;
    }

    //! The next turn, or null after the last one.
    function upcomingTurn() as Turn? {
        var current = route;
        if (current == null || nextTurn >= current.turns.size()) {
            return null;
        }
        return current.turns[nextTurn];
    }

    //! The turn after next when it follows the next turn within thenMetres,
    //! else null. It depends only on nextTurn, so the screen that shows it
    //! changes when nextTurn does.
    function thenTurn() as Turn? {
        var current = route;
        if (current == null || nextTurn + 1 >= current.turns.size()) {
            return null;
        }
        var turn = current.turns[nextTurn];
        var then = current.turns[nextTurn + 1];
        if (turn.code == TurnCode.ARRIVE || then.along - turn.along > thenMetres) {
            return null;
        }
        return then;
    }

    //! Metres along the route since the last turn passed; a large number
    //! before the first, and for a turn at the route's start.
    function sinceLastTurn() as Float {
        var current = route;
        if (current == null || nextTurn == 0) {
            return 1.0e9f;
        }
        var turn = current.turns[nextTurn - 1];
        return turn.index == 0 ? 1.0e9f : along - turn.along;
    }

    //! Metres from the last match to the next turn; 0 when it is behind.
    function distanceToNextTurn() as Float {
        var turn = upcomingTurn();
        if (turn == null) {
            return 0.0f;
        }
        var d = turn.along - along;
        return d > 0.0f ? d : 0.0f;
    }

    //! Takes a new position on the grid at time now (seconds) and returns
    //! the GuidanceEvent it causes.
    function update(x as Float, y as Float, now as Number) as Number {
        var current = route;
        if (current == null) {
            return GuidanceEvent.NONE;
        }
        var last = current.xs.size() - 2;
        if (last < 0) {
            return GuidanceEvent.NONE;
        }
        var from = segment - LOOK_BACK;
        var to = segment + LOOK_AHEAD;
        match(current, x, y, from < 0 ? 0 : from, to > last ? last : to, 0.0f);
        if (_bestDist > offRouteMetres && to < last) {
            // A shortcut can bring the walker back onto the route further on.
            var nearIndex = _bestIndex;
            var nearDist = _bestDist;
            var nearT = _bestT;
            match(current, x, y, to + 1, last, offRouteMetres);
            if (_bestDist > offRouteMetres) {
                _bestIndex = nearIndex;
                _bestDist = nearDist;
                _bestT = nearT;
            }
        }
        offset = _bestDist;
        if (_hasLast && offset > offRouteMetres) {
            // Counts the step that left the route too.
            walkedOffRoute += Geo.distance(_lastX, _lastY, x, y);
        }
        _hasLast = true;
        _lastX = x;
        _lastY = y;
        var i = _bestIndex;
        nearestX = current.xs[i] + _bestT * (current.xs[i + 1] - current.xs[i]);
        nearestY = current.ys[i] + _bestT * (current.ys[i + 1] - current.ys[i]);

        if (offset <= offRouteMetres) {
            segment = i;
            along = current.cum[i] + _bestT * (current.cum[i + 1] - current.cum[i]);
            _offSince = -1;
            walkedOffRoute = 0.0f;
            if (held) {
                passTurns(current);
                return GuidanceEvent.NONE;
            }
            var event = GuidanceEvent.NONE;
            if (isOffRoute) {
                isOffRoute = false;
                event = GuidanceEvent.BACK_ON_ROUTE;
            }
            var turnEvent = checkTurns(current);
            var missedEvent = checkMissed(current);
            if (turnEvent != GuidanceEvent.NONE) {
                return turnEvent;
            }
            return missedEvent != GuidanceEvent.NONE ? missedEvent : event;
        }

        if (held) {
            return GuidanceEvent.NONE;
        }
        if (_offSince < 0) {
            _offSince = now;
        }
        if (!isOffRoute && !hasArrived && rideIndex < 0 && now - _offSince >= offRouteSeconds) {
            isOffRoute = true;
            missedTurn = false;
            remainingWhenLeft = current.length - along;
            return GuidanceEvent.OFF_ROUTE;
        }
        return checkMissed(current);
    }

    //! Sets missedTurn. Past a turn the closest route point stays on the turn
    //! itself, so "at the turn and farther than half the off-route distance
    //! from the route" means the walker went past it. Returns MISSED_TURN once
    //! per turn.
    private function checkMissed(current as Route) as Number {
        var missed = false;
        if (!isOffRoute && !hasArrived && rideIndex < 0 && nextTurn < current.turns.size()) {
            var turn = current.turns[nextTurn];
            missed = turn.code != TurnCode.ARRIVE && turn.along - along <= 1.0f && offset > offRouteMetres / 2;
        }
        missedTurn = missed;
        if (missed && _alerted[nextTurn] < 3) {
            _alerted[nextTurn] = 3;
            return GuidanceEvent.MISSED_TURN;
        }
        return GuidanceEvent.NONE;
    }

    //! Finds the segment in [from, to] closest to (x, y). With a limit, it
    //! looks only for a segment within limit metres: the result is exact when
    //! one exists, and farther than limit when none does.
    //!
    //! This runs on every fix, and with a limit over the whole route, in the
    //! same call as a route message: so it allocates nothing, compares squared
    //! distances, and skips the stretches that cannot come close (the
    //! watchdog, docs/navigation.md).
    private function match(current as Route, x as Float, y as Float, from as Number, to as Number, limit as Float) as Void {
        var xs = current.xs;
        var ys = current.ys;
        var cum = current.cum;
        var skipBeyond = limit + SKIP_METRES;
        skipBeyond = limit > 0.0f ? skipBeyond * skipBeyond : 1.0e18f;
        var bestD2 = 1.0e18f;
        var bestT = 0.0f;
        var bestIndex = from;
        var i = from;
        while (i <= to) {
            var px = x - xs[i];
            var py = y - ys[i];
            var a2 = px * px + py * py;
            if (a2 > skipBeyond) {
                // The route is never shorter than a straight line, so a point
                // s metres further along it is at least (a - s) metres from the
                // walker: every segment that ends before target stays farther
                // than limit. The extra metre covers rounding in cum.
                var target = cum[i] + Math.sqrt(a2).toFloat() - limit - 1.0f;
                if (cum[to + 1] < target) {
                    break;
                }
                var lo = i;
                var hi = to + 1;
                while (hi - lo > 1) {
                    var mid = (lo + hi) / 2;
                    if (cum[mid] < target) {
                        lo = mid;
                    } else {
                        hi = mid;
                    }
                }
                if (lo > i) {
                    i = lo;
                    px = x - xs[i];
                    py = y - ys[i];
                }
            }
            // Geo.projectOnSegment inlined, without its array.
            var dx = xs[i + 1] - xs[i];
            var dy = ys[i + 1] - ys[i];
            var len2 = dx * dx + dy * dy;
            var t = 0.0f;
            if (len2 > 0.0f) {
                t = (px * dx + py * dy) / len2;
                if (t < 0.0f) {
                    t = 0.0f;
                } else if (t > 1.0f) {
                    t = 1.0f;
                }
            }
            var qx = t * dx - px;
            var qy = t * dy - py;
            var d2 = qx * qx + qy * qy;
            if (d2 < bestD2) {
                bestD2 = d2;
                bestT = t;
                bestIndex = i;
            }
            i++;
        }
        _bestIndex = bestIndex;
        _bestDist = Math.sqrt(bestD2).toFloat();
        _bestT = bestT;
    }

    private function passTurns(current as Route) as Void {
        var turns = current.turns;
        while (nextTurn < turns.size() && turns[nextTurn].along < along - PASSED_METRES) {
            nextTurn++;
        }
    }

    private function checkTurns(current as Route) as Number {
        var turns = current.turns;
        passTurns(current);
        if (!hasArrived && current.length - along <= arriveMetres) {
            hasArrived = true;
            return GuidanceEvent.ARRIVED;
        }
        if (nextTurn >= turns.size()) {
            return GuidanceEvent.NONE;
        }
        var turn = turns[nextTurn];
        if (turn.code == TurnCode.ARRIVE) {
            return GuidanceEvent.NONE;
        }
        var d = turn.along - along;
        if (_alerted[nextTurn] < 2 && d <= turnNowDistance()) {
            _alerted[nextTurn] = 2;
            return GuidanceEvent.TURN_NOW;
        }
        if (_alerted[nextTurn] < 1 && d <= firstAlertMetres()) {
            _alerted[nextTurn] = 1;
            if (d - turnNowDistance() < ALERT_GAP_SECONDS * movingSpeed()) {
                return GuidanceEvent.NONE;
            }
            return GuidanceEvent.TURN_SOON;
        }
        return GuidanceEvent.NONE;
    }

    //! The ride the walker waits for or is on, or null while walking.
    function currentRide() as Ride? {
        var current = route;
        return current == null || rideIndex < 0 ? null : current.rides[rideIndex];
    }

    //! Stops left to the walker's own on the current ride, that one included.
    function stopsLeft() as Number {
        var ride = currentRide();
        return ride == null ? 0 : ride.current.stopNames.size() - rideStopsPassed;
    }

    //! How much of the way from the last stop to the next one on the ride is
    //! done, in tenths: by GPS or, without it, by the timetable.
    function stretchDone(epoch as Number) as Number {
        var ride = currentRide();
        if (ride == null || ridePhase < RidePhase.ABOARD) {
            return 0;
        }
        var d = ride.current;
        var i = rideStopsPassed;
        var done = 0.0f;
        if (rideByClock) {
            var from = i > 0 ? d.stopTimes[i - 1] : d.departs;
            var seconds = d.stopTimes[i] - from;
            done = seconds > 0 ? (epoch - shift() - from) / seconds.toFloat() : 1.0f;
        } else {
            var from = i > 0 ? ride.stopAlong[i - 1] : ride.boardAlong;
            var metres = ride.stopAlong[i] - from;
            done = metres > 0.0f ? (along - from) / metres : 1.0f;
        }
        return done <= 0.0f ? 0 : done >= 1.0f ? 10 : (done * 10.0f).toNumber();
    }

    //! The first ride not finished yet, the one the walker waits for or is
    //! on included; null without one.
    function nextRide() as Ride? {
        var route = self.route;
        return route == null || ridesDone >= route.rides.size() ? null : route.rides[ridesDone];
    }

    //! Picks the departure to follow for each ride the walker is not on
    //! yet: the first they can catch, walking at speed metres per second
    //! from where they are or from the ride before. The controller calls it
    //! when the phone's times or the walker's progress change. Returns true
    //! when a ride follows another departure.
    function chooseDepartures(epoch as Number, speed as Float) as Boolean {
        var route = self.route;
        if (route == null || hasArrived) {
            return false;
        }
        var changed = false;
        var from = along;
        var at = epoch;
        for (var i = ridesDone; i < route.rides.size(); i++) {
            var ride = route.rides[i];
            if (i != rideIndex || ridePhase == RidePhase.WAITING) {
                var reach = at + walkSeconds(route, i, from, speed);
                if (i == rideIndex || (rideIndex < 0 && i == ridesDone)) {
                    // Without GPS the walker walks on though their position stays.
                    if (_stopAt < 0 || !(rideByClock || held)) {
                        _stopAt = reach;
                    }
                    reach = _stopAt > epoch ? _stopAt : epoch;
                }
                // At the stop, any departure that has not left can be caught.
                var there = i == rideIndex && _stopAt <= epoch;
                if (ride.choose(epoch, reach, there ? AT_STOP_TIGHT_SECONDS : TIGHT_SECONDS)) {
                    changed = true;
                }
            }
            from = ride.alightAlong;
            at = ride.current.arrives() + (i == rideIndex ? shift() : 0);
        }
        return changed;
    }

    //! Seconds on foot from metres from on the route to the stop of ride
    //! index: at the walker's speed or, for a change inside a station, the
    //! planner's time for it when that is longer, as stairs are.
    function walkSeconds(route as Route, index as Number, from as Float, speed as Float) as Number {
        var metres = route.rides[index].boardAlong - from;
        if (metres <= 0.0f) {
            return 0;
        }
        var seconds = (metres / speed).toNumber();
        if (index == 0 && metres > AT_STOP_METRES && route.rides[index].inStation()) {
            // Gates, stairs and finding the platform.
            seconds += STATION_SECONDS;
        }
        var way = index > 0 && index < route.ways.size() ? route.ways[index] : null;
        if (way != null) {
            var whole = route.rides[index].boardAlong - route.rides[index - 1].alightAlong;
            var planned = whole > 0.0f ? (way.seconds * (metres < whole ? metres / whole : 1.0f)).toNumber() : way.seconds;
            return planned > seconds ? planned : seconds;
        }
        return seconds;
    }

    //! Seconds until the walker is at the stop of the ride they are on the
    //! way to, 0 there: they walk on though GPS does not see it.
    function secondsToStop(epoch as Number) as Number {
        return ridePhase >= RidePhase.ABOARD || _stopAt <= epoch ? 0 : _stopAt - epoch;
    }

    //! How many seconds later than its times the vehicle runs, from the last
    //! place it was for certain; 0 when only the times are known.
    function shift() as Number {
        var ride = currentRide();
        if (ride == null || anchorStop == NO_ANCHOR) {
            return 0;
        }
        var d = ride.current;
        if (anchorStop >= d.stopTimes.size()) {
            return 0;
        }
        return anchorAt - (anchorStop == BOARDING ? d.departs : d.stopTimes[anchorStop]);
    }

    //! When the vehicle is at the walker's stop, and at stop i of the ride.
    function arrives() as Number {
        var ride = currentRide();
        return ride == null ? 0 : ride.current.arrives() + shift();
    }

    function stopTime(i as Number) as Number {
        var ride = currentRide() as Ride;
        return ride.current.stopTimes[i] + shift();
    }

    //! The walker says they just got on, also when the watch has not seen
    //! them reach the stop: the times count from now. Returns the GuidanceEvent.
    function gotOn(epoch as Number) as Number {
        var ride = nextRide();
        if (ride == null || hasArrived || ridePhase >= RidePhase.ABOARD) {
            return GuidanceEvent.NONE;
        }
        if ((ride.current.departs - epoch).abs() > ON_TIME_SECONDS) {
            ride.chooseNearest(epoch);
        }
        return board(ride, epoch, epoch);
    }

    //! The walker says which departure they are on; it left at its time, or
    //! leaves now. Returns the GuidanceEvent.
    function gotOnThis(departure as Departure, epoch as Number) as Number {
        var ride = nextRide();
        if (ride == null || hasArrived || ride.departures.indexOf(departure) < 0) {
            return GuidanceEvent.NONE;
        }
        ride.follow(departure);
        ride.taken = true;
        return board(ride, epoch, departure.departs < epoch ? departure.departs : epoch);
    }

    private function board(ride as Ride, epoch as Number, left as Number) as Number {
        rideIndex = ridesDone;
        isOffRoute = false;
        missedTurn = false;
        getOffSure = false;
        anchorStop = BOARDING;
        anchorAt = left;
        anchorSure = true;
        _saidAt = epoch;
        boardedByClock = false;
        rideStopsPassed = 0;
        ridePhase = ride.current.stopNames.size() == 1 ? RidePhase.NEXT_OFF : RidePhase.ABOARD;
        return ridePhase == RidePhase.NEXT_OFF ? GuidanceEvent.NEXT_STOP_OFF : GuidanceEvent.BOARDED;
    }

    //! The walker says the vehicle is at stop i of the ride: the times count
    //! from there. Returns the GuidanceEvent.
    function atStop(i as Number, epoch as Number) as Number {
        var ride = currentRide();
        if (ride == null || ridePhase < RidePhase.ABOARD || i < 0 || i >= ride.current.stopNames.size()) {
            return GuidanceEvent.NONE;
        }
        anchorStop = i;
        anchorAt = epoch;
        anchorSure = true;
        boardedByClock = false;
        rideStopsPassed = i;
        if (i == ride.current.stopNames.size() - 1) {
            ridePhase = RidePhase.GET_OFF;
            getOffSure = true;
            return GuidanceEvent.GET_OFF;
        }
        ridePhase = RidePhase.ABOARD;
        getOffSure = false;
        return GuidanceEvent.NONE;
    }

    //! The watch felt the vehicle stop at epoch: the times count from the one
    //! stop that was due about then. Returns that stop, or -1 when none or
    //! more than one fits, or GPS follows the ride.
    function feltStop(epoch as Number) as Number {
        var ride = currentRide();
        if (ride == null || ridePhase < RidePhase.ABOARD || !rideByClock) {
            return -1;
        }
        var best = -1;
        var bestOff = FELT_SECONDS;
        var nextOff = 10000;
        for (var i = 0; i < ride.current.stopTimes.size(); i++) {
            var off = (stopTime(i) - epoch).abs();
            if (off < bestOff) {
                nextOff = bestOff;
                best = i;
                bestOff = off;
            } else if (off < nextOff) {
                nextOff = off;
            }
        }
        if (best < 0 || nextOff < 2 * bestOff || (anchorSure && best <= anchorStop)) {
            return -1;
        }
        anchorStop = best;
        anchorAt = epoch;
        anchorSure = false;
        return best;
    }

    //! Counts how long GPS has held and ends held when the walker is outside.
    private function checkOutside(epoch as Number, fresh as Boolean) as Void {
        if (!held) {
            return;
        }
        if (!fresh || (away && offset > offRouteMetres)) {
            _freshFrom = -1;
        } else if (_freshFrom < 0) {
            _freshFrom = epoch;
        } else if (epoch - _freshFrom >= (offset <= offRouteMetres ? OUTSIDE_SECONDS : OUTSIDE_OFF_ROUTE_SECONDS)) {
            leaveStation();
        }
    }

    //! The walker is outside: turns and leaving the route count again.
    function leaveStation() as Void {
        held = false;
        away = false;
        _freshFrom = -1;
        _offSince = -1;
    }

    //! The walker says they are not on board: the timetable shows again,
    //! without the departures up to now. Returns the GuidanceEvent.
    function notAboard(epoch as Number) as Number {
        var ride = currentRide();
        if (ride == null || ridePhase < RidePhase.ABOARD) {
            return GuidanceEvent.NONE;
        }
        ride.notBefore = epoch > ride.current.departs ? epoch : ride.current.departs;
        ride.taken = false;
        waitAgain();
        return GuidanceEvent.NOT_ABOARD;
    }

    //! The walker says they got off. Returns the GuidanceEvent.
    function gotOff() as Number {
        var route = self.route;
        if (route == null || rideIndex < 0) {
            return GuidanceEvent.NONE;
        }
        finishRide(route, route.rides[rideIndex], true);
        return GuidanceEvent.RIDE_ENDED;
    }

    private function waitAgain() as Void {
        _stopAt = -1;
        ridePhase = RidePhase.WAITING;
        rideStopsPassed = 0;
        getOffSure = false;
        boardedByClock = false;
        anchorStop = NO_ANCHOR;
    }

    //! Ends the ride. With move, GPS has not said where the walker is: they
    //! are taken to be at the stop where they got off, so a ride from the
    //! same station is found without GPS too.
    private function finishRide(route as Route, ride as Ride, move as Boolean) as Void {
        if (move) {
            var last = route.xs.size() - 2;
            segment = ride.alight > last ? last : ride.alight;
            along = ride.alightAlong;
            nearestX = route.xs[ride.alight];
            nearestY = route.ys[ride.alight];
            while (nextTurn < route.turns.size() && route.turns[nextTurn].along <= along) {
                nextTurn++;
            }
        }
        // GPS that saw the walker off the vehicle sees them walk on.
        held = move;
        _freshFrom = -1;
        arrivedAt = arrives();
        _stopAt = -1;
        ridesDone++;
        rideIndex = -1;
        ridePhase = RidePhase.NONE;
        _offSince = -1;
    }

    //! Follows a ride on public transport at epoch (seconds since 1970) and
    //! returns the GuidanceEvent it causes; the controller calls it after
    //! each fix and each second. With fresh, a fix came in the last seconds:
    //! then a position on the route decides; without one, the times of the
    //! departure followed do (docs/navigation.md, "Public transport").
    function updateRide(epoch as Number, fresh as Boolean) as Number {
        var current = route;
        checkOutside(epoch, fresh);
        if (current == null || ridesDone >= current.rides.size() || hasArrived) {
            return GuidanceEvent.NONE;
        }
        var ride = current.rides[ridesDone];
        var byGps = fresh && offset <= offRouteMetres;
        rideByClock = !byGps;
        if (rideIndex < 0) {
            var toStop = ride.boardAlong - along;
            if (toStop <= AT_STOP_METRES || (!fresh && toStop <= NEAR_STOP_METRES)) {
                rideIndex = ridesDone;
                // Without GPS the walk to the platform goes on as it began.
                var stopAt = _stopAt;
                waitAgain();
                if (!fresh) {
                    _stopAt = stopAt;
                    held = true;
                    _freshFrom = -1;
                }
                isOffRoute = false;
                missedTurn = false;
                _offSince = -1;
                return GuidanceEvent.AT_STOP;
            }
            return GuidanceEvent.NONE;
        }
        var aboard = ridePhase >= RidePhase.ABOARD;
        var said = aboard && epoch - _saidAt < SAID_SECONDS;
        if (byGps && along < ride.boardAlong + LEFT_STOP_METRES && said) {
            // Not seen leaving yet: the walker's word and the times decide.
            byGps = false;
            rideByClock = true;
        }
        if (byGps && along < ride.boardAlong - 2.0f * AT_STOP_METRES) {
            // A fix on the route well before the stop: GPS was lost for a
            // while on foot, and the timetable ran ahead.
            waitAgain();
            leaveStation();
            rideIndex = -1;
            ridePhase = RidePhase.NONE;
            return aboard ? GuidanceEvent.NOT_ABOARD : GuidanceEvent.NONE;
        }
        var departure = ride.current;
        // The vehicle's clock: behind the wall clock when it runs late.
        var clock = aboard ? epoch - shift() : epoch;
        if (byGps ? along >= ride.alightAlong + AT_STOP_METRES : aboard && (clock >= departure.arrives() + RIDE_DONE_SECONDS
                || (clock >= departure.arrives() && steps30 >= GOT_OFF_STEPS))) {
            finishRide(current, ride, !byGps);
            return GuidanceEvent.RIDE_ENDED;
        }
        var left = byGps ? along >= ride.boardAlong + LEFT_STOP_METRES
            : aboard || (epoch >= departure.departs + DWELL_SECONDS && epoch >= _clockFrom && departure.departs > ride.notBefore
                && !stillWalking(epoch, departure));
        if (aboard && boardedByClock && (byGps ? !left : epoch < departure.departs)) {
            // GPS finds the walker still at the stop, or the vehicle has a
            // new, later time: it has not left yet.
            waitAgain();
            if (byGps) {
                _clockFrom = epoch + ride.GONE_SECONDS;
            }
            return GuidanceEvent.NOT_ABOARD;
        }
        if (!left) {
            return GuidanceEvent.NONE;
        }
        if (!aboard) {
            boardedByClock = !byGps;
            if (byGps) {
                ride.chooseNearest(epoch);
                departure = ride.current;
                // Seen leaving: should GPS go now, the times count from here.
                anchorStop = BOARDING;
                anchorAt = epoch - DWELL_SECONDS;
                anchorSure = true;
            }
            clock = epoch - shift();
        }
        var n = departure.stopNames.size();
        var passed = 0;
        for (var i = 0; i < n - 1; i++) {
            if (byGps ? along >= ride.stopAlong[i] + LEFT_STOP_METRES : clock >= departure.stopTimes[i] + DWELL_SECONDS) {
                passed = i + 1;
            }
        }
        if (byGps && passed > rideStopsPassed) {
            anchorStop = passed - 1;
            anchorAt = epoch - DWELL_SECONDS;
            anchorSure = true;
        }
        var phase = passed == n - 1 ? RidePhase.NEXT_OFF : RidePhase.ABOARD;
        if (byGps ? along >= ride.alightAlong - GET_OFF_METRES : clock >= departure.arrives() - GET_OFF_SECONDS) {
            phase = RidePhase.GET_OFF;
            passed = n - 1;
        }
        // GPS corrects the timetable both ways; the timetable only moves on.
        if (byGps || passed > rideStopsPassed) {
            rideStopsPassed = passed;
        }
        var sure = byGps && phase == RidePhase.GET_OFF;
        if (sure && !getOffSure) {
            getOffSure = true;
            ridePhase = phase;
            return GuidanceEvent.GET_OFF;
        }
        if (phase <= ridePhase) {
            if (byGps && aboard && !getOffSure) {
                ridePhase = phase;
            }
            return GuidanceEvent.NONE;
        }
        ridePhase = phase;
        if (phase == RidePhase.GET_OFF) {
            return GuidanceEvent.GET_OFF;
        }
        return phase == RidePhase.NEXT_OFF ? GuidanceEvent.NEXT_STOP_OFF : GuidanceEvent.BOARDED;
    }

    //! Still walking when the vehicle is due to leave, as on a platform;
    //! after WALKING_SECONDS, or with the walker's stop near, the times win.
    private function stillWalking(epoch as Number, departure as Departure) as Boolean {
        return steps10 >= WALKING_STEPS && epoch < departure.departs + DWELL_SECONDS + WALKING_SECONDS
            && epoch < departure.arrives() - GET_OFF_SECONDS;
    }

    //! How far before a turn the second alert comes: earlier with positions
    //! that come late.
    function turnNowDistance() as Float {
        return turnNowMetres + lagSeconds * movingSpeed();
    }

    //! How far before a turn the first alert comes at the current speed.
    function firstAlertMetres() as Float {
        var metresPerSecond = movingSpeed();
        var bySpeed = ALERT_SECONDS * metresPerSecond;
        return (bySpeed > alertMetres ? bySpeed : alertMetres) + lagSeconds * metresPerSecond;
    }

    private function movingSpeed() as Float {
        return speed > MAX_SPEED ? MAX_SPEED : speed;
    }
}
