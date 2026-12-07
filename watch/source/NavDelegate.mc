import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

//! Buttons: UP and DOWN zoom, BACK switches to the data page, START records,
//! holding UP opens the menu. Recording is opt-in: nothing is recorded until
//! START, and a recording is never saved without asking. On the arrival page
//! START asks whether to keep it and BACK returns to the map. Without a route
//! BACK leaves the app, asking first about a recording.
class NavDelegate extends WatchUi.BehaviorDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        BehaviorDelegate.initialize();
        _c = controller;
    }

    function onPreviousPage() as Boolean {
        _c.zoom(true);
        WatchUi.requestUpdate();
        return true;
    }

    function onNextPage() as Boolean {
        _c.zoom(false);
        WatchUi.requestUpdate();
        return true;
    }

    //! Returns false on the waiting page, so the system closes the app as
    //! BACK does in other watch apps; while navigating a stray press must not.
    function onBack() as Boolean {
        if (_c.guidance.route == null) {
            if (_c.recorder.hasSession()) {
                showRecordingMenu(_c, true);
                return true;
            }
            return false;
        }
        if (_c.showsArrival()) {
            _c.dismissArrival();
        } else {
            _c.showData = !_c.showData;
        }
        WatchUi.requestUpdate();
        return true;
    }

    function onSelect() as Boolean {
        if (_c.showsArrival()) {
            // The walk is over: START asks whether to keep it instead of resuming it.
            if (_c.recorder.hasSession()) {
                showRecordingMenu(_c, false);
            }
        } else {
            _c.toggleRecording();
        }
        WatchUi.requestUpdate();
        return true;
    }

    function onMenu() as Boolean {
        var menu = new WatchUi.Menu2({:title => "Wristnav"});
        if (_c.recorder.hasSession()) {
            var word = _c.activityWord();
            menu.addItem(new WatchUi.MenuItem("Save " + word, null, :save, null));
            menu.addItem(new WatchUi.MenuItem("Discard " + word, null, :discard, null));
        }
        if (_c.guidance.route != null) {
            menu.addItem(new WatchUi.MenuItem("Stop navigation", null, :stopNavigation, null));
        }
        menu.addItem(new WatchUi.MenuItem("Exit", null, :exit, null));
        WatchUi.pushView(menu, new NavMenuDelegate(_c), WatchUi.SLIDE_UP);
        return true;
    }
}

//! Acts on the menu opened by holding UP.
class NavMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        Menu2InputDelegate.initialize();
        _c = controller;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (id == :save) {
            _c.saveRecording();
        } else if (id == :discard) {
            _c.discardRecording();
        } else if (id == :stopNavigation) {
            _c.stopNavigation(true);
        } else if (id == :exit) {
            if (_c.recorder.hasSession()) {
                // Leaving with a recording asks whether to keep it.
                WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
                showRecordingMenu(_c, true);
                return;
            }
            System.exit();
        } else if (id == :saveExit) {
            _c.saveRecording();
            System.exit();
        } else if (id == :discardExit) {
            _c.discardRecording();
            System.exit();
        }
        WatchUi.popView(WatchUi.SLIDE_DOWN);
    }
}

//! Asks whether to keep the recorded walk or ride; [exitAfter] closes the
//! app once answered. BACK leaves the question unanswered and the recording
//! running.
function showRecordingMenu(c as NavController, exitAfter as Boolean) as Void {
    var word = c.activityWord();
    var menu = new WatchUi.Menu2({:title => "Keep the " + word + "?"});
    menu.addItem(new WatchUi.MenuItem("Save " + word, exitAfter ? "and exit" : null, exitAfter ? :saveExit : :save, null));
    menu.addItem(new WatchUi.MenuItem("Discard " + word, exitAfter ? "and exit" : null, exitAfter ? :discardExit : :discard, null));
    WatchUi.pushView(menu, new NavMenuDelegate(c), WatchUi.SLIDE_UP);
}
