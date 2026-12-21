import Toybox.Lang;
import Toybox.WatchUi;

//! Buttons, as in the watch's own activities: UP and DOWN zoom, or scroll
//! the timetable and the stops on the ride page, BACK switches between the
//! map and the data page, and START pauses and shows Resume, End walk and
//! Save to Garmin (showPauseMenu); on board it shows "I got off" and "Not on
//! board" instead of Resume (showRideMenu). Recording starts
//! with the route (NavController.startRecording). Ending the walk shows its
//! summary, which any button closes, and the app with it. On the arrival
//! page BACK returns to the map. Without a route BACK leaves the app, and
//! START on the waiting page offers a free ride or walk (showFreeMenu).
//! During a free ride UP and DOWN go through its pages and BACK switches
//! between its numbers and its map.
class NavDelegate extends WatchUi.BehaviorDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        BehaviorDelegate.initialize();
        _c = controller;
    }

    function onPreviousPage() as Boolean {
        Log.line("button: up");
        if (leftSummary() || switchedFreePage(-1)) {
            return true;
        }
        if (!_c.moveOnRide(-1)) {
            _c.zoom(true);
        }
        WatchUi.requestUpdate();
        return true;
    }

    function onNextPage() as Boolean {
        Log.line("button: down");
        if (leftSummary() || switchedFreePage(1)) {
            return true;
        }
        if (!_c.moveOnRide(1)) {
            _c.zoom(false);
        }
        WatchUi.requestUpdate();
        return true;
    }

    //! Returns false on the waiting page, so the system closes the app as
    //! BACK does in other watch apps; while navigating a stray press must not.
    function onBack() as Boolean {
        Log.line("button: back");
        if (leftSummary()) {
            return true;
        }
        if (_c.isFree()) {
            _c.switchFreeMap();
            WatchUi.requestUpdate();
            return true;
        }
        if (_c.guidance.route == null) {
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
        if (leftSummary()) {
            return true;
        }
        if (_c.guidance.ridePhase >= RidePhase.ABOARD) {
            // The recording rests during the ride, so there is nothing to pause.
            showRideMenu(_c);
        } else if (_c.recorder.isRecording()) {
            pause();
        } else if (_c.recorder.hasSession() || _c.guidance.route != null) {
            _c.resumeRecording();
        } else {
            showFreeMenu(_c);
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

    //! During a free ride DOWN goes to the next of its pages (numbers, map,
    //! Explore, Nearby) and UP to the one before; returns true then.
    private function switchedFreePage(step as Number) as Boolean {
        if (!_c.isFree()) {
            return false;
        }
        _c.turnFreePage(step);
        WatchUi.requestUpdate();
        return true;
    }

    //! On the summary page any button closes the app; returns true there.
    private function leftSummary() as Boolean {
        if (!_c.ended) {
            return false;
        }
        _c.leave();
        return true;
    }
}

//! The pause menu: Resume, End walk and Save to Garmin; "ride" for a ride.
//! Both endings send the walk to the phone's History and show its summary
//! (NavController.finishWalk); only Save to Garmin keeps the Garmin
//! activity. Nothing is lost by ending, so neither asks first. BACK leaves
//! the recording paused, and START then resumes it.
function showPauseMenu(c as NavController) as Void {
    var word = c.activityWord();
    var menu = new WatchUi.Menu2({:title => Format.capital(word) + " paused"});
    menu.addItem(new WatchUi.MenuItem("Resume", null, :resume, null));
    pushEndMenu(c, menu, word);
}

//! The menu on board public transport, for when the watch, following the
//! timetable without GPS, has it wrong: "I got off" goes on with the walk,
//! "Not on board" shows the timetable again.
function showRideMenu(c as NavController) as Void {
    var ride = c.guidance.currentRide();
    var title = ride == null ? "" : ride.current.headsign.length() > 0
        ? ride.current.line + " to " + ride.current.headsign : ride.current.line;
    var menu = new WatchUi.Menu2({:title => title});
    menu.addItem(new WatchUi.MenuItem("I got off", null, :gotOff, null));
    menu.addItem(new WatchUi.MenuItem("Not on board", null, :notAboard, null));
    pushEndMenu(c, menu, c.activityWord());
}

//! The free menu on the waiting page: a ride or a walk recorded without a
//! route, the last one chosen first (NavController.startFree).
function showFreeMenu(c as NavController) as Void {
    var menu = new WatchUi.Menu2({:title => "Record"});
    var choices = c.freeChoices();
    for (var i = 0; i < choices.size(); i++) {
        menu.addItem(choices[i]
            ? new WatchUi.MenuItem("Free ride", "No route", :ride, null)
            : new WatchUi.MenuItem("Free walk", "No route", :walk, null));
    }
    WatchUi.pushView(menu, new FreeMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! Starts what the free menu chose.
class FreeMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        Menu2InputDelegate.initialize();
        _c = controller;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        _c.startFree(item.getId() == :ride);
    }
}

//! Adds both ways to end the walk and shows the menu.
function pushEndMenu(c as NavController, menu as WatchUi.Menu2, word as String) as Void {
    menu.addItem(new WatchUi.MenuItem("End " + word, null, :end, null));
    menu.addItem(new WatchUi.MenuItem("Save to Garmin", null, :garmin, null));
    WatchUi.pushView(menu, new PauseMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! Acts on the pause menu and the ride menu.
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
        } else if (id == :gotOff) {
            _c.gotOff();
        } else if (id == :notAboard) {
            _c.notAboard();
        } else if (id == :end) {
            _c.finishWalk(false);
        } else if (id == :garmin) {
            _c.finishWalk(true);
        }
        WatchUi.requestUpdate();
    }
}
