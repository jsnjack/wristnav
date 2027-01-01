import Toybox.Lang;
import Toybox.Math;

//! Turn codes shared with the phone app (docs/protocol.md).
module TurnCode {
    enum {
        STRAIGHT = 0,
        SLIGHT_RIGHT = 1,
        RIGHT = 2,
        SHARP_RIGHT = 3,
        U_TURN = 4,
        SHARP_LEFT = 5,
        LEFT = 6,
        SLIGHT_LEFT = 7,
        ARRIVE = 8,
        //! Public transport: get on here; the name is the line and direction, "52 to Noord".
        BOARD = 9,
        //! Public transport: get off here; the name is the stop.
        ALIGHT = 10
    }
}

//! One instruction on a route.
class Turn {
    //! Index of the route point where the turn happens.
    public var index as Number;
    //! Metres from the start of the route to the turn.
    public var along as Float;
    //! One of the TurnCode values.
    public var code as Number;
    //! The street the turn leads into; empty when it has no name. At a
    //! roundabout the phone puts the exit first: "Exit 2 · Overtoom".
    public var name as String;
    //! At a roundabout, the exit to take counted from the way in (0 when
    //! unknown); -1 for any other turn.
    public var exit as Number = -1;
    //! At a roundabout, true when traffic goes round clockwise (where it keeps left).
    public var clockwise as Boolean = false;

    function initialize(index as Number, along as Float, code as Number, name as String) {
        self.index = index;
        self.along = along;
        self.code = code;
        self.name = name;
    }
}

//! What a ride is on, as the phone numbers it (docs/protocol.md, "legs").
module RideKind {
    enum {
        BUS = 0,
        METRO = 1,
        TRAM = 2,
        TRAIN = 3,
        FERRY = 4,
        OTHER = 5
    }
}

//! One vehicle that takes the walker from a ride's stop to the stop where
//! they get off (docs/protocol.md, "deps"). Times are seconds since 1970, as
//! Time.now().value() gives them, live where the operator publishes them.
class Departure {
    //! The phone's number for this vehicle's trip; -1 from a phone before 0.26.
    public var key as Number = -1;
    public var kind as Number = RideKind.OTHER;
    public var line as String = "";
    public var headsign as String = "";
    //! The line's colour as 0xRRGGBB; -1 when it has none.
    public var colour as Number = -1;
    //! The platform or track; empty when unknown.
    public var platform as String = "";
    public var departs as Number = 0;
    public var live as Boolean = false;
    //! The stops after the walker gets on, the last one the walker's own,
    //! when the vehicle reaches each, and how far along the ride each is, in
    //! thousandths of the way from the first stop to the walker's.
    public var stopNames as Array<String> = [] as Array<String>;
    public var stopTimes as Array<Number> = [] as Array<Number>;
    public var stopParts as Array<Number> = [] as Array<Number>;

    function initialize() {
    }

    //! When it reaches the walker's stop.
    function arrives() as Number {
        return stopTimes.size() > 0 ? stopTimes[stopTimes.size() - 1] : departs;
    }

    //! One entry of a "deps" message's "list" with its "stops", or null when
    //! a field is missing or of the wrong type.
    static function fromEntry(entry as Object?, patterns as Array) as Departure? {
        if (!(entry instanceof Array) || entry.size() < 10) {
            return null;
        }
        for (var i = 0; i < 9; i++) {
            var value = entry[i];
            var text = i == 2 || i == 3 || i == 5;
            if (text ? !(value instanceof String) : !(value instanceof Number)) {
                return null;
            }
        }
        var pattern = entry[8] as Number;
        var times = entry[9];
        if (pattern < 0 || pattern >= patterns.size() || !(times instanceof Array)) {
            return null;
        }
        var stops = patterns[pattern];
        if (!(stops instanceof Array) || stops.size() == 0 || stops.size() != times.size()) {
            return null;
        }
        var d = new Departure();
        d.key = entry[0] as Number;
        d.kind = entry[1] as Number;
        d.line = entry[2] as String;
        d.headsign = entry[3] as String;
        d.colour = entry[4] as Number;
        d.platform = entry[5] as String;
        d.departs = entry[6] as Number;
        d.live = (entry[7] as Number) == 1;
        for (var i = 0; i < stops.size(); i++) {
            var stop = stops[i];
            var time = times[i];
            if (!(stop instanceof Array) || stop.size() < 2 || !(stop[0] instanceof String)
                    || !(stop[1] instanceof Number) || !(time instanceof Number)) {
                return null;
            }
            d.stopNames.add(stop[0] as String);
            d.stopParts.add(stop[1] as Number);
            d.stopTimes.add(time as Number);
        }
        return d;
    }
}

