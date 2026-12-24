import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Test;
import Toybox.Time;

(:test)
function controllerFollowsPhoneMessages(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]],
        [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]));
    Test.assert(c.guidance.route != null);
    Test.assert(c.projection != null);
    Test.assertEqual(c.currentToast() as String, "Route received: walk");

    // Each chunk holds whole streets and shows as it arrives, in any order;
    // the hello names the set only once all of it is in.
    var main = Fixtures.street(StreetKind.MAIN, [[0, -50], [0, 300]]);
    var minor = Fixtures.street(StreetKind.MINOR, [[-50, 200], [300, 200]]);
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 1, "of" => 2, "n" => 4, "data" => Fixtures.base64(minor)});
    var streets = c.streets as Streets;
    Test.assertEqual(streets.size(), 1);
    Test.assertEqual(c.helloMessage()["sid"] as Number, -1);
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 0, "of" => 2, "n" => 4, "data" => Fixtures.base64(main)});
    Test.assert(c.streets == streets);
    Test.assertEqual(streets.size(), 2);
    Test.assert(streets.isIndexed());
    Test.assertEqual(c.helloMessage()["sid"] as Number, 4);
    var meta = Application.Storage.getValue("streets") as Array<Number>;
    Test.assertEqual(meta[0], 4);
    Test.assertEqual(meta[1], 2);
    Test.assertEqual(meta[2], 4);

    c.onMessage({"t" => "stop"});
    Test.assert(c.guidance.route == null);
    Test.assert(c.streets == null);
    Test.assert(Application.Storage.getValue("route") == null);
    Test.assert(Application.Storage.getValue("streets.1") == null);
    return true;
}

(:test)
function controllerSwitchesToALargeStreetSetOnceIndexed(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[2, TurnCode.ARRIVE, ""]]));
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 0, "of" => 1,
        "data" => Fixtures.base64(Fixtures.street(StreetKind.MAIN, [[0, -50], [0, 300]]))});
    Test.assertEqual((c.streets as Streets).id, 4);
    // The old set goes at once, since two full sets do not fit in memory;
    // the new one shows what is indexed so far, a step at a time.
    c.onMessage(Fixtures.largeStreetsMessage(5));
    var streets = c.streets as Streets;
    Test.assertEqual(streets.id, 5);
    Test.assert(streets.size() < 9);
    c.indexStreets();
    Test.assertEqual(streets.size(), 9);
    Test.assert(streets.isIndexed());
    return true;
}

//! A hello that crosses the transfer makes the phone send the set again; the
//! copy must not drop and index the set the watch already shows.
(:test)
function controllerIgnoresAStreetSetItHolds(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[2, TurnCode.ARRIVE, ""]]));
    c.onMessage(Fixtures.largeStreetsMessage(5));
    // A copy while the set is still being indexed, then once it shows.
    c.onMessage(Fixtures.largeStreetsMessage(5));
    c.indexStreets();
    var shown = c.streets as Streets;
    Test.assertEqual(shown.id, 5);
    c.onMessage(Fixtures.largeStreetsMessage(5));
    return c.streets == shown;
}

//! A hello during a transfer lists the chunks already in, so the phone
//! sends only the rest; with no set arriving it lists none.
(:test)
function controllerListsTheChunksItHoldsInItsHello(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.helloMessage().hasKey("psid"));
    c.onMessage({"t" => "streets", "sid" => 7, "seq" => 0, "of" => 3, "data" => "AAAA"});
    c.onMessage({"t" => "streets", "sid" => 7, "seq" => 2, "of" => 3, "data" => "AAAA"});
    var hello = c.helloMessage();
    Test.assertEqual(hello["sid"] as Number, -1);
    Test.assertEqual(hello["psid"] as Number, 7);
    var have = hello["have"] as Array<Number>;
    Test.assertEqual(have.size(), 2);
    Test.assertEqual(have[0], 0);
    Test.assertEqual(have[1], 2);
    c.stopNavigation(false);
    return !c.helloMessage().hasKey("psid");
}

(:test)
function controllerDropsAStreetSetBeingIndexedWhenStopped(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[2, TurnCode.ARRIVE, ""]]));
    c.onMessage(Fixtures.largeStreetsMessage(5));
    c.onMessage({"t" => "stop"});
    c.indexStreets();
    Test.assert(c.streets == null);
    return true;
}

(:test)
function controllerAnnouncesTheExtraDistanceOfANewRoute(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var walk = [[0, 100, 0], [50, 100, 1], [80, 100, 12]];
    for (var i = 0; i < walk.size(); i++) {
        var p = grid.toDegrees(walk[i][0].toFloat(), walk[i][1].toFloat());
        c.updatePosition(p[0], p[1], null, 1.4f, walk[i][2]);
    }
    Test.assert(c.guidance.isOffRoute);
    // 300 m were left; 80 m walked off the route plus a new 310 m route is 90 m more.
    c.onMessage(Fixtures.routeMessage(2, [[80, 100], [80, 200], [200, 200], [200, 290]], [[3, TurnCode.ARRIVE, ""]]));
    logger.debug("toast " + c.currentToast());
    Test.assertEqual(c.currentToast() as String, "New route +90 m");
    Test.assert(!c.guidance.isOffRoute);
    c.stopNavigation(false);
    return true;
}

(:test)
function controllerIgnoresMessagesWithoutAType(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage({"x" => 1});
    c.onMessage({"t" => "nonsense"});
    return c.guidance.route == null;
}

(:test)
function controllerZoomStopsAtTheEnds(logger as Logger) as Boolean {
    var c = new NavController();
    Test.assert(c.zoom(true));
    Test.assert(c.zoom(true));
    Test.assert(!c.zoom(true));
    Test.assertEqual(c.scale(), 2.4f);
    Application.Storage.deleteValue("zoom");
    return true;
}

(:test)
function controllerAnswersLocateWithoutAFix(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    // "Reroute now" before the first GPS fix cannot send a position.
    c.onMessage({"t" => "locate"});
    Test.assertEqual(c.currentToast() as String, "No GPS fix yet");
    c.stopNavigation(false);
    return true;
}

(:test)
function controllerShowsArrivalUntilBack(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var walk = [[0, 0, 0], [0, 100, 70], [0, 190, 135]];
    for (var i = 0; i < walk.size(); i++) {
        var p = grid.toDegrees(walk[i][0].toFloat(), walk[i][1].toFloat());
        c.updatePosition(p[0], p[1], null, 1.4f, walk[i][2]);
        Test.assertEqual(c.showsArrival(), i == walk.size() - 1);
        Test.assert(c.gpsOn);
    }
    // Paused there, GPS stays on until the recording ends, as in Garmin's
    // own activities.
    c.pauseRecording();
    Test.assert(c.gpsOn);
    c.dismissArrival();
    Test.assert(!c.showsArrival());
    // A new route for the same walk shows the next arrival again.
    c.onMessage(Fixtures.routeMessage(2, [[0, 190], [100, 190]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.showsArrival());
    var p = grid.toDegrees(95.0f, 190.0f);
    c.updatePosition(p[0], p[1], null, 1.4f, 200);
    Test.assert(!c.showsArrival());
    c.resumeRecording();
    c.updatePosition(p[0], p[1], null, 1.4f, 201);
    Test.assert(c.showsArrival());
    c.stopNavigation(false);
    Test.assert(!c.showsArrival());
    return c.gpsOn;
}

(:test)
function controllerSwitchesToRidingWithTheRoute(logger as Logger) as Boolean {
    Application.Storage.deleteValue("zoom");
    Application.Storage.deleteValue("zoom.ride");
    var c = new NavController();
    c.applyGps(c.millis());
    c.timerShift += c.GPS_SETTLE_MS;
    var ride = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    ride["cfg"] = [30, 5, 120, 1, 1, 1];
    c.onMessage(ride);
    Test.assert(c.riding);
    Test.assertEqual(c.currentToast() as String, "Route received: ride");
    // A route from an older phone cannot change the satellite setting.
    Test.assert(c.gpsRunning);
    Test.assert(c.gpsConfiguration() == Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5);
    Test.assertEqual(c.guidance.alertMetres, 120.0f);
    Test.assertEqual(c.guidance.offRouteSeconds, 5);
    Test.assertEqual(c.guidance.turnNowMetres, 35.0f);
    Test.assertEqual(c.scale(), 0.75f);
    Test.assertEqual(c.activityWord(), "ride");
    // Riding keeps its own zoom; a walk goes back to the walking one.
    Test.assert(c.zoom(false));
    Test.assertEqual(c.scale(), 0.5f);
    c.onMessage(Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.riding);
    Test.assertEqual(c.scale(), 1.1f);
    Test.assertEqual(c.guidance.turnNowMetres, 12.0f);
    // The recording started as a ride, and stays one.
    Test.assertEqual(c.activityWord(), "ride");
    Test.assert(c.recordsRide());
    c.stopNavigation(false);
    Application.Storage.deleteValue("zoom.ride");
    return true;
}

(:test)
function controllerRedrawsOnlyWhenTheScreenChanges(logger as Logger) as Boolean {
    Application.Storage.deleteValue("zoom");
    var c = new NavController();
    c.phoneOverride = false;
    // Before a route only the first fix changes the waiting page.
    Test.assert(c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 0));
    Test.assert(c.gpsReady);
    Test.assert(!c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 1));

    // The turn 100 m ahead is on the map, so the finest threshold applies.
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 100], [200, 100]],
        [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    // "Route received" would keep the screen redrawing until it goes.
    c.toast = null;
    // At 1.1 px per metre: the first fix draws, standing still does not,
    // 1 m (1.1 px) does not, 2 m more (3.3 px from the last drawing) does.
    var fixes = [[0.0f, 10.0f, true], [0.0f, 10.0f, false], [0.0f, 11.0f, false], [0.0f, 13.0f, true]];
    for (var i = 0; i < fixes.size(); i++) {
        var p = grid.toDegrees(fixes[i][0] as Float, fixes[i][1] as Float);
        var drawn = c.updatePosition(p[0], p[1], 0.0f, 1.4f, 10 + i);
        logger.debug("fix " + i + " drawn " + drawn);
        Test.assertEqual(drawn, fixes[i][2] as Boolean);
    }
    var here = grid.toDegrees(0.0f, 13.0f);
    // On the route a GPS course 5° off it leaves the map facing along it;
    // 40° off turns the map half way, which redraws.
    Test.assert(!c.updatePosition(here[0], here[1], 0.087f, 1.4f, 20));
    Test.assert(c.updatePosition(here[0], here[1], 0.7f, 1.4f, 21));
    // The data page's timer runs, so it redraws on every fix.
    c.showData = true;
    Test.assert(c.updatePosition(here[0], here[1], 0.7f, 1.4f, 22));
    c.stopNavigation(false);
    return true;
}

