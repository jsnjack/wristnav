import Toybox.Lang;
import Toybox.Position;
import Toybox.StringUtil;
import Toybox.Time;

//! Exists only in unit-test builds, so the app can tell it is under test
//! (WristnavApp.onStart).
(:test)
module UnitTestRun {
    const ACTIVE = true;
}

//! Builds phone messages the way the phone app encodes them (docs/protocol.md).
(:test)
module Fixtures {
    const LAT0 = 52.3676d;
    const LON0 = 4.9041d;

    function int16(value as Number) as ByteArray {
        var v = value < 0 ? value + 65536 : value;
        return [(v >> 8) & 0xFF, v & 0xFF]b;
    }

    function base64(bytes as ByteArray) as String {
        return StringUtil.convertEncodedString(bytes, {
            :fromRepresentation => StringUtil.REPRESENTATION_BYTE_ARRAY,
            :toRepresentation => StringUtil.REPRESENTATION_STRING_BASE64
        }) as String;
    }

    function points(list as Array<Array<Number>>) as ByteArray {
        var bytes = []b;
        for (var i = 0; i < list.size(); i++) {
            bytes.addAll(int16(list[i][0]));
            bytes.addAll(int16(list[i][1]));
        }
        return bytes;
    }

    function routeMessage(id as Number, list as Array<Array<Number>>, turns as Array<Array>) as Dictionary {
        return {
            "t" => "route", "id" => id, "sid" => 1, "lat0" => LAT0, "lon0" => LON0,
            "pts" => base64(points(list)), "turns" => turns, "dest" => "Cafe", "cfg" => [30, 10, 50, 1]
        };
    }

    function route(list as Array<Array<Number>>, turns as Array<Array>) as Route {
        return Route.fromMessage(routeMessage(1, list, turns));
    }

    //! North 200 m, right, east 200 m to the destination.
    function lShapedRoute() as Route {
        return route([[0, 0], [0, 200], [200, 200]],
            [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]);
    }

    //! Public transport: walk north 100 m to a stop, ride on north past
    //! two stops at 400 and 700 m to the walker's at 1000 m, then walk
    //! east 100 m. The vehicle leaves at t0 + 300 and the stops follow at
    //! t0 + 400, 500 and 600 (seconds since 1970).
    function tripMessage(t0 as Number) as Dictionary {
        var message = routeMessage(1, [[0, 0], [0, 100], [0, 400], [0, 700], [0, 1000], [100, 1000]],
            [[1, TurnCode.BOARD, "52 to Noord"], [4, TurnCode.ALIGHT, "Noorderpark"], [5, TurnCode.ARRIVE, ""]]);
        message["legs"] = [[1, 4, "52", "Noord", 0x00ADEF, "2", t0 + 300, t0 + 600,
            [[2, "Rokin", t0 + 400], [3, "Centraal", t0 + 500], [4, "Noorderpark", t0 + 600]], 7, "Vijzelgracht", RideKind.METRO]];
        return message;
    }

    //! The same trip one stop long, as the ride of 17 December 2026 whose
    //! "get off" came before the walker had boarded: it leaves at t0 + 300
    //! and is there at t0 + 360.
    function oneStopMessage(t0 as Number) as Dictionary {
        var message = tripMessage(t0);
        message["legs"] = [[1, 4, "52", "Zuid", 0x00ADEF, "1", t0 + 300, t0 + 360,
            [[4, "De Pijp", t0 + 360]], 7, "Vijzelgracht", RideKind.METRO]];
        return message;
    }

    //! The phone's "deps" for the ride of oneStopMessage: one departure for
    //! each [key, when it leaves], there 60 seconds later.
    function departures(list as Array<Array<Number>>) as Dictionary {
        var entries = [] as Array<Array>;
        for (var i = 0; i < list.size(); i++) {
            var leaves = list[i][1];
            entries.add([list[i][0], RideKind.METRO, "52", "Zuid", 0x00ADEF, "1", leaves, 1, 0, [leaves + 60]]);
        }
        return {"t" => "deps", "id" => 1, "ride" => 0, "stops" => [[["De Pijp", 1000]]], "list" => entries};
    }

