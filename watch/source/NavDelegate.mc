import Toybox.Lang;
import Toybox.WatchUi;

//! The buttons do one thing each on every page (docs/navigation.md,
//! "Buttons"): START opens the menu and changes nothing until the walker
//! chooses, BACK opens the next page (NavController.nextPage), and UP and DOWN
//! move within the page: they zoom the map, or go through the departures, the
//! stops and the steps of the way through a station. Holding UP shows what
//! each does here (Buttons). Recording starts with the route
//! (NavController.startRecording). Ending the walk shows its summary, which
//! any button closes, and the app with it. Without a route BACK leaves the
//! app; during a free ride only START works, for there is one page.
class NavDelegate extends WatchUi.BehaviorDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        BehaviorDelegate.initialize();
        _c = controller;
    }

    function onPreviousPage() as Boolean {
        Log.line("button: up");
        return move(-1);
    }

    function onNextPage() as Boolean {
        Log.line("button: down");
        return move(1);
    }

    //! Holding UP.
    function onMenu() as Boolean {
        Log.line("button: up held");
        if (!leftSummary()) {
            _c.showNames();
        }
        return true;
    }

    private function move(step as Number) as Boolean {
        if (leftSummary() || _c.buttonNames()[0] == null) {
            return true;
        }
        if (!_c.moveOnRide(step)) {
            _c.zoom(step < 0);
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
        _c.introduceButtons();
        WatchUi.requestUpdate();
        return true;
    }

    //! Opens the menu for the page: a trip's until its last ride is over, the
    //! walk's, or without a route the choice of a free ride or walk.
    function onSelect() as Boolean {
        Log.line("button: start");
        if (leftSummary()) {
            return true;
        }
        if (_c.guidance.route == null && !_c.recorder.hasSession()) {
            showFreeMenu(_c);
        } else if (_c.guidance.ridePhase >= RidePhase.ABOARD || _c.missed != null
                || (!_c.showsArrival() && (_c.guidance.nextRide() != null || _c.missable() != null))) {
            showRideMenu(_c);
        } else {
            showWalkMenu(_c);
        }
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

//! The menu of a walk or ride: Pause or Resume, End walk and Save to Garmin;
//! once arrived the endings come first. Both endings send the walk to the
//! phone's History and show its summary (NavController.finishWalk); only Save
//! to Garmin keeps the Garmin activity. Nothing is lost by ending, so neither
//! asks first.
function showWalkMenu(c as NavController) as Void {
    var word = c.activityWord();
    var paused = c.isPaused();
    var menu = new WatchUi.Menu2({:title => Format.capital(word) + (paused ? " paused" : "")});
    if (!c.showsArrival()) {
        addPause(c, menu);
        addEndings(c, menu);
    } else {
        addEndings(c, menu);
        addPause(c, menu);
    }
    WatchUi.pushView(menu, new WalkMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! What the recording can do now: nothing while it rests during a ride.
function addPause(c as NavController, menu as WatchUi.Menu2) as Void {
    if (c.recorder.isRecording()) {
        menu.addItem(new WatchUi.MenuItem("Pause", null, :pause, null));
    } else if (c.isPaused()) {
        menu.addItem(new WatchUi.MenuItem("Resume", null, :resume, null));
    } else if (!c.recorder.hasSession()) {
        menu.addItem(new WatchUi.MenuItem("Start recording", null, :resume, null));
    }
}

function addEndings(c as NavController, menu as WatchUi.Menu2) as Void {
    if (c.recorder.hasSession()) {
        menu.addItem(new WatchUi.MenuItem("End " + c.activityWord(), null, :end, null));
        menu.addItem(new WatchUi.MenuItem("Save to Garmin", null, :garmin, null));
    }
}

//! The menu of a trip until its last ride is over, for the walker knows
//! better than the watch, and plans change. Before a ride "I'm on board"
//! starts it with the departure followed and "I took another" with one from
//! a list; "Other ways" asks the phone for the trips from here. On board
//! "We are at..." sets the stop, "I got off" goes on with the walk and "Not on
//! board" shows the timetable again. "Passed my stop" shows the way back,
//! until "I'm back at" the stop or "Walk from here". While the recording is
//! paused Resume comes first.
function showRideMenu(c as NavController) as Void {
    var ride = c.guidance.nextRide();
    var missed = c.missed;
    var aboard = c.guidance.ridePhase >= RidePhase.ABOARD;
    var title = ride == null || missed != null ? "Station" : ride.current.headsign.length() > 0
        ? ride.current.line + " to " + ride.current.headsign : ride.current.line;
    var menu = new WatchUi.Menu2({:title => title});
    var paused = c.isPaused();
    if (paused) {
        addPause(c, menu);
    }
    if (missed != null) {
        menu.addItem(new WatchUi.MenuItem("I'm back at", missed.exitName(), :back, null));
        menu.addItem(new WatchUi.MenuItem("Walk from here", null, :walkOn, null));
    } else if (aboard) {
        // The lit button's word comes first (NavController.suggestion).
        var off = new WatchUi.MenuItem("I got off", null, :gotOff, null);
        var near = c.guidance.ridePhase >= RidePhase.NEXT_OFF;
        if (near) {
            menu.addItem(off);
        }
        menu.addItem(new WatchUi.MenuItem("We are at...", "Set the stop", :atStop, null));
        if (!near) {
            menu.addItem(off);
        }
        menu.addItem(new WatchUi.MenuItem("Not on board", null, :notAboard, null));
    } else if (ride != null) {
        var boarding = ride.boarding(c.epochNow());
        menu.addItem(new WatchUi.MenuItem("I'm on board", c.vehicle(boarding) + c.platformText(boarding), :gotOn, null));
    }
    if (missed == null && ride != null && ride.boardable(c.epochNow()).size() > 1) {
        menu.addItem(new WatchUi.MenuItem("I took another", "Recent and next", :another, null));
    }
    if (c.missable() != null) {
        menu.addItem(new WatchUi.MenuItem("Passed my stop", "The way back", :missed, null));
    }
    if (!aboard) {
        menu.addItem(new WatchUi.MenuItem("Other ways", "Trips from here, now", :ways, null));
    }
    if (!paused) {
        addPause(c, menu);
    }
    addEndings(c, menu);
    WatchUi.pushView(menu, new WalkMenuDelegate(c), WatchUi.SLIDE_UP);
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
        menu.addItem(new WatchUi.MenuItem(names[i], i == names.size() - 1 ? "Your stop" : null, i, null));
    }
    menu.setFocus(c.guidance.rideStopsPassed);
    WatchUi.pushView(menu, new StopMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! What left in the last minutes or is about to leave, the one nearest to
//! now chosen first, for "I took another".
function showBoardMenu(c as NavController) as Void {
    var ride = c.guidance.nextRide();
    if (ride == null) {
        return;
    }
    var epoch = c.epochNow();
    var list = ride.boardable(epoch);
    var menu = new WatchUi.Menu2({:title => "I'm on"});
    var nearest = 0;
    for (var i = 0; i < list.size(); i++) {
        var d = list[i];
        menu.addItem(new WatchUi.MenuItem(c.vehicle(d) + c.platformText(d),
            c.clock(d.departs) + (d.headsign.length() > 0 ? " to " + d.headsign : ""), d, null));
        if ((d.departs - epoch).abs() < (list[nearest].departs - epoch).abs()) {
            nearest = i;
        }
    }
    menu.setFocus(nearest);
    WatchUi.pushView(menu, new BoardMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! Boards the departure chosen in the board menu.
class BoardMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        Menu2InputDelegate.initialize();
        _c = controller;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        _c.gotOnThis(item.getId() as Departure);
    }
}

//! The trips from here that the phone found (NavController.applyOptions):
//! when each leaves and arrives, its lines, and the first one's platform.
function showOptionsMenu(c as NavController) as Void {
    var menu = new WatchUi.Menu2({:title => "Other ways"});
    for (var i = 0; i < c.options.size(); i++) {
        var e = c.options[i];
        var lines = e[2] as String;
        var platform = e[3] as String;
        menu.addItem(new WatchUi.MenuItem(c.clock(e[0] as Number) + " - " + c.clock(e[1] as Number),
            lines.length() == 0 ? "Walk" : platform.length() > 0 ? lines + ", platf. " + platform : lines, i, null));
    }
    if (WatchUi.getCurrentView()[0] instanceof WatchUi.Menu2) {
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
    }
    WatchUi.pushView(menu, new OptionsMenuDelegate(c), WatchUi.SLIDE_UP);
}

//! Asks the phone for the trip chosen in the options menu.
class OptionsMenuDelegate extends WatchUi.Menu2InputDelegate {
    private var _c as NavController;

    function initialize(controller as NavController) {
        Menu2InputDelegate.initialize();
        _c = controller;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        _c.takeOption(item.getId() as Number);
    }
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

//! Acts on the menus of a walk and of a trip.
class WalkMenuDelegate extends WatchUi.Menu2InputDelegate {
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
        } else if (id == :another) {
            showBoardMenu(_c);
        } else if (id == :ways) {
            _c.askOptions();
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
        } else if (id == :end) {
            _c.finishWalk(false);
        } else if (id == :garmin) {
            _c.finishWalk(true);
        }
        WatchUi.requestUpdate();
    }
}