//! Standing still, the map ignores GPS wander under 4 m; walking towards a
//! turn that is off the top of the map, it waits for a 3 px move.
(:test)
function controllerSkipsSmallRedraws(logger as Logger) as Boolean {
    Application.Storage.deleteValue("zoom");
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 600], [200, 600]], [[1, TurnCode.RIGHT, ""], [2, TurnCode.ARRIVE, ""]]));
    c.toast = null;
    var grid = c.projection as Geo.Projection;
    var p = grid.toDegrees(0.0f, 10.0f);
    Test.assert(c.updatePosition(p[0], p[1], 0.0f, 1.4f, 0));
    // At a standstill: 3 m of wander does not redraw, 5 m does.
    p = grid.toDegrees(0.0f, 13.0f);
    Test.assert(!c.updatePosition(p[0], p[1], 0.0f, 0.2f, 1));
    p = grid.toDegrees(0.0f, 15.0f);
    Test.assert(c.updatePosition(p[0], p[1], 0.0f, 0.2f, 2));
    // Walking, with the turn 580 m ahead (640 px at 1.1 px per metre): 2 m
    // (2.2 px) does not redraw, 1 m more (3.3 px from the last drawing) does.
    p = grid.toDegrees(0.0f, 17.0f);
    Test.assert(!c.updatePosition(p[0], p[1], 0.0f, 1.4f, 3));
    p = grid.toDegrees(0.0f, 18.0f);
    Test.assert(c.updatePosition(p[0], p[1], 0.0f, 1.4f, 4));
    c.stopNavigation(false);
    return true;
}

//! GPS courses wander by a few degrees from fix to fix. On the route the map
//! faces along it and turns only where the route turns; off it, the map
//! follows the course half way on each fix.
(:test)
function controllerKeepsTheMapSteadyOnTheRoute(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[1, TurnCode.RIGHT, ""], [2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var noise = [0.1f, -0.15f, 0.05f, -0.2f] as Array<Float>;
    for (var i = 0; i < noise.size(); i++) {
        var p = grid.toDegrees(1.0f, 20.0f + 2 * i);
        c.updatePosition(p[0], p[1], noise[i], 1.4f, i);
        Test.assertEqual(c.heading, 0.0f);
    }
    // Round the corner: the map faces east along the second segment.
    var p = grid.toDegrees(50.0f, 201.0f);
    c.updatePosition(p[0], p[1], 1.4f, 1.4f, 10);
    Test.assert(Fixtures.near(c.heading, Math.PI / 2, 0.001f));
    // 60 m off the route: half way from east to the course of north-east.
    p = grid.toDegrees(60.0f, 260.0f);
    c.updatePosition(p[0], p[1], 0.785f, 1.4f, 11);
    Test.assert(Fixtures.near(c.heading, (Math.PI / 2 + 0.785f) / 2, 0.001f));
    // Across north: from 10° west of north to 10° east comes out at north.
    c.heading = -0.175f;
    c.updatePosition(p[0], p[1], 0.175f, 1.4f, 12);
    Test.assert(Fixtures.near(c.heading, 0.0f, 0.001f));
    c.heading = 3.0f;
    c.updatePosition(p[0], p[1], -3.0f, 1.4f, 13);
    return Fixtures.near(c.heading.abs(), Math.PI, 0.01f);
}

//! The wait between reroute requests doubles while the phone does not
//! answer, up to 2 minutes; a new route starts it again at 20 s.
(:test)
function controllerWaitsLongerForAPhoneThatDoesNotAnswer(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    var waits = [20, 20, 40, 80, 120, 120];
    for (var i = 0; i < waits.size(); i++) {
        c.reroutesUnanswered = i;
        Test.assertEqual(c.rerouteWait(), waits[i]);
    }
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assertEqual(c.reroutesUnanswered, 0);
    c.reroutesUnanswered = 3;
    c.stopNavigation(false);
    return c.reroutesUnanswered == 0;
}

//! The phone sends the route again under its id once it has found street
//! names: the names change, and nothing else does, so no alert repeats.
(:test)
function controllerTakesNamesForTheRouteItFollows(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    var points = [[0, 0], [0, 200], [200, 200]];
    c.onMessage(Fixtures.routeMessage(7, points, [[1, TurnCode.RIGHT, ""], [2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    // 40 m before the turn: the first alert.
    var p = grid.toDegrees(0.0f, 160.0f);
    c.updatePosition(p[0], p[1], 0.0f, 1.4f, 0);
    c.toast = null;
    var route = c.guidance.route;
    c.onMessage(Fixtures.routeMessage(7, points, [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]));
    Test.assert(c.guidance.route == route);
    Test.assertEqual((c.guidance.upcomingTurn() as Turn).name, "Lindenstraat");
    Test.assert(c.toast == null);
    // The first alert does not come again, as it would for a new route.
    Test.assertEqual(c.guidance.update(0.0f, 165.0f, 1), GuidanceEvent.NONE);
    // Another id is a new route.
    c.onMessage(Fixtures.routeMessage(8, points, [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]));
    Test.assert(c.guidance.route != route);
    c.stopNavigation(false);
    return true;
}

(:test)
function controllerKnowsTheVersionOfItsBuild(logger as Logger) as Boolean {
    // The Makefile writes monova's version, such as "0.6.0", into the build.
    var version = new NavController().version();
    logger.debug("version " + version);
    Test.assert(version.length() >= 5);
    var first = version.toCharArray()[0];
    Test.assert(first >= '0' && first <= '9');
    Test.assert(version.find(".") != null);
    return true;
}

//! After a stop from the phone the route and the fix go. The recording
//! carries on as a free one, so a fix grows the track on the walk's grid
//! without redrawing (the free page redraws every second, tick). Once no
//! recording runs, the waiting page shows: a fix neither sets a grid nor
//! grows the track.
(:test)
function controllerForgetsTheWalkWhenStopped(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var p = grid.toDegrees(0.0f, 10.0f);
    Test.assert(c.updatePosition(p[0], p[1], 0.0f, 1.4f, 1));
    c.onMessage({"t" => "stop"});
    Test.assert(c.projection == null);
    Test.assert(!c.hasFix);
    Test.assert(c.guidance.route == null);
    Test.assert(c.isFree());
    var q = grid.toDegrees(0.0f, 30.0f);
    Test.assert(!c.updatePosition(q[0], q[1], 0.0f, 1.4f, 2));
    Test.assert((c.projection as Geo.Projection).hasOrigin(Fixtures.LAT0, Fixtures.LON0));
    Test.assertEqual(c.track.xs.size(), 2);
    Test.assert((c.track.ys[1] - 30.0f).abs() < 1.0f);
    c.recorder.discard();
    c.stopNavigation(false);
    var r = grid.toDegrees(0.0f, 60.0f);
    Test.assert(!c.updatePosition(r[0], r[1], 0.0f, 1.4f, 3));
    Test.assert(c.projection == null);
    // The track stays for a walk that replaces this one.
    return c.track.xs.size() == 2;
}

//! A walk the phone sends after its Stop joins the recording that carries
//! on: on the same grid the track stays as it is, and on another grid it
//! moves to that grid. Without a recording, a walk starts a new track.
(:test)
function controllerKeepsTheTrackForAWalkOnTheSameGrid(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var p = grid.toDegrees(0.0f, 10.0f);
    c.updatePosition(p[0], p[1], 0.0f, 1.4f, 1);
    p = grid.toDegrees(0.0f, 30.0f);
    c.updatePosition(p[0], p[1], 0.0f, 1.4f, 2);
    Test.assertEqual(c.track.xs.size(), 2);
    c.onMessage({"t" => "stop"});
    c.onMessage(Fixtures.routeMessage(2, [[0, 30], [300, 30]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assertEqual(c.track.xs.size(), 2);
    Test.assert((c.track.ys[1] - 30.0f).abs() < 0.01f);
    c.stopNavigation(false);
    var moved = Fixtures.routeMessage(3, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    moved["lat0"] = 52.4d;
    c.onMessage(moved);
    Test.assertEqual(c.track.xs.size(), 2);
    // The moved point is the same place on the new grid.
    var back = new Geo.Projection(52.4d, Fixtures.LON0).toDegrees(c.track.xs[1], c.track.ys[1]);
    Test.assert((back[0] - p[0]).abs() < 0.00001d && (back[1] - p[1]).abs() < 0.00001d);
    c.recorder.discard();
    c.stopNavigation(false);
    var other = Fixtures.routeMessage(4, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    other["lat0"] = 52.5d;
    c.onMessage(other);
    return c.track.xs.size() == 0;
}

//! A smaller street set replaces a bigger one without leaving the bigger
//! one's extra chunks behind.
(:test)
function controllerStoresOnlyTheCurrentStreetSet(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[2, TurnCode.ARRIVE, ""]]));
    var street = Fixtures.base64(Fixtures.street(StreetKind.MAIN, [[0, -50], [0, 300]]));
    for (var seq = 0; seq < 3; seq++) {
        c.onMessage({"t" => "streets", "sid" => 4, "seq" => seq, "of" => 3, "data" => street});
    }
    Test.assert(Application.Storage.getValue("streets.2") != null);
    c.onMessage({"t" => "streets", "sid" => 5, "seq" => 0, "of" => 1, "data" => street});
    var meta = Application.Storage.getValue("streets") as Array<Number>;
    Test.assertEqual(meta[0], 5);
    Test.assertEqual(meta[1], 1);
    Test.assert(Application.Storage.getValue("streets.1") == null);
    Test.assert(Application.Storage.getValue("streets.2") == null);
    c.stopNavigation(false);
    return Application.Storage.getValue("streets.0") == null;
}

//! A message with a field of the wrong type is dropped, not a crash.
(:test)
function controllerDropsMalformedMessages(logger as Logger) as Boolean {
    var c = new NavController();
    var route = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["lat0"] = "52.3";
    c.onMessage(route);
    Test.assert(c.guidance.route == null);
    route = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE]]);
    c.onMessage(route);
    Test.assert(c.guidance.route == null);
    // A roundabout's exit must be a number too.
    route = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.STRAIGHT, "Exit 2", "2", 0], [1, TurnCode.ARRIVE, ""]]);
    c.onMessage(route);
    Test.assert(c.guidance.route == null);
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(c.guidance.route != null);
    c.onMessage({"t" => "streets", "sid" => "4", "seq" => 0, "of" => 1, "data" => ""});
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 0, "of" => 1, "data" => 7});
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 0, "of" => 0, "data" => ""});
    Test.assert(c.streets == null);
    c.stopNavigation(false);
    return true;
}