//! A ride on public transport within a route (docs/protocol.md, "legs"):
//! on at point board, off at point alight. Several departures may take the
//! walker there; the fields from line on describe the one the watch follows
//! (follow), the planned one at first.
class Ride {
    //! A departure stays in the list this long after its time: the timetable
    //! has whole minutes, and vehicles run late.
    const GONE_SECONDS = 60;
    //! Without live times nobody knows that it left: on 31 December 2026 a
    //! tram came more than two minutes late. It counts as due this long.
    const DUE_SECONDS = 300;
    //! Those that left are shown this much longer, but can no longer be chosen.
    const LISTED_SECONDS = 600;
    //! One whose time is this close is at the stop, or about to be.
    const LEAVING_SECONDS = 60;
    //! "I'm on board" means the departure followed while it is this close to its time.
    const ON_TIME_SECONDS = 180;
    //! One that leaves within this time may stand at the platform already.
    const SOON_SECONDS = 300;
    //! The most departures kept: a metro line's next four hours or so.
    const MAX_DEPARTURES = 40;

    public var board as Number;
    public var alight as Number;
    //! Metres from the start of the route to where the walker gets on and off.
    public var boardAlong as Float = 0.0f;
    public var alightAlong as Float = 0.0f;
    //! The stop to get on at; empty from a phone before 0.26.
    public var boardName as String = "";

    //! The departures the phone knows, by time (setDepartures).
    public var departures as Array<Departure> = [] as Array<Departure>;
    //! The one the phone planned the trip with.
    public var plannedKey as Number = -1;
    //! The one followed, and whether the walker chose it themselves.
    public var current as Departure;
    public var taken as Boolean = false;
    //! The walker said at this time that they were not on board: only a
    //! later departure counts (Guidance.notAboard).
    public var notBefore as Number = 0;

    //! The part of the train to board for the way out (TrainPart).
    public var part as Number = TrainPart.UNKNOWN;
    //! For a walker who misses the stop; null when the phone sent none.
    public var wayBack as WayBack? = null;

    //! Metres from the start of the route to each stop of current.
    public var stopAlong as Array<Float> = [] as Array<Float>;

    function initialize(entry as Array, cum as Array<Float>) {
        var last = cum.size() - 1;
        board = clamp(entry[0] as Number, last);
        alight = clamp(entry[1] as Number, last);
        boardAlong = cum[board];
        alightAlong = cum[alight];
        var d = new Departure();
        d.line = entry[2] as String;
        d.headsign = entry[3] as String;
        d.colour = entry[4] as Number;
        d.platform = entry[5] as String;
        d.departs = entry[6] as Number;
        var length = alightAlong - boardAlong;
        var stops = entry[8] as Array<Array>;
        for (var i = 0; i < stops.size(); i++) {
            var along = cum[clamp(stops[i][0] as Number, last)] - boardAlong;
            d.stopParts.add(length > 0.0f ? (along * 1000.0f / length + 0.5f).toNumber() : 1000);
            d.stopNames.add(stops[i][1] as String);
            d.stopTimes.add(stops[i][2] as Number);
        }
        // Since 0.26: the planned departure's key, the stop's name and the kind.
        if (entry.size() >= 12 && entry[9] instanceof Number && entry[10] instanceof String && entry[11] instanceof Number) {
            d.key = entry[9] as Number;
            boardName = entry[10] as String;
            d.kind = entry[11] as Number;
        }
        if (entry.size() >= 13 && entry[12] instanceof Number) {
            part = entry[12] as Number;
        }
        plannedKey = d.key;
        departures.add(d);
        current = d;
        follow(d);
    }

    private function clamp(index as Number, last as Number) as Number {
        return index < 0 ? 0 : index > last ? last : index;
    }

    //! Follows this departure from now on: its times, stops and platform.
    function follow(departure as Departure) as Void {
        current = departure;
        stopAlong = [] as Array<Float>;
        for (var i = 0; i < departure.stopParts.size(); i++) {
            stopAlong.add(boardAlong + (alightAlong - boardAlong) * departure.stopParts[i] / 1000.0f);
        }
    }

