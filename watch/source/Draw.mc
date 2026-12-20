import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;

//! Drawing helpers shared by the watch screens.
module Draw {
    //! Turn arrow shapes as [x, y] points on a square from -1 to 1, for right
    //! turns; left turns are mirrored. The last segment ends in the arrowhead.
    const SHAPE_STRAIGHT = [[0.0f, 0.9f], [0.0f, -0.9f]];
    const SHAPE_SLIGHT = [[-0.25f, 0.9f], [-0.25f, 0.15f], [0.45f, -0.55f]];
    const SHAPE_TURN = [[-0.35f, 0.9f], [-0.35f, -0.15f], [0.75f, -0.15f]];
    const SHAPE_SHARP = [[-0.35f, 0.9f], [-0.35f, -0.55f], [0.5f, 0.3f]];
    const SHAPE_U_TURN = [[0.4f, 0.9f], [0.4f, -0.45f], [-0.4f, -0.45f], [-0.4f, 0.45f]];

    //! Where a roundabout's way out leaves the ring, by TurnCode: degrees
    //! clockwise from straight ahead.
    const RING_EXIT_DEGREES = [0, 45, 90, 135, 180, -135, -90, -45];
    //! A U-turn at a roundabout leaves the ring this far short of the way in,
    //! so its arrow does not cover the way in.
    const RING_U_TURN_GAP = 25;

    //! Draws the sign for a turn centred on (cx, cy), size pixels high: a ring
    //! at a roundabout, otherwise the turn's arrow.
    function turnSign(dc as Dc, turn as Turn, cx as Number, cy as Number, size as Number, color as Number) as Void {
        if (turn.exit >= 0 && turn.code >= 0 && turn.code < RING_EXIT_DEGREES.size()) {
            roundabout(dc, turn.code, turn.clockwise, cx, cy, size, color);
        } else {
            turnArrow(dc, turn.code, cx, cy, size, color);
        }
    }

    //! Draws the arrow for a TurnCode centred on (cx, cy), size pixels high.
    function turnArrow(dc as Dc, code as Number, cx as Number, cy as Number, size as Number, color as Number) as Void {
        if (code == TurnCode.ARRIVE) {
            flag(dc, cx, cy, size, color);
            return;
        }
        if (code == TurnCode.BOARD || code == TurnCode.ALIGHT) {
            vehicle(dc, cx, cy, size, color);
            return;
        }
        var shape = SHAPE_STRAIGHT;
        var mirror = 1.0f;
        if (code == TurnCode.SLIGHT_RIGHT || code == TurnCode.SLIGHT_LEFT) {
            shape = SHAPE_SLIGHT;
        } else if (code == TurnCode.RIGHT || code == TurnCode.LEFT) {
            shape = SHAPE_TURN;
        } else if (code == TurnCode.SHARP_RIGHT || code == TurnCode.SHARP_LEFT) {
            shape = SHAPE_SHARP;
        } else if (code == TurnCode.U_TURN) {
            shape = SHAPE_U_TURN;
        }
        if (code == TurnCode.SLIGHT_LEFT || code == TurnCode.LEFT || code == TurnCode.SHARP_LEFT) {
            mirror = -1.0f;
        }
        var half = size / 2.0f;
        var n = shape.size();
        var xs = new Array<Float>[n];
        var ys = new Array<Float>[n];
        for (var i = 0; i < n; i++) {
            xs[i] = cx + shape[i][0] * mirror * half;
            ys[i] = cy + shape[i][1] * half;
        }
        var pen = (size * 0.15f).toNumber();
        arrow(dc, xs, ys, pen < 3 ? 3 : pen, size * 0.32f, size * 0.27f, color);
    }

