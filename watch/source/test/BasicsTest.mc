import Toybox.Lang;
import Toybox.Test;

(:test)
function projectionRoundTripsDegrees(logger as Logger) as Boolean {
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    var local = grid.toLocal(52.3700d, 4.9100d);
    var back = grid.toDegrees(local[0], local[1]);
    logger.debug("local " + local);
    // 0.0001 degrees of latitude is about 11 m; points are stored to the metre.
    return Fixtures.near(back[0], 52.3700d, 0.00002d) && Fixtures.near(back[1], 4.9100d, 0.00002d)
        && Fixtures.near(local[1], 266.9f, 1.0f) && Fixtures.near(local[0], 400.8f, 1.0f);
}

(:test)
function projectionKnowsItsOrigin(logger as Logger) as Boolean {
    var grid = new Geo.Projection(Fixtures.LAT0, Fixtures.LON0);
    return grid.hasOrigin(Fixtures.LAT0, Fixtures.LON0) && !grid.hasOrigin(Fixtures.LAT0 + 0.01d, Fixtures.LON0);
}

(:test)
function projectsOntoSegment(logger as Logger) as Boolean {
    var middle = Geo.projectOnSegment(5.0f, 5.0f, 0.0f, 0.0f, 10.0f, 0.0f);
    var beyond = Geo.projectOnSegment(14.0f, 3.0f, 0.0f, 0.0f, 10.0f, 0.0f);
    var point = Geo.projectOnSegment(3.0f, 4.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    return Fixtures.near(middle[0], 5.0f, 0.01f) && Fixtures.near(middle[1], 0.5f, 0.01f)
        && Fixtures.near(beyond[0], 5.0f, 0.01f) && Fixtures.near(beyond[1], 1.0f, 0.01f)
        && Fixtures.near(point[0], 5.0f, 0.01f) && Geo.distance(0.0f, 0.0f, 3.0f, 4.0f) == 5.0f;
}

(:test)
function decodesBase64AndSignedNumbers(logger as Logger) as Boolean {
    var bytes = Codec.fromBase64("ASz/OA==");
    return bytes.size() == 4 && Codec.int16(bytes, 0) == 300 && Codec.int16(bytes, 2) == -200;
}

(:test)
function routeFromMessageMeasuresDistances(logger as Logger) as Boolean {
    var route = Fixtures.route([[0, 0], [0, 100], [100, 100], [100, -50]],
        [[1, TurnCode.RIGHT, "Lindenstraat"], [9, TurnCode.ARRIVE, ""]]);
    Test.assertEqual(route.xs.size(), 4);
    Test.assertEqual(route.ys[3], -50.0f);
    Test.assertEqual(route.length, 350.0f);
    Test.assertEqual(route.cum[2], 200.0f);
    Test.assertEqual(route.turns[0].along, 100.0f);
    Test.assertEqual(route.turns[0].name, "Lindenstraat");
    // An index past the end is clamped to the last point.
    Test.assertEqual(route.turns[1].index, 3);
    Test.assertEqual(route.destination, "Cafe");
    return true;
}

//! A roundabout turn carries its exit and the way traffic goes round; a
//! route from a phone before 0.9 has neither and draws plain arrows.
(:test)
function routeReadsRoundabouts(logger as Logger) as Boolean {
    var route = Fixtures.route([[0, 0], [0, 100], [0, 200], [100, 200]],
        [[1, TurnCode.STRAIGHT, "Exit 2", 2, 0], [2, TurnCode.LEFT, "Exit 1 · Kade", 1, 1], [3, TurnCode.ARRIVE, ""]]);
    Test.assertEqual(route.turns[0].exit, 2);
    Test.assert(!route.turns[0].clockwise);
    Test.assertEqual(route.turns[1].exit, 1);
    Test.assert(route.turns[1].clockwise);
    Test.assertEqual(route.turns[2].exit, -1);
    return Fixtures.lShapedRoute().turns[0].exit == -1;
}

(:test)
function streetsParseRecordsAndBounds(logger as Logger) as Boolean {
    var bytes = Fixtures.street(StreetKind.MAIN, [[-10, 0], [40, 300]]);
    bytes.addAll(Fixtures.street(StreetKind.PATH, [[0, 0], [5, -20], [9, 1]]));
    // A set stored before 0.17, with no point count: its chunks are joined,
    // so the cut can fall anywhere.
    var streets = Streets.fromChunks(7, [
        Fixtures.base64(bytes.slice(0, 11)), Fixtures.base64(bytes.slice(11, null))], 0);
    Test.assert(streets.index(100));
    Test.assertEqual(streets.id, 7);
    Test.assertEqual(streets.size(), 2);
    Test.assertEqual(streets.firsts[2] - streets.firsts[1], 3);
    Test.assertEqual(streets.xs[streets.firsts[1] + 1], 5);
    Test.assertEqual(streets.ys[streets.firsts[1] + 1], -20);
    Test.assertEqual(streets.minX[0], -10);
    Test.assertEqual(streets.maxY[0], 300);
    Test.assertEqual(streets.minY[1], -20);
    // [paths, minor streets, main streets]
    var found = streets.overlapping(-100.0f, -100.0f, 100.0f, 400.0f, 100);
    Test.assert(found[0].size() == 1 && found[0][0] == 1);
    Test.assert(found[2].size() == 1 && found[2][0] == 0);
    return true;
}

//! The same bytes as the phone's StreetsTest.encodesEachPointAsAStepFromTheOneBefore.
(:test)
function streetsReadStepsFromThePointBefore(logger as Logger) as Boolean {
    var bytes = [0xA4, 0xCE, 0xFF, 0x80, 0x01, 0x2C, 0x00, 0x00, 0xF6, 0x05, 0x81, 0x81, 0xC0, 40, 0x00, 0x00]b;
    for (var i = 1; i < 40; i++) {
        bytes.addAll([0x00, 0x01]b);
    }
    var streets = Streets.fromBytes(1, bytes, 44);
    Test.assert(streets.index(1000));
    Test.assertEqual(streets.size(), 2);
    var x = [-50, 300, 290, 163];
    var y = [-1, 0, 5, -122];
    for (var i = 0; i < 4; i++) {
        Test.assertEqual(streets.xs[i], x[i]);
        Test.assertEqual(streets.ys[i], y[i]);
    }
    Test.assertEqual(streets.firsts[2], 44);
    Test.assertEqual(streets.xs[4], 163);
    Test.assertEqual(streets.ys[43], -122 + 39);
    Test.assertEqual(streets.minY[0], -122);
    Test.assertEqual(streets.maxX[0], 300);
    // [paths, minor streets, main streets]
    var found = streets.overlapping(-200.0f, -200.0f, 400.0f, 100.0f, 100);
    Test.assert(found[0].size() == 1 && found[0][0] == 1);
    Test.assert(found[1].size() == 1 && found[1][0] == 0);
    return true;
}

//! Each chunk starts from the origin, so the chunks of a stored set read one by one.
(:test)
function streetsReadEachChunkFromTheOrigin(logger as Logger) as Boolean {
    // A minor street of two points in each: 10, 0 to 10, 5 and 0, 20 to 5, 20.
    var streets = Streets.fromChunks(3, [
        Fixtures.base64([0xA2, 10, 0, 0, 5]b), Fixtures.base64([0xA2, 0, 20, 5, 0]b)], 4);
    Test.assert(streets.index(100));
    Test.assertEqual(streets.size(), 2);
    Test.assertEqual(streets.ys[1], 5);
    Test.assertEqual(streets.xs[2], 0);
    Test.assertEqual(streets.ys[2], 20);
    Test.assertEqual(streets.xs[3], 5);
    return true;
}

(:test)
function streetsIgnoreATruncatedRecord(logger as Logger) as Boolean {
    var bytes = Fixtures.street(StreetKind.MINOR, [[0, 0], [10, 10]]);
    bytes.addAll([StreetKind.MINOR, 5, 0, 1]b);
    var streets = Streets.fromBytes(1, bytes, 0);
    Test.assert(streets.index(100));
    return streets.size() == 1;
}

(:test)
function streetsIndexAFewPointsAtATime(logger as Logger) as Boolean {
    var bytes = Fixtures.street(StreetKind.MINOR, [[0, 0], [10, 10], [20, 0]]);
    bytes.addAll(Fixtures.street(StreetKind.PATH, [[5, 5], [5, 50]]));
    bytes.addAll(Fixtures.street(StreetKind.MAIN, [[-30, 7], [30, 7]]));
    var streets = Streets.fromBytes(1, bytes, 0);
    // A street counts its points plus three, so the first uses up a step of 4.
    Test.assert(!streets.index(4));
    Test.assertEqual(streets.size(), 1);
    // A step reads whole streets, at least one, until its budget is spent.
    Test.assert(!streets.index(1));
    Test.assertEqual(streets.size(), 2);
    Test.assert(streets.index(1));
    Test.assertEqual(streets.size(), 3);
    Test.assertEqual(streets.maxY[1], 50);
    Test.assertEqual(streets.minX[2], -30);
    Test.assertEqual(streets.overlapping(-50.0f, -50.0f, 50.0f, 50.0f, 100)[2][0], 2);
    return true;
}

(:test)
function streetsFindTheStreetsNearABox(logger as Logger) as Boolean {
    var bytes = Fixtures.street(StreetKind.MINOR, [[-20, -20], [20, 20]]);
    bytes.addAll(Fixtures.street(StreetKind.MINOR, [[1000, 0], [1010, 0]]));
    bytes.addAll(Fixtures.street(StreetKind.MAIN, [[-600, 30], [600, 30]]));
    bytes.addAll(Fixtures.street(StreetKind.MAIN, [[-600, 900], [600, 900]]));
    var streets = Streets.fromBytes(1, bytes, 0);
    Test.assert(streets.index(100));
    // [paths, minor streets, main streets]. The first street is filed in the
    // cell south-west of the box's; the third is longer than a cell.
    var found = streets.overlapping(5.0f, 5.0f, 50.0f, 50.0f, 100);
    Test.assertEqual(found[0].size(), 0);
    Test.assertEqual(found[1].size(), 1);
    Test.assertEqual(found[1][0], 0);
    Test.assertEqual(found[2].size(), 1);
    Test.assertEqual(found[2][0], 2);
    return true;
}

(:test)
function streetsLeaveOutPathsThenMinorStreetsOverBudget(logger as Logger) as Boolean {
    var bytes = Fixtures.street(StreetKind.PATH, [[0, 0], [10, 0], [20, 0]]);
    bytes.addAll(Fixtures.street(StreetKind.MINOR, [[0, 10], [20, 10]]));
    bytes.addAll(Fixtures.street(StreetKind.MAIN, [[0, 20], [20, 20]]));
    var streets = Streets.fromBytes(1, bytes, 0);
    Test.assert(streets.index(100));
    // A street costs its points plus one: main 3, minor 3, path 4.
    var found = streets.overlapping(-50.0f, -50.0f, 50.0f, 50.0f, 10);
    Test.assert(found[0].size() == 1 && found[1].size() == 1 && found[2].size() == 1);
    found = streets.overlapping(-50.0f, -50.0f, 50.0f, 50.0f, 9);
    Test.assert(found[0].size() == 0 && found[1].size() == 1 && found[2].size() == 1);
    found = streets.overlapping(-50.0f, -50.0f, 50.0f, 50.0f, 5);
    Test.assert(found[0].size() == 0 && found[1].size() == 0 && found[2].size() == 1);
    // A street the lookup checks costs one, found or not: this one lies in
    // a cell the box touches, east of the box.
    bytes.addAll(Fixtures.street(StreetKind.MINOR, [[60, 10], [80, 10]]));
    streets = Streets.fromBytes(2, bytes, 0);
    Test.assert(streets.index(100));
    found = streets.overlapping(-50.0f, -50.0f, 50.0f, 50.0f, 7);
    Test.assert(found[0].size() == 0 && found[1].size() == 1 && found[2].size() == 1);
    found = streets.overlapping(-50.0f, -50.0f, 50.0f, 50.0f, 6);
    Test.assert(found[0].size() == 0 && found[1].size() == 0 && found[2].size() == 1);
    return true;
}

(:test)
function trackSkipsSmallStepsAndThins(logger as Logger) as Boolean {
    var track = new Track();
    track.add(0.0f, 0.0f, 1000);
    track.add(3.0f, 0.0f, 1005);
    Test.assertEqual(track.xs.size(), 1);
    Test.assertEqual(track.ts[0], 1000);
    for (var i = 1; i <= 400; i++) {
        track.add(0.0f, i * 10.0f, 1000 + i * 7);
    }
    // 401 points thin to the newest and every other one before it, times too.
    Test.assertEqual(track.xs.size(), 201);
    Test.assertEqual(track.ts.size(), 201);
    Test.assertEqual(track.ys[200], 4000.0f);
    Test.assertEqual(track.ys[199], 3980.0f);
    Test.assertEqual(track.ts[200], 1000 + 400 * 7);
    Test.assertEqual(track.ts[199], 1000 + 398 * 7);
    track.clear();
    return track.xs.size() == 0 && track.ts.size() == 0;
}

(:test)
function codecWritesSecondsSinceAStart(logger as Logger) as Boolean {
    Test.assertEqual(Codec.seconds([] as Array<Number>, 0), "");
    // Before the start counts as 0, past 18 hours as 65535.
    var bytes = Codec.fromBase64(Codec.seconds([90, 100, 130, 1100, 100 + 70000] as Array<Number>, 100));
    Test.assertEqual(bytes.size(), 10);
    Test.assertEqual(Codec.int16(bytes, 0), 0);
    Test.assertEqual(Codec.int16(bytes, 2), 0);
    Test.assertEqual(Codec.int16(bytes, 4), 30);
    Test.assertEqual(Codec.int16(bytes, 6), 1000);
    return bytes[8] == 0xFF && bytes[9] == 0xFF;
}

(:test)
function formatsDistances(logger as Logger) as Boolean {
    Test.assertEqual(Format.distance(47.0f), "45 m");
    Test.assertEqual(Format.distance(48.0f), "50 m");
    Test.assertEqual(Format.distance(123.0f), "120 m");
    Test.assertEqual(Format.distance(996.0f), "1.0 km");
    Test.assertEqual(Format.distance(1234.0f), "1.2 km");
    Test.assertEqual(Format.distance(-3.0f), "0 m");
    Test.assertEqual(Format.difference(70.0f), "+70 m");
    Test.assertEqual(Format.difference(-40.0f), "-40 m");
    return true;
}

(:test)
function timeLeftLearnsTheWalkersOwnSpeed(logger as Logger) as Boolean {
    // Before any walking: the average speed with stops.
    Test.assertEqual(Format.travelSpeed(Format.WALKING_SPEED, 0.0f, 0.0f), Format.WALKING_SPEED);
    // Ten minutes at 6 km/h (1,000 m in 600 s): halfway from 4.5 to 6 km/h.
    var speed = Format.travelSpeed(Format.WALKING_SPEED, 1000.0f, 600.0f);
    Test.assert(speed > 1.45f && speed < 1.46f);
    // An hour at 6 km/h: close to the walker's own speed.
    speed = Format.travelSpeed(Format.WALKING_SPEED, 6000.0f, 3600.0f);
    Test.assert(speed > 1.60f && speed < 1.61f);
    // A long stop with the timer running holds at half the average.
    Test.assertEqual(Format.travelSpeed(Format.RIDING_SPEED, 100.0f, 7200.0f), Format.RIDING_SPEED / 2.0f);
    // A rider whose History says 18 km/h (5 m/s) starts there, not at 15.
    Test.assertEqual(Format.travelSpeed(5.0f, 0.0f, 0.0f), 5.0f);
    return true;
}

(:test)
function formatsTimes(logger as Logger) as Boolean {
    // On foot at 4.5 km/h, crossings included.
    Test.assertEqual(Format.travelTime(1000.0f, Format.WALKING_SPEED), "13 min");
    Test.assertEqual(Format.travelTime(6000.0f, Format.WALKING_SPEED), "1 h 20 min");
    // 7 km on a city bike at 15 km/h, traffic lights included.
    Test.assertEqual(Format.travelTime(7000.0f, Format.RIDING_SPEED), "28 min");
    Test.assertEqual(Format.minutesFor(7000.0f, Format.RIDING_SPEED), 28);
    Test.assertEqual(Format.clockAfter(14 * 60 + 9, 23, true), "14:32");
    Test.assertEqual(Format.clockAfter(23 * 60 + 50, 25, true), "0:15");
    Test.assertEqual(Format.clockAfter(14 * 60 + 9, 23, false), "2:32");
    Test.assertEqual(Format.clockAfter(11 * 60 + 50, 25, false), "12:15");
    Test.assertEqual(Format.speed(6.94f), "25.0");
    Test.assertEqual(Format.speed(null), "--");
    Test.assertEqual(Format.capital("ride"), "Ride");
    Test.assertEqual(Format.clock(216000), "3:36");
    Test.assertEqual(Format.clock(3725000), "1:02:05");
    Test.assertEqual(Format.pace(1.39f), "11:59");
    Test.assertEqual(Format.pace(null), "--:--");
    Test.assertEqual(Format.pace(0.1f), "--:--");
    return true;
}

//! The way back takes as long as the pace so far says, once there is a
//! pace to go by, and runs past sunset when it ends after it.
(:test)
function formatsTheTimeBack(logger as Logger) as Boolean {
    // 3 km in 15 minutes is 12 km/h: 2.1 km back takes 10.5 minutes.
    Test.assertEqual(Format.minutesBack(2100.0f, 3000.0f, 15 * 60000) as Number, 11);
    Test.assert(Format.minutesBack(2100.0f, 3000.0f, 59000) == null);
    Test.assert(Format.minutesBack(2100.0f, 90.0f, 15 * 60000) == null);
    var sunset = 1800000000;
    Test.assert(Format.backAfterSunset(sunset - 20 * 60, 28, sunset));
    Test.assert(!Format.backAfterSunset(sunset - 30 * 60, 28, sunset));
    // After sunset there is nothing to warn of.
    Test.assert(!Format.backAfterSunset(sunset + 60, 28, sunset));
    return true;
}

//! A wind within 45° of ahead is a headwind, within 45° of behind a
//! tailwind, and a crosswind between.
(:test)
function formatsTheSideOfTheWind(logger as Logger) as Boolean {
    Test.assertEqual(Format.windSide(0.0f), "HEADWIND");
    Test.assertEqual(Format.windSide(-0.7f), "HEADWIND");
    Test.assertEqual(Format.windSide(1.0f), "CROSSWIND");
    Test.assertEqual(Format.windSide(-2.0f), "CROSSWIND");
    Test.assertEqual(Format.windSide(2.5f), "TAILWIND");
    Test.assertEqual(Format.windSide(-3.1f), "TAILWIND");
    return true;
}
