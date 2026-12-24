import Toybox.Application;
import Toybox.Lang;
import Toybox.Position;
import Toybox.Test;

(:test)
function diagnosticsSplitFreshnessPauseAndTransitAtTheBoundary(logger as Logger) as Boolean {
    var d = new RideDiagnostics(5000, -1, 94.0f, false);
    d.tick(6000);
    d.event(7000, RideDiagnostics.USABLE, false);
    d.source(7000, 17000, false);
    d.event(10000, RideDiagnostics.POOR, false);
    d.source(10000, 20000, false);
    d.event(14000, RideDiagnostics.EMPTY, false);
    d.advance(22000);
    d.tick(22000);
    d.asked(22000);
    d.phoneFix(23000, 21, false);
    d.phoneFix(24000, 2, true);
    d.source(24000, 42000, true);
    d.retry(25000);
    d.event(30000, RideDiagnostics.USABLE, false);
    d.event(31000, RideDiagnostics.USABLE, false);
    d.event(32000, RideDiagnostics.USABLE, true);
    d.source(32000, 42000, false);
    d.phase(33000, RideDiagnostics.PAUSED);
    d.phase(53000, RideDiagnostics.TRANSIT);
    d.phase(73000, RideDiagnostics.ACTIVE);
    d.frame(RideDiagnostics.DATA, 5000, 7);
    d.frame(RideDiagnostics.DATA, 6000, 4);
    d.frame(RideDiagnostics.MAP, 9000, 5);
    d.gauge(90.0f, false);
    var text = d.encode(74000);
    Test.assertEqual(text, d.encode(74000));
    Test.assertEqual(text.find("1,69000,940,900,0,2000,1,13000,13000,1,8000,7000,20000,20000,2000|4,1,1,42000,16000,1,2,21|65000,1,5,5,4000,2,11,7") as Number, 0);
    return text.find("|1,12000,2,13000,17000,19000,2,20000,27000") != null;
}

(:test)
function diagnosticsKeepFirstLongestAndLatestEvenAfterManyOutages(logger as Logger) as Boolean {
    var d = new RideDiagnostics(0, 0, 63.0f, false);
    var t = 0;
    for (var i = 1; i <= 12; i++) {
        t += i == 6 ? 30000 : 15000;
        d.advance(t);
        d.event(t, RideDiagnostics.USABLE, false);
        d.event(t + 1000, RideDiagnostics.USABLE, false);
        d.event(t + 2000, RideDiagnostics.USABLE, true);
        t += 2000;
    }
    d.gauge(64.0f, true);
    d.gauge(59.0f, false);
    var result = d.encode(t);
    Test.assertEqual(d.losses, 12);
    Test.assert(result.find(",630,590,3,0,12,75000,20000,") != null);
    return result.find("|1,10000,1,5000,") != null && result.find("|6,95000,1,20000,") != null
        && result.find("|12,") != null && result.find("|11,") == null;
}

(:test)
function diagnosticsKeepFiveFullTracksAcrossRestart(logger as Logger) as Boolean {
    Application.Storage.deleteValue("summaries");
    var c = new NavController();
    c.phoneOverride = false;
    for (var i = 0; i < 5; i++) {
        c.clockShift += 1000;
        c.startFree(true);
        c.updatePosition(Fixtures.LAT0, Fixtures.LON0, null, 0.0f, 0);
        c.track.clear();
        var epoch = c.epochNow();
        for (var j = 0; j < 400; j++) {
            c.track.add(0.0f, 10.0f * j, epoch + j);
        }
        var info = new Position.Info();
        for (var k = 0; k < 70; k++) {
            info.accuracy = k % 2 == 0 ? Position.QUALITY_NOT_AVAILABLE : Position.QUALITY_LAST_KNOWN;
            c.onPosition(info);
        }
        c.clockShift += 400;
        c.finishWalk(false);
    }
    var next = new NavController();
    next.loadUnsent();
    for (var n = 0; n < 5; n++) {
        var hello = next.helloMessage();
        var sum = hello["sum"] as Dictionary;
        Test.assertEqual((hello["trk"] as String).length(), 2136);
        Test.assertEqual((hello["trkt"] as String).length(), 1068);
        Test.assert((sum["diag"] as String).find("|1,0,70,") != null);
        Test.assert((hello["gps"] as String).length() > 900);
        next.summaryDelivered(sum["end"] as Number);
    }
    return Application.Storage.getValue("summaries") == null;
}

(:test)
function diagnosticsIgnoreTimeBeforeRecordingAndDuringMenus(logger as Logger) as Boolean {
    var d = new RideDiagnostics(60000, 59500, 94.0f, false);
    d.source(60000, 69500, false);
    d.frame(RideDiagnostics.FREE, 60000, 3);
    d.hide(65000);
    d.frame(RideDiagnostics.FREE, 67000, 5);
    d.gauge(-1.0f, false);
    d.gauge(93.7f, false);
    var result = d.encode(68000);
    Test.assertEqual(result.find("1,8000,940,937,4,0,0,0,0,0,0,0,0,0,0|") as Number, 0);
    return result.find(",6000,2,8,5,") != null;
}

(:test)
function diagnosticsSaveARecordingWithNoFixWhenTheAppStops(logger as Logger) as Boolean {
    Application.Storage.deleteValue("summaries");
    var c = new NavController();
    c.startFree(true);
    c.timerShift = 40000;
    c.stop();
    var next = new NavController();
    next.loadUnsent();
    var hello = next.helloMessage();
    Test.assert(!hello.hasKey("trk"));
    var sum = hello["sum"] as Dictionary;
    var text = sum["diag"] as String;
    next.summaryDelivered(sum["end"] as Number);
    return text.find(",-1,0,0,0,0,0,") != null && Application.Storage.getValue("summaries") == null;
}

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
