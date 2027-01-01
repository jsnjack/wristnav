import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Test;
import Toybox.Time;
import Toybox.WatchUi;

//! A trip that does not go to plan, as on 29 December 2026: from Sloterdijk
//! by any of its trains to Centraal, and on by tram 26.
(:test)
module TripPlanFixtures {
    //! 400 m to the train at t0 + 600, 900 m aboard, 500 m to the tram at t0 + 1500.
    function message(t0 as Number) as Dictionary {
        var message = Fixtures.routeMessage(1, [[0, 0], [0, 400], [0, 1300], [500, 1300], [500, 1700], [500, 2100], [500, 2300]],
            [[1, TurnCode.BOARD, "S48"], [2, TurnCode.ALIGHT, "Centraal"], [3, TurnCode.BOARD, "26"], [5, TurnCode.ALIGHT, "Vennepluimstraat"],
            [6, TurnCode.ARRIVE, ""]]);
        message["legs"] = [
            [1, 2, "S48", "Amsterdam Centraal", -1, "8", t0 + 600, t0 + 900, [[2, "Amsterdam Centraal", t0 + 900]], 1, "Amsterdam Sloterdijk", RideKind.TRAIN],
            [3, 5, "26", "IJburg", 0xF19D33, "C1", t0 + 1500, t0 + 2100, [[4, "Rietlandpark", t0 + 1800], [5, "Vennepluimstraat", t0 + 2100]], 20,
                "Centraal Station", RideKind.TRAM]];
        message["ways"] = [[400, [[StationAction.STAIRS, "", 0], [StationAction.PLATFORM, "8", 20]]],
            [420, [[StationAction.STAIRS_DOWN, "street level", 60], [StationAction.THROUGH, "Oosttunnel", 40], [StationAction.EXIT, "", 0]]], []];
        return message;
    }

    //! A train of the station: [key, line, platform, seconds after t0].
    function trains(list as Array<Array>) as Dictionary {
        var entries = [] as Array<Array>;
        for (var i = 0; i < list.size(); i++) {
            var leaves = RIDE_T0 + (list[i][3] as Number);
            entries.add([list[i][0], RideKind.TRAIN, list[i][1], "Amsterdam Centraal", -1, list[i][2], leaves, 1, 0, [leaves + 300]]);
        }
        return {"t" => "deps", "id" => 1, "ride" => 0, "stops" => [[["Amsterdam Centraal", 1000]]], "list" => entries};
    }

    //! A walker metres along the first walk, seconds after t0, with the board of Sloterdijk.
    function walking(metres as Float, seconds as Number) as NavController {
        var c = new NavController();
        c.phoneOverride = true;
        c.clockShift = RIDE_T0 + seconds - Time.now().value();
        c.onMessage(message(RIDE_T0));
        c.onMessage(trains([[5, "IC28", "5", 300], [1, "S48", "8", 600], [2, "IC22", "8", 660], [3, "S81", "12", 660], [4, "IC27", "5", 1000]]));
        walkTo(c, metres);
        Fixtures.rideTickAt(c, seconds);
        return c;
    }

    function walkTo(c as NavController, metres as Float) as Void {
        var p = (c.projection as Geo.Projection).toDegrees(0.0f, metres);
        c.updatePosition(p[0], p[1], 0.0f, 1.3f, c.millis() / 1000);
    }

    function draw(c as NavController) as Void {
        var bitmap = Graphics.createBufferedBitmap({:width => 260, :height => 260}).get() as Graphics.BufferedBitmap;
        new MapView(c).onUpdate(bitmap.getDc());
    }
}

