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
        MISSED_TURN = 6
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

    public var offRouteMetres as Float = 30.0f;
    public var offRouteSeconds as Number = 10;
    public var alertMetres as Float = 50.0f;
    public var turnNowMetres as Float = TURN_NOW_METRES;
    public var arriveMetres as Float = ARRIVE_METRES;
    public var thenMetres as Float = THEN_METRES;
    //! The GPS speed in metres per second at the last fix.
    public var speed as Float = 0.0f;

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
        segment = 0;
        along = 0.0f;
        offset = 0.0f;
        nearestX = newRoute.xs[0];
        nearestY = newRoute.ys[0];
        isOffRoute = false;
        missedTurn = false;
        hasArrived = false;
        nextTurn = 0;
        remainingWhenLeft = 0.0f;
        walkedOffRoute = 0.0f;
        _offSince = -1;
        _alerted = new Array<Number>[newRoute.turns.size()];
        for (var i = 0; i < _alerted.size(); i++) {
            _alerted[i] = 0;
        }
    }

    //! Stops following any route.
    function clear() as Void {
        route = null;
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

        if (_offSince < 0) {
            _offSince = now;
        }
        if (!isOffRoute && !hasArrived && now - _offSince >= offRouteSeconds) {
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
        if (!isOffRoute && !hasArrived && nextTurn < current.turns.size()) {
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

    private function checkTurns(current as Route) as Number {
        var turns = current.turns;
        while (nextTurn < turns.size() && turns[nextTurn].along < along - PASSED_METRES) {
            nextTurn++;
        }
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
        if (_alerted[nextTurn] < 2 && d <= turnNowMetres) {
            _alerted[nextTurn] = 2;
            return GuidanceEvent.TURN_NOW;
        }
        if (_alerted[nextTurn] < 1 && d <= firstAlertMetres()) {
            _alerted[nextTurn] = 1;
            if (d - turnNowMetres < ALERT_GAP_SECONDS * movingSpeed()) {
                return GuidanceEvent.NONE;
            }
            return GuidanceEvent.TURN_SOON;
        }
        return GuidanceEvent.NONE;
    }

    //! How far before a turn the first alert comes at the current speed.
    function firstAlertMetres() as Float {
        var bySpeed = ALERT_SECONDS * movingSpeed();
        return bySpeed > alertMetres ? bySpeed : alertMetres;
    }

    private function movingSpeed() as Float {
        return speed > MAX_SPEED ? MAX_SPEED : speed;
    }
}
