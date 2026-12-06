import Toybox.Attention;
import Toybox.Lang;

//! Vibration patterns for turns, leaving the route and arrival.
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