    //! Follows the departure step places later (earlier when negative) in the
    //! timetable: the walker chose it. Returns false at the list's ends.
    function take(epoch as Number, step as Number) as Boolean {
        var list = coming(epoch);
        var at = list.indexOf(current) + step;
        if (at < 0 || at >= list.size()) {
            return false;
        }
        follow(list[at]);
        taken = true;
        return true;
    }

    //! Takes the phone's list, sorted by time here. The followed departure
    //! keeps being followed with its new times. When the phone dropped it
    //! (cancelled), it stays only with keep, for a walker on board.
    function setDepartures(list as Array<Departure>, keep as Boolean) as Void {
        var sorted = [] as Array<Departure>;
        var found = null as Departure?;
        for (var i = 0; i < list.size(); i++) {
            var d = list[i];
            if (d.key == current.key) {
                found = d;
            }
            insert(sorted, d);
        }
        if (found == null && keep) {
            found = current;
            insert(sorted, current);
        }
        departures = sorted;
        if (found != null) {
            follow(found);
        } else {
            taken = false;
        }
    }

    //! Takes departures that replace those from one time to another; the
    //! earlier and the later ones stay (docs/protocol.md, "deps").
    function mergeDepartures(list as Array<Departure>, from as Number, to as Number, keep as Boolean) as Void {
        var all = [] as Array<Departure>;
        for (var i = 0; i < departures.size(); i++) {
            var d = departures[i];
            var replaced = d.departs >= from && d.departs <= to;
            for (var j = 0; j < list.size() && !replaced; j++) {
                replaced = list[j].key == d.key;
            }
            if (!replaced) {
                all.add(d);
            }
        }
        all.addAll(list);
        setDepartures(all, keep);
        // The oldest go first, but never the one followed.
        while (departures.size() > MAX_DEPARTURES && departures[0] != current) {
            departures = departures.slice(1, null);
        }
        if (departures.size() > MAX_DEPARTURES) {
            departures = departures.slice(0, MAX_DEPARTURES);
        }
    }

    private function insert(sorted as Array<Departure>, d as Departure) as Void {
        sorted.add(d);
        var i = sorted.size() - 1;
        while (i > 0 && sorted[i - 1].departs > d.departs) {
            sorted[i] = sorted[i - 1];
            i--;
        }
        sorted[i] = d;
    }

    //! True until the departure's time is GONE_SECONDS ago, unless the
    //! walker said they were not on it.
    function isComing(d as Departure, epoch as Number) as Boolean {
        return d.departs > notBefore && epoch < d.departs + GONE_SECONDS;
    }

    //! True when a departure left for all anyone knows: GONE_SECONDS after a
    //! live time, DUE_SECONDS after one of the timetable.
    function hasLeft(d as Departure, epoch as Number) as Boolean {
        return epoch >= d.departs + (d.live ? GONE_SECONDS : DUE_SECONDS);
    }

    //! The departures still to come, for the timetable.
    function coming(epoch as Number) as Array<Departure> {
        var list = [] as Array<Departure>;
        for (var i = 0; i < departures.size(); i++) {
            if (isComing(departures[i], epoch)) {
                list.add(departures[i]);
            }
        }
        return list;
    }

    //! The departures for the timetable: also those that left in the last
    //! minutes, so the walker sees what came before theirs.
    function listed(epoch as Number) as Array<Departure> {
        var list = [] as Array<Departure>;
        for (var i = 0; i < departures.size(); i++) {
            if (epoch < departures[i].departs + LISTED_SECONDS) {
                list.add(departures[i]);
            }
        }
        return list;
    }

    //! The first of the rows that show list (listed): the one that left last,
    //! then what is at the stop now, then the later ones. Rows further down
    //! show only when the one followed would not be seen otherwise.
    function firstRow(list as Array<Departure>, epoch as Number, rows as Number) as Number {
        var first = 0;
        while (first < list.size() && hasLeft(list[first], epoch)) {
            first++;
        }
        first -= 1;
        // One row after the one followed stays in view.
        var followed = list.indexOf(current) - rows + 2;
        if (first < followed) {
            first = followed;
        }
        if (first > list.size() - rows) {
            first = list.size() - rows;
        }
        return first < 0 ? 0 : first;
    }

