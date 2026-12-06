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

    //! Draws the arrow for a TurnCode centred on (cx, cy), size pixels high.
    function turnArrow(dc as Dc, code as Number, cx as Number, cy as Number, size as Number, color as Number) as Void {
        if (code == TurnCode.ARRIVE) {
            flag(dc, cx, cy, size, color);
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
        var dx = xs[n - 1] - xs[n - 2];
        var dy = ys[n - 1] - ys[n - 2];
        var len = Math.sqrt(dx * dx + dy * dy).toFloat();
        var ux = dx / len;
        var uy = dy / len;
        var headLength = size * 0.32f;
        var headWidth = size * 0.27f;
        var bx = xs[n - 1] - ux * headLength;
        var by = ys[n - 1] - uy * headLength;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        var pen = (size * 0.15f).toNumber();
        dc.setPenWidth(pen < 3 ? 3 : pen);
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

    //! The phone icon, crossed out when the phone is not connected.
    function phone(dc as Dc, cx as Number, cy as Number, connected as Boolean) as Void {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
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
