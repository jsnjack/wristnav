import Toybox.Lang;

//! Bounded, position-free measurements for one recording. Times use the
//! controller's monotonic clock. Only the completed summary goes to storage.
class RideDiagnostics {
    static const USABLE = 1;
    static const POOR = 2;
    static const EMPTY = 3;

    static const ACTIVE = 0;
    static const PAUSED = 1;
    static const TRANSIT = 2;

    static const MAP = 0;
    static const DATA = 1;
    static const FREE = 2;
    static const ARRIVED = 3;
    static const TIMETABLE = 4;
    static const WAITING = 5;

    private var _start as Number;
    private var _now as Number;
    private var _phase as Number = ACTIVE;
    private var _battery as Number = -1;
    private var _initial as Number = -1;
    private var _flags as Number = 0;
    private var _callback as Number;
    private var _quiet as Number = 0;
    private var _tick as Number;
    private var _delay as Number = 0;
    private var _usable as Number = 0;
    private var _poor as Number = 0;
    private var _empty as Number = 0;
    private var _first as Number = -1;
    private var _deadline as Number = -1;
    private var _freshUntil as Number = -1;
    private var _phone as Boolean = false;
    private var _backup as Number = 0;
    private var _stale as Number = 0;
    private var _paused as Number = 0;
    private var _transit as Number = 0;
    private var _acquiring as Number = 0;
    private var _restarts as Number = 0;
    private var _rejected as Number = 0;
    private var _rejectedAge as Number = -1;
    private var _age as Number = -1;

    //! Counted across the whole recording, including incidents omitted from the text.
    var losses as Number = 0;
    // 1 silence, 2 poor positions, 3 callbacks without a live position.
    private var _reason as Number = 1;
    private var _lost as Number = 0;
    private var _longest as Number = 0;
    // Number, start, cause, duration, request, first phone, age, retry, stable.
    private var _earliest as Array<Number>?;
    private var _worst as Array<Number>?;
    private var _latest as Array<Number>?;
    private var _open as Boolean = false;
    private var _recovering as Boolean = false;

    private var _page as Number = -1;
    private var _since as Number;
    private var _pages as Array<Number> = [
        0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0, 0,0,0,0
    ] as Array<Number>;

    function initialize(now as Number, lastUsable as Number, battery as Float, charging as Boolean) {
        _start = now;
        _now = now;
        _callback = now;
        _tick = now;
        _since = now;
        gauge(battery, charging);
        _initial = _battery;
        if (lastUsable >= 0 && lastUsable + NavController.GPS_LOST_MS > now) {
            _first = 0;
            _deadline = lastUsable + NavController.GPS_LOST_MS;
        }
    }

    //! Tenths of a percentage point. A charge or rise invalidates the whole interval.
    function gauge(level as Float, charging as Boolean) as Void {
        var next = -1;
        if (charging) {
            _flags |= 1;
        }
        if (level >= 0 && level <= 100) {
            next = (level * 10 + 0.5f).toNumber();
            if (_battery >= 0 && next > _battery) {
                _flags |= 2;
            }
        } else {
            _flags |= 4;
        }
        _battery = next;
    }

    //! Charge each interval to the source actually displayed. Split at exact
    //! expiry times even if the timer ran late or a fix arrived before tick.
    function advance(now as Number) as Void {
        if (now < _now) {
            return;
        }
        var span = now - _now;
        if (_phase == PAUSED) {
            _paused += span;
        } else if (_phase == TRANSIT) {
            _transit += span;
        } else {
            var fresh = _freshUntil <= _now ? 0 : (_freshUntil >= now ? span : _freshUntil - _now);
            if (_phone) {
                _backup += fresh;
            }
            _stale += span - fresh;
            if (_deadline < 0) {
                _acquiring += span;
            } else if (now >= _deadline) {
                if (!_open) {
                    _open = true;
                    _recovering = true;
                    losses++;
                    _latest = [losses, _deadline - _start, _reason, 0, -1, -1, -1, -1, -1] as Array<Number>;
                    if (losses == 1) {
                        _earliest = _latest;
                        _worst = _latest;
                    }
                }
                var item = _latest as Array<Number>;
                var length = now - _deadline;
                _lost += length - item[3];
                item[3] = length;
                if (length > _longest) {
                    _longest = length;
                    _worst = item;
                }
            }
        }
        _now = now;
    }

