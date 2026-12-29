import Toybox.Graphics;
import Toybox.Lang;

//! The buttons on the screen (docs/navigation.md, "Buttons"): the one the
//! walker probably needs now lights up beside its place with a word
//! (NavController.suggestion), and holding UP names them all for a few seconds.
module Buttons {
    //! The buttons' places in NavController.buttonNames.
    enum {
        UP = 0,
        DOWN = 1,
        START = 2,
        BACK = 3
    }

    //! Where the names begin (UP, DOWN) or end, and their middle.
    const NAME_X = [10, 26, 224, 234] as Array<Number>;
    const NAME_Y = [130, 190, 50, 190] as Array<Number>;
    //! On a list the lower two stand under its last row.
    const LIST_X = 34;
    const LIST_Y = 212;
    //! A lit button ends here, by the edge.
    const LIT_RIGHT = 247;

    //! Draws the names of the buttons (UP, DOWN, START, BACK; null where one
    //! does nothing), but not the lit one's; list is true on a page with rows
    //! down to its lower edge.
    function draw(dc as Graphics.Dc, names as Array<String?>, lit as Number, list as Boolean, ink as Number, back as Number) as Void {
        for (var i = 0; i < names.size(); i++) {
            var name = names[i];
            if (name == null || i == lit) {
                continue;
            }
            var under = list && i % 2 == 1;
            var x = under ? (i == DOWN ? LIST_X : 260 - LIST_X) : NAME_X[i];
            var y = under ? LIST_Y : NAME_Y[i];
            var width = dc.getTextWidthInPixels(name, Graphics.FONT_XTINY) + 6;
            var left = i < START ? x : x - width;
            dc.setColor(back, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(left, y - 11, width, 22);
            dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
            dc.drawText(left + 3, y, Graphics.FONT_XTINY, name, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    //! A lit button beside its place, its middle at y: the word, then a
    //! vehicle or a way for BACK, a triangle to resume, three lines for the menu.
    function light(dc as Graphics.Dc, button as Number, word as String, y as Number, fill as Number, back as Number) as Void {
        var width = dc.getTextWidthInPixels(word, Graphics.FONT_XTINY) + 34;
        var left = LIT_RIGHT - width;
        pill(dc, left, y, width, fill, back);
        dc.setColor(back, Graphics.COLOR_TRANSPARENT);
        dc.drawText(left + 9, y, Graphics.FONT_XTINY, word, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        var x = LIT_RIGHT - 14;
        if (button == BACK) {
            Draw.vehicle(dc, x, y + 1, 15, back);
        } else if (word.equals("Resume")) {
            dc.fillPolygon([[x - 4, y - 6], [x + 5, y], [x - 4, y + 6]]);
        } else {
            for (var i = -1; i <= 1; i++) {
                dc.fillRectangle(x - 5, y + i * 4 - 1, 11, 2);
            }
        }
    }

    //! START lit on a page without room beside it, so named: in the middle
    //! at y, on ground, over what stood there.
    function lightNamed(dc as Graphics.Dc, word as String, y as Number, fill as Number, ink as Number, ground as Number) as Void {
        var text = "START: " + word;
        var width = dc.getTextWidthInPixels(text, Graphics.FONT_XTINY) + 20;
        dc.setColor(ground, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(30, y - 13, 200, 27);
        pill(dc, 130 - width / 2, y, width, fill, ground);
        dc.setColor(ink, Graphics.COLOR_TRANSPARENT);
        dc.drawText(130, y, Graphics.FONT_XTINY, text, Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    //! A rim keeps it apart from what lies under it.
    function pill(dc as Graphics.Dc, left as Number, y as Number, width as Number, fill as Number, back as Number) as Void {
        dc.setColor(back, Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(left - 2, y - 13, width + 4, 26, 13);
        dc.setColor(fill, Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(left, y - 11, width, 22, 11);
    }
}
