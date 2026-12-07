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

    c.stopNavigation(false);
    Test.assert(!delegate.onBack());
    return true;
}

//! A recording without an activity session, so tests need no sensors.
(:test)
class FakeRecorder extends Recorder {
    public var discarded as Boolean = false;

    function initialize() {
        Recorder.initialize();
    }

    function hasSession() as Boolean {
        return !discarded;
    }

    function discard() as Void {
        discarded = true;
    }
}

(:test)
function delegateAsksBeforeLeavingWithARecording(logger as Logger) as Boolean {
    var c = new NavController();
    var recorder = new FakeRecorder();
    c.recorder = recorder;
    var delegate = new NavDelegate(c);
    // BACK on the waiting page would close the app: with a recording it asks.
    Test.assert(delegate.onBack());
    WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    c.discardRecording();
    Test.assert(recorder.discarded);
    Test.assertEqual(c.currentToast() as String, "Walk discarded");
    Test.assert(!delegate.onBack());
    return true;
}
