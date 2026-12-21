import Toybox.Lang;
import Toybox.Math;

//! Text for distances, durations, pace and speed on the watch screens, and
//! the speed that times the rest of a walk or ride.
module Format {
    //! Average speeds for the time left, stops included, in metres per
    //! second, as on the phone (docs/routing.md): 4.5 km/h on foot, which
    //! walks at about 5 between crossings, and 15 km/h on a city bike in
    //! town, which rides at about 25 between traffic lights. The phone sends
    //! the walker's own instead once History has it (the eighth "cfg" value).
    const WALKING_SPEED = 1.25f;
    const RIDING_SPEED = 4.17f;
    //! The time estimate starts as if the walker had already gone this many
    //! seconds at the usual speed; their own average on this walk counts
    //! more and more after that, as much as the usual after ten minutes.
    const PRIOR_SECONDS = 600.0f;

    //! The speed, stops included, to time the rest of a walk or ride with,
    //! in metres per second: the walker's own average over walkedMetres in
    //! seconds of the recording's timer, begun with PRIOR_SECONDS at the
    //! usual speed, the phone's for the route. It stays between half and
    //! twice the usual, so a long stop with the timer running cannot make
    //! the estimate absurd.
    function travelSpeed(usual as Float, walkedMetres as Float, seconds as Float) as Float {
        if (walkedMetres < 0.0f || seconds < 0.0f) {
            return usual;
        }
        var speed = (walkedMetres + usual * PRIOR_SECONDS) / (seconds + PRIOR_SECONDS);
        if (speed < usual / 2.0f) {
            return usual / 2.0f;
        }
        return speed > usual * 2.0f ? usual * 2.0f : speed;
    }

    //! Whole minutes to go the given distance at a speed in metres per second.
    function minutesFor(metres as Float, speed as Float) as Number {
        return (metres / speed / 60.0f + 0.5f).toNumber();
    }

    //! Whole minutes back over metres at the pace so far: covered metres in
    //! timerMs of the timer. Null in the first minute or 100 m, when the
    //! pace says little yet.
    function minutesBack(metres as Float, covered as Float, timerMs as Number) as Number? {
        if (timerMs < 60000 || covered < 100.0f) {
            return null;
        }
        return minutesFor(metres, covered * 1000.0f / timerMs);
    }

    //! True when a way back of minutesBack, set out on at now (seconds since
    //! 1970), ends after a sunset still to come.
    function backAfterSunset(now as Number, minutesBack as Number, sunset as Number) as Boolean {
        return now < sunset && now + minutesBack * 60 > sunset;
    }

    //! The time of day minutesLater after minuteOfDay (hour × 60 + minute):
    //! "14:32", or "2:32" on a watch set to 12 hours.
    function clockAfter(minuteOfDay as Number, minutesLater as Number, is24Hour as Boolean) as String {
        var minute = (minuteOfDay + minutesLater) % 1440;
        var hour = minute / 60;
        if (!is24Hour) {
            hour = hour % 12 == 0 ? 12 : hour % 12;
        }
        return hour.format("%d") + ":" + (minute % 60).format("%02d");
    }

    //! "45 m", "120 m", "1.2 km". Short distances round to 5 m, longer ones to 10 m.
    function distance(metres as Float) as String {
        if (metres < 0.0f) {
            metres = 0.0f;
        }
        if (metres >= 995.0f) {
            return (metres / 1000.0f).format("%.1f") + " km";
        }
        var step = metres < 100.0f ? 5 : 10;
        var rounded = ((metres / step + 0.5f).toNumber()) * step;
        return rounded.format("%d") + " m";
    }

    //! "12 min" or "1 h 05 min" for the time to go the given distance at a
    //! speed in metres per second (travelSpeed).
    function travelTime(metres as Float, speed as Float) as String {
        return duration(minutesFor(metres, speed));
    }

    //! "12 min" or "1 h 05 min".
    function duration(minutes as Number) as String {
        if (minutes < 60) {
            return minutes.format("%d") + " min";
        }
        return (minutes / 60).format("%d") + " h " + (minutes % 60).format("%02d") + " min";
    }

    //! "3:36" or "1:02:05" for a timer in milliseconds.
    function clock(milliseconds as Number) as String {
        var seconds = milliseconds / 1000;
        var hours = seconds / 3600;
        var minutes = (seconds / 60) % 60;
        if (hours > 0) {
            return hours.format("%d") + ":" + minutes.format("%02d") + ":" + (seconds % 60).format("%02d");
        }
        return minutes.format("%d") + ":" + (seconds % 60).format("%02d");
    }

    //! Minutes per kilometre, "12:00", or "--:--" when standing still.
    function pace(metresPerSecond as Float?) as String {
        if (metresPerSecond == null || metresPerSecond < 0.3f) {
            return "--:--";
        }
        var seconds = (1000.0f / metresPerSecond + 0.5f).toNumber();
        if (seconds >= 3600) {
            return "--:--";
        }
        return (seconds / 60).format("%d") + ":" + (seconds % 60).format("%02d");
    }

    //! Kilometres per hour, "24.5", or "--" when standing still.
    function speed(metresPerSecond as Float?) as String {
        if (metresPerSecond == null || metresPerSecond < 0.3f) {
            return "--";
        }
        return (metresPerSecond * 3.6f).format("%.1f");
    }

    //! What a wind from this direction (radians clockwise from the heading)
    //! is to the rider: within 45° of ahead a headwind, within 45° of behind
    //! a tailwind, else a crosswind.
    function windSide(fromRadians as Float) as String {
        var a = fromRadians.abs();
        if (a <= Math.PI / 4) {
            return "HEADWIND";
        }
        return a >= 3 * Math.PI / 4 ? "TAILWIND" : "CROSSWIND";
    }

    //! The Nearby page's word for a kind code (Protocol's PoiKind).
    function nearbyKind(code as Number) as String {
        if (code == 0) {
            return "Water";
        } else if (code == 1) {
            return "Toilets";
        } else if (code == 2) {
            return "Bike shop";
        }
        return "Café";
    }

    //! "Walk" for "walk".
    function capital(word as String) as String {
        var first = word.substring(0, 1);
        var rest = word.substring(1, word.length());
        if (first == null || rest == null) {
            return word;
        }
        return first.toUpper() + rest;
    }

    //! "+70 m" or "-40 m" for how much longer a new route is.
    function difference(metres as Float) as String {
        var text = distance(metres < 0.0f ? -metres : metres);
        return (metres < 0.0f ? "-" : "+") + text;
    }
}