//! A toast leaves the screen once its time is up, even with no fix to
//! redraw it (the phone check calls this every 5 seconds).
(:test)
function controllerClearsAnExpiredToast(logger as Logger) as Boolean {
    var c = new NavController();
    var now = c.millis() / 1000;
    c.showToast("Navigation ended");
    Test.assert(!c.clearExpiredToast(now));
    Test.assertEqual(c.currentToast() as String, "Navigation ended");
    Test.assert(c.clearExpiredToast(now + 6));
    Test.assert(c.toast == null);
    return !c.clearExpiredToast(now + 7);
}

//! From the first alert (50 m on foot) the map zooms in so the turn sits
//! 100 px above the walker, up to 2.4 px per metre, holds that until 20 m
//! past the turn, and then goes back to the chosen zoom, which never changes.
(:test)
function controllerZoomsInAtAJunction(logger as Logger) as Boolean {
    Application.Storage.deleteValue("zoom");
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]],
        [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    // [x, y, scale]: 100 m before the turn, 50 m (the first alert), 30 m,
    // 15 m past it, and 30 m past it.
    var walk = [[0, 100, 1.1f], [0, 150, 2.0f], [0, 170, 2.4f], [15, 200, 2.4f], [30, 200, 1.1f]];
    for (var i = 0; i < walk.size(); i++) {
        var p = grid.toDegrees(walk[i][0].toFloat(), walk[i][1].toFloat());
        c.updatePosition(p[0], p[1], null, 1.4f, i * 10);
        logger.debug("fix " + i + " scale " + c.scale());
        Test.assert(Fixtures.near(c.scale(), walk[i][2] as Float, 0.01f));
    }
    Test.assertEqual(c.zoomIndex, 3);
    c.stopNavigation(false);
    return true;
}

//! The seventh "cfg" value picks dark or light colours; a phone before 0.13
//! sends six values, and a value the watch does not know means Auto.
(:test)
function controllerTakesTheColoursFromThePhone(logger as Logger) as Boolean {
    var c = new NavController();
    var route = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 10, 50, 1, 0, 0, 2];
    c.onMessage(route);
    Test.assert(c.light);
    route = Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 10, 50, 1, 0, 0, 1];
    c.onMessage(route);
    Test.assert(!c.light);
    route = Fixtures.routeMessage(3, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 10, 50, 1, 0, 0];
    c.onMessage(route);
    Test.assertEqual(c.colours, c.COLOURS_AUTO);
    route = Fixtures.routeMessage(4, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 10, 50, 1, 0, 0, 7];
    c.onMessage(route);
    Test.assertEqual(c.colours, c.COLOURS_AUTO);
    c.stopNavigation(false);
    return true;
}

//! The eighth "cfg" value, in centimetres per second, starts the time left
//! at the walker's own speed; a phone before 0.24 sends seven values, and
//! the watch starts at the mode's average.
(:test)
function controllerStartsTheTimeLeftAtThePhonesSpeed(logger as Logger) as Boolean {
    var c = new NavController();
    var route = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 5, 120, 1, 1, 0, 0, 515];
    c.onMessage(route);
    Test.assertEqual(c.usualSpeed, 5.15f);
    var speed = c.travelSpeed();
    Test.assert(speed > 5.14f && speed < 5.16f);
    route = Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 5, 120, 1, 1, 0, 0];
    c.onMessage(route);
    Test.assertEqual(c.usualSpeed, Format.RIDING_SPEED);
    route = Fixtures.routeMessage(3, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    route["cfg"] = [30, 10, 50, 1];
    c.onMessage(route);
    Test.assertEqual(c.usualSpeed, Format.WALKING_SPEED);
    c.stopNavigation(false);
    return true;
}

