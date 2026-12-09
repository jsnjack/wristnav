import Toybox.Activity;
import Toybox.ActivityRecording;
import Toybox.Lang;

//! Records the walk or ride as a normal Garmin activity. Unit tests keep
//! only the state, without a session, so they need no sensors.
class Recorder {
    private var _session as ActivityRecording.Session? = null;
    private var _started as Boolean = false;
    private var _recording as Boolean = false;
    private var _ride as Boolean = false;

    function initialize() {
    }

    //! True while the timer runs.
    function isRecording() as Boolean {
        return _recording;
    }

    //! True once recording has started, until the walk is saved or discarded.
    function hasSession() as Boolean {
        return _started;
    }

    //! True when the recording is a bike ride; its sport is fixed when it starts.
    function isRide() as Boolean {
        return _ride;
    }

    //! Starts a recording, a ride when [riding], or resumes a paused one.
    function start(riding as Boolean) as Void {
        if (!_started) {
            _started = true;
            _ride = riding;
            if (!($ has :UnitTestRun)) {
                _session = ActivityRecording.createSession({
                    :name => riding ? "Ride" : "Walk",
                    :sport => riding ? Activity.SPORT_CYCLING : Activity.SPORT_WALKING,
                    :subSport => Activity.SUB_SPORT_GENERIC
                });
            }
        }
        var session = _session;
        if (session != null && !session.isRecording()) {
            session.start();
        }
        _recording = true;
    }

    //! Stops the timer; start resumes it.
    function pause() as Void {
        var session = _session;
        if (session != null && session.isRecording()) {
            session.stop();
        }
        _recording = false;
    }

    //! Saves the recording to the activity history.
    function save() as Void {
        pause();
        var session = _session;
        if (session != null) {
            session.save();
        }
        clear();
    }

    //! Throws the recording away.
    function discard() as Void {
        pause();
        var session = _session;
        if (session != null) {
            session.discard();
        }
        clear();
    }

    private function clear() as Void {
        _session = null;
        _started = false;
    }
}