    //! Pause and transit are separate from active acquisition and outages.
    function phase(now as Number, state as Number) as Void {
        advance(now);
        if (_phase != state) {
            _phase = state;
            _recovering = false;
            _open = false;
            _reason = 1;
            if (state == PAUSED) {
                _freshUntil = -1;
            }
            // Do not charge a silent train ride or pause to navigation.
            // A fix received aboard may still be fresh when getting off.
            if (_first >= 0 && _deadline <= now) {
                _deadline = now + NavController.GPS_LOST_MS;
            }
        }
    }

    //! Receiver callbacks count even while guidance is paused or on the phone.
    function event(now as Number, quality as Number, stable as Boolean) as Void {
        advance(now);
        if (now - _callback > _quiet) {
            _quiet = now - _callback;
        }
        _callback = now;
        if (quality == USABLE) {
            _usable++;
            if (_first < 0) {
                _first = now - _start;
            }
            _deadline = now + NavController.GPS_LOST_MS;
            _reason = 1;
            _open = false;
            if (stable) {
                mark(8, now);
                _recovering = false;
            }
        } else if (quality == POOR) {
            _poor++;
            _reason = 2;
        } else {
            _empty++;
            if (_reason != 2) {
                _reason = 3;
            }
        }
    }

    //! The backup request carries early evidence even if the watch never finishes.
    function cause() as Number {
        return _first < 0 ? 0 : (_open ? _reason : 4);
    }

    private function mark(index as Number, now as Number) as Void {
        var item = _latest;
        if (_recovering && item != null && item[8] < 0 && item[index] < 0 && _phase == ACTIVE) {
            item[index] = now - _start;
        }
    }

    //! First request for this outage.
    function asked(now as Number) as Void {
        mark(4, now);
    }

    //! Subscription restart, including during initial acquisition.
    function retry(now as Number) as Void {
        _restarts++;
        mark(7, now);
    }

    //! Displayed start and expiry can differ by less than the freshness window.
    function source(now as Number, until as Number, phone as Boolean) as Void {
        advance(now);
        _freshUntil = until;
        _phone = phone;
    }

    //! The watch may receive a stale, duplicate or older-than-watch position.
    function phoneFix(now as Number, age as Number, accepted as Boolean) as Void {
        if (!accepted) {
            _rejected++;
            if (age > _rejectedAge) {
                _rejectedAge = age;
            }
            return;
        }
        if (age > _age) {
            _age = age;
        }
        mark(5, now);
        var item = _latest;
        if (item != null && item[5] == now - _start) {
            item[6] = age;
        }
    }

    //! Largest gap between calls to the existing one-second timer.
    function tick(now as Number) as Void {
        if (now - _tick > _delay) {
            _delay = now - _tick;
        }
        _tick = now;
    }

    //! Stop counting visible time while another view covers the app.
    function hide(now as Number) as Void {
        if (_page >= 0) {
            _pages[_page * 4] += now - _since;
            _page = -1;
        }
    }

    //! Account for time between frames, including a stationary map.
    function frame(page as Number, began as Number, ms as Number) as Void {
        if (page != _page) {
            if (_page >= 0) {
                _pages[_page * 4] += began - _since;
            }
            _since = began;
            _page = page;
        }
        var index = page * 4;
        _pages[index + 1]++;
        _pages[index + 2] += ms;
        if (ms > _pages[index + 3]) {
            _pages[index + 3] = ms;
        }
    }

    private function numbers(values as Array<Number>) as String {
        var text = values[0].toString();
        for (var i = 1; i < values.size(); i++) {
            text += "," + values[i];
        }
        return text;
    }

    //! Versioned ASCII keeps all five queued summaries small. See docs/protocol.md.
    function encode(now as Number) as String {
        advance(now);
        var result = numbers([1, now - _start, _initial, _battery, _flags, _first, losses, _lost,
            _longest, _restarts, _backup, _stale, _paused, _transit, _acquiring] as Array<Number>);
        var quiet = now - _callback;
        result += "|" + numbers([_usable, _poor, _empty, quiet > _quiet ? quiet : _quiet,
            _delay, _rejected, _age, _rejectedAge] as Array<Number>);
        var pages = _pages.slice(0, null);
        if (_page >= 0) {
            pages[_page * 4] += now - _since;
        }
        result += "|" + numbers(pages);
        if (_earliest != null) {
            result += "|" + numbers(_earliest as Array<Number>);
            if (_worst != _earliest && _worst != _latest) {
                result += "|" + numbers(_worst as Array<Number>);
            }
            if (_latest != _earliest) {
                result += "|" + numbers(_latest as Array<Number>);
            }
        }
        return result;
    }
}