//! After a walk GPS stays on until the app closes, at most two minutes, and
//! a new route within them carries on with it, without a switch off and on.
(:test)
function controllerKeepsGpsOnWhileTheSummaryShows(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(c.gpsRunning);
    var before = c.millis();
    c.finishWalk(false);
    var after = c.millis();
    Test.assert(!c.gpsOn);
    c.checkGps(before + c.GPS_SUMMARY_MS - 1);
    Test.assert(c.gpsRunning);
    // Left open, the page switches it off.
    c.checkGps(after + c.GPS_SUMMARY_MS);
    Test.assert(!c.gpsRunning);

    c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.finishWalk(false);
    c.onMessage(Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(c.gpsOn);
    c.checkGps(c.millis() + c.GPS_SETTLE_MS);
    return c.gpsRunning;
}

//! GPS switches on or off at most once every GPS_SETTLE_MS; a change in
//! between waits for the timer (checkGps). After GPS went off, on and off
//! at once, the FR255 later sent no fixes at all.
(:test)
function controllerSwitchesGpsAtMostOnceInTwoSeconds(logger as Logger) as Boolean {
    var c = new NavController();
    var t = c.millis();
    c.applyGps(t);
    Test.assert(c.gpsRunning);
    c.setGps(false);
    Test.assert(!c.gpsOn);
    Test.assert(c.gpsRunning);
    c.checkGps(t + c.GPS_SETTLE_MS - 1);
    Test.assert(c.gpsRunning);
    c.checkGps(t + c.GPS_SETTLE_MS);
    Test.assert(!c.gpsRunning);
    c.setGps(true);
    Test.assert(!c.gpsRunning);
    t += 2 * c.GPS_SETTLE_MS;
    c.checkGps(t);
    Test.assert(c.gpsRunning);
    // Off and on again before the timer came: GPS never stopped.
    c.setGps(false);
    c.setGps(true);
    c.checkGps(t + c.GPS_SETTLE_MS);
    return c.gpsRunning;
}

//! GPS that sends no event for GPS_SILENT_MS after it starts restarts once,
//! then searches undisturbed for GPS_RESTART_MS. On 22 December 2026 a
//! restart every 2 minutes kept interrupting the search.
(:test)
function controllerLetsASilentGpsSearchAfterOneRestart(logger as Logger) as Boolean {
    var c = new NavController();
    var t = c.millis();
    c.applyGps(t);
    c.checkGps(t + c.GPS_SILENT_MS - 1);
    Test.assert(c.gpsRunning);
    t += c.GPS_SILENT_MS;
    c.checkGps(t);
    Test.assert(!c.gpsRunning);
    c.checkGps(t + c.GPS_SETTLE_MS);
    Test.assert(c.gpsRunning);
    for (var after = c.GPS_SETTLE_MS; after < c.GPS_RESTART_MS; after += 10000) {
        c.checkGps(t + after);
        Test.assert(c.gpsRunning);
    }
    c.checkGps(t + c.GPS_RESTART_MS);
    return !c.gpsRunning;
}

//! GPS that goes silent during a ride restarts after GPS_GAP_MS and then
//! every GPS_REGAIN_MS with the same satellites until it is back.
//! On 23 December 2026 the watch tried once
//! and then waited 10 minutes, to the end of the ride.
(:test)
function controllerKeepsTryingToRegainALostGps(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    var t = c.millis() + c.GPS_GAP_MS;
    for (var i = 0; i < 4; i++) {
        c.checkGps(t);
        Test.assert(!c.gpsRunning);
        Test.assert(c.gpsConfiguration() == Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5);
        c.checkGps(t + c.GPS_SETTLE_MS);
        Test.assert(c.gpsRunning);
        c.checkGps(t + c.GPS_REGAIN_MS - 1);
        Test.assert(c.gpsRunning);
        t += c.GPS_REGAIN_MS;
    }
    return true;
}

//! Some receivers keep reporting their last known position after a loss.
(:test)
function controllerRetriesDespiteCachedEvents(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    for (var i = 1; i <= 30; i++) {
        c.timerShift = i * 1000;
        Fixtures.watchFix(c, Position.QUALITY_LAST_KNOWN);
        c.checkGps(c.millis());
        Test.assertEqual(c.gpsRunning, i < 30);
    }
    var text = c.summaryMessage(false)["gps"] as String;
    return text.find("retry 30s no position") != null;
}

//! A recovery lasting from second 40 to second 50 used to delay a new
//! restart until second 330, even though GPS was silent again from 50.
(:test)
function controllerRestartsPromptlyAfterARecovery(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    c.timerShift = 30000;
    c.checkGps(c.millis());
    Test.assert(!c.gpsRunning);
    c.timerShift += c.GPS_SETTLE_MS;
    c.checkGps(c.millis());
    Test.assert(c.gpsRunning);
    for (var i = 40; i <= 50; i++) {
        c.timerShift = i * 1000;
        Fixtures.watchFix(c, Position.QUALITY_USABLE);
    }
    c.timerShift = 79000;
    c.checkGps(c.millis());
    Test.assert(c.gpsRunning);
    c.timerShift = 80000;
    c.checkGps(c.millis());
    Test.assert(!c.gpsRunning);
    var text = c.summaryMessage(false)["gps"] as String;
    Test.assert(text.find("lost watch") != null && text.find("0 events, quality") != null);
    return text.find("retry 30s silent") != null;
}

//! An isolated fix between searches does not cause another rapid restart.
(:test)
function controllerLeavesAnIntermittentSearchRunning(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    c.timerShift = c.GPS_GAP_MS;
    c.checkGps(c.millis());
    c.timerShift += c.GPS_SETTLE_MS;
    c.checkGps(c.millis());
    Test.assert(c.gpsConfiguration() == Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5);
    for (var i = 0; i < 3; i++) {
        c.timerShift += 5000;
        Fixtures.watchFix(c, Position.QUALITY_GOOD);
    }
    c.timerShift += c.GPS_GAP_MS;
    c.checkGps(c.millis());
    return c.gpsRunning;
}

//! A poor fix cannot cut off the phone or count towards recovery.
(:test)
function controllerKeepsPhoneThroughWeakWatchFixes(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    Fixtures.sendPhoneFix(c, 0.001d, 5.0f);
    var before = c.y;
    for (var i = 0; i < 2; i++) {
        c.timerShift += 1000;
        Fixtures.watchFix(c, Position.QUALITY_GOOD);
    }
    Test.assert(c.fromPhone);
    c.timerShift += 1000;
    Fixtures.watchFix(c, Position.QUALITY_POOR);
    c.checkPhoneGps(c.millis());
    Test.assert(c.fromPhone && c.y == before);
    Fixtures.sendPhoneFix(c, 0.002d, 6.0f);
    Test.assert(c.phoneSpeed == 6.0f);
    for (var i = 0; i < 3; i++) {
        c.timerShift += 1000;
        Fixtures.watchFix(c, Position.QUALITY_USABLE);
        c.checkPhoneGps(c.millis());
        Test.assertEqual(c.fromPhone, i < 2);
    }
    Test.assertEqual(c.guidance.lagSeconds, 0.0f);
    return (c.summaryMessage(false)["gps"] as String).find("phone off") != null;
}

//! Poor fixes may still move the map but cannot suppress a request for help.
(:test)
function controllerRequestsPhoneDespitePoorPositions(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    c.startFree(true);
    for (var i = 0; i <= 15; i++) {
        c.timerShift = 1000 * i;
        Fixtures.watchFix(c, Position.QUALITY_POOR);
        c.checkPhoneGps(c.millis());
    }
    Test.assert(c.hasFix);
    return c.phoneGpsAsks == 1;
}

//! The link used 18 seconds of a 20-second lifetime, including for the
//! speed and turn alerts. Waiting another 19 seconds used to show a fix.
(:test)
function controllerExpiresFromMeasurementTime(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    var msg = Fixtures.phonePosition(0.0d, 5.0f);
    var at = c.epochNow() - 18;
    msg["at"] = at;
    c.onMessage(msg);
    Test.assert(c.fromPhone && c.hasFreshFix());
    Test.assert(c.guidance.lagSeconds >= 18.0f && c.guidance.lagSeconds <= 19.0f);
    Test.assert((c.track.ts[0] - at).abs() <= 1);
    c.timerShift += 2000;
    return c.gpsLost() && !c.hasFreshFix();
}

//! The link cannot move the map backwards or revive an old position by
//! delivering it twice. Missing and implausible times cannot guide either.
(:test)
function controllerIgnoresReorderedPhonePositions(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    var msg = Fixtures.phonePosition(0.0d, 5.0f);
    c.onMessage(msg);
    var other = Fixtures.phonePosition(0.001d, 9.0f);
    other["at"] = msg["at"];
    c.onMessage(other);
    other["at"] = c.epochNow() - 10;
    c.onMessage(other);
    other["at"] = c.epochNow() + 60;
    c.onMessage(other);
    other.remove("at");
    c.onMessage(other);
    Test.assertEqual(c.track.xs.size(), 1);
    return c.phoneSpeed == 5.0f;
}

//! A late first reply must not send guidance behind the last usable watch
//! fix. Later weak points can yield to the phone without reversing the track.
(:test)
function controllerKeepsTimeOrderAtHandover(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    c.startFree(true);
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    c.timerShift += c.PHONE_GPS_AFTER_MS;
    c.clockShift += c.PHONE_GPS_AFTER_MS / 1000;
    c.checkPhoneGps(c.millis());
    var msg = Fixtures.phonePosition(0.001d, 5.0f);
    msg["at"] = c.epochNow() - 18;
    c.onMessage(msg);
    Test.assert(!c.fromPhone && c.track.ts.size() == 1);
    c.timerShift += 1000;
    c.clockShift++;
    var weak = new Position.Info();
    weak.accuracy = Position.QUALITY_POOR;
    weak.position = new Position.Location({:latitude => Fixtures.LAT0 + 0.002d, :longitude => Fixtures.LON0, :format => :degrees});
    c.onPosition(weak);
    Test.assertEqual(c.track.ts.size(), 2);
    msg["at"] = c.epochNow() - 4;
    c.onMessage(msg);
    Test.assert(!c.fromPhone && c.track.ts.size() == 2);
    Fixtures.sendPhoneFix(c, 0.003d, 5.0f);
    return c.track.ts.size() == 3;
}

//! The last point still comes from the phone when the walker pauses
//! while waiting for the watch to confirm a recovery.
(:test)
function controllerDiscardsPhoneFixAtPause(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    Fixtures.sendPhoneFix(c, 0.001d, 5.0f);
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    Test.assert(c.fromPhone && c.hasFreshFix());
    c.pauseRecording();
    c.checkPhoneGps(c.millis());
    Test.assert(!c.fromPhone && !c.hasFreshFix() && c.gpsSearching());
    c.resumeRecording();
    Fixtures.watchFix(c, Position.QUALITY_GOOD);
    return c.hasFreshFix();
}

//! A working phone hides the watch warning. If it too goes silent, the
//! warning must appear even if the last position came from the phone.
(:test)
function controllerWarnsWhenBackupAlsoStops(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    c.phoneOverride = false;
    c.timerShift = c.GPS_STUCK_MS;
    Fixtures.sendPhoneFix(c, 0.0d, 5.0f);
    c.checkGps(c.millis());
    Test.assert(!c.gpsStuck && c.gpsHint() == null);
    c.timerShift += c.PHONE_GPS_LOST_MS;
    c.checkGps(c.millis());
    Test.assertEqual(c.gpsHint() as String, "Restart the watch");
    c.pauseRecording();
    Test.assert(c.gpsHint() == null);
    c.resumeRecording();
    Test.assertEqual(c.gpsHint() as String, "Restart the watch");
    Fixtures.sendPhoneFix(c, 0.001d, 5.0f);
    return c.gpsHint() == null;
}

//! A free ride whose watch has no fix asks the phone after
//! PHONE_GPS_AFTER_MS, not before, and ignores a position it did not ask for.
(:test)
function controllerAsksThePhoneOnlyAfterAWait(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = true;
    var t = c.millis();
    c.applyGps(t);
    c.startFree(true);
    c.checkPhoneGps(t + c.PHONE_GPS_AFTER_MS - 1);
    Test.assertEqual(c.phoneGpsAsks, 0);
    // Not asked for: ignored.
    c.onMessage(Fixtures.phonePosition(0.0d, 5.0f));
    Test.assert(!c.fromPhone);
    c.checkPhoneGps(t + c.PHONE_GPS_AFTER_MS);
    return c.phoneGpsAsks == 1;
}

//! The phone's positions move the walker, feed the track, count as distance
//! the activity misses, and stop counting once the watch's own GPS is back.
(:test)
function controllerRidesOnThePhonesPositions(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    Test.assertEqual(c.phoneGpsAsks, 1);
    Test.assert(c.gpsSearching());
    c.onMessage({"t" => "pos", "st" => 2});
    Test.assert(c.phoneGpsNeedsApp());
    Test.assertEqual(c.gpsHint() as String, "Open the phone app");
    Fixtures.sendPhoneFix(c, 0.0d, 5.0f);
    Test.assert(c.fromPhone);
    Test.assert(c.hasFix);
    Test.assert(!c.gpsSearching());
    Test.assert(c.gpsHint() == null);
    Test.assertEqual(c.currentSpeed() as Float, 5.0f);
    Fixtures.sendPhoneFix(c, 0.001d, 5.0f);
    Fixtures.sendPhoneFix(c, 0.002d, 5.0f);
    // Standing still, the wander of a few metres adds nothing.
    Fixtures.sendPhoneFix(c, 0.00203d, 0.0f);
    Fixtures.sendPhoneFix(c, 0.002d, 0.0f);
    Test.assert(Fixtures.near(c.recordedMetres() as Float, 222.4f, 0.5f));
    Test.assert(c.track.xs.size() >= 3);
    Test.assertEqual((c.summaryMessage(false)["sum"] as Dictionary)["dist"] as Number, 222);
    // After three good watch fixes, later phone positions do nothing.
    for (var i = 0; i < 3; i++) {
        c.timerShift += 1000;
        c.updatePosition(Fixtures.LAT0 + 0.003d, Fixtures.LON0, null, 5.0f, i);
    }
    Test.assert(!c.fromPhone);
    var y = c.y;
    Fixtures.sendPhoneFix(c, 0.01d, 5.0f);
    Test.assertEqual(c.y, y);
    // One "stop", and the distance stays.
    c.checkPhoneGps(c.millis() + c.PHONE_SETTLE_MS);
    c.checkPhoneGps(c.millis() + c.PHONE_SETTLE_MS + 1000);
    Test.assertEqual(c.phoneGpsAsks, 1);
    return Fixtures.near(c.recordedMetres() as Float, 333.6f, 0.5f);
}

//! Power saving on the phone stops its GPS: the screens say so while no
//! position comes, and no longer once the phone says it is over. A rough
//! position that still comes moves the walker.
(:test)
function controllerSaysThatThePhoneSavesPower(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    c.onMessage({"t" => "pos", "st" => 3});
    Test.assert(!c.phoneGpsNeedsApp());
    Test.assertEqual(c.gpsHint() as String, "Phone saves power");
    c.onMessage(Fixtures.phonePosition(0.0d, 5.0f));
    Test.assert(c.fromPhone);
    Test.assert(c.gpsHint() == null);
    // Silence again, as for 36 s on 24 December 2026.
    c.timerShift += c.PHONE_GPS_LOST_MS + 1000;
    Test.assertEqual(c.gpsHint() as String, "Phone saves power");
    Test.assertEqual(c.freeLine()[1], FreeLine.WARNING);
    c.onMessage({"t" => "pos", "st" => 1});
    return c.gpsHint() == null;
}

//! The summary tells the phone what GPS did, also in a later hello, and the
//! next recording begins a timeline of its own.
(:test)
function controllerSendsTheGpsTimelineWithTheSummary(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 5.0f, 0);
    c.checkGps(c.millis() + c.GPS_LOST_MS - 1000);
    c.checkGps(c.millis() + c.GPS_LOST_MS);
    c.checkGps(c.millis() + c.GPS_LOST_MS + 1000);
    var text = c.summaryMessage(false)["gps"] as String;
    logger.debug(text);
    Test.assertEqual(text.find(c.version() + ";") as Number, 0);
    var asked = text.find(" phone asked") as Number;
    var fix = text.find(" fix") as Number;
    var lost = text.find(" lost") as Number;
    Test.assert(asked < fix && fix < lost);
    // Lost is noted once.
    Test.assert((text.substring(lost + 5, null) as String).find(" lost") == null);
    c.finishWalk(false);
    Test.assertEqual(c.helloMessage()["gps"] as String, text);
    var next = c.summaryMessage(false)["gps"] as String;
    c.summaryDelivered((c.summary as Dictionary)["end"] as Number);
    return next.find(" lost") == null && next.find("on since the last recording") != null;
}

