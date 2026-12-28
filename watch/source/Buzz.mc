import Toybox.Attention;
import Toybox.Lang;

//! Vibration patterns for turns, leaving the route and arrival, and the
//! backlight that goes with them.
module Buzz {
    //! Two short pulses: a turn is coming.
    function turnSoon() as Void {
        play([200, 150, 200]);
    }

    //! Three pulses: turn here.
    function turnNow() as Void {
        play([300, 150, 300, 150, 300]);
    }

    //! One long pulse: off the route, or arrived.
    function long() as Void {
        play([900]);
    }

    //! One short pulse: a new route or a button confirmation.
    function short() as Void {
        play([150]);
    }

    //! A light tap: a stop or a floor went by.
    function tick() as Void {
        play([60]);
    }

    //! Turns the backlight on, for as long as the watch's own backlight
    //! setting keeps it on, so an alert at night shows a lit screen.
    function light() as Void {
        if (!(Attention has :backlight)) {
            return;
        }
        try {
            Attention.backlight(true);
        } catch (e instanceof Attention.BacklightOnTooLongException) {
            // Only screens that can burn in limit it; the next alert tries again.
        }
    }

    //! Plays alternating on and off times, in milliseconds.
    function play(times as Array<Number>) as Void {
        if (!(Attention has :vibrate)) {
            return;
        }
        var profiles = [] as Array<Attention.VibeProfile>;
        for (var i = 0; i < times.size(); i++) {
            profiles.add(new Attention.VibeProfile(i % 2 == 0 ? 100 : 0, times[i]));
        }
        Attention.vibrate(profiles);
    }
}
