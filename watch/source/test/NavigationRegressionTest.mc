import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Test;
import Toybox.Position;

//! Feed the same synthetic journey to the watch and phone clocks.
(:test)
module RideReplay {
    function watchAt(c as NavController, seconds as Number, metres as Number, quality as Position.Quality) as Void {
        c.timerShift = 1000 * seconds;
        c.clockShift = seconds;
        var info = new Position.Info();
        info.accuracy = quality;
        info.speed = 6.0f;
        info.position = new Position.Location({:latitude => Fixtures.LAT0 + metres / 111195.08d, :longitude => Fixtures.LON0, :format => :degrees});
        c.onPosition(info);
    }

    function phoneAt(c as NavController, seconds as Number, metres as Number, age as Number) as Void {
        c.timerShift = 1000 * seconds;
        c.clockShift = seconds;
        var msg = Fixtures.phonePosition(metres / 111195.08d, 6.0f);
        msg["at"] = c.epochNow() - age;
        c.onMessage(msg);
    }

    function route() as NavController {
        var c = new NavController();
        c.applyGps(c.millis());
        c.phoneOverride = true;
        c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 800]], [[1, TurnCode.ARRIVE, ""]]));
        return c;
    }
}

(:test)
function controllerRejectsOlderPhoneMovementAfterAPoorWatchFix(logger as Logger) as Boolean {
    var c = RideReplay.route();
    RideReplay.watchAt(c, 0, 0, Position.QUALITY_GOOD);

    c.timerShift = 15000;
    c.checkPhoneGps(c.millis());
    RideReplay.watchAt(c, 24, 144, Position.QUALITY_POOR);
    var before = c.guidance.along;
    RideReplay.phoneAt(c, 25, 102, 8);
    var during = c.guidance.along;
    Test.assertEqual(c.track.ts.size(), 2);
    RideReplay.watchAt(c, 26, 156, Position.QUALITY_POOR);
    RideReplay.watchAt(c, 27, 162, Position.QUALITY_POOR);
    RideReplay.phoneAt(c, 28, 156, 2);
    Test.assertEqual(before, during);
    Test.assert(c.fromPhone && c.track.ts.size() == 3);
    Test.assert(Fixtures.near(c.guidance.along, 156.0f, 1.0f));
    return Fixtures.near(c.recordedMetres() as Float, 12.0f, 1.0f);
}

(:test)
function controllerUsesTheNewestHeldFixOnceWhenThePhoneExpires(logger as Logger) as Boolean {
    var c = RideReplay.route();
    c.timerShift = 15000;
    c.checkPhoneGps(c.millis());
    RideReplay.phoneAt(c, 33, 0, 17);
    RideReplay.watchAt(c, 34, 6, Position.QUALITY_GOOD);
    RideReplay.watchAt(c, 35, 12, Position.QUALITY_GOOD);
    c.timerShift = 36100;
    c.checkGps(c.millis());
    c.checkPhoneGps(c.millis());
    Test.assert(!c.fromPhone && !c.gpsLost() && c.hasFreshFix());
    Test.assert(Fixtures.near(c.guidance.along, 12.0f, 1.0f));
    c.checkGps(c.millis());
    Test.assertEqual(c.track.ts.size(), 2);
    c.timerShift = 45100;
    Test.assert(c.gpsLost());
    RideReplay.phoneAt(c, 46, 60, 2);
    return c.fromPhone;
}

(:test)
function controllerPausesTheTrackAndArrivalWhileGpsStaysOn(logger as Logger) as Boolean {
    var c = RideReplay.route();
    RideReplay.watchAt(c, 0, 0, Position.QUALITY_GOOD);
    c.pauseRecording();
    RideReplay.watchAt(c, 40, 120, Position.QUALITY_GOOD);
    RideReplay.watchAt(c, 260, 796, Position.QUALITY_GOOD);
    var msg = c.summaryMessage(false);
    Test.assert(c.gpsRunning && !c.gpsLost() && !c.hasFreshFix());
    Test.assert(!c.recorder.isRecording() && !c.guidance.hasArrived);
    Test.assert(c.track.ts.size() == 1 && msg.hasKey("trk"));
    Test.assertEqual((msg["sum"] as Dictionary)["arr"] as Number, -1);
    c.resumeRecording();
    RideReplay.watchAt(c, 261, 796, Position.QUALITY_GOOD);
    return c.guidance.hasArrived && c.track.ts.size() == 2;
}

