import Toybox.Lang;
import Toybox.Test;

const RIDE_T0 = 1800000000;

(:test)
function rideReadsTheLegsOfARouteMessage(logger as Logger) as Boolean {
    var route = Route.fromMessage(Fixtures.tripMessage(RIDE_T0));
    Test.assertEqual(route.rides.size(), 1);
    var ride = route.rides[0];
    Test.assertEqual(ride.current.line, "52");
    Test.assertEqual(ride.current.headsign, "Noord");
    Test.assertEqual(ride.current.colour, 0x00ADEF);
    Test.assertEqual(ride.current.platform, "2");
    Test.assertEqual(ride.current.kind, RideKind.METRO);
    Test.assertEqual(ride.boardName, "Vijzelgracht");
    Test.assertEqual(ride.plannedKey, 7);
    Test.assertEqual(ride.boardAlong, 100.0f);
    Test.assertEqual(ride.alightAlong, 1000.0f);
    // Stops lie to a thousandth of the ride's length.
    Test.assert(Fixtures.near(ride.stopAlong[1], 700.0f, 1.0f));
    Test.assertEqual(ride.exitName(), "Noorderpark");
    // A phone before 0.26 sends nine fields: no departures to ask for.
    var old = Fixtures.tripMessage(RIDE_T0);
    old["legs"] = [((old["legs"] as Array)[0] as Array).slice(0, 9)];
    Test.assertEqual(Route.fromMessage(old).rides[0].plannedKey, -1);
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
    Test.assertEqual(g.updateRide(RIDE_T0 + 319, false), GuidanceEvent.NONE);
    Test.assertEqual(g.updateRide(RIDE_T0 + 320, false), GuidanceEvent.BOARDED);
    Test.assert(g.rideByClock);
    Test.assertEqual(g.updateRide(RIDE_T0 + 420, false), GuidanceEvent.NONE);
    Test.assertEqual(g.stopsLeft(), 2);
    Test.assertEqual(g.updateRide(RIDE_T0 + 520, false), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual(g.stretchDone(RIDE_T0 + 550), 5);
    // The last alert, though only GPS makes it "arriving now".
    Test.assertEqual(g.updateRide(RIDE_T0 + 580, false), GuidanceEvent.GET_OFF);
    Test.assert(!g.getOffSure);
    Test.assertEqual(g.updateRide(RIDE_T0 + 719, false), GuidanceEvent.NONE);
    Test.assertEqual(g.updateRide(RIDE_T0 + 720, false), GuidanceEvent.RIDE_ENDED);
    // Without GPS the walker is taken to be where they got off.
    Test.assertEqual(g.along, 1000.0f);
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
    g.updateRide(RIDE_T0 + 331, true);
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
    Test.assertEqual(g.updateRide(RIDE_T0 + 320, false), GuidanceEvent.BOARDED);
    // A fix 90 m before the stop: still walking.
    g.update(0.0f, 10.0f, 321);
    Test.assertEqual(g.updateRide(RIDE_T0 + 321, true), GuidanceEvent.NOT_ABOARD);
    Test.assertEqual(g.rideIndex, -1);
    // In the street turns count at once.
    Test.assert(!g.held);
    g.update(0.0f, 70.0f, 340);
    return g.updateRide(RIDE_T0 + 340, true) == GuidanceEvent.AT_STOP;
}

//! The false alert of 17 December 2026: on a one-stop ride, "get off" came
//! at the timetable's time with the walker still on the platform. When the
//! phone learns that the metro is late, nothing tells the walker to get off.
(:test)
function rideWaitsForALateVehicle(logger as Logger) as Boolean {
    var g = Fixtures.waitingUnderground();
    var ride = g.currentRide() as Ride;
    Test.assertEqual(ride.current.key, 7);
    // Two minutes late, known before it was due.
    ride.setDepartures(Fixtures.departuresOf([[7, 420], [8, 600], [9, 900]]), false);
    for (var t = 300; t < 440; t++) {
        Test.assertEqual(g.updateRide(RIDE_T0 + t, false), GuidanceEvent.NONE);
        g.chooseDepartures(RIDE_T0 + t, 1.25f);
    }
    Test.assertEqual(ride.current.key, 7);
    // One stop: on board, the next stop is the walker's.
    Test.assertEqual(g.updateRide(RIDE_T0 + 440, false), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual(g.updateRide(RIDE_T0 + 460, false), GuidanceEvent.GET_OFF);
    return !g.getOffSure;
}

//! A later time that arrives after the watch put the walker on board takes
//! that back, and the ride begins again when the vehicle leaves.
(:test)
function rideTakesBackABoardingThatCameTooEarly(logger as Logger) as Boolean {
    var g = Fixtures.waitingUnderground();
    var ride = g.currentRide() as Ride;
    Test.assertEqual(g.updateRide(RIDE_T0 + 320, false), GuidanceEvent.NEXT_STOP_OFF);
    ride.setDepartures(Fixtures.departuresOf([[7, 420], [8, 600]]), true);
    Test.assertEqual(g.updateRide(RIDE_T0 + 325, false), GuidanceEvent.NOT_ABOARD);
    Test.assertEqual(g.ridePhase, RidePhase.WAITING);
    return g.updateRide(RIDE_T0 + 440, false) == GuidanceEvent.NEXT_STOP_OFF;
}

//! "Not on board" in the menu: the next departure counts, and "I got off"
//! ends the ride at its stop.
(:test)
function rideFollowsTheNextDepartureAfterNotOnBoard(logger as Logger) as Boolean {
    var g = Fixtures.waitingUnderground();
    var ride = g.currentRide() as Ride;
    g.updateRide(RIDE_T0 + 320, false);
    Test.assertEqual(g.notAboard(RIDE_T0 + 330), GuidanceEvent.NOT_ABOARD);
    g.chooseDepartures(RIDE_T0 + 330, 1.25f);
    Test.assertEqual(ride.current.key, 8);
    Test.assertEqual(ride.coming(RIDE_T0 + 330).size(), 2);
    Test.assertEqual(g.updateRide(RIDE_T0 + 331, false), GuidanceEvent.NONE);
    Test.assertEqual(g.updateRide(RIDE_T0 + 620, false), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual(g.gotOff(), GuidanceEvent.RIDE_ENDED);
    Test.assertEqual(g.along, 1000.0f);
    return g.nextRide() == null;
}

//! GPS that comes and goes in a station puts the walker on board at most
//! once: after a fix at the stop, the departure that was due is given up.
(:test)
function rideDoesNotFlickerWithPatchyGps(logger as Logger) as Boolean {
    var g = Fixtures.waitingUnderground();
    var boarded = 0;
    for (var t = 300; t < 500; t++) {
        // A fix at the stop for one second in ten.
        var fix = t % 10 == 5;
        if (fix) {
            g.update(0.0f, 95.0f, t);
        }
        if (g.updateRide(RIDE_T0 + t, fix) == GuidanceEvent.NEXT_STOP_OFF) {
            boarded++;
        }
        g.chooseDepartures(RIDE_T0 + t, 1.25f);
    }
    Test.assertEqual((g.currentRide() as Ride).current.key, 8);
    return boarded <= 1 && g.ridePhase == RidePhase.WAITING;
}

//! The watch follows the first departure the walker can catch, and the one
//! they choose until it has left.
(:test)
function rideChoosesADepartureTheWalkerCanCatch(logger as Logger) as Boolean {
    var g = new Guidance();
    var route = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0));
    g.setRoute(route);
    var ride = route.rides[0];
    // 100 m to the stop take 80 s, and the station a minute: the first is out of reach, the second is not.
    ride.setDepartures(Fixtures.departuresOf([[9, 900], [5, 120], [6, 150], [7, 300]]), false);
    Test.assertEqual(ride.departures[0].key, 5);
    Test.assert(g.chooseDepartures(RIDE_T0, 1.25f));
    Test.assertEqual(ride.current.key, 6);
    Test.assert(!g.chooseDepartures(RIDE_T0 + 1, 1.25f));
    // DOWN, DOWN and once more at the end of the list.
    Test.assert(ride.take(RIDE_T0, 1));
    Test.assert(ride.take(RIDE_T0, 1));
    Test.assert(!ride.take(RIDE_T0, 1));
    Test.assertEqual(ride.current.key, 9);
    Test.assert(!g.chooseDepartures(RIDE_T0 + 2, 1.25f));
    // The phone drops it, cancelled: the watch follows another.
    ride.setDepartures(Fixtures.departuresOf([[6, 150], [7, 300]]), false);
    Test.assert(g.chooseDepartures(RIDE_T0 + 3, 1.25f));
    return ride.current.key == 6;
}

//! Above ground GPS knows which vehicle it is: the one that left when the
//! walker did, whatever the watch expected.
(:test)
function rideTakesTheVehicleThatLeftWithTheWalker(logger as Logger) as Boolean {
    var g = new Guidance();
    var route = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0));
    g.setRoute(route);
    route.rides[0].setDepartures(Fixtures.departuresOf([[7, 300], [8, 600], [9, 900]]), false);
    g.update(0.0f, 90.0f, 0);
    Test.assertEqual(g.updateRide(RIDE_T0 + 200, true), GuidanceEvent.AT_STOP);
    g.chooseDepartures(RIDE_T0 + 200, 1.25f);
    g.update(0.0f, 160.0f, 1);
    Test.assertEqual(g.updateRide(RIDE_T0 + 630, true), GuidanceEvent.NEXT_STOP_OFF);
    Test.assertEqual((g.currentRide() as Ride).current.key, 8);
    g.update(0.0f, 920.0f, 2);
    Test.assertEqual(g.updateRide(RIDE_T0 + 650, true), GuidanceEvent.GET_OFF);
    return g.getOffSure;
}

