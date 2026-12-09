import Toybox.Activity;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.WatchUi;

//! The street view and the data page (docs/prototypes.html).
class MapView extends WatchUi.View {
    const CX = 130;
    //! The middle of the round screen, which is 260 px across.
    const SCREEN_CY = 130;
    //! Where the walker sits: low on the screen to show more ahead, or in
    //! the middle while off the route so the streets behind show too.
    const CY_ON_ROUTE = 184;
    const CY_OFF_ROUTE = 140;
    const BANNER_HEIGHT = 74;
    const STRIP_TOP = 211;

    const COLOR_GUIDE = 0x00AA55;
    const COLOR_OFF_ROUTE = 0xAA0000;
    const COLOR_NO_PHONE = 0xFFAA00;
    const COLOR_ROUTE = 0xFF00FF;
    const COLOR_TRACK = 0x00AAFF;
    const COLOR_MAIN = 0xAAAAAA;
    const COLOR_MINOR = 0x555555;
    const COLOR_OLD_ROUTE = 0xAAAAAA;
    //! The "then" sign: smaller than the next turn's and set off by a bar.
    const COLOR_THEN = 0xFFFFFF;
    const THEN_WIDTH = 33;

    //! The visible map is the round screen between the banner and the bottom
    //! strip. Widened by half the widest pen (main streets at the closest
    //! zoom, 19 px), it is a circle of WINDOW_RADIUS px cut by the lines
    //! WINDOW_TOP and WINDOW_BOTTOM, which it crosses CHORD_TOP and
    //! CHORD_BOTTOM px either side of the middle.
    const WINDOW_RADIUS = 140.0f;
    const WINDOW_TOP = 64.0f;
    const WINDOW_BOTTOM = 221.0f;
    const CHORD_TOP = 123.5f;
    const CHORD_BOTTOM = 106.4f;
    //! The most street drawing one frame may do, in points plus one per
    //! street (Streets.overlapping): the watchdog stops the app after 120,000
    //! bytecodes in one call (docs/streets.md).
    const STREET_BUDGET = 1000;
    //! drawRoute skips ahead along a route lying farther than this beyond
    //! the screen; a skip costs about as much as checking five points.
    const SKIP_METRES = 100.0f;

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

    function initialize(controller as NavController) {
        View.initialize();
        _c = controller;
    }

    function onUpdate(dc as Dc) as Void {
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        if (_c.guidance.route == null) {
            drawWaiting(dc);
        } else if (_c.showsArrival()) {
            drawArrived(dc);
        } else if (_c.showData) {
            drawData(dc);
        } else {
            drawMap(dc);
        }
    }

