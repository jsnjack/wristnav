import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Test;

//! Text on a line's colour takes the ink with the higher contrast on the
//! colour the watch shows, and the panel's white reads on its green.
(:test)
function drawPicksTheInkThatReadsBest(logger as Logger) as Boolean {
    // Amsterdam's metro 52: white on it has a contrast of only 2.6.
    Test.assertEqual(Draw.snap(0x00ADEF), 0x00AAFF);
    Test.assertEqual(Draw.inkOn(0x00ADEF), Graphics.COLOR_BLACK);
    Test.assertEqual(Draw.inkOn(0xF46717), Graphics.COLOR_BLACK);
    Test.assertEqual(Draw.inkOn(0xFFDD00), Graphics.COLOR_BLACK);
    Test.assertEqual(Draw.inkOn(0x0067B1), Graphics.COLOR_WHITE);
    Test.assertEqual(Draw.inkOn(0xAA0000), Graphics.COLOR_WHITE);
    Test.assert(Draw.contrast(0x005500, 0xFFFFFF) > 9.0f);
    return Fixtures.near(Draw.contrast(0x000000, 0xFFFFFF), 21.0f, 0.01f);
}

//! The route stands out from the background and from the main streets, which
//! are white on dark and black on light.
(:test)
function drawTheRouteStandsOutFromTheStreets(logger as Logger) as Boolean {
    var routes = [Draw.ROUTE_ON_DARK, Draw.ROUTE_ON_LIGHT];
    for (var i = 0; i < routes.size(); i++) {
        Test.assert(Draw.contrast(routes[i], Graphics.COLOR_BLACK) >= 3.0f);
        Test.assert(Draw.contrast(routes[i], Graphics.COLOR_WHITE) >= 3.0f);
    }
    return true;
}
