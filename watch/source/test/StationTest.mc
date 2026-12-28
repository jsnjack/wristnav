import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Test;
import Toybox.Time;
import Toybox.WatchUi;

//! In stations and tunnels: the way through, the longer list of trains, and
//! rides whose times count from what the walker says or the watch feels.
(:test)
module StationFixtures {
    //! Fixtures.tripMessage with the way down to the platform and out again.
    function message(t0 as Number) as Dictionary {
        var message = Fixtures.tripMessage(t0);
        ((message["legs"] as Array)[0] as Array).add(TrainPart.FRONT);
        message["ways"] = [
            [240, [[StationAction.STAIRS_DOWN, "floor -1", 0], [StationAction.STAIRS_DOWN, "floor -2", 31], [StationAction.PLATFORM, "2", 29]]],
            [200, [[StationAction.STAIRS_UP, "street level", 40], [StationAction.EXIT, "", 0]]]
        ];
        return message;
    }

    //! A walker in the station of message, GPS gone, at t0 + 100.
    function underground() as NavController {
        var c = new NavController();
        c.phoneOverride = false;
        c.clockShift = RIDE_T0 - Time.now().value();
        c.onMessage(message(RIDE_T0));
        var p = (c.projection as Geo.Projection).toDegrees(0.0f, 60.0f);
        c.updatePosition(p[0], p[1], null, 0.0f, 0);
        c.hasFix = false;
        Fixtures.rideTickAt(c, 100);
        return c;
    }

    //! The keys of departures, for comparing.
    function keys(list as Array<Departure>) as String {
        var text = "";
        for (var i = 0; i < list.size(); i++) {
            text += (i > 0 ? "," : "") + list[i].key;
        }
        return text;
    }
}

(:test)
function stationReadsTheWayFromTheRoute(logger as Logger) as Boolean {
    var route = Route.fromMessage(StationFixtures.message(RIDE_T0));
    Test.assertEqual(route.rides[0].part, TrainPart.FRONT);
    Test.assertEqual(route.ways.size(), 2);
    var way = route.ways[0] as StationWay;
    Test.assertEqual(way.seconds, 240);
    Test.assertEqual(way.platform(), "2");
    Test.assertEqual(way.climb(), -1);
    Test.assert(!way.move(-1));
    Test.assert(way.move(1) && way.move(1) && !way.move(1));
    Test.assertEqual((route.ways[1] as StationWay).platform(), "");
    // Nothing to tell, and malformed entries.
    Test.assert(StationWay.fromEntry([]) == null);
    Test.assert(StationWay.fromEntry([100, []]) == null);
    Test.assert(StationWay.fromEntry([100, [[1, "x"]]]) == null);
    // An old phone sends none; a dropped ride leaves none to mix up.
    Test.assertEqual(Route.fromMessage(Fixtures.tripMessage(RIDE_T0)).ways.size(), 0);
    var message = StationFixtures.message(RIDE_T0);
    message["legs"] = ["not a leg"];
    return Route.fromMessage(message).ways.size() == 0;
}

//! The trains before the walker's stay in the list for ten minutes, a newer
//! message replaces only its own times, and every later train stays.
(:test)
function stationListsTheTrainsBeforeAndAfter(logger as Logger) as Boolean {
    var ride = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0)).rides[0];
    ride.mergeDepartures(Fixtures.departuresOf([[5, 0], [6, 150], [7, 300], [8, 600]]), RIDE_T0, RIDE_T0 + 600, false);
    ride.mergeDepartures(Fixtures.departuresOf([[9, 900], [10, 1200]]), RIDE_T0 + 900, RIDE_T0 + 1200, false);
    Test.assertEqual(StationFixtures.keys(ride.departures), "5,6,7,8,9,10");
    Test.assertEqual(ride.current.key, 7);
    Test.assertEqual(StationFixtures.keys(ride.listed(RIDE_T0 + 250)), "5,6,7,8,9,10");
    // Those that left cannot be chosen any more.
    Test.assertEqual(StationFixtures.keys(ride.coming(RIDE_T0 + 250)), "7,8,9,10");
    Test.assertEqual(StationFixtures.keys(ride.listed(RIDE_T0 + 601)), "6,7,8,9,10");
    // 8 is cancelled and 7 runs late: the ones outside the message stay.
    ride.mergeDepartures(Fixtures.departuresOf([[7, 360]]), RIDE_T0 + 200, RIDE_T0 + 700, false);
    Test.assertEqual(StationFixtures.keys(ride.departures), "5,6,7,9,10");
    Test.assertEqual(ride.current.departs, RIDE_T0 + 360);
    // Not without end.
    var many = [] as Array<Array<Number>>;
    for (var i = 0; i < 50; i++) {
        many.add([100 + i, 2000 + i * 60]);
    }
    ride.mergeDepartures(Fixtures.departuresOf(many), RIDE_T0 + 2000, RIDE_T0 + 5000, false);
    return ride.departures.size() == ride.MAX_DEPARTURES && ride.departures.indexOf(ride.current) >= 0;
}

