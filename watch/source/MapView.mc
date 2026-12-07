import Toybox.Activity;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.WatchUi;

//! The street view and the data page (docs/prototypes.html).
class MapView extends WatchUi.View {
    const CX = 130;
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

    //! Everything this many pixels from the walker can be on screen: the
    //! farthest corner is 225 px away, plus room for wide lines.
    const REACH_PX = 260.0f;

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
            hint = "START: save " + _c.activityWord();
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
        var reach = REACH_PX / _scale;
        _left = _px - reach;
        _right = _px + reach;
        _bottom = _py - reach;
        _top = _py + reach;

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
        var bytes = set.bytes;
        // Paths and minor streets first, so main roads draw on top.
        for (var pass = 0; pass < 2; pass++) {
            for (var i = 0; i < set.size(); i++) {
                var kind = set.kinds[i];
                if ((pass == 0) == (kind == StreetKind.MAIN)) {
                    continue;
                }
                if (set.maxX[i] < _left || set.minX[i] > _right || set.maxY[i] < _bottom || set.minY[i] > _top) {
                    continue;
                }
                var width;
                if (kind == StreetKind.MAIN) {
                    dc.setColor(COLOR_MAIN, Graphics.COLOR_TRANSPARENT);
                    width = widthFor(12.0f, 3);
                } else if (kind == StreetKind.MINOR) {
                    dc.setColor(COLOR_MINOR, Graphics.COLOR_TRANSPARENT);
                    width = widthFor(8.0f, 2);
                } else {
                    dc.setColor(COLOR_MINOR, Graphics.COLOR_TRANSPARENT);
                    width = widthFor(2.5f, 1);
                }
                dc.setPenWidth(width);
                var start = set.starts[i];
                var stop = start + set.counts[i] * 4;
                // A street partly on screen draws only its segments there.
                var placed = false;
                var lastX = 0.0f;
                var lastY = 0.0f;
                var ax = 0.0f;
                var ay = 0.0f;
                for (var o = start; o < stop; o += 4) {
                    var gx = (bytes[o] << 8) | bytes[o + 1];
                    if (gx >= 32768) { gx -= 65536; }
                    var gy = (bytes[o + 2] << 8) | bytes[o + 3];
                    if (gy >= 32768) { gy -= 65536; }
                    var wx = gx.toFloat();
                    var wy = gy.toFloat();
                    if (o > start && !Geo.outside(ax, ay, wx, wy, _left, _bottom, _right, _top)) {
                        if (!placed) {
                            lastX = sx(ax, ay);
                            lastY = sy(ax, ay);
                        }
                        var nx = sx(wx, wy);
                        var ny = sy(wx, wy);
                        dc.drawLine(lastX, lastY, nx, ny);
                        if (width > 3 && o + 4 < stop) {
                            dc.fillCircle(nx, ny, width / 2);
                        }
                        lastX = nx;
                        lastY = ny;
                        placed = true;
                    } else {
                        placed = false;
                    }
                    ax = wx;
                    ay = wy;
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
        var ax = g.nearestX;
        var ay = g.nearestY;
        var lastX = sx(ax, ay);
        var lastY = sy(ax, ay);
        var placed = true;
        for (var i = from + 1; i < xs.size(); i++) {
            var bx = xs[i];
            var by = ys[i];
            if (Geo.outside(ax, ay, bx, by, _left, _bottom, _right, _top)) {
                placed = false;
            } else {
                if (!placed) {
                    lastX = sx(ax, ay);
                    lastY = sy(ax, ay);
                }
                var nx = sx(bx, by);
                var ny = sy(bx, by);
                dc.drawLine(lastX, lastY, nx, ny);
                if (width > 3) {
                    dc.fillCircle(nx, ny, width / 2);
                }
                lastX = nx;
                lastY = ny;
                placed = true;
            }
            ax = bx;
            ay = by;
        }
        dc.setPenWidth(1);
    }

    private function drawTrack(dc as Dc) as Void {
        var xs = _c.track.xs;
        var ys = _c.track.ys;
        dc.setColor(COLOR_TRACK, Graphics.COLOR_TRANSPARENT);
        for (var i = 0; i < xs.size(); i++) {
            var wx = xs[i];
            var wy = ys[i];
            if (wx < _left || wx > _right || wy < _bottom || wy > _top) {
                continue;
            }
            dc.fillRectangle(sx(wx, wy) - 1, sy(wx, wy) - 1, 3, 3);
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
        var groupWidth = 34 + 8 + dc.getTextWidthInPixels(distance, font);
        var left = CX - groupWidth / 2;
        Draw.turnArrow(dc, turn.code, left + 17, 36, 30, Graphics.COLOR_WHITE);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + 42, 36, font, distance, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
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
            Draw.turnArrow(dc, turn.code, left + 11, 36, 20, Graphics.COLOR_WHITE);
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
