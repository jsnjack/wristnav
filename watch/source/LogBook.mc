import Toybox.Lang;

//! The latest lines of the watch's log, kept for the phone's own log
//! (docs/protocol.md, "log"): WRISTNAV.TXT holds only 10 KB and needs the
//! cable. Each line starts with its second since 1970.
class LogBook {
    //! About four hours of a walk; the phone gets them in a dozen messages.
    const MAX_CHARS = 24000;
    //! A message of the size of a street chunk.
    const PART_CHARS = 2500;

    private var _lines as Array<String> = [] as Array<String>;
    private var _chars as Number = 0;
    //! How many of the first lines are on their way to the phone.
    private var _sending as Number = 0;

    function initialize() {
    }

    //! Adds a line; when the book is full, its oldest quarter goes.
    function add(epoch as Number, text as String) as Void {
        var line = epoch + " " + text;
        _lines.add(line);
        _chars += line.length() + 1;
        if (_chars <= MAX_CHARS) {
            return;
        }
        var gone = 0;
        while (gone < _lines.size() - 1 && _chars > MAX_CHARS * 3 / 4) {
            _chars -= _lines[gone].length() + 1;
            gone++;
        }
        var note = epoch + " log: " + gone + " older lines went";
        _lines = ([note] as Array<String>).addAll(_lines.slice(gone, null));
        _chars += note.length() + 1;
        // The note stands before those on their way, so they would go again.
        _sending = 0;
    }

    function size() as Number {
        return _lines.size();
    }

    //! The next lines for the phone as one text; null when there are none.
    function part() as String? {
        if (_lines.size() == 0) {
            return null;
        }
        var text = _lines[0];
        var n = 1;
        while (n < _lines.size() && text.length() + _lines[n].length() < PART_CHARS) {
            text += "\n" + _lines[n];
            n++;
        }
        _sending = n;
        return text;
    }

    //! The last part reached the phone: its lines go.
    function sent() as Void {
        for (var i = 0; i < _sending; i++) {
            _chars -= _lines[i].length() + 1;
        }
        _lines = _lines.slice(_sending, null);
        _sending = 0;
    }

    //! The lines, for the watch's storage.
    function lines() as Array<String> {
        return _lines;
    }

    //! Puts the lines of an earlier run of the app before those of this one.
    function restore(stored as Object?) as Void {
        if (!(stored instanceof Array)) {
            return;
        }
        var old = [] as Array<String>;
        for (var i = 0; i < stored.size(); i++) {
            var line = stored[i];
            if (line instanceof String) {
                old.add(line);
                _chars += line.length() + 1;
            }
        }
        _lines = old.addAll(_lines);
    }
}