    //! Waits for the metro of oneStopMessage in the station, without GPS, with
    //! departures at t0 + 300, 600 and 900.
    function waitingUnderground() as Guidance {
        var g = new Guidance();
        var route = Route.fromMessage(oneStopMessage(RIDE_T0));
        g.setRoute(route);
        route.rides[0].setDepartures(departuresOf([[7, 300], [8, 600], [9, 900]]), false);
        g.update(0.0f, 90.0f, 0);
        g.updateRide(RIDE_T0 + 100, false);
        g.chooseDepartures(RIDE_T0 + 100, 1.25f);
        return g;
    }

    //! Departures as the phone sends them: [key, seconds after t0].
    function departuresOf(list as Array<Array<Number>>) as Array<Departure> {
        for (var i = 0; i < list.size(); i++) {
            list[i][1] += RIDE_T0;
        }
        var message = departures(list);
        var entries = message["list"] as Array;
        var departures = [] as Array<Departure>;
        for (var i = 0; i < entries.size(); i++) {
            departures.add(Departure.fromEntry(entries[i] as Object?, message["stops"] as Array) as Departure);
        }
        return departures;
    }

    //! Sets the controller's clock to seconds after RIDE_T0 and runs a tick's
    //! ride part, as each second does.
    function rideTickAt(c as NavController, seconds as Number) as Void {
        c.clockShift = RIDE_T0 + seconds - Time.now().value();
        c.tickRide();
    }

    //! One street record: [kind][count][count x (x, y)].
    function street(kind as Number, list as Array<Array<Number>>) as ByteArray {
        var bytes = [kind, list.size()]b;
        bytes.addAll(points(list));
        return bytes;
    }

    //! Nine streets of 100 points at the origin, more than NavController
    //! indexes in one step, as a one-chunk "streets" message. The chunk is
    //! larger than the phone's, so it names its 900 points.
    function largeStreetsMessage(sid as Number) as Dictionary {
        var bytes = []b;
        for (var i = 0; i < 9; i++) {
            var record = new [402]b;
            record[0] = StreetKind.MINOR;
            record[1] = 100;
            bytes.addAll(record);
        }
        return {"t" => "streets", "sid" => sid, "seq" => 0, "of" => 1, "n" => 900, "data" => base64(bytes)};
    }

    //! [distance, metres along the route] of the closest point on segments
    //! from..to, checking each one.
    function nearest(route as Route, x as Float, y as Float, from as Number, to as Number) as Array<Float> {
        var best = [1.0e9f, 0.0f] as Array<Float>;
        for (var i = from; i <= to; i++) {
            var hit = Geo.projectOnSegment(x, y, route.xs[i], route.ys[i], route.xs[i + 1], route.ys[i + 1]);
            if (hit[0] < best[0]) {
                best = [hit[0], route.cum[i] + hit[1] * (route.cum[i + 1] - route.cum[i])] as Array<Float>;
            }
        }
        return best;
    }

    function near(a as Float or Double, b as Float or Double, tolerance as Float or Double) as Boolean {
        var d = a - b;
        return d < tolerance && d > -tolerance;
    }

    //! A free ride whose watch GPS has been silent long enough to ask the phone.
    function phoneGpsRide() as NavController {
        var c = new NavController();
        c.phoneOverride = true;
        c.applyGps(c.millis());
        c.startFree(true);
        c.timerShift = c.PHONE_GPS_AFTER_MS;
        c.checkPhoneGps(c.millis());
        return c;
    }

    //! One new phone fix a second after the previous one.
    function sendPhoneFix(c as NavController, north as Double, speed as Float) as Void {
        c.clockShift++;
        c.timerShift += 1000;
        var message = phonePosition(north, speed);
        message["at"] = c.epochNow();
        c.onMessage(message);
    }

    //! One real location event as far as the controller is concerned.
    function watchFix(c as NavController, quality as Position.Quality) as Void {
        var info = new Position.Info();
        info.accuracy = quality;
        info.position = new Position.Location({:latitude => LAT0, :longitude => LON0, :format => :degrees});
        c.onPosition(info);
    }

    //! The phone's position, north degrees north of the origin.
    function phonePosition(north as Double, speed as Float) as Dictionary {
        return {"t" => "pos", "lat" => LAT0 + north, "lon" => LON0, "spd" => speed, "at" => Time.now().value()} as Dictionary;
    }
}