    //! A roundabout centred on (cx, cy), size pixels high: a thin ring, and a
    //! thick arrow from below, round the ring the way traffic goes, and out
    //! at the exit's direction for a TurnCode.
    function roundabout(dc as Dc, code as Number, clockwise as Boolean, cx as Number, cy as Number, size as Number, color as Number) as Void {
        var half = size / 2.0f;
        var radius = 0.45f * half;
        // Degrees clockwise from straight ahead; the way in is at 180, below.
        var out = RING_EXIT_DEGREES[code] as Number;
        if (code == TurnCode.U_TURN) {
            out = clockwise ? 180 - RING_U_TURN_GAP : -180 + RING_U_TURN_GAP;
        }
        // Anticlockwise (traffic keeps right) the angle falls from 180,
        // clockwise it rises: a right exit is a quarter round, or three.
        var end = clockwise ? (out <= 180 ? out + 360 : out) : out;
        var sweep = end - 180;
        var steps = (sweep.abs() + 29) / 30;
        if (steps < 1) {
            steps = 1;
        }
        var n = steps + 3;
        var xs = new Array<Float>[n];
        var ys = new Array<Float>[n];
        xs[0] = cx.toFloat();
        ys[0] = cy + 0.95f * half;
        for (var i = 0; i <= steps; i++) {
            var a = Math.toRadians(180 + sweep * i / steps.toFloat());
            xs[i + 1] = cx + radius * Math.sin(a).toFloat();
            ys[i + 1] = cy - radius * Math.cos(a).toFloat();
        }
        var a = Math.toRadians(end);
        xs[n - 1] = cx + 0.95f * half * Math.sin(a).toFloat();
        ys[n - 1] = cy - 0.95f * half * Math.cos(a).toFloat();
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(1);
        dc.drawCircle(cx, cy, radius.toNumber());
        var pen = (size * 0.12f).toNumber();
        arrow(dc, xs, ys, pen < 3 ? 3 : pen, size * 0.2f, size * 0.2f, color);
    }

    //! A thick line through the points, ending in an arrowhead.
    function arrow(dc as Dc, xs as Array<Float>, ys as Array<Float>, pen as Number, headLength as Float, headWidth as Float, color as Number) as Void {
        var n = xs.size();
        var dx = xs[n - 1] - xs[n - 2];
        var dy = ys[n - 1] - ys[n - 2];
        var len = Math.sqrt(dx * dx + dy * dy).toFloat();
        var ux = dx / len;
        var uy = dy / len;
        var bx = xs[n - 1] - ux * headLength;
        var by = ys[n - 1] - uy * headLength;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(pen);
        for (var i = 0; i < n - 1; i++) {
            var ex = i == n - 2 ? bx : xs[i + 1];
            var ey = i == n - 2 ? by : ys[i + 1];
            dc.drawLine(xs[i], ys[i], ex, ey);
            if (i < n - 2) {
                dc.fillCircle(xs[i + 1], ys[i + 1], pen / 2);
            }
        }
        dc.fillPolygon([
            [xs[n - 1], ys[n - 1]],
            [bx - uy * headWidth, by + ux * headWidth],
            [bx + uy * headWidth, by - ux * headWidth]
        ]);
        dc.setPenWidth(1);
    }

    //! A chequered finish flag centred on (cx, cy).
    //! A filled arrow like the walker, centred on (cx, cy) and turned by
    //! angle radians clockwise from straight up: the way back and the wind.
    function pointer(dc as Dc, cx as Number, cy as Number, size as Number, angle as Float, color as Number) as Void {
        var shape = [[0.0f, -1.0f], [0.75f, 0.8f], [0.0f, 0.35f], [-0.75f, 0.8f]];
        var sin = Math.sin(angle).toFloat();
        var cos = Math.cos(angle).toFloat();
        var points = [] as Array<[Numeric, Numeric]>;
        for (var i = 0; i < shape.size(); i++) {
            var x = shape[i][0] * size;
            var y = shape[i][1] * size;
            points.add([cx + x * cos - y * sin, cy + x * sin + y * cos]);
        }
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon(points);
    }

    function flag(dc as Dc, cx as Number, cy as Number, size as Number, color as Number) as Void {
        var x0 = cx - size * 0.35f;
        var top = cy - size * 0.5f;
        var cell = size * 0.18f;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(size / 12 < 2 ? 2 : size / 12);
        dc.drawLine(x0, cy + size * 0.5f, x0, top);
        dc.setPenWidth(1);
        for (var row = 0; row < 3; row++) {
            for (var col = 0; col < 4; col++) {
                if ((row + col) % 2 == 0) {
                    dc.fillRectangle(x0 + col * cell, top + row * cell, cell + 1, cell + 1);
                }
            }
        }
        dc.drawRectangle(x0, top, cell * 4 + 1, cell * 3 + 1);
    }

    //! A tick centred on (cx, cy), size pixels wide: the walk is over.
    function check(dc as Dc, cx as Number, cy as Number, size as Number, color as Number) as Void {
        var pen = size / 6 < 2 ? 2 : size / 6;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(pen);
        dc.drawLine(cx - size / 2, cy, cx - size / 6, cy + size / 3);
        dc.drawLine(cx - size / 6, cy + size / 3, cx + size / 2, cy - size / 3);
        dc.setPenWidth(1);
    }