//! The trains and their platforms show before the station, not only on the platform.
(:test)
function tripShowsTheTrainsBeforeTheStation(logger as Logger) as Boolean {
    var c = TripPlanFixtures.walking(0.0f, 0);
    var ride = c.guidance.nextRide() as Ride;
    // Far off the map stays, with the next train above it.
    Test.assert(!c.showsRide());
    Test.assert(c.nearRide() == ride);
    TripPlanFixtures.draw(c);
    // BACK opens the list at any time, and DOWN chooses on the way there.
    c.nextPage();
    Test.assert(c.showsRide());
    Test.assertEqual(ride.current.key, 1);
    Test.assert(c.moveOnRide(1));
    Test.assertEqual(ride.current.line, "IC22");
    Test.assert(c.guidance.secondsToStop(c.epochNow()) > 300);
    TripPlanFixtures.draw(c);
    c.nextPage();
    Test.assert(c.showData);
    c.nextPage();
    Test.assert(!c.showData && !c.showsRide() && !c.showsStation());
    // Near the station it opens by itself, once.
    TripPlanFixtures.walkTo(c, 220.0f);
    Fixtures.rideTickAt(c, 170);
    Test.assert(c.showsRide());
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NONE);
    c.nextPage();
    c.nextPage();
    Fixtures.rideTickAt(c, 171);
    return !c.showsRide();
}

//! "I took another": any train of the last minutes, whatever the watch followed.
(:test)
function tripTakesTheTrainTheWalkerSays(logger as Logger) as Boolean {
    var c = TripPlanFixtures.walking(380.0f, 700);
    var g = c.guidance;
    var ride = g.nextRide() as Ride;
    Test.assertEqual(StationFixtures.keys(ride.boardable(c.epochNow())), "5,1,2,3");
    var other = ride.departures[2];
    Test.assertEqual(other.line, "IC22");
    c.gotOnThis(other);
    Test.assertEqual(g.ridePhase, RidePhase.NEXT_OFF);
    Test.assertEqual(ride.current.line, "IC22");
    // It left at 11:00, 40 s ago, and arrives by its own times.
    Test.assertEqual(g.arrives(), RIDE_T0 + 960);
    // A stray fix short of the platform does not take that back.
    TripPlanFixtures.walkTo(c, 300.0f);
    Fixtures.rideTickAt(c, 705);
    Test.assertEqual(g.ridePhase, RidePhase.NEXT_OFF);
    TripPlanFixtures.draw(c);
    // On board it can still be corrected.
    c.gotOnThis(ride.departures[3]);
    Test.assertEqual(ride.current.line, "S81");
    // One that is not in the list changes nothing.
    c.gotOnThis(new Departure());
    return ride.current.line.equals("S81") && g.ridePhase == RidePhase.NEXT_OFF;
}

//! "I'm on board" counts also when the watch never saw the walker reach the stop.
(:test)
function tripBoardsWithoutHavingSeenTheStop(logger as Logger) as Boolean {
    var c = TripPlanFixtures.walking(150.0f, 610);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NONE);
    c.gotOn();
    Test.assertEqual(c.guidance.rideIndex, 0);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NEXT_OFF);
    return c.showsRide();
}

//! After the train: the way out to tram 26, then its departures. The stairs
//! of the planned train's platform are left out after another train.
(:test)
function tripLeadsToTheNextTram(logger as Logger) as Boolean {
    var c = TripPlanFixtures.walking(380.0f, 610);
    var g = c.guidance;
    c.hasFix = false;
    c.gotOn();
    c.gotOff();
    Test.assert(c.showsStation());
    Test.assertEqual((c.stationWay() as StationWay).size(), 3);
    Test.assertEqual((g.nextRide() as Ride).current.line, "26");
    TripPlanFixtures.draw(c);

    c = TripPlanFixtures.walking(380.0f, 700);
    c.hasFix = false;
    c.gotOnThis((c.guidance.nextRide() as Ride).departures[2]);
    c.gotOff();
    var way = c.stationWay() as StationWay;
    Test.assertEqual(way.size(), 2);
    Test.assertEqual(way.names[0], "Oosttunnel");
    Test.assertEqual(way.actions[1], StationAction.EXIT);
    c.moveOnRide(1);
    TripPlanFixtures.draw(c);
    // DOWN past the last step: the trams.
    c.moveOnRide(1);
    Test.assert(c.showsRide() && !c.showsStation());
    TripPlanFixtures.draw(c);
    // 500 m on foot count from the stop, also without GPS.
    var walk = c.guidance.secondsToStop(c.epochNow());
    Fixtures.rideTickAt(c, 760);
    return walk > 300 && (c.guidance.secondsToStop(c.epochNow()) - walk + 60).abs() <= 2;
}

