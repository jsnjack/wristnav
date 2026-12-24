import Toybox.Lang;
import Toybox.Test;

(:test)
function guidanceAlertsBeforeAndAtTheTurn(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.lShapedRoute());
    Test.assertEqual(g.update(0.0f, 100.0f, 0), GuidanceEvent.NONE);
    Test.assertEqual(g.distanceToNextTurn(), 100.0f);
    Test.assertEqual(g.update(2.0f, 155.0f, 1), GuidanceEvent.TURN_SOON);
    // Each alert fires once.
    Test.assertEqual(g.update(2.0f, 160.0f, 2), GuidanceEvent.NONE);
    Test.assertEqual(g.update(0.0f, 190.0f, 3), GuidanceEvent.TURN_NOW);
    Test.assertEqual(g.update(100.0f, 200.0f, 4), GuidanceEvent.NONE);
    var next = g.upcomingTurn() as Turn;
    Test.assertEqual(next.code, TurnCode.ARRIVE);
    Test.assertEqual(g.remaining(), 100.0f);
    Test.assertEqual(g.update(185.0f, 201.0f, 5), GuidanceEvent.ARRIVED);
    Test.assertEqual(g.update(195.0f, 201.0f, 6), GuidanceEvent.NONE);
    return g.hasArrived;
}

(:test)
function guidanceWaitsBeforeCallingOffRoute(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.lShapedRoute());
    g.update(0.0f, 100.0f, 0);
    // 25 m away is still on the route.
    Test.assertEqual(g.update(25.0f, 100.0f, 1), GuidanceEvent.NONE);
    Test.assertEqual(g.update(60.0f, 100.0f, 2), GuidanceEvent.NONE);
    Test.assertEqual(g.update(60.0f, 110.0f, 8), GuidanceEvent.NONE);
    Test.assertEqual(g.isOffRoute, false);
    Test.assertEqual(g.update(60.0f, 120.0f, 12), GuidanceEvent.OFF_ROUTE);
    Test.assertEqual(g.update(60.0f, 130.0f, 13), GuidanceEvent.NONE);
    Test.assertEqual(g.remainingWhenLeft, 300.0f);
    // 35 m to leave the route, then three steps of 10 m.
    Test.assertEqual(g.walkedOffRoute, 65.0f);
    // Progress stays where the walker left the route.
    Test.assertEqual(g.along, 100.0f);
    Test.assertEqual(g.update(5.0f, 130.0f, 14), GuidanceEvent.BACK_ON_ROUTE);
    Test.assertEqual(g.walkedOffRoute, 0.0f);
    return !g.isOffRoute;
}

(:test)
function guidanceForgivesAShortExcursion(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.lShapedRoute());
    g.update(0.0f, 50.0f, 0);
    g.update(40.0f, 60.0f, 1);
    g.update(40.0f, 70.0f, 9);
    // Back within 10 s: no alert, and the timer starts again next time.
    Test.assertEqual(g.update(0.0f, 80.0f, 10), GuidanceEvent.NONE);
    Test.assertEqual(g.update(40.0f, 90.0f, 11), GuidanceEvent.NONE);
    Test.assertEqual(g.update(40.0f, 95.0f, 20), GuidanceEvent.NONE);
    return g.update(40.0f, 99.0f, 21) == GuidanceEvent.OFF_ROUTE;
}

(:test)
function guidanceFindsTheRouteAgainFurtherOn(logger as Logger) as Boolean {
    // 60 segments of 10 m: a fix 550 m on is past the 40-segment window.
    var points = [] as Array<Array<Number>>;
    for (var i = 0; i <= 60; i++) {
        points.add([0, i * 10]);
    }
    var g = new Guidance();
    g.setRoute(Fixtures.route(points, [[60, TurnCode.ARRIVE, ""]]));
    g.update(0.0f, 0.0f, 0);
    Test.assertEqual(g.update(3.0f, 555.0f, 1), GuidanceEvent.NONE);
    Test.assertEqual(g.segment, 55);
    return Fixtures.near(g.along, 555.0f, 0.01f) && !g.isOffRoute;
}

(:test)
function guidanceIgnoresARouteWithOnePoint(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.route([[0, 0]], [] as Array<Array>));
    return g.update(10.0f, 10.0f, 0) == GuidanceEvent.NONE;
}

