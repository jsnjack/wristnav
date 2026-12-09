import Toybox.Application;
import Toybox.Lang;
import Toybox.WatchUi;

//! Street-view walking navigation; routes come from the phone app.
class WristnavApp extends Application.AppBase {
    private var _controller as NavController = new NavController();

    function initialize() {
        AppBase.initialize();
    }

    function onStart(state as Dictionary?) as Void {
        // The simulator starts the app before unit tests too, and sending to
        // the phone there blocks the test run (source/test/Fixtures.mc).
        if ($ has :UnitTestRun) {
            return;
        }
        Log.line("app: start " + _controller.version() + ", " + describe(state));
        _controller.start();
    }

    function onStop(state as Dictionary?) as Void {
        Log.line("app: stop, " + describe(state));
        _controller.stop();
    }

    //! The keys the system documents in a start or stop state, for the log:
    //! an app opened from a glance or by the phone is closed after a while
    //! without input unless it records; one opened from the activity list
    //! is not (docs/simulator.md).
    private function describe(state as Dictionary?) as String {
        if (state == null) {
            return "no state";
        }
        var keys = [:launchedFromGlance, :launchedFromComplication, :resume, :suspend] as Array<Symbol>;
        var names = ["launchedFromGlance", "launchedFromComplication", "resume", "suspend"] as Array<String>;
        var text = "";
        for (var i = 0; i < keys.size(); i++) {
            if (state.hasKey(keys[i])) {
                var value = state[keys[i]];
                text += names[i] + "=" + (value == null ? "null" : (value as Object).toString()) + " ";
            }
        }
        return text + "(" + state.size() + " keys)";
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        var view = new MapView(_controller);
        return [view, new NavDelegate(_controller)];
    }
}
