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

//! A ride on public transport within a route (docs/protocol.md, "legs"):
//! on at point board, off at point alight, and the stops the vehicle makes
//! after the walker gets on, the last one the walker's own. Times are
//! seconds since 1970, as Time.now().value() gives them.
class Ride {
    public var board as Number;
    public var alight as Number;
    //! Metres from the start of the route to where the walker gets on and off.
    public var boardAlong as Float = 0.0f;
    public var alightAlong as Float = 0.0f;
    public var line as String;
    public var headsign as String;
    //! The line's colour as 0xRRGGBB; -1 when it has none.
    public var colour as Number;
    //! The platform or track; empty when unknown.
    public var platform as String;
    public var departs as Number;
    public var arrives as Number;
    public var stopNames as Array<String> = [] as Array<String>;
    public var stopTimes as Array<Number> = [] as Array<Number>;
    //! Metres from the start of the route to each stop.
    public var stopAlong as Array<Float> = [] as Array<Float>;

    function initialize(entry as Array, cum as Array<Float>) {
        var last = cum.size() - 1;
        board = clamp(entry[0] as Number, last);
        alight = clamp(entry[1] as Number, last);
        boardAlong = cum[board];
        alightAlong = cum[alight];
        line = entry[2] as String;
        headsign = entry[3] as String;
        colour = entry[4] as Number;
        platform = entry[5] as String;
        departs = entry[6] as Number;
        arrives = entry[7] as Number;
        var stops = entry[8] as Array<Array>;
        for (var i = 0; i < stops.size(); i++) {
            stopAlong.add(cum[clamp(stops[i][0] as Number, last)]);
            stopNames.add(stops[i][1] as String);
            stopTimes.add(stops[i][2] as Number);
        }
    }

    private function clamp(index as Number, last as Number) as Number {
        return index < 0 ? 0 : index > last ? last : index;
    }

    //! The stop to get off at.
    function exitName() as String {
        return stopNames.size() > 0 ? stopNames[stopNames.size() - 1] : "";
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
        return route;
    }
}
