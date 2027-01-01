import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.System;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.WatchUi;

//! The street view, the data page and the other pages (docs/prototypes.html).
class MapView extends WatchUi.View {
    const CX = 130;
    //! The middle of the round screen, which is 260 px across.
    const SCREEN_CY = 130;
    //! Where the walker sits: low on the map to show more ahead, or higher
    //! while off the route so the streets behind show too.
    const CY_ON_ROUTE = 168;
    const CY_OFF_ROUTE = 120;
    //! The turn panel fills the screen below PANEL_TOP, where the map shows
    //! only the way already walked; the time of day is centred on CLOCK_Y and
    //! the arrival time and the distance left on TOP_LINE_Y, over a strip that covers the
    //! map down to TOP_HEIGHT (docs/navigation.md).
    const PANEL_TOP = 190;
    const TOP_LINE_Y = 46;
    const TOP_HEIGHT = 57;
    //! The panel's second line is cut to this width: the round screen is narrow there.
    const NAME_WIDTH = 140;

    //! The turn panel and every highlighted row: white on it has a contrast
    //! of 9, where the brighter green it replaced had 3.
    const COLOR_PANEL = 0x005500;
    //! The time of day at the top of the map and the ride page.
    const CLOCK_Y = 21;
    //! The route stands out from the streets by an outline this much wider.
    const OUTLINE = 5;
    //! The data page's progress arc: its radius and width, and where it
    //! starts and how far it reaches, in degrees counterclockwise from
    //! 3 o'clock. It starts where the 56 px turn strip meets the edge.
    const PROGRESS_RADIUS = 126;
    const PROGRESS_WIDTH = 6;
    const PROGRESS_START = 36;
    const PROGRESS_SPAN = 252;
    const COLOR_OFF_ROUTE = 0xAA0000;
    const COLOR_NO_PHONE = 0xFFAA00;
    //! The "then" sign: smaller than the next turn's and set off by a bar.
    const COLOR_THEN = 0xFFFFFF;
    //! A ride's width on the map.
    const RIDE_WIDTH = 3;
    //! The timetable: its rows, the middle of the first and the step to the next.
    const DEPARTURE_ROWS = 4;
    const DEPARTURE_TOP = 78;
    const DEPARTURE_STEP = 37;
    const THEN_WIDTH = 33;

    //! The clock strip and turn panel hide the map outside rows 57 to 189.
    //! Allow 15 px for half the widest pen. CHORD_TOP and CHORD_BOTTOM
    //! round outwards from sqrt(radius² - (SCREEN_CY - row)²).
    const WINDOW_RADIUS = 145.0f;
    const WINDOW_TOP = 42.0f;
    const WINDOW_BOTTOM = 205.0f;
    const CHORD_TOP = 116.0f;
    const CHORD_BOTTOM = 124.1f;
    //! The most street drawing one frame may do, in points plus one per
    //! street (Streets.overlapping): the watchdog stops the app after 120,000
    //! bytecodes in one call (docs/streets.md).
    const STREET_BUDGET = 1000;
    //! The most route segments on the screen one frame draws; the walker sees
    //! those past them on getting nearer. Above OUTLINE_BUDGET they draw
    //! without the outline. Both keep the frame under the watchdog's limit
    //! with the streets and the track (docs/streets.md).
    const ROUTE_BUDGET = 200;
    const OUTLINE_BUDGET = 100;
    //! Route points less than 4 pixels from the one before are left out.
    const MIN_STEP_SQUARED = 16.0f;
    //! drawRoute skips ahead along a route lying farther than this beyond
    //! the screen; a skip costs about as much as checking five points.
    const SKIP_METRES = 100.0f;
    // A free ride's page: a line at COLUMN_X parts the time, hours over
    // minutes centred on TIME_X, from the page's data, which ends at DATA_X;
    // one small line above at FREE_TOP_Y, and below BAR_TOP the bar that
    // names the street. HOUR_Y and MINUTE_Y are the tops of the digits.
    const COLUMN_X = 125;
    const COLUMN_TOP = 58;
    const COLUMN_BOTTOM = 182;
    const TIME_X = 181;
    const HOUR_Y = 50;
    const MINUTE_Y = 121;
    const DATA_X = 116;
    const DATA_WIDTH = 100;
    const FREE_TOP_Y = 25;
    const BAR_TOP = 195;
    const BAR_TEXT_Y = 216;
    const BAR_WIDTH = 180;

    private var _c as NavController;
    // The current map transform, set at the start of each map draw.
    private var _px as Float = 0.0f;
    private var _py as Float = 0.0f;
    private var _cos as Float = 1.0f;
    private var _sin as Float = 0.0f;
    private var _scale as Float = 1.0f;
    private var _cy as Number = CY_ON_ROUTE;
    // The part of the grid that can be on screen, set with the transform.
    private var _left as Float = 0.0f;
    private var _right as Float = 0.0f;
    private var _bottom as Float = 0.0f;
    private var _top as Float = 0.0f;
    // This frame's colours, dark or light (setPalette).
    private var _bg as Number = Graphics.COLOR_BLACK;
    private var _fg as Number = Graphics.COLOR_WHITE;
    private var _muted as Number = Graphics.COLOR_LT_GRAY;
    private var _main as Number = Graphics.COLOR_WHITE;
    private var _minor as Number = Graphics.COLOR_LT_GRAY;
    private var _route as Number = Draw.ROUTE_ON_DARK;
    private var _oldRoute as Number = 0xAA00AA;
    private var _track as Number = 0x55AAFF;
    // Hints, good news and the part of the walk done; and warnings.
    private var _accent as Number = 0x55FF55;
    private var _warn as Number = COLOR_NO_PHONE;

    // The free ride's time digits, bold for the hours and light for the
    // minutes, loaded when first drawn.
    private var _hourFont as WatchUi.FontResource? = null;
    private var _minuteFont as WatchUi.FontResource? = null;

    // Cache only text and layout. Each frame still repaints every pixel.
    private var _clockMinute as Number = -1;
    private var _clockText as String = "";
    private var _etaMinute as Number = -1;
    private var _etaText as String = "";
    private var _hour24 as Boolean = false;
    private var _readClock as Boolean = false;
    private var _columnTime as String = "";
    private var _hours as String = "";
    private var _minutes as String = "";
    private var _turnDistance as String = "";
    private var _turnName as String = "";
    private var _turnLabel as String = "";
    private var _turnLeft as Number = 0;
    private var _barText as String?;
    private var _barFit as String = "";
    private var _barFont as Graphics.FontDefinition = Graphics.FONT_SMALL;
    private var _palette as Boolean?;

    function initialize(controller as NavController) {
        View.initialize();
        _c = controller;
    }

    //! Re-read the local time after a menu or device settings screen.
    function onShow() as Void {
        _clockMinute = -1;
        _etaMinute = -1;
    }

    //! Exclude time in menus from the previous page's visible duration.
    function onHide() as Void {
        _c.hidePage();
    }

    function onUpdate(screen as Graphics.Dc) as Void {
        var began = _c.millis();
        _c.beginFrame();
        if (screen has :setAntiAlias) {
            screen.setAntiAlias(true);
        }
        var dc = Screen.canvas(screen);
        _readClock = false;
        if (_palette == null || _palette != _c.light) {
            _palette = _c.light;
            setPalette(_c.light);
        }
        dc.setColor(_fg, _bg);
        dc.clear();
        var page = RideDiagnostics.MAP;
        if (_c.ended) {
            drawEnded(dc);
        } else if (_c.isFree()) {
            page = RideDiagnostics.FREE;
            drawFree(dc);
        } else if (_c.guidance.route == null) {
            page = RideDiagnostics.WAITING;
            drawWaiting(dc);
        } else if (_c.showsArrival()) {
            page = RideDiagnostics.ARRIVED;
            drawArrived(dc);
        } else if (_c.showData) {
            page = RideDiagnostics.DATA;
            drawData(dc);
        } else if (_c.missed != null) {
            page = RideDiagnostics.TIMETABLE;
            drawMissed(dc, _c.missed as Ride);
        } else if (_c.showsStation()) {
            page = RideDiagnostics.TIMETABLE;
            drawStation(dc, _c.stationWay() as StationWay);
        } else if (_c.showsRide()) {
            page = RideDiagnostics.TIMETABLE;
            drawRide(dc);
        } else {
            drawMap(dc);
        }
        drawButtons(dc, page);
        // The heartbeat logs what frames cost on the watch itself.
        _c.pageFrame(page, began);
    }

    //! Dark: white main streets and light grey small ones on black. Light:
    //! black and dark grey on white, with a darker route, track, green and
    //! orange that stand out on white (NavController.updateColours). Text has
    //! a contrast of at least 4.5, lines and marks of 3 (docs/navigation.md).
    private function setPalette(light as Boolean) as Void {
        _bg = light ? Graphics.COLOR_WHITE : Graphics.COLOR_BLACK;
        _fg = light ? Graphics.COLOR_BLACK : Graphics.COLOR_WHITE;
        _muted = light ? Graphics.COLOR_DK_GRAY : Graphics.COLOR_LT_GRAY;
        _main = _fg;
        _minor = light ? Graphics.COLOR_DK_GRAY : Graphics.COLOR_LT_GRAY;
        _route = light ? Draw.ROUTE_ON_LIGHT : Draw.ROUTE_ON_DARK;
        _oldRoute = light ? 0xFF55FF : 0xAA00AA;
        _track = light ? 0x0000AA : 0x55AAFF;
        _accent = light ? 0x005500 : 0x55FF55;
        _warn = light ? 0xAA5500 : COLOR_NO_PHONE;
    }

    //! The time of day in the watch's format.
    private function timeNow() as String {
        var epoch = _c.epochNow();
        clockSettings();
        if (_clockMinute != epoch / 60) {
            _clockMinute = epoch / 60;
            _clockText = clockAt(epoch);
        }
        return _clockText;
    }