//! "Other ways": the phone's trips as a menu, and only when asked for.
(:test)
function tripOffersOtherWays(logger as Logger) as Boolean {
    var c = TripPlanFixtures.walking(0.0f, 0);
    var trip = [RIDE_T0 + 900, RIDE_T0 + 2700, "IC22 > 26", "8"];
    c.onMessage({"t" => "opts", "id" => 1, "list" => [trip]});
    Test.assertEqual(c.options.size(), 0);
    c.askOptions();
    c.onMessage({"t" => "opts", "id" => 1, "list" => [trip, "bad"]});
    Test.assertEqual(c.options.size(), 0);
    c.askOptions();
    c.onMessage({"t" => "opts", "id" => 2, "list" => [trip]});
    Test.assertEqual(c.options.size(), 0);
    c.onMessage({"t" => "opts", "id" => 1, "list" => [trip, [RIDE_T0, RIDE_T0 + 60, "", ""]]});
    Test.assertEqual(c.options.size(), 2);
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    // No answer in half a minute is said, not left hanging.
    c.askOptions();
    Fixtures.rideTickAt(c, 60);
    var toast = c.currentToast();
    return toast != null && toast.equals("No answer");
}

//! At a busy stop two trams leave now while the watch follows a later one:
//! both show, after the one that left last and before the later ones.
(:test)
function tripListShowsWhatIsAtTheStopNow(logger as Logger) as Boolean {
    var ride = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0)).rides[0];
    ride.setDepartures(Fixtures.departuresOf([[1, -500], [2, -200], [3, -20], [4, 30], [7, 300], [8, 600], [9, 900]]), false);
    Test.assertEqual(ride.current.key, 7);
    var list = ride.listed(RIDE_T0);
    Test.assertEqual(StationFixtures.keys(list), "1,2,3,4,7,8,9");
    Test.assertEqual(ride.firstRow(list, RIDE_T0, 5), 1);
    // With four rows the one followed, and one after it, must show too.
    Test.assertEqual(ride.firstRow(list, RIDE_T0, 4), 2);
    Test.assertEqual((ride.leaving(RIDE_T0) as Departure).key, 3);
    // Once those left, the last of them stays above the one followed.
    Test.assertEqual(ride.firstRow(list, RIDE_T0 + 100, 4), 3);
    Test.assert(ride.leaving(RIDE_T0 + 100) == null);
    // The walker went down the list, and nothing is left behind its end.
    ride.take(RIDE_T0 + 100, 2);
    Test.assertEqual(ride.current.key, 9);
    Test.assertEqual(ride.firstRow(list, RIDE_T0 + 100, 4), 3);
    // Nothing left yet, and a list shorter than the page.
    return ride.firstRow(ride.departures.slice(4, null), RIDE_T0, 4) == 0;
}

//! "I'm on board" means the tram at the stop, not the later one the watch
//! follows, unless the walker chose that one.
(:test)
function tripBoardsWhatLeavesNow(logger as Logger) as Boolean {
    var ride = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0)).rides[0];
    ride.setDepartures(Fixtures.departuresOf([[6, 130], [7, 300], [8, 600]]), false);
    Test.assertEqual(ride.boarding(RIDE_T0 + 140).key, 6);
    // Nothing leaves now: the one followed while about on time, else the nearest.
    Test.assertEqual(ride.boarding(RIDE_T0 + 200).key, 7);
    ride.take(RIDE_T0 + 140, 1);
    Test.assertEqual(ride.current.key, 8);
    Test.assertEqual(ride.boarding(RIDE_T0 + 200).key, 6);
    ride.take(RIDE_T0 + 140, -1);
    Test.assertEqual(ride.current.key, 7);
    return ride.boarding(RIDE_T0 + 140).key == 7;
}

