import Toybox.Lang;
import Toybox.Timer;
import Toybox.WatchUi;

//! The demo build (demo.jungle) walks the prototype's route with a missed
//! turn and a reroute, then takes a train and a metro underground and ends
//! as a free walk after the phone's Stop, so the screens can be checked in
//! the simulator without GPS or a phone.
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
    //! The trip's part of the demo: its next scene, -1 during the walk.
    var _scene as Number = -1;
    var _t0 as Number = 0;
    //! Seconds each scene of the trip shows.
    const SCENE_SECONDS = 5;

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
        if (_scene >= 0) {
            if (_clock % SCENE_SECONDS == 0 && !trip(controller, _scene)) {
                (_timer as Timer.Timer).stop();
            }
            return;
        }
        _walked += STEP_METRES;
        var point = pointAt(_walked);
        if (point == null) {
            _scene = 0;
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
            // Save or Discard in the menu ends the demo walk.
            (_timer as Timer.Timer).stop();
            return;
        }
        var degrees = grid.toDegrees(point[0], point[1]);
        controller.updatePosition(degrees[0], degrees[1], point[2], 1.4f, _clock);
    }

    //! Shows one scene of the trip and moves to the next; false after the last.
    function trip(c as NavController, scene as Number) as Boolean {
        _scene += 1;
        if (scene == 0) {
            // A train: the timetable with platforms, then the second one chosen.
            _t0 = c.epochNow();
            c.onMessage(tripMessage(3, "IC27", "Maastricht", -1, "4", "Amsterdam Centraal", RideKind.TRAIN, 190,
                [["Amsterdam Amstel", 600], ["Utrecht Centraal", 1800]]));
            c.onMessage(departures(3, [["Amsterdam Amstel", 300], ["Utrecht Centraal", 1000]], [480, 1620], [
                [1, RideKind.TRAIN, "IC27", "Maastricht", -1, "4", 190], [2, RideKind.TRAIN, "IC29", "Heerlen", -1, "4b", 790],
                [3, RideKind.TRAIN, "ICE", "Frankfurt (M) Hbf", -1, "5", 1800], [4, RideKind.TRAIN, "IC28", "Nijmegen", -1, "4", 2020],
                [5, RideKind.TRAIN, "IC27", "Maastricht", -1, "4b", 2590], [6, RideKind.TRAIN, "IC29", "Heerlen", -1, "4b", 6400]]));
            moveTo(c, 0.0f, 90.0f);
        } else if (scene == 1) {
            c.moveOnRide(1);
        } else if (scene == 2) {
            c.moveOnRide(1);
            c.moveOnRide(1);
        } else if (scene == 3) {
            // Trams show where they go: their stops have no platforms.
            _t0 = c.epochNow();
            c.onMessage(tripMessage(4, "2", "Centraal Station", 0xE4002B, "", "Leidseplein", RideKind.TRAM, 490,
                [["Koningsplein", 620], ["Dam", 820]]));
            c.onMessage(departures(4, [["Koningsplein", 500], ["Dam", 1000]], [130, 330], [
                [4, RideKind.TRAM, "2", "Centraal Station", 0xE4002B, "", -290, 0], [5, RideKind.TRAM, "2", "Centraal Station", 0xE4002B, "", 20],
                [1, RideKind.TRAM, "2", "Centraal Station", 0xE4002B, "", 490], [2, RideKind.TRAM, "12", "Centraal Station", 0x0067B1, "", 30],
                [3, RideKind.TRAM, "17", "Centraal Station", 0xFFDD00, "", 850]]));
            // Two leave now, sooner than the walker gets there at their pace.
            moveTo(c, 0.0f, 20.0f);
        } else if (scene == 4) {
            moveTo(c, 0.0f, 90.0f);
        } else if (scene == 5) {
            // Metro 52 underground: no fix, so the times decide. The trains
            // before the walker's stay in the list, also one that left.
            _t0 = c.epochNow();
            var metro = tripMessage(5, "52", "Noord", 0x00ADEF, "2", "De Pijp", RideKind.METRO, 400,
                [["Vijzelgracht", 480], ["Rokin", 580], ["Centraal Station", 700], ["Noorderpark", 900]]);
            ((metro["legs"] as Array)[0] as Array).add(TrainPart.FRONT);
            metro["ways"] = [[240, [[StationAction.ENTRANCE, "Ferdinand Bolstraat", 0], [StationAction.STAIRS_DOWN, "floor -1", 0],
                [StationAction.STAIRS_DOWN, "floor -2", 31], [StationAction.PLATFORM, "2", 29]]],
                [200, [[StationAction.THROUGH, "Stationshal", 40], [StationAction.LIFT_UP, "floor 1", 25], [StationAction.EXIT, "Buikslotermeer", 0]]]];
            c.onMessage(metro);
            c.onMessage(departures(5, [["Vijzelgracht", 160], ["Rokin", 360], ["Centraal Station", 600], ["Noorderpark", 1000]], [80, 180, 300, 500], [
                [8, RideKind.METRO, "52", "Noord", 0x00ADEF, "2", -200], [9, RideKind.METRO, "52", "Noord", 0x00ADEF, "2", 100],
                [1, RideKind.METRO, "52", "Noord", 0x00ADEF, "2", 400], [10, RideKind.METRO, "52", "Noord", 0x00ADEF, "2", 700],
                [11, RideKind.METRO, "52", "Noord", 0x00ADEF, "2", 1000], [12, RideKind.METRO, "52", "Noord", 0x00ADEF, "2", 1300]]));
            c.onMessage({"t" => "miss", "id" => 5, "ride" => 0, "stop" => "Noord",
                "list" => [["52", "Station Zuid", "1", _t0 + 1100], ["52", "Station Zuid", "1", _t0 + 1500]]});
            moveTo(c, 0.0f, 90.0f);
            c.hasFix = false;
            // The walker lets the first one go.
            c.moveOnRide(1);
        } else if (scene == 6) {
            // It left while the walker reads the list.
            at(c, 170);
        } else if (scene == 7) {
            c.nextPage();
            c.nextPage();
        } else if (scene == 8) {
            c.moveOnRide(1);
            c.moveOnRide(1);
        } else if (scene == 9) {
            c.moveOnRide(1);
        } else if (scene == 10) {
            c.moveOnRide(1);
            at(c, 430);
        } else if (scene == 11) {
            at(c, 520);
            c.moveOnRide(1);
        } else if (scene == 12) {
            at(c, 810);
        } else if (scene == 13) {
            at(c, 890);
            c.atStop(3);
        } else if (scene == 14) {
            c.missedStop();
        } else if (scene == 15) {
            c.backAtStop();
        } else if (scene == 16) {
            c.moveOnRide(1);
        } else if (scene == 17) {
            c.moveOnRide(1);
        } else if (scene == 18) {
            // On the way to Sloterdijk: every train to Centraal, then tram 26.
            _t0 = c.epochNow();
            c.onMessage(transferMessage());
            c.onMessage(departures(6, [["Amsterdam Centraal", 1000]], [360], [
                [2, RideKind.TRAIN, "IC28", "Nijmegen", 0xFFC917, "5", 60], [3, RideKind.TRAIN, "IC22", "Amsterdam Centraal", 0xFFC917, "8", 240],
                [4, RideKind.TRAIN, "S81", "Amsterdam Centraal", 0x0063D3, "12", 240], [1, RideKind.TRAIN, "IC27", "Maastricht", 0xFFC917, "5", 660],
                [5, RideKind.TRAIN, "S48", "Amsterdam Centraal", 0x0063D3, "8", 900]]));
            var trams = departures(6, [["Rietlandpark", 250], ["Vennepluimstraat", 1000]], [360, 840], [
                [20, RideKind.TRAM, "26", "IJburg", 0xF19D33, "C1", 1200], [21, RideKind.TRAM, "26", "IJburg", 0xF19D33, "C1", 1560],
                [22, RideKind.TRAM, "26", "IJburg", 0xF19D33, "C1", 2040], [23, RideKind.TRAM, "26", "IJburg", 0xF19D33, "C1", 2520]]);
            trams["ride"] = 1;
            c.onMessage(trams);
            moveTo(c, 0.0f, 10.0f);
        } else if (scene == 19) {
            c.nextPage();
            // As the BACK button does.
            WatchUi.requestUpdate();
        } else if (scene == 20) {
            at(c, 250);
            c.gotOnThis((c.guidance.nextRide() as Ride).departures[1]);
        } else if (scene == 21) {
            at(c, 640);
            c.gotOff();
        } else if (scene == 22) {
            c.moveOnRide(1);
        } else if (scene == 23) {
            c.moveOnRide(1);
        } else if (scene == 24) {
            at(c, 1230);
            c.gotOn();
        } else if (scene == 25) {
            showRideMenu(c);
        } else if (scene == 26) {
            // It closes the ride menu itself.
            c.options = [[_t0 + 1500, _t0 + 3300, "26", "C1"], [_t0 + 1620, _t0 + 3600, "IC22 > 26", "8"], [_t0 + 1300, _t0 + 5000, "", ""]] as Array<Array>;
            showOptionsMenu(c);
        } else if (scene == 27) {
            WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
            c.showData = true;
            moveTo(c, 60.0f, 1000.0f);
        } else if (scene == 28) {
            // The phone's Stop: the recording carries on as a free walk.
            c.onMessage({"t" => "stop"});
            var grid = new Geo.Projection(ORIGIN_LAT, ORIGIN_LON);
            var degrees = grid.toDegrees(60.0f, 1020.0f);
            c.updatePosition(degrees[0], degrees[1], 0.0f, 1.4f, _clock);
        } else if (scene == 29) {
            // The phone's answer to "here": the street and the area.
            c.onMessage({"t" => "here", "st" => "Prins Hendrikkade", "ar" => "Centrum", "lm" => []});
        } else if (scene == 30) {
            c.finishWalk(false);
        } else {
            return false;
        }
        return true;
    }

    //! Moves the wall clock to seconds after the trip's start.
    function at(c as NavController, seconds as Number) as Void {
        c.clockShift += _t0 + seconds - c.epochNow();
    }

    function moveTo(c as NavController, x as Float, y as Float) as Void {
        var grid = c.projection as Geo.Projection;
        var degrees = grid.toDegrees(x, y);
        c.updatePosition(degrees[0], degrees[1], 0.0f, 1.4f, _clock);
    }

    //! 300 m to the train, 900 m aboard, 500 m to the tram and 800 m on it.
    function transferMessage() as Dictionary {
        var message = routeMessage(6, [[0, 0], [0, 300], [0, 1200], [500, 1200], [500, 1500], [500, 2000], [500, 2300]],
            [[1, TurnCode.BOARD, "IC27"], [2, TurnCode.ALIGHT, ""], [3, TurnCode.BOARD, "26"], [5, TurnCode.ALIGHT, ""], [6, TurnCode.ARRIVE, ""]]);
        message["legs"] = [
            [1, 2, "IC27", "Maastricht", 0xFFC917, "5", _t0 + 660, _t0 + 1020, [[2, "Amsterdam Centraal", _t0 + 1020]], 1, "Amsterdam Sloterdijk", RideKind.TRAIN],
            [3, 5, "26", "IJburg", 0xF19D33, "C1", _t0 + 1200, _t0 + 2040, [[4, "Rietlandpark", _t0 + 1560], [5, "Vennepluimstraat", _t0 + 2040]], 20,
                "Centraal Station", RideKind.TRAM]];
        message["ways"] = [[], [420, [[StationAction.THROUGH, "Oosttunnel", 0], [StationAction.EXIT, "", 0]]], []];
        return message;
    }

    //! A trip of 100 m to the stop, 900 m aboard and 240 m on foot; times
    //! are seconds after _t0, stops [name, when] with the walker's own last.
    function tripMessage(id as Number, line as String, headsign as String, colour as Number, platform as String, from as String,
            kind as Number, departs as Number, stops as Array<Array>) as Dictionary {
        var message = routeMessage(id, [[0, 0], [0, 100], [0, 400], [0, 700], [0, 1000], [240, 1000]],
            [[1, TurnCode.BOARD, line + " to " + headsign], [4, TurnCode.ALIGHT, ""], [5, TurnCode.ARRIVE, ""]]);
        var list = [] as Array<Array>;
        for (var i = 0; i < stops.size(); i++) {
            list.add([i == stops.size() - 1 ? 4 : 2, stops[i][0], _t0 + (stops[i][1] as Number)]);
        }
        message["legs"] = [[1, 4, line, headsign, colour, platform, _t0 + departs, list[list.size() - 1][2], list, 1, from, kind]];
        return message;
    }

    //! The phone's "deps": vehicles as [key, kind, line, headsign, colour,
    //! platform, departs], each at the stops this many seconds later; an
    //! eighth value 0 says that its times are not live.
    function departures(id as Number, stops as Array<Array>, after as Array<Number>, vehicles as Array<Array>) as Dictionary {
        var list = [] as Array<Array>;
        for (var i = 0; i < vehicles.size(); i++) {
            var v = vehicles[i];
            var leaves = _t0 + (v[6] as Number);
            var times = [] as Array<Number>;
            for (var j = 0; j < after.size(); j++) {
                times.add(leaves + after[j]);
            }
            list.add([v[0], v[1], v[2], v[3], v[4], v[5], leaves, v.size() > 7 ? v[7] : 1, 0, times]);
        }
        return {"t" => "deps", "id" => id, "ride" => 0, "stops" => [stops], "list" => list};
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
