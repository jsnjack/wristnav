import Toybox.Graphics;
import Toybox.Lang;

//! What the pages draw on. They are laid out for the Forerunner 255's 260
//! pixels; there this is the screen itself and costs nothing. On the
//! Forerunner 265 it is ScaledCanvas, so a page needs no layout of its own.
(:native)
typedef Canvas as Graphics.Dc;
(:scaled)
typedef Canvas as ScaledCanvas;

module Screen {
    (:native)
    function canvas(dc as Graphics.Dc) as Canvas {
        return dc;
    }

    // Kept between frames for its fonts.
    (:scaled)
    var _canvas as ScaledCanvas? = null;

    (:scaled)
    function canvas(dc as Graphics.Dc) as Canvas {
        var kept = _canvas;
        if (kept == null) {
            kept = new ScaledCanvas();
            _canvas = kept;
        }
        kept.drawOn(dc);
        return kept;
    }
}

//! Draws a page laid out for 260 pixels on a screen of 416: every position
//! and size grows by SCALE, and text widths are given back in the page's own
//! pixels. The 265's own fonts are wider than the 255's, so text is in the
//! 255's typeface, which the 265 has in every size. It has only the drawing
//! calls the pages use.
(:scaled)
class ScaledCanvas {
    const SCALE = 1.6f;
    //! By Graphics.FONT_XTINY to FONT_NUMBER_MEDIUM, the size at which text is
    //! SCALE times as wide as the 255's (measured in the simulator); 0 where
    //! no page uses the font.
    const FONT_SIZES = [30, 43, 49, 56, 0, 71, 82] as Array<Number>;
    private var _dc as Graphics.Dc?;
    private var _fonts as Array<Graphics.VectorFont?> = new Array<Graphics.VectorFont?>[7];

    function initialize() {
        for (var i = 0; i < FONT_SIZES.size(); i++) {
            if (FONT_SIZES[i] > 0) {
                _fonts[i] = Graphics.getVectorFont({:face => "RobotoCondensedBold", :size => FONT_SIZES[i]});
            }
        }
    }

    //! Takes the screen for the next frame.
    function drawOn(dc as Graphics.Dc) as Void {
        _dc = dc;
    }

    //! The watch's own font where it has no typeface to scale, and a font from
    //! the app's resources as it is: the 265 has larger ones.
    private function scaled(font as Graphics.FontType) as Graphics.FontType {
        if (font instanceof Number && font >= 0 && font < _fonts.size()) {
            var vector = _fonts[font];
            return vector != null ? vector : font;
        }
        return font;
    }

    function setColor(ink as Graphics.ColorType, back as Graphics.ColorType) as Void {
        (_dc as Graphics.Dc).setColor(ink, back);
    }

    function clear() as Void {
        (_dc as Graphics.Dc).clear();
    }

    function setPenWidth(width as Numeric) as Void {
        (_dc as Graphics.Dc).setPenWidth(pixels(width));
    }

    function drawLine(x0 as Numeric, y0 as Numeric, x1 as Numeric, y1 as Numeric) as Void {
        (_dc as Graphics.Dc).drawLine(x0 * SCALE, y0 * SCALE, x1 * SCALE, y1 * SCALE);
    }

    //! Both edges are rounded, so boxes that touch on the page still touch.
    function fillRectangle(x as Numeric, y as Numeric, width as Numeric, height as Numeric) as Void {
        var left = pixels(x);
        var top = pixels(y);
        (_dc as Graphics.Dc).fillRectangle(left, top, pixels(x + width) - left, pixels(y + height) - top);
    }

    function drawRectangle(x as Numeric, y as Numeric, width as Numeric, height as Numeric) as Void {
        var left = pixels(x);
        var top = pixels(y);
        (_dc as Graphics.Dc).drawRectangle(left, top, pixels(x + width) - left, pixels(y + height) - top);
    }

    function fillRoundedRectangle(x as Numeric, y as Numeric, width as Numeric, height as Numeric, radius as Numeric) as Void {
        var left = pixels(x);
        var top = pixels(y);
        (_dc as Graphics.Dc).fillRoundedRectangle(left, top, pixels(x + width) - left, pixels(y + height) - top, pixels(radius));
    }

    function drawRoundedRectangle(x as Numeric, y as Numeric, width as Numeric, height as Numeric, radius as Numeric) as Void {
        var left = pixels(x);
        var top = pixels(y);
        (_dc as Graphics.Dc).drawRoundedRectangle(left, top, pixels(x + width) - left, pixels(y + height) - top, pixels(radius));
    }

    function fillCircle(x as Numeric, y as Numeric, radius as Numeric) as Void {
        (_dc as Graphics.Dc).fillCircle(x * SCALE, y * SCALE, radius * SCALE);
    }

    function drawCircle(x as Numeric, y as Numeric, radius as Numeric) as Void {
        (_dc as Graphics.Dc).drawCircle(x * SCALE, y * SCALE, radius * SCALE);
    }

    function drawArc(x as Numeric, y as Numeric, radius as Numeric, way as Graphics.ArcDirection, from as Numeric, to as Numeric) as Void {
        (_dc as Graphics.Dc).drawArc(x * SCALE, y * SCALE, radius * SCALE, way, from, to);
    }

    function fillPolygon(points as Array<Graphics.Point2D>) as Void {
        var scaled = new Array<Graphics.Point2D>[points.size()];
        for (var i = 0; i < points.size(); i++) {
            scaled[i] = [points[i][0] * SCALE, points[i][1] * SCALE];
        }
        (_dc as Graphics.Dc).fillPolygon(scaled);
    }

    function drawText(x as Numeric, y as Numeric, font as Graphics.FontType, text as String, justify as Number) as Void {
        (_dc as Graphics.Dc).drawText(x * SCALE, y * SCALE, scaled(font), text, justify);
    }

    function getTextWidthInPixels(text as String, font as Graphics.FontType) as Number {
        return ((_dc as Graphics.Dc).getTextWidthInPixels(text, scaled(font)) / SCALE + 0.99f).toNumber();
    }

    private function pixels(length as Numeric) as Number {
        return (length * SCALE + 0.5f).toNumber();
    }
}
