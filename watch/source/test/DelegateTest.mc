import Toybox.Lang;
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
    // Without a route or a recording START does nothing.
    delegate.onSelect();
    Test.assert(!c.recorder.hasSession());

    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    delegate.onSelect();
    Test.assert(!c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    delegate.onSelect();
    Test.assert(c.recorder.isRecording());
    Test.assertEqual(c.currentToast() as String, "Recording");
    return true;
}

//! A walk the phone stopped still records: BACK on the waiting page pauses
//! it and asks, instead of closing the app.
(:test)
function delegateBackAsksBeforeLeavingWithARecording(logger as Logger) as Boolean {
    var c = new NavController();
    var delegate = new NavDelegate(c);
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.onMessage({"t" => "stop"});
    Test.assert(c.recorder.isRecording());
    Test.assert(delegate.onBack());
    Test.assert(!c.recorder.isRecording());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    return true;
}

//! Save and Discard end the recording and the navigation, and close the app.
(:test)
function delegateFinishingTheWalkEndsEverything(logger as Logger) as Boolean {
    var c = new NavController();
    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.finishWalk(true);
    Test.assert(!c.recorder.hasSession());
    Test.assert(c.guidance.route == null);
    Test.assert(c.closing);
    Test.assertEqual(c.currentToast() as String, "Walk saved");

    c = new NavController();
    c.onMessage(Fixtures.routeMessage(2, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    c.finishWalk(false);
    Test.assert(!c.recorder.hasSession());
    Test.assertEqual(c.currentToast() as String, "Walk discarded");
    return true;
}
