import Toybox.Application;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

//! Owns the navigation state: the route, streets, track, guidance and
//! recording. Position fixes and phone messages come in here; the view reads
//! the state and the delegate calls the actions.
class NavController {
    //! At most one reroute request per this many seconds; the wait doubles
    //! with each request the phone leaves unanswered, up to
    //! MAX_REROUTE_INTERVAL_SECONDS (docs/navigation.md).
    const REROUTE_INTERVAL_SECONDS = 20;
    const MAX_REROUTE_INTERVAL_SECONDS = 120;
    const TOAST_SECONDS = 5;
    //! How often the phone connection is checked when no GPS fix arrives.
    const PHONE_CHECK_MS = 5000;
    //! The first hello waits this long after start-up, so the chunks that
    //! reached the watch while the app was closed are read first and listed
    //! in it (docs/protocol.md).
    const FIRST_HELLO_MS = 1000;
    //! GPS heading is noisy at a standstill; below this speed the last one is kept.
    const MIN_HEADING_SPEED = 0.8f;
    //! On the route, the map faces along the matched segment while the GPS
    //! course is within SNAP_RADIANS (30°) of it and the walker within
    //! SNAP_METRES of the route: it turns only where the route turns.
    //! Otherwise each fix moves the heading HEADING_SMOOTHING of the way to
    //! the GPS course (docs/navigation.md, "Battery").
    const SNAP_METRES = 15.0f;
    const SNAP_RADIANS = 0.524f;
    const HEADING_SMOOTHING = 0.5f;
    //! Besides GPS, drawing the map is most of the app's work, so a fix redraws
    //! it only when the view moved this many pixels or turned this far (2°),
    //! or the screen says something new (docs/navigation.md, "Battery").
    const REDRAW_PIXELS = 1.5f;
    const REDRAW_RADIANS = 0.035f;
    //! While the next turn lies beyond the top of the map (more than
    //! TURN_OFF_MAP_PIXELS ahead of the walker), the map waits for a bigger
    //! move: nothing near a turn is on screen to keep up with.
    const FAR_REDRAW_PIXELS = 3.0f;
    const TURN_OFF_MAP_PIXELS = 110.0f;
    //! Standing still, GPS fixes wander a few metres; the map follows only a
    //! move this big. The walker may lag this much when setting off.
    const STILL_METRES = 4.0f;
    //! Map scales in pixels per metre; DOWN moves left, UP moves right.
    const ZOOMS = [0.35f, 0.5f, 0.75f, 1.1f, 1.6f] as Array<Float>;
    //! A walker sees about 250 m ahead; a rider about 370 m, which is 50 s at 25 km/h.
    const DEFAULT_ZOOM = 2;
    const DEFAULT_RIDE_ZOOM = 1;
    //! A street set is indexed this many points at a time (a street counts 3
    //! more), one step every INDEX_MS. A full set in one go trips the watchdog;
    //! a step is under half of what one call can do (docs/streets.md).
    const INDEX_POINTS = 500;
    const INDEX_MS = 50;

    const KEY_ROUTE = "route";
    const KEY_STREETS = "streets";
    const KEY_STREET_CHUNK = "streets.";
    //! Walking and riding keep their own zoom.
    const KEY_ZOOM = "zoom";
    const KEY_RIDE_ZOOM = "zoom.ride";