//! A long recording's timeline keeps how GPS started and the latest, within
//! its limit.
(:test)
function gpsTimelineDropsTheOldestButTheStart(logger as Logger) as Boolean {
    var t = new GpsTimeline();
    t.add("10:00:00", "on");
    t.add("10:00:15", "fix");
    Test.assertEqual(t.text(), "10:00:00 on;10:00:15 fix");
    for (var i = 0; i < 200; i++) {
        t.add("11:00:00", "lost " + i);
    }
    var text = t.text();
    Test.assert(text.length() <= t.MAX_CHARS + 2);
    Test.assertEqual(text.find("10:00:00 on;10:00:15 fix;11:00:00 lost 0;11:00:00 lost 1;…;") as Number, 0);
    Test.assert(text.find("lost 199") != null);
    t.clear();
    return t.text().equals("");
}

//! The free ride's messages fit the bar in a readable size, and its widest
//! numbers fit left of the time.
(:test)
function freeRideTextsFit(logger as Logger) as Boolean {
    var bitmap = Graphics.createBufferedBitmap({:width => 10, :height => 10}).get() as Graphics.BufferedBitmap;
    var dc = bitmap.getDc();
    var view = new MapView(new NavController());
    var texts = ["Open phone app", "Phone power save", "Restart watch", "Finding GPS…", "Phone GPS", "Walk paused", "No phone", "Sending to phone"];
    for (var i = 0; i < texts.size(); i++) {
        Test.assertMessage(view.barFont(dc, texts[i]) != Graphics.FONT_XTINY, texts[i]);
    }
    var speed = dc.getTextWidthInPixels("88.8", Graphics.FONT_NUMBER_MEDIUM);
    var pace = dc.getTextWidthInPixels("58:58", Graphics.FONT_NUMBER_MILD);
    var far = dc.getTextWidthInPixels("888.8", Graphics.FONT_NUMBER_MILD);
    logger.debug("speed " + speed + ", pace " + pace + ", distance " + far);
    return speed <= view.DATA_WIDTH && pace <= view.DATA_WIDTH && far <= view.DATA_WIDTH;
}