    //! A bus or tram seen from the front, centred on (cx, cy), size pixels
    //! high: the sign for getting on and off public transport.
    function vehicle(dc as Dc, cx as Number, cy as Number, size as Number, color as Number) as Void {
        var w = (size * 0.72f).toNumber();
        var h = (size * 0.82f).toNumber();
        var left = cx - w / 2;
        var top = cy - size / 2;
        var pen = size / 10 < 2 ? 2 : size / 10;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(pen);
        dc.drawRoundedRectangle(left, top, w, h, size / 6);
        dc.drawLine(left, top + h / 2, left + w, top + h / 2);
        dc.setPenWidth(1);
        dc.fillCircle(left + w / 4 + 1, top + h * 3 / 4, pen / 2 + 1);
        dc.fillCircle(left + w * 3 / 4 - 1, top + h * 3 / 4, pen / 2 + 1);
        dc.fillRectangle(left + pen, top + h, pen * 2, size - h);
        dc.fillRectangle(left + w - pen * 3, top + h, pen * 2, size - h);
    }

    //! The route ahead, the most saturated colour that stands out (a contrast
    //! of at least 3) from both the background and the main streets, black or
    //! white, on the reflective screen. The lighter pink 0xFF55FF on dark has
    //! 2.6 on white streets and 1.1 on the grey ones: it faded into them.
    const ROUTE_ON_DARK = 0xFF00FF;
    const ROUTE_ON_LIGHT = 0xAA00AA;

    //! How bright a channel of the watch's screen is at each of its four
    //! levels (00, 55, AA and FF): the sRGB levels made linear, as WCAG's
    //! contrast formula takes them.
    const LEVELS = [0.0f, 0.0908f, 0.402f, 1.0f];

    //! The nearest of the watch's 64 colours to one given as 0xRRGGBB.
    function snap(color as Number) as Number {
        return level((color >> 16) & 0xFF) * 0x550000 + level((color >> 8) & 0xFF) * 0x5500 + level(color & 0xFF) * 0x55;
    }

    //! The level, 0 to 3, nearest to a channel from 0 to 255.
    function level(channel as Number) as Number {
        return (channel + 42) / 85;
    }

    //! The WCAG contrast between two colours as the watch shows them, 1 to 21.
    function contrast(a as Number, b as Number) as Float {
        var la = luminance(a);
        var lb = luminance(b);
        return la > lb ? (la + 0.05f) / (lb + 0.05f) : (lb + 0.05f) / (la + 0.05f);
    }

    //! How bright a colour is on the watch's screen, from 0 to 1.
    function luminance(color as Number) as Float {
        return LEVELS[level((color >> 16) & 0xFF)] * 0.2126f + LEVELS[level((color >> 8) & 0xFF)] * 0.7152f
            + LEVELS[level(color & 0xFF)] * 0.0722f;
    }

    //! Black or white, whichever reads better on a colour given as 0xRRGGBB.
    function inkOn(color as Number) as Number {
        return contrast(color, Graphics.COLOR_BLACK) >= contrast(color, Graphics.COLOR_WHITE)
            ? Graphics.COLOR_BLACK : Graphics.COLOR_WHITE;
    }

    //! A dashed line from (x0, y0) to (x1, y1).
    function dashedLine(dc as Dc, x0 as Float, y0 as Float, x1 as Float, y1 as Float, dash as Number) as Void {
        var dx = x1 - x0;
        var dy = y1 - y0;
        var len = Math.sqrt(dx * dx + dy * dy).toFloat();
        if (len < 1.0f) {
            return;
        }
        var steps = (len / dash).toNumber();
        for (var i = 0; i < steps; i += 2) {
            var a = i * dash / len;
            var b = (i + 1) * dash / len;
            if (b > 1.0f) {
                b = 1.0f;
            }
            dc.drawLine(x0 + dx * a, y0 + dy * a, x0 + dx * b, y0 + dy * b);
        }
    }

    //! The phone icon in color, crossed out when the phone is not connected.
    function phone(dc as Dc, cx as Number, cy as Number, connected as Boolean, color as Number) as Void {
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(1);
        dc.drawRectangle(cx - 4, cy - 7, 9, 14);
        dc.fillRectangle(cx - 1, cy + 3, 3, 2);
        if (!connected) {
            dc.setColor(Graphics.COLOR_RED, Graphics.COLOR_TRANSPARENT);
            dc.setPenWidth(3);
            dc.drawLine(cx - 7, cy - 9, cx + 7, cy + 8);
            dc.setPenWidth(1);
        }
    }
}