//! A walker still on their feet when the metro is due has not boarded yet;
//! after half a minute the timetable wins.
(:test)
function stationBoardsAWalkerWhoStandsStill(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(StationFixtures.message(RIDE_T0)));
    g.update(0.0f, 60.0f, 0);
    Test.assertEqual(g.updateRide(RIDE_T0 + 100, false), GuidanceEvent.AT_STOP);
    Test.assert(g.held);
    g.steps10 = 15;
    Test.assertEqual(g.updateRide(RIDE_T0 + 325, false), GuidanceEvent.NONE);
    g.steps10 = 0;
    Test.assertEqual(g.updateRide(RIDE_T0 + 326, false), GuidanceEvent.BOARDED);
    g.notAboard(RIDE_T0 + 327);
    var h = new Guidance();
    h.setRoute(Route.fromMessage(StationFixtures.message(RIDE_T0)));
    h.update(0.0f, 60.0f, 0);
    h.updateRide(RIDE_T0 + 100, false);
    h.steps10 = 15;
    Test.assertEqual(h.updateRide(RIDE_T0 + 354, false), GuidanceEvent.NONE);
    return h.updateRide(RIDE_T0 + 355, false) == GuidanceEvent.BOARDED;
}

//! "I'm on board" 60 s after the timetable moves every later alert by 60 s,
//! and "We are at" a stop sets them again.
(:test)
function stationCountsFromWhatTheWalkerSays(logger as Logger) as Boolean {
    var g = new Guidance();
    var route = Route.fromMessage(StationFixtures.message(RIDE_T0));
    g.setRoute(route);
    g.update(0.0f, 60.0f, 0);
    g.updateRide(RIDE_T0 + 100, false);
    g.steps10 = 15;
    Test.assertEqual(g.gotOn(RIDE_T0 + 360), GuidanceEvent.BOARDED);
    Test.assertEqual(g.shift(), 60);
    Test.assertEqual(g.arrives(), RIDE_T0 + 660);
    // The first stop was due at 400, so now at 460.
    Test.assertEqual(g.updateRide(RIDE_T0 + 479, false), GuidanceEvent.NONE);
    Test.assertEqual(g.rideStopsPassed, 0);
    g.updateRide(RIDE_T0 + 480, false);
    Test.assertEqual(g.rideStopsPassed, 1);
    // At the second stop 10 s sooner than that.
    Test.assertEqual(g.atStop(1, RIDE_T0 + 550), GuidanceEvent.NONE);
    Test.assertEqual(g.shift(), 50);
    Test.assertEqual(g.updateRide(RIDE_T0 + 570, false), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual(g.updateRide(RIDE_T0 + 630, false), GuidanceEvent.GET_OFF);
    Test.assert(!g.getOffSure);
    Test.assertEqual(g.atStop(2, RIDE_T0 + 640), GuidanceEvent.GET_OFF);
    Test.assert(g.getOffSure);
    // Half a minute of steps is the way out, long before the timetable gives up.
    Test.assertEqual(g.updateRide(RIDE_T0 + 645, false), GuidanceEvent.NONE);
    g.steps30 = 30;
    Test.assertEqual(g.updateRide(RIDE_T0 + 650, false), GuidanceEvent.RIDE_ENDED);
    Test.assertEqual(g.shift(), 0);
    return g.arrivedAt == RIDE_T0 + 640;
}

//! Out of the train nothing says "off route" or "turn" until GPS has held.
(:test)
function stationKeepsQuietUntilGpsHolds(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(StationFixtures.message(RIDE_T0)));
    g.update(0.0f, 60.0f, 0);
    g.updateRide(RIDE_T0 + 100, false);
    g.gotOn(RIDE_T0 + 300);
    g.gotOff();
    Test.assert(g.held);
    // A stray fix now and then, 200 m off.
    for (var t = 0; t < 120; t++) {
        var fix = t % 12 < 3;
        if (fix) {
            Test.assertEqual(g.update(-200.0f, 1000.0f, t), GuidanceEvent.NONE);
        }
        g.updateRide(RIDE_T0 + 700 + t, fix);
    }
    Test.assert(g.held && !g.isOffRoute);
    // On the route, GPS counts after ten seconds.
    for (var t = 0; t <= 10; t++) {
        Test.assert(g.held);
        g.update(20.0f + t, 1000.0f, 200 + t);
        g.updateRide(RIDE_T0 + 900 + t, true);
    }
    return !g.held;
}