    public var guidance as Guidance = new Guidance();
    public var track as Track = new Track();
    public var recorder as Recorder = new Recorder();
    public var projection as Geo.Projection? = null;
    //! The grid of a walk that was stopped; a new walk on the same grid, one
    //! the phone planned to replace it, carries its track on.
    private var _endedGrid as Geo.Projection? = null;
    //! The street set the map draws.
    public var streets as Streets? = null;
    //! A fix on the current route's grid; gpsReady is any fix, with or without a route.
    public var hasFix as Boolean = false;
    public var gpsReady as Boolean = false;
    //! GPS runs while something uses it: the waiting page, guidance or a
    //! recording. It stops on the arrival page when nothing records
    //! (docs/navigation.md, "Battery").
    public var gpsOn as Boolean = true;
    //! GPS alone, from the sixth "cfg" value; otherwise SatIQ (enableGps).
    public var gpsOnly as Boolean = false;
    //! start() ran, so setGps switches the real GPS; unit tests never do.
    private var _gpsStarted as Boolean = false;
    //! The data page instead of the map, toggled by BACK.
    public var showData as Boolean = false;
    public var x as Float = 0.0f;
    public var y as Float = 0.0f;
    //! Direction of travel in radians clockwise from north.
    public var heading as Float = 0.0f;
    private var _hasHeading as Boolean = false;
    public var rerouting as Boolean = false;
    public var autoReroute as Boolean = true;
    //! The route is for a bike (the fifth "cfg" value): earlier alerts, its
    //! own zoom, speed instead of pace, and a ride recording.
    public var riding as Boolean = false;
    public var zoomIndex as Number = DEFAULT_ZOOM;
    public var toast as String? = null;
    //! Set by the demo build, which has no phone.
    public var phoneOverride as Boolean? = null;

    // The build's version (Makefile, WATCH_VERSION), read on first use.
    private var _version as String? = null;
    private var _link as PhoneLink? = null;
    private var _phoneTimer as Timer.Timer? = null;
    private var _wasConnected as Boolean = false;
    //! The phone link as the last check saw it, so a frame need not ask the
    //! system; null before the first check.
    private var _phoneConnected as Boolean? = null;
    private var _toastUntil as Number = 0;
    //! The time of the last fix, in the clock updatePosition was given.
    private var _lastFixTime as Number = 0;
    private var _lastRerouteAt as Number = -1000;
    //! Reroute requests sent since the last route arrived or the walker
    //! came back to the route.
    public var reroutesUnanswered as Number = 0;
    private var _arrivalDismissed as Boolean = false;
    private var _chunkSetId as Number = -1;
    private var _chunks as Array<String?> = [] as Array<String?>;
    // A complete street set still being indexed; it replaces streets once done.
    private var _pendingStreets as Streets? = null;
    private var _indexTimer as Timer.Timer? = null;
    // What the last redraw after a fix showed.
    private var _drawnX as Float = 0.0f;
    private var _drawnY as Float = 0.0f;
    private var _drawnHeading as Float = 0.0f;
    private var _drawnState as Number = -1;

    function initialize() {
    }

    //! Starts GPS and the phone link, and restores the last route.
    function start() as Void {
        loadZoom();
        restore();
        _link = new PhoneLink(method(:onMessage));
        _gpsStarted = true;
        enableGps();
        // One timer for both checks: the device allows only a few at once.
        var timer = new Timer.Timer();
        timer.start(method(:firstPhoneCheck), FIRST_HELLO_MS, false);
        _phoneTimer = timer;
        Demo.start(self);
    }

