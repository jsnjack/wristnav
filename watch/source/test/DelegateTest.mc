import Toybox.Lang;
import Toybox.Test;

(:test)
function delegateBackExitsOnlyWithoutARoute(logger as Logger) as Boolean {
    var c = new NavController();
    c.phoneOverride = false;
    var delegate = new NavDelegate(c);
    // Waiting page: BACK is left to the system, which closes the app.
    Test.assert(!delegate.onBack());

    c.onMessage(Fixtures.routeMessage(1, [[0, 0], [0, 200]], [[1, TurnCode.ARRIVE, ""]]));
    Test.assert(delegate.onBack());
    Test.assert(c.showData);
    Test.assert(delegate.onBack());
    Test.assert(!c.showData);

    c.stopNavigation(false);
    Test.assert(!delegate.onBack());
    return true;
}