    //! The button the walker probably needs now, and the names of the others
    //! while they show.
    private function drawButtons(dc as Canvas, page as Number) as Void {
        var lit = _c.suggestion();
        if (_c.namesShown()) {
            Buttons.draw(dc, _c.buttonNames(), lit != null ? lit[0] : -1, page == RideDiagnostics.TIMETABLE && _c.showsList(), _muted, _bg);
        }
        if (lit == null) {
            return;
        }
        if (lit[0] == Buttons.BACK) {
            // In the scale bar's place, above the panel.
            Buttons.light(dc, Buttons.BACK, lit[1], 173, _accent, _bg);
        } else if (page == RideDiagnostics.TIMETABLE && _c.guidance.ridePhase < RidePhase.ABOARD && !_c.isPaused()) {
            Buttons.lightNamed(dc, lit[1], 231, _accent, _bg, _bg);
        } else if (page == RideDiagnostics.DATA) {
            // Over the next turn, which the map shows. The strip is dark in both palettes.
            Buttons.lightNamed(dc, lit[1], 36, 0x55FF55, Graphics.COLOR_BLACK, COLOR_PANEL);
        } else if (_c.currentToast() == null && (page != RideDiagnostics.MAP || _c.gpsHint() == null)) {
            // A message on the map needs the room.
            Buttons.light(dc, Buttons.START, lit[1], 73, _accent, _bg);
        }
    }

    //! Left of a time of this width in the middle at y, only when the watch's
    //! own GPS does not guide: a phone while the phone's does, or a crossed
    //! pin without any. The map, a free ride and a ride by the timetable say
    //! the latter in words.
    private function drawSource(dc as Canvas, y as Number, width as Number, inWords as Boolean) as Void {
        var x = CX - width / 2 - 13;
        if (_c.gpsSearching()) {
            if (!inWords) {
                Draw.noGps(dc, x, y, _fg, _bg);
            }
        } else if (_c.fromPhone && _c.hasFreshFix()) {
            Draw.phone(dc, x, y, true, _fg);
        }
    }

    //! The time of day, with whose GPS guides if not the watch's (drawSource).
    private function drawClockAndSource(dc as Canvas, y as Number, inWords as Boolean) as Void {
        drawClock(dc, y, Graphics.FONT_MEDIUM);
        drawSource(dc, y, dc.getTextWidthInPixels(timeNow(), Graphics.FONT_MEDIUM), inWords);
    }

    //! The time of day at the top of a page without a map.
    private function drawClock(dc as Canvas, y as Number, font as Graphics.FontType) as Void {
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, y, font, timeNow(), Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The page without a route: the app's name and version, which shows the
    //! release installed (the phone warns when its own differs), and one line
    //! with the phone icon, crossed out without the phone, and the GPS.
    private function drawWaiting(dc as Canvas) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawClock(dc, 34, Graphics.FONT_MEDIUM);
        dc.drawText(CX, 112, Graphics.FONT_MEDIUM, "Wristnav", center);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 142, Graphics.FONT_XTINY, _c.version(), center);
        var searching = _c.gpsSearching();
        var gps = _c.gpsStuck && searching ? _c.NO_GPS : searching ? "Finding GPS…" : "GPS ready";
        var left = CX - (dc.getTextWidthInPixels(gps, Graphics.FONT_XTINY) + 18) / 2;
        dc.setColor(searching ? (_c.gpsStuck ? _warn : _fg) : _accent, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + 18, 194, Graphics.FONT_XTINY, gps, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        Draw.phone(dc, left + 5, 194, _c.isPhoneConnected(), _fg);
        dc.setColor(_accent, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 222, Graphics.FONT_XTINY, "START: ride or walk", center);
        if (searching) {
            drawGpsRing(dc);
        }
        drawToast(dc, 20);
    }