//! A position that waited too long on the link, or a broken one, is not used.
(:test)
function controllerIgnoresAnOldPhonePosition(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    var old = Fixtures.phonePosition(0.0d, 5.0f);
    old["at"] = c.epochNow() - 60;
    c.onMessage(old);
    Test.assert(!c.fromPhone);
    c.onMessage({"t" => "pos", "lat" => "52", "lon" => 4.9d});
    return !c.fromPhone;
}

//! While the phone does not answer, the watch asks every PHONE_GPS_RETRY_MS
//! and says to open the phone app; paused, it needs no position.
(:test)
function controllerAsksToOpenThePhoneApp(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = true;
    var t = c.millis();
    c.applyGps(t);
    c.startFree(true);
    // The time the hint goes by.
    c.timerShift = 60000;
    c.checkPhoneGps(t + c.PHONE_GPS_AFTER_MS);
    c.checkPhoneGps(t + c.PHONE_GPS_AFTER_MS + c.PHONE_GPS_RETRY_MS - 1);
    Test.assertEqual(c.phoneGpsAsks, 1);
    c.checkPhoneGps(t + c.PHONE_GPS_AFTER_MS + c.PHONE_GPS_RETRY_MS);
    Test.assertEqual(c.phoneGpsAsks, 2);
    Test.assertEqual(c.gpsHint() as String, "Open the phone app");
    c.recorder.pause();
    c.checkPhoneGps(t + c.PHONE_GPS_AFTER_MS + 2 * c.PHONE_GPS_RETRY_MS);
    Test.assertEqual(c.phoneGpsAsks, 2);
    return c.gpsHint() == null;
}

//! The watch's timer rolls over to negative about 25 days after a restart;
//! the time between two of its values must not.
(:test)
function controllerCountsTimeAcrossTheTimersRollOver(logger as Logger) as Boolean {
    Test.assertEqual(NavController.elapsedMs(-2147483000, 2147483000), 1296);
    Test.assertEqual(NavController.elapsedMs(-1000000, -1003000), 3000);
    var c = new NavController();
    var t = c.millis();
    Test.assert(t >= 0 && t < 5000);
    c.applyGps(t);
    return c.gpsRunning;
}

//! A last-known position cannot clear the restart warning. A usable fix
//! clears it, and a second long silence brings it back during the ride.
(:test)
function controllerWarnsAgainDuringARide(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.applyGps(c.millis());
    c.startFree(true);
    c.timerShift = c.GPS_STUCK_MS - 1000;
    c.checkGps(c.millis());
    Test.assert(!c.gpsStuck);
    c.timerShift += 1000;
    c.checkGps(c.millis());
    Test.assert(c.gpsStuck);
    var info = new Position.Info();
    info.accuracy = Position.QUALITY_LAST_KNOWN;
    c.onPosition(info);
    Test.assert(c.gpsStuck);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 5.0f, 0);
    Test.assert(!c.gpsStuck);
    c.timerShift += c.GPS_STUCK_MS;
    c.checkGps(c.millis());
    Test.assertEqual(c.gpsHint() as String, "Restart the watch");
    return c.gpsStuck;
}

//! The GPS ring shows until the first fix, with or without a route.
(:test)
function controllerSearchesForGpsUntilTheFirstFix(logger as Logger) as Boolean {
    var c = new NavController();
    Test.assert(c.gpsSearching());
    Test.assert(!c.gpsLost());
    Test.assert(c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 0));
    Test.assert(!c.gpsSearching());
    Test.assert(!c.gpsLost());
    c.setGps(false);
    return !c.gpsSearching();
}

(:test)
function controllerPausesTheRecordingForARide(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.tripMessage(RIDE_T0));
    var grid = c.projection as Geo.Projection;
    Test.assert(c.recorder.isRecording());
    // [x, y, seconds after t0]: at the stop, aboard, the stop before, get off, walking on.
    var fixes = [[0.0f, 70.0f, 10], [0.0f, 160.0f, 330], [0.0f, 760.0f, 500], [0.0f, 905.0f, 560], [45.0f, 1000.0f, 620]];
    var recording = [true, false, false, false, true];
    var phases = [RidePhase.WAITING, RidePhase.ABOARD, RidePhase.NEXT_OFF, RidePhase.GET_OFF, RidePhase.NONE];
    for (var i = 0; i < fixes.size(); i++) {
        var t = fixes[i][2] as Number;
        c.clockShift = RIDE_T0 + t - Time.now().value();
        var p = grid.toDegrees(fixes[i][0] as Float, fixes[i][1] as Float);
        c.updatePosition(p[0], p[1], null, 8.0f, t);
        Test.assertEqual(c.guidance.ridePhase, phases[i]);
        Test.assertEqual(c.recorder.isRecording(), recording[i]);
    }
    // The timetable times the trip: the ride is over, so 100 m on foot are left.
    return c.minutesLeft() == 1 && c.reroutesUnanswered == 0;
}