    private function drawWaiting(dc as Dc) as Void {
        // The version shows which release is installed: the phone warns when its own differs.
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 32, Graphics.FONT_XTINY, _c.version(), Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 52, Graphics.FONT_SMALL, "Wristnav", Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(CX, 100, Graphics.FONT_XTINY, "Send a route", Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(CX, 122, Graphics.FONT_XTINY, "from the phone", Graphics.TEXT_JUSTIFY_CENTER);
        var connected = _c.isPhoneConnected();
        dc.setColor(connected ? Graphics.COLOR_GREEN : COLOR_NO_PHONE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 166, Graphics.FONT_XTINY, connected ? "Phone connected" : "Phone not connected",
            Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 192, Graphics.FONT_XTINY, _c.gpsReady ? "GPS ready" : "Waiting for GPS",
            Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(COLOR_GUIDE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 222, Graphics.FONT_XTINY, "BACK: exit", Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        drawToast(dc, 20);
    }

    //! The arrival page: the destination, the recording and how to save it.
    private function drawArrived(dc as Dc) as Void {
        var route = _c.guidance.route as Route;
        Draw.flag(dc, CX + 8, 78, 50, Graphics.COLOR_WHITE);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 140, Graphics.FONT_MEDIUM, "Arrived", Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        dc.drawText(CX, 170, Graphics.FONT_XTINY, route.destination, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        var hint = "BACK: map";
        if (_c.recorder.hasSession()) {
            hint = "START: keep or discard";
            var info = Activity.getActivityInfo();
            if (info != null && info.elapsedDistance != null && info.timerTime != null) {
                var walked = ((info.elapsedDistance as Float) / 1000.0f).format("%.2f") + " km · "
                    + Format.clock(info.timerTime as Number);
                dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
                dc.drawText(CX, 194, Graphics.FONT_XTINY, walked, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
            }
        }
        dc.setColor(COLOR_GUIDE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 222, Graphics.FONT_XTINY, hint, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        drawToast(dc, 20);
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
            drawRoute(dc, route, guidance.segment, COLOR_OLD_ROUTE, 3);
        } else {
            drawRoute(dc, route, guidance.segment, COLOR_ROUTE, widthFor(10.0f, 5));
        }
        drawTrack(dc);
        drawTurnMarks(dc, route);
        var end = route.xs.size() - 1;
        Draw.flag(dc, sx(route.xs[end], route.ys[end]).toNumber(), (sy(route.xs[end], route.ys[end]) - 8).toNumber(), 18,
            Graphics.COLOR_WHITE);
        if (offRoute && !connected) {
            drawWayBack(dc);
        }
        drawWalker(dc);
        drawScaleBar(dc);
        drawBanner(dc, route, offRoute, connected);
        drawToast(dc, 80);
        drawBottomStrip(dc, offRoute, connected);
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
                dc.setColor(COLOR_MAIN, Graphics.COLOR_TRANSPARENT);
                width = widthFor(12.0f, 3);
            } else if (g == 1) {
                dc.setColor(COLOR_MINOR, Graphics.COLOR_TRANSPARENT);
                width = widthFor(8.0f, 2);
            } else {
                dc.setColor(COLOR_MINOR, Graphics.COLOR_TRANSPARENT);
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

    //! The route from the walker's segment to the end; only the segments
    //! that can be on screen.
    private function drawRoute(dc as Dc, route as Route, from as Number, color as Number, width as Number) as Void {
        var g = _c.guidance;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(width);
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
        var joints = width > 3;
        var radius = width / 2;
        var ax = g.nearestX;
        var ay = g.nearestY;
        var lastX = ax * cs - ay * ss + kx;
        var lastY = ky - ax * ss - ay * cs;
        var placed = true;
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
                    lastX = ax * cs - ay * ss + kx;
                    lastY = ky - ax * ss - ay * cs;
                }
                var nx = bx * cs - by * ss + kx;
                var ny = ky - bx * ss - by * cs;
                dc.drawLine(lastX, lastY, nx, ny);
                if (joints) {
                    dc.fillCircle(nx, ny, radius);
                }
                lastX = nx;
                lastY = ny;
                placed = true;
            }
            ax = bx;
            ay = by;
            i += 1;
        }
        dc.setPenWidth(1);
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
        dc.setColor(COLOR_TRACK, Graphics.COLOR_TRANSPARENT);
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
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(tx, ty, 5);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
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
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        Draw.dashedLine(dc, CX.toFloat(), _cy.toFloat(), tx, ty, 5);
        dc.setPenWidth(1);
        dc.drawText((CX + tx) / 2 + 9, (_cy + ty) / 2 - 10, Graphics.FONT_XTINY, Format.distance(g.offset),
            Graphics.TEXT_JUSTIFY_LEFT);
    }

    private function drawWalker(dc as Dc) as Void {
        var points = [[CX, _cy - 12], [CX + 9, _cy + 9], [CX, _cy + 4], [CX - 9, _cy + 9]];
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon(points);
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        for (var i = 0; i < 4; i++) {
            var a = points[i];
            var b = points[(i + 1) % 4];
            dc.drawLine(a[0], a[1], b[0], b[1]);
        }
        dc.setPenWidth(1);
    }

    //! A bar of 50, 100 or 200 m in the bottom right corner.
    private function drawScaleBar(dc as Dc) as Void {
        var metres = _scale >= 0.9f ? 50 : (_scale >= 0.45f ? 100 : 200);
        var length = (metres * _scale).toNumber();
        var right = 234;
        var y = 202;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(right - length - 4, y - 20, length + 8, 24);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawLine(right - length, y, right, y);
        dc.drawLine(right - length, y - 4, right - length, y);
        dc.drawLine(right, y - 4, right, y);
        dc.setPenWidth(1);
        dc.drawText(right, y - 21, Graphics.FONT_XTINY, metres.format("%d") + " m", Graphics.TEXT_JUSTIFY_RIGHT);
    }

    private function drawBanner(dc as Dc, route as Route, offRoute as Boolean, connected as Boolean) as Void {
        if (offRoute) {
            var color = _c.rerouting || connected ? COLOR_OFF_ROUTE : COLOR_NO_PHONE;
            var ink = color == COLOR_NO_PHONE ? Graphics.COLOR_BLACK : Graphics.COLOR_WHITE;
            dc.setColor(color, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(0, 0, 260, BANNER_HEIGHT);
            dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
            dc.drawText(CX, 22, Graphics.FONT_SMALL, "OFF ROUTE", Graphics.TEXT_JUSTIFY_CENTER);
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
            dc.drawText(CX, 48, Graphics.FONT_XTINY, detail, Graphics.TEXT_JUSTIFY_CENTER);
            return;
        }
        dc.setColor(COLOR_GUIDE, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, BANNER_HEIGHT);
        var turn = _c.guidance.upcomingTurn();
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        if (turn == null) {
            dc.drawText(CX, 30, Graphics.FONT_SMALL, route.destination, Graphics.TEXT_JUSTIFY_CENTER);
            return;
        }
        if (_c.guidance.missedTurn) {
            // Went past the turn: point back to it until the walker returns
            // or the off-route wait ends.
            var title = "Turn back";
            var titleWidth = 30 + 8 + dc.getTextWidthInPixels(title, Graphics.FONT_SMALL);
            var titleLeft = CX - titleWidth / 2;
            Draw.turnArrow(dc, TurnCode.U_TURN, titleLeft + 15, 34, 26, Graphics.COLOR_WHITE);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(titleLeft + 38, 34, Graphics.FONT_SMALL, title, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
            var back = Format.distance(_c.guidance.offset);
            dc.drawText(CX, 54, Graphics.FONT_XTINY, turn.name.length() > 0 ? back + " to " + turn.name : back,
                Graphics.TEXT_JUSTIFY_CENTER);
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
        Draw.turnSign(dc, turn, left + 17, 36, 30, Graphics.COLOR_WHITE);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + 42, 36, font, distance, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        if (then != null) {
            var barX = left + 42 + textWidth + 7;
            dc.setColor(COLOR_THEN, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(barX, 24, 2, 24);
            Draw.turnSign(dc, then, barX + 16, 36, 20, COLOR_THEN);
        }
        var name = turn.code == TurnCode.ARRIVE ? route.destination : turn.name;
        dc.drawText(CX, 54, Graphics.FONT_XTINY, name, Graphics.TEXT_JUSTIFY_CENTER);
    }

    private function drawToast(dc as Dc, top as Number) as Void {
        var text = _c.currentToast();
        if (text == null) {
            return;
        }
        var width = dc.getTextWidthInPixels(text, Graphics.FONT_XTINY) + 20;
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(CX - width / 2, top, width, 24);
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, top + 12, Graphics.FONT_XTINY, text, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    private function drawBottomStrip(dc as Dc, offRoute as Boolean, connected as Boolean) as Void {
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, STRIP_TOP, 260, 260 - STRIP_TOP);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawLine(24, STRIP_TOP, 236, STRIP_TOP);
        var text;
        if (!_c.hasFix) {
            text = "Waiting for GPS";
        } else if (offRoute && !connected) {
            text = "No phone link";
        } else {
            var left = _c.guidance.remaining();
            text = Format.distance(left) + " · " + Format.travelTime(left, _c.riding);
        }
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(CX, 225, Graphics.FONT_XTINY, text, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        Draw.phone(dc, 118, 246, connected);
        // Recording dot: red while the timer runs, grey otherwise.
        dc.setColor(_c.recorder.isRecording() ? Graphics.COLOR_RED : Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(138, 246, 4);
    }

    private function drawData(dc as Dc) as Void {
        var turn = _c.guidance.upcomingTurn();
        dc.setColor(COLOR_GUIDE, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(0, 0, 260, 56);
        if (turn != null) {
            var label = Format.distance(_c.guidance.distanceToNextTurn()) + "  " + turn.name;
            var width = 22 + 8 + dc.getTextWidthInPixels(label, Graphics.FONT_XTINY);
            var left = CX - width / 2;
            Draw.turnSign(dc, turn, left + 11, 36, 20, Graphics.COLOR_WHITE);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(left + 30, 36, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        var info = Activity.getActivityInfo();
        var timer = "0:00";
        var distance = "0.00";
        var pace = _c.riding ? "--" : "--:--";
        var heartRate = "--";
        if (info != null) {
            if (info.timerTime != null) {
                timer = Format.clock(info.timerTime as Number);
            }
            if (info.elapsedDistance != null) {
                distance = ((info.elapsedDistance as Float) / 1000.0f).format("%.2f");
            }
            pace = _c.riding ? Format.speed(info.currentSpeed) : Format.pace(info.currentSpeed);
            if (info.currentHeartRate != null) {
                heartRate = (info.currentHeartRate as Number).format("%d");
            }
        }
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(2);
        dc.drawLine(6, 150, 254, 150);
        dc.drawLine(CX, 56, CX, 246);
        dc.setPenWidth(1);
        drawField(dc, 80, 70, "TIMER", timer);
        drawField(dc, 180, 70, "DIST km", distance);
        drawField(dc, 80, 160, _c.riding ? "SPEED km/h" : "PACE /km", pace);
        drawField(dc, 180, 160, "HEART RATE", heartRate);
    }

    private function drawField(dc as Dc, x as Number, top as Number, label as String, value as String) as Void {
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top, Graphics.FONT_XTINY, label, Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, top + 46, Graphics.FONT_NUMBER_MILD, value, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
