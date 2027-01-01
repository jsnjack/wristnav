import Toybox.Application;
import Toybox.Lang;
import Toybox.Test;

//! The phone gets every line once and in order, in parts of a message each.
(:test)
function logBookGivesEachLineOnceInOrder(logger as Logger) as Boolean {
    var book = new LogBook();
    for (var i = 0; i < 100; i++) {
        book.add(1800000000 + i, "alive: " + i + " gps, accuracy 4/4, 60 fixes 22 redrew, 25 frames");
    }
    var next = 0;
    var parts = 0;
    var text = book.part();
    while (text != null) {
        Test.assert(text.length() <= 2600);
        var left = text as String?;
        while (left != null) {
            Test.assertEqual(left.find((1800000000 + next) + " alive: " + next + " gps") as Number, 0);
            next++;
            var end = left.find("\n");
            left = end != null ? left.substring(end + 1, left.length()) : null;
        }
        book.sent();
        parts++;
        text = book.part();
    }
    logger.debug(parts + " parts");
    Test.assertEqual(next, 100);
    return parts > 1 && book.size() == 0;
}

//! A part that failed goes again, with what came since.
(:test)
function logBookKeepsAPartThatFailed(logger as Logger) as Boolean {
    var book = new LogBook();
    book.add(1, "one");
    Test.assertEqual(book.part() as String, "1 one");
    book.add(2, "two");
    Test.assertEqual(book.part() as String, "1 one\n2 two");
    book.add(3, "three");
    book.sent();
    return (book.part() as String).equals("3 three");
}

//! A full book drops its oldest lines and says how many.
(:test)
function logBookDropsTheOldestWhenFull(logger as Logger) as Boolean {
    var book = new LogBook();
    var chars = 0;
    for (var i = 0; i < 1000; i++) {
        book.add(1800000000 + i, "a line of about sixty characters, as most lines of the log are");
    }
    var lines = book.lines();
    for (var i = 0; i < lines.size(); i++) {
        chars += lines[i].length() + 1;
    }
    logger.debug(lines.size() + " lines, " + chars + " characters");
    Test.assert(chars <= 24000 && chars > 15000);
    Test.assert(lines[0].find("older lines went") != null);
    return lines[lines.size() - 1].find("1800000999") != null;
}

//! What the phone did not get survives the app closing, and goes first.
(:test)
function controllerKeepsTheLogForTheNextTrip(logger as Logger) as Boolean {
    var before = Log.book;
    Log.book = new LogBook();
    Log.book.add(1, "earlier");
    var c = new NavController();
    c.storeLog();
    Log.book = new LogBook();
    Log.book.add(2, "app: start");
    c.loadLog();
    var text = Log.book.part() as String;
    c.loadLog();
    var size = Log.book.size();
    Log.book = before;
    Test.assertEqual(text, "1 earlier\n2 app: start");
    Test.assertEqual(size, 2);
    return Application.Storage.getValue("log") == null;
}

//! The log waits for the phone only in reach, and not after a failure.
(:test)
function controllerStopsSendingTheLogAfterAFailure(logger as Logger) as Boolean {
    var before = Log.book;
    Log.book = new LogBook();
    Log.book.add(1, "one");
    var c = new NavController();
    c.phoneOverride = false;
    Test.assert(!c.logWaits());
    c.phoneOverride = true;
    var waits = c.logWaits();
    c.onLogSent(false);
    var after = c.logWaits();
    var size = Log.book.size();
    Log.book = before;
    Test.assert(waits && !after);
    return size == 1;
}
