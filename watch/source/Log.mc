import Toybox.Lang;
import Toybox.System;

//! The app's log. On the watch the lines go to GARMIN/Apps/LOGS/WRISTNAV.TXT,
//! but only once that file exists (docs/simulator.md); in the simulator they
//! go to its console. Never log a position.
module Log {
    //! Writes one line after the time of day.
    function line(text as String) as Void {
        System.println(clock() + " " + text);
    }

    //! The time of day, as 23:59:59.
    function clock() as String {
        var t = System.getClockTime();
        return t.hour.format("%02d") + ":" + t.min.format("%02d") + ":" + t.sec.format("%02d");
    }
}
