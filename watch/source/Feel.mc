import Toybox.Activity;
import Toybox.ActivityMonitor;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Sensor;

//! What the watch feels where GPS does not reach (docs/navigation.md,
//! "Inside stations"): steps, height by air pressure, and how much it
//! shakes, one sample a second near a station and aboard. Steps count in
//! guidance. Floors and stops are only noted for the phone's feel.log until
//! rides have shown they are right, unless the trial setting is on.
class Feel {
    //! Samples in one message to the phone.
    const BLOCK = 60;
    //! Air pressure falls about 12 Pa a metre.
    const PASCAL_PER_METRE = 12.0f;
    //! A floor is at least this high; the height counts once it holds this
    //! still, since a passing train moves the pressure too.
    const FLOOR_METRES = 2.5f;
    const STEADY_SECONDS = 4;
    const STEADY_PASCAL = 8.0f;
    //! A stop: calm this long, after moving at least this long.
    const CALM_SECONDS = 8;
    const MOVING_SECONDS = 25;
    //! Calm is this share of the way from the calmest to the busiest lately.
    const CALM_SHARE = 0.3f;
    //! No pressure in a sample.
    const NO_PRESSURE = -32768;

    //! What an event for the log is about.
    static const STOP_FELT = 1;
    static const STOP_BY_TIME = 2;
    static const STEP_MOVED = 3;
    static const FLOOR_FELT = 4;
    static const WALKER_AT_STOP = 5;

    public var running as Boolean = false;
    //! The ride's phase, kept with each sample.
    public var phase as Number = 0;
    private var _shake as Number = 0;

    private var _last as Number = -1;
    private var _totals as Array<Number> = [] as Array<Number>;
    private var _pressures as Array<Float> = [] as Array<Float>;
    private var _mark as Float = -1.0f;
    private var _markSteps as Number = 0;

    private var _shakes as Array<Number> = [] as Array<Number>;
    private var _low as Float = -1.0f;
    private var _high as Float = 0.0f;
    private var _movingFrom as Number = -1;
    private var _calmFrom as Number = -1;

    private var _at as Number = 0;
    private var _base as Number = -1;
    private var _bytes as ByteArray = []b;
    private var _events as Array<Array<Number>> = [] as Array<Array<Number>>;

    function initialize() {
    }

    //! Switches the accelerometer on or off with the samples.
    function run(on as Boolean) as Void {
        if (running == on) {
            return;
        }
        running = on;
        _last = -1;
        _shake = 0;
        _totals = [] as Array<Number>;
        _pressures = [] as Array<Float>;
        _mark = -1.0f;
        _markSteps = 0;
        startRide();
        if ($ has :UnitTestRun || !(Sensor has :registerSensorDataListener)) {
            return;
        }
        try {
            if (on) {
                Sensor.registerSensorDataListener(method(:onShake),
                    {:period => 1, :accelerometer => {:enabled => true, :sampleRate => 25}});
            } else {
                Sensor.unregisterSensorDataListener();
            }
        } catch (e) {
            // Another app or a full sensor queue: steps and pressure go on without it.
            Log.line("feel: no accelerometer");
        }
    }

    //! A second of the accelerometer: how far its size strays from the mean, in mg.
    function onShake(data as Sensor.SensorData) as Void {
        var a = data.accelerometerData;
        if (a == null) {
            return;
        }
        var n = a.x.size();
        if (n == 0) {
            return;
        }
        var sizes = new Array<Float>[n];
        var mean = 0.0f;
        for (var i = 0; i < n; i++) {
            var x = a.x[i];
            var y = a.y[i];
            var z = a.z[i];
            var size = Math.sqrt(x * x + y * y + z * z).toFloat();
            sizes[i] = size;
            mean += size / n;
        }
        var stray = 0.0f;
        for (var i = 0; i < n; i++) {
            stray += (sizes[i] - mean).abs() / n;
        }
        _shake = stray.toNumber();
    }

    //! Reads the sensors for the second at epoch.
    function read(epoch as Number) as Void {
        var total = ActivityMonitor.getInfo().steps;
        var info = Activity.getActivityInfo();
        var pressure = null as Float?;
        if (info != null) {
            pressure = info.rawAmbientPressure != null ? info.rawAmbientPressure : info.ambientPressure;
        }
        sample(epoch, total == null ? 0 : total, pressure == null ? -1.0f : pressure, _shake);
    }

    //! Takes one second: the day's steps, the pressure in pascal (-1 for
    //! none) and the shaking in mg. Tests call it with made-up seconds.
    function sample(epoch as Number, total as Number, pressure as Float, shake as Number) as Void {
        if (epoch == _last) {
            return;
        }
        var before = _totals.size() > 0 ? _totals[_totals.size() - 1] : total;
        // The day's count starts over at midnight.
        var stepped = total > before ? total - before : 0;
        if (total < before) {
            _totals = [] as Array<Number>;
        }
        _markSteps += stepped;
        _totals.add(total);
        if (_totals.size() > 31) {
            _totals = _totals.slice(1, null);
        }
        if (pressure > 0.0f) {
            _pressures.add(pressure);
            if (_pressures.size() > STEADY_SECONDS) {
                _pressures = _pressures.slice(1, null);
            }
            if (_mark < 0.0f && isSteady()) {
                _mark = meanPressure();
            }
        }
        _shakes.add(shake);
        if (_shakes.size() > 4) {
            _shakes = _shakes.slice(1, null);
        }
        _last = epoch;
        keep(epoch, pressure, shake, stepped);
    }