(:test)
function controllerResumesTheRecordingWhenTransitGuidanceEnds(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    c.onMessage(Fixtures.oneStopMessage(c.epochNow()));
    RideReplay.watchAt(c, 5, 90, Position.QUALITY_GOOD);
    RideReplay.watchAt(c, 305, 180, Position.QUALITY_GOOD);
    Test.assert(c.guidance.ridePhase >= RidePhase.ABOARD && !c.recorder.isRecording());
    c.onMessage({"t" => "stop"});
    RideReplay.watchAt(c, 345, 300, Position.QUALITY_GOOD);
    c.timerShift = 370000;
    c.checkPhoneGps(c.millis());
    Test.assert(c.isFree() && c.guidance.ridePhase == RidePhase.NONE && c.guidance.rideIndex < 0);
    return c.recorder.isRecording() && c.phoneGpsAsks > 0;
}

(:test)
function controllerCanAskForGpsAfterLeavingTheTimetable(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    c.onMessage(Fixtures.oneStopMessage(c.epochNow()));
    RideReplay.watchAt(c, 5, 90, Position.QUALITY_GOOD);
    c.onMessage({"t" => "stop"});
    c.timerShift = 120000;
    c.checkPhoneGps(c.millis());
    Test.assert(c.isFree() && c.guidance.ridePhase == RidePhase.NONE);
    return c.recorder.isRecording() && c.phoneGpsAsks > 0;
}

(:test)
function controllerAsksForGpsOnAnUncertainApproachToAStop(logger as Logger) as Boolean {
    var c = new NavController();
    c.applyGps(c.millis());
    var message = Fixtures.tripMessage(c.epochNow());
    var pts = [[0, 0], [0, 350], [0, 650], [0, 950], [0, 1250], [100, 1250]] as Array<Array<Number>>;
    message["pts"] = Fixtures.base64(Fixtures.points(pts));
    c.onMessage(message);
    RideReplay.watchAt(c, 5, 100, Position.QUALITY_GOOD);
    c.timerShift = 16000;
    c.tickRide();
    c.timerShift = 21000;
    c.checkPhoneGps(c.millis());
    Test.assert(c.gpsLost() && c.guidance.ridePhase == RidePhase.WAITING);
    Test.assertEqual(c.phoneGpsAsks, 1);
    c.phoneOverride = true;
    c.onMessage({"t" => "pos", "st" => 2});
    Test.assert(c.gpsHint() != null);
    RideReplay.phoneAt(c, 22, 130, 1);
    return c.fromPhone && c.guidance.ridePhase == RidePhase.NONE;
}

(:test)
function controllerClearsReroutingWhenReturningAtATurn(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    c.applyGps(c.millis());
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200], [200, 200]], [[1, TurnCode.RIGHT, "Turn"], [2, TurnCode.ARRIVE, ""]]));
    var grid = c.projection as Geo.Projection;
    var away = grid.toDegrees(-80.0f, 100.0f);
    c.updatePosition(away[0], away[1], null, 1.0f, 1);
    c.updatePosition(away[0], away[1], null, 1.0f, 12);
    Test.assert(c.guidance.isOffRoute);
    // Model two pending requests after twenty seconds without a reply.
    c.reroutesUnanswered = 2;
    c.rerouting = true;
    var p = grid.toDegrees(0.0f, 160.0f);
    c.updatePosition(p[0], p[1], null, 1.0f, 80);
    return !c.guidance.isOffRoute && !c.rerouting && c.reroutesUnanswered == 0;
}

(:test)
function controllerIgnoresAnOldStreetAnswerAndKeepsTheFreeRideId(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage({"t" => "free", "ride" => 1, "fid" => 41});
    RideReplay.watchAt(c, 1, 0, Position.QUALITY_GOOD);
    var first = c.hereMessage();
    Test.assertEqual(first["fid"] as Number, 41);
    RideReplay.watchAt(c, 20, 114, Position.QUALITY_GOOD);
    RideReplay.watchAt(c, 40, 234, Position.QUALITY_GOOD);
    c.onMessage({"t" => "here", "st" => "first", "qid" => first["qid"]});
    RideReplay.watchAt(c, 41, 240, Position.QUALITY_GOOD);
    Test.assert(c.heresAsked == 3 && c.freeStreet.equals(""));
    c.onMessage({"t" => "here", "st" => "current", "qid" => c.hereMessage()["qid"]});
    Test.assert(c.freeStreet.equals("current"));
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 800]], [[1, TurnCode.ARRIVE, ""]]));
    return (c.summaryMessage(false)["sum"] as Dictionary)["fid"] as Number == 41;
}