    //! What leaves within LEAVING_SECONDS, or had its time and may not have
    //! left yet (hasLeft): the one followed if it does, else the nearest to
    //! epoch; null without one.
    function leaving(epoch as Number) as Departure? {
        var best = null as Departure?;
        for (var i = 0; i < departures.size(); i++) {
            var d = departures[i];
            if (d.departs > notBefore && !hasLeft(d, epoch) && d.departs - epoch < LEAVING_SECONDS) {
                if (d == current) {
                    return d;
                }
                if (best == null || (d.departs - epoch).abs() < (best.departs - epoch).abs()) {
                    best = d;
                }
            }
        }
        return best;
    }

    //! The departure "I'm on board" means at epoch: what leaves now, unless
    //! the walker chose another that is about on time.
    function boarding(epoch as Number) as Departure {
        var now = leaving(epoch);
        if ((now == null || taken) && (current.departs - epoch).abs() <= ON_TIME_SECONDS) {
            return current;
        }
        return now != null ? now : nearest(epoch);
    }

    //! What may still come at epoch, at most count of them, for one line
    //! of text: only those of the line followed with sameLine.
    function next(epoch as Number, count as Number, sameLine as Boolean) as Array<Departure> {
        var list = [] as Array<Departure>;
        for (var i = 0; i < departures.size() && list.size() < count; i++) {
            var d = departures[i];
            if (d.departs > notBefore && !hasLeft(d, epoch) && (!sameLine || d.line.equals(current.line))) {
                list.add(d);
            }
        }
        return list;
    }

    //! The departures the walker may just have boarded, for "I took another":
    //! those of the last ten minutes and the next few.
    function boardable(epoch as Number) as Array<Departure> {
        var list = [] as Array<Departure>;
        for (var i = 0; i < departures.size(); i++) {
            var d = departures[i];
            if (epoch < d.departs + LISTED_SECONDS && d.departs < epoch + SOON_SECONDS) {
                list.add(d);
            }
        }
        return list;
    }

    //! True for metros and trains, whose stops lie in stations.
    function inStation() as Boolean {
        return current.kind == RideKind.METRO || current.kind == RideKind.TRAIN;
    }

    //! Follows the departure that gets to the walker's stop first among those
    //! they can catch, being at the stop at time reach. The planned one and
    //! the one followed already count while they have not left and the walker
    //! is at most tight seconds late for them. A departure the walker chose
    //! stays until it is gone. Returns true when it changed.
    function choose(epoch as Number, reach as Number, tight as Number) as Boolean {
        if (taken && isComing(current, epoch)) {
            return false;
        }
        taken = false;
        var best = null as Departure?;
        for (var i = 0; i < departures.size(); i++) {
            var d = departures[i];
            var catchable = d.departs >= reach
                || ((d.key == plannedKey || d == current) && d.departs + tight >= reach);
            if (isComing(d, epoch) && catchable && (best == null || d.arrives() < best.arrives())) {
                best = d;
            }
        }
        if (best == null && !isComing(current, epoch)) {
            // None in reach: rather the last one known than one that left.
            for (var i = 0; i < departures.size(); i++) {
                if (isComing(departures[i], epoch)) {
                    best = departures[i];
                }
            }
        }
        if (best == null || best == current) {
            return false;
        }
        follow(best);
        return true;
    }

    //! Follows the departure nearest to epoch: the vehicle just left with
    //! the walker on it, whichever the watch expected.
    function chooseNearest(epoch as Number) as Void {
        var best = nearest(epoch);
        if (best != current) {
            follow(best);
        }
    }

    private function nearest(epoch as Number) as Departure {
        var best = current;
        for (var i = 0; i < departures.size(); i++) {
            if ((departures[i].departs - epoch).abs() < (best.departs - epoch).abs()) {
                best = departures[i];
            }
        }
        return best;
    }

    //! The stop to get off at.
    function exitName() as String {
        var names = current.stopNames;
        return names.size() > 0 ? names[names.size() - 1] : "";
    }

