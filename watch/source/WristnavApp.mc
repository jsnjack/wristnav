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
        _controller.start();
    }

    function onStop(state as Dictionary?) as Void {
        _controller.stop();
    }

    function getInitialView() as [WatchUi.Views] or [WatchUi.Views, WatchUi.InputDelegates] {
        var view = new MapView(_controller);
        return [view, new NavDelegate(_controller, view)];
    }
}
