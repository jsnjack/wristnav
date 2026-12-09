import Toybox.Lang;
import Toybox.WatchUi;

//! Buttons, as in the watch's own activities: UP and DOWN zoom, BACK
//! switches between the map and the data page, and START pauses and shows
//! Resume, Save and Discard (showPauseMenu). Recording starts with the
//! route (NavController.startRecording). Save or Discard ends the walk and
//! closes the app. On the arrival page BACK returns to the map. Without a
//! route BACK leaves the app, through the pause menu while a recording runs.
class NavDelegate extends WatchUi.BehaviorDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        BehaviorDelegate.initialize();
        _c = controller;
    }

    function onPreviousPage() as Boolean {
        Log.line("button: up");
        _c.zoom(true);
        WatchUi.requestUpdate();
        return true;
    }

    function onNextPage() as Boolean {
        Log.line("button: down");
        _c.zoom(false);
        WatchUi.requestUpdate();
        return true;
    }

    //! Returns false on the waiting page, so the system closes the app as
    //! BACK does in other watch apps; while navigating a stray press must not.
    function onBack() as Boolean {
        Log.line("button: back");
        if (_c.guidance.route == null) {
            if (_c.recorder.hasSession()) {
                pause();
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

    //! Pauses and shows the pause menu; when paused, resumes. While
    //! navigating it also starts a recording that did not start with the
    //! route.
    function onSelect() as Boolean {
        Log.line("button: start");
        if (_c.recorder.isRecording()) {
            pause();
        } else if (_c.recorder.hasSession() || _c.guidance.route != null) {
            _c.resumeRecording();
        }
        WatchUi.requestUpdate();
        return true;
    }

    private function pause() as Void {
        if (_c.recorder.isRecording()) {
            _c.pauseRecording();
        }
        showPauseMenu(_c);
    }
}

//! The pause menu: Resume, Save or Discard; "ride" for a ride. Save and
//! Discard end the walk and close the app (NavController.finishWalk), and
//! Discard asks first. BACK leaves the recording paused, and START then
//! resumes it.
function showPauseMenu(c as NavController) as Void {
    var word = c.activityWord();
    var menu = new WatchUi.Menu2({:title => Format.capital(word) + " paused"});
    menu.addItem(new WatchUi.MenuItem("Resume", null, :resume, null));
    menu.addItem(new WatchUi.MenuItem("Save " + word, null, :save, null));
    menu.addItem(new WatchUi.MenuItem("Discard " + word, null, :discard, null));
    WatchUi.pushView(menu, new PauseMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! Acts on the pause menu.
class PauseMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        Menu2InputDelegate.initialize();
        _c = controller;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        if (id == :resume) {
            _c.resumeRecording();
        } else if (id == :save) {
            _c.finishWalk(true);
        } else if (id == :discard) {
            WatchUi.pushView(new WatchUi.Confirmation("Discard " + _c.activityWord() + "?"),
                new DiscardDelegate(_c), WatchUi.SLIDE_UP);
        }
        WatchUi.requestUpdate();
    }
}

//! Discards the walk on Yes; No leaves it paused.
class DiscardDelegate extends WatchUi.ConfirmationDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        ConfirmationDelegate.initialize();
        _c = controller;
    }

    function onResponse(response as WatchUi.Confirm) as Boolean {
        if (response == WatchUi.CONFIRM_YES) {
            _c.finishWalk(false);
        }
        return true;
    }
}