//! Ending the walk sends the phone its summary: the routes it followed, its
//! destination and arrival, and the way walked on the walk's grid with when
//! each point was reached. Every hello carries a summary History does not
//! have yet, until the phone says it has it.
(:test)
function controllerSummarisesTheWalkForThePhone(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var walk = [[0, 10, 1], [0, 60, 40], [0, 120, 80], [0, 190, 130]];
    for (var i = 0; i < walk.size(); i++) {
        // The wall clock moves on with the walk.
        c.clockShift = walk[i][2] as Number;
        var p = grid.toDegrees(walk[i][0].toFloat(), walk[i][1].toFloat());
        c.updatePosition(p[0], p[1], null, 1.4f, walk[i][2]);
        if (i == 1) {
            // A reroute: one walk, two routes.
            c.onMessage(Fixtures.routeMessage(2, [[0, 60], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
        }
    }
    Test.assert(c.showsArrival());
    c.finishWalk(false);
    var sum = c.summary as Dictionary;
    var ids = sum["ids"] as Array<Number>;
    Test.assertEqual(ids.size(), 2);
    Test.assertEqual(ids[0], 1);
    Test.assertEqual(ids[1], 2);
    Test.assertEqual(sum["dest"] as String, "Cafe");
    Test.assert((sum["arr"] as Number) > 0);
    Test.assertEqual(sum["ride"] as Number, 0);
    Test.assert(Fixtures.near(sum["lat0"] as Double, Fixtures.LAT0, 1.0e-9));
    Test.assert(Fixtures.near(sum["lon0"] as Double, Fixtures.LON0, 1.0e-9));

    // The hello carries it: the walk ended with the phone out of reach.
    var hello = c.helloMessage();
    Test.assert((hello["sum"] as Dictionary) == sum);
    var trk = Codec.fromBase64(hello["trk"] as String);
    Test.assertEqual(trk.size(), 16);
    Test.assertEqual(Codec.int16(trk, 0), 0);
    Test.assertEqual(Codec.int16(trk, 2), 10);
    Test.assertEqual(Codec.int16(trk, 14), 190);
    // The real clock may tick during the test, so the times are checked to the second.
    var trkt = Codec.fromBase64(hello["trkt"] as String);
    Test.assertEqual(trkt.size(), 8);
    var walked = Codec.int16(trkt, 6) - Codec.int16(trkt, 0);
    Test.assert(walked >= 128 && walked <= 130);
    Test.assert(Codec.int16(trkt, 0) <= 2);
    Test.assert(Application.Storage.getValue("summaries") instanceof Array);
    Test.assert(!c.summarySent);

    // Connect IQ reports it delivered when Garmin Connect has it, also with
    // the phone app not running: that proves nothing.
    c.onSummarySent(true);
    Test.assert(!c.summarySent);
    Test.assert(c.helloMessage().hasKey("sum"));

    // Once History has it, it goes, and the page closes soon after.
    c.onMessage({"t" => "got", "end" => sum["end"]});
    Test.assert(c.summarySent);
    Test.assert(!c.helloMessage().hasKey("sum"));
    return Application.Storage.getValue("summaries") == null;
}

//! Every summary History does not have waits, the oldest first in each
//! hello, until the phone answers "got" for it (two free rides were lost on
//! 21 December 2026 when only the latest was kept, and only until Garmin
//! Connect had it). Beyond five the oldest goes.
(:test)
function controllerKeepsEverySummaryUntilHistoryHasIt(logger as Logger) as Boolean {
    Application.Storage.deleteValue("summaries");
    var c = new NavController();
    c.phoneOverride = false;
    var ends = [] as Array<Number>;
    for (var i = 0; i < 6; i++) {
        c.clockShift += 600;
        c.startFree(true);
        c.finishWalk(false);
        ends.add((c.summary as Dictionary)["end"] as Number);
    }
    // The first ride was pushed out; the second is the oldest left.
    Test.assertEqual(((c.helloMessage()["sum"] as Dictionary)["end"] as Number), ends[1]);
    Test.assertEqual((Application.Storage.getValue("summaries") as Array).size(), 5);

    // A "got" for a summary the watch does not keep changes nothing.
    c.onMessage({"t" => "got", "end" => ends[0]});
    Test.assertEqual((Application.Storage.getValue("summaries") as Array).size(), 5);
    Test.assert(!c.summarySent);

    // History has the oldest: the next one rides along with the hellos.
    c.onMessage({"t" => "got", "end" => ends[1]});
    Test.assertEqual(((c.helloMessage()["sum"] as Dictionary)["end"] as Number), ends[2]);
    // The page shows the last ride, which still waits.
    Test.assert(!c.summarySent);

    // The ends may also come as a Long.
    c.onMessage({"t" => "got", "end" => (ends[5] as Number).toLong()});
    Test.assert(c.summarySent);
    for (var i = 2; i < 5; i++) {
        c.summaryDelivered(ends[i]);
    }
    Test.assert(!c.helloMessage().hasKey("sum"));
    return Application.Storage.getValue("summaries") == null;
}

//! The one summary a watch app before 0.33 kept moves to the list, first,
//! when the app starts.
(:test)
function controllerMovesTheSummaryAnOlderAppKept(logger as Logger) as Boolean {
    var old = {"t" => "stop", "sum" => {"start" => 100, "end" => 200}};
    var newer = {"t" => "stop", "sum" => {"start" => 300, "end" => 400}};
    Application.Storage.setValue("summary", old as Dictionary<Application.PropertyKeyType, Application.PropertyValueType>);
    Application.Storage.setValue("summaries", [newer] as Array<Application.PropertyValueType>);
    var c = new NavController();
    c.loadUnsent();
    Test.assert(Application.Storage.getValue("summary") == null);
    Test.assertEqual(((c.helloMessage()["sum"] as Dictionary)["end"] as Number), 200);
    c.summaryDelivered(200);
    Test.assertEqual(((c.helloMessage()["sum"] as Dictionary)["end"] as Number), 400);
    c.summaryDelivered(400);
    return Application.Storage.getValue("summaries") == null;
}

//! The time aboard public transport counts from the vehicle leaving with the
//! walker on it until the ride is over, apart from the walk's own timer.
(:test)
function controllerCountsTheTimeAboard(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.onMessage(Fixtures.tripMessage(RIDE_T0));
    var grid = c.projection as Geo.Projection;
    // [x, y, seconds after t0]: at the stop, aboard, get off, walking on.
    var fixes = [[0.0f, 70.0f, 10], [0.0f, 160.0f, 330], [0.0f, 905.0f, 560], [45.0f, 1000.0f, 620]];
    for (var i = 0; i < fixes.size(); i++) {
        var t = fixes[i][2] as Number;
        c.clockShift = RIDE_T0 + t - Time.now().value();
        var p = grid.toDegrees(fixes[i][0] as Float, fixes[i][1] as Float);
        c.updatePosition(p[0], p[1], null, 8.0f, t);
    }
    c.clockShift = RIDE_T0 + 700 - Time.now().value();
    var sum = c.summaryMessage(false)["sum"] as Dictionary;
    Test.assert(Fixtures.near((sum["aboard"] as Number).toFloat(), 290.0f, 1.5f));
    // History gets the ride itself.
    var rides = sum["rides"] as Array;
    Test.assertEqual(rides.size(), 1);
    var ride = rides[0] as Array;
    Test.assertEqual(ride[0] as Number, RideKind.METRO);
    Test.assertEqual(ride[1] as String, "52");
    Test.assertEqual(ride[2] as String, "Noord");
    Test.assertEqual(ride[4] as String, "2");
    Test.assertEqual(ride[5] as String, "Vijzelgracht");
    Test.assertEqual(ride[6] as String, "Noorderpark");
    return Fixtures.near(((ride[8] as Number) - (ride[7] as Number)).toFloat(), 290.0f, 1.5f);
}

//! The departures of the phone, the one chosen with DOWN, and a ride by the
//! timetable: UP and DOWN scroll instead of zooming, the recording rests on
//! board, and "Not on board" and "I got off" put right what the watch has
//! wrong.
(:test)
function controllerFollowsTheDepartureTheWalkerChose(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    var t0 = RIDE_T0;
    c.clockShift = t0 - Time.now().value();
    c.onMessage(Fixtures.oneStopMessage(t0));
    Test.assert(!c.moveOnRide(1));
    var grid = c.projection as Geo.Projection;
    var p = grid.toDegrees(0.0f, 90.0f);
    c.updatePosition(p[0], p[1], null, 0.0f, 0);
    c.onMessage(Fixtures.departures([[7, t0 + 300], [8, t0 + 600], [9, t0 + 900]]));
    // Departures of another route do not count.
    var other = Fixtures.departures([[7, t0 + 300]]);
    other["id"] = 99;
    c.onMessage(other);
    var ride = c.guidance.currentRide() as Ride;
    Test.assertEqual(ride.departures.size(), 3);
    var zoom = c.zoomIndex;
    Test.assert(c.moveOnRide(1));
    Test.assertEqual(ride.current.key, 8);
    Test.assertEqual(c.zoomIndex, zoom);
    // GPS is gone underground.
    c.hasFix = false;
    Fixtures.rideTickAt(c, 330);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.WAITING);
    Fixtures.rideTickAt(c, 625);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NEXT_OFF);
    Test.assert(!c.recorder.isRecording());
    Test.assert(!c.scrollsStops());
    c.moveOnRide(1);
    Test.assert(c.scrollsStops());
    c.notAboard();
    Test.assert(c.recorder.isRecording());
    Test.assertEqual(((c.summaryMessage(false)["sum"] as Dictionary)["rides"] as Array).size(), 0);
    Test.assertEqual(ride.current.key, 9);
    Fixtures.rideTickAt(c, 925);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NEXT_OFF);
    c.gotOff();
    Test.assertEqual(c.guidance.rideIndex, -1);
    Test.assert(c.recorder.isRecording());
    var rides = (c.summaryMessage(false)["sum"] as Dictionary)["rides"] as Array;
    Test.assertEqual(rides.size(), 1);
    // On board from the time the vehicle left.
    return ((rides[0] as Array)[7] as Number) == t0 + 900;
}

//! The list of stops starts at the next one and keeps the walker's own in
//! its last row; DOWN scrolls the others and stops at the end.
(:test)
function controllerScrollsTheStops(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    var message = Fixtures.tripMessage(RIDE_T0);
    var leg = (message["legs"] as Array)[0] as Array;
    leg[8] = [[2, "A", RIDE_T0 + 400], [2, "B", RIDE_T0 + 420], [3, "C", RIDE_T0 + 440], [3, "D", RIDE_T0 + 460],
        [4, "Noorderpark", RIDE_T0 + 600]];
    c.clockShift = RIDE_T0 - Time.now().value();
    c.onMessage(message);
    var grid = c.projection as Geo.Projection;
    var p = grid.toDegrees(0.0f, 90.0f);
    c.updatePosition(p[0], p[1], null, 0.0f, 0);
    c.hasFix = false;
    Fixtures.rideTickAt(c, 325);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.ABOARD);
    Test.assertEqual(c.firstStop(), 0);
    c.moveOnRide(-1);
    Test.assertEqual(c.firstStop(), 0);
    c.moveOnRide(1);
    Test.assertEqual(c.firstStop(), 1);
    c.moveOnRide(1);
    c.moveOnRide(1);
    // Rows for C, D and the walker's own.
    Test.assertEqual(c.firstStop(), 2);
    c.moveOnRide(-1);
    return c.firstStop() == 1;
}

//! A free ride is a recording without a route; the free menu then offers
//! the last choice first.
(:test)
function controllerStartsAFreeRideWithoutARoute(logger as Logger) as Boolean {
    var c = new NavController();
    Test.assert(!c.isFree());
    c.startFree(false);
    Test.assert(c.isFree());
    Test.assert(c.recorder.isRecording());
    Test.assert(!c.recorder.isRide());
    Test.assert(c.guidance.route == null);
    Test.assertEqual(c.activityWord(), "walk");
    Test.assert(!c.freeChoices()[0]);
    // A second start does not restart it.
    c.startFree(true);
    Test.assert(!c.recorder.isRide());
    c.finishWalk(false);
    Test.assert(!c.isFree());
    Test.assert(c.ended);
    Application.Storage.deleteValue("free.ride");
    Application.Storage.deleteValue("summaries");
    return true;
}