(:test)
function controllerTimersFollowTheVisiblePage(logger as Logger) as Boolean {
    var c = RideReplay.route();
    RideReplay.watchAt(c, 1, 0, Position.QUALITY_GOOD);
    c.showData = true;
    c.timerShift = 30000;
    Test.assert(c.gpsLost() && c.needsTimedDraw(c.epochNow()));
    c.pauseRecording();
    c.onMessage({"t" => "stop"});
    Test.assert(!c.recorder.isRecording());
    var m = new NavController();
    m.onMessage(Fixtures.oneStopMessage(m.epochNow()));
    RideReplay.watchAt(m, 1, 90, Position.QUALITY_GOOD);
    m.timerShift = 30000;
    m.beginFrame();
    var t = m.epochNow();
    m.refreshRideAt(t + 25);
    m.refreshRideAt(t + 8);
    m.noteFrame(0);
    return m.gpsLost() && !m.needsTimedDraw(t + 7) && m.needsTimedDraw(t + 8);
}

//! An old answer must not leave poor positions suppressed if the phone goes silent.
(:test)
function controllerContinuesWithPoorFixesAfterALateReply(logger as Logger) as Boolean {
    var c = RideReplay.route();
    RideReplay.watchAt(c, 0, 0, Position.QUALITY_GOOD);
    c.timerShift = 15000;
    c.checkPhoneGps(c.millis());
    RideReplay.watchAt(c, 24, 144, Position.QUALITY_POOR);
    RideReplay.phoneAt(c, 25, 102, 8);
    RideReplay.watchAt(c, 33, 198, Position.QUALITY_POOR);
    return !c.fromPhone && c.hasFreshFix() && Fixtures.near(c.guidance.along, 198.0f, 1.0f);
}

//! A gap across pause does not count towards the phone's distance.
(:test)
function controllerRestartsPhoneDistanceAfterPause(logger as Logger) as Boolean {
    var c = Fixtures.phoneGpsRide();
    RideReplay.phoneAt(c, 16, 0, 0);
    RideReplay.phoneAt(c, 20, 20, 0);
    c.pauseRecording();
    RideReplay.phoneAt(c, 30, 80, 0);
    c.resumeRecording();
    RideReplay.phoneAt(c, 31, 90, 3);
    Test.assertEqual(c.track.ts.size(), 2);
    RideReplay.phoneAt(c, 34, 120, 1);
    RideReplay.phoneAt(c, 38, 140, 1);
    return c.track.ts.size() == 4 && Fixtures.near(c.recordedMetres() as Float, 40.0f, 1.0f);
}

//! A straight ride may wait one fix while the label stays the same.
//! A changed label, departure from the route or nearby turn cannot wait.
(:test)
function controllerDefersOnlyStraightRideFrames(logger as Logger) as Boolean {
    var c = new NavController();
    var msg = Fixtures.routeMessage(1, [[0, 0], [0, 2100]], [[1, TurnCode.ARRIVE, ""]]);
    msg["cfg"] = [30, 5, 120, 1, 1, 0, 2];
    c.onMessage(msg);
    c.zoomIndex = c.DEFAULT_RIDE_ZOOM;
    c.toast = null;
    var grid = c.projection as Geo.Projection;
    var points = [[0, 7, true], [0, 14, false], [0, 21, true], [0, 47, true], [0, 54, true],
        [16, 60, true], [20, 65, true], [0, 1900, true], [0, 1905, true]];
    for (var i = 0; i < points.size(); i++) {
        var p = grid.toDegrees(points[i][0].toFloat(), points[i][1].toFloat());
        Test.assertEqual(c.updatePosition(p[0], p[1], 0.0f, 7.0f, i + 1), points[i][2] as Boolean);
        Test.assert(Fixtures.near(c.y, points[i][1].toFloat(), 0.1f));
    }
    return true;
}

//! Countdown deadlines come from the rows actually displayed.
(:test)
function controllerRefreshesWhenTheDisplayedMinutesChange(logger as Logger) as Boolean {
    var c = new NavController();
    var t = c.epochNow();
    c.onMessage(Fixtures.tripMessage(t));
    RideReplay.watchAt(c, 5, 90, Position.QUALITY_GOOD);
    var bitmap = Graphics.createBufferedBitmap({:width => 260, :height => 260}).get() as Graphics.BufferedBitmap;
    var view = new MapView(c);
    view.onUpdate(bitmap.getDc());
    Test.assert(!c.needsTimedDraw(t + 60) && c.needsTimedDraw(t + 61));
    RideReplay.watchAt(c, 305, 180, Position.QUALITY_GOOD);
    view.onUpdate(bitmap.getDc());
    // GPS saw the metro leave 15 s before its time, so it arrives sooner too.
    return !c.needsTimedDraw(t + 315) && c.needsTimedDraw(t + 316);
}
