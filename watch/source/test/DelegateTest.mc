import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Test;
import Toybox.Time;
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

//! START opens the menu and changes nothing; Pause and Resume are its first
//! choice, so START twice pauses and START twice resumes.
(:test)
function delegateStartOpensTheMenuAndChangesNothing(logger as Logger) as Boolean {
    var c = new NavController();
    var delegate = new NavDelegate(c);
    // Without a route or a recording START offers a free ride or walk
    // (delegateStartOnTheWaitingPageOffersAFreeRecording), but starts nothing yet.
    delegate.onSelect();
    Test.assert(!c.recorder.hasSession());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);

    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    delegate.onSelect();
    Test.assert(c.recorder.isRecording());
    Test.assert(!c.isPaused());
    // The menu's choices; its delegate closes the menu.
    new WalkMenuDelegate(c).onSelect(new WatchUi.MenuItem("Pause", null, :pause, null));
    Test.assert(c.isPaused());
    c.clearExpiredToast(c.millis() / 1000 + 60);
    Test.assertEqual(c.notice() as String, "Paused");
    // Looking at the menu does not resume either.
    delegate.onSelect();
    Test.assert(c.isPaused());
    new WalkMenuDelegate(c).onSelect(new WatchUi.MenuItem("Resume", null, :resume, null));
    Test.assert(c.recorder.isRecording());
    Test.assertEqual(c.notice() as String, "Recording");
    return true;
}

//! UP and DOWN work only where they are marked: on the numbers page they
//! must not zoom the map the walker cannot see. Holding UP names the buttons,
//! which a page also does by itself the first three times BACK opens it.
(:test)
function delegateButtonsAreNamedByWhatTheyDo(logger as Logger) as Boolean {
    Application.Storage.deleteValue("names");
    var c = new NavController();
    var delegate = new NavDelegate(c);
    Test.assertEqual(c.buttonNames()[3] as String, "Exit");
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    // Not over the toast that a route came.
    Test.assert(!c.namesShown());
    c.clearExpiredToast(c.millis() / 1000 + 60);
    Test.assert(c.namesShown());
    Test.assertEqual(c.buttonNames()[0] as String, "Zoom in");
    Test.assertEqual(c.buttonNames()[3] as String, "Numbers");
    var zoom = c.zoomIndex;
    delegate.onNextPage();
    Test.assertEqual(c.zoomIndex, zoom - 1);
    for (var i = 0; i < 4; i++) {
        delegate.onBack();
        Test.assert(c.showData);
        Test.assertEqual(c.namesShown(), i < 3);
        Test.assert(c.buttonNames()[0] == null);
        Test.assertEqual(c.buttonNames()[3] as String, "Map");
        delegate.onPreviousPage();
        Test.assertEqual(c.zoomIndex, zoom - 1);
        delegate.onBack();
    }
    Test.assert(!c.namesShown());
    delegate.onMenu();
    Test.assert(c.namesShown());
    delegate.onPreviousPage();
    Application.Storage.deleteValue("names");
    return true;
}

//! A walk the phone stopped still records, as a free one: BACK does not
//! close the app, and START opens its menu.
(:test)
function delegateBackKeepsTheAppWithARecording(logger as Logger) as Boolean {
    var c = new NavController();
    var delegate = new NavDelegate(c);
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.onMessage({"t" => "stop"});
    Test.assert(c.recorder.isRecording());
    Test.assert(delegate.onBack());
    Test.assert(c.recorder.isRecording());
    Test.assert(delegate.onSelect());
    Test.assert(c.recorder.isRecording());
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
    // Nothing needs GPS now, but it goes off only as the app closes.
    Test.assert(!c.gpsOn);
    c.checkGps(c.millis() + c.GPS_SETTLE_MS);
    Test.assert(c.gpsRunning);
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
//! without a route. During one, UP, DOWN and BACK do nothing, and
//! START opens its menu, as for a walk the phone stopped.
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
    // One page: the buttons are taken, so the app stays open.
    var zoom = c.zoomIndex;
    Test.assert(delegate.onNextPage());
    Test.assert(delegate.onPreviousPage());
    Test.assert(delegate.onBack());
    Test.assertEqual(c.zoomIndex, zoom);
    Test.assert(c.recorder.isRecording());
    // START opens its menu.
    Test.assert(delegate.onSelect());
    Test.assert(c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    Application.Storage.deleteValue("free.ride");
    return true;
}

//! One button lights up only when the walker probably needs it, and START's
//! word is what its menu begins with: nothing on the way, the last minute
//! before the train, the walker's stop, and a pause.
(:test)
function delegateLightsTheButtonNeededNow(logger as Logger) as Boolean {
    var bitmap = Graphics.createBufferedBitmap({:width => 260, :height => 260}).get() as Graphics.BufferedBitmap;
    var c = new NavController();
    var view = new MapView(c);
    // The first page says itself what START offers.
    Test.assert(c.suggestion() == null);
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(c.suggestion() == null);
    c.pauseRecording();
    var lit = c.suggestion() as [Number, String];
    Test.assertEqual(lit[0], Buttons.START);
    Test.assertEqual(lit[1], "Resume");
    c.clearExpiredToast(c.millis() / 1000 + 60);
    view.onUpdate(bitmap.getDc());

    c = StationFixtures.underground();
    view = new MapView(c);
    // Departs at 300, and nothing lights up long before.
    Fixtures.rideTickAt(c, 200);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.WAITING);
    Test.assert(c.suggestion() == null);
    Fixtures.rideTickAt(c, 245);
    lit = c.suggestion() as [Number, String];
    Test.assertEqual(lit[0], Buttons.START);
    Test.assertEqual(lit[1], "I'm on board");
    view.onUpdate(bitmap.getDc());
    c.gotOn();
    c.atStop(0);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.ABOARD);
    Test.assert(c.suggestion() == null);
    // The stop before the walker's.
    c.atStop(1);
    // By the timetable, once it has stood there a while.
    Fixtures.rideTickAt(c, 285);
    Test.assertEqual(c.guidance.ridePhase, RidePhase.NEXT_OFF);
    lit = c.suggestion() as [Number, String];
    Test.assertEqual(lit[1], "I got off");
    view.onUpdate(bitmap.getDc());
    c.gotOff();
    return c.suggestion() == null;
}

//! On the map near a stop BACK lights up with what it opens; on the page it
//! opened nothing does.
(:test)
function delegateLightsBackNearAStop(logger as Logger) as Boolean {
    var c = new NavController();
    c.clockShift = RIDE_T0 - Time.now().value();
    c.onMessage(Fixtures.tripMessage(RIDE_T0));
    Test.assert(!c.showsRide() && !c.showData);
    var lit = c.suggestion() as [Number, String];
    Test.assertEqual(lit[0], Buttons.BACK);
    Test.assertEqual(lit[1], "Metros");
    var bitmap = Graphics.createBufferedBitmap({:width => 260, :height => 260}).get() as Graphics.BufferedBitmap;
    new MapView(c).onUpdate(bitmap.getDc());
    new NavDelegate(c).onBack();
    Test.assert(c.showsRide());
    return c.suggestion() == null;
}