    //! Stops GPS and saves a walk that is still being recorded.
    function stop() as Void {
        Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:onPosition));
        var timer = _phoneTimer;
        if (timer != null) {
            timer.stop();
        }
        cancelStreets();
        // Every way out that the app offers asks first (NavDelegate); only
        // when the system closes the app is a recording kept rather than lost.
        if (recorder.hasSession()) {
            recorder.save();
        }
    }

    //! Turns GPS on or off.
    function setGps(on as Boolean) as Void {
        if (on == gpsOn) {
            return;
        }
        gpsOn = on;
        if (!_gpsStarted) {
            return;
        }
        if (on) {
            enableGps();
        } else {
            Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:onPosition));
        }
    }

    //! Starts GPS with the satellites chosen on the phone: GPS alone to save
    //! battery, or SatIQ, which adds the second band only where it helps,
    //! such as among tall buildings; all systems on one band where the
    //! watch has no SatIQ, and the system default (GPS) where it cannot
    //! choose (docs/navigation.md, "Battery").
    private function enableGps() as Void {
        var options = {:acquisitionType => Position.LOCATION_CONTINUOUS};
        if (Position has :hasConfigurationSupport) {
            var configuration = Position.CONFIGURATION_GPS;
            if (!gpsOnly && Position.hasConfigurationSupport(Position.CONFIGURATION_SAT_IQ)) {
                configuration = Position.CONFIGURATION_SAT_IQ;
            } else if (!gpsOnly && Position.hasConfigurationSupport(Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1)) {
                configuration = Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1;
            }
            options[:configuration] = configuration;
        }
        Position.enableLocationEvents(options, method(:onPosition));
    }

    //! Uses GPS alone, or not, from the next start of GPS on; a running GPS
    //! restarts with the new choice.
    function setGpsOnly(only as Boolean) as Void {
        if (only == gpsOnly) {
            return;
        }
        gpsOnly = only;
        if (_gpsStarted && gpsOn) {
            Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:onPosition));
            enableGps();
        }
    }

    //! The map scale in pixels per metre.
    function scale() as Float {
        return ZOOMS[zoomIndex];
    }

    //! Moves one zoom step closer (UP) or wider (DOWN). Returns false at the end of the range.
    function zoom(closer as Boolean) as Boolean {
        var next = zoomIndex + (closer ? 1 : -1);
        if (next < 0 || next >= ZOOMS.size()) {
            return false;
        }
        zoomIndex = next;
        Application.Storage.setValue(riding ? KEY_RIDE_ZOOM : KEY_ZOOM, zoomIndex);
        return true;
    }

    //! Reads the zoom kept for walking or riding.
    private function loadZoom() as Void {
        var zoom = Application.Storage.getValue(riding ? KEY_RIDE_ZOOM : KEY_ZOOM);
        if (zoom instanceof Number && zoom >= 0 && zoom < ZOOMS.size()) {
            zoomIndex = zoom;
        } else {
            zoomIndex = riding ? DEFAULT_RIDE_ZOOM : DEFAULT_ZOOM;
        }
    }

    //! "walk" or "ride": the recording, or the route when nothing records yet.
    function activityWord() as String {
        var ride = recorder.hasSession() ? recorder.isRide() : riding;
        return ride ? "ride" : "walk";
    }

    //! The version of this build, the same as the phone app's from the same
    //! release; the phone warns when the two differ (docs/protocol.md).
    function version() as String {
        var known = _version;
        if (known == null) {
            known = WatchUi.loadResource(Rez.Strings.AppVersion) as String;
            _version = known;
        }
        return known;
    }

    function isPhoneConnected() as Boolean {
        var forced = phoneOverride;
        if (forced != null) {
            return forced;
        }
        var known = _phoneConnected;
        return known != null ? known : PhoneLink.isConnected();
    }

    //! The toast text while it should be shown, else null.
    function currentToast() as String? {
        return toast != null && now() < _toastUntil ? toast : null;
    }

    function showToast(text as String) as Void {
        toast = text;
        _toastUntil = now() + TOAST_SECONDS;
    }

    //! Drops a toast whose time is up at time (seconds, as now() counts) and
    //! redraws; returns true when it did.
    function clearExpiredToast(time as Number) as Boolean {
        if (toast == null || time < _toastUntil) {
            return false;
        }
        toast = null;
        WatchUi.requestUpdate();
        return true;
    }

    //! True while the arrival page shows: from arriving until BACK, or until
    //! the next route.
    function showsArrival() as Boolean {
        return guidance.route != null && guidance.hasArrived && !_arrivalDismissed;
    }

    //! BACK on the arrival page: back to the map, which follows GPS again.
    function dismissArrival() as Void {
        _arrivalDismissed = true;
        setGps(true);
    }

    //! Saves the recorded walk or ride, from the menu or the arrival page.
    function saveRecording() as Void {
        var word = activityWord();
        recorder.save();
        showToast(Format.capital(word) + " saved");
        gpsAfterRecording();
    }

    //! Throws the recorded walk or ride away, from the menu or the arrival page.
    function discardRecording() as Void {
        var word = activityWord();
        recorder.discard();
        showToast(Format.capital(word) + " discarded");
        gpsAfterRecording();
    }

    //! On the arrival page GPS serves only a recording.
    private function gpsAfterRecording() as Void {
        if (showsArrival() && !recorder.isRecording()) {
            setGps(false);
        }
    }

    //! The first phone check, after start-up; from then on every 5 seconds.
    function firstPhoneCheck() as Void {
        checkPhone();
        var timer = _phoneTimer;
        if (timer != null) {
            timer.start(method(:checkPhone), PHONE_CHECK_MS, true);
        }
    }

    //! Says hello whenever the phone connects, so it can resend a route the
    //! watch missed (docs/protocol.md), and redraws the phone icon. It also
    //! takes an expired toast off the screen, which no fix may redraw.
    function checkPhone() as Void {
        clearExpiredToast(now());
        var connected = PhoneLink.isConnected();
        _phoneConnected = connected;
        if (connected && !_wasConnected) {
            sendHello();
        }
        if (connected != _wasConnected) {
            WatchUi.requestUpdate();
        }
        _wasConnected = connected;
    }

    //! Starts, pauses or resumes recording, from the START button.
    function toggleRecording() as Void {
        var recording = recorder.toggle(riding);
        showToast(recording ? "Recording" : "Paused");
        Buzz.short();
        if (recording) {
            setGps(true);
        } else {
            gpsAfterRecording();
        }
    }

    //! Ends navigation on the watch, and on the phone too when asked. The
    //! walk's grid goes too, so the waiting page neither grows the track nor
    //! redraws on every fix. The track stays for a walk that replaces this
    //! one on the same grid (applyRouteMessage).
    function stopNavigation(tellPhone as Boolean) as Void {
        guidance.clear();
        streets = null;
        cancelStreets();
        rerouting = false;
        reroutesUnanswered = 0;
        _chunkSetId = -1;
        if (projection != null) {
            _endedGrid = projection;
        }
        projection = null;
        hasFix = false;
        // The waiting page says when GPS is ready for the next walk.
        setGps(true);
        Application.Storage.deleteValue(KEY_ROUTE);
        deleteStoredStreets(0);
        var link = _link;
        if (tellPhone && link != null) {
            link.send({"t" => "stop"});
        }
    }

    //! Handles one GPS fix.
    function onPosition(info as Position.Info) as Void {
        var location = info.position;
        if (location == null || info.accuracy < Position.QUALITY_POOR) {
            return;
        }
        var degrees = location.toDegrees();
        var speed = info.speed;
        updatePosition(degrees[0].toDouble(), degrees[1].toDouble(), info.heading,
            speed == null ? 0.0f : speed, now());
    }

    //! Moves the walker to a position given in degrees; the demo build calls
    //! this too. Returns true when the fix redraws the screen.
    function updatePosition(lat as Double, lon as Double, headingRadians as Float?, speed as Float, time as Number) as Boolean {
        var grid = projection;
        if (grid == null) {
            // The waiting page only says whether GPS is ready.
            if (gpsReady) {
                return false;
            }
            gpsReady = true;
            WatchUi.requestUpdate();
            return true;
        }
        var local = grid.toLocal(lat, lon);
        if (hasFix && headingRadians == null) {
            var moved = Geo.distance(x, y, local[0], local[1]);
            if (moved > 1.0f) {
                headingRadians = Math.atan2(local[0] - x, local[1] - y).toFloat();
            }
        }
        x = local[0];
        y = local[1];
        hasFix = true;
        gpsReady = true;
        _lastFixTime = time;
        track.add(x, y);
        guidance.speed = speed;
        var event = guidance.update(x, y, time);
        if (headingRadians != null && speed >= MIN_HEADING_SPEED) {
            steerHeading(headingRadians);
        }
        handle(event, time);
        var asked = requestRerouteIfDue(time);
        if (!asked && event == GuidanceEvent.NONE && !changedOnScreen(speed)) {
            return false;
        }
        _drawnX = x;
        _drawnY = y;
        _drawnHeading = heading;
        _drawnState = guidanceState();
        WatchUi.requestUpdate();
        return true;
    }

    //! Turns the map for a GPS course. Raw courses wander by a few degrees
    //! from fix to fix, and every 2° redraws the whole screen.
    private function steerHeading(course as Float) as Void {
        var route = guidance.route;
        if (route != null && !guidance.isOffRoute && guidance.offset <= SNAP_METRES) {
            var i = guidance.segment;
            var dx = route.xs[i + 1] - route.xs[i];
            var dy = route.ys[i + 1] - route.ys[i];
            if (dx != 0.0f || dy != 0.0f) {
                var along = Math.atan2(dx, dy).toFloat();
                if (angleBetween(course, along).abs() <= SNAP_RADIANS) {
                    heading = along;
                    _hasHeading = true;
                    return;
                }
            }
        }
        heading = _hasHeading ? heading + HEADING_SMOOTHING * angleBetween(heading, course) : course;
        if (heading > Math.PI) {
            heading -= 2.0f * Math.PI;
        } else if (heading < -Math.PI) {
            heading += 2.0f * Math.PI;
        }
        _hasHeading = true;
    }

    //! The turn from direction a to direction b, in radians from -π to π.
    static function angleBetween(a as Float, b as Float) as Float {
        var d = b - a;
        while (d > Math.PI) {
            d -= 2.0f * Math.PI;
        }
        while (d < -Math.PI) {
            d += 2.0f * Math.PI;
        }
        return d;
    }

    //! True when the screen would differ from the last redraw after a fix:
    //! the map moved or turned visibly, the guidance changed, or a page with
    //! a running timer or a toast is showing.
    private function changedOnScreen(speed as Float) as Boolean {
        // The arrival page changes with each fix only while a recording's timer runs.
        if (showData || (showsArrival() && recorder.isRecording()) || (toast != null && now() <= _toastUntil)
                || guidanceState() != _drawnState) {
            return true;
        }
        var turned = (heading - _drawnHeading).abs();
        if (turned > Math.PI) {
            turned = 2.0f * Math.PI - turned;
        }
        if (turned >= REDRAW_RADIANS) {
            return true;
        }
        var moved = Geo.distance(_drawnX, _drawnY, x, y);
        if (speed < MIN_HEADING_SPEED) {
            return moved >= STILL_METRES;
        }
        var pixels = REDRAW_PIXELS;
        if (!guidance.isOffRoute && guidance.distanceToNextTurn() * scale() > TURN_OFF_MAP_PIXELS) {
            pixels = FAR_REDRAW_PIXELS;
        }
        return moved * scale() >= pixels;
    }

    //! The guidance facts the screens show that a small move does not change.
    private function guidanceState() as Number {
        var g = guidance;
        return g.nextTurn * 16 + (g.missedTurn ? 1 : 0) + (g.isOffRoute ? 2 : 0) + (g.hasArrived ? 4 : 0) + (rerouting ? 8 : 0);
    }

    //! Handles one message from the phone app.
    function onMessage(message as Dictionary) as Void {
        var type = message["t"];
        if (!(type instanceof String)) {
            System.println("phone: ignored a message without a type");
            return;
        }
        if (type.equals("streets")) {
            // A chunk changes nothing on screen; a complete set redraws once
            // it is indexed (indexStreets).
            addStreetChunk(message);
            return;
        }
        if (type.equals("route")) {
            applyRouteMessage(message, true);
        } else if (type.equals("locate")) {
            // "Reroute now" on the phone.
            showToast(sendReroute(_lastFixTime) ? "Rerouting…" : "No GPS fix yet");
        } else if (type.equals("stop")) {
            stopNavigation(false);
            showToast("Navigation ended");
        } else {
            System.println("phone: ignored message type " + type);
            return;
        }
        WatchUi.requestUpdate();
    }

    //! Uses a route from the phone; announce is false when restoring at start-up.
    //! A message with a field of the wrong type is dropped rather than crash
    //! the app; the next hello asks for the route again.
    function applyRouteMessage(message as Dictionary, announce as Boolean) as Void {
        if (!isRouteMessage(message)) {
            System.println("phone: ignored a malformed route");
            return;
        }
        var lat0 = (message["lat0"] as Numeric).toDouble();
        var lon0 = (message["lon0"] as Numeric).toDouble();
        var grid = projection;
        if (grid == null || !grid.hasOrigin(lat0, lon0)) {
            // A new walk: the old streets belong to another grid, and so does
            // the track, unless the phone kept the grid of the walk this one
            // replaces (docs/navigation.md).
            var ended = _endedGrid;
            if (ended == null || !ended.hasOrigin(lat0, lon0)) {
                track.clear();
            }
            projection = new Geo.Projection(lat0, lon0);
            streets = null;
            cancelStreets();
            hasFix = false;
        }
        _endedGrid = null;
        var route = Route.fromMessage(message);
        var current = guidance.route;
        if (current != null && current.id == route.id && current.xs.size() == route.xs.size()
                && current.turns.size() == route.turns.size()) {
            // The route the watch follows, again: with street names the phone
            // found after sending it, or a copy. Only the names change, so no
            // alert repeats (docs/protocol.md).
            for (var i = 0; i < route.turns.size(); i++) {
                current.turns[i].name = route.turns[i].name;
            }
            storeRoute(message);
            return;
        }
        var config = message["cfg"];
        if (config instanceof Array && config.size() >= 4) {
            guidance.offRouteMetres = (config[0] as Number).toFloat();
            guidance.offRouteSeconds = config[1] as Number;
            guidance.alertMetres = (config[2] as Number).toFloat();
            autoReroute = (config[3] as Number) != 0;
            // A phone before 0.5 sends four values, always for a walk.
            var ride = config.size() >= 5 && (config[4] as Number) == 1;
            if (ride != riding) {
                riding = ride;
                loadZoom();
            }
            guidance.setRiding(ride);
            // A phone before 0.10 sends five values: SatIQ, as from a phone that wants it.
            setGpsOnly(config.size() >= 6 && (config[5] as Number) == 1);
        }
        var wasOff = guidance.isOffRoute || rerouting;
        var extra = guidance.walkedOffRoute + route.length - guidance.remainingWhenLeft;
        guidance.setRoute(route);
        rerouting = false;
        reroutesUnanswered = 0;
        _arrivalDismissed = false;
        setGps(true);
        if (hasFix) {
            handle(guidance.update(x, y, _lastFixTime), _lastFixTime);
        }
        storeRoute(message);
        if (announce) {
            showToast(wasOff ? "New route " + Format.difference(extra) : "Route received");
            Buzz.short();
        }
    }

    private function storeRoute(message as Dictionary) as Void {
        // Phone messages hold only storable values (docs/protocol.md).
        try {
            Application.Storage.setValue(KEY_ROUTE, message as Dictionary<Application.PropertyKeyType, Application.PropertyValueType>);
        } catch (e instanceof Lang.StorageFullException) {
            // The route lasts until the app closes; the hello asks for it again.
            System.println("route: storage full");
        }
    }

    //! Collects the chunks of a street set and switches to it once complete.
    //! Chunks of the set the watch already holds are resent copies (a hello
    //! that crossed the transfer) and are ignored, so it is not indexed twice.
    function addStreetChunk(message as Dictionary) as Void {
        var id = message["sid"];
        var seq = message["seq"];
        var total = message["of"];
        var data = message["data"];
        if (!(id instanceof Number) || !(seq instanceof Number) || !(total instanceof Number)
                || !(data instanceof String) || total < 1) {
            System.println("phone: ignored a malformed street chunk");
            return;
        }
        if (id == heldStreetsId()) {
            return;
        }
        if (id != _chunkSetId || _chunks.size() != total) {
            _chunkSetId = id;
            _chunks = new Array<String?>[total];
        }
        if (seq < 0 || seq >= total) {
            return;
        }
        _chunks[seq] = data;
        var complete = [] as Array<String>;
        for (var i = 0; i < total; i++) {
            var chunk = _chunks[i];
            if (chunk == null) {
                return;
            }
            complete.add(chunk);
        }
        storeStreets(id, complete);
        _chunkSetId = -1;
        _chunks = [] as Array<String?>;
        beginStreets(id, complete, true);
    }

    //! Keeps a complete street set for the next start. The set's key goes
    //! last and only after the old one is gone, so a write cut short never
    //! pairs one set's key with another set's chunks; chunks the old set had
    //! beyond the new count are deleted. When storage is full nothing is
    //! kept, and the set lasts until the app closes.
    private function storeStreets(id as Number, chunks as Array<String>) as Void {
        deleteStoredStreets(chunks.size());
        try {
            for (var i = 0; i < chunks.size(); i++) {
                Application.Storage.setValue(KEY_STREET_CHUNK + i, chunks[i]);
            }
            Application.Storage.setValue(KEY_STREETS, [id, chunks.size()]);
        } catch (e instanceof Lang.StorageFullException) {
            // The key was not written, so only the new chunks are there.
            System.println("streets: storage full");
            for (var i = 0; i < chunks.size(); i++) {
                Application.Storage.deleteValue(KEY_STREET_CHUNK + i);
            }
        }
    }

    //! Deletes the stored street set's key, and its chunks from number from
    //! on; the chunks before it are about to be overwritten.
    private function deleteStoredStreets(from as Number) as Void {
        var meta = Application.Storage.getValue(KEY_STREETS);
        Application.Storage.deleteValue(KEY_STREETS);
        if (meta instanceof Array && meta.size() == 2 && meta[1] instanceof Number) {
            for (var i = from; i < (meta[1] as Number); i++) {
                Application.Storage.deleteValue(KEY_STREET_CHUNK + i);
            }
        }
    }

    //! Indexes a complete street set and then draws it. With indexNow the
    //! first step runs at once, so a small set is ready at once; the rest
    //! takes a step every INDEX_MS. The current set is dropped first: two
    //! full sets do not fit in memory.
    private function beginStreets(id as Number, chunks as Array<String>, indexNow as Boolean) as Void {
        streets = null;
        _pendingStreets = null;
        _pendingStreets = Streets.fromChunks(id, chunks);
        if (indexNow) {
            indexStreets();
        }
        if (_pendingStreets != null && _indexTimer == null) {
            var timer = new Timer.Timer();
            timer.start(method(:indexStreets), INDEX_MS, true);
            _indexTimer = timer;
        }
    }

    //! Indexes the next part of the pending street set and switches to it
    //! once it is complete. The index timer calls it, and so do the tests.
    function indexStreets() as Void {
        var set = _pendingStreets;
        if (set != null && set.index(INDEX_POINTS)) {
            streets = set;
            _pendingStreets = null;
            WatchUi.requestUpdate();
        }
        if (_pendingStreets == null) {
            stopIndexTimer();
        }
    }

    //! Drops a street set that is still being indexed.
    private function cancelStreets() as Void {
        _pendingStreets = null;
        stopIndexTimer();
    }

    private function stopIndexTimer() as Void {
        var timer = _indexTimer;
        if (timer != null) {
            timer.stop();
            _indexTimer = null;
        }
    }

    //! True when a route message has every field the watch reads, of the
    //! right type: Monkey C's "as" casts are not checked at run time.
    private function isRouteMessage(message as Dictionary) as Boolean {
        var lat0 = message["lat0"];
        var lon0 = message["lon0"];
        var turns = message["turns"];
        if (!(message["id"] instanceof Number) || !(message["sid"] instanceof Number)
                || !(message["pts"] instanceof String) || !(message["dest"] instanceof String)
                || !(lat0 instanceof Double || lat0 instanceof Float)
                || !(lon0 instanceof Double || lon0 instanceof Float) || !(turns instanceof Array)) {
            return false;
        }
        for (var i = 0; i < turns.size(); i++) {
            var turn = turns[i];
            if (!(turn instanceof Array) || turn.size() < 3 || !(turn[0] instanceof Number)
                    || !(turn[1] instanceof Number) || !(turn[2] instanceof String)
                    || (turn.size() >= 5 && (!(turn[3] instanceof Number) || !(turn[4] instanceof Number)))) {
                return false;
            }
        }
        return true;
    }

    private function restore() as Void {
        var message = Application.Storage.getValue(KEY_ROUTE);
        if (!(message instanceof Dictionary)) {
            return;
        }
        applyRouteMessage(message as Dictionary, false);
        var meta = Application.Storage.getValue(KEY_STREETS);
        if (!(meta instanceof Array) || meta.size() != 2) {
            return;
        }
        var chunks = [] as Array<String>;
        for (var i = 0; i < (meta[1] as Number); i++) {
            var chunk = Application.Storage.getValue(KEY_STREET_CHUNK + i);
            if (!(chunk instanceof String)) {
                return;
            }
            chunks.add(chunk);
        }
        // Start-up has just decoded the route; the timer does all the indexing.
        beginStreets(meta[0] as Number, chunks, false);
    }

    private function handle(event as Number, time as Number) as Void {
        if (event == GuidanceEvent.TURN_SOON) {
            Buzz.turnSoon();
        } else if (event == GuidanceEvent.TURN_NOW || event == GuidanceEvent.MISSED_TURN) {
            Buzz.turnNow();
        } else if (event == GuidanceEvent.OFF_ROUTE) {
            Buzz.long();
        } else if (event == GuidanceEvent.BACK_ON_ROUTE) {
            rerouting = false;
            reroutesUnanswered = 0;
            Buzz.short();
        } else if (event == GuidanceEvent.ARRIVED) {
            Buzz.long();
            var link = _link;
            var route = guidance.route;
            if (link != null && route != null) {
                link.send({"t" => "arrived", "id" => route.id});
            }
            // Nothing on the arrival page follows the walker, so GPS rests
            // unless a recording needs it.
            gpsAfterRecording();
        }
    }

    //! Returns true when it asked the phone for a new route.
    private function requestRerouteIfDue(time as Number) as Boolean {
        if (!guidance.isOffRoute || guidance.hasArrived || !autoReroute || !isPhoneConnected()
                || time - _lastRerouteAt < rerouteWait()) {
            return false;
        }
        return sendReroute(time);
    }

    //! Seconds from the last reroute request to the next: 20, then 40, 80
    //! and 120 while the phone does not answer, so a phone whose routers
    //! fail is not asked every 20 s for the rest of the walk.
    function rerouteWait() as Number {
        var wait = REROUTE_INTERVAL_SECONDS;
        for (var i = 1; i < reroutesUnanswered && wait < MAX_REROUTE_INTERVAL_SECONDS; i++) {
            wait *= 2;
        }
        return wait < MAX_REROUTE_INTERVAL_SECONDS ? wait : MAX_REROUTE_INTERVAL_SECONDS;
    }

    //! Sends the position and heading to the phone, which answers with a new
    //! route. Returns false without a route or a GPS fix.
    private function sendReroute(time as Number) as Boolean {
        var route = guidance.route;
        var grid = projection;
        var link = _link;
        if (route == null || grid == null || link == null || !hasFix) {
            return false;
        }
        _lastRerouteAt = time;
        reroutesUnanswered++;
        rerouting = true;
        var degrees = grid.toDegrees(x, y);
        var bearing = Math.toDegrees(heading).toNumber();
        link.send({
            "t" => "reroute",
            "id" => route.id,
            "lat" => degrees[0],
            "lon" => degrees[1],
            "hdg" => (bearing + 360) % 360
        });
        return true;
    }

    private function sendHello() as Void {
        var link = _link;
        if (link != null) {
            link.send(helloMessage());
        }
    }

    //! The hello: the ids the watch holds, its version, and the chunks it has
    //! of a street set still arriving, so the phone resends only the rest.
    function helloMessage() as Dictionary {
        var route = guidance.route;
        var hello = {
            "t" => "hello",
            "id" => route == null ? -1 : route.id,
            "sid" => heldStreetsId(),
            "v" => version()
        };
        if (_chunkSetId >= 0) {
            var have = [] as Array<Number>;
            for (var i = 0; i < _chunks.size(); i++) {
                if (_chunks[i] != null) {
                    have.add(i);
                }
            }
            hello["psid"] = _chunkSetId;
            hello["have"] = have;
        }
        return hello;
    }

    //! The id of the complete street set the watch holds, or -1. A set still
    //! being indexed counts: it has arrived, and the phone need not resend it.
    private function heldStreetsId() as Number {
        var pending = _pendingStreets;
        var set = pending != null ? pending : streets;
        return set == null ? -1 : set.id;
    }

    //! Seconds since the watch started; only differences matter.
    private function now() as Number {
        return System.getTimer() / 1000;
    }
}