(:test)
function guidanceSaysTurnBackAfterAMissedTurn(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.lShapedRoute());
    g.update(0.0f, 100.0f, 0);
    g.update(0.0f, 190.0f, 1);
    // Just past the turn is still taking it.
    Test.assertEqual(g.update(0.0f, 205.0f, 2), GuidanceEvent.NONE);
    Test.assert(!g.missedTurn);
    // Half the off-route distance (15 m) beyond the turn: turn back, buzzed once.
    Test.assertEqual(g.update(0.0f, 220.0f, 3), GuidanceEvent.MISSED_TURN);
    Test.assert(g.missedTurn);
    Test.assertEqual(g.offset, 20.0f);
    Test.assertEqual(g.update(0.0f, 225.0f, 4), GuidanceEvent.NONE);
    // Still "turn back" while the off-route wait runs, then off route.
    Test.assertEqual(g.update(0.0f, 240.0f, 5), GuidanceEvent.NONE);
    Test.assert(g.missedTurn);
    Test.assertEqual(g.update(0.0f, 250.0f, 15), GuidanceEvent.OFF_ROUTE);
    Test.assert(!g.missedTurn);
    return true;
}

(:test)
function guidanceForgetsTheMissedTurnOnceTaken(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.lShapedRoute());
    g.update(0.0f, 190.0f, 0);
    Test.assertEqual(g.update(0.0f, 220.0f, 1), GuidanceEvent.MISSED_TURN);
    // Back at the corner and into the turn.
    Test.assertEqual(g.update(0.0f, 202.0f, 2), GuidanceEvent.NONE);
    Test.assert(!g.missedTurn);
    g.update(30.0f, 200.0f, 3);
    Test.assert(!g.missedTurn);
    var next = g.upcomingTurn() as Turn;
    return next.code == TurnCode.ARRIVE;
}

(:test)
function guidanceAlertsARiderSooner(logger as Logger) as Boolean {
    var g = new Guidance();
    g.alertMetres = 120.0f;
    g.setRiding(true);
    g.setRoute(Fixtures.lShapedRoute());
    Test.assertEqual(g.update(0.0f, 70.0f, 0), GuidanceEvent.NONE);
    Test.assertEqual(g.update(0.0f, 85.0f, 1), GuidanceEvent.TURN_SOON);
    Test.assertEqual(g.update(0.0f, 140.0f, 2), GuidanceEvent.NONE);
    // 32 m before the turn: 5 s at 25 km/h. A walker feels it at 12 m.
    Test.assertEqual(g.update(0.0f, 168.0f, 3), GuidanceEvent.TURN_NOW);
    Test.assertEqual(g.update(100.0f, 200.0f, 4), GuidanceEvent.NONE);
    // A rider arrives 28 m before the end, where a walker still has 8 m to go.
    Test.assertEqual(g.update(172.0f, 200.0f, 5), GuidanceEvent.ARRIVED);
    g.setRiding(false);
    Test.assertEqual(g.turnNowMetres, 12.0f);
    return g.hasArrived;
}

//! A late position advances both alerts even when the configured distance wins.
(:test)
function guidanceUsesTheAgeOfThePositionForBothAlerts(logger as Logger) as Boolean {
    var g = new Guidance();
    g.alertMetres = 120.0f;
    g.speed = 2.0f;
    g.lagSeconds = 6.0f;
    Test.assertEqual(g.firstAlertMetres(), 132.0f);
    Test.assertEqual(g.turnNowDistance(), g.turnNowMetres + 12.0f);
    g.speed = 7.0f;
    return g.firstAlertMetres() == 196.0f;
}

//! The first alert comes 22 s of travel before the turn when that is more
//! than the configured distance; one that would come within 5 s of the
//! turn-now alert is skipped.
(:test)
function guidanceTimesTheFirstAlertBySpeed(logger as Logger) as Boolean {
    var g = new Guidance();
    g.alertMetres = 120.0f;
    g.setRiding(true);
    g.setRoute(Fixtures.lShapedRoute());
    // 30 km/h (8.33 m/s): 183 m before the turn, not 120 m.
    g.speed = 8.33f;
    Test.assertEqual(g.update(0.0f, 10.0f, 0), GuidanceEvent.NONE);
    Test.assertEqual(g.update(0.0f, 20.0f, 1), GuidanceEvent.TURN_SOON);
    // A walker keeps the configured 120 m.
    g.speed = 1.4f;
    Test.assertEqual(g.firstAlertMetres(), 120.0f);
    // A GPS spike does not move the alert beyond 12 m/s.
    g.speed = 40.0f;
    Test.assert(Fixtures.near(g.firstAlertMetres(), 264.0f, 0.01f));

    // A turn first seen 50 m ahead at 25 km/h: turn-now (35 m) is 2 s away,
    // so only that one buzzes.
    g.speed = 6.94f;
    g.setRoute(Fixtures.lShapedRoute());
    Test.assertEqual(g.update(0.0f, 150.0f, 10), GuidanceEvent.NONE);
    Test.assertEqual(g.update(0.0f, 160.0f, 11), GuidanceEvent.NONE);
    Test.assertEqual(g.update(0.0f, 166.0f, 12), GuidanceEvent.TURN_NOW);
    // At a standstill nothing is skipped.
    g.speed = 0.0f;
    g.setRoute(Fixtures.lShapedRoute());
    return g.update(0.0f, 150.0f, 20) == GuidanceEvent.TURN_SOON;
}

