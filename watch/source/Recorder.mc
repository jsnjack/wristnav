import Toybox.Activity;
import Toybox.ActivityRecording;
import Toybox.Lang;

//! Records the walk as a normal Garmin activity.
class Recorder {
    private var _session as ActivityRecording.Session? = null;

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

    //! Starts, pauses or resumes the recording. Returns true when it now records.
    function toggle() as Boolean {
        var session = _session;
        if (session == null) {
            session = ActivityRecording.createSession({
                :name => "Walk",
                :sport => Activity.SPORT_WALKING,
                :subSport => Activity.SUB_SPORT_GENERIC
            });
            _session = session;
        }
        if (session.isRecording()) {
            session.stop();
            return false;
        }
        session.start();
        return true;
    }

    //! Saves the walk to the activity history.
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

    //! Throws the walk away.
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
