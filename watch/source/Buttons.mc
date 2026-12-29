import Toybox.Graphics;
import Toybox.Lang;

//! What the buttons do on the page that shows: a thin mark at the edge beside
//! each button that works, and for a few seconds their names
//! (NavController.showNames, docs/navigation.md, "Buttons").
module Buttons {
    //! The marks lie just inside the edge: this radius, width in pixels and
    //! half their length in degrees. Garmin's own are three times as wide and
    //! twice as long, too much beside a map.
    const RADIUS = 127;
    const WIDTH = 2;
    const HALF = 5;
    //! Where UP, DOWN, START and BACK sit around the screen, in degrees
    //! counted from the right side against the clock.
    const ANGLES = [180, 210, 30, 330] as Array<Number>;
    //! Where their names begin (UP, DOWN) or end, and their middle.
    const NAME_X = [10, 26, 224, 234] as Array<Number>;
    const NAME_Y = [130, 190, 50, 190] as Array<Number>;
    //! On a list the lower two stand under its last row.
    const LIST_X = 34;
    const LIST_Y = 212;

    //! Draws the marks for the buttons that have a name in names (UP, DOWN,
    //! START, BACK; null where one does nothing), and the names with named;
    //! list is true on a page with rows down to its lower edge.
    function draw(dc as Graphics.Dc, names as Array<String?>, named as Boolean, list as Boolean, ink as Number, back as Number) as Void {
        for (var i = 0; i < ANGLES.size(); i++) {
            var name = names[i];
            if (name == null) {
                continue;
            }
            // A dark rim keeps the mark apart from a ring or a bar under it.
            dc.setPenWidth(WIDTH + 4);
            dc.setColor(back, Graphics.COLOR_TRANSPARENT);
            dc.drawArc(130, 130, RADIUS, Graphics.ARC_COUNTER_CLOCKWISE, ANGLES[i] - HALF - 1, ANGLES[i] + HALF + 1);
            dc.setPenWidth(WIDTH);
            dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
            dc.drawArc(130, 130, RADIUS, Graphics.ARC_COUNTER_CLOCKWISE, ANGLES[i] - HALF, ANGLES[i] + HALF);
            if (named) {
                var width = dc.getTextWidthInPixels(name, Graphics.FONT_XTINY) + 6;
                var under = list && i % 2 == 1;
                var x = under ? (i == 1 ? LIST_X : 260 - LIST_X) : NAME_X[i];
                var y = under ? LIST_Y : NAME_Y[i];
                var left = i < 2 ? x : x - width;
                dc.setColor(back, Graphics.COLOR_TRANSPARENT);
                dc.fillRectangle(left, y - 11, width, 22);
                dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
                dc.drawText(left + 3, y, Graphics.FONT_XTINY, name, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
            }
        }
        dc.setPenWidth(1);
    }
}