//! A stop the watch feels sets the times only when one stop fits.
(:test)
function stationMatchesAFeltStopToOneStop(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(StationFixtures.message(RIDE_T0)));
    g.update(0.0f, 60.0f, 0);
    g.updateRide(RIDE_T0 + 100, false);
    Test.assertEqual(g.feltStop(RIDE_T0 + 400), -1);
    g.updateRide(RIDE_T0 + 320, false);
    // Stops at 400, 500 and 600: 455 could be either.
    Test.assertEqual(g.feltStop(RIDE_T0 + 455), -1);
    Test.assertEqual(g.feltStop(RIDE_T0 + 425), 0);
    Test.assertEqual(g.shift(), 25);
    // The next one is due 25 s later as well.
    Test.assertEqual(g.feltStop(RIDE_T0 + 530), 1);
    Test.assertEqual(g.shift(), 30);
    // The walker's own word is not undone.
    g.atStop(1, RIDE_T0 + 540);
    return g.feltStop(RIDE_T0 + 541) == -1 && g.shift() == 40;
}

(:test)
function stationPagesFollowTheWalker(logger as Logger) as Boolean {
    var c = StationFixtures.underground();
    var bitmap = Graphics.createBufferedBitmap({:width => 260, :height => 260}).get() as Graphics.BufferedBitmap;
    var view = new MapView(c);
    // The trains first, then the numbers, then the way through the station.
    Test.assertEqual(c.guidance.ridePhase, RidePhase.WAITING);
    Test.assert(!c.showsStation());
    view.onUpdate(bitmap.getDc());
    c.nextPage();
    Test.assert(c.showData);
    c.nextPage();
    Test.assert(c.showsStation() && !c.showData);
    var way = c.stationWay() as StationWay;
    Test.assert(c.moveOnRide(1));
    Test.assertEqual(way.at, 1);
    Test.assertEqual(c.stepMetres(way), 31);
    view.onUpdate(bitmap.getDc());
    // The phone names the entrance later: the walker stays where they are.
    var named = StationFixtures.message(RIDE_T0);
    var entry = (named["ways"] as Array)[0] as Array;
    entry[1] = [[StationAction.ENTRANCE, "Rokin", 0], [StationAction.STAIRS_DOWN, "floor -1", 0],
        [StationAction.STAIRS_DOWN, "floor -2", 31], [StationAction.PLATFORM, "2", 29]];
    c.onMessage(named);
    way = c.stationWay() as StationWay;
    Test.assertEqual(way.at, 2);
    Test.assertEqual(way.actions[2], StationAction.STAIRS_DOWN);
    // Another platform: the planned stairs do not lead there.
    var deps = Fixtures.departures([[7, RIDE_T0 + 300]]);
    var metro = (deps["list"] as Array)[0] as Array;
    metro[5] = "7";
    c.onMessage(deps);
    Test.assertEqual((c.stationWay() as StationWay).platform(), "7");
    Test.assertEqual((c.stationWay() as StationWay).size(), 1);
    Test.assert(c.currentToast() != null);
    view.onUpdate(bitmap.getDc());
    // DOWN past the last step shows the trains.
    c.moveOnRide(1);
    Test.assert(!c.showsStation());
    c.gotOn();
    Test.assert(c.stationWay() == null);
    c.gotOff();
    // Off the train, the way out comes by itself.
    Test.assert(c.showsStation());
    Test.assertEqual((c.stationWay() as StationWay).actions[0], StationAction.STAIRS_UP);
    view.onUpdate(bitmap.getDc());
    return true;
}

(:test)
function stationShowsTheWayBackAfterAMissedStop(logger as Logger) as Boolean {
    var c = StationFixtures.underground();
    var bitmap = Graphics.createBufferedBitmap({:width => 260, :height => 260}).get() as Graphics.BufferedBitmap;
    Test.assert(c.missable() == null);
    c.onMessage({"t" => "miss", "id" => 1, "ride" => 0, "stop" => "Noord",
        "list" => [["52", "Zuid", "1", RIDE_T0 + 700], ["52", "Zuid", "1", RIDE_T0 + 900], "bad"]});
    // Neither another route's nor one without rides.
    c.onMessage({"t" => "miss", "id" => 9, "ride" => 0, "stop" => "X", "list" => []});
    c.gotOn();
    Test.assert(c.missable() == null);
    c.atStop(1);
    Fixtures.rideTickAt(c, 640);
    c.missedStop();
    var missed = c.missed as Ride;
    var way = missed.wayBack as WayBack;
    Test.assertEqual(way.stop, "Noord");
    Test.assertEqual(way.departs.size(), 2);
    Test.assertEqual(way.next(RIDE_T0 + 800), 1);
    Test.assertEqual(way.next(RIDE_T0 + 1000), -1);
    Test.assert(!c.showsStation());
    new MapView(c).onUpdate(bitmap.getDc());
    // The next stop is above ground: a minute of GPS there changes nothing.
    var g = c.guidance;
    for (var t = 0; t < 60; t++) {
        g.update(0.0f, 1400.0f, 1000 + t);
        g.updateRide(RIDE_T0 + 700 + t, true);
    }
    Test.assert(g.held && !g.isOffRoute);
    c.backAtStop();
    Test.assert(c.missed == null && c.showsStation());
    // Or the walker goes on foot, and leaving the route counts again.
    c.missedStop();
    c.walkFromHere();
    return c.missed == null && !g.held;
}