(:test)
function departureDropsMalformedEntries(logger as Logger) as Boolean {
    var message = Fixtures.departures([[7, RIDE_T0]]);
    var stops = message["stops"] as Array;
    var good = (message["list"] as Array)[0] as Array;
    Test.assert(Departure.fromEntry(good, stops) != null);
    Test.assert(Departure.fromEntry(null, stops) == null);
    Test.assert(Departure.fromEntry(good.slice(0, 9), stops) == null);
    // A pattern that is not there, and times that do not match its stops.
    var entry = good.slice(0, null);
    entry[8] = 1;
    Test.assert(Departure.fromEntry(entry, stops) == null);
    entry = good.slice(0, null);
    entry[9] = [1, 2];
    return Departure.fromEntry(entry, stops) == null;
}

//! The message the phone app built from Transitous's answer for trains from
//! Amsterdam Centraal to Utrecht Centraal on 17 December 2026, as it was sent
//! (TransitousTest has the answer): an express and trains with a stop between.
(:test)
function departuresOfThePhoneAreRead(logger as Test.Logger) as Boolean {
    var message = {"t" => "deps", "id" => 7, "ride" => 0,
        "stops" => [[["Utrecht Centraal", 1000]], [["Amsterdam Amstel", 210], ["Utrecht Centraal", 1000]]],
        "list" => [
            [1145236656, 3, "ICE 123", "Frankfurt (M) Hbf", -1, "5", 1797499980, 1, 0, [1797501540]],
            [1649409718, 3, "IC27", "Maastricht", -1, "4", 1797500040, 1, 1, [1797500640, 1797501720]],
            [1854029503, 3, "IC29", "Heerlen", -1, "4b", 1797500700, 1, 1, [1797501120, 1797502260]]
        ]};
    var list = message["list"] as Array;
    var read = [] as Array<Departure>;
    for (var i = 0; i < list.size(); i++) {
        read.add(Departure.fromEntry(list[i] as Object?, message["stops"] as Array) as Departure);
    }
    Test.assertEqual(read[0].line, "ICE 123");
    Test.assertEqual(read[0].stopNames.size(), 1);
    Test.assertEqual(read[0].kind, RideKind.TRAIN);
    Test.assertEqual(read[1].platform, "4");
    Test.assert(read[1].live);
    Test.assertEqual(read[1].stopNames[0], "Amsterdam Amstel");
    Test.assertEqual(read[2].arrives(), 1797502260);
    return true;
}
