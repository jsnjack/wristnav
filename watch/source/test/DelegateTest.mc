import Toybox.Application;
import Toybox.Lang;
import Toybox.System;
import Toybox.Test;
import Toybox.WatchUi;

(:test)
function delegateBackExitsOnlyWithoutARoute(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    var delegate = new NavDelegate(c);
    // Waiting page: BACK is left to the system, which closes the app.
    Test.assert(!delegate.onBack());

    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(delegate.onBack());
    Test.assert(c.showData);
    Test.assert(delegate.onBack());
    Test.assert(!c.showData);
    return true;
}

//! Navigation starts a recording, as a walk or a ride; a reroute and a
//! names-only copy of the route carry on with it.
(:test)
function delegateRecordingStartsWithTheRoute(logger as Logger) as Boolean {
    var c = new NavController();
    Test.assert(!c.recorder.hasSession());
    var message = Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]);
    message["cfg"] = [30, 10, 50, 1, 1];
    c.onMessage(message);
    Test.assert(c.recorder.isRecording());
    Test.assert(c.recorder.isRide());
    c.recorder.pause();
    c.onMessage(Fixtures.routeMessage(2, [[0, 0], [0, 300]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(c.recorder.hasSession());
    Test.assert(!c.recorder.isRecording());
    return true;
}

//! START pauses and shows the pause menu; START again resumes.
(:test)
function delegateStartPausesAndResumes(logger as Logger) as Boolean {
    var c = new NavController();
    var delegate = new NavDelegate(c);
    // Without a route or a recording START offers a free ride or walk
    // (delegateStartOnTheWaitingPageOffersAFreeRecording), but starts nothing yet.
    delegate.onSelect();
    Test.assert(!c.recorder.hasSession());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);

    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    delegate.onSelect();
    Test.assert(!c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    delegate.onSelect();
    Test.assert(c.recorder.isRecording());
    Test.assertEqual(c.currentToast() as String, "Recording");
    return true;
}

//! A walk the phone stopped still records, as a free one: BACK switches to
//! its map instead of closing the app, and START pauses it and asks.
(:test)
function delegateBackKeepsTheAppWithARecording(logger as Logger) as Boolean {
    var c = new NavController();
    var delegate = new NavDelegate(c);
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.onMessage({"t" => "stop"});
    Test.assert(c.recorder.isRecording());
    Test.assert(delegate.onBack());
    Test.assertEqual(c.freePage, FreePage.MAP);
    Test.assert(c.recorder.isRecording());
    Test.assert(delegate.onSelect());
    Test.assert(!c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    return true;
}

//! End walk and Save to Garmin end the recording and the navigation and
//! show the walk's summary; only Save to Garmin keeps the Garmin activity.
//! Any button then closes the app (which unit tests never do).
(:test)
function delegateEndingTheWalkShowsItsSummary(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.finishWalk(true);
    Test.assert(!c.recorder.hasSession());
    Test.assert(c.guidance.route == null);
    Test.assert(c.ended);
    Test.assertEqual((c.summary as Dictionary)["garmin"] as Number, 1);
    // GPS goes off GPS_SETTLE_MS after the recording ended, not with it.
    Test.assert(!c.gpsOn);
    Test.assert(c.gpsRunning);
    c.checkGps(System.getTimer() + c.GPS_SETTLE_MS);
    Test.assert(!c.gpsRunning);
    var delegate = new NavDelegate(c);
    Test.assert(delegate.onBack());
    Test.assert(delegate.onSelect());
    Test.assert(!c.recorder.hasSession());

    c = new NavController();
    c.onMessage(Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.finishWalk(false);
    Test.assert(!c.recorder.hasSession());
    Test.assert(c.ended);
    Test.assertEqual((c.summary as Dictionary)["garmin"] as Number, 0);
    // A new walk from the phone takes over from the summary page.
    c.onMessage(Fixtures.routeMessage(3, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(!c.ended);
    Test.assert(c.recorder.isRecording());
    Application.Storage.deleteValue("summaries");
    return true;
}

//! START on the waiting page offers a free ride or walk, a recording
//! without a route. During one, UP and DOWN go through its numbers, map,
//! Explore and Nearby, BACK switches between the numbers and the map, and
//! START pauses it and asks, as for a walk the phone stopped.
(:test)
function delegateStartOnTheWaitingPageOffersAFreeRecording(logger as Logger) as Boolean {
    var c = new NavController();
    var delegate = new NavDelegate(c);
    Test.assert(delegate.onSelect());
    Test.assert(!c.recorder.hasSession());
    // The menu's choice; its delegate closes the menu.
    new FreeMenuDelegate(c).onSelect(new WatchUi.MenuItem("Free walk", null, :walk, null));
    Test.assert(c.isFree());
    Test.assert(c.recorder.isRecording());
    Test.assert(!c.recorder.isRide());
    // The numbers first; DOWN goes on to the map, Explore and Nearby, UP
    // back, and the zoom stays.
    var zoom = c.zoomIndex;
    Test.assertEqual(c.freePage, FreePage.NUMBERS);
    Test.assert(delegate.onNextPage());
    Test.assertEqual(c.freePage, FreePage.MAP);
    Test.assert(delegate.onNextPage());
    Test.assertEqual(c.freePage, FreePage.EXPLORE);
    Test.assert(delegate.onNextPage());
    Test.assertEqual(c.freePage, FreePage.NEARBY);
    Test.assert(delegate.onNextPage());
    Test.assertEqual(c.freePage, FreePage.NUMBERS);
    Test.assert(delegate.onPreviousPage());
    Test.assertEqual(c.freePage, FreePage.NEARBY);
    Test.assertEqual(c.zoomIndex, zoom);
    // BACK goes to the numbers from any other page, then switches between
    // the numbers and the map, and the recording runs on.
    Test.assert(delegate.onBack());
    Test.assertEqual(c.freePage, FreePage.NUMBERS);
    Test.assert(delegate.onBack());
    Test.assertEqual(c.freePage, FreePage.MAP);
    Test.assert(delegate.onBack());
    Test.assertEqual(c.freePage, FreePage.NUMBERS);
    Test.assert(c.recorder.isRecording());
    // START pauses it and shows the pause menu.
    Test.assert(delegate.onSelect());
    Test.assert(!c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    Application.Storage.deleteValue("free.ride");
    return true;
}