    //! The arrival page: the destination, the recording and how to end it.
    private function drawArrived(dc as Canvas) as Void {
        var route = _c.guidance.route as Route;
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawClock(dc, 24, Graphics.FONT_MEDIUM);
        Draw.flag(dc, CX + 8, 78, 50, _fg);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 134, Graphics.FONT_MEDIUM, "Arrived", center);
        dc.drawText(CX, 164, Graphics.FONT_XTINY, fit(dc, route.destination, Graphics.FONT_XTINY, 230), center);
        var hint = "BACK: map";
        if (_c.recorder.hasSession()) {
            hint = "START: end " + _c.activityWord();
            var info = _c.activityInfo();
            var metres = _c.recordedMetres();
            if (info != null && metres != null && info.timerTime != null) {
                var walked = (metres / 1000.0f).format("%.2f") + " km · "
                    + Format.clock(info.timerTime as Number);
                dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
                dc.drawText(CX, 190, Graphics.FONT_XTINY, walked, center);
            }
        }
        dc.setColor(_accent, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 222, Graphics.FONT_XTINY, hint, center);
        drawToast(dc, 20);
    }

    //! The summary page after the walk ends (NavController.finishWalk): the
    //! destination and when the walk began and ended, then the distance,
    //! the recording's timer, the pace (or speed on a ride) and the average
    //! heart rate. "Phone not connected" shows only while the phone misses
    //! the walk, and "Open the phone app" while the phone is in reach but its
    //! History has not answered (NavController.waitsForPhoneApp). The top
    //! line says "Saved to Garmin" when the Garmin activity was kept. A
    //! recording without a destination has its own page (drawFreeEnded).
    private function drawEnded(dc as Canvas) as Void {
        var sum = _c.summary as Dictionary;
        var named = sum["dest"];
        if (!(named instanceof String) || named.length() == 0) {
            drawFreeEnded(dc, sum);
            return;
        }
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var ride = sum["ride"] == 1;
        var title = sum["garmin"] == 1 ? "Saved to Garmin" : ride ? "Ride ended" : "Walk ended";
        var width = dc.getTextWidthInPixels(title, Graphics.FONT_SMALL) + 26;
        var left = CX - width / 2;
        drawClock(dc, 20, Graphics.FONT_TINY);
        Draw.check(dc, left + 9, 49, 18, _accent);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + 26, 49, Graphics.FONT_SMALL, title, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 75, Graphics.FONT_XTINY, fit(dc, named, Graphics.FONT_XTINY, 190), center);
        dc.drawText(CX, 96, Graphics.FONT_XTINY, clockAt(sum["start"] as Number) + " - " + clockAt(sum["end"] as Number), center);
        var metres = (sum["dist"] as Number).toFloat();
        var seconds = sum["timer"] as Number;
        var speed = seconds > 0 ? metres / seconds : 0.0f;
        var heartRate = sum["hr"] as Number;
        dc.setPenWidth(2);
        dc.drawLine(24, 112, 236, 112);
        dc.drawLine(CX, 112, CX, 210);
        dc.setPenWidth(1);
        drawSummaryField(dc, 80, 112, "km", (metres / 1000.0f).format(metres < 9995.0f ? "%.2f" : "%.1f"));
        drawSummaryField(dc, 180, 112, "TIMER", Format.clock(seconds * 1000));
        drawSummaryField(dc, 80, 162, ride ? "km/h" : "PACE", ride ? Format.speed(speed) : Format.pace(speed));
        drawSummaryField(dc, 180, 162, "AVG HR", heartRate > 0 ? heartRate.format("%d") : "--");
        // The walk is not in the phone's History yet.
        var hint = _c.summarySent ? null : !_c.isPhoneConnected() ? "Phone not connected" : _c.waitsForPhoneApp() ? "Phone app not open" : null;
        if (hint != null) {
            dc.setColor(_warn, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 226, Graphics.FONT_XTINY, hint, center);
        }
    }

    //! A number on the summary page with its label above it.
    private function drawSummaryField(dc as Canvas, x as Number, top as Number, label as String, value as String) as Void {
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 14, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 36, Graphics.FONT_NUMBER_MILD, value, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The ride page (docs/navigation.md, "Public transport"): the timetable
    //! on the way to the stop and at it, the next stop and the way ahead
    //! while riding, and the walker's own stop. "arriving now"
    //! shows only when GPS says so: the timetable has whole minutes.
    private function drawRide(dc as Canvas) as Void {
        var g = _c.guidance;
        var ride = g.nextRide() as Ride;
        drawRideTop(dc);
        if (g.ridePhase < RidePhase.ABOARD) {
            drawDepartures(dc, ride);
        } else if (_c.scrollsStops()) {
            drawStops(dc, ride);
        } else if (g.ridePhase == RidePhase.ABOARD) {
            drawAboard(dc, ride);
        } else if (g.getOffSure) {
            drawGetOff(dc, ride);
        } else {
            drawNextStop(dc, ride);
        }
        drawRideToast(dc);
    }

    //! The top of every page in a station or aboard: the time of day, and
    //! the phone's icon without it, when the times are the last it sent.
    private function drawRideTop(dc as Canvas) as Void {
        drawClockAndSource(dc, CLOCK_Y, _c.guidance.ridePhase >= RidePhase.ABOARD && _c.guidance.rideByClock);
        if (!_c.isPhoneConnected()) {
            Draw.phone(dc, CX + 50, CLOCK_Y, false, _fg);
        }
    }

    private function drawRideToast(dc as Canvas) as Void {
        var hint = _c.gpsHint();
        if (hint != null && _c.notice() == null) {
            drawBanner(dc, 34, hint);
        } else {
            drawToast(dc, 34);
        }
    }

    //! The way through a station, one step at a time (docs/navigation.md,
    //! "Inside stations"): what to do, on to which floor, how far, what comes
    //! after, and whether the walker still makes the train.
    private function drawStation(dc as Canvas, way as StationWay) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var g = _c.guidance;
        var route = g.route as Route;
        var ride = g.nextRide();
        var off = g.ridesDone > 0 ? route.rides[g.ridesDone - 1] : null;
        drawRideTop(dc);
        var at = way.at;
        var last = at == way.size() - 1;
        // Off the train, the first thing to know is which way along it.
        var top = off != null && at == 0 ? off.exitName() : ride != null ? ride.boardName : off != null ? off.exitName() : "";
        if (off != null && at == 0 && !last && (off.part == TrainPart.FRONT || off.part == TrainPart.REAR)) {
            top = off.part == TrainPart.FRONT ? "to the train's front" : "to the train's rear";
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 43, Graphics.FONT_XTINY, fit(dc, top, Graphics.FONT_XTINY, 170), center);

        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 56, 260, 116);
        var action = way.actions[at];
        var name = way.names[at];
        var metres = _c.stepMetres(way);
        var iconX = metres > 0 ? CX - 42 : CX;
        drawAction(dc, action, iconX, 84, Graphics.COLOR_WHITE);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        if (metres > 0) {
            dc.drawText(CX - 4, 84, Graphics.FONT_SMALL, Format.distance(metres.toFloat()),
                Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        var title = action == StationAction.EXIT && ride != null ? "To " + _c.vehicle(ride.current) : stepTitle(action, name);
        drawName(dc, 126, title, 240);
        dc.drawText(CX, 155, Graphics.FONT_XTINY, fit(dc, stepDetail(action, name, ride), Graphics.FONT_XTINY, 236), center);

        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        var then = last ? (ride != null ? "DOWN: departures" : "DOWN: map")
            : ride != null && way.actions[at + 1] == StationAction.EXIT ? "then out to " + _c.vehicle(ride.current)
            : "then " + stepShort(way.actions[at + 1], way.names[at + 1]);
        dc.drawText(CX, 186, Graphics.FONT_XTINY, fit(dc, then, Graphics.FONT_XTINY, 218), center);
        if (ride != null) {
            drawTimeLeft(dc, ride);
        }
        drawRideToast(dc);
    }

    //! "leaves in 4 min · 3 min walk" for the departure followed, in the warning
    //! colour when the walk is longer, and below it the next ones.
    private function drawTimeLeft(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var epoch = _c.epochNow();
        var left = ride.current.departs - epoch;
        var walk = _c.guidance.secondsToStop(epoch);
        var text = left >= 6000 ? "leaves " + clockAt(ride.current.departs)
            : left < 60 ? "leaves now" : "leaves in " + (left / 60).format("%d") + " min";
        if (walk >= 60) {
            text += " · " + ((walk + 30) / 60).format("%d") + " min walk";
        }
        var late = left < walk;
        dc.setColor(late ? (_c.light ? COLOR_OFF_ROUTE : COLOR_NO_PHONE) : _fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 209, Graphics.FONT_XTINY, text, center);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 231, Graphics.FONT_XTINY, nextMinutes(dc, ride, epoch, false, 162), center);
        _c.refreshRideAt(epoch + (left > 0 ? left % 60 : 0) + 1);
    }

    //! The next departures in one line no wider than width: "26 · 5, 11, 19
    //! min", "26 · due 10:52, 5, 11 min", or with several lines "IC22: 4 · S81: 6 min", three if they fit;
    //! with named "tram 26 · now, 8, 19 min".
    function nextMinutes(dc as Canvas, ride as Ride, epoch as Number, named as Boolean, width as Number) as String {
        var all = ride.next(epoch, 10, false);
        if (all.size() == 0) {
            return "No departures";
        }
        // Three, the last of them one to come, however many are there now.
        var list = all.slice(0, 3);
        for (var i = 2; i < all.size() && list[2].departs - epoch < 60; i++) {
            list[2] = all[i];
        }
        var text = minutesOf(list, epoch, named);
        if (list.size() > 2 && dc.getTextWidthInPixels(text, Graphics.FONT_XTINY) > width) {
            // One that is there now matters more than one that is due.
            if (list[1].departs - epoch >= 60) {
                list = list.slice(0, 2);
            } else if (list[0].departs - epoch <= -60) {
                list = list.slice(1, 3);
            } else {
                list = [list[0], list[2]] as Array<Departure>;
            }
            text = minutesOf(list, epoch, named);
        }
        return fit(dc, text, Graphics.FONT_XTINY, width);
    }

    private function minutesOf(list as Array<Departure>, epoch as Number, named as Boolean) as String {
        var same = true;
        for (var i = 1; i < list.size(); i++) {
            same = same && list[i].line.equals(list[0].line);
        }
        var text = same ? (named ? _c.vehicle(list[0]) : list[0].line) + " · " : "";
        for (var i = 0; i < list.size(); i++) {
            var seconds = list[i].departs - epoch;
            var minutes = seconds >= 6000 ? clockAt(list[i].departs) : seconds >= 60 ? (seconds / 60).format("%d")
                : seconds > -60 ? "now" : "due " + clockAt(list[i].departs);
            text += (i == 0 ? "" : same ? ", " : " · ") + (same ? minutes : list[i].line + ": " + minutes);
            // "now" turns into "due", and that gives way to the next.
            _c.refreshRideAt(seconds <= -60 ? list[i].departs + 300 : seconds < 60 ? list[i].departs + 60 : seconds < 6000 ? epoch + seconds % 60 + 1 : list[i].departs - 5999);
        }
        // After "now" or a time of day there is nothing to count.
        var last = list[list.size() - 1].departs - epoch;
        return last >= 60 && last < 6000 ? text + " min" : text;
    }

    private function stepTitle(action as Number, name as String) as String {
        switch (action) {
            case StationAction.THROUGH: return name;
            case StationAction.STAIRS_UP: return "Stairs up";
            case StationAction.STAIRS_DOWN: return "Stairs down";
            case StationAction.STAIRS: return "Stairs";
            case StationAction.LIFT_UP: return "Lift up";
            case StationAction.LIFT_DOWN: return "Lift down";
            case StationAction.UP: return "Up";
            case StationAction.DOWN: return "Down";
            case StationAction.ENTRANCE: return "Entrance";
            case StationAction.EXIT: return "Way out";
            case StationAction.PLATFORM: return name.length() > 0 ? "Platform " + name : "To the platform";
        }
        return name;
    }

    //! The line under the title: the floor, the entrance, or for the platform
    //! the train and where to board it.
    private function stepDetail(action as Number, name as String, ride as Ride?) as String {
        if (action == StationAction.THROUGH) {
            return "passage";
        }
        if (action == StationAction.STAIRS_UP || action == StationAction.STAIRS_DOWN) {
            return "or escalator · " + name;
        }
        if (action == StationAction.STAIRS) {
            return "or escalator";
        }
        if (action == StationAction.EXIT) {
            var exit = name.length() > 0 ? "exit " + name : "way out";
            if (ride == null) {
                return name.length() > 0 ? exit : "to the street";
            }
            return ride.current.platform.length() > 0 ? exit + ", then stop " + ride.current.platform
                : ride.current.headsign.length() > 0 ? exit + ", to " + ride.current.headsign : exit;
        }
        if (action == StationAction.PLATFORM && ride != null) {
            var where = boardAt(ride);
            return where != null ? where : ride.current.headsign.length() > 0 ? ride.current.line + " to " + ride.current.headsign : ride.current.line;
        }
        return name;
    }

    //! The step after this one, in a few words.
    private function stepShort(action as Number, name as String) as String {
        if (action == StationAction.THROUGH) {
            return name;
        }
        if (action == StationAction.ENTRANCE) {
            return "entrance " + name;
        }
        if (action == StationAction.EXIT) {
            return name.length() > 0 ? "exit " + name : "the way out";
        }
        if (action == StationAction.PLATFORM) {
            return name.length() > 0 ? "platform " + name : "the platform";
        }
        if (action == StationAction.STAIRS) {
            return "the stairs";
        }
        return stepTitle(action, name).toLower();
    }

    //! Where to board for the way out at the walker's stop; null when unknown.
    private function boardAt(ride as Ride) as String? {
        switch (ride.part) {
            case TrainPart.FRONT: return "Front, near your exit";
            case TrainPart.MIDDLE: return "Middle, near your exit";
            case TrainPart.REAR: return "Rear, near your exit";
        }
        return null;
    }

    //! A picture of the step, about 44 pixels high around (cx, cy).
    private function drawAction(dc as Canvas, action as Number, cx as Number, cy as Number, color as Number) as Void {
        var x = cx.toFloat();
        var y = cy.toFloat();
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        if (action == StationAction.STAIRS_UP || action == StationAction.STAIRS_DOWN || action == StationAction.STAIRS) {
            dc.setPenWidth(4);
            for (var i = 0; i < 3; i++) {
                var sx = cx - 21 + i * 14;
                var sy = cy + 18 - i * 12;
                dc.drawLine(sx, sy, sx + 14, sy);
                dc.drawLine(sx + 14, sy, sx + 14, sy - 12);
            }
            dc.setPenWidth(1);
            if (action == StationAction.STAIRS_UP) {
                Draw.arrow(dc, [x - 20.0f, x + 2.0f], [y + 2.0f, y - 17.0f], 4, 9.0f, 7.0f, color);
            } else if (action == StationAction.STAIRS_DOWN) {
                Draw.arrow(dc, [x + 2.0f, x - 20.0f], [y - 17.0f, y + 2.0f], 4, 9.0f, 7.0f, color);
            }
        } else if (action == StationAction.LIFT_UP || action == StationAction.LIFT_DOWN) {
            dc.setPenWidth(3);
            dc.drawRectangle(cx - 17, cy - 21, 34, 42);
            dc.setPenWidth(1);
            var up = action == StationAction.LIFT_UP;
            Draw.arrow(dc, [x, x], [up ? y + 13.0f : y - 13.0f, up ? y - 14.0f : y + 14.0f], 5, 12.0f, 9.0f, color);
        } else if (action == StationAction.UP || action == StationAction.THROUGH || action == StationAction.DOWN) {
            var up = action != StationAction.DOWN;
            Draw.arrow(dc, [x, x], [up ? y + 20.0f : y - 20.0f, up ? y - 21.0f : y + 21.0f], 8, 18.0f, 14.0f, color);
        } else if (action == StationAction.PLATFORM) {
            // A train from the front.
            dc.fillRoundedRectangle(cx - 17, cy - 21, 34, 34, 8);
            dc.setPenWidth(3);
            dc.drawLine(cx - 10, cy + 14, cx - 16, cy + 21);
            dc.drawLine(cx + 10, cy + 14, cx + 16, cy + 21);
            dc.setPenWidth(1);
            dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(cx - 11, cy - 14, 22, 12);
            dc.fillCircle(cx - 9, cy + 5, 3);
            dc.fillCircle(cx + 9, cy + 5, 3);
        } else {
            // A door: into it for the entrance, out of it for the exit.
            dc.setPenWidth(3);
            dc.drawRectangle(cx + 1, cy - 21, 22, 42);
            dc.setPenWidth(1);
            var into = action == StationAction.ENTRANCE;
            Draw.arrow(dc, [into ? x - 22.0f : x + 12.0f, into ? x + 12.0f : x - 23.0f], [y, y], 5, 12.0f, 9.0f, color);
        }
    }

    //! "Passed my stop": the next one, and what goes back from there.
    private function drawMissed(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawRideTop(dc);
        var way = ride.wayBack as WayBack;
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 43, Graphics.FONT_XTINY, fit(dc, "passed " + ride.exitName(), Graphics.FONT_XTINY, 170), center);
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 58, 260, 62);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 74, Graphics.FONT_XTINY, "NEXT STOP", center);
        drawName(dc, 101, way.stop, 236);
        var epoch = _c.epochNow();
        var i = way.next(epoch);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        if (i < 0) {
            dc.drawText(CX, 150, Graphics.FONT_TINY, "then one stop back", center);
        } else {
            _c.refreshRideAt(way.departs[i] + 1);
            dc.drawText(CX, 140, Graphics.FONT_TINY, fit(dc, way.lines[i] + " back", Graphics.FONT_TINY, 236), center);
            dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 163, Graphics.FONT_XTINY, fit(dc, "to " + way.headsigns[i], Graphics.FONT_XTINY, 230), center);
            dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
            var platform = way.platforms[i].length() > 0 ? "platf. " + way.platforms[i] + " · " : "";
            dc.drawText(CX, 189, Graphics.FONT_TINY, platform + clockAt(way.departs[i]), center);
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 220, Graphics.FONT_XTINY, "START: I'm back", center);
        drawRideToast(dc);
    }

    //! The departures from this stop that go to the walker's, as on the sign
    //! in the station: line, platform (or direction) and minutes. The one the
    //! watch follows is highlighted; UP and DOWN move that (Ride.take). Below,
    //! where it goes and when it gets to the walker's stop. The rows begin with
    //! the one that left last, then all that is at the stop now, then the later
    //! ones (Ride.firstRow). One past its time without live data is "due", for
    //! nobody knows that it left. On the way there the walk stands above the list,
    //! and what leaves sooner than that has its minutes in the warning colour.
    private function drawDepartures(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var leftText = Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER;
        var epoch = _c.epochNow();
        var list = ride.listed(epoch);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        var where = boardAt(ride);
        var walk = _c.guidance.secondsToStop(epoch);
        dc.drawText(CX, 43, Graphics.FONT_XTINY, fit(dc, walk >= 60 ? ((walk + 30) / 60).format("%d") + " min walk · " + ride.boardName
            : where != null ? where : ride.boardName, Graphics.FONT_XTINY, 186), center);
        if (list.size() == 0) {
            dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, SCREEN_CY, Graphics.FONT_SMALL, "No departures", center);
            return;
        }
        // The list is sorted. Its first row expires even if it is above the window.
        _c.refreshRideAt(list[0].departs + ride.LISTED_SECONDS);
        var chosen = list.indexOf(ride.current);
        var first = ride.firstRow(list, epoch, DEPARTURE_ROWS);
        for (var i = first; i < list.size() && i < first + DEPARTURE_ROWS; i++) {
            var d = list[i];
            var y = DEPARTURE_TOP + (i - first) * DEPARTURE_STEP;
            var on = i == chosen;
            if (on) {
                dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
                dc.fillRectangle(0, y - 18, 260, 36);
            }
            var gone = epoch >= d.departs + ride.GONE_SECONDS;
            // One that is due may still come, so it stays as bright as the others.
            var ink = on ? Graphics.COLOR_WHITE : ride.hasLeft(d, epoch) ? _muted : _fg;
            var small = on ? Graphics.COLOR_WHITE : _muted;
            drawChip(dc, d, 32, y, 52, 27, Graphics.FONT_TINY);
            dc.setColor(small, Graphics.COLOR_TRANSPARENT);
            if (d.platform.length() > 0) {
                dc.drawText(94, y + 3, Graphics.FONT_XTINY, "platf.", leftText);
                dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
                dc.drawText(130, y, Graphics.FONT_SMALL, fit(dc, d.platform, Graphics.FONT_SMALL, 40), leftText);
            } else {
                // The time of one that left is wider than minutes.
                var room = gone ? 130 - dc.getTextWidthInPixels("left " + clockAt(d.departs), Graphics.FONT_XTINY) : 84;
                dc.drawText(94, y + 1, Graphics.FONT_XTINY, fit(dc, "to " + d.headsign, Graphics.FONT_XTINY, room), leftText);
            }
            var seconds = d.departs - epoch;
            if (seconds >= 60) {
                _c.refreshRideAt(seconds >= 6000 ? d.departs - 5999 : epoch + seconds % 60 + 1);
            }
            if (gone) {
                if (!ride.hasLeft(d, epoch)) {
                    _c.refreshRideAt(d.departs + ride.DUE_SECONDS);
                }
                dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
                dc.drawText(230, y + 2, Graphics.FONT_XTINY, (d.live ? "left " : "due ") + clockAt(d.departs),
                    Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER);
            } else {
                if (seconds < 60) {
                    _c.refreshRideAt(d.departs + ride.GONE_SECONDS);
                }
                // Two walks of the same length differ by half a minute or so.
                drawMinutes(dc, 230, y, seconds, d.departs, walk >= 60 && seconds < walk - 30 ? (on ? COLOR_NO_PHONE : _warn) : ink);
            }
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        // More departures above or below the four.
        if (first > 0) {
            dc.fillPolygon([[CX - 6, 58], [CX + 6, 58], [CX, 53]]);
        }
        if (first + DEPARTURE_ROWS < list.size()) {
            dc.fillPolygon([[CX - 6, 210], [CX + 6, 210], [CX, 215]]);
        }
        var off = "arr. " + clockAt(ride.current.arrives());
        var to = ride.current.headsign;
        dc.drawText(CX, 229, Graphics.FONT_XTINY, to.length() == 0 ? off
            : fit(dc, to, Graphics.FONT_XTINY, 158 - dc.getTextWidthInPixels(" · " + off, Graphics.FONT_XTINY)) + " · " + off, center);
    }

    //! Whole minutes until a departure, right-aligned at x: "now" in its last
    //! minute, and the time of day from 100 minutes on.
    private function drawMinutes(dc as Canvas, x as Number, y as Number, seconds as Number, departs as Number, color as Number) as Void {
        var right = Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        if (seconds < 60) {
            dc.drawText(x, y, Graphics.FONT_SMALL, "now", right);
        } else if (seconds >= 6000) {
            dc.drawText(x, y, Graphics.FONT_TINY, clockAt(departs), right);
        } else {
            dc.drawText(x, y + 3, Graphics.FONT_XTINY, "min", right);
            dc.drawText(x - dc.getTextWidthInPixels("min", Graphics.FONT_XTINY) - 4, y, Graphics.FONT_SMALL, (seconds / 60).format("%d"), right);
        }
    }

    //! The line's number on its own colour, as on the vehicle, centred on y
    //! from x on; a line without a colour in black and white.
    private function drawChip(dc as Canvas, d as Departure, x as Number, y as Number, width as Number, height as Number, font as Graphics.FontType) as Void {
        var color = d.colour >= 0 ? Draw.snap(d.colour) : _fg;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(x, y - height / 2, width, height, 5);
        // An edge, for a line in the panel's green or the page's own colour.
        dc.setColor(Draw.contrast(color, _bg) < 1.5f ? _muted : _bg, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawRoundedRectangle(x - 1, y - height / 2 - 1, width + 2, height + 2, 6);
        dc.setPenWidth(1);
        if (dc.getTextWidthInPixels(d.line, font) > width - 4) {
            font = Graphics.FONT_XTINY;
        }
        dc.setColor(Draw.inkOn(color), Graphics.COLOR_TRANSPARENT);
        dc.drawText(x + width / 2, y, font, fit(dc, d.line, font, width - 2), Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The line and its direction, at the top of the pages on board.
    private function drawLine(dc as Canvas, d as Departure) as Void {
        var chip = dc.getTextWidthInPixels(d.line, Graphics.FONT_SMALL) + 14;
        chip = chip > 90 ? 90 : chip;
        var direction = d.headsign.length() > 0 ? fit(dc, "to " + d.headsign, Graphics.FONT_XTINY, 188 - chip) : "";
        var left = CX - (chip + 8 + dc.getTextWidthInPixels(direction, Graphics.FONT_XTINY)) / 2;
        drawChip(dc, d, left, 53, chip, 28, Graphics.FONT_SMALL);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + chip + 8, 52, Graphics.FONT_XTINY, direction, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! On board: the next stop and when, how far along the ride is, the
    //! walker's own stop, and what comes after that.
    private function drawAboard(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var g = _c.guidance;
        var d = ride.current;
        var epoch = _c.epochNow();
        drawLine(dc, d);
        var i = g.rideStopsPassed;
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 72, 260, 72);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 83, Graphics.FONT_XTINY, "NEXT STOP", center);
        drawName(dc, 108, d.stopNames[i], 236);
        var to = g.stopTime(i) - epoch;
        dc.drawText(CX, 132, Graphics.FONT_XTINY, clockAt(g.stopTime(i)) + (to >= 60 ? " · " + (to / 60).format("%d") + " min" : " · now"), center);
        if (to >= 60) {
            _c.refreshRideAt(epoch + to % 60 + 1);
        }
        drawStretch(dc, 160, d.stopNames.size(), i, g.stretchDone(epoch));
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        var yours = dc.getTextWidthInPixels("Your stop: " + ride.exitName(), Graphics.FONT_TINY) <= 226 ? Graphics.FONT_TINY : Graphics.FONT_XTINY;
        dc.drawText(CX, 183, yours, fit(dc, "Your stop: " + ride.exitName(), yours, 226), center);
        var seconds = g.arrives() - epoch;
        if (seconds >= 30) {
            _c.refreshRideAt(epoch + (seconds + 30) % 60 + 1);
        }
        dc.drawText(CX, 205, Graphics.FONT_XTINY, stops(g.stopsLeft()) + " · " + Format.duration(seconds > 0 ? (seconds + 30) / 60 : 0)
            + " · " + clockAt(g.arrives()), center);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 224, Graphics.FONT_XTINY, fit(dc, thenText(ride), Graphics.FONT_XTINY, 172), center);
        if (g.rideByClock) {
            dc.drawText(CX, 242, Graphics.FONT_XTINY, "No GPS", center);
        }
    }

    //! The ride as a line with its stops: those behind filled, the walker's
    //! own a ring, and the vehicle's place in tenths between two stops.
    private function drawStretch(dc as Canvas, y as Number, stops as Number, passed as Number, tenths as Number) as Void {
        var from = 40;
        var width = 180;
        var at = from + width * (passed * 10 + tenths) / (stops * 10);
        dc.setPenWidth(4);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawLine(from, y, from + width, y);
        dc.setColor(_accent, Graphics.COLOR_TRANSPARENT);
        dc.drawLine(from, y, at, y);
        dc.setPenWidth(1);
        // More stops than this would touch.
        if (stops <= 15) {
            for (var i = 0; i < stops; i++) {
                dc.setColor(i <= passed ? _accent : _muted, Graphics.COLOR_TRANSPARENT);
                dc.fillCircle(from + width * i / stops, y, 5);
            }
        }
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(from + width, y, 8);
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(from + width, y, 4);
    }

    //! What comes after this ride: "then tram 26 · 17:12, 17:19", or the walk.
    private function thenText(ride as Ride) as String {
        var route = _c.guidance.route as Route;
        var next = _c.guidance.ridesDone + 1;
        if (next >= route.rides.size()) {
            return "then " + Format.distance(route.length - ride.alightAlong) + " walk";
        }
        var after = route.rides[next];
        var text = "then " + _c.vehicle(after.current) + " · " + clockAt(after.current.departs);
        var i = after.departures.indexOf(after.current) + 1;
        return i > 0 && i < after.departures.size() ? text + ", " + clockAt(after.departures[i].departs) : text;
    }

    //! The stops ahead with their times, the walker's own always in the last
    //! row; UP and DOWN scroll the rows above it (NavController.firstStop).
    private function drawStops(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var g = _c.guidance;
        var d = ride.current;
        drawLine(dc, d);
        var n = d.stopNames.size();
        var rows = n < _c.STOP_ROWS ? n : _c.STOP_ROWS;
        var first = _c.firstStop();
        var last = 92 + (rows - 1) * 38;
        // Stops left out before the walker's own: the line has a gap there.
        var gap = first + rows < n;
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(4);
        dc.drawLine(38, 74, 38, gap ? last - 38 : last);
        dc.setPenWidth(1);
        if (gap) {
            dc.fillCircle(38, last - 26, 2);
            dc.fillCircle(38, last - 19, 2);
        }
        for (var row = 0; row < rows; row++) {
            var own = row == rows - 1;
            var i = own ? n - 1 : first + row;
            var y = 92 + row * 38;
            if (own) {
                dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
                dc.fillRectangle(0, y - 18, 260, 36);
            }
            // Stops the vehicle has left stay readable, in grey.
            dc.setColor(own ? Graphics.COLOR_WHITE : i < g.rideStopsPassed ? _muted : _fg, Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(38, y, own ? 8 : 6);
            dc.drawText(54, y, Graphics.FONT_TINY, fit(dc, d.stopNames[i], Graphics.FONT_TINY, 124),
                Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
            dc.drawText(238, y, Graphics.FONT_TINY, clockAt(g.stopTime(i)), Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        var epoch = _c.epochNow();
        var seconds = g.arrives() - epoch;
        if (seconds >= 30) {
            _c.refreshRideAt(epoch + (seconds + 30) % 60 + 1);
        }
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 206, Graphics.FONT_XTINY, stops(g.stopsLeft()) + " · " + Format.duration(seconds > 0 ? (seconds + 30) / 60 : 0), center);
        drawByTime(dc, 228);
    }

    //! Between the last stop and the walker's own: its name, when,
    //! and how far along the vehicle is.
    private function drawNextStop(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawLine(dc, ride.current);
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 74, 260, 92);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 92, Graphics.FONT_XTINY, "YOUR STOP IS NEXT", center);
        drawName(dc, 122, ride.exitName(), 240);
        dc.drawText(CX, 149, Graphics.FONT_XTINY, "about " + clockAt(_c.guidance.arrives()), center);
        drawStretch(dc, 186, 1, 0, _c.guidance.stretchDone(_c.epochNow()));
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 212, Graphics.FONT_XTINY, fit(dc, thenText(ride), Graphics.FONT_XTINY, 190), center);
        drawByTime(dc, 235);
    }

    //! GPS says the walker's stop is here.
    private function drawGetOff(dc as Canvas, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 44, 260, 146);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        // It must say whose stop this is: the walker may not know its name.
        dc.drawText(CX, 98, Graphics.FONT_SMALL, "Your stop", center);
        drawName(dc, 134, ride.exitName(), 246);
        dc.drawText(CX, 167, Graphics.FONT_XTINY, "arriving now", center);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 216, Graphics.FONT_XTINY, fit(dc, thenText(ride), Graphics.FONT_XTINY, 184), center);
    }

    //! No fix on the line, as underground: the page follows the times.
    private function drawByTime(dc as Canvas, y as Number) as Void {
        if (_c.guidance.rideByClock) {
            dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, y, Graphics.FONT_XTINY, "No GPS · by time", Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    //! "1 stop", "3 stops".
    private function stops(count as Number) as String {
        return count == 1 ? "1 stop" : count.format("%d") + " stops";
    }

    //! The time of day at the destination, at the walker's speed so far
    //! (NavController.minutesLeft).
    private function arrivalTime(minutes as Number) as String {
        var epoch = _c.epochNow() + minutes * 60;
        clockSettings();
        if (_etaMinute != epoch / 60) {
            _etaMinute = epoch / 60;
            _etaText = clockAt(epoch);
        }
        return _etaText;
    }

    private function clockSettings() as Void {
        if (!_readClock) {
            _readClock = true;
            var hour24 = System.getDeviceSettings().is24Hour;
            if (hour24 != _hour24) {
                _hour24 = hour24;
                _clockMinute = -1;
                _etaMinute = -1;
            }
        }
    }

    //! The time of day at epoch (seconds since 1970), in the watch's format.
    private function clockAt(epoch as Number) as String {
        clockSettings();
        var info = Gregorian.info(new Time.Moment(epoch), Time.FORMAT_SHORT);
        return Format.clockAfter((info.hour as Number) * 60 + (info.min as Number), 0, _hour24);
    }

    private function drawMap(dc as Canvas) as Void {
        var guidance = _c.guidance;
        var route = guidance.route as Route;
        var offRoute = guidance.isOffRoute;
        var connected = _c.isPhoneConnected();
        _cy = offRoute ? CY_OFF_ROUTE : CY_ON_ROUTE;
        _scale = _c.scale();
        if (_c.hasFix) {
            _px = _c.x;
            _py = _c.y;
        } else {
            _px = route.xs[0];
            _py = route.ys[0];
        }
        _cos = Math.cos(_c.heading).toFloat();
        _sin = Math.sin(_c.heading).toFloat();
        setVisibleBox();

        drawStreets(dc);
        if (offRoute && _c.rerouting) {
            drawRoute(dc, route, guidance.segment, _oldRoute, 3);
        } else {
            drawRoute(dc, route, guidance.segment, _route, widthFor(10.0f, 5));
        }
        drawTrack(dc);
        drawTurnMarks(dc, route);
        var end = route.xs.size() - 1;
        Draw.flag(dc, sx(route.xs[end], route.ys[end]).toNumber(), (sy(route.xs[end], route.ys[end]) - 8).toNumber(), 18, _fg);
        if (offRoute && !connected) {
            drawWayBack(dc);
        }
        drawWalker(dc);
        var lit = _c.suggestion();
        if (lit == null || lit[0] != Buttons.BACK) {
            drawScaleBar(dc);
        }
        drawTopLine(dc, offRoute, connected);
        if (_c.gpsSearching()) {
            // After the top line, whose strip would hide the ring.
            drawGpsRing(dc);
        }
        drawPanel(dc, route, offRoute, connected);
        drawToast(dc, TOP_LINE_Y + 14);
        var hint = _c.gpsHint();
        if (hint != null && _c.notice() == null) {
            // Under the top line's "No GPS".
            drawBanner(dc, TOP_LINE_Y + 14, hint);
        }
    }

    //! Sets _left, _right, _bottom and _top to the grid box around the
    //! visible map. The window is convex, so its farthest points in each grid
    //! direction are its four corners or the points where its circle faces
    //! east, west, north or south. Leaving out the covered streets saves
    //! the drawing budget for those that show.
    private function setVisibleBox() as Void {
        _left = 1.0e9f;
        _right = -1.0e9f;
        _bottom = 1.0e9f;
        _top = -1.0e9f;
        boxPoint(CX - CHORD_TOP, WINDOW_TOP);
        boxPoint(CX + CHORD_TOP, WINDOW_TOP);
        boxPoint(CX - CHORD_BOTTOM, WINDOW_BOTTOM);
        boxPoint(CX + CHORD_BOTTOM, WINDOW_BOTTOM);
        var rc = WINDOW_RADIUS * _cos;
        var rs = WINDOW_RADIUS * _sin;
        // Grid east, west, north and south, as directions on the screen.
        boxPointInWindow(CX + rc, SCREEN_CY - rs);
        boxPointInWindow(CX - rc, SCREEN_CY + rs);
        boxPointInWindow(CX - rs, SCREEN_CY - rc);
        boxPointInWindow(CX + rs, SCREEN_CY + rc);
    }

    private function boxPointInWindow(u as Float, v as Float) as Void {
        if (v >= WINDOW_TOP && v <= WINDOW_BOTTOM) {
            boxPoint(u, v);
        }
    }

    //! Widens the visible box to take in the screen point (u, v).
    private function boxPoint(u as Float, v as Float) as Void {
        var a = (u - CX) / _scale;
        var b = (_cy - v) / _scale;
        var wx = _px + a * _cos + b * _sin;
        var wy = _py - a * _sin + b * _cos;
        if (wx < _left) {
            _left = wx;
        }
        if (wx > _right) {
            _right = wx;
        }
        if (wy < _bottom) {
            _bottom = wy;
        }
        if (wy > _top) {
            _top = wy;
        }
    }

    //! Screen x of a grid point under the current transform.
    private function sx(wx as Float, wy as Float) as Float {
        return CX + ((wx - _px) * _cos - (wy - _py) * _sin) * _scale;
    }

    //! Screen y of a grid point under the current transform.
    private function sy(wx as Float, wy as Float) as Float {
        return _cy - ((wx - _px) * _sin + (wy - _py) * _cos) * _scale;
    }

    //! A line width that follows the zoom, never thinner than minimum pixels.
    private function widthFor(metres as Float, minimum as Number) as Number {
        var w = (metres * _scale).toNumber();
        return w < minimum ? minimum : w;
    }

    private function drawStreets(dc as Canvas) as Void {
        var set = _c.streets;
        if (set == null) {
            return;
        }
        var groups = set.overlapping(_left, _bottom, _right, _top, STREET_BUDGET);
        var xs = set.xs;
        var ys = set.ys;
        var firsts = set.firsts;
        // sx and sy, inlined and with the walker's position folded into kx
        // and ky: this loop runs for every street point near the screen, and
        // the watchdog counts every bytecode.
        var cs = _cos * _scale;
        var ss = _sin * _scale;
        var kx = CX - _px * cs + _py * ss;
        var ky = _cy + _px * ss + _py * cs;
        // Paths, then minor streets, then main streets on top.
        for (var g = 0; g < 3; g++) {
            var found = groups[g];
            if (found.size() == 0) {
                continue;
            }
            var width;
            if (g == 2) {
                dc.setColor(_main, Graphics.COLOR_TRANSPARENT);
                width = widthFor(12.0f, 3);
            } else if (g == 1) {
                dc.setColor(_minor, Graphics.COLOR_TRANSPARENT);
                width = widthFor(8.0f, 2);
            } else {
                dc.setColor(_minor, Graphics.COLOR_TRANSPARENT);
                width = widthFor(2.5f, 1);
            }
            dc.setPenWidth(width);
            var joints = width > 3;
            var radius = width / 2;
            for (var k = 0; k < found.size(); k++) {
                var i = found[k];
                // The whole street draws; the screen clips what lies off it.
                var j = firsts[i];
                var end = firsts[i + 1];
                var gx = xs[j];
                var gy = ys[j];
                var lastX = gx * cs - gy * ss + kx;
                var lastY = ky - gx * ss - gy * cs;
                j += 1;
                while (j < end) {
                    gx = xs[j];
                    gy = ys[j];
                    var nx = gx * cs - gy * ss + kx;
                    var ny = ky - gx * ss - gy * cs;
                    dc.drawLine(lastX, lastY, nx, ny);
                    j += 1;
                    if (joints && j < end) {
                        dc.fillCircle(nx, ny, radius);
                    }
                    lastX = nx;
                    lastY = ny;
                }
            }
        }
        dc.setPenWidth(1);
    }

    //! The route from the walker's segment on; only the segments that can be
    //! on screen, at most ROUTE_BUDGET. They are found once, then drawn
    //! twice: wider in the background's colour, which sets the route off from
    //! the streets, and in color.
    private function drawRoute(dc as Canvas, route as Route, from as Number, color as Number, width as Number) as Void {
        var g = _c.guidance;
        var xs = route.xs;
        var ys = route.ys;
        var cum = route.cum;
        var n = xs.size();
        // As in drawStreets: a route has up to 800 points, so the culling
        // and sx and sy are inlined, with locals.
        var left = _left;
        var right = _right;
        var bottom = _bottom;
        var top = _top;
        var cs = _cos * _scale;
        var ss = _sin * _scale;
        var kx = CX - _px * cs + _py * ss;
        var ky = _cy + _px * ss + _py * cs;
        // The points to draw a line to, on the screen, with each one's index
        // on the route; -1 where a stretch starts.
        var lineX = [] as Array<Float>;
        var lineY = [] as Array<Float>;
        var ids = [] as Array<Number>;
        var lastX = 0.0f;
        var lastY = 0.0f;
        var placed = false;
        var budget = ROUTE_BUDGET;
        var near = MIN_STEP_SQUARED;
        var ax = g.nearestX;
        var ay = g.nearestY;
        var i = from + 1;
        while (i < n) {
            var bx = xs[i];
            var by = ys[i];
            if ((ax < left && bx < left) || (ax > right && bx > right)
                    || (ay < bottom && by < bottom) || (ay > top && by > top)) {
                placed = false;
                // b lies `away` metres beyond one side of the box, so every
                // point less than that far along the route lies beyond it
                // too: skip to the last of them.
                var away = bx < left ? left - bx : (bx > right ? bx - right : 0.0f);
                var awayY = by < bottom ? bottom - by : (by > top ? by - top : 0.0f);
                if (awayY > away) {
                    away = awayY;
                }
                if (away > SKIP_METRES) {
                    var target = cum[i] + away;
                    if (cum[n - 1] < target) {
                        break;
                    }
                    var lo = i;
                    var hi = n - 1;
                    while (hi - lo > 1) {
                        var mid = (lo + hi) / 2;
                        if (cum[mid] < target) {
                            lo = mid;
                        } else {
                            hi = mid;
                        }
                    }
                    i = lo;
                    bx = xs[i];
                    by = ys[i];
                }
            } else {
                if (!placed) {
                    placed = true;
                    lastX = ax * cs - ay * ss + kx;
                    lastY = ky - ax * ss - ay * cs;
                    lineX.add(lastX);
                    lineY.add(lastY);
                    ids.add(-1);
                }
                var nx = bx * cs - by * ss + kx;
                var ny = ky - bx * ss - by * cs;
                var dx = nx - lastX;
                var dy = ny - lastY;
                budget -= 1;
                // Points this close draw over each other.
                if (dx * dx + dy * dy >= near || i == n - 1) {
                    lineX.add(nx);
                    lineY.add(ny);
                    ids.add(i);
                    lastX = nx;
                    lastY = ny;
                }
                if (budget == 0) {
                    break;
                }
            }
            ax = bx;
            ay = by;
            i += 1;
        }
        var count = ids.size();
        var rides = route.rides;
        var hasRides = rides.size() > 0;
        for (var pass = count > OUTLINE_BUDGET ? 1 : 0; pass < 2; pass++) {
            var outline = pass == 0;
            var wide = outline ? width + OUTLINE : width;
            var joints = wide > 3;
            var radius = wide / 2;
            dc.setColor(outline ? _bg : color, Graphics.COLOR_TRANSPARENT);
            dc.setPenWidth(wide);
            // A ride draws thin in its line's colour: the walker rides it, not walks it.
            var r = 0;
            var styled = false;
            for (var k = 0; k < count; k++) {
                var x = lineX[k];
                var y = lineY[k];
                var to = ids[k];
                if (to >= 0) {
                    if (hasRides) {
                        while (r < rides.size() - 1 && to > rides[r].alight) {
                            r++;
                        }
                        var onRide = to > rides[r].board && to <= rides[r].alight;
                        if (onRide != styled) {
                            styled = onRide;
                            dc.setColor(outline ? _bg : onRide ? rideColor(rides[r].current.colour) : color, Graphics.COLOR_TRANSPARENT);
                            dc.setPenWidth(onRide ? (outline ? RIDE_WIDTH + OUTLINE : RIDE_WIDTH) : wide);
                            joints = !onRide && wide > 3;
                        }
                    }
                    dc.drawLine(lastX, lastY, x, y);
                    if (joints) {
                        dc.fillCircle(x, y, radius);
                    }
                }
                lastX = x;
                lastY = y;
            }
        }
        dc.setPenWidth(1);
    }

    //! A line's colour on the map, or grey where the line has none or one too
    //! close to the background.
    private function rideColor(color as Number) as Number {
        return color >= 0 && Draw.contrast(color, _bg) >= 3.0f ? color : _muted;
    }

    private function drawTrack(dc as Canvas) as Void {
        var xs = _c.track.xs;
        var ys = _c.track.ys;
        // As in drawStreets: up to 400 points, so sx and sy are inlined.
        var left = _left;
        var right = _right;
        var bottom = _bottom;
        var top = _top;
        var cs = _cos * _scale;
        var ss = _sin * _scale;
        var kx = CX - 1 - _px * cs + _py * ss;
        var ky = _cy - 1 + _px * ss + _py * cs;
        dc.setColor(_track, Graphics.COLOR_TRANSPARENT);
        for (var i = 0; i < xs.size(); i++) {
            var wx = xs[i];
            var wy = ys[i];
            if (wx < left || wx > right || wy < bottom || wy > top) {
                continue;
            }
            dc.fillRectangle(wx * cs - wy * ss + kx, ky - wx * ss - wy * cs, 3, 3);
        }
    }

    //! Small rings on the next three turns.
    private function drawTurnMarks(dc as Canvas, route as Route) as Void {
        var turns = route.turns;
        var last = _c.guidance.nextTurn + 3;
        for (var i = _c.guidance.nextTurn; i < turns.size() && i < last; i++) {
            var turn = turns[i];
            if (turn.code == TurnCode.ARRIVE) {
                continue;
            }
            var tx = sx(route.xs[turn.index], route.ys[turn.index]);
            var ty = sy(route.xs[turn.index], route.ys[turn.index]);
            dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(tx, ty, 5);
            dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
            dc.setPenWidth(2);
            dc.drawCircle(tx, ty, 5);
            dc.setPenWidth(1);
        }
    }

    //! Without the phone: a dashed line back to the closest point of the route.
    private function drawWayBack(dc as Canvas) as Void {
        var g = _c.guidance;
        var tx = sx(g.nearestX, g.nearestY);
        var ty = sy(g.nearestX, g.nearestY);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        Draw.dashedLine(dc, CX.toFloat(), _cy.toFloat(), tx, ty, 5);
        dc.setPenWidth(1);
        dc.drawText((CX + tx) / 2 + 9, (_cy + ty) / 2 - 10, Graphics.FONT_XTINY, Format.distance(g.offset),
            Graphics.TEXT_JUSTIFY_LEFT);
    }

    private function drawWalker(dc as Canvas) as Void {
        var points = [[CX, _cy - 12], [CX + 9, _cy + 9], [CX, _cy + 4], [CX - 9, _cy + 9]];
        // Grey while GPS is lost: the walker may be elsewhere by now.
        dc.setColor(_c.gpsSearching() ? _muted : _fg, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon(points);
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        for (var i = 0; i < 4; i++) {
            var a = points[i];
            var b = points[(i + 1) % 4];
            dc.drawLine(a[0], a[1], b[0], b[1]);
        }
        dc.setPenWidth(1);
    }

    //! A bar of 20, 50, 100 or 200 m in the bottom right corner of the map.
    private function drawScaleBar(dc as Canvas) as Void {
        var metres = _scale >= 1.8f ? 20 : (_scale >= 0.9f ? 50 : (_scale >= 0.45f ? 100 : 200));
        var length = (metres * _scale).toNumber();
        var right = 236;
        var y = 182;
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(right - length - 4, y - 20, length + 8, 24);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawLine(right - length, y, right, y);
        dc.drawLine(right - length, y - 4, right - length, y);
        dc.drawLine(right, y - 4, right, y);
        dc.setPenWidth(1);
        dc.drawText(right, y - 21, Graphics.FONT_XTINY, metres.format("%d") + " m", Graphics.TEXT_JUSTIFY_RIGHT);
    }

    //! The turn panel at the bottom: the next turn's sign and distance, with
    //! its street below, cut to fit; "Past the turn" after a missed turn; red, or
    //! orange without the phone, off the route. The map ahead stays clear.
    private function drawPanel(dc as Canvas, route as Route, offRoute as Boolean, connected as Boolean) as Void {
        var row1 = PANEL_TOP + 22;
        var row2 = PANEL_TOP + 47;
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        if (offRoute) {
            var color = _c.rerouting || connected ? COLOR_OFF_ROUTE : COLOR_NO_PHONE;
            var ink = color == COLOR_NO_PHONE ? Graphics.COLOR_BLACK : Graphics.COLOR_WHITE;
            dc.setColor(color, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(0, PANEL_TOP, 260, 260 - PANEL_TOP);
            dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, row1, Graphics.FONT_SMALL, "OFF ROUTE", center);
            var detail;
            if (_c.rerouting) {
                detail = "Rerouting…";
            } else if (!connected) {
                detail = Format.distance(_c.guidance.offset) + " to the route";
            } else if (!_c.autoReroute) {
                detail = "Auto reroute is off";
            } else {
                detail = "Asking the phone…";
            }
            dc.drawText(CX, row2, Graphics.FONT_XTINY, fit(dc, detail, Graphics.FONT_XTINY, NAME_WIDTH), center);
            return;
        }
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, PANEL_TOP, 260, 260 - PANEL_TOP);
        var turn = _c.guidance.upcomingTurn();
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        if (turn == null) {
            dc.drawText(CX, row1 + 8, Graphics.FONT_SMALL, fit(dc, route.destination, Graphics.FONT_SMALL, NAME_WIDTH + 40), center);
            return;
        }
        if (_c.guidance.missedTurn) {
            // Went past the turn: point back to it until the walker returns
            // or the off-route wait ends.
            var title = "Past the turn";
            var titleWidth = 30 + 8 + dc.getTextWidthInPixels(title, Graphics.FONT_SMALL);
            var titleLeft = CX - titleWidth / 2;
            Draw.turnArrow(dc, TurnCode.U_TURN, titleLeft + 15, row1, 26, Graphics.COLOR_WHITE);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(titleLeft + 38, row1, Graphics.FONT_SMALL, title, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
            var back = Format.distance(_c.guidance.offset);
            dc.drawText(CX, row2, Graphics.FONT_XTINY,
                fit(dc, turn.name.length() > 0 ? back + " to " + turn.name : back, Graphics.FONT_XTINY, NAME_WIDTH), center);
            return;
        }
        var distance = Format.distance(_c.guidance.distanceToNextTurn());
        var font = Graphics.FONT_MEDIUM;
        var textWidth = dc.getTextWidthInPixels(distance, font);
        // A turn that follows closely shows small after the distance, behind
        // a thin bar: "then" (Guidance.thenTurn).
        var then = _c.guidance.thenTurn();
        var groupWidth = 34 + 8 + textWidth + (then != null ? THEN_WIDTH : 0);
        var left = CX - groupWidth / 2;
        Draw.turnSign(dc, turn, left + 17, row1, 30, Graphics.COLOR_WHITE);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + 42, row1, font, distance, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        if (then != null) {
            var barX = left + 42 + textWidth + 7;
            dc.setColor(COLOR_THEN, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(barX, row1 - 12, 2, 24);
            Draw.turnSign(dc, then, barX + 16, row1, 20, COLOR_THEN);
        }
        var name = turn.code == TurnCode.ARRIVE ? route.destination : turn.name;
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, row2, Graphics.FONT_XTINY, fit(dc, name, Graphics.FONT_XTINY, NAME_WIDTH), center);
    }

    //! The text, cut with "…" to fit width pixels in font.
    private function fit(dc as Canvas, text as String, font as Graphics.FontType, width as Number) as String {
        if (dc.getTextWidthInPixels(text, font) <= width) {
            return text;
        }
        var n = text.length() - 1;
        while (n > 1 && dc.getTextWidthInPixels((text.substring(0, n) as String) + "…", font) > width) {
            n -= 1;
        }
        return (text.substring(0, n) as String) + "…";
    }

    //! A stop's name in the middle at y, in the largest of three fonts that
    //! shows it whole: "Amsterdam Centraal" must not lose its end.
    private function drawName(dc as Canvas, y as Number, name as String, width as Number) as Void {
        var fonts = [Graphics.FONT_MEDIUM, Graphics.FONT_SMALL, Graphics.FONT_TINY];
        var font = fonts[0];
        for (var i = 1; i < fonts.size() && dc.getTextWidthInPixels(name, font) > width; i++) {
            font = fonts[i];
        }
        dc.drawText(CX, y, font, fit(dc, name, font, width), Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    private function drawToast(dc as Canvas, top as Number) as Void {
        var text = _c.notice();
        if (text != null) {
            drawBanner(dc, top, text);
        }
    }

    //! Draws text in a toast's box, its top edge at top.
    private function drawBanner(dc as Canvas, top as Number, text as String) as Void {
        var width = dc.getTextWidthInPixels(text, Graphics.FONT_XTINY) + 20;
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(CX - width / 2, top, width, 24);
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, top + 12, Graphics.FONT_XTINY, text, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The top edge, over the far end of the map: the time of day, and below
    //! it the arrival time ("ETA") and the distance left, or what keeps
    //! guidance from working.
    //! Beside that, the phone icon only without the phone, and a grey dot
    //! only while the recording is paused.
    private function drawTopLine(dc as Canvas, offRoute as Boolean, connected as Boolean) as Void {
        var text;
        var label = "";
        if (!_c.hasFix) {
            text = "No GPS";
        } else if (_c.gpsSearching()) {
            text = "GPS lost";
        } else if (offRoute && !connected) {
            text = "No phone";
        } else if (_c.nearRide() != null) {
            text = departureLine(dc, _c.nearRide() as Ride, connected ? 184 : 164);
        } else {
            text = arrivalTime(_c.minutesLeft()) + " · " + Format.distance(_c.guidance.remaining());
            label = "ETA ";
        }
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, TOP_HEIGHT);
        drawClockAndSource(dc, CLOCK_Y, true);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        var labelWidth = dc.getTextWidthInPixels(label, Graphics.FONT_XTINY);
        var width = labelWidth + dc.getTextWidthInPixels(text, Graphics.FONT_XTINY) + 12;
        var left = CX - width / 2 + 6;
        dc.drawText(left + labelWidth, TOP_LINE_Y, Graphics.FONT_XTINY, text, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left, TOP_LINE_Y, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        if (!connected) {
            var px = CX - width / 2 - 10;
            Draw.phone(dc, px, TOP_LINE_Y, false, _fg);
        }
    }

    //! What leaves from the stop the walker is near: at a station the one
    //! followed with its platform, "IC22 · platf. 8 · 4 min"; in the street,
    //! where a run may still catch it, all from the one there now on, "tram 26 ·
    //! now, 8, 19 min". BACK shows the others.
    private function departureLine(dc as Canvas, ride as Ride, width as Number) as String {
        var d = ride.current;
        var epoch = _c.epochNow();
        if (!ride.inStation()) {
            return nextMinutes(dc, ride, epoch, true, width);
        }
        var seconds = d.departs - epoch;
        if (seconds >= 60 && seconds < 6000) {
            _c.refreshRideAt(epoch + seconds % 60 + 1);
        }
        return _c.vehicle(d) + (d.platform.length() > 0 ? " · platf. " + d.platform : "") + " · "
            + (seconds < 60 ? "now" : seconds >= 6000 ? clockAt(d.departs) : (seconds / 60).format("%d") + " min");
    }

    //! A ring round the screen's edge while GPS searches, as in the watch's
    //! own activities: a quarter of it moves on by an eighth on each tick
    //! (NavController.tick), a turn every 8 seconds.
    private function drawGpsRing(dc as Canvas) as Void {
        var start = 90 - (_c.ticks % 8) * 45;
        dc.setPenWidth(8);
        dc.setColor(_c.light ? Graphics.COLOR_LT_GRAY : Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(130, 130, 126);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawArc(130, 130, 126, Graphics.ARC_CLOCKWISE, start, start - 90);
        dc.setPenWidth(1);
    }

    //! The data page: the next turn at the top, then what is left of the
    //! walk (when it ends, the kilometres and minutes left), the recording's
    //! timer and the time of day, with the part done as an arc round the edge.
    private function drawData(dc as Canvas) as Void {
        drawProgress(dc, _c.progress());
        var turn = _c.guidance.upcomingTurn();
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, 56);
        if (turn != null) {
            var distance = Format.distance(_c.guidance.distanceToNextTurn());
            if (!distance.equals(_turnDistance) || !turn.name.equals(_turnName)) {
                _turnDistance = distance;
                _turnName = turn.name;
                _turnLabel = distance + "  " + turn.name;
                var width = 22 + 8 + dc.getTextWidthInPixels(_turnLabel, Graphics.FONT_XTINY);
                _turnLeft = CX - width / 2;
            }
            var left = _turnLeft;
            Draw.turnSign(dc, turn, left + 11, 36, 20, Graphics.COLOR_WHITE);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(left + 30, 36, Graphics.FONT_XTINY, _turnLabel, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        var left = _c.guidance.remaining();
        var info = _c.activityInfo();
        var timer = "0:00";
        if (info != null && info.timerTime != null) {
            timer = Format.clock(info.timerTime as Number);
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawLine(14, 134, 246, 134);
        dc.drawLine(CX, 56, CX, 210);
        dc.setPenWidth(1);
        var minutes = _c.minutesLeft();
        drawField(dc, 80, 60, "ARRIVE", arrivalTime(minutes));
        drawField(dc, 180, 60, "LEFT km", (left / 1000.0f).format(left < 9995.0f ? "%.2f" : "%.1f"));
        drawField(dc, 80, 138, "LEFT min", minutes.format("%d"));
        drawField(dc, 180, 138, _c.isPaused() ? "PAUSED" : "TIMER", timer);
        drawClockAndSource(dc, 228, false);
    }

    //! A free ride or walk: the recording's numbers left of the time of day
    //! (docs/navigation.md, "Free ride").
    private function drawFree(dc as Canvas) as Void {
        if (_c.gpsSearching()) {
            // First: the bar covers its lower part.
            drawGpsRing(dc);
        }
        drawFreeNumbers(dc);
        drawColumnTime(dc);
        var line = _c.freeLine();
        var kind = line[1];
        drawBar(dc, line[0], kind == FreeLine.TOAST ? _fg : kind == FreeLine.WARNING ? COLOR_NO_PHONE : COLOR_PANEL,
            kind == FreeLine.TOAST ? _bg : kind == FreeLine.WARNING ? Graphics.COLOR_BLACK : Graphics.COLOR_WHITE);
    }

    //! The time of day right of the column line, hours over minutes, in the
    //! same place during a free ride and on its summary.
    private function drawColumnTime(dc as Canvas) as Void {
        var hours = _hourFont;
        var minutes = _minuteFont;
        if (hours == null || minutes == null) {
            hours = WatchUi.loadResource(Rez.Fonts.OrTimeB) as WatchUi.FontResource;
            minutes = WatchUi.loadResource(Rez.Fonts.OrTimeR) as WatchUi.FontResource;
            _hourFont = hours;
            _minuteFont = minutes;
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(1);
        dc.drawLine(COLUMN_X, COLUMN_TOP, COLUMN_X, COLUMN_BOTTOM);
        var time = timeNow();
        if (!time.equals(_columnTime)) {
            _columnTime = time;
            var colon = time.find(":") as Number;
            _hours = time.substring(0, colon) as String;
            _minutes = time.substring(colon + 1, null) as String;
        }
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(TIME_X, HOUR_Y, hours, _hours, Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(TIME_X, MINUTE_Y, minutes, _minutes, Graphics.TEXT_JUSTIFY_CENTER);
    }

    //! The bar across the bottom, its text as large as fits.
    private function drawBar(dc as Canvas, text as String, fill as Number, ink as Number) as Void {
        dc.setColor(fill, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, BAR_TOP, 260, 260 - BAR_TOP);
        if (!text.equals(_barText)) {
            _barText = text;
            _barFont = barFont(dc, text);
            _barFit = fit(dc, text, _barFont, BAR_WIDTH);
        }
        dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, BAR_TEXT_Y, _barFont, _barFit, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The largest font in which the text fits the bar, else the smallest.
    function barFont(dc as Canvas, text as String) as Graphics.FontDefinition {
        if (dc.getTextWidthInPixels(text, Graphics.FONT_SMALL) <= BAR_WIDTH) {
            return Graphics.FONT_SMALL;
        }
        return dc.getTextWidthInPixels(text, Graphics.FONT_TINY) <= BAR_WIDTH ? Graphics.FONT_TINY : Graphics.FONT_XTINY;
    }

    //! The small line above the columns: the timer, or "No GPS" while
    //! the bar says what to do about it.
    private function drawFreeTop(dc as Canvas, text as String) as Void {
        // The bar says it itself when it has nothing to advise.
        var hint = _c.gpsHint();
        var stuck = hint != null && !hint.equals(_c.NO_GPS);
        dc.setColor(stuck ? _warn : _muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, FREE_TOP_Y, Graphics.FONT_XTINY, stuck ? _c.NO_GPS : text, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        if (!_c.ended) {
            drawSource(dc, FREE_TOP_Y, dc.getTextWidthInPixels(text, Graphics.FONT_XTINY), true);
        }
    }

    //! The free ride's numbers: the speed now, or on a walk the pace, over
    //! the distance, and the timer small at the top.
    private function drawFreeNumbers(dc as Canvas) as Void {
        var ride = _c.recorder.isRide();
        var info = _c.activityInfo();
        var speed = null as Float?;
        if (info != null && _c.hasFreshFix()) {
            speed = _c.currentSpeed();
        }
        var metres = _c.recordedMetres();
        var timer = Format.clock(info != null && info.timerTime != null ? info.timerTime as Number : 0);
        drawFreeTop(dc, _c.isPaused() ? "Paused · " + timer : timer);
        // A pace is wider, and smaller it does not read as the time of day.
        drawValue(dc, 78, ride ? Format.speed(speed) : Format.pace(speed), ride ? "km/h" : "min/km",
            ride ? Graphics.FONT_NUMBER_MEDIUM : Graphics.FONT_NUMBER_MILD);
        drawValue(dc, 144, kilometres(metres != null ? metres : 0.0f), "km", Graphics.FONT_NUMBER_MILD);
    }

    //! "5.24", and from 10 km "10.2".
    private function kilometres(metres as Float) as String {
        return (metres / 1000.0f).format(metres < 9995.0f ? "%.2f" : "%.1f");
    }

    //! A large number left of the time, centred on y, with its unit below.
    private function drawValue(dc as Canvas, y as Number, number as String, unit as String, font as Graphics.FontDefinition) as Void {
        var right = Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(DATA_X, y, font, number, right);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(DATA_X, y + 26, Graphics.FONT_XTINY, unit, right);
    }

    //! The summary of a recording without a destination, laid out as the free
    //! ride's page: the distance, the timer and the average speed or pace.
    //! The bar says whether History on the phone has it.
    private function drawFreeEnded(dc as Canvas, sum as Dictionary) as Void {
        var ride = sum["ride"] == 1;
        var metres = (sum["dist"] as Number).toFloat();
        var seconds = sum["timer"] as Number;
        var speed = seconds > 0 ? metres / seconds : 0.0f;
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, FREE_TOP_Y, Graphics.FONT_XTINY, sum["garmin"] == 1 ? "Saved to Garmin" : ride ? "Ride ended" : "Walk ended",
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        var right = Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER;
        drawValue(dc, 74, kilometres(metres), "km", Graphics.FONT_NUMBER_MILD);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(DATA_X, 130, Graphics.FONT_SMALL, Format.clock(seconds * 1000), right);
        dc.drawText(DATA_X, 157, Graphics.FONT_SMALL, ride ? Format.speed(speed) : Format.pace(speed), right);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(DATA_X, 179, Graphics.FONT_XTINY, ride ? "km/h avg" : "min/km avg", right);
        drawColumnTime(dc);
        if (_c.summarySent) {
            drawBar(dc, "In History", COLOR_PANEL, Graphics.COLOR_WHITE);
        } else if (!_c.isPhoneConnected()) {
            drawBar(dc, "No phone", COLOR_NO_PHONE, Graphics.COLOR_BLACK);
        } else if (_c.waitsForPhoneApp()) {
            drawBar(dc, "App not open", COLOR_NO_PHONE, Graphics.COLOR_BLACK);
        } else {
            drawBar(dc, "Sending to phone", COLOR_PANEL, Graphics.COLOR_WHITE);
        }
    }

    //! The part of the walk done, as an arc round the screen's edge below
    //! the turn strip: from the strip's right end clockwise round to its
    //! left end, in bright green over a dim track (dark green on white).
    private function drawProgress(dc as Canvas, done as Float) as Void {
        dc.setPenWidth(PROGRESS_WIDTH);
        dc.setColor(_c.light ? Graphics.COLOR_LT_GRAY : Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawArc(CX, CX, PROGRESS_RADIUS, Graphics.ARC_CLOCKWISE, PROGRESS_START, PROGRESS_START + 360 - PROGRESS_SPAN);
        var sweep = (PROGRESS_SPAN * (done > 1.0f ? 1.0f : done)).toNumber();
        if (sweep > 0) {
            dc.setColor(_accent, Graphics.COLOR_TRANSPARENT);
            dc.drawArc(CX, CX, PROGRESS_RADIUS, Graphics.ARC_CLOCKWISE, PROGRESS_START, (PROGRESS_START - sweep + 360) % 360);
        }
        dc.setPenWidth(1);
    }

    private function drawField(dc as Canvas, x as Number, top as Number, label as String, value as String) as Void {
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 42, Graphics.FONT_NUMBER_MILD, value, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