//! The banner shows the turn after next when it follows within 30 m on
//! foot or 100 m by bike, never after the destination.
(:test)
function guidanceKnowsTheTurnThatFollowsClosely(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.route([[0, 0], [0, 100], [25, 100], [25, 180], [100, 180]],
        [[1, TurnCode.RIGHT, ""], [2, TurnCode.LEFT, ""], [3, TurnCode.RIGHT, ""], [4, TurnCode.ARRIVE, ""]]));
    // The left follows the right 25 m on.
    var then = g.thenTurn();
    Test.assert(then != null && then.code == TurnCode.LEFT);
    // The next right is 80 m beyond the left: only a rider sees it early.
    g.update(10.0f, 100.0f, 0);
    Test.assertEqual(g.nextTurn, 1);
    Test.assert(g.thenTurn() == null);
    g.setRiding(true);
    Test.assert(g.thenTurn() != null);
    // After the last turn comes the destination; after that, nothing.
    g.update(25.0f, 170.0f, 1);
    Test.assertEqual(g.nextTurn, 2);
    Test.assertEqual((g.thenTurn() as Turn).code, TurnCode.ARRIVE);
    g.update(60.0f, 180.0f, 2);
    return g.thenTurn() == null;
}

//! A roundabout taken straight through comes from the phone as STRAIGHT
//! ("Exit 2") and buzzes like any other turn (docs/routing.md).
(:test)
function guidanceAlertsAtAStraightRoundabout(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Fixtures.route([[0, 0], [0, 200], [0, 400]],
        [[1, TurnCode.STRAIGHT, "Exit 2"], [2, TurnCode.ARRIVE, ""]]));
    Test.assertEqual(g.update(0.0f, 100.0f, 0), GuidanceEvent.NONE);
    Test.assertEqual(g.update(0.0f, 155.0f, 1), GuidanceEvent.TURN_SOON);
    Test.assertEqual(g.update(0.0f, 190.0f, 2), GuidanceEvent.TURN_NOW);
    Test.assertEqual((g.upcomingTurn() as Turn).name, "Exit 2");
    // Straight on past the roundabout is on the route, not a missed turn.
    Test.assertEqual(g.update(0.0f, 210.0f, 3), GuidanceEvent.NONE);
    return !g.missedTurn && !g.isOffRoute;
}

//! The scan of the rest of the route skips stretches that cannot come
//! within the off-route distance; it must still find exactly what checking
//! every segment finds. The route snakes over ten legs of 400 m, 100 m apart.
(:test)
function guidanceMatchesTheRestOfTheRouteExactly(logger as Logger) as Boolean {
    var points = [] as Array<Array<Number>>;
    for (var leg = 0; leg < 10; leg++) {
        for (var step = 0; step <= 40; step++) {
            points.add([leg * 100, leg % 2 == 0 ? step * 10 : 400 - step * 10]);
        }
    }
    var route = Fixtures.route(points, [[points.size() - 1, TurnCode.ARRIVE, ""]]);
    var last = route.xs.size() - 2;
    var checked = 0;
    for (var px = -40; px <= 960; px += 53) {
        for (var py = -40; py <= 460; py += 71) {
            var x = px.toFloat();
            var y = py.toFloat();
            // What checking every segment finds, by the rule in Guidance.update:
            // the 40 segments ahead of the start first, then the rest.
            var window = Fixtures.nearest(route, x, y, 0, 40);
            var best = window;
            if (window[0] > 30.0f) {
                var rest = Fixtures.nearest(route, x, y, 41, last);
                if (rest[0] <= 30.0f) {
                    best = rest;
                }
            }
            var g = new Guidance();
            g.setRoute(route);
            g.update(x, y, 0);
            if (!Fixtures.near(g.offset, best[0], 0.01f)) {
                logger.debug("offset at " + px + "," + py + ": " + g.offset + " != " + best[0]);
                return false;
            }
            if (best[0] <= 30.0f && !Fixtures.near(g.along, best[1], 0.01f)) {
                logger.debug("along at " + px + "," + py + ": " + g.along + " != " + best[1]);
                return false;
            }
            checked++;
        }
    }
    return checked > 100;
}