    //! True when seconds are missing before epoch, more than keep fills: the
    //! samples so far then go in a message of their own.
    function hasGap(epoch as Number) as Boolean {
        return _bytes.size() > 0 && epoch - _last > 3;
    }

    private function keep(epoch as Number, pressure as Float, shake as Number, stepped as Number) as Void {
        if (_bytes.size() > 0) {
            // The timer skips a second now and then.
            var missed = epoch - _at - _bytes.size() / 4;
            var last = _bytes.slice(_bytes.size() - 4, null);
            for (var i = 0; i < missed && i < 3; i++) {
                _bytes.addAll(last);
            }
        }
        if (_bytes.size() == 0) {
            _at = epoch;
            _base = pressure > 0.0f ? pressure.toNumber() : -1;
        }
        var delta = NO_PRESSURE;
        if (pressure > 0.0f && _base > 0) {
            delta = pressure.toNumber() - _base;
            delta = delta > 32767 ? 32767 : delta < -32767 ? -32767 : delta;
        }
        _bytes.addAll([(delta >> 8) & 0xFF, delta & 0xFF, shake > 255 ? 255 : shake,
            (phase << 4) | (stepped > 15 ? 15 : stepped)]b);
    }

    //! Steps in the last seconds, up to 30.
    function steps(seconds as Number) as Number {
        var n = _totals.size();
        if (n < 2) {
            return 0;
        }
        var from = n - 1 - seconds;
        return _totals[n - 1] - _totals[from < 0 ? 0 : from];
    }

    //! Steps since mark.
    function stepsSinceMark() as Number {
        return _markSteps;
    }

    private function meanPressure() as Float {
        var sum = 0.0f;
        for (var i = 0; i < _pressures.size(); i++) {
            sum += _pressures[i];
        }
        return sum / _pressures.size();
    }

    private function isSteady() as Boolean {
        if (_pressures.size() < STEADY_SECONDS) {
            return false;
        }
        var low = _pressures[0];
        var high = low;
        for (var i = 1; i < _pressures.size(); i++) {
            var p = _pressures[i];
            low = p < low ? p : low;
            high = p > high ? p : high;
        }
        return high - low <= STEADY_PASCAL;
    }

    //! Heights count from here: the walker starts a step of the way.
    function mark() as Void {
        _markSteps = 0;
        _mark = isSteady() ? meanPressure() : -1.0f;
    }

    //! Metres climbed since mark once the height holds, at least a floor; 0
    //! before, or without a pressure sensor.
    function climbed() as Float {
        if (_mark < 0.0f || !isSteady()) {
            return 0.0f;
        }
        var metres = (_mark - meanPressure()) / PASCAL_PER_METRE;
        return metres.abs() >= FLOOR_METRES ? metres : 0.0f;
    }

    //! The vehicle just left: forget the platform's calm.
    function startRide() as Void {
        _shakes = [] as Array<Number>;
        _low = -1.0f;
        _high = 0.0f;
        _movingFrom = -1;
        _calmFrom = -1;
    }

    //! Aboard, each second after sample: when the vehicle came to a stop that
    //! has now lasted CALM_SECONDS, that time; else -1.
    function stopped() as Number {
        if (_shakes.size() < 4) {
            return -1;
        }
        var now = 0.0f;
        for (var i = 0; i < 4; i++) {
            now += _shakes[i] / 4.0f;
        }
        // The calmest and the busiest lately, forgotten over a few minutes.
        _low = _low < 0.0f || now < _low ? now : _low + (now - _low) * 0.005f;
        _high = now > _high ? now : _high + (now - _high) * 0.005f;
        var calm = _high >= 2.0f * _low + 4.0f && now <= _low + CALM_SHARE * (_high - _low);
        if (!calm) {
            _calmFrom = -1;
            if (_movingFrom < 0) {
                _movingFrom = _last;
            }
            return -1;
        }
        if (_calmFrom < 0) {
            _calmFrom = _last - 3;
        }
        if (_movingFrom < 0 || _calmFrom - _movingFrom < MOVING_SECONDS || _last - _calmFrom < CALM_SECONDS) {
            return -1;
        }
        _movingFrom = -1;
        return _calmFrom;
    }

    //! Notes what happened for the log.
    function note(epoch as Number, code as Number, value as Number) as Void {
        if (running && _events.size() < 40) {
            _events.add([epoch, code, value] as Array<Number>);
        }
    }

    //! The samples since the last message when a block is full, or with all
    //! whatever there is; else null. No position and no name.
    function message(recording as Number, ride as Number, all as Boolean) as Dictionary? {
        if (_bytes.size() == 0 || (!all && _bytes.size() < BLOCK * 4)) {
            return null;
        }
        var message = {
            "t" => "feel", "rs" => recording, "ride" => ride, "at" => _at, "p" => _base,
            "d" => Codec.toBase64(_bytes), "ev" => _events
        } as Dictionary;
        _bytes = []b;
        _events = [] as Array<Array<Number>>;
        return message;
    }
}