//! Stop on the phone pauses the recording and asks what to do with it; the
//! same message again, or one for another free ride, changes nothing.
(:test)
function stationStopOnThePhoneStopsTheWatch(logger as Logger) as Boolean {
    var c = StationFixtures.underground();
    Test.assert(c.recorder.isRecording());
    c.onMessage({"t" => "stop", "end" => 1});
    Test.assert(c.guidance.route == null);
    Test.assert(c.recorder.hasSession() && !c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    c.onMessage({"t" => "stop", "end" => 1});
    Test.assert(c.recorder.hasSession() && !c.recorder.isRecording());
    // The stop of a free ride names it.
    var free = new NavController();
    free.onMessage({"t" => "free", "fid" => 5, "ride" => 0});
    Test.assert(free.recorder.isRecording());
    free.onMessage({"t" => "stop", "end" => 1, "fid" => 4});
    Test.assert(free.recorder.isRecording());
    free.onMessage({"t" => "stop", "end" => 1, "fid" => 5});
    Test.assert(!free.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    return true;
}

//! A made-up minute on the stairs: 6 m down is a floor, but only once the
//! pressure holds still, and a train's 40 Pa gust is not.
(:test)
function feelCountsStepsAndFloors(logger as Logger) as Boolean {
    var f = new Feel();
    f.running = true;
    var t = 1000;
    for (var i = 0; i < 6; i++) {
        f.sample(t, 500, 101000.0f, 5);
        t++;
    }
    f.mark();
    Test.assertEqual(f.climbed(), 0.0f);
    for (var i = 1; i <= 20; i++) {
        f.sample(t, 500 + i * 2, 101000.0f + i * 3.6f, 60);
        t++;
        Test.assertEqual(f.climbed(), 0.0f);
    }
    Test.assertEqual(f.stepsSinceMark(), 40);
    Test.assertEqual(f.steps(10), 20);
    for (var i = 0; i < 4; i++) {
        f.sample(t, 540, 101072.0f, 5);
        t++;
    }
    Test.assert(Fixtures.near(f.climbed(), -6.0f, 0.1f));
    f.mark();
    f.sample(t, 540, 101112.0f, 5);
    t++;
    f.sample(t, 540, 101072.0f, 5);
    t++;
    Test.assertEqual(f.climbed(), 0.0f);
    // The day's steps start over at midnight.
    f.sample(t, 3, 101072.0f, 5);
    t++;
    return f.steps(10) == 0;
}

//! Two minutes of a train: 60 s running, 25 s at a stop, running again.
(:test)
function feelNoticesAStop(logger as Logger) as Boolean {
    var f = new Feel();
    f.running = true;
    var felt = [] as Array<Number>;
    for (var t = 0; t < 150; t++) {
        var still = t >= 60 && t < 85;
        // Never the same twice, as on a wrist.
        f.sample(t, 0, -1.0f, (still ? 6 : 40) + t % 5);
        var at = f.stopped();
        if (at >= 0) {
            felt.add(at);
        }
    }
    Test.assertEqual(felt.size(), 1);
    logger.debug("felt at " + felt[0]);
    return (felt[0] - 60).abs() <= 4;
}

//! A minute goes to the phone as four bytes a second.
(:test)
function feelSendsAMinute(logger as Logger) as Boolean {
    var f = new Feel();
    f.running = true;
    for (var t = 0; t < 59; t++) {
        f.sample(t, t, 101000.0f - t, 300);
    }
    f.note(10, Feel.STOP_FELT, 2);
    Test.assert(f.message(1, 0, false) == null);
    f.sample(59, 59, 100000.0f, 7);
    var message = f.message(1, 0, false) as Dictionary;
    Test.assertEqual(message["at"] as Number, 0);
    Test.assertEqual(message["p"] as Number, 101000);
    Test.assertEqual((message["ev"] as Array).size(), 1);
    var bytes = Codec.fromBase64(message["d"] as String);
    Test.assertEqual(bytes.size(), 240);
    Test.assertEqual(Codec.int16(bytes, 58 * 4), -58);
    Test.assertEqual(bytes[58 * 4 + 2], 255);
    Test.assertEqual(Codec.int16(bytes, 59 * 4), -1000);
    // Nothing twice.
    return f.message(1, 0, true) == null;
}
