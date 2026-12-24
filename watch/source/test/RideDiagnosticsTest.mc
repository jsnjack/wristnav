import Toybox.Application;
import Toybox.Lang;
import Toybox.Position;
import Toybox.Test;

(:test)
function dataPageCoalescesRoutineFixesUntilDrawOrNextSecond(logger as Logger) as Boolean {
    var c = RideReplay.route();
    c.showData = true;
    c.toast = null;
    RideReplay.watchAt(c, 0, 0, Position.QUALITY_GOOD);
    c.beginFrame();
    c.noteFrame(0);
    c.clockShift = 1;
    c.timerShift = 1000;
    Test.assert(c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 1));
    Test.assert(!c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 1));
    c.clockShift = 2;
    c.timerShift = 2000;
    Test.assert(c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 2));
    c.beginFrame();
    c.noteFrame(0);
    return !c.needsTimedDraw(c.epochNow()) && c.needsTimedDraw(c.epochNow() + 1);
}
