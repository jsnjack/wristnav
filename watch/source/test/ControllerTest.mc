import Toybox.Application;
import Toybox.Lang;
import Toybox.Test;

(:test)
function controllerFollowsPhoneMessages(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]],
        [[1, TurnCode.RIGHT, "Lindenstraat"], [2, TurnCode.ARRIVE, ""]]));
    Test.assert(c.guidance.route != null);
    Test.assert(c.projection != null);
    Test.assertEqual(c.currentToast() as String, "Route received");

    var bytes = Fixtures.street(StreetKind.MAIN, [[0, -50], [0, 300]]);
    bytes.addAll(Fixtures.street(StreetKind.MINOR, [[-50, 200], [300, 200]]));
    var cut = 9;
    // The second chunk arrives first; streets switch over once both are in.
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 1, "of" => 2, "data" => Fixtures.base64(bytes.slice(cut, null))});
    Test.assert(c.streets == null);
    c.onMessage({"t" => "streets", "sid" => 4, "seq" => 0, "of" => 2, "data" => Fixtures.base64(bytes.slice(0, cut))});
    var streets = c.streets as Streets;
    Test.assertEqual(streets.size(), 2);
    var meta = Application.Storage.getValue("streets") as Array<Number>;
    Test.assertEqual(meta[0], 4);
    Test.assertEqual(meta[1], 2);

    c.onMessage({"t" => "stop"});
    Test.assert(c.guidance.route == null);
    Test.assert(c.streets == null);
    Test.assert(Application.Storage.getValue("route") == null);
    Test.assert(Application.Storage.getValue("streets.1") == null);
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
    Test.assertEqual(c.scale(), 1.6f);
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
    }
    c.dismissArrival();
    Test.assert(!c.showsArrival());
    // A new route for the same walk shows the next arrival again.
    c.onMessage(Fixtures.routeMessage(2, [[0, 190], [100, 190]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.showsArrival());
    var p = grid.toDegrees(95.0f, 190.0f);
    c.updatePosition(p[0], p[1], null, 1.4f, 200);
    Test.assert(c.showsArrival());
    c.stopNavigation(false);
    Test.assert(!c.showsArrival());
    return true;
}

(:test)
function controllerSwitchesToRidingWithTheRoute(logger as Logger) as Boolean {
    Application.Storage.deleteValue("zoom");
    Application.Storage.deleteValue("zoom.ride");
    var c = new NavController();
    var ride = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    ride["cfg"] = [30, 5, 120, 1, 1];
    c.onMessage(ride);
    Test.assert(c.riding);
    Test.assertEqual(c.guidance.alertMetres, 120.0f);
    Test.assertEqual(c.guidance.offRouteSeconds, 5);
    Test.assertEqual(c.guidance.turnNowMetres, 35.0f);
    Test.assertEqual(c.scale(), 0.5f);
    Test.assertEqual(c.activityWord(), "ride");
    // Riding keeps its own zoom; a walk goes back to the walking one.
    Test.assert(c.zoom(false));
    Test.assertEqual(c.scale(), 0.35f);
    c.onMessage(Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.riding);
    Test.assertEqual(c.scale(), 0.75f);
    Test.assertEqual(c.guidance.turnNowMetres, 12.0f);
    Test.assertEqual(c.activityWord(), "walk");
    c.stopNavigation(false);
    Application.Storage.deleteValue("zoom.ride");
    return true;
}
