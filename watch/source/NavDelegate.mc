import Toybox.Lang;
import Toybox.WatchUi;

//! Buttons, as in the watch's own activities: UP and DOWN zoom, or scroll
//! the timetable, the stops on the ride page and the steps of the way through
//! a station, BACK goes round the pages (NavController.nextPage), and START pauses and shows Resume, End walk and
//! Save to Garmin (showPauseMenu); at a stop, on board and in a station it
//! shows what the walker knows better (showRideMenu). Recording starts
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
        if (leftSummary() || _c.isFree()) {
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
        if (leftSummary() || _c.isFree()) {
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
            // One page, and leaving it would end the recording.
            return true;
        }
        if (_c.guidance.route == null) {
            return false;
        }
        if (_c.showsArrival()) {
            _c.dismissArrival();
        } else {
            _c.nextPage();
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
        if (_c.guidance.ridePhase >= RidePhase.ABOARD || _c.missed != null
                || (_c.recorder.isRecording() && (_c.guidance.ridePhase == RidePhase.WAITING || _c.missable() != null))) {
            // The recording rests during the ride, so there is nothing to
            // pause; at a stop and in a station the menu offers it.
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

//! The menu at a stop, on board and in a station, where the walker knows
//! better than a watch without GPS. At the stop "I'm on board" starts the
//! ride. On board "We are at..." sets the stop, "I got off" goes on with the
//! walk and "Not on board" shows the timetable again. "Missed my stop" shows
//! the way back, until "I'm back at" the stop or "Walk from here".
function showRideMenu(c as NavController) as Void {
    var ride = c.guidance.currentRide();
    var missed = c.missed;
    var aboard = c.guidance.ridePhase >= RidePhase.ABOARD;
    var title = ride == null || missed != null ? "Station" : ride.current.headsign.length() > 0
        ? ride.current.line + " to " + ride.current.headsign : ride.current.line;
    var menu = new WatchUi.Menu2({:title => title});
    if (missed != null) {
        menu.addItem(new WatchUi.MenuItem("I'm back at", missed.exitName(), :back, null));
        menu.addItem(new WatchUi.MenuItem("Walk from here", null, :walkOn, null));
    } else if (aboard) {
        menu.addItem(new WatchUi.MenuItem("We are at...", "Set the stop", :atStop, null));
        menu.addItem(new WatchUi.MenuItem("I got off", null, :gotOff, null));
        menu.addItem(new WatchUi.MenuItem("Not on board", null, :notAboard, null));
    } else if (ride != null) {
        menu.addItem(new WatchUi.MenuItem("I'm on board", null, :gotOn, null));
    }
    if (c.missable() != null) {
        menu.addItem(new WatchUi.MenuItem("Missed my stop", "Show the way back", :missed, null));
    }
    if (c.recorder.isRecording()) {
        menu.addItem(new WatchUi.MenuItem("Pause", null, :pause, null));
    }
    pushEndMenu(c, menu, c.activityWord());
}

//! The stops of the ride, the next one chosen first, for "We are at...".
function showStopMenu(c as NavController) as Void {
    var ride = c.guidance.currentRide();
    if (ride == null) {
        return;
    }
    var menu = new WatchUi.Menu2({:title => "We are at"});
    var names = ride.current.stopNames;
    for (var i = 0; i < names.size(); i++) {
        menu.addItem(new WatchUi.MenuItem(names[i], i == names.size() - 1 ? "Get off here" : null, i, null));
    }
    menu.setFocus(c.guidance.rideStopsPassed);
    WatchUi.pushView(menu, new StopMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! Sets the stop chosen in the stop menu.
class StopMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        Menu2InputDelegate.initialize();
        _c = controller;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        _c.atStop(item.getId() as Number);
    }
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
        } else if (id == :gotOn) {
            _c.gotOn();
        } else if (id == :atStop) {
            showStopMenu(_c);
        } else if (id == :missed) {
            _c.missedStop();
        } else if (id == :back) {
            _c.backAtStop();
        } else if (id == :walkOn) {
            _c.walkFromHere();
        } else if (id == :pause) {
            _c.pauseRecording();
            showPauseMenu(_c);
        } else if (id == :end) {
            _c.finishWalk(false);
        } else if (id == :garmin) {
            _c.finishWalk(true);
        }
        WatchUi.requestUpdate();
    }
}
