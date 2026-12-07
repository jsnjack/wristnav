import Toybox.Activity;
import Toybox.ActivityRecording;
import Toybox.Lang;

//! Records the walk or ride as a normal Garmin activity.
class Recorder {
    private var _session as ActivityRecording.Session? = null;
    private var _ride as Boolean = false;

    function initialize() {
    }

    //! True while the timer runs.
    function isRecording() as Boolean {
        var session = _session;
        return session != null && session.isRecording();
    }

    //! True once recording has started, until the walk is saved or discarded.
    function hasSession() as Boolean {
        return _session != null;
    }

    //! True when the recording is a bike ride; its sport is fixed when it starts.
    function isRide() as Boolean {
        return _ride;
    }

    //! Starts, pauses or resumes the recording; a new one is a ride when
    //! [riding]. Returns true when it now records.
    function toggle(riding as Boolean) as Boolean {
        var session = _session;
        if (session == null) {
            session = ActivityRecording.createSession({
                :name => riding ? "Ride" : "Walk",
                :sport => riding ? Activity.SPORT_CYCLING : Activity.SPORT_WALKING,
                :subSport => Activity.SUB_SPORT_GENERIC
            });
            _session = session;
            _ride = riding;
        }
        if (session.isRecording()) {
            session.stop();
            return false;
        }
        session.start();
        return true;
    }

    //! Saves the recording to the activity history.
    function save() as Void {
        var session = _session;
        if (session == null) {
            return;
        }
        if (session.isRecording()) {
            session.stop();
        }
        session.save();
        _session = null;
    }

    //! Throws the recording away.
    function discard() as Void {
        var session = _session;
        if (session == null) {
            return;
        }
        if (session.isRecording()) {
            session.stop();
        }
        session.discard();
        _session = null;
    }
}
