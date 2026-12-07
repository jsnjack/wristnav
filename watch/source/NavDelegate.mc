import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

//! Buttons: UP and DOWN zoom, BACK switches to the data page, START records,
//! holding UP opens the menu. On the arrival page START saves the walk and
//! BACK returns to the map. Without a route BACK leaves the app.
class NavDelegate extends WatchUi.BehaviorDelegate {
    private var _c as NavController;
    private var _view as MapView;

    function initialize(controller as NavController, view as MapView) {
        BehaviorDelegate.initialize();
        _c = controller;
        _view = view;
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
            return false;
        }
        if (_c.showsArrival()) {
            _c.dismissArrival();
        } else {
            _view.showData = !_view.showData;
        }
        WatchUi.requestUpdate();
        return true;
    }

    function onSelect() as Boolean {
        if (_c.showsArrival()) {
            // The walk is over: START saves it instead of resuming it.
            if (_c.recorder.hasSession()) {
                _c.saveRecording();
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
        menu.addItem(new WatchUi.MenuItem("Exit", "Saves the " + _c.activityWord(), :exit, null));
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
            var word = _c.activityWord();
            _c.recorder.discard();
            _c.showToast(Format.capital(word) + " discarded");
        } else if (id == :stopNavigation) {
            _c.stopNavigation(true);
        } else if (id == :exit) {
            System.exit();
        }
        WatchUi.popView(WatchUi.SLIDE_DOWN);
    }
}
