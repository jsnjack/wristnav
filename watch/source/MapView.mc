import Toybox.Activity;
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

    //! The visible map is the round screen above the turn panel. Widened by
    //! half the widest pen (main streets at the closest zoom, 29 px), it is a
    //! circle of WINDOW_RADIUS px cut by the line WINDOW_BOTTOM, which it
    //! crosses CHORD_BOTTOM px either side of the middle. WINDOW_TOP is the
    //! circle's top, where its chord is CHORD_TOP.
    const WINDOW_RADIUS = 145.0f;
    const WINDOW_TOP = -15.0f;
    const WINDOW_BOTTOM = 205.0f;
    const CHORD_TOP = 0.0f;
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
    // The free ride's numbers: the middles of the clock and the speed, and
    // the line above the small numbers.
    const FREE_CLOCK_Y = 84;
    const FREE_SPEED_Y = 141;
    const FREE_ROW_Y = 180;
    // The free ride's map: where the walker stands, how far from them the
    // track and the start may reach, the closest zoom (as NavController's
    // closest), and the line that gives the way back.
    const FREE_MAP_CY = 122;
    const FREE_MAP_RADIUS = 64.0f;
    const FREE_MAP_MAX_SCALE = 2.4f;
    const FREE_MAP_TEXT_Y = 200;
    // The sunset shows on Explore from two hours before it.
    const SUNSET_AHEAD_SECONDS = 7200;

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

    function initialize(controller as NavController) {
        View.initialize();
        _c = controller;
    }

    function onUpdate(dc as Dc) as Void {
        var began = System.getTimer();
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }
        setPalette(_c.light);
        dc.setColor(_fg, _bg);
        dc.clear();
        if (_c.ended) {
            drawEnded(dc);
        } else if (_c.isFree()) {
            drawFree(dc);
        } else if (_c.guidance.route == null) {
            drawWaiting(dc);
        } else if (_c.showsArrival()) {
            drawArrived(dc);
        } else if (_c.showData) {
            drawData(dc);
        } else if (_c.guidance.rideIndex >= 0) {
            drawRide(dc);
        } else {
            drawMap(dc);
        }
        // The heartbeat logs what frames cost on the watch itself.
        _c.noteFrame(System.getTimer() - began);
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
        return clockAt(_c.epochNow());
    }

    //! The time of day at the top of a page without a map.
    private function drawClock(dc as Dc, y as Number, font as Graphics.FontType) as Void {
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, y, font, timeNow(), Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    private function drawWaiting(dc as Dc) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawClock(dc, 28, Graphics.FONT_MEDIUM);
        dc.drawText(CX, 70, Graphics.FONT_SMALL, "Wristnav", center);
        dc.drawText(CX, 106, Graphics.FONT_XTINY, "Send a route", center);
        dc.drawText(CX, 128, Graphics.FONT_XTINY, "from the phone", center);
        var connected = _c.isPhoneConnected();
        dc.setColor(connected ? _accent : _warn, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 162, Graphics.FONT_XTINY, connected ? "Phone connected" : "Phone not connected", center);
        // The version shows which release is installed: the phone warns when
        // its own differs. A stuck GPS needs a restart of the watch instead.
        if (_c.gpsStuck) {
            dc.setColor(_warn, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 186, Graphics.FONT_XTINY, "No GPS: restart watch", center);
        } else {
            dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 186, Graphics.FONT_XTINY, (_c.gpsReady ? "GPS ready" : "Finding GPS…") + " · " + _c.version(), center);
        }
        if (_c.gpsSearching()) {
            drawGpsRing(dc);
        }
        dc.setColor(_accent, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 222, Graphics.FONT_XTINY, "BACK: exit", center);
        drawToast(dc, 20);
    }

    //! The arrival page: the destination, the recording and how to end it.
    private function drawArrived(dc as Dc) as Void {
        var route = _c.guidance.route as Route;
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawClock(dc, 24, Graphics.FONT_MEDIUM);
        Draw.flag(dc, CX + 8, 78, 50, _fg);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 134, Graphics.FONT_MEDIUM, "Arrived", center);
        dc.drawText(CX, 164, Graphics.FONT_XTINY, fit(dc, route.destination, Graphics.FONT_XTINY, 230), center);
        var hint = "BACK: map";
        if (_c.recorder.hasSession()) {
            hint = _c.recorder.isRecording() ? "START: end " + _c.activityWord() : "START: resume";
            var info = Activity.getActivityInfo();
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
    //! line says "Saved to Garmin" when the Garmin activity was kept.
    private function drawEnded(dc as Dc) as Void {
        var sum = _c.summary as Dictionary;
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
        var destination = sum["dest"];
        if (destination instanceof String && destination.length() > 0) {
            dc.drawText(CX, 75, Graphics.FONT_XTINY, fit(dc, destination, Graphics.FONT_XTINY, 190), center);
        }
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
        var hint = _c.summarySent ? null : !_c.isPhoneConnected() ? "Phone not connected" : _c.waitsForPhoneApp() ? "Open the phone app" : null;
        if (hint != null) {
            dc.setColor(_warn, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 226, Graphics.FONT_XTINY, hint, center);
        }
    }

    //! A number on the summary page with its label above it.
    private function drawSummaryField(dc as Dc, x as Number, top as Number, label as String, value as String) as Void {
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 14, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 36, Graphics.FONT_NUMBER_MILD, value, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The ride page, which replaces the map from the stop until the walker
    //! gets off (docs/navigation.md, "Public transport"): the timetable while
    //! waiting, the stops while riding, and where to get off. "Get off now"
    //! shows only when GPS says so: the timetable has whole minutes.
    private function drawRide(dc as Dc) as Void {
        var g = _c.guidance;
        var ride = g.currentRide() as Ride;
        drawClock(dc, CLOCK_Y, Graphics.FONT_MEDIUM);
        if (!_c.isPhoneConnected()) {
            // The times shown are the last the phone sent.
            Draw.phone(dc, CX + 50, CLOCK_Y, false, _fg);
        }
        if (g.ridePhase == RidePhase.WAITING) {
            drawDepartures(dc, ride);
        } else if (g.ridePhase == RidePhase.ABOARD || _c.scrollsStops()) {
            drawStops(dc, ride);
        } else if (g.getOffSure) {
            drawGetOff(dc, ride);
        } else {
            drawNextStop(dc, ride);
        }
        drawToast(dc, 34);
    }

    //! The departures from this stop that go to the walker's, as on the sign
    //! in the station: line, platform (or direction) and minutes. The one the
    //! watch follows is highlighted; UP and DOWN move that (Ride.take). Below,
    //! when it gets to the walker's stop.
    private function drawDepartures(dc as Dc, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var leftText = Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER;
        var epoch = _c.epochNow();
        var list = ride.coming(epoch);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 43, Graphics.FONT_XTINY, fit(dc, ride.boardName, Graphics.FONT_XTINY, 170), center);
        if (list.size() == 0) {
            dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, SCREEN_CY, Graphics.FONT_SMALL, "No departures", center);
            return;
        }
        var chosen = list.indexOf(ride.current);
        var first = chosen - 1;
        if (first > list.size() - DEPARTURE_ROWS) {
            first = list.size() - DEPARTURE_ROWS;
        }
        if (first < 0) {
            first = 0;
        }
        for (var i = first; i < list.size() && i < first + DEPARTURE_ROWS; i++) {
            var d = list[i];
            var y = DEPARTURE_TOP + (i - first) * DEPARTURE_STEP;
            var on = i == chosen;
            if (on) {
                dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
                dc.fillRectangle(0, y - 18, 260, 36);
            }
            var ink = on ? Graphics.COLOR_WHITE : _fg;
            var small = on ? Graphics.COLOR_WHITE : _muted;
            drawChip(dc, d, 32, y, 52, 27, Graphics.FONT_TINY);
            dc.setColor(small, Graphics.COLOR_TRANSPARENT);
            if (d.platform.length() > 0) {
                dc.drawText(94, y + 3, Graphics.FONT_XTINY, "platf.", leftText);
                dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
                dc.drawText(130, y, Graphics.FONT_SMALL, fit(dc, d.platform, Graphics.FONT_SMALL, 40), leftText);
            } else {
                dc.drawText(94, y + 1, Graphics.FONT_XTINY, fit(dc, "to " + d.headsign, Graphics.FONT_XTINY, 84), leftText);
            }
            drawMinutes(dc, 230, y, d.departs - epoch, d.departs, ink);
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        // More departures above or below the four.
        if (first > 0) {
            dc.fillPolygon([[CX - 6, 58], [CX + 6, 58], [CX, 53]]);
        }
        if (first + DEPARTURE_ROWS < list.size()) {
            dc.fillPolygon([[CX - 6, 210], [CX + 6, 210], [CX, 215]]);
        }
        dc.drawText(CX, 229, Graphics.FONT_XTINY, "get off · " + clockAt(ride.current.arrives()), center);
    }

    //! Whole minutes until a departure, right-aligned at x: "now" in its last
    //! minute, and the time of day from 100 minutes on.
    private function drawMinutes(dc as Dc, x as Number, y as Number, seconds as Number, departs as Number, color as Number) as Void {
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
    private function drawChip(dc as Dc, d as Departure, x as Number, y as Number, width as Number, height as Number, font as Graphics.FontType) as Void {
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
    private function drawLine(dc as Dc, d as Departure) as Void {
        var chip = dc.getTextWidthInPixels(d.line, Graphics.FONT_SMALL) + 14;
        chip = chip > 90 ? 90 : chip;
        var direction = d.headsign.length() > 0 ? fit(dc, "to " + d.headsign, Graphics.FONT_XTINY, 188 - chip) : "";
        var left = CX - (chip + 8 + dc.getTextWidthInPixels(direction, Graphics.FONT_XTINY)) / 2;
        drawChip(dc, d, left, 53, chip, 28, Graphics.FONT_SMALL);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + chip + 8, 52, Graphics.FONT_XTINY, direction, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The stops ahead with their times, the walker's own always in the last
    //! row; UP and DOWN scroll the rows above it (NavController.firstStop).
    private function drawStops(dc as Dc, ride as Ride) as Void {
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
            dc.drawText(238, y, Graphics.FONT_TINY, clockAt(d.stopTimes[i]), Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        var seconds = d.arrives() - _c.epochNow();
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 206, Graphics.FONT_XTINY, stops(g.stopsLeft()) + " · " + Format.duration(seconds > 0 ? (seconds + 30) / 60 : 0), center);
        drawByTime(dc, 228);
    }

    //! Between the last stop and the walker's own: where to get off, when,
    //! and how far along the vehicle is.
    private function drawNextStop(dc as Dc, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        drawLine(dc, ride.current);
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 74, 260, 92);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 92, Graphics.FONT_XTINY, "GET OFF AT THE NEXT STOP", center);
        dc.drawText(CX, 122, Graphics.FONT_MEDIUM, fit(dc, ride.exitName(), Graphics.FONT_MEDIUM, 236), center);
        dc.drawText(CX, 149, Graphics.FONT_XTINY, "about " + clockAt(ride.current.arrives()), center);
        var done = 50 + 16 * _c.guidance.stretchDone(_c.epochNow());
        dc.setPenWidth(4);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawLine(50, 190, 210, 190);
        dc.setColor(_accent, Graphics.COLOR_TRANSPARENT);
        dc.drawLine(50, 190, done, 190);
        dc.setPenWidth(1);
        dc.fillCircle(50, 190, 6);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(210, 190, 9);
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(210, 190, 5);
        drawByTime(dc, 218);
    }

    //! GPS says the walker's stop is here.
    private function drawGetOff(dc as Dc, ride as Ride) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 44, 260, 146);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 96, Graphics.FONT_LARGE, "Get off now", center);
        dc.drawText(CX, 140, Graphics.FONT_MEDIUM, fit(dc, ride.exitName(), Graphics.FONT_MEDIUM, 246), center);
        var route = _c.guidance.route as Route;
        var next = _c.guidance.rideIndex + 1;
        var walk = (next < route.rides.size() ? route.rides[next].boardAlong : route.length) - ride.alightAlong;
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 216, Graphics.FONT_XTINY, "then " + Format.distance(walk) + " walk", center);
    }

    //! No fix on the line, as underground: the page follows the times.
    private function drawByTime(dc as Dc, y as Number) as Void {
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
    private function arrivalTime() as String {
        return clockAt(_c.epochNow() + _c.minutesLeft() * 60);
    }

    //! The time of day at epoch (seconds since 1970), in the watch's format.
    private function clockAt(epoch as Number) as String {
        var info = Gregorian.info(new Time.Moment(epoch), Time.FORMAT_SHORT);
        return Format.clockAfter((info.hour as Number) * 60 + (info.min as Number), 0, System.getDeviceSettings().is24Hour);
    }

    private function drawMap(dc as Dc) as Void {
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
        drawScaleBar(dc);
        drawTopLine(dc, offRoute, connected);
        if (_c.gpsSearching()) {
            // After the top line, whose strip would hide the ring.
            drawGpsRing(dc);
        }
        drawPanel(dc, route, offRoute, connected);
        drawToast(dc, TOP_LINE_Y + 14);
        var hint = _c.gpsHint();
        if (hint != null && _c.currentToast() == null) {
            // Under the top line's "No GPS".
            drawBanner(dc, TOP_LINE_Y + 14, hint);
        }
    }

    //! Sets _left, _right, _bottom and _top to the grid box around the
    //! visible map. The window is convex, so its farthest points in each grid
    //! direction are its four corners or the points where its circle faces
    //! east, west, north or south. Averaged over headings the box is about
    //! 70 % of the square around the whole screen, and half when the map faces
    //! a compass point: fewer streets to look up, more of the budget for the
    //! ones that show.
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

    private function drawStreets(dc as Dc) as Void {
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
    private function drawRoute(dc as Dc, route as Route, from as Number, color as Number, width as Number) as Void {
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

    private function drawTrack(dc as Dc) as Void {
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

    //! The free map's track as a line from the first point to the walker.
    //! Its zoom fits the whole track on the screen, so it skips no point.
    private function drawTrackLine(dc as Dc) as Void {
        var xs = _c.track.xs;
        var ys = _c.track.ys;
        // Up to 400 points: as in drawTrack, sx and sy are inlined.
        var cs = _cos * _scale;
        var ss = _sin * _scale;
        var kx = CX - _px * cs + _py * ss;
        var ky = _cy + _px * ss + _py * cs;
        var lastX = CX.toFloat();
        var lastY = _cy.toFloat();
        dc.setColor(_track, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(3);
        for (var i = 0; i < xs.size(); i++) {
            var wx = xs[i];
            var wy = ys[i];
            var tx = wx * cs - wy * ss + kx;
            var ty = ky - wx * ss - wy * cs;
            if (i > 0) {
                dc.drawLine(lastX, lastY, tx, ty);
            }
            lastX = tx;
            lastY = ty;
        }
        if (xs.size() > 0) {
            dc.drawLine(lastX, lastY, CX, _cy);
        }
        dc.setPenWidth(1);
    }

    //! Small rings on the next three turns.
    private function drawTurnMarks(dc as Dc, route as Route) as Void {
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
    private function drawWayBack(dc as Dc) as Void {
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

    private function drawWalker(dc as Dc) as Void {
        var points = [[CX, _cy - 12], [CX + 9, _cy + 9], [CX, _cy + 4], [CX - 9, _cy + 9]];
        // Grey while GPS is lost: the walker may be elsewhere by now.
        dc.setColor(_c.gpsLost() ? _muted : _fg, Graphics.COLOR_TRANSPARENT);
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
    private function drawScaleBar(dc as Dc) as Void {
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
    //! its street below, cut to fit; "Turn back" after a missed turn; red, or
    //! orange without the phone, off the route. The map ahead stays clear.
    private function drawPanel(dc as Dc, route as Route, offRoute as Boolean, connected as Boolean) as Void {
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
                detail = "Back to route: " + Format.distance(_c.guidance.offset);
            } else if (!_c.autoReroute) {
                detail = "Reroute from the phone";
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
            var title = "Turn back";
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
    private function fit(dc as Dc, text as String, font as Graphics.FontType, width as Number) as String {
        if (dc.getTextWidthInPixels(text, font) <= width) {
            return text;
        }
        var n = text.length() - 1;
        while (n > 1 && dc.getTextWidthInPixels((text.substring(0, n) as String) + "…", font) > width) {
            n -= 1;
        }
        return (text.substring(0, n) as String) + "…";
    }

    private function drawToast(dc as Dc, top as Number) as Void {
        var text = _c.currentToast();
        if (text != null) {
            drawBanner(dc, top, text);
        }
    }

    //! Draws text in a toast's box, its top edge at top.
    private function drawBanner(dc as Dc, top as Number, text as String) as Void {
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
    private function drawTopLine(dc as Dc, offRoute as Boolean, connected as Boolean) as Void {
        var text;
        var label = "";
        if (!_c.hasFix) {
            text = "No GPS";
        } else if (_c.gpsLost()) {
            text = "GPS lost";
        } else if (offRoute && !connected) {
            text = "No phone";
        } else {
            text = arrivalTime() + " · " + Format.distance(_c.guidance.remaining());
            label = "ETA ";
        }
        dc.setColor(_bg, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, TOP_HEIGHT);
        drawClock(dc, CLOCK_Y, Graphics.FONT_MEDIUM);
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
        if (_c.recorder.hasSession() && !_c.recorder.isRecording()) {
            dc.setColor(Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(CX + width / 2 + 8, TOP_LINE_Y, 5);
        }
    }

    //! A ring round the screen's edge while GPS searches, as in the watch's
    //! own activities: a quarter of it moves on by an eighth on each tick
    //! (NavController.tick), a turn every 8 seconds.
    private function drawGpsRing(dc as Dc) as Void {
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
    private function drawData(dc as Dc) as Void {
        drawProgress(dc, _c.progress());
        var turn = _c.guidance.upcomingTurn();
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, 56);
        if (turn != null) {
            var label = Format.distance(_c.guidance.distanceToNextTurn()) + "  " + turn.name;
            var width = 22 + 8 + dc.getTextWidthInPixels(label, Graphics.FONT_XTINY);
            var left = CX - width / 2;
            Draw.turnSign(dc, turn, left + 11, 36, 20, Graphics.COLOR_WHITE);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(left + 30, 36, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        var left = _c.guidance.remaining();
        var info = Activity.getActivityInfo();
        var timer = "0:00";
        if (info != null && info.timerTime != null) {
            timer = Format.clock(info.timerTime as Number);
        }
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawLine(14, 134, 246, 134);
        dc.drawLine(CX, 56, CX, 210);
        dc.setPenWidth(1);
        drawField(dc, 80, 60, "ARRIVE", arrivalTime());
        drawField(dc, 180, 60, "LEFT km", (left / 1000.0f).format(left < 9995.0f ? "%.2f" : "%.1f"));
        drawField(dc, 80, 138, "LEFT min", _c.minutesLeft().format("%d"));
        drawField(dc, 180, 138, "TIMER", timer);
        drawClock(dc, 228, Graphics.FONT_MEDIUM);
    }

    //! A free ride or walk: the recording's numbers, a map of the track,
    //! Explore and Nearby, one page at a time (docs/navigation.md, "Free
    //! ride"). The top strip names it, or says it is paused, or that GPS is
    //! stuck.
    private function drawFree(dc as Dc) as Void {
        var page = _c.freePage;
        if (page == FreePage.MAP) {
            drawFreeMap(dc);
        } else if (page == FreePage.EXPLORE) {
            drawExplore(dc);
        } else if (page == FreePage.NEARBY) {
            drawNearby(dc);
        } else {
            drawFreeNumbers(dc);
        }
    }

    //! The street the phone named, else that its GPS stands in, else what this is.
    private function freeTitle() as String {
        if (!_c.freeStreet.equals("")) {
            return _c.freeStreet;
        }
        return _c.fromPhone ? "Phone GPS" : Format.capital("free " + _c.activityWord());
    }

    //! The free ride's map: the track walked so far as a line, the start
    //! with a dashed line back to it and its distance below, heading-up and
    //! zoomed by itself to fit them, as UP and DOWN switch pages.
    private function drawFreeMap(dc as Dc) as Void {
        var start = _c.startPoint();
        _cy = FREE_MAP_CY;
        _px = _c.x;
        _py = _c.y;
        _cos = Math.cos(_c.heading).toFloat();
        _sin = Math.sin(_c.heading).toFloat();
        _scale = freeScale(start);
        setVisibleBox();
        if (_c.hasFix) {
            drawTrackLine(dc);
            if (start != null) {
                var tx = sx(start[0], start[1]);
                var ty = sy(start[0], start[1]);
                dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
                dc.setPenWidth(2);
                Draw.dashedLine(dc, CX.toFloat(), _cy.toFloat(), tx, ty, 5);
                dc.setPenWidth(1);
                dc.fillCircle(tx, ty, 4);
                Draw.flag(dc, tx.toNumber() + 6, ty.toNumber() - 12, 18, _fg);
            }
        }
        drawWalker(dc);
        if (_c.gpsSearching()) {
            drawGpsRing(dc);
        }
        drawFreeStrip(dc, freeTitle());
        var back = _c.wayBack();
        if (back != null) {
            dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, FREE_MAP_TEXT_Y, Graphics.FONT_XTINY, Format.distance(back[0]) + " to start",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        drawClock(dc, 228, Graphics.FONT_MEDIUM);
        drawToast(dc, 24);
    }

    //! Pixels per metre that keep the track and the start within
    //! FREE_MAP_RADIUS of the walker whichever way the map turns, so the
    //! zoom does not change as the walker turns; at most FREE_MAP_MAX_SCALE.
    private function freeScale(start as Array<Float>?) as Float {
        var far = 0.0f;
        if (start != null) {
            far = (start[0] - _px) * (start[0] - _px) + (start[1] - _py) * (start[1] - _py);
        }
        // Up to 400 points: as in drawTrack, nothing but arithmetic.
        var xs = _c.track.xs;
        var ys = _c.track.ys;
        var px = _px;
        var py = _py;
        for (var i = 0; i < xs.size(); i++) {
            var dx = xs[i] - px;
            var dy = ys[i] - py;
            var d = dx * dx + dy * dy;
            if (d > far) {
                far = d;
            }
        }
        var metres = Math.sqrt(far).toFloat();
        var fit = metres > 1.0f ? FREE_MAP_RADIUS / metres : FREE_MAP_MAX_SCALE;
        return fit < FREE_MAP_MAX_SCALE ? fit : FREE_MAP_MAX_SCALE;
    }

    //! The free ride's numbers: the time of day and the speed now, or on a
    //! walk the pace, large; below them small the timer, the distance, and
    //! for a ride the average speed, for a walk the climb.
    private function drawFreeNumbers(dc as Dc) as Void {
        var ride = _c.recorder.isRide();
        var info = Activity.getActivityInfo();
        var timer = "0:00";
        var distance = "0.00";
        var speed = null as Float?;
        var fourth = "--";
        if (info != null) {
            if (info.timerTime != null) {
                timer = Format.clock(info.timerTime as Number);
            }
            var metres = _c.recordedMetres();
            if (metres != null) {
                distance = (metres / 1000.0f).format(metres < 9995.0f ? "%.2f" : "%.1f");
            }
            if (_c.hasFix && !_c.gpsLost()) {
                speed = _c.currentSpeed();
            }
            if (ride) {
                fourth = Format.speed(_c.averageSpeed());
            } else if (info.totalAscent != null) {
                fourth = (info.totalAscent as Number).format("%d");
            }
        }
        drawFreeStrip(dc, freeTitle());
        drawClock(dc, FREE_CLOCK_Y, Graphics.FONT_NUMBER_HOT);
        // The unit beside it tells a pace from the time of day.
        var now = ride ? Format.speed(speed) : Format.pace(speed);
        var unit = ride ? "km/h" : "/km";
        var wide = dc.getTextWidthInPixels(now, Graphics.FONT_NUMBER_HOT);
        var left = CX - (wide + 6 + dc.getTextWidthInPixels(unit, Graphics.FONT_XTINY)) / 2;
        dc.drawText(left, FREE_SPEED_Y, Graphics.FONT_NUMBER_HOT, now, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + wide + 6, FREE_SPEED_Y + 12, Graphics.FONT_XTINY, unit, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setPenWidth(2);
        dc.drawLine(30, FREE_ROW_Y, 230, FREE_ROW_Y);
        dc.setPenWidth(1);
        drawSmallField(dc, 76, "TIMER", timer);
        drawSmallField(dc, 141, "km", distance);
        drawSmallField(dc, 193, ride ? "AVG" : "CLIMB m", fourth);
        if (_c.gpsSearching()) {
            drawGpsRing(dc);
        }
        // Over the title, which it hides for a few seconds.
        drawToast(dc, 24);
    }

    //! A small number in the row below FREE_ROW_Y, with its label above it.
    private function drawSmallField(dc as Dc, x as Number, label as String, value as String) as Void {
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, FREE_ROW_Y + 14, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, FREE_ROW_Y + 35, Graphics.FONT_TINY, value, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The free ride's top strip: title, or that the recording is paused,
    //! or that GPS is stuck.
    private function drawFreeStrip(dc as Dc, title as String) as Void {
        dc.setColor(COLOR_PANEL, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, 56);
        var hint = _c.gpsHint();
        if (hint != null) {
            title = hint;
        } else if (!_c.recorder.isRecording()) {
            title = Format.capital(_c.activityWord()) + " paused";
        }
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 36, Graphics.FONT_XTINY, fit(dc, title, Graphics.FONT_XTINY, 180), Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! The free ride's Nearby page: the nearest drinking water, toilets,
    //! bike shop and café the phone found, nearest first, each with its
    //! distance and an arrow turned with the heading.
    private function drawNearby(dc as Dc) as Void {
        drawFreeStrip(dc, "Nearby");
        var places = _c.nearbyPlaces();
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        if (places.size() == 0) {
            dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 130, Graphics.FONT_TINY, PhoneLink.isConnected() ? "Waiting for the phone" : "No phone", center);
        }
        var left = Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER;
        var right = Graphics.TEXT_JUSTIFY_RIGHT | Graphics.TEXT_JUSTIFY_VCENTER;
        for (var i = 0; i < places.size(); i++) {
            var place = places[i];
            var y = 82 + i * 36;
            Draw.pointer(dc, 38, y, 10, place[3] as Float, _c.gpsLost() ? _muted : _fg);
            dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
            dc.drawText(56, y, Graphics.FONT_TINY, Format.nearbyKind(place[0] as Number), left);
            dc.drawText(230, y, Graphics.FONT_TINY, Format.distance(place[2] as Float), right);
        }
        drawClock(dc, 228, Graphics.FONT_MEDIUM);
        if (_c.gpsSearching()) {
            drawGpsRing(dc);
        }
        drawToast(dc, 24);
    }

    //! The free ride's Explore page: an arrow to where the recording began
    //! with its distance and the time back at the pace so far, and the wind
    //! from the watch's weather, both turned with the heading; in the two
    //! hours before sunset the sunset instead of the wind
    //! (docs/navigation.md, "Free ride").
    private function drawExplore(dc as Dc) as Void {
        drawFreeStrip(dc, _c.freeArea.equals("") ? "Explore" : _c.freeArea);
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawLine(CX, 56, CX, 186);
        dc.setPenWidth(1);
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var back = _c.wayBack();
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(80, 70, Graphics.FONT_XTINY, "TO START", center);
        if (back != null) {
            Draw.pointer(dc, 80, 106, 20, back[1], _c.gpsLost() ? _muted : _fg);
        }
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(80, 146, Graphics.FONT_SMALL, back != null ? Format.distance(back[0]) : "--", center);
        var minutes = _c.minutesBack();
        if (minutes != null) {
            dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
            dc.drawText(80, 172, Graphics.FONT_XTINY, Format.duration(minutes), center);
        }
        var sunset = _c.sunset();
        var left = sunset != null ? sunset - _c.epochNow() : -1;
        if (sunset != null && left > 0 && left <= SUNSET_AHEAD_SECONDS) {
            drawSunset(dc, sunset, left);
        } else {
            drawWind(dc);
        }
        drawClock(dc, 228, Graphics.FONT_MEDIUM);
        if (_c.gpsSearching()) {
            drawGpsRing(dc);
        }
        drawToast(dc, 24);
    }

    //! Explore's right half before sunset: its time, and how long until it.
    private function drawSunset(dc as Dc, sunset as Number, left as Number) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(180, 70, Graphics.FONT_XTINY, "SUNSET", center);
        dc.setColor(_warn, Graphics.COLOR_TRANSPARENT);
        dc.drawText(180, 108, Graphics.FONT_MEDIUM, clockAt(sunset), center);
        var minutes = (left + 59) / 60;
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(180, 146, Graphics.FONT_XTINY,
            "in " + (minutes < 60 ? minutes.format("%d") + " min" : (minutes / 60).format("%d") + ":" + (minutes % 60).format("%02d")), center);
    }

    //! Explore's right half: the wind, as an arrow where the air goes and
    //! its speed.
    private function drawWind(dc as Dc) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var wind = _c.wind();
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(180, 70, Graphics.FONT_XTINY, wind != null ? Format.windSide(wind[1]) : "WIND", center);
        if (wind != null && wind[0] >= 0.5f) {
            // The arrow shows where the air goes, so from ahead it points at the rider.
            Draw.pointer(dc, 180, 106, 20, wind[1] + Math.PI.toFloat(), _accent);
        }
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(180, 146, Graphics.FONT_SMALL, wind != null ? (wind[0] * 3.6f + 0.5f).toNumber().format("%d") + " km/h" : "--", center);
    }

    //! The part of the walk done, as an arc round the screen's edge below
    //! the turn strip: from the strip's right end clockwise round to its
    //! left end, in bright green over a dim track (dark green on white).
    private function drawProgress(dc as Dc, done as Float) as Void {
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

    private function drawField(dc as Dc, x as Number, top as Number, label as String, value as String) as Void {
        dc.setColor(_muted, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(_fg, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 42, Graphics.FONT_NUMBER_MILD, value, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
