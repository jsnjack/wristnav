import Toybox.Lang;
import Toybox.Timer;

//! The demo build (demo.jungle) walks the prototype's route with a missed
//! turn and a reroute, so the screens can be checked in the simulator without
//! GPS or a phone.
(:demo)
module Demo {
    //! Demo.start plays the phone's part, so nothing is sent (PhoneLink.send).
    const SIMULATED_PHONE = true;
    const ORIGIN_LAT = 52.3676d;
    const ORIGIN_LON = 4.9041d;
    //! Metres walked per simulated second: faster than walking, to keep runs short.
    const STEP_METRES = 6.0f;
    const STREETS = [
        [StreetKind.MAIN, [[0, -150], [0, 900]]],
        [StreetKind.MINOR, [[-250, 200], [300, 200]]],
        [StreetKind.MINOR, [[0, 372], [110, 372]]],
        [StreetKind.MAIN, [[-200, 400], [700, 400]]],
        [StreetKind.PATH, [[300, 400], [300, 650]]],
        [StreetKind.MAIN, [[80, 560], [300, 650], [450, 750], [800, 750]]],
        [StreetKind.MINOR, [[450, 220], [450, 750]]],
        [StreetKind.MINOR, [[620, 400], [620, 750]]],
        [StreetKind.MINOR, [[200, 400], [200, 609]]],
        [StreetKind.MINOR, [[-180, 200], [-180, 560]]],
        [StreetKind.MINOR, [[-180, 560], [80, 560]]],
        [StreetKind.PATH, [[-180, 380], [-60, 470], [80, 560]]]
    ];
    //! The walk: along the first route, past the left turn at (300, 400),
    //! then along the route the "phone" sends after the reroute.
    const WALK = [[0, 0], [0, 400], [380, 400], [450, 400], [450, 750], [650, 750]];

    var _controller as NavController? = null;
    var _timer as Timer.Timer? = null;
    var _walked as Float = 0.0f;
    var _clock as Number = 0;
    var _rerouted as Boolean = false;

    function start(controller as NavController) as Void {
        _controller = controller;
        controller.phoneOverride = true;
        controller.onMessage(routeMessage(1, [[0, 0], [0, 400], [300, 400], [300, 650], [450, 750], [650, 750]],
            [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.LEFT, "Molenpad"],
             [3, TurnCode.SLIGHT_RIGHT, "Havenkade"], [5, TurnCode.ARRIVE, ""]]));
        controller.onMessage({"t" => "streets", "sid" => 1, "seq" => 0, "of" => 1, "n" => streetPoints(),
            "data" => streetBytes()});
        _walked = 250.0f;
        var timer = new Timer.Timer();
        timer.start(new Lang.Method(Demo, :tick), 1000, true);
        _timer = timer;
    }

    function tick() as Void {
        var controller = _controller as NavController;
        _clock += 1;
        _walked += STEP_METRES;
        var point = pointAt(_walked);
        if (point == null) {
            (_timer as Timer.Timer).stop();
            return;
        }
        if (!_rerouted && controller.rerouting) {
            _rerouted = true;
            var here = [controller.x.toNumber(), controller.y.toNumber()];
            controller.onMessage(routeMessage(2, [here, [450, 400], [450, 750], [650, 750]],
                [[1, TurnCode.LEFT, "Kerkstraat"], [2, TurnCode.RIGHT, "Havenkade"], [3, TurnCode.ARRIVE, ""]]));
        }
        var grid = controller.projection;
        if (grid == null) {
            // Save or Discard in the pause menu ends the demo walk.
            (_timer as Timer.Timer).stop();
            return;
        }
        var degrees = grid.toDegrees(point[0], point[1]);
        controller.updatePosition(degrees[0], degrees[1], point[2], 1.4f, _clock);
    }

    //! [x, y, heading in radians] at a distance along WALK, or null past its end.
    function pointAt(distance as Float) as Array<Float>? {
        var travelled = 0.0f;
        for (var i = 0; i + 1 < WALK.size(); i++) {
            var ax = WALK[i][0].toFloat();
            var ay = WALK[i][1].toFloat();
            var bx = WALK[i + 1][0].toFloat();
            var by = WALK[i + 1][1].toFloat();
            var length = Geo.distance(ax, ay, bx, by);
            if (travelled + length >= distance) {
                var t = (distance - travelled) / length;
                return [ax + t * (bx - ax), ay + t * (by - ay), Toybox.Math.atan2(bx - ax, by - ay).toFloat()];
            }
            travelled += length;
        }
        return null;
    }

    function routeMessage(id as Number, points as Array<Array<Number>>, turns as Array<Array>) as Dictionary {
        var bytes = []b;
        for (var i = 0; i < points.size(); i++) {
            bytes.addAll(int16(points[i][0]));
            bytes.addAll(int16(points[i][1]));
        }
        return {
            "t" => "route", "id" => id, "sid" => 1, "lat0" => ORIGIN_LAT, "lon0" => ORIGIN_LON,
            "pts" => toBase64(bytes), "turns" => turns, "dest" => "Café De Haven", "cfg" => [30, 10, 50, 1]
        };
    }

    //! The demo's streets as the phone sends them: a header byte of 0x80,
    //! the kind times 32 and the count, then each point as a step from the
    //! one before, or 0x80 and int16 x, y (docs/protocol.md).
    function streetBytes() as String {
        var bytes = []b;
        var x = 0;
        var y = 0;
        for (var i = 0; i < STREETS.size(); i++) {
            var points = STREETS[i][1] as Array<Array<Number>>;
            bytes.add(0x80 + (STREETS[i][0] as Number) * 32 + points.size());
            for (var j = 0; j < points.size(); j++) {
                var dx = points[j][0] - x;
                var dy = points[j][1] - y;
                x = points[j][0];
                y = points[j][1];
                if (dx.abs() <= 127 && dy.abs() <= 127) {
                    bytes.addAll([dx & 0xFF, dy & 0xFF]b);
                } else {
                    bytes.add(0x80);
                    bytes.addAll(int16(x));
                    bytes.addAll(int16(y));
                }
            }
        }
        return toBase64(bytes);
    }

    function streetPoints() as Number {
        var points = 0;
        for (var i = 0; i < STREETS.size(); i++) {
            points += (STREETS[i][1] as Array).size();
        }
        return points;
    }

    function int16(value as Number) as ByteArray {
        var v = value < 0 ? value + 65536 : value;
        return [(v >> 8) & 0xFF, v & 0xFF]b;
    }

    function toBase64(bytes as ByteArray) as String {
        return Toybox.StringUtil.convertEncodedString(bytes, {
            :fromRepresentation => Toybox.StringUtil.REPRESENTATION_BYTE_ARRAY,
            :toRepresentation => Toybox.StringUtil.REPRESENTATION_STRING_BASE64
        }) as String;
    }
}

//! The normal build has no demo.
(:live)
module Demo {
    const SIMULATED_PHONE = false;

    function start(controller as NavController) as Void {
    }
}