//! The first fix of a free ride centres its grid, and the summary sends
//! that grid with the track, so History can place a ride without a route.
(:test)
function controllerCentresAFreeRidesGridOnItsFirstFix(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    Test.assert(c.projection == null);
    Test.assert(!c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 5.0f, 0));
    var grid = c.projection as Geo.Projection;
    Test.assert(grid.hasOrigin(Fixtures.LAT0, Fixtures.LON0));
    var north = grid.toDegrees(0.0f, 100.0f);
    c.updatePosition(north[0], north[1], null, 5.0f, 20);
    Test.assertEqual(c.track.xs.size(), 2);
    // The start, 100 m behind the rider.
    var start = c.startPoint() as Array<Float>;
    Test.assert(start[0].abs() < 0.5f && start[1].abs() < 0.5f);
    Test.assert(((c.wayBack() as Float) - 100.0f).abs() < 0.5f);
    var message = c.summaryMessage(false);
    var sum = message["sum"] as Dictionary;
    Test.assertEqual(sum["lat0"] as Double, Fixtures.LAT0);
    Test.assertEqual(sum["lon0"] as Double, Fixtures.LON0);
    Test.assertEqual(sum["dest"] as String, "");
    Test.assertEqual((sum["ids"] as Array).size(), 0);
    Test.assertEqual(sum["ride"] as Number, 1);
    // Two points, each an int16 x and y.
    Test.assertEqual(Codec.fromBase64(message["trk"] as String).size(), 8);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! A route that joins a free ride moves its track to the route's grid
//! instead of dropping it, and the same recording carries on.
(:test)
function controllerKeepsTheTrackWhenARouteJoinsAFreeRide(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    var routeGrid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    var a = routeGrid.toDegrees(-500.0f, -500.0f);
    var b = routeGrid.toDegrees(-500.0f, -400.0f);
    c.updatePosition(a[0], a[1], null, 5.0f, 0);
    c.updatePosition(b[0], b[1], null, 5.0f, 20);
    Test.assertEqual(c.track.xs.size(), 2);
    c.onMessage(Fixtures.routeMessage(1, [[-500, -400], [0, 0]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.isFree());
    Test.assert(c.recorder.isRecording());
    Test.assertEqual(c.track.xs.size(), 2);
    Test.assert((c.track.xs[0] + 500.0f).abs() < 1.0f && (c.track.ys[0] + 500.0f).abs() < 1.0f);
    Test.assert((c.track.ys[1] + 400.0f).abs() < 1.0f);
    c.stopNavigation(false);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! A free ride's grid moves to the rider 30 km from its origin, before
//! int16 metres run out, and the track moves with it.
(:test)
function controllerMovesAFreeRidesGridAfterThirtyKilometres(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 8.0f, 0);
    var start = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    var near = start.toDegrees(0.0f, c.FREE_REACH_METRES - 10.0f);
    c.updatePosition(near[0], near[1], null, 8.0f, 3600);
    Test.assert((c.projection as Geo.Projection).hasOrigin(Fixtures.LAT0, Fixtures.LON0));
    var far = start.toDegrees(0.0f, c.FREE_REACH_METRES + 500.0f);
    c.updatePosition(far[0], far[1], null, 8.0f, 3700);
    var grid = c.projection as Geo.Projection;
    Test.assert(grid.hasOrigin(far[0], far[1]));
    Test.assertEqual(c.track.xs.size(), 3);
    Test.assert((c.track.ys[0] + c.FREE_REACH_METRES + 500.0f).abs() < 2.0f);
    Test.assert(c.track.ys[2].abs() < 1.0f);
    Test.assert(c.y.abs() < 1.0f);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! The way back is the straight line to where the recording began.
(:test)
function controllerMeasuresTheWayBackToTheStart(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    Test.assert(c.wayBack() == null);
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, 0.0f, 5.0f, 0);
    var far = grid.toDegrees(300.0f, 400.0f);
    c.updatePosition(far[0], far[1], 0.0f, 5.0f, 200);
    Test.assert(((c.wayBack() as Float) - 500.0f).abs() < 1.0f);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! The bottom line names the street, else the way back to the start; a toast and a pause come before them.
(:test)
function controllerNamesThePlaceInTheBottomLine(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, 0.0f, 5.0f, 0);
    c.gpsOn = false;
    // Too near the start to tell the way back.
    Test.assertEqual(c.freeLine()[0], "Free ride");
    var on = grid.toDegrees(0.0f, 100.0f);
    c.updatePosition(on[0], on[1], 0.0f, 5.0f, 20);
    Test.assertEqual(c.freeLine()[0], "100 m to start");
    c.onMessage({"t" => "here", "st" => "Overtoom", "ar" => "De Baarsjes"});
    Test.assertEqual(c.freeLine()[0], "Overtoom");
    Test.assertEqual(c.freeLine()[1], FreeLine.PLACE);
    c.pauseRecording();
    Test.assertEqual(c.freeLine()[0], "Ride paused");
    Test.assertEqual(c.freeLine()[1], FreeLine.WARNING);
    c.showToast("Now in Oud-West");
    Test.assertEqual(c.freeLine()[0], "Now in Oud-West");
    Test.assertEqual(c.freeLine()[1], FreeLine.TOAST);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! A free ride asks the phone what is around every 100 m, after a turn
//! once 25 m on, and never within 5 s of the last request.
(:test)
function controllerAsksThePhoneWhatIsAroundAsItGoes(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, 0.0f, 5.0f, 0);
    Test.assertEqual(c.heresAsked, 1);
    var p = grid.toDegrees(0.0f, 60.0f);
    c.updatePosition(p[0], p[1], 0.0f, 5.0f, 12);
    Test.assertEqual(c.heresAsked, 1);
    p = grid.toDegrees(0.0f, 110.0f);
    c.updatePosition(p[0], p[1], 0.0f, 5.0f, 22);
    Test.assertEqual(c.heresAsked, 2);
    // East at the corner: the heading turns over two fixes.
    var east = (Math.PI / 2).toFloat();
    p = grid.toDegrees(15.0f, 110.0f);
    c.updatePosition(p[0], p[1], east, 5.0f, 25);
    Test.assertEqual(c.heresAsked, 2);
    p = grid.toDegrees(30.0f, 110.0f);
    c.updatePosition(p[0], p[1], east, 5.0f, 28);
    Test.assertEqual(c.heresAsked, 3);
    var message = c.hereMessage();
    Test.assertEqual(message["t"] as String, "here");
    Test.assertEqual(message["ride"] as Number, 1);
    Test.assert((message["hdg"] as Number) > 60 && (message["hdg"] as Number) < 90);
    Test.assert(((message["lat"] as Double) - p[0]).abs() < 0.000001d);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! The phone's answer names the street and the area; a new area shows as a
//! toast.
(:test)
function controllerShowsWhatThePhoneSaysIsAround(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(true);
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, 0.0f, 5.0f, 0);
    c.onMessage({"t" => "here", "st" => "Overtoom", "ar" => "De Baarsjes", "lm" => []});
    Test.assertEqual(c.freeStreet, "Overtoom");
    Test.assertEqual(c.freeArea, "De Baarsjes");
    // The first area is no news.
    Test.assert(c.toast == null);
    c.onMessage({"t" => "here", "ar" => "Oud-West"});
    Test.assertEqual(c.toast as String, "Now in Oud-West");
    Test.assertEqual(c.freeStreet, "");
    // The street no longer holds 150 m from where it was asked.
    c.onMessage({"t" => "here", "st" => "Overtoom"});
    var far = grid.toDegrees(0.0f, 160.0f);
    c.updatePosition(far[0], far[1], 0.0f, 5.0f, 2);
    Test.assertEqual(c.freeStreet, "");
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! A free walk names each landmark it passes within 40 m, once; a ride
//! names none.
(:test)
function controllerNamesTheLandmarksAWalkPasses(logger as Logger) as Boolean {
    var c = new NavController();
    c.startFree(false);
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    c.updatePosition(Fixtures.LAT0, Fixtures.LON0, 0.0f, 1.4f, 0);
    var tower = grid.toDegrees(0.0f, 100.0f);
    c.onMessage({"t" => "here", "lm" => [["Westertoren", tower[0], tower[1]]]});
    Test.assert(c.toast == null);
    var near = grid.toDegrees(0.0f, 70.0f);
    c.updatePosition(near[0], near[1], 0.0f, 1.4f, 20);
    Test.assertEqual(c.toast as String, "Westertoren");
    c.toast = null;
    var nearer = grid.toDegrees(0.0f, 90.0f);
    c.updatePosition(nearer[0], nearer[1], 0.0f, 1.4f, 30);
    Test.assert(c.toast == null);
    Application.Storage.deleteValue("free.ride");

    var ride = new NavController();
    ride.startFree(true);
    ride.updatePosition(Fixtures.LAT0, Fixtures.LON0, 0.0f, 5.0f, 0);
    ride.onMessage({"t" => "here", "lm" => [["Westertoren", tower[0], tower[1]]]});
    ride.updatePosition(nearer[0], nearer[1], 0.0f, 5.0f, 20);
    Test.assert(ride.toast == null);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! Free ride on the phone starts one on the watch, unless it records already.
(:test)
function controllerStartsAFreeRideThePhoneAsksFor(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage({"t" => "free", "ride" => 1});
    Test.assert(c.isFree());
    Test.assert(c.recorder.isRide());
    c.onMessage({"t" => "free", "ride" => 0});
    Test.assert(c.recorder.isRide());
    Application.Storage.deleteValue("free.ride");
    return true;
}
