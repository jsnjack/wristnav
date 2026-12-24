import Toybox.Lang;

//! What the watch's GPS did during one recording, for the phone's gps.log:
//! when it was switched on and off, found or lost its fix, and what the phone
//! did about it. It travels with the walk's summary ("gps", docs/protocol.md),
//! because the watch's own log holds only its last 10 KB. Never a position.
class GpsTimeline {
    //! The longest text: MAX_UNSENT summaries must fit one 32 KB storage value.
    const MAX_CHARS = 1000;
    //! These first entries stay when the oldest go: how GPS started.
    const KEEP_FIRST = 4;

    private var _entries as Array<String> = [] as Array<String>;
    private var _chars as Number = 0;
    private var _dropped as Boolean = false;

    function initialize() {
    }

    //! Adds what happened at a time of day; the oldest entries go once the
    //! text would be too long.
    function add(clock as String, what as String) as Void {
        var entry = clock + " " + what;
        _entries.add(entry);
        // One more for the separator.
        _chars += entry.length() + 1;
        while (_chars > MAX_CHARS && _entries.size() > KEEP_FIRST + 1) {
            var oldest = _entries[KEEP_FIRST];
            _chars -= oldest.length() + 1;
            _entries.remove(oldest);
            _dropped = true;
        }
    }

    //! The entries in order, separated by ";", with "…" where some went.
    function text() as String {
        var text = "";
        for (var i = 0; i < _entries.size(); i++) {
            text += (i == 0 ? "" : ";") + (_dropped && i == KEEP_FIRST ? "…;" : "") + _entries[i];
        }
        return text;
    }

    function clear() as Void {
        _entries = [] as Array<String>;
        _chars = 0;
        _dropped = false;
    }
}
