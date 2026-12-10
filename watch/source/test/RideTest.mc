import Toybox.Lang;
import Toybox.Test;

const RIDE_T0 = 1800000000;

(:test)
function rideReadsTheLegsOfARouteMessage(logger as Logger) as Boolean {
    var route = Route.fromMessage(Fixtures.tripMessage(RIDE_T0));
    Test.assertEqual(route.rides.size(), 1);
    var ride = route.rides[0];
    Test.assertEqual(ride.line, "52");
    Test.assertEqual(ride.headsign, "Noord");
    Test.assertEqual(ride.colour, 0x00ADEF);
    Test.assertEqual(ride.platform, "2");
    Test.assertEqual(ride.boardAlong, 100.0f);
    Test.assertEqual(ride.alightAlong, 1000.0f);
    Test.assertEqual(ride.stopAlong[1], 700.0f);
    Test.assertEqual(ride.exitName(), "Noorderpark");
    // A malformed entry is dropped, not the route.
    var message = Fixtures.tripMessage(RIDE_T0);
    message["legs"] = [[1, 4, "52"], "not a leg"];
    return Route.fromMessage(message).rides.size() == 0;
}

(:test)
function rideFollowsTheVehicleByGps(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(Fixtures.tripMessage(RIDE_T0)));
    g.update(0.0f, 50.0f, 0);
    Test.assertEqual(g.updateRide(RIDE_T0, true), GuidanceEvent.NONE);
    g.update(0.0f, 70.0f, 1);
    Test.assertEqual(g.updateRide(RIDE_T0 + 10, true), GuidanceEvent.AT_STOP);
    Test.assertEqual(g.ridePhase, RidePhase.WAITING);
    Test.assertEqual(g.stopsLeft(), 3);
    // Standing at the stop past the departure time: the vehicle is late.
    g.update(0.0f, 102.0f, 2);
    Test.assertEqual(g.updateRide(RIDE_T0 + 320, true), GuidanceEvent.NONE);
    Test.assertEqual(g.ridePhase, RidePhase.WAITING);
    g.update(0.0f, 160.0f, 3);
    Test.assertEqual(g.updateRide(RIDE_T0 + 330, true), GuidanceEvent.BOARDED);
    g.update(0.0f, 460.0f, 4);
    Test.assertEqual(g.updateRide(RIDE_T0 + 400, true), GuidanceEvent.NONE);
    Test.assertEqual(g.stopsLeft(), 2);
    g.update(0.0f, 760.0f, 5);
    Test.assertEqual(g.updateRide(RIDE_T0 + 500, true), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual(g.stopsLeft(), 1);
    // The ride's own alerts tell the walker to get off: no turn alert at its stop.
    Test.assertEqual(g.update(0.0f, 905.0f, 6), GuidanceEvent.NONE);
    Test.assertEqual(g.updateRide(RIDE_T0 + 560, true), GuidanceEvent.GET_OFF);
    Test.assertEqual(g.updateRide(RIDE_T0 + 561, true), GuidanceEvent.NONE);
    g.update(45.0f, 1000.0f, 7);
    Test.assertEqual(g.updateRide(RIDE_T0 + 620, true), GuidanceEvent.RIDE_ENDED);
    Test.assertEqual(g.rideIndex, -1);
    Test.assert(!g.rideByClock);
    // Walking again: the ride does not come back.
    g.update(60.0f, 1000.0f, 8);
    return g.updateRide(RIDE_T0 + 630, true) == GuidanceEvent.NONE;
}

(:test)
function rideFollowsTheTimetableUnderground(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(Fixtures.tripMessage(RIDE_T0)));
    g.update(0.0f, 0.0f, 0);
    // GPS lost on the way down to the platform, 100 m before the stop.
    Test.assertEqual(g.updateRide(RIDE_T0, false), GuidanceEvent.AT_STOP);
    Test.assertEqual(g.updateRide(RIDE_T0 + 299, false), GuidanceEvent.NONE);
    Test.assertEqual(g.updateRide(RIDE_T0 + 300, false), GuidanceEvent.BOARDED);
    Test.assert(g.rideByClock);
    Test.assertEqual(g.updateRide(RIDE_T0 + 420, false), GuidanceEvent.NONE);
    Test.assertEqual(g.stopsLeft(), 2);
    Test.assertEqual(g.updateRide(RIDE_T0 + 520, false), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual(g.updateRide(RIDE_T0 + 580, false), GuidanceEvent.GET_OFF);
    Test.assertEqual(g.updateRide(RIDE_T0 + 689, false), GuidanceEvent.NONE);
    Test.assertEqual(g.updateRide(RIDE_T0 + 690, false), GuidanceEvent.RIDE_ENDED);
    // Out of the station, GPS finds the walk after the ride.
    g.update(50.0f, 1000.0f, 700);
    Test.assertEqual(g.along, 1050.0f);
    return !g.isOffRoute;
}

(:test)
function rideNeverCallsTheWalkerOffRoute(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(Fixtures.tripMessage(RIDE_T0)));
    g.update(0.0f, 80.0f, 0);
    Test.assertEqual(g.updateRide(RIDE_T0, true), GuidanceEvent.AT_STOP);
    // The vehicle runs 60 m beside the line the planner drew.
    for (var t = 1; t <= 30; t++) {
        Test.assertEqual(g.update(60.0f, 100.0f + t * 10, t), GuidanceEvent.NONE);
        g.updateRide(RIDE_T0 + 300 + t, true);
    }
    Test.assert(!g.isOffRoute);
    Test.assert(!g.missedTurn);
    // Off the line, the timetable counts: the vehicle left at t0 + 300.
    Test.assertEqual(g.ridePhase, RidePhase.ABOARD);
    return g.rideByClock;
}

(:test)
function rideIsUndoneWhenGpsShowsTheWalkerBeforeTheStop(logger as Logger) as Boolean {
    var g = new Guidance();
    g.setRoute(Route.fromMessage(Fixtures.tripMessage(RIDE_T0)));
    g.update(0.0f, 0.0f, 0);
    // GPS lost in the street, and the timetable says the vehicle has left.
    Test.assertEqual(g.updateRide(RIDE_T0, false), GuidanceEvent.AT_STOP);
    Test.assertEqual(g.updateRide(RIDE_T0 + 300, false), GuidanceEvent.BOARDED);
    // A fix 90 m before the stop: still walking.
    g.update(0.0f, 10.0f, 301);
    Test.assertEqual(g.updateRide(RIDE_T0 + 301, true), GuidanceEvent.RIDE_ENDED);
    Test.assertEqual(g.rideIndex, -1);
    g.update(0.0f, 70.0f, 340);
    return g.updateRide(RIDE_T0 + 340, true) == GuidanceEvent.AT_STOP;
}
