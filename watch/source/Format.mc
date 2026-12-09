import Toybox.Lang;

//! Text for distances, durations, pace and speed on the watch screens.
module Format {
    //! Average speeds for the time left, stops included, in metres per
    //! second, as on the phone (docs/routing.md): 4.5 km/h on foot, which
    //! walks at about 5 between crossings, and 15 km/h on a city bike in
    //! town, which rides at about 25 between traffic lights.
    const WALKING_SPEED = 1.25f;
    const RIDING_SPEED = 4.17f;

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

    //! "12 min" or "1 h 05 min" for the time to walk or ride the given distance.
    function travelTime(metres as Float, riding as Boolean) as String {
        var minutes = (metres / (riding ? RIDING_SPEED : WALKING_SPEED) / 60.0f + 0.5f).toNumber();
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