//! The tram of 31 December 2026: due at 18:28 without live times, it came
//! after 18:30. It stays in the list, on the map and for "I'm on board".
(:test)
function tripKeepsALateTramWithoutLiveTimes(logger as Logger) as Boolean {
    var ride = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0)).rides[0];
    var list = Fixtures.departuresOf([[5, -300], [6, 0], [7, 600], [8, 1200]]);
    ride.setDepartures(list, false);
    ride.follow(list[2]);
    // With live times it is gone after a minute.
    Test.assertEqual(StationFixtures.keys(ride.next(RIDE_T0 + 130, 3, false)), "7,8");
    for (var i = 0; i < list.size(); i++) {
        list[i].live = false;
    }
    Test.assertEqual(StationFixtures.keys(ride.next(RIDE_T0 + 130, 3, false)), "6,7,8");
    Test.assertEqual(ride.boarding(RIDE_T0 + 130).key, 6);
    Test.assertEqual(ride.firstRow(ride.listed(RIDE_T0 + 130), RIDE_T0 + 130, 4), 0);
    // Not for ever, and not once the walker said that it was not theirs.
    Test.assertEqual(StationFixtures.keys(ride.next(RIDE_T0 + 300, 3, false)), "7,8");
    ride.notBefore = RIDE_T0;
    return ride.leaving(RIDE_T0 + 130) == null;
}

//! Near a stop in the street the list opens once the walker stands still,
//! though the planner's stop is farther than 40 m; not while they walk.
(:test)
function tripOpensTheListForAWaitingWalker(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = true;
    c.clockShift = RIDE_T0 - Time.now().value();
    var message = Fixtures.tripMessage(RIDE_T0);
    var leg = (message["legs"] as Array)[0] as Array;
    leg[11] = RideKind.TRAM;
    c.onMessage(message);
    TripPlanFixtures.walkTo(c, 20.0f);
    Fixtures.rideTickAt(c, 1);
    Fixtures.rideTickAt(c, 20);
    Test.assert(!c.showsRide());
    TripPlanFixtures.draw(c);
    var p = (c.projection as Geo.Projection).toDegrees(0.0f, 20.0f);
    c.updatePosition(p[0], p[1], 0.0f, 0.0f, c.millis() / 1000);
    Fixtures.rideTickAt(c, 21);
    Test.assert(!c.showsRide());
    Fixtures.rideTickAt(c, 29);
    Test.assert(c.showsRide());
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NONE);
    TripPlanFixtures.draw(c);
    // The tram is there: the button lights up here too.
    Test.assert(c.suggestion() == null);
    Fixtures.rideTickAt(c, 250);
    Test.assertEqual((c.suggestion() as [Number, String])[1], "I'm on board");
    // BACK leaves the list, and it does not open again.
    c.nextPage();
    c.nextPage();
    Test.assert(!c.showsRide());
    Fixtures.rideTickAt(c, 280);
    return !c.showsRide();
}

//! Where three do not fit, what is there now and the next one stay; one that
//! is due goes first, unless nothing is there now.
(:test)
function tripMapLineKeepsWhatIsThereNow(logger as Logger) as Boolean {
    var dc = Screen.canvas((Graphics.createBufferedBitmap({:width => 10, :height => 10}).get() as Graphics.BufferedBitmap).getDc());
    var view = new MapView(new NavController());
    var ride = Route.fromMessage(Fixtures.oneStopMessage(RIDE_T0)).rides[0];
    var list = Fixtures.departuresOf([[5, -130], [6, 0], [7, 20], [8, 500]]);
    list[0].live = false;
    ride.setDepartures(list, false);
    Test.assertEqual(view.nextMinutes(dc, ride, RIDE_T0, false, 130), "52 · now, 8 min");
    ride.setDepartures(list.slice(1, null), false);
    Test.assertEqual(view.nextMinutes(dc, ride, RIDE_T0, false, 260), "52 · now, now, 8 min");
    list = Fixtures.departuresOf([[5, -130], [8, 500], [9, 1100]]);
    list[0].live = false;
    ride.setDepartures(list, false);
    var text = view.nextMinutes(dc, ride, RIDE_T0, true, 184);
    logger.debug(text);
    return text.find("due ") != null && text.find("8") != null && text.find("…") == null;
}