    //! True when a "legs" entry has every field of the right type, so a
    //! malformed one is dropped rather than crash the app.
    static function isValid(entry as Object?) as Boolean {
        if (!(entry instanceof Array) || entry.size() < 9) {
            return false;
        }
        for (var i = 0; i < 8; i++) {
            var value = entry[i];
            var text = i == 2 || i == 3 || i == 5;
            if (text ? !(value instanceof String) : !(value instanceof Number)) {
                return false;
            }
        }
        var stops = entry[8];
        if (!(stops instanceof Array) || stops.size() == 0) {
            return false;
        }
        for (var i = 0; i < stops.size(); i++) {
            var stop = stops[i];
            if (!(stop instanceof Array) || stop.size() < 3 || !(stop[0] instanceof Number)
                    || !(stop[1] instanceof String) || !(stop[2] instanceof Number)) {
                return false;
            }
        }
        return true;
    }
}

//! A route on the shared metre grid, with the distance to every point.
class Route {
    //! The phone's id for this route; reroutes get a new id.
    public var id as Number;
    //! The id of the street set this route is drawn with.
    public var streetsId as Number;
    public var xs as Array<Float>;
    public var ys as Array<Float>;
    //! Metres from the start of the route to each point.
    public var cum as Array<Float>;
    public var length as Float;
    public var turns as Array<Turn>;
    public var destination as String;
    //! The rides on public transport along the route, in order; none for a walk or a bike ride.
    public var rides as Array<Ride> = [] as Array<Ride>;
    //! The way through the station on the walk before each ride and after the
    //! last one; null where the phone knows none.
    public var ways as Array<StationWay?> = [] as Array<StationWay?>;

    //! Builds a route from grid points and [point index, turn code, street name]
    //! triples; a roundabout turn adds [exit, 1 when clockwise].
    function initialize(id as Number, streetsId as Number, xs as Array<Float>, ys as Array<Float>,
            turnData as Array<Array>, destination as String) {
        self.id = id;
        self.streetsId = streetsId;
        self.xs = xs;
        self.ys = ys;
        self.destination = destination;
        var n = xs.size();
        cum = new Array<Float>[n];
        var total = 0.0f;
        if (n > 0) {
            cum[0] = 0.0f;
        }
        // Geo.distance inlined: a route has up to 800 points, and the
        // watchdog counts every bytecode of the call that receives it.
        for (var i = 1; i < n; i++) {
            var dx = xs[i] - xs[i - 1];
            var dy = ys[i] - ys[i - 1];
            total += Math.sqrt(dx * dx + dy * dy).toFloat();
            cum[i] = total;
        }
        length = total;
        turns = [] as Array<Turn>;
        for (var i = 0; i < turnData.size(); i++) {
            var entry = turnData[i];
            var index = entry[0] as Number;
            if (index < 0) {
                index = 0;
            } else if (index >= n) {
                index = n - 1;
            }
            var turn = new Turn(index, cum[index], entry[1] as Number, entry[2] as String);
            if (entry.size() >= 5) {
                turn.exit = entry[3] as Number;
                turn.clockwise = (entry[4] as Number) == 1;
            }
            turns.add(turn);
        }
    }

    //! Builds a route from a "route" message: points are big-endian int16
    //! pairs, in metres east and north of the message's origin.
    static function fromMessage(message as Dictionary) as Route {
        var bytes = Codec.fromBase64(message["pts"] as String);
        var n = bytes.size() / 4;
        var xs = new Array<Float>[n];
        var ys = new Array<Float>[n];
        // Codec.int16 inlined, as in Streets.index.
        for (var i = 0; i < n; i++) {
            var o = i * 4;
            var x = (bytes[o] << 8) | bytes[o + 1];
            if (x >= 32768) { x -= 65536; }
            var y = (bytes[o + 2] << 8) | bytes[o + 3];
            if (y >= 32768) { y -= 65536; }
            xs[i] = x.toFloat();
            ys[i] = y.toFloat();
        }
        var route = new Route(message["id"] as Number, message["sid"] as Number, xs, ys,
            message["turns"] as Array<Array>, message["dest"] as String);
        var legs = message["legs"];
        if (legs instanceof Array && n > 0) {
            for (var i = 0; i < legs.size(); i++) {
                var entry = legs[i] as Object?;
                if (Ride.isValid(entry)) {
                    route.rides.add(new Ride(entry as Array, route.cum));
                }
            }
        }
        var ways = message["ways"];
        // A dropped ride would shift the ways: then none counts.
        if (ways instanceof Array && ways.size() == route.rides.size() + 1) {
            for (var i = 0; i < ways.size(); i++) {
                route.ways.add(StationWay.fromEntry(ways[i] as Object?));
            }
        }
        return route;
    }
}
