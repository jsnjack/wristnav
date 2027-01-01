import Toybox.Activity;
import Toybox.Application;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Time;
import Toybox.Time.Gregorian;
import Toybox.Timer;
import Toybox.Weather;
import Toybox.WatchUi;

//! What a free ride's bottom line shows, which decides its colours.
module FreeLine {
    enum {
        PLACE = 0,
        WARNING = 1,
        TOAST = 2
    }
}

//! The pages BACK goes round while navigating (NavController.pageAfter).
module Page {
    enum {
        MAP = 0,
        STATION = 1,
        RIDE = 2,
        DATA = 3
    }
}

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
    //! Retry after this long without a new position during a ride.
    const GPS_GAP_MS = 30000;
    //! Without a fix for this long, the screen says GPS is lost.
    static const GPS_LOST_MS = 10000;
    //! The warning when neither the watch nor the phone has a position.
    const NO_GPS = "No GPS";
    //! Before its first fix, a silent GPS restarts at most this often. A
    //! restart ends the search for satellites, which begins again: with one
    //! every 2 minutes the first fix of 22 December 2026 took 7 minutes, and
    //! came 3 s before the next (docs/navigation.md, "GPS").
    const GPS_RESTART_MS = 600000;
    //! After a fix, a GPS that went silent for GPS_GAP_MS restarts at most
    //! this often. The recoveries in the logs of December 2026 came 115 s
    //! and 157 s after a restart, so with one every 3 minutes a slightly
    //! slower search would be cut off; waiting GPS_RESTART_MS left a ride of
    //! 23 December without GPS to its end.
    const GPS_REGAIN_MS = 300000;
    //! Allow longer to get a position before the first usable fix.
    const GPS_SILENT_MS = 60000;
    //! GPS switches on or off at most once in this time, and not in the
    //! moment a recording ends: after GPS went off, on and off at once, the
    //! FR255 later sent no fixes at all (docs/navigation.md, "GPS").
    const GPS_SETTLE_MS = 2000;
    //! After a walk GPS stays on until the app closes, at most this long:
    //! the three times the FR255's GPS stopped working, it had gone off on
    //! the summary page, seconds before the app closed (docs/navigation.md,
    //! "GPS").
    const GPS_SUMMARY_MS = 120000;
    //! Warn after a prolonged loss, including one in mid-ride. A search
    //! on 22 December took 7 minutes even with a working receiver.
    const GPS_STUCK_MS = 480000;
    //! The watch normally sends one fix per second. Allow a missed second,
    //! but never give up a working backup for one isolated or poor fix.
    const GPS_RECOVERY_FIXES = 3;
    const GPS_RECOVERY_GAP_MS = 2500;
    //! Ask the phone after this long without a usable watch position.
    const PHONE_GPS_AFTER_MS = 15000;
    const PHONE_GPS_RETRY_MS = 10000;
    const PHONE_GPS_RENEW_MS = 20000;
    //! Positions from the phone come every few seconds; without one for this
    //! long the screen says GPS is lost. One older than this is not used.
    const PHONE_GPS_LOST_MS = 20000;
    //! The two devices' clocks can differ slightly, and "at" uses whole seconds.
    const PHONE_CLOCK_SKEW_SECONDS = 2;
    //! The distance by the phone's positions grows in steps of this many
    //! metres, so their wander at a standstill does not count.
    const PHONE_STEP_METRES = 8.0f;
    //! Once the watch's own GPS is back, its distance counts alone after this.
    const PHONE_SETTLE_MS = 5000;
    //! The timer's period: the GPS ring turns on each tick, and every
    //! PHONE_CHECK_MS the phone check runs.
    const TICK_MS = 1000;
    const HEARTBEAT_CHECKS = 12;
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
    const TURN_OFF_MAP_PIXELS = 111.0f;
    //! Standing still, GPS fixes wander a few metres; the map follows only a
    //! move this big. The walker may lag this much when setting off.
    const STILL_METRES = 4.0f;
    //! Map scales in pixels per metre; DOWN moves left, UP moves right.
    //! The closest is also the junction view's limit.
    const ZOOMS = [0.35f, 0.5f, 0.75f, 1.1f, 1.6f, 2.4f] as Array<Float>;
    //! A walker sees about 100 m ahead; a rider about 150 m, which is 21 s at 25 km/h.
    const DEFAULT_ZOOM = 3;
    const DEFAULT_RIDE_ZOOM = 2;
    //! Junction view: from the first turn alert the map zooms in so the turn
    //! sits JUNCTION_PIXELS above the walker (60 % of the map ahead), up to
    //! the closest zoom, which holds until JUNCTION_AFTER_METRES past the
    //! turn. The chosen zoom stays as it is (docs/navigation.md).
    const JUNCTION_PIXELS = 100.0f;
    const JUNCTION_AFTER_METRES = 20.0f;
    //! The seventh "cfg" value: the screens' colours.
    const COLOURS_AUTO = 0;
    const COLOURS_DARK = 1;
    const COLOURS_LIGHT = 2;
    //! Auto without sunrise and sunset times: light from 7:00 to 19:00.
    const DAY_START_HOUR = 7;
    const DAY_END_HOUR = 19;
    //! The summary page closes this long after History has the walk's
    //! summary (finishWalk), and tries to send it again this often until then.
    const SUMMARY_EXIT_MS = 10000;
    const SUMMARY_RETRY_MS = 15000;
    //! It stays open this long at most while the phone gets the watch's log
    //! (sendLog); what is left goes after the next trip.
    const LOG_EXIT_MS = 60000;
    //! At most this many summaries wait for the phone; a newer one pushes out
    //! the oldest. One with a full track takes about 4 KB, and Storage takes
    //! up to 32 KB a value.
    const MAX_UNSENT = 5;
    //! A summary names at most this many routes: the first and the latest.
    const MAX_WALK_IDS = 40;
    //! A street set is indexed this many points at a time (a street counts 3
    //! more), one step every INDEX_MS. A full set in one go trips the watchdog;
    //! a step is under half of what one call can do (docs/streets.md).
    const INDEX_POINTS = 500;
    const INDEX_MS = 50;
    //! A street chunk of 2,400 bytes from a phone before 0.17 holds at most
    //! this many points: room for a set whose message has no point count "n".
    const CHUNK_POINTS = 600;
    //! A set's point count "n" is believed up to this; the phone's 32 KB
    //! sets hold at most about 8,000 points (docs/streets.md).
    const MAX_SET_POINTS = 10000;
    //! The watch asks the phone for a ride's departures from this long before
    //! the one it follows leaves until the walker gets off: every
    //! DEPARTURES_SECONDS, and twice as often close to its time.
    const DEPARTURES_AHEAD_SECONDS = 900;
    const DEPARTURES_SECONDS = 60;
    const DEPARTURES_SOON_SECONDS = 120;
    //! The ride page's list of stops has this many rows, and follows the
    //! vehicle again this long after UP or DOWN scrolled it.
    const STOP_ROWS = 3;
    //! With this few later departures left in the list, the phone sends more.
    const MORE_ROWS = 3;
    //! The sensors run from this far before a station's stop.
    const STATION_METRES = 300.0f;
    //! The departures open by themselves this far before a station's stop,
    //! which lies at the platform: about where the walker sees the entrance.
    const OPEN_METRES = 200.0f;
    //! At a stop in the street they open once the walker stands still this
    //! close to it: the stop the planner knows may lie across the road.
    const WAIT_METRES = 150.0f;
    const WAIT_SPEED = 0.5f;
    const WAIT_SECONDS = 8;
    //! On the map the next departure replaces the arrival time from here.
    const SOON_METRES = 1000.0f;
    //! The buttons' names show this long, and by themselves this often on each page.
    const NAMES_SECONDS = 3;
    const NAMES_TIMES = 3;
    //! The phone has this long to answer "Other ways".
    const OPTIONS_SECONDS = 30;
    //! A step in metres, for the way left to the next stairs.
    const STEP_METRES = 0.7f;
    const SCROLL_SECONDS = 15;

    const KEY_ROUTE = "route";
    const KEY_STREETS = "streets";
    const KEY_STREET_CHUNK = "streets.";
    //! Walking and riding keep their own zoom.
    const KEY_ZOOM = "zoom";
    const KEY_RIDE_ZOOM = "zoom.ride";
    //! The "stop" messages with the summaries of walks History does not have yet, oldest first.
    const KEY_SUMMARIES = "summaries";
    //! Until 0.33 the watch kept one such message under this key, which start-up moves.
    const KEY_SUMMARY = "summary";
    //! True when the last free recording was a ride, which the free menu then offers first.
    const KEY_FREE_RIDE = "free.ride";
    //! How often the buttons' names showed by themselves, by page.
    const KEY_NAMES = "names";
    //! The log's lines the phone did not get (LogBook).
    const KEY_LOG = "log";
    //! A free ride's grid moves to the rider once they are this far from its
    //! origin, before int16 metres (GRID_REACH_METRES) run out.
    const FREE_REACH_METRES = 30000.0f;
    //! How far from its origin a grid can hold a point: int16 metres.
    const GRID_REACH_METRES = 32700.0f;
    //! A free ride asks the phone "here" every HERE_METRES, after a turn
    //! once HERE_TURN_METRES on, and never within HERE_MIN_SECONDS of the last.
    const HERE_METRES = 100.0f;
    const HERE_TURN_METRES = 25.0f;
    const HERE_TURN_RADIANS = 1.05f;
    const HERE_MIN_SECONDS = 5;
    //! The street from the phone is dropped this far from where it was asked.
    const STREET_STALE_METRES = 150.0f;
    //! A free ride's bottom line gives the way back from this far.
    const START_LINE_METRES = 50.0f;
    //! A walk announces a landmark this near, once.
    const LANDMARK_METRES = 40.0f;
    const MAX_ANNOUNCED = 30;

    public var guidance as Guidance = new Guidance();
    //! What the watch feels near stations and aboard.
    public var feel as Feel = new Feel();
    //! The way through the station shows instead of the timetable or the map.
    public var stationPage as Boolean = false;
    //! The ride's own page shows rather than the map: the departures on the
    //! way to a stop and at it, and the stops on board. It opens by itself
    //! near a station and at every stop; BACK leaves and returns.
    public var ridePage as Boolean = false;
    // Until when the buttons' names show, as now() counts; -1 for not.
    private var _namesUntil as Number = -1;
    // The names, the lit button's word and the GPS sign at the last look (tick).
    private var _cuesDrawn as String = "";
    //! The trips "Other ways" offers, [leaves, arrives, lines, platform] each,
    //! and that the walker waits for them.
    public var options as Array<Array> = [] as Array<Array>;
    private var _optionsAskedAt as Number = -1;
    // The ride whose departures opened by themselves on the way to it.
    private var _openedRide as Number = -1;
    // Since when the walker stands still near the stop (epochNow); -1 while they walk.
    private var _stillSince as Number = -1;
    // The way after a ride with another train than planned (stationWay).
    private var _otherTrain as Number = -1;
    //! The ride whose stop the walker missed, until they are back there.
    public var missed as Ride? = null;
    //! The phone's trial setting: floors and stops the watch feels count.
    public var feelCounts as Boolean = false;
    //! The way when the train leaves from another platform than planned.
    private var _bareWay as StationWay? = null;
    private var _wasHeld as Boolean = false;
    private var _shownWay as Number = -1;
    private var _sentAnchor as Number = 0;
    private var _stopsNoted as Number = 0;
    //! The last departure known when the walker asked the phone for more.
    private var _askedAfter as Number = 0;
    public var track as Track = new Track();
    public var recorder as Recorder = new Recorder();
    public var projection as Geo.Projection? = null;
    //! The grid of a walk that was stopped; a new walk on the same grid, one
    //! the phone planned to replace it, carries its track on.
    private var _endedGrid as Geo.Projection? = null;
    //! The street set the map draws.
    public var streets as Streets? = null;
    //! The grid can retain the last point even after its source stops.
    public var hasFix as Boolean = false;
    //! GPS has supplied a fix since we started searching, with or without a route.
    public var gpsReady as Boolean = false;
    //! GPS should run: it does from start-up until the walk ends. On the
    //! summary page nothing needs it, and it goes off as the app closes
    //! (GPS_SUMMARY_MS; docs/navigation.md, "GPS"). gpsRunning says
    //! whether it does; applyGps brings the two together.
    public var gpsOn as Boolean = true;
    //! Location events are on.
    public var gpsRunning as Boolean = false;
    //! Neither source can guide after a prolonged loss (checkStuck).
    public var gpsStuck as Boolean = false;
    //! Phone GPS guides while the watch searches or confirms recovery.
    public var fromPhone as Boolean = false;
    //! The phone's speed at its last position, in metres per second.
    public var phoneSpeed as Float = 0.0f;
    //! start() ran, so applyGps switches the real GPS; unit tests never do.
    private var _gpsStarted as Boolean = false;
    //! The data page instead of the map, toggled by BACK.
    public var showData as Boolean = false;
    public var x as Float = 0.0f;
    public var y as Float = 0.0f;
    //! Direction of travel in radians clockwise from north.
    public var heading as Float = 0.0f;
    //! From the phone's answer to "here" during a free ride ("" when
    //! unknown): the street, and the neighbourhood or town.
    public var freeStreet as String = "";
    public var freeArea as String = "";
    //! The landmarks near a free walk, and those already announced.
    private var _landmarkNames as Array<String> = [] as Array<String>;
    private var _landmarkLats as Array<Double> = [] as Array<Double>;
    private var _landmarkLons as Array<Double> = [] as Array<Double>;
    private var _announced as Array<String> = [] as Array<String>;
    //! How many "here" requests went out; tests read it.
    public var heresAsked as Number = 0;
    // Where (grid) and when (the fix's time) the last "here" went, and the heading then.
    private var _hereX as Float = 0.0f;
    private var _hereY as Float = 0.0f;
    private var _hereHeading as Float = 0.0f;
    private var _hereTime as Number = -1;
    private var _hereId as Number = -1;
    private var _freeId as Number = -1;
    // Where the request was that the current street answers.
    private var _streetX as Float = 0.0f;
    private var _streetY as Float = 0.0f;
    private var _hasHeading as Boolean = false;
    public var rerouting as Boolean = false;
    public var autoReroute as Boolean = true;
    //! The route is for a bike (the fifth "cfg" value): earlier alerts, its
    //! own zoom, speed instead of pace, and a ride recording.
    public var riding as Boolean = false;
    //! The speed that starts the time left, in metres per second: the
    //! phone's for the route (the eighth "cfg" value), or else the mode's
    //! average (Format.travelSpeed).
    public var usualSpeed as Float = Format.WALKING_SPEED;
    public var zoomIndex as Number = DEFAULT_ZOOM;
    //! COLOURS_AUTO, COLOURS_DARK or COLOURS_LIGHT, from the phone's settings.
    public var colours as Number = COLOURS_AUTO;
    //! The screens use light colours now (updateColours).
    public var light as Boolean = false;
    public var toast as String? = null;
    //! Set by the demo build, which has no phone.
    public var phoneOverride as Boolean? = null;
    //! The walk ended (finishWalk): the summary page shows until a button
    //! is pressed, or SUMMARY_EXIT_MS after the phone has the summary.
    public var ended as Boolean = false;
    //! The summary of the walk that ended ("sum", docs/protocol.md).
    public var summary as Dictionary? = null;
    //! The phone's History has the summary of the walk that ended ("got").
    public var summarySent as Boolean = false;
    //! When the summary was last sent or tried, or reached History (millis).
    private var _summaryAt as Number = 0;
    //! A part of the watch's log is on its way to the phone, or one failed.
    private var _logOnItsWay as Boolean = false;
    private var _logFailed as Boolean = false;
    //! When the walk ended (millis), for the hint on the summary page.
    private var _endedAt as Number = 0;
    //! The "stop" messages with summaries History does not have yet, oldest
    //! first, also in storage. Every hello carries the oldest until the
    //! phone answers "got": Connect IQ reports a message delivered once
    //! Garmin Connect has it, even when the phone app is not running.
    private var _unsent as Array<Dictionary> = [] as Array<Dictionary>;
    // The "end" of the summary in a "stop" on its way, so it does not go twice at once.
    private var _sendingEnd as Number = -1;
    // The recording, for its summary: when it began (seconds since 1970),
    // the routes it followed, the latest destination, the seconds aboard
    // public transport and since when the walker is aboard (-1 when not),
    // and when the walker arrived (-1 before).
    private var _walkStart as Number = 0;
    private var _walkIds as Array<Number> = [] as Array<Number>;
    private var _walkDestination as String = "";
    // Where the recording began, its first fix, for the way back.
    private var _startLat as Double = 0.0d;
    private var _startLon as Double = 0.0d;
    private var _hasStart as Boolean = false;
    // The free ride's warning that the way back ends after sunset, given once.
    private var _sunsetWarned as Boolean = false;
    // Today's sunset (seconds since 1970, null without the watch's weather)
    // and the minute it was worked out in.
    private var _sunset as Number? = null;
    private var _sunsetMinute as Number = -1;
    private var _aboardSeconds as Number = 0;
    private var _aboardSince as Number = -1;
    // The rides taken, as "rides" of the summary lists them, and the one the
    // walker is on.
    private var _ridesTaken as Array<Array> = [] as Array<Array>;
    private var _aboardRide as Ride? = null;
    private var _arrivedAt as Number = -1;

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
    //! The recording was paused for a ride on public transport, and goes
    //! on when the walker gets off (handleRide).
    private var _ridePaused as Boolean = false;
    //! Unit tests and the demo move the wall clock with this many seconds.
    public var clockShift as Number = 0;
    //! Unit tests move millis() on with this.
    public var timerShift as Number = 0;
    private var _timerBase as Number = System.getTimer();
    //! The minute the screen last showed: every page has the time of day, so
    //! a tick redraws it once a minute.
    private var _shownMinute as Number = -1;
    private var _shownSecond as Number = -1;
    private var _pendingSecond as Number = -1;
    private var _rideRefresh as Number = -1;
    //! How far UP and DOWN moved the list of stops, until when (now()) it
    //! stays there, and the stretch the ride page last showed (stretchDone).
    private var _stopScroll as Number = 0;
    private var _scrollUntil as Number = -1;
    private var _shownStretch as Number = 0;
    //! When the phone was last asked for departures (epochNow).
    private var _departuresAskedAt as Number = 0;
    private var _chunkSetId as Number = -1;
    private var _chunks as Array<String?> = [] as Array<String?>;
    private var _indexTimer as Timer.Timer? = null;
    // What the last redraw after a fix showed.
    private var _drawnX as Float = 0.0f;
    private var _drawnY as Float = 0.0f;
    private var _drawnHeading as Float = 0.0f;
    private var _drawnState as Number = -1;
    // Last-known positions count as events, but cannot keep GPS alive.
    private var _gpsEvents as Number = 0;
    private var _gpsAccuracy as Number = -1;
    private var _lastGpsEventMs as Number = 0;
    private var _lastWatchPositionMs as Number = 0;
    private var _checks as Number = 0;
    // For the heartbeat's measurements: fixes since it and how many of them
    // redrew, the frames drawn, their total and longest time in ms, and when
    // the last reroute request went (millis).
    private var _fixes as Number = 0;
    private var _fixRedraws as Number = 0;
    private var _frames as Number = 0;
    private var _frameMs as Number = 0;
    private var _frameMaxMs as Number = 0;
    private var _rerouteAskedMs as Number = 0;
    //! Timer ticks since start-up; the GPS ring turns with them.
    public var ticks as Number = 0;
    // When the last fix came (millis), whether the screen shows GPS
    // as lost, and when GPS last restarted.
    private var _lastGoodFixMs as Number = 0;
    private var _wasLost as Boolean = false;
    private var _lastRestartMs as Number = -GPS_RESTART_MS;
    // A restart waits for the previous switch or the recording's end to settle.
    private var _gpsChangedMs as Number = -GPS_SETTLE_MS;
    private var _gpsRestart as Boolean = false;
    private var _gpsFirstOnMs as Number = -1;
    // Last usable watch fix, consecutive usable fixes and events since that fix.
    private var _ownFixMs as Number = -1;
    private var _ownStreak as Number = 0;
    // Keep the most recent usable point while the phone still guides.
    // Its monotonic timestamp is _ownFixMs, even when a poor fix follows.
    private var _heldAt as Number = -1;
    private var _heldLat as Double = 0.0d;
    private var _heldLon as Double = 0.0d;
    private var _heldHeading as Float? = null;
    private var _heldSpeed as Float = 0.0f;
    private var _catchingUp as Boolean = false;
    private var _resumedAt as Number = -1;
    private var _eventsSinceFix as Number = 0;
    // Measurement time of the last accepted phone fix, in epoch seconds.
    private var _lastPhoneAt as Number = -1;
    // The phone's GPS: when the watch began to ask for it (-1: it does not),
    // when it last asked, and when the phone last answered at all, and
    // whether it said that its app must be opened.
    private var _phoneGpsSince as Number = -1;
    private var _phoneGpsAskedMs as Number = 0;
    private var _phoneGpsHeardMs as Number = -1;
    private var _phoneGpsBlocked as Boolean = false;
    private var _phoneGpsTold as Boolean = false;
    // The phone said that its power saving stops its GPS while its screen is off.
    private var _phoneSavesPower as Boolean = false;
    private var _savingTold as Boolean = false;
    // What GPS did during this recording, for the phone's gps.log, and
    // whether the watch's own GPS has no fix there (noteOwnFix, checkOwnFix).
    private var _diagnostics as RideDiagnostics?;
    private var _timeline as GpsTimeline = new GpsTimeline();
    private var _ownLost as Boolean = true;
    //! How many requests for the phone's position went out; tests read it.
    public var phoneGpsAsks as Number = 0;
    // The distance the activity missed while the watch had no GPS (metres,
    // _missedMetres), and the stretch being measured (_measuring): its length
    // by every position, the activity's own distance when it began, and when
    // the watch's own GPS came back (-1: not yet). Then the last position
    // counted and the activity's distance there.
    private var _missedMetres as Float = 0.0f;
    private var _measuring as Boolean = false;
    private var _stretchMetres as Float = 0.0f;
    private var _stretchElapsed as Float = 0.0f;
    private var _ownBackMs as Number = -1;
    private var _hasLast as Boolean = false;
    private var _lastLat as Double = 0.0d;
    private var _lastLon as Double = 0.0d;
    private var _lastElapsed as Float = 0.0f;
    // The scale of the last redraw after a fix: the junction view changes it.
    private var _drawnScale as Float = 0.0f;
    private var _drawnTurn as Float = 0.0f;
    private var _drawnAt as Number = -2;
    private var _deferredMs as Number = -1;
    private var _drawing as Boolean = false;
    private var _readActivity as Boolean = false;
    private var _frameInfo as Activity.Info? = null;

    function initialize() {
    }

    //! Starts GPS and the phone link, and restores the last route and a
    //! summary the phone did not get.
    function start() as Void {
        loadZoom();
        // GPS starts before anything that can start a recording, the stored
        // route or one the phone sent while the app was closed, as in the
        // SDK's RecordSample.
        _gpsStarted = true;
        applyGps(millis());
        loadUnsent();
        loadLog();
        restore();
        updateColours();
        _link = new PhoneLink(method(:onMessage));
        // One timer for both checks: the device allows only a few at once.
        var timer = new Timer.Timer();
        timer.start(method(:firstPhoneCheck), FIRST_HELLO_MS, false);
        _phoneTimer = timer;
        Demo.start(self);
    }

    //! Stops GPS and ends a walk that is still being recorded.
    function stop() as Void {
        // Only when location events are on: a summary page open for longer
        // than GPS_SUMMARY_MS has switched them off already.
        if (gpsRunning) {
            Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:onPosition));
            gpsRunning = false;
            Log.line("gps: off as the app stops");
        }
        var timer = _phoneTimer;
        if (timer != null) {
            timer.stop();
        }
        cancelStreets();
        // The menu ends a walk (finishWalk). When the system closes the
        // app, the walk goes to the phone only, as with End walk: the next
        // hello carries its summary, since the app has no time to send it.
        if (recorder.hasSession()) {
            keepSummary(summaryMessage(false));
            _diagnostics = null;
            recorder.discard();
            Log.line("recording: ended as the app stops, kept for the phone");
        }
        storeLog();
    }

    //! Turns GPS on or off, now or, within GPS_SETTLE_MS of the last
    //! change, on a later tick (applyGps).
    function setGps(on as Boolean) as Void {
        gpsOn = on;
        applyGps(millis());
    }

    //! Runs every second from tick: restarts a quiet GPS, and makes a change
    //! that had to wait.
    function checkGps(time as Number) as Void {
        var d = _diagnostics;
        if (d != null) {
            d.advance(time);
        }
        useHeldFix(time);
        checkOwnFix(time);
        restartGpsIfQuiet(time);
        applyGps(time);
        checkStuck(time);
    }

    //! Adds to the recording's GPS timeline, which goes to the phone with
    //! the summary.
    private function noteGps(what as String) as Void {
        _timeline.add(Log.clock(), what);
    }

    //! The phone can be guiding throughout a watch outage. Record the
    //! receiver's quality independently of the position on the screen.
    private function checkOwnFix(time as Number) as Void {
        if (!_ownLost && !ended && time - _ownFixMs >= GPS_LOST_MS) {
            _ownLost = true;
            noteGps("lost watch " + (time - _ownFixMs) / 1000 + "s, " + _eventsSinceFix
                + " events, quality " + Position.getInfo().accuracy);
        }
    }

    //! Restarts of the subscription do not count as a recovery. A fresh
    //! phone fix hides the warning until both sources are stale again.
    private function checkStuck(time as Number) as Void {
        var since = _ownFixMs >= 0 ? _ownFixMs : _gpsFirstOnMs;
        if (gpsStuck || !gpsOn || since < 0 || time - since < GPS_STUCK_MS
                || !gpsSearching() || !needsGpsWarning()) {
            return;
        }
        gpsStuck = true;
        Log.line("gps: no usable watch fix for " + (time - since) / 1000 + " s, no backup");
        noteGps("stuck");
        if (!_phoneGpsTold && !_savingTold) {
            Buzz.long();
            Buzz.light();
        }
        WatchUi.requestUpdate();
    }

    //! Switches GPS on or off as gpsOn asks, or off for a restart, at most
    //! once every GPS_SETTLE_MS: a restart switches it on again on a later
    //! tick. On the summary page a running GPS stays on until the app stops
    //! (stop), at most GPS_SUMMARY_MS. Unit tests, which never call start(),
    //! change only the state.
    function applyGps(time as Number) as Void {
        if (time - _gpsChangedMs < GPS_SETTLE_MS || (gpsRunning && ended && time - _endedAt < GPS_SUMMARY_MS)) {
            return;
        }
        if (gpsRunning && (!gpsOn || _gpsRestart)) {
            gpsRunning = false;
            _gpsRestart = false;
            _gpsChangedMs = time;
            noteGps("off");
            if (_gpsStarted) {
                Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:onPosition));
                Log.line("gps: off");
            }
        } else if (!gpsRunning && gpsOn) {
            gpsRunning = true;
            _gpsChangedMs = time;
            // A gap counts from here.
            _lastWatchPositionMs = time;
            _ownStreak = 0;
            if (_gpsFirstOnMs < 0) {
                _gpsFirstOnMs = time;
            }
            if (_gpsStarted) {
                enableGps();
            }
        }
    }

    //! The satellite choice stays the same through retries.
    function gpsConfiguration() as Position.Configuration? {
        if (!(Position has :hasConfigurationSupport)) {
            return null;
        }
        if ((Position has :CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5)
                && Position.hasConfigurationSupport(Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5)) {
            return Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5;
        }
        if (Position.hasConfigurationSupport(Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1)) {
            return Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1;
        }
        return null;
    }

    private function enableGps() as Void {
        var configuration = gpsConfiguration();
        if (configuration == null) {
            Position.enableLocationEvents(Position.LOCATION_CONTINUOUS, method(:onPosition));
            Log.line("gps: on, system default");
            noteGps("on, system default");
            return;
        }
        var name = configuration == Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1
            ? "all systems L1" : "all systems L1+L5";
        Position.enableLocationEvents({
            :acquisitionType => Position.LOCATION_CONTINUOUS,
            :configuration => configuration
        }, method(:onPosition));
        Log.line("gps: on, " + name);
        noteGps("on, " + name);
    }

    //! The screens show the GPS ring before the first fix and after one expires.
    function gpsSearching() as Boolean {
        return gpsOn && (!gpsReady || gpsLost());
    }

    //! A watch fix lasts 10 seconds, a phone fix 20 seconds from measurement.
    function gpsLost() as Boolean {
        return gpsOn && gpsReady && millis() - _lastGoodFixMs >= (fromPhone ? PHONE_GPS_LOST_MS : GPS_LOST_MS);
    }

    //! Only a fresh point on the current grid can guide or start a reroute.
    function hasFreshFix() as Boolean {
        return hasFix && gpsOn && gpsReady && !gpsLost() && !isPaused();
    }

    //! An event with a cached position cannot postpone a retry indefinitely.
    //! Keep searching if the watch still delivers real, even poor, positions.
    private function restartGpsIfQuiet(time as Number) as Void {
        var hadFix = _ownFixMs >= 0;
        if (!gpsRunning || !gpsOn || _gpsRestart
                || time - _lastRestartMs < (hadFix ? GPS_REGAIN_MS : GPS_RESTART_MS)
                || time - _lastWatchPositionMs < (hadFix ? GPS_GAP_MS : GPS_SILENT_MS)) {
            return;
        }
        var gap = (time - _lastWatchPositionMs) / 1000;
        var reason = _lastGpsEventMs > _lastWatchPositionMs ? "no position" : "silent";
        Log.line("gps: restarting after " + gap + " s, " + reason);
        noteGps("retry " + gap + "s " + reason + ", quality " + Position.getInfo().accuracy);
        var d = _diagnostics;
        if (d != null) {
            d.retry(time);
        }
        _lastRestartMs = time;
        _gpsRestart = true;
        applyGps(time);
    }

    //! Ask during a recording after PHONE_GPS_AFTER_MS without a usable
    //! watch fix. Keep asking until recovery, a pause or public transport.
    private function needsPhoneGps(time as Number) as Boolean {
        if (!gpsOn || ended || !recorder.isRecording() || !guidance.needsPosition()) {
            return false;
        }
        if (_phoneGpsSince >= 0 && _ownStreak < GPS_RECOVERY_FIXES) {
            return true;
        }
        var since = _ownFixMs >= 0 ? _ownFixMs : _gpsFirstOnMs;
        return since >= 0 && time - since >= PHONE_GPS_AFTER_MS;
    }

    private function diagnosticPhase() as Number {
        if (isPaused()) {
            return RideDiagnostics.PAUSED;
        }
        return _ridePaused || !guidance.needsPosition() ? RideDiagnostics.TRANSIT : RideDiagnostics.ACTIVE;
    }

    //! Runs every second from tick: asks the phone for its position while the
    //! watch needs it ("pos", docs/protocol.md), and tells it once to stop. A
    //! lost "stop" does no harm: the phone stops when no request comes.
    function checkPhoneGps(time as Number) as Void {
        var d = _diagnostics;
        if (d != null) {
            d.phase(time, diagnosticPhase());
        }
        if (_measuring && (!recorder.isRecording() || (_ownBackMs >= 0 && time - _ownBackMs >= PHONE_SETTLE_MS))) {
            settleDistance();
        }
        if (!needsPhoneGps(time)) {
            if (_phoneGpsSince >= 0) {
                _phoneGpsSince = -1;
                _heldAt = -1;
                _catchingUp = false;
                _phoneGpsBlocked = false;
                _phoneSavesPower = false;
                _savingTold = false;
                _phoneGpsTold = false;
                if (fromPhone) {
                    // The map still holds phone coordinates. A watch fix we
                    // held back during recovery must not refresh that point.
                    fromPhone = false;
                    guidance.lagSeconds = 0.0f;
                    gpsReady = false;
                    if (d != null) {
                        d.source(time, -1, false);
                    }
                }
                Log.line("phone gps: not needed");
                noteGps("phone off");
                sendPhoneGps(false);
                WatchUi.requestUpdate();
            }
            return;
        }
        var first = _phoneGpsSince < 0;
        if (first) {
            _phoneGpsSince = time;
            _phoneGpsHeardMs = -1;
            Log.line("phone gps: asking, no usable watch fix");
            noteGps("phone asked");
        }
        var wait = _phoneGpsHeardMs >= 0 && !_phoneGpsBlocked ? PHONE_GPS_RENEW_MS : PHONE_GPS_RETRY_MS;
        if (first || time - _phoneGpsAskedMs >= wait) {
            _phoneGpsAskedMs = time;
            phoneGpsAsks++;
            if (d != null) {
                d.asked(time);
            }
            sendPhoneGps(true);
        }
        if (!_savingTold && phoneSavesPower()) {
            _savingTold = true;
            Buzz.long();
            Buzz.light();
            WatchUi.requestUpdate();
        } else if (!_phoneGpsTold && !phoneSavesPower() && phoneGpsNeedsApp()) {
            // Once: only the walker can open it.
            _phoneGpsTold = true;
            Log.line("phone gps: asking the walker to open the phone app");
            Buzz.long();
            Buzz.light();
            WatchUi.requestUpdate();
        }
    }

    private function sendPhoneGps(on as Boolean) as Void {
        var link = _link;
        if (link != null && PhoneLink.isConnected()) {
            var request = {"t" => "pos", "on" => on ? 1 : 0} as Dictionary;
            var d = _diagnostics;
            if (d != null) {
                request["rs"] = _walkStart;
                if (on) {
                    request["loss"] = d.losses;
                    request["why"] = d.cause();
                }
            }
            link.send(request);
        }
    }

    //! True when only opening the phone app brings a position: it is in
    //! reach, but did not answer, or said that Android keeps it from its GPS.
    function phoneGpsNeedsApp() as Boolean {
        if (_phoneGpsSince < 0 || !isPhoneConnected() || !gpsSearching()) {
            return false;
        }
        var time = millis();
        return _phoneGpsBlocked || time - (_phoneGpsHeardMs >= 0 ? _phoneGpsHeardMs : _phoneGpsSince) >= 2 * PHONE_GPS_RENEW_MS
            || (_phoneGpsHeardMs < 0 && time - _phoneGpsSince >= PHONE_GPS_RETRY_MS);
    }

    //! True when no position comes because the phone saves power: Android
    //! then keeps its GPS off while the screen is off, and only the walker
    //! can change that.
    function phoneSavesPower() as Boolean {
        return _phoneSavesPower && isPhoneConnected() && gpsSearching();
    }

    //! Keep warning on an uncertain approach until the stop or boarding.
    private function needsGpsWarning() as Boolean {
        return guidance.needsPosition() && (!recorder.hasSession() || recorder.isRecording());
    }

    //! What to do about a missing GPS, for the screens, "No GPS" when the
    //! walker can do nothing, or null. A restart of the watch is no advice.
    function gpsHint() as String? {
        if (!needsGpsWarning()) {
            return null;
        }
        if (phoneSavesPower()) {
            return "Phone saves power";
        }
        if (phoneGpsNeedsApp()) {
            return "Phone app not open";
        }
        return gpsStuck && gpsSearching() ? NO_GPS : null;
    }

    //! Takes the phone's position, or its word that it has none yet ("st" 1),
    //! that its app must be opened first ("st" 2) or that its power saving
    //! stops its GPS while the screen is off ("st" 3; rough positions may
    //! still come). Ignored once the watch's own GPS works again.
    function applyPhonePosition(message as Dictionary) as Void {
        var time = millis();
        if (_phoneGpsSince < 0 || !needsPhoneGps(time)) {
            return;
        }
        var status = message["st"];
        if (status instanceof Number) {
            _phoneGpsHeardMs = time;
            var blocked = status == 2;
            if (blocked != _phoneGpsBlocked) {
                _phoneGpsBlocked = blocked;
                Log.line(blocked ? "phone gps: its app must be opened" : "phone gps: searching");
                noteGps(blocked ? "phone needs its app" : "phone searching");
                WatchUi.requestUpdate();
            }
            var saves = status == 3;
            if (saves != _phoneSavesPower) {
                _phoneSavesPower = saves;
                Log.line(saves ? "phone gps: off, the phone saves power" : "phone gps: the phone saves no power now");
                noteGps(saves ? "phone saves power" : "phone saves no power");
                _savingTold = false;
                WatchUi.requestUpdate();
            }
            return;
        }
        var lat = message["lat"];
        var lon = message["lon"];
        if (!(lat instanceof Double || lat instanceof Float) || !(lon instanceof Double || lon instanceof Float)) {
            Log.line("phone gps: ignored a malformed position");
            return;
        }
        var at = message["at"];
        if (!(at instanceof Number || at instanceof Long)) {
            Log.line("phone gps: missing fix time");
            return;
        }
        var measured = at.toNumber();
        var epoch = epochNow();
        var age = epoch - measured;
        var d = _diagnostics;
        if (measured <= _lastPhoneAt || measured < _resumedAt || age < -PHONE_CLOCK_SKEW_SECONDS || age >= PHONE_GPS_LOST_MS / 1000
                || (!fromPhone && _ownFixMs >= 0 && age * 1000 > time - _ownFixMs)) {
            if (d != null) {
                d.phoneFix(time, age, false);
            }
            Log.line("phone gps: ignored an old or out-of-order position");
            return;
        }
        if (age < 0) {
            age = 0;
        }
        _phoneGpsHeardMs = time;
        _phoneGpsBlocked = false;
        _lastPhoneAt = measured;
        // A poor fix can already have advanced the map and the distance.
        // Let the next phone sample catch up before taking more poor fixes.
        if (!fromPhone && gpsReady && time - age * 1000 < _lastGoodFixMs) {
            _catchingUp = true;
            if (d != null) {
                d.phoneFix(time, age, false);
            }
            return;
        }
        if (d != null) {
            d.phoneFix(time, age, true);
        }
        _catchingUp = false;
        var speed = message["spd"];
        phoneSpeed = speed instanceof Float || speed instanceof Double || speed instanceof Number ? speed.toFloat() : 0.0f;
        var course = message["hdg"];
        var heading = course instanceof Number ? Math.toRadians(course).toFloat() : null;
        var switched = !fromPhone;
        if (switched) {
            fromPhone = true;
            Log.line("phone gps: in use");
            noteGps("phone in use, age " + age + "s");
            showToast("Phone GPS");
        } else if (_wasLost) {
            noteGps("phone back, age " + age + "s");
        }
        guidance.lagSeconds = age.toFloat();
        measure((lat as Numeric).toDouble(), (lon as Numeric).toDouble(), true);
        follow((lat as Numeric).toDouble(), (lon as Numeric).toDouble(), heading, phoneSpeed, now(),
            time - age * 1000, epoch - age, switched);
    }

    //! A stable run ends the previous outage. A new loss then earns a
    //! prompt retry, even if the last restart was less than five minutes ago.
    private function noteOwnFix(time as Number) as Void {
        if (_ownFixMs < 0 || time - _ownFixMs > GPS_RECOVERY_GAP_MS) {
            _ownStreak = 0;
        }
        _ownFixMs = time;
        _eventsSinceFix = 0;
        if (_ownStreak < GPS_RECOVERY_FIXES) {
            _ownStreak++;
            if (_ownStreak == GPS_RECOVERY_FIXES) {
                _lastRestartMs = -GPS_RESTART_MS;
            }
        }
        var d = _diagnostics;
        if (d != null) {
            d.event(time, RideDiagnostics.USABLE, _ownStreak >= GPS_RECOVERY_FIXES);
        }
        gpsStuck = false;
        if (_ownLost) {
            _ownLost = false;
            noteGps("fix watch");
        }
    }

    //! All fields in a frame use the same sample. Outside drawing always
    //! read live data, especially for distance at GPS handover.
    function activityInfo() as Activity.Info? {
        if (!_drawing) {
            return Activity.getActivityInfo();
        }
        if (!_readActivity) {
            _frameInfo = Activity.getActivityInfo();
            _readActivity = true;
        }
        return _frameInfo;
    }

    //! The activity's own distance in metres, 0 without one.
    private function activityMetres() as Float {
        var info = activityInfo();
        return info != null && info.elapsedDistance != null ? info.elapsedDistance as Float : 0.0f;
    }

    //! Measures the way by the positions while the phone's stand in: the
    //! activity cannot take them, so its own distance stands still, or later
    //! jumps. The stretch begins at the last fix of the watch's own GPS.
    private function measure(lat as Double, lon as Double, phone as Boolean) as Void {
        var elapsed = activityMetres();
        if (phone) {
            _ownBackMs = -1;
            if (!_measuring && recorder.isRecording()) {
                _measuring = true;
                _stretchMetres = 0.0f;
                _stretchElapsed = _hasLast ? _lastElapsed : elapsed;
            }
        }
        if (_measuring && _hasLast) {
            var step = new Geo.Projection(_lastLat, _lastLon).toLocal(lat, lon);
            var metres = Geo.distance(0.0f, 0.0f, step[0], step[1]);
            if (metres < PHONE_STEP_METRES) {
                return;
            }
            _stretchMetres += metres;
        }
        _hasLast = true;
        _lastLat = lat;
        _lastLon = lon;
        _lastElapsed = elapsed;
    }

    //! How much of the stretch being measured the activity missed.
    private function stretchMissed() as Float {
        if (!_measuring) {
            return 0.0f;
        }
        var missed = _stretchMetres - (activityMetres() - _stretchElapsed);
        return missed > 0.0f ? missed : 0.0f;
    }

    private function settleDistance() as Void {
        _missedMetres += stretchMissed();
        _measuring = false;
        _hasLast = false;
        _ownBackMs = -1;
    }

    //! The recording's distance in metres, with what the activity missed
    //! while the watch had no GPS; null when nothing measured it.
    function recordedMetres() as Float? {
        var info = activityInfo();
        var missed = _missedMetres + stretchMissed();
        if (info != null && info.elapsedDistance != null) {
            return (info.elapsedDistance as Float) + missed;
        }
        return missed > 0.0f ? missed : null;
    }

    //! The speed now for the free ride's page, or null.
    function currentSpeed() as Float? {
        var info = activityInfo();
        return fromPhone ? phoneSpeed : info != null ? info.currentSpeed : null;
    }

    //! The recording's average speed, over the distance of recordedMetres.
    function averageSpeed() as Float? {
        var info = activityInfo();
        var metres = recordedMetres();
        if (info == null) {
            return null;
        }
        if (metres == null || info.timerTime == null || (info.timerTime as Number) <= 0 || _missedMetres + stretchMissed() <= 0.0f) {
            return info.averageSpeed;
        }
        return metres * 1000.0f / (info.timerTime as Number);
    }

    //! The map scale in pixels per metre: the chosen zoom, or closer near a
    //! turn (junctionScale).
    function scale() as Float {
        var chosen = ZOOMS[zoomIndex];
        var junction = junctionScale();
        return junction > chosen ? junction : chosen;
    }

    //! The scale that shows the next junction large, or 0 when none is near.
    //! From the first alert the turn sits JUNCTION_PIXELS above the walker,
    //! up to the closest zoom, which holds until JUNCTION_AFTER_METRES past
    //! the turn. Off the route, after a missed turn and at the destination the
    //! walker needs the wider view.
    function junctionScale() as Float {
        var g = guidance;
        if (!hasFix || g.route == null || g.isOffRoute || g.missedTurn || g.hasArrived) {
            return 0.0f;
        }
        var closest = ZOOMS[ZOOMS.size() - 1];
        if (g.sinceLastTurn() <= JUNCTION_AFTER_METRES) {
            return closest;
        }
        var turn = g.upcomingTurn();
        if (turn == null || turn.code == TurnCode.ARRIVE) {
            return 0.0f;
        }
        var d = g.distanceToNextTurn();
        if (d > g.firstAlertMetres()) {
            return 0.0f;
        }
        var fit = JUNCTION_PIXELS / (d > 1.0f ? d : 1.0f);
        return fit < closest ? fit : closest;
    }

    //! Chooses dark or light colours: as the phone's setting says, or for
    //! Auto light between today's sunrise and sunset. Runs with each route and
    //! once a minute, so Auto turns dark at sunset.
    function updateColours() as Void {
        var next = colours == COLOURS_LIGHT || (colours == COLOURS_AUTO && isDaytime());
        if (next != light) {
            light = next;
            Log.line(next ? "colours: light" : "colours: dark");
            WatchUi.requestUpdate();
        }
    }

    //! True between sunrise and sunset at the walk's origin or the last known
    //! position; without either, or where the sun does not set, by the clock.
    private function isDaytime() as Boolean {
        var location = sunLocation();
        var today = Time.now();
        if (location != null && Toybox has :Weather && Weather has :getSunrise) {
            var rise = Weather.getSunrise(location, today);
            var set = Weather.getSunset(location, today);
            if (rise != null && set != null) {
                return today.value() >= rise.value() && today.value() < set.value();
            }
        }
        var hour = System.getClockTime().hour;
        return hour >= DAY_START_HOUR && hour < DAY_END_HOUR;
    }

    //! Where the sun rises and sets for this walk: its origin, else the
    //! last known position; null without either.
    private function sunLocation() as Position.Location? {
        var grid = projection;
        if (grid != null) {
            return new Position.Location({:latitude => grid.lat0, :longitude => grid.lon0, :format => :degrees});
        }
        return Position.getInfo().position;
    }

    //! Today's sunset in seconds since 1970, or null without the watch's
    //! weather or where the sun does not set; worked out once a minute.
    function sunset() as Number? {
        var minute = epochNow() / 60;
        if (minute != _sunsetMinute) {
            _sunsetMinute = minute;
            _sunset = null;
            var location = sunLocation();
            if (location != null && Toybox has :Weather && Weather has :getSunset) {
                var set = Weather.getSunset(location, new Time.Moment(epochNow()));
                _sunset = set != null ? set.value() : null;
            }
        }
        return _sunset;
    }

    //! Minutes back to the start at the pace so far, or null before a fix,
    //! a minute of the timer and 100 m (Format.minutesBack).
    function minutesBack() as Number? {
        var back = wayBack();
        var info = activityInfo();
        var metres = recordedMetres();
        if (back == null || info == null || metres == null || info.timerTime == null) {
            return null;
        }
        return Format.minutesBack(back, metres, info.timerTime as Number);
    }

    //! Buzzes once in a free ride or walk when the way back to the start,
    //! at the pace so far, would end after sunset. Runs once a minute.
    private function checkSunset() as Void {
        if (_sunsetWarned || !isFree()) {
            return;
        }
        var set = sunset();
        var back = minutesBack();
        if (set != null && back != null && Format.backAfterSunset(epochNow(), back, set)) {
            _sunsetWarned = true;
            Log.line("sunset: back " + back + " min, after it");
            showToast("Back after sunset");
            Buzz.long();
            WatchUi.requestUpdate();
        }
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

    //! True when the recording is a ride, or the route is one when nothing
    //! records yet: what History and Garmin will count it as.
    function recordsRide() as Boolean {
        return recorder.hasSession() ? recorder.isRide() : riding;
    }

    //! True during a free ride or walk: a recording without a route, which
    //! shows its numbers instead of a map (docs/navigation.md, "Free ride").
    //! It also follows the phone's Stop while the recording carries on.
    function isFree() as Boolean {
        return guidance.route == null && recorder.hasSession() && !ended;
    }

    //! The free menu's choices, true for a ride: the last one chosen first.
    function freeChoices() as Array<Boolean> {
        var ride = Application.Storage.getValue(KEY_FREE_RIDE);
        return ride instanceof Boolean && !ride ? [false, true] as Array<Boolean> : [true, false] as Array<Boolean>;
    }

    //! Starts a free ride, or a free walk: a recording without a route, from
    //! the waiting page. Its first fix sets the grid the track lies on, so
    //! the summary can place it in History.
    function startFree(ride as Boolean) as Void {
        if (recorder.hasSession() || guidance.route != null) {
            return;
        }
        Application.Storage.setValue(KEY_FREE_RIDE, ride);
        track.clear();
        projection = null;
        _endedGrid = null;
        hasFix = false;
        showData = false;
        forgetSurroundings();
        beginWalk();
        recorder.start(ride);
        Log.line("recording: on, free " + (ride ? "ride" : "walk"));
        Buzz.short();
        WatchUi.requestUpdate();
    }

    //! Forgets what the phone said about a free ride's surroundings.
    private function forgetSurroundings() as Void {
        freeStreet = "";
        freeArea = "";
        _landmarkNames = [] as Array<String>;
        _landmarkLats = [] as Array<Double>;
        _landmarkLons = [] as Array<Double>;
        _announced = [] as Array<String>;
        _hereTime = -1;
    }

    //! Asks the phone what is around (docs/protocol.md, "here") when the
    //! rider has gone HERE_METRES since the last request, or turned and gone
    //! HERE_TURN_METRES: the street changes at a turn.
    private function askHere(time as Number) as Void {
        if (_hereTime >= 0) {
            if (time - _hereTime < HERE_MIN_SECONDS) {
                return;
            }
            var dx = x - _hereX;
            var dy = y - _hereY;
            var moved = Math.sqrt(dx * dx + dy * dy);
            var turned = angleBetween(_hereHeading, heading).abs() >= HERE_TURN_RADIANS;
            if (moved < HERE_METRES && !(turned && moved >= HERE_TURN_METRES)) {
                return;
            }
        }
        _hereTime = time;
        _hereX = x;
        _hereY = y;
        _hereHeading = heading;
        var epoch = epochNow();
        _hereId = epoch > _hereId ? epoch : _hereId + 1;
        heresAsked++;
        var link = _link;
        if (link != null && PhoneLink.isConnected()) {
            link.send(hereMessage());
        }
    }

    //! The "here" request: position in degrees, heading in degrees once
    //! known, and 1 on a ride.
    function hereMessage() as Dictionary {
        var degrees = (projection as Geo.Projection).toDegrees(x, y);
        var message = {
            "t" => "here",
            "qid" => _hereId,
            "lat" => degrees[0],
            "lon" => degrees[1],
            "ride" => recorder.isRide() ? 1 : 0
        };
        if (_freeId >= 0) {
            message["fid"] = _freeId;
        }
        if (_hasHeading) {
            message["hdg"] = (Math.toDegrees(heading).toNumber() + 360) % 360;
        }
        return message;
    }

    //! Takes the phone's answer to "here": the street, the area and
    //! the landmarks. A new area shows as a toast.
    function applyHere(message as Dictionary) as Boolean {
        if (!isFree() || isPaused()) {
            return false;
        }
        var id = message["qid"];
        if ((id != null && (!(id instanceof Number) || id != _hereId || _hereTime < 0))
                || (_hereTime >= 0 && Geo.distance(x, y, _hereX, _hereY) > STREET_STALE_METRES)) {
            return false;
        }
        var street = message["st"];
        freeStreet = street instanceof String ? street : "";
        _streetX = _hereX;
        _streetY = _hereY;
        var area = message["ar"];
        if (area instanceof String && !area.equals(freeArea)) {
            if (!freeArea.equals("")) {
                showToast("Now in " + area);
            }
            freeArea = area;
        }
        _landmarkNames = [] as Array<String>;
        _landmarkLats = [] as Array<Double>;
        _landmarkLons = [] as Array<Double>;
        var landmarks = message["lm"];
        if (landmarks instanceof Array) {
            for (var i = 0; i < landmarks.size() && i < 6; i++) {
                var entry = landmarks[i];
                if (entry instanceof Array && entry.size() == 3 && entry[0] instanceof String
                    && (entry[1] instanceof Double || entry[1] instanceof Float) && (entry[2] instanceof Double || entry[2] instanceof Float)) {
                    _landmarkNames.add(entry[0] as String);
                    _landmarkLats.add((entry[1] as Numeric).toDouble());
                    _landmarkLons.add((entry[2] as Numeric).toDouble());
                }
            }
        }
        passLandmarks();
        return true;
    }

    //! The street from the phone no longer holds this far from where it was asked.
    private function dropStaleStreet() as Void {
        var dx = x - _streetX;
        var dy = y - _streetY;
        if (!freeStreet.equals("") && dx * dx + dy * dy > STREET_STALE_METRES * STREET_STALE_METRES) {
            freeStreet = "";
        }
    }

    //! On a free walk, names a landmark within LANDMARK_METRES with a toast
    //! and a short buzz, once each.
    private function passLandmarks() as Void {
        var grid = projection;
        if (grid == null || !hasFix || recorder.isRide()) {
            return;
        }
        for (var i = 0; i < _landmarkNames.size(); i++) {
            var name = _landmarkNames[i];
            if (_announced.indexOf(name) >= 0) {
                continue;
            }
            var p = grid.toLocal(_landmarkLats[i], _landmarkLons[i]);
            var dx = p[0] - x;
            var dy = p[1] - y;
            if (dx * dx + dy * dy <= LANDMARK_METRES * LANDMARK_METRES) {
                _announced.add(name);
                if (_announced.size() > MAX_ANNOUNCED) {
                    _announced = _announced.slice(1, null);
                }
                showToast(name);
                Buzz.short();
                // Not its name: that tells where the walker is.
                Log.line("landmark: passed one");
                WatchUi.requestUpdate();
                return;
            }
        }
    }

    //! Where the recording began, in grid metres [x, y], or null before
    //! its first fix.
    function startPoint() as Array<Float>? {
        var grid = projection;
        if (grid == null || !_hasStart) {
            return null;
        }
        return grid.toLocal(_startLat, _startLon);
    }

    //! Metres in a straight line back to where the recording began, or null
    //! before a fix.
    function wayBack() as Float? {
        var start = startPoint();
        if (start == null || !hasFix) {
            return null;
        }
        var dx = start[0] - x;
        var dy = start[1] - y;
        return Math.sqrt(dx * dx + dy * dy).toFloat();
    }

    //! A free ride's bottom line, [text, FreeLine]: a toast, what to do about
    //! a missing GPS, that the recording is paused or that GPS searches, else
    //! where the rider is: the street the phone named, that the phone's GPS
    //! stands in, the way back, or what this is.
    function freeLine() as [String, Number] {
        var text = currentToast();
        if (text != null) {
            return [text, FreeLine.TOAST];
        }
        if (gpsHint() != null) {
            return [phoneSavesPower() ? "Phone power save" : phoneGpsNeedsApp() ? "App not open" : NO_GPS, FreeLine.WARNING];
        }
        if (!recorder.isRecording()) {
            return ["START: resume", FreeLine.WARNING];
        }
        if (gpsSearching()) {
            return ["Finding GPS…", FreeLine.PLACE];
        }
        if (!freeStreet.equals("")) {
            return [freeStreet, FreeLine.PLACE];
        }
        if (fromPhone) {
            return ["Phone GPS", FreeLine.PLACE];
        }
        var back = wayBack();
        if (back != null && back >= START_LINE_METRES) {
            return [Format.distance(back) + " to start", FreeLine.PLACE];
        }
        return [Format.capital("free " + activityWord()), FreeLine.PLACE];
    }

    //! "walk" or "ride", as recordsRide.
    function activityWord() as String {
        return recordsRide() ? "ride" : "walk";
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

    //! What the page shows in a toast's place: the toast, or that the
    //! recording is paused.
    function notice() as String? {
        var text = currentToast();
        return text != null ? text : isPaused() && !ended ? "Paused" : null;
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

    //! The speed that times the rest of the walk, in metres per second
    //! (Format.travelSpeed): the recording's distance over its timer, so
    //! stops count and pauses do not. Without a recording, the usual speed.
    function travelSpeed() as Float {
        var walked = 0.0f;
        var seconds = 0.0f;
        var info = recorder.hasSession() ? activityInfo() : null;
        var metres = recordedMetres();
        if (info != null && metres != null && info.timerTime != null) {
            walked = metres;
            seconds = (info.timerTime as Number) / 1000.0f;
        }
        return Format.travelSpeed(usualSpeed, walked, seconds);
    }

    //! How much of the walk is done, from 0 to 1: the recording's distance
    //! against that distance and what is left, so a reroute keeps the
    //! progress. Without a recording, the part of the route behind the walker.
    function progress() as Float {
        var left = guidance.remaining();
        var route = guidance.route;
        if (route != null && route.rides.size() > 0) {
            // The recording leaves out the rides.
            return route.length > 0.0f ? (route.length - left) / route.length : 0.0f;
        }
        var metres = recorder.hasSession() ? recordedMetres() : null;
        var done = metres != null ? metres : 0.0f;
        if (done <= 0.0f && route != null) {
            done = route.length - left;
        }
        var total = done + left;
        return total > 0.0f ? done / total : 0.0f;
    }

    //! Whole minutes to the destination: at the walker's own speed, and
    //! on public transport by the timetable to the end of the last ride,
    //! then on foot from its stop.
    function minutesLeft() as Number {
        var speed = travelSpeed();
        var route = guidance.route;
        var left = guidance.remaining();
        if (route == null || route.rides.size() == 0) {
            return Format.minutesFor(left, speed);
        }
        var last = route.rides[route.rides.size() - 1];
        if (guidance.along >= last.alightAlong && guidance.rideIndex < 0) {
            return Format.minutesFor(left, speed);
        }
        var riding = last.current.arrives() - epochNow();
        return (riding > 0 ? (riding + 30) / 60 : 0) + Format.minutesFor(route.length - last.alightAlong, speed);
    }

    //! True while the arrival page shows: from arriving until BACK, or until
    //! the next route.
    function showsArrival() as Boolean {
        return guidance.route != null && guidance.hasArrived && !_arrivalDismissed;
    }

    //! BACK on the arrival page: back to the map, which follows GPS again.
    function dismissArrival() as Void {
        _arrivalDismissed = true;
    }

    //! End walk or Save to Garmin in the menu: ends the recording,
    //! keeping the Garmin activity only with garmin, ends navigation, and
    //! sends the phone "stop" with the walk's summary and the way walked
    //! (summaryMessage), which also ends navigation there. Every walk goes
    //! to the phone's History. The summary page shows until a button is
    //! pressed, or SUMMARY_EXIT_MS after the phone has the summary (tick).
    function finishWalk(garmin as Boolean) as Void {
        var message = summaryMessage(garmin);
        _diagnostics = null;
        if (garmin) {
            recorder.save();
        } else {
            recorder.discard();
        }
        // The recording used GPS too: a change of GPS waits GPS_SETTLE_MS.
        _gpsChangedMs = millis();
        Log.line(garmin ? "recording: saved to Garmin" : "recording: ended");
        _ridePaused = false;
        if (guidance.route != null) {
            stopNavigation(true);
        }
        keepSummary(message);
        // The next recording's timeline begins here, with the GPS as it is.
        _timeline.clear();
        _ownLost = true;
        if (gpsRunning) {
            noteGps("on since the last recording");
        }
        ended = true;
        _logFailed = false;
        summary = message["sum"] as Dictionary;
        summarySent = false;
        _endedAt = millis();
        sendSummary();
        // Nothing on the summary page follows the walker, but GPS goes off
        // only with the app (applyGps).
        setGps(false);
        WatchUi.requestUpdate();
    }

    //! The "stop" message that ends the walk (docs/protocol.md): "sum", the
    //! recording's numbers and the routes it followed, "trk", the way walked
    //! on the walk's grid, and "trkt", when each of its points was reached.
    //! Built while the activity still has its numbers, before the recording
    //! ends.
    function summaryMessage(garmin as Boolean) as Dictionary {
        var info = activityInfo();
        var distance = 0;
        var timer = 0;
        var heartRate = -1;
        var maxHeartRate = -1;
        var ascent = -1;
        var metres = recordedMetres();
        if (metres != null) {
            distance = metres.toNumber();
        }
        if (info != null) {
            if (info.timerTime != null) {
                timer = (info.timerTime as Number) / 1000;
            }
            if (info.averageHeartRate != null) {
                heartRate = info.averageHeartRate as Number;
            }
            if (info.maxHeartRate != null) {
                maxHeartRate = info.maxHeartRate as Number;
            }
            if (info.totalAscent != null) {
                ascent = info.totalAscent as Number;
            }
        }
        var now = epochNow();
        var sum = ({
            "ids" => _walkIds,
            "dest" => _walkDestination,
            "start" => _walkStart,
            "end" => now,
            "dist" => distance,
            "timer" => timer,
            "aboard" => _aboardSeconds + (_aboardSince >= 0 ? now - _aboardSince : 0),
            "rides" => _aboardSince >= 0 ? [].addAll(_ridesTaken).add(rideTaken(now)) : _ridesTaken,
            "hr" => heartRate,
            "hrmax" => maxHeartRate,
            "asc" => ascent,
            "arr" => _arrivedAt,
            "ride" => recorder.isRide() ? 1 : 0,
            "garmin" => garmin ? 1 : 0
        }) as Dictionary;
        if (_freeId >= 0) {
            sum["fid"] = _freeId;
        }
        var d = _diagnostics;
        if (d != null) {
            var stats = System.getSystemStats();
            d.gauge(stats.battery, stats.charging);
            sum["diag"] = d.encode(millis());
            sum["build"] = WatchUi.loadResource(Rez.Strings.BuildId) as String;
        }
        // The version first: which build this ran on.
        var message = {"t" => "stop", "sum" => sum, "gps" => version() + ";" + _timeline.text()} as Dictionary;
        // The track lies on the grid of the walk it was walked on.
        var grid = projection != null ? projection : _endedGrid;
        if (grid != null) {
            sum["lat0"] = grid.lat0;
            sum["lon0"] = grid.lon0;
            message["trk"] = Codec.points(track.xs, track.ys);
            message["trkt"] = Codec.seconds(track.ts, _walkStart);
        }
        return message;
    }

    //! Restores the summaries History does not have yet, and moves the one
    //! a watch app before 0.33 kept. The tests call it too.
    function loadUnsent() as Void {
        var stored = Application.Storage.getValue(KEY_SUMMARIES);
        if (stored instanceof Array) {
            for (var i = 0; i < stored.size(); i++) {
                var message = stored[i];
                if (message instanceof Dictionary) {
                    _unsent.add(message as Dictionary);
                }
            }
        }
        var old = Application.Storage.getValue(KEY_SUMMARY);
        if (old instanceof Dictionary) {
            _unsent = ([old] as Array<Dictionary>).addAll(_unsent);
            storeUnsent();
            Application.Storage.deleteValue(KEY_SUMMARY);
        }
    }

    //! Keeps a summary until History has it; beyond MAX_UNSENT the oldest goes.
    private function keepSummary(message as Dictionary) as Void {
        if (_unsent.size() >= MAX_UNSENT) {
            _unsent = _unsent.slice(1, null);
            Log.line("summary: the oldest went, " + MAX_UNSENT + " were waiting for the phone");
        }
        _unsent.add(message);
        storeUnsent();
    }

    //! Writes the summaries History does not have yet to storage.
    private function storeUnsent() as Void {
        if (_unsent.size() == 0) {
            Application.Storage.deleteValue(KEY_SUMMARIES);
            return;
        }
        if (writeSummaries()) {
            return;
        }
        // Long transit descriptions and five full tracks can approach the
        // per-value limit. Keep the tracks and the measurements first.
        for (var i = 0; i < _unsent.size(); i++) {
            var entry = _unsent[i];
            var gps = entry["gps"];
            if (gps instanceof String) {
                var end = gps.find(";");
                if (end != null) {
                    entry["gps"] = gps.substring(0, end) + ";…";
                }
            }
        }
        if (writeSummaries()) {
            return;
        }
        for (var j = 0; j < _unsent.size(); j++) {
            var sum = _unsent[j]["sum"];
            if (!(sum instanceof Dictionary)) {
                continue;
            }
            var diag = sum["diag"];
            if (diag instanceof String) {
                var split = diag.find("|");
                if (split != null) {
                    sum["diag"] = diag.substring(0, split);
                }
            }
        }
        if (!writeSummaries()) {
            Log.line("summary: storage full");
        }
    }

    private function writeSummaries() as Boolean {
        try {
            Application.Storage.setValue(KEY_SUMMARIES, _unsent as Array<Application.Storage.ValueType>);
            return true;
        } catch (e instanceof Lang.StorageFullException) {
            return false;
        } catch (e instanceof Lang.InvalidValueException) {
            return false;
        }
    }

    //! The summary that ends at end ("end" in "sum") while History does not have it, or null.
    private function unsentEnding(end as Number) as Dictionary? {
        for (var i = 0; i < _unsent.size(); i++) {
            if (summaryEnd(_unsent[i]) == end) {
                return _unsent[i];
            }
        }
        return null;
    }

    //! Sends "stop" with the summary of the walk that ended when the phone is
    //! in reach, until History has it; the next hello carries it too
    //! (helloMessage).
    private function sendSummary() as Void {
        _summaryAt = millis();
        var sum = summary;
        var link = _link;
        if (sum == null || link == null || _sendingEnd >= 0 || !isPhoneConnected()) {
            return;
        }
        var message = unsentEnding(sum["end"] as Number);
        if (message == null) {
            return;
        }
        _sendingEnd = summaryEnd(message);
        link.sendThen(message, method(:onSummarySent));
    }

    //! The summary's "stop" left the watch, or failed. Either way only the
    //! phone's "got" says History has it.
    function onSummarySent(sent as Boolean) as Void {
        _sendingEnd = -1;
    }

    //! History has the summary that ends at end ("got"): it leaves storage,
    //! the summary page closes SUMMARY_EXIT_MS later, and a hello carries the
    //! next one waiting. The tests call it too.
    function summaryDelivered(end as Number) as Void {
        if (unsentEnding(end) == null) {
            return;
        }
        var kept = [] as Array<Dictionary>;
        for (var i = 0; i < _unsent.size(); i++) {
            if (summaryEnd(_unsent[i]) != end) {
                kept.add(_unsent[i]);
            }
        }
        _unsent = kept;
        storeUnsent();
        Log.line("summary: History has it, " + kept.size() + " waiting");
        var sum = summary;
        var endedAt = sum != null ? sum["end"] : null;
        if (ended && endedAt instanceof Number && endedAt == end) {
            summarySent = true;
            _summaryAt = millis();
            WatchUi.requestUpdate();
        }
        if (kept.size() > 0) {
            sendHello();
        }
    }

    //! Sends the phone the next lines of the watch's log, one message at a
    //! time, once History has the walk: its "got" shows that the phone app
    //! runs, and nothing waits behind them. Runs every second from tick.
    private function sendLog() as Void {
        var link = _link;
        if (link == null || _logOnItsWay || !logWaits()) {
            return;
        }
        var text = Log.book.part();
        if (text != null) {
            _logOnItsWay = true;
            link.sendThen({"t" => "log", "d" => text}, method(:onLogSent));
        }
    }

    //! A part of the log reached the phone, or failed: then the rest stays
    //! for the next trip.
    function onLogSent(sent as Boolean) as Void {
        _logOnItsWay = false;
        if (sent) {
            Log.book.sent();
        } else {
            _logFailed = true;
        }
    }

    //! Lines of the log are left and can go to the phone now.
    function logWaits() as Boolean {
        return !Demo.SIMULATED_PHONE && !_logFailed && isPhoneConnected() && Log.book.size() > 0;
    }

    //! Takes back the lines the phone did not get before the app closed.
    //! They leave storage at once, so none goes twice. The tests call it too.
    function loadLog() as Void {
        Log.book.restore(Application.Storage.getValue(KEY_LOG));
        Application.Storage.deleteValue(KEY_LOG);
    }

    //! Keeps the lines the phone did not get. The tests call it too.
    function storeLog() as Void {
        try {
            Application.Storage.setValue(KEY_LOG, Log.book.lines() as Array<Application.Storage.ValueType>);
        } catch (e instanceof Lang.StorageFullException) {
            System.println("log: storage full");
        } catch (e instanceof Lang.InvalidValueException) {
            System.println("log: too long to keep");
        }
    }

    //! True when the summary page should say that the phone app is not open: the
    //! phone is in reach, but History has not answered for SUMMARY_RETRY_MS.
    function waitsForPhoneApp() as Boolean {
        return ended && !summarySent && isPhoneConnected() && millis() - _endedAt >= SUMMARY_RETRY_MS;
    }

    //! The "end" of a stored summary, which tells summaries apart.
    private function summaryEnd(message as Dictionary) as Number {
        var sum = message["sum"];
        var end = sum instanceof Dictionary ? sum["end"] : null;
        return end instanceof Number ? end : 0;
    }

    //! Any button on the summary page closes the app.
    function leave() as Void {
        exitApp();
    }

    //! Closes the app; a unit test run would end with it.
    private function exitApp() as Void {
        if ($ has :UnitTestRun) {
            return;
        }
        Log.line("app: exit");
        System.exit();
    }

    //! Starts recording when navigation starts, unless a recording runs
    //! already: a reroute or the next walk carries on with it.
    private function startRecording() as Void {
        if (!recorder.hasSession()) {
            beginWalk();
            recorder.start(riding);
            Log.line("recording: on");
        }
    }

    //! A new recording, whose summary starts from nothing; a summary page
    //! still showing gives way to it.
    private function beginWalk() as Void {
        _missedMetres = 0.0f;
        _measuring = false;
        _hasLast = false;
        _freeId = -1;
        _resumedAt = -1;
        _heldAt = -1;
        _walkStart = epochNow();
        var stats = System.getSystemStats();
        var now = millis();
        var d = new RideDiagnostics(now, _ownFixMs, stats.battery, stats.charging);
        if (gpsReady) {
            d.source(now, _lastGoodFixMs + (fromPhone ? PHONE_GPS_LOST_MS : GPS_LOST_MS), fromPhone);
        }
        _diagnostics = d;
        _walkIds = [] as Array<Number>;
        _walkDestination = "";
        _hasStart = false;
        _sunsetWarned = false;
        _aboardSeconds = 0;
        _aboardSince = -1;
        _aboardRide = null;
        _ridesTaken = [] as Array<Array>;
        _arrivedAt = -1;
        ended = false;
        summary = null;
        summarySent = false;
    }

    //! Notes a route the recording follows, for its summary: the phone
    //! finds the walk by these ids. Beyond MAX_WALK_IDS the second goes, so
    //! the first and the latest stay.
    private function noteRoute(route as Route) as Void {
        _walkDestination = route.destination;
        var n = _walkIds.size();
        if (n > 0 && _walkIds[n - 1] == route.id) {
            return;
        }
        if (n >= MAX_WALK_IDS) {
            _walkIds = _walkIds.slice(0, 1).addAll(_walkIds.slice(2, null));
        }
        _walkIds.add(route.id);
    }

    //! The walker is off the vehicle: counts the time aboard and notes the
    //! ride for the summary. By the timetable alone it ended when the vehicle
    //! was due at the stop, not when the watch gave up waiting for GPS.
    private function endAboard() as Void {
        if (_aboardSince >= 0) {
            var ride = _aboardRide;
            var at = epochNow();
            var due = guidance.arrivedAt;
            if (ride != null && guidance.rideByClock && due < at && due > _aboardSince) {
                at = due;
            }
            _aboardSeconds += at - _aboardSince;
            _ridesTaken.add(rideTaken(at));
        }
        _aboardSince = -1;
        _aboardRide = null;
    }

    //! The ride the walker is on, until epoch, as the summary lists it
    //! (docs/protocol.md, "The walk's summary").
    private function rideTaken(epoch as Number) as Array {
        var ride = _aboardRide as Ride;
        var d = ride.current;
        return [d.kind, d.line, d.headsign, d.colour, d.platform, ride.boardName, ride.exitName(), _aboardSince, epoch];
    }

    //! True while the walker, or Stop on the phone, paused the recording; it
    //! also rests during a ride, which is no pause.
    function isPaused() as Boolean {
        return recorder.hasSession() && !recorder.isRecording() && !_ridePaused;
    }

    //! Pause in the menu, or Stop on the phone: stops the timer.
    function pauseRecording() as Void {
        recorder.pause();
        _ridePaused = false;
        _heldAt = -1;
        _deferredMs = -1;
        _hasLast = false;
        guidance.resetMovement();
        checkPhoneGps(millis());
        Log.line("recording: paused");
        noteGps("paused");
        Buzz.short();
    }

    //! Resume in the menu, or Start recording where none began with the route.
    function resumeRecording() as Void {
        if (!recorder.hasSession()) {
            beginWalk();
        }
        if (isPaused()) {
            _resumedAt = epochNow();
            hasFix = false;
        }
        recorder.start(riding);
        checkPhoneGps(millis());
        Log.line("recording: on");
        noteGps("recording");
        showToast("Recording");
        Buzz.short();
    }

    //! The first phone check, after start-up; from then on every 5 seconds.
    function firstPhoneCheck() as Void {
        checkPhone();
        var timer = _phoneTimer;
        if (timer != null) {
            timer.start(method(:tick), TICK_MS, true);
        }
    }

    //! Runs every second: turns the GPS ring while GPS searches, notices a
    //! lost GPS, restarts one that went quiet, and checks the phone every
    //! PHONE_CHECK_MS.
    function tick() as Void {
        ticks++;
        var time = millis();
        var d = _diagnostics;
        if (d != null) {
            d.tick(time);
        }
        checkGps(time);
        var lost = gpsLost();
        var redraw = lost != _wasLost;
        if (redraw) {
            if (lost) {
                var source = fromPhone ? "phone" : "watch";
                var age = (millis() - _lastGoodFixMs) / 1000;
                Log.line("gps: lost " + source + ", no fix for " + age + " s");
                if (fromPhone) {
                    noteGps("lost phone " + age + "s");
                }
            }
            _wasLost = lost;
        }
        tickRide();
        checkPhoneGps(millis());
        var epoch = epochNow();
        var minute = epoch / 60;
        var minuteChanged = minute != _shownMinute;
        if (minuteChanged) {
            _shownMinute = minute;
            checkSunset();
        }
        // A deferred map must also catch up when the next fix never comes.
        if (_deferredMs >= 0 && millis() - _deferredMs >= TICK_MS) {
            rememberMap();
            redraw = true;
        }
        var lit = suggestion();
        var cues = (namesShown() ? "n" : "") + (gpsSearching() ? "x" : fromPhone && hasFreshFix() ? "p" : "") + (lit != null ? lit[1] : "");
        if (!cues.equals(_cuesDrawn)) {
            _cuesDrawn = cues;
            redraw = true;
        }
        if (!clearExpiredToast(now())) {
            if (redraw) {
                WatchUi.requestUpdate();
            } else if ((minuteChanged && _shownSecond != epoch) || needsTimedDraw(epoch)) {
                requestTimedFrame(epoch);
            }
        }
        if (ticks % (PHONE_CHECK_MS / TICK_MS) == 0) {
            checkPhone();
        }
        if (ended) {
            var since = millis() - _summaryAt;
            if (summarySent) {
                sendLog();
            }
            if (summarySent && since >= (logWaits() ? LOG_EXIT_MS : SUMMARY_EXIT_MS)) {
                exitApp();
            } else if (!summarySent && since >= SUMMARY_RETRY_MS) {
                // The phone may have been out of reach, or its app not running.
                sendSummary();
                // The page may now say to open the phone app (waitsForPhoneApp).
                WatchUi.requestUpdate();
            }
        }
    }

    //! One pending routine request serves a fix and tick in either order.
    //! Retry next second even if the OS discarded it while a menu was open.
    private function requestTimedFrame(epoch as Number) as Boolean {
        if (_pendingSecond == epoch) {
            return false;
        }
        _pendingSecond = epoch;
        WatchUi.requestUpdate();
        return true;
    }

    //! Only pages with a running timer or a visible GPS ring need a second tick.
    function needsTimedDraw(epoch as Number) as Boolean {
        if (ended || _shownSecond == epoch) {
            return false;
        }
        if (isFree()) {
            return recorder.isRecording() || gpsSearching();
        }
        if (guidance.route != null && (showData || showsArrival())) {
            return recorder.isRecording();
        }
        if (_rideRefresh >= 0 && epoch >= _rideRefresh) {
            return true;
        }
        return !showsRide() && !showsStation() && missed == null && gpsSearching();
    }

    //! Schedule the first visible countdown or departure list change.
    function refreshRideAt(epoch as Number) as Void {
        if (_rideRefresh < 0 || epoch < _rideRefresh) {
            _rideRefresh = epoch;
        }
    }

    //! Start a new list of deadlines for the visible page.
    function beginFrame() as Void {
        _rideRefresh = -1;
        _shownSecond = epochNow();
        _pendingSecond = -1;
        _drawing = true;
        _readActivity = false;
    }

    //! Follows a ride on public transport without a fix, by the times of the
    //! vehicle, picks the departure to follow, asks the phone for live times,
    //! and redraws the ride page when it changes.
    function tickRide() as Void {
        var route = guidance.route;
        if (isPaused() || route == null || route.rides.size() == 0) {
            return;
        }
        var epoch = epochNow();
        feelSecond(epoch);
        var event = guidance.updateRide(epoch, hasFreshFix());
        handleRide(event);
        tellAnchor(route);
        followStation(epoch);
        var changed = guidance.chooseDepartures(epoch, travelSpeed());
        askDeparturesIfDue(epoch);
        if (openRidePage()) {
            changed = true;
        }
        if (_optionsAskedAt >= 0 && epoch - _optionsAskedAt > OPTIONS_SECONDS) {
            _optionsAskedAt = -1;
            showToast("No answer");
            changed = true;
        }
        if (_scrollUntil >= 0 && now() >= _scrollUntil) {
            stopScrolling();
            changed = true;
        }
        if (!showsRide()) {
            if (changed || event != GuidanceEvent.NONE) {
                WatchUi.requestUpdate();
            }
            return;
        }
        var state = guidanceState();
        var stretch = guidance.ridePhase >= RidePhase.ABOARD && !guidance.getOffSure && !scrollsStops()
            ? guidance.stretchDone(epoch) : 0;
        if (changed || event != GuidanceEvent.NONE || state != _drawnState || stretch != _shownStretch) {
            _drawnState = state;
            _shownStretch = stretch;
            WatchUi.requestUpdate();
        }
    }

    //! Reads the sensors near a station and aboard a metro or train, for the
    //! guidance (steps), the phone's log and, on trial, the floors and stops.
    private function feelSecond(epoch as Number) as Void {
        var ride = guidance.nextRide();
        var aboard = guidance.ridePhase >= RidePhase.ABOARD;
        var near = ride != null && ride.inStation()
            && (guidance.rideIndex >= 0 || ride.boardAlong - guidance.along <= STATION_METRES);
        feel.run((near || guidance.held) && !guidance.hasArrived);
        if (!feel.running) {
            guidance.steps10 = 0;
            guidance.steps30 = 0;
            return;
        }
        sendFeel(feel.hasGap(epoch));
        feel.phase = guidance.ridePhase;
        feel.read(epoch);
        guidance.steps10 = feel.steps(10);
        guidance.steps30 = feel.steps(30);
        if (aboard) {
            if (guidance.rideStopsPassed != _stopsNoted) {
                _stopsNoted = guidance.rideStopsPassed;
                feel.note(epoch, Feel.STOP_BY_TIME, _stopsNoted);
            }
            var stoppedAt = feel.stopped();
            if (stoppedAt >= 0) {
                feel.note(stoppedAt, Feel.STOP_FELT, guidance.rideStopsPassed);
                if (feelCounts && guidance.feltStop(stoppedAt) >= 0) {
                    Buzz.tick();
                    WatchUi.requestUpdate();
                }
            }
        }
        sendFeel(false);
    }

    //! Sends the phone a full minute of samples, or with all what there is.
    private function sendFeel(all as Boolean) as Void {
        var link = _link;
        var message = feel.message(_walkStart, guidance.ridesDone, all);
        // Best effort: a minute lost underground is no loss to the walker.
        if (message != null && link != null && isPhoneConnected()) {
            link.send(message);
        }
    }

    //! Tells the phone where the vehicle was for certain, and when: it learns
    //! the seconds between stations from it (docs/protocol.md, "at").
    private function tellAnchor(route as Route) as Void {
        var link = _link;
        var ride = guidance.currentRide();
        if (guidance.anchorStop == guidance.NO_ANCHOR || !guidance.anchorSure || guidance.anchorAt == _sentAnchor
                || ride == null || link == null || !isPhoneConnected()) {
            return;
        }
        _sentAnchor = guidance.anchorAt;
        feel.note(guidance.anchorAt, Feel.WALKER_AT_STOP, guidance.anchorStop);
        link.send({"t" => "at", "id" => route.id, "ride" => guidance.rideIndex, "key" => ride.current.key,
            "stop" => guidance.anchorStop, "at" => guidance.anchorAt});
    }

    //! The way through the station the walker is in, or on the way into;
    //! null aboard, in the street and where the phone knows none.
    function stationWay() as StationWay? {
        var route = guidance.route;
        if (route == null || guidance.hasArrived || guidance.ridePhase >= RidePhase.ABOARD
                || (!guidance.held && guidance.ridePhase != RidePhase.WAITING) || guidance.ridesDone >= route.ways.size()) {
            return null;
        }
        var way = route.ways[guidance.ridesDone];
        var ride = guidance.nextRide();
        if (way != null && guidance.ridesDone > 0 && _otherTrain != guidance.ridesDone) {
            // Another train than planned may stop at another platform.
            _otherTrain = guidance.ridesDone;
            var last = route.rides[guidance.ridesDone - 1];
            if (last.current.kind == RideKind.TRAIN && last.current.key != last.plannedKey) {
                way.onlyPassage();
            }
        }
        if (way == null || ride == null) {
            return way;
        }
        var platform = ride.current.platform;
        if (platform.length() == 0 || platform.equals(way.platform()) || !ride.inStation()) {
            // A tram's or bus's stop is outside: the way out holds for each.
            return way;
        }
        var bare = _bareWay;
        if (bare == null || !platform.equals(bare.platform())) {
            bare = new StationWay(way.seconds);
            bare.onlyPlatform(platform);
            _bareWay = bare;
        }
        return bare;
    }

    function showsStation() as Boolean {
        return stationPage && missed == null && stationWay() != null;
    }

    //! Metres left to the current step of the way: its distance less the
    //! steps taken since the last one. 0 when unknown or there.
    function stepMetres(way as StationWay) as Number {
        var metres = way.metres[way.at] - (feel.stepsSinceMark() * STEP_METRES).toNumber();
        return metres > 0 ? metres : 0;
    }

    //! Each second in a station: outside again the map comes back, and on
    //! trial a floor the walker climbed moves the way on.
    private function followStation(epoch as Number) as Void {
        if (_wasHeld != guidance.held) {
            _wasHeld = guidance.held;
            Log.line(_wasHeld ? "station: no turn alerts until GPS is back" : "station: outside, GPS holds");
            if (!_wasHeld) {
                missed = null;
                // Waiting on an open platform is still in the station.
                stationPage = stationPage && guidance.ridePhase == RidePhase.WAITING;
                WatchUi.requestUpdate();
            }
        }
        if (!showsStation()) {
            _shownWay = -1;
            return;
        }
        var way = stationWay() as StationWay;
        var climbed = feel.climbed();
        if (climbed != 0.0f) {
            // The next floor on the way, past a passage before it.
            for (var i = way.at; i < way.size(); i++) {
                var action = way.actions[i];
                var before = way.at;
                way.at = i;
                var up = way.climb();
                way.at = before;
                if (up == 0 && action != StationAction.STAIRS) {
                    continue;
                }
                if (action == StationAction.STAIRS || (up > 0) == (climbed > 0.0f)) {
                    feel.note(epoch, Feel.FLOOR_FELT, (climbed * 10.0f).toNumber());
                    feel.mark();
                    if (feelCounts && way.move(i + 1 - way.at)) {
                        Buzz.tick();
                    }
                }
                break;
            }
        }
        var shown = way.at * 1000 + stepMetres(way) / 5;
        if (shown != _shownWay) {
            _shownWay = shown;
            WatchUi.requestUpdate();
        }
    }

    //! The page BACK opens: round the map, the way through the station, the
    //! ride with its departures or stops, and the numbers, leaving out what
    //! there is not.
    function pageAfter() as Number {
        if (showData) {
            // The map comes next; without GPS in a station there is none to follow.
            var inside = !hasFreshFix() && (guidance.held || guidance.ridePhase != RidePhase.NONE);
            return inside && stationWay() != null ? Page.STATION : inside && guidance.nextRide() != null ? Page.RIDE : Page.MAP;
        }
        if (missed != null || showsRide()) {
            return Page.DATA;
        }
        if (!showsStation() && stationWay() != null) {
            return Page.STATION;
        }
        return guidance.nextRide() != null ? Page.RIDE : Page.DATA;
    }

    //! BACK: opens that page.
    function nextPage() as Void {
        var page = pageAfter();
        if (showData || page == Page.STATION) {
            feel.mark();
        }
        showData = page == Page.DATA;
        stationPage = page == Page.STATION;
        ridePage = page == Page.RIDE;
    }

    //! What UP, DOWN, START and BACK do on the page that shows; null for a
    //! button that does nothing there.
    function buttonNames() as Array<String?> {
        if (ended) {
            // Any button closes the app.
            return [null, null, null, null];
        }
        if (isFree()) {
            return [null, null, "Menu", null];
        }
        if (guidance.route == null) {
            return [null, null, "Menu", "Exit"];
        }
        if (showsArrival()) {
            return [null, null, "Menu", "Map"];
        }
        var next = pageAfter();
        var ride = guidance.nextRide();
        var back = next == Page.DATA ? "Numbers" : next == Page.STATION ? "Station" : next == Page.MAP ? "Map"
            : ride != null && guidance.ridePhase < RidePhase.ABOARD ? vehicles(ride.current.kind) : "Stops";
        if (showData || missed != null) {
            return [null, null, "Menu", missed != null && showData ? "Way back" : back];
        }
        if (showsStation()) {
            return ["Step back", "Next step", "Menu", back];
        }
        if (showsRide()) {
            return guidance.ridePhase < RidePhase.ABOARD ? ["Earlier", "Later", "Menu", back] : ["Stops", "Stops", "Menu", back];
        }
        return ["Zoom in", "Zoom out", "Menu", back];
    }

    //! "Trains": what the list of departures shows.
    private function vehicles(kind as Number) as String {
        switch (kind) {
            case RideKind.BUS: return "Buses";
            case RideKind.METRO: return "Metros";
            case RideKind.TRAM: return "Trams";
            case RideKind.TRAIN: return "Trains";
            case RideKind.FERRY: return "Ferries";
        }
        return "Departures";
    }

    //! The button the walker probably needs now, [Buttons.START or
    //! Buttons.BACK, its word], or null: Resume while paused, "I got off" from
    //! the last stop before the walker's, "I'm on board" in the last minute
    //! before the departure followed, and on the map near a stop the page with
    //! the departures or the way through the station. START's word is the
    //! first line of the menu it opens. A page that says it itself has none:
    //! the first, the arrival's and a free ride's.
    function suggestion() as [Number, String]? {
        if (ended || guidance.route == null || showsArrival()) {
            return null;
        }
        if (isPaused()) {
            return [Buttons.START, "Resume"];
        }
        var ride = guidance.nextRide();
        if (ride == null || missed != null) {
            return null;
        }
        if (guidance.ridePhase >= RidePhase.NEXT_OFF) {
            return [Buttons.START, "I got off"];
        }
        // Or near a stop in the street, where the list has opened.
        var waits = guidance.ridePhase == RidePhase.WAITING || guidance.held || (!ride.inStation() && _openedRide == guidance.ridesDone);
        if (waits && guidance.ridePhase < RidePhase.ABOARD
                && ride.leaving(epochNow()) != null) {
            return [Buttons.START, "I'm on board"];
        }
        if (nearRide() != null && !showData && !showsStation() && !showsRide()) {
            return [Buttons.BACK, buttonNames()[Buttons.BACK] as String];
        }
        return null;
    }

    //! Shows the buttons' names for NAMES_SECONDS, after a toast that shows:
    //! holding UP asks for them.
    function showNames() as Void {
        _namesUntil = (currentToast() == null ? now() : _toastUntil) + NAMES_SECONDS;
        WatchUi.requestUpdate();
    }

    //! The walker opened this page with a button: the names come by
    //! themselves the first NAMES_TIMES times, for they cover a part of it.
    function introduceButtons() as Void {
        var page = guidance.route == null ? 0 : showsArrival() ? 1 : showData ? 2 : showsStation() ? 3 : showsRide()
            ? (guidance.ridePhase < RidePhase.ABOARD ? 4 : 5) : 6;
        var counts = Application.Storage.getValue(KEY_NAMES);
        var shown = [0, 0, 0, 0, 0, 0, 0] as Array<Number>;
        if (counts instanceof Array && counts.size() == shown.size()) {
            shown = counts as Array<Number>;
        }
        if (shown[page] >= NAMES_TIMES) {
            _namesUntil = -1;
            return;
        }
        shown[page]++;
        Application.Storage.setValue(KEY_NAMES, shown as Array<Application.Storage.ValueType>);
        showNames();
    }

    //! True while the names show. Never over an alert, "Get off now" or a toast.
    function namesShown() as Boolean {
        return _namesUntil >= 0 && now() < _namesUntil && currentToast() == null && guidance.ridePhase <= RidePhase.NEXT_OFF;
    }

    //! True on the list of departures, whose rows reach the lower edge.
    function showsList() as Boolean {
        return missed == null && !showsStation() && showsRide() && guidance.ridePhase < RidePhase.ABOARD;
    }

    //! Something more urgent than the names shows.
    private function dropNames() as Void {
        _namesUntil = -1;
    }

    //! True while the page of the ride shows, or comes back after the
    //! station's steps, the numbers or a missed stop.
    function showsRide() as Boolean {
        return ridePage && !guidance.hasArrived && guidance.nextRide() != null;
    }

    //! The ride whose next departure the map names above it: one whose stop
    //! is near; null aboard and elsewhere.
    function nearRide() as Ride? {
        var ride = guidance.nextRide();
        return ride == null || guidance.hasArrived || guidance.ridePhase >= RidePhase.ABOARD
            || ride.boardAlong - guidance.along > SOON_METRES ? null : ride;
    }

    //! True when the walker has stood still near the ride's stop for
    //! WAIT_SECONDS, in a straight line, for they may wait at the other side.
    private function waitsNear(ride as Ride) as Boolean {
        var route = guidance.route as Route;
        if (!hasFreshFix() || guidance.speed > WAIT_SPEED
                || Geo.distance(x, y, route.xs[ride.board], route.ys[ride.board]) > WAIT_METRES) {
            _stillSince = -1;
            return false;
        }
        if (_stillSince < 0) {
            _stillSince = epochNow();
        }
        return epochNow() - _stillSince >= WAIT_SECONDS;
    }

    //! For the log: how far the stop is, along the route and straight.
    private function toStop(ride as Ride) as String {
        var route = guidance.route as Route;
        return (ride.boardAlong - guidance.along).toNumber() + " m to the stop, "
            + Geo.distance(x, y, route.xs[ride.board], route.ys[ride.board]).toNumber() + " m straight";
    }

    //! Opens the departures once on the way into a station, before the walker
    //! has to choose a platform, or while they wait near a stop in the
    //! street. Returns true when it did.
    private function openRidePage() as Boolean {
        var ride = guidance.nextRide();
        if (ride == null || guidance.ridePhase != RidePhase.NONE || guidance.held || _openedRide == guidance.ridesDone
                || (ride.inStation() ? ride.boardAlong - guidance.along > OPEN_METRES : !waitsNear(ride))) {
            return false;
        }
        _openedRide = guidance.ridesDone;
        ridePage = true;
        dropNames();
        Log.line("ride " + (guidance.ridesDone + 1) + ": departures shown, " + toStop(ride));
        Buzz.short();
        Buzz.light();
        return true;
    }

    //! "Other ways" in the menu: asks the phone for the trips from here. In
    //! a station, without a position, from the stop the walker is at.
    function askOptions() as Void {
        var route = guidance.route;
        var grid = projection;
        var link = _link;
        if (route == null || !isPhoneConnected()) {
            showToast("No phone");
            WatchUi.requestUpdate();
            return;
        }
        // After a ride the walker is where it ended until GPS holds again.
        var off = guidance.ridesDone > 0 && (guidance.held || guidance.ridesDone >= route.rides.size());
        var message = {"t" => "opts", "id" => route.id, "ride" => off ? guidance.ridesDone - 1 : guidance.ridesDone, "off" => off ? 1 : 0};
        if (grid != null && hasFreshFix() && !guidance.held) {
            var degrees = grid.toDegrees(x, y);
            message["lat"] = degrees[0];
            message["lon"] = degrees[1];
        }
        Log.line("ride: asks for other ways");
        if (link != null) {
            link.send(message);
        }
        _optionsAskedAt = epochNow();
        showToast("Looking…");
        WatchUi.requestUpdate();
    }

    //! Takes the phone's trips ("opts", docs/protocol.md) and shows them,
    //! unless the walker has gone on without.
    private function applyOptions(message as Dictionary) as Void {
        var route = guidance.route;
        var list = message["list"];
        if (route == null || message["id"] != route.id || !(list instanceof Array) || _optionsAskedAt < 0) {
            Log.line("phone: ignored other ways");
            return;
        }
        _optionsAskedAt = -1;
        options = [] as Array<Array>;
        for (var i = 0; i < list.size(); i++) {
            var e = list[i];
            if (!(e instanceof Array) || e.size() < 4 || !(e[0] instanceof Number) || !(e[1] instanceof Number)
                    || !(e[2] instanceof String) || !(e[3] instanceof String)) {
                // The number in the list is what the phone knows a trip by.
                options = [] as Array<Array>;
                break;
            }
            options.add(e as Array);
        }
        Log.line("ride: " + options.size() + " other ways");
        if (options.size() == 0) {
            showToast("No other way found");
            return;
        }
        Buzz.short();
        Buzz.light();
        showOptionsMenu(self);
    }

    //! The walker chose one: the phone sends it as a new route.
    function takeOption(i as Number) as Void {
        var route = guidance.route;
        var link = _link;
        if (route == null || link == null || !isPhoneConnected()) {
            showToast("No phone");
        } else {
            Log.line("ride: takes other way " + (i + 1));
            link.send({"t" => "take", "id" => route.id, "n" => i});
            showToast("Changing the route…");
        }
        WatchUi.requestUpdate();
    }

    //! What to look for in the street or on the sign: "tram 26", "IC22".
    function vehicle(d as Departure) as String {
        switch (d.kind) {
            case RideKind.BUS: return "bus " + d.line;
            case RideKind.METRO: return "metro " + d.line;
            case RideKind.TRAM: return "tram " + d.line;
            case RideKind.FERRY: return "ferry " + d.line;
        }
        return d.line;
    }

    //! ", platf. 8"; empty where the stop has none.
    function platformText(d as Departure) as String {
        return d.platform.length() > 0 ? ", platf. " + d.platform : "";
    }

    //! The time of day at epoch, in the watch's 12 or 24 hour format.
    function clock(epoch as Number) as String {
        var info = Gregorian.info(new Time.Moment(epoch), Time.FORMAT_SHORT);
        return Format.clockAfter((info.hour as Number) * 60 + (info.min as Number), 0, System.getDeviceSettings().is24Hour);
    }

    //! "I took another": the walker is on this departure.
    function gotOnThis(departure as Departure) as Void {
        Log.line("ride: the walker took another one");
        handleRide(guidance.gotOnThis(departure, epochNow()));
        WatchUi.requestUpdate();
    }

    //! A platform change is worth a buzz: the walker may be at the old one.
    private function noticePlatform(ride as Ride, before as String) as Void {
        var platform = ride.current.platform;
        if (guidance.nextRide() == ride && guidance.ridePhase < RidePhase.ABOARD && before.length() > 0
                && platform.length() > 0 && !platform.equals(before)) {
            Log.line("ride " + (guidance.ridesDone + 1) + ": another platform");
            showToast("Now platform " + platform);
            Buzz.turnNow();
            Buzz.light();
        }
    }

    //! Asks the phone for the ride's later departures once the walker
    //! scrolls close to the end of the list.
    private function askMoreDepartures(ride as Ride) as Void {
        var route = guidance.route;
        var link = _link;
        var list = ride.departures;
        if (route == null || link == null || ride.plannedKey < 0 || list.size() == 0 || !isPhoneConnected()) {
            return;
        }
        var last = list[list.size() - 1].departs;
        if (list.size() - 1 - list.indexOf(ride.current) > MORE_ROWS || last == _askedAfter) {
            return;
        }
        _askedAfter = last;
        link.send({"t" => "deps", "id" => route.id, "ride" => guidance.ridesDone, "from" => last + 1, "more" => 1});
    }

    //! Takes the way back for a missed stop ("miss", docs/protocol.md).
    private function applyWayBack(message as Dictionary) as Void {
        var route = guidance.route;
        var index = message["ride"];
        if (route == null || message["id"] != route.id || !(index instanceof Number) || index < 0 || index >= route.rides.size()) {
            Log.line("phone: ignored a way back");
            return;
        }
        route.rides[index].wayBack = WayBack.fromMessage(message);
    }

    //! The ride the walker may have missed the stop of: the one they are on,
    //! or in a station the last one. Null without a way back to show.
    function missable() as Ride? {
        var route = guidance.route;
        if (route == null || missed != null) {
            return null;
        }
        var ride = null as Ride?;
        if (guidance.ridePhase >= RidePhase.NEXT_OFF) {
            ride = guidance.currentRide();
        } else if (guidance.held && guidance.ridesDone > 0 && guidance.ridePhase < RidePhase.ABOARD) {
            ride = route.rides[guidance.ridesDone - 1];
        }
        return ride == null || ride.wayBack == null ? null : ride;
    }

    //! "Passed my stop": shows the next stop and what goes back.
    function missedStop() as Void {
        var ride = missable();
        if (ride == null) {
            return;
        }
        Log.line("ride: the walker missed the stop");
        if (guidance.rideIndex >= 0 && guidance.currentRide() == ride) {
            handleRide(guidance.gotOff());
        }
        missed = ride;
        guidance.held = true;
        guidance.away = true;
        showData = false;
        WatchUi.requestUpdate();
    }

    //! Back at the stop after missing it: the way through the station shows.
    function backAtStop() as Void {
        missed = null;
        guidance.away = false;
        stationPage = stationWay() != null;
        feel.mark();
        WatchUi.requestUpdate();
    }

    //! "Walk from here" after a missed stop: off the route, the watch asks
    //! for a new one as always.
    function walkFromHere() as Void {
        missed = null;
        stationPage = false;
        guidance.leaveStation();
        WatchUi.requestUpdate();
    }

    //! "I'm on board" in the menu: the ride's times count from now.
    function gotOn() as Void {
        var ride = guidance.nextRide();
        Log.line("ride: the walker got on" + (ride != null && hasFix ? ", " + toStop(ride) : ""));
        handleRide(guidance.gotOn(epochNow()));
        WatchUi.requestUpdate();
    }

    //! "We are at ...": the ride's times count from that stop.
    function atStop(i as Number) as Void {
        Log.line("ride: the walker says stop " + (i + 1));
        handleRide(guidance.atStop(i, epochNow()));
        WatchUi.requestUpdate();
    }

    //! Asks the phone for the departures of the ride the walker comes to,
    //! waits for or is on, with their live times ("deps", docs/protocol.md).
    private function askDeparturesIfDue(epoch as Number) as Void {
        var ride = guidance.nextRide();
        var route = guidance.route;
        var link = _link;
        if (ride == null || route == null || link == null || ride.plannedKey < 0 || guidance.hasArrived || !isPhoneConnected()) {
            return;
        }
        var wait = ride.current.departs - epoch;
        // Near the stop what leaves before the one followed shows too.
        var near = nearRide() != null;
        if (guidance.rideIndex < 0 && !near && wait > DEPARTURES_AHEAD_SECONDS) {
            return;
        }
        var soon = wait.abs() < DEPARTURES_SOON_SECONDS || (near && ride.leaving(epoch) != null);
        if (epoch - _departuresAskedAt < (soon ? DEPARTURES_SECONDS / 2 : DEPARTURES_SECONDS)) {
            return;
        }
        _departuresAskedAt = epoch;
        var aboard = guidance.ridePhase >= RidePhase.ABOARD;
        link.send({
            "t" => "deps",
            "id" => route.id,
            "ride" => guidance.ridesDone,
            // On board the vehicle's own times matter, and it has left.
            "from" => (aboard ? ride.current.departs : epoch) - DEPARTURES_SECONDS
        });
    }

    //! Takes a ride's departures from the phone; a malformed entry is left out.
    private function applyDepartures(message as Dictionary) as Boolean {
        var route = guidance.route;
        var index = message["ride"];
        var list = message["list"];
        var patterns = message["stops"];
        if (route == null || message["id"] != route.id || !(index instanceof Number) || !(list instanceof Array)
                || !(patterns instanceof Array) || index < 0 || index >= route.rides.size()) {
            Log.line("phone: ignored departures");
            return false;
        }
        var departures = [] as Array<Departure>;
        for (var i = 0; i < list.size(); i++) {
            var departure = Departure.fromEntry(list[i] as Object?, patterns);
            if (departure != null) {
                departures.add(departure);
            }
        }
        var aboard = index == guidance.rideIndex && guidance.ridePhase >= RidePhase.ABOARD;
        var ride = route.rides[index];
        var platform = ride.current.platform;
        var from = message["from"];
        var to = message["to"];
        if (from instanceof Number && to instanceof Number) {
            ride.mergeDepartures(departures, from, to, aboard);
        } else {
            // A phone before 0.46 sends the whole list.
            ride.setDepartures(departures, aboard);
        }
        guidance.chooseDepartures(epochNow(), travelSpeed());
        Log.line("ride " + (index + 1) + ": " + departures.size() + " departures from the phone, follows the one in "
            + (ride.current.departs - epochNow()) + " s" + (ride.current.live ? ", live" : ", scheduled"));
        noticePlatform(ride, platform);
        return true;
    }

    //! UP (-1) and DOWN (1) on the ride page: the departure before or after
    //! the one followed while waiting, and other stops while on board.
    //! Returns false on the other pages, where they zoom.
    function moveOnRide(step as Number) as Boolean {
        if (showsStation() && !showData) {
            var way = stationWay() as StationWay;
            if (!way.move(step) && step > 0) {
                // Past the last step: what leaves next, or the map.
                stationPage = false;
                ridePage = guidance.nextRide() != null;
            }
            feel.note(epochNow(), Feel.STEP_MOVED, way.at);
            feel.mark();
            return true;
        }
        var ride = guidance.nextRide();
        if (ride == null || showData || missed != null || !showsRide()) {
            return false;
        }
        if (guidance.ridePhase < RidePhase.ABOARD) {
            ride.take(epochNow(), step);
            askMoreDepartures(ride);
            return true;
        }
        var before = firstStop();
        // The first press only shows the list of stops.
        if (scrollsStops()) {
            _stopScroll += step;
            if (firstStop() == before) {
                _stopScroll -= step;
            }
        }
        _scrollUntil = now() + SCROLL_SECONDS;
        return true;
    }

    //! True while the list of stops stays where UP or DOWN left it.
    function scrollsStops() as Boolean {
        return _scrollUntil >= 0;
    }

    private function stopScrolling() as Void {
        _stopScroll = 0;
        _scrollUntil = -1;
    }

    //! The stop in the first row of the ride page's list: the next one, or
    //! where the walker scrolled to. The last row always has the walker's own.
    function firstStop() as Number {
        var ride = guidance.currentRide();
        var last = ride == null ? 0 : ride.current.stopNames.size() - STOP_ROWS;
        var first = guidance.rideStopsPassed + _stopScroll;
        return first < 0 || last < 0 ? 0 : first > last ? last : first;
    }

    //! "I got off" in the ride menu.
    function gotOff() as Void {
        Log.line("ride: the walker got off");
        handleRide(guidance.gotOff());
        // The page of the next ride shows how long the walk there is.
        guidance.chooseDepartures(epochNow(), travelSpeed());
        WatchUi.requestUpdate();
    }

    //! "Not on board" in the ride menu: the timetable shows again.
    function notAboard() as Void {
        handleRide(guidance.notAboard(epochNow()));
        guidance.chooseDepartures(epochNow(), travelSpeed());
        WatchUi.requestUpdate();
    }

    //! Seconds since 1970 on the wall clock, which the timetable uses.
    function epochNow() as Number {
        return Time.now().value() + clockShift;
    }

    //! Says hello whenever the phone connects, so it can resend a route the
    //! watch missed (docs/protocol.md), and redraws the phone icon.
    function checkPhone() as Void {
        var connected = PhoneLink.isConnected();
        _phoneConnected = connected;
        if (connected && !_wasConnected) {
            sendHello();
        }
        if (connected != _wasConnected) {
            Log.line(connected ? "phone: connected" : "phone: not connected");
            WatchUi.requestUpdate();
        }
        _wasConnected = connected;
        _checks++;
        if (_checks % HEARTBEAT_CHECKS == 0) {
            logHeartbeat();
            updateColours();
        }
    }

    //! Logs once a minute that the app is alive, with how many GPS events
    //! came in that minute and the accuracy the watch itself reports, which
    //! tells a sky without satellites from events that do not reach the app.
    //! The battery level, the fixes that redrew the screen and the time
    //! each frame took measure what GPS and drawing cost (docs/simulator.md).
    private function logHeartbeat() as Void {
        var stats = System.getSystemStats();
        var d = _diagnostics;
        if (d != null) {
            d.gauge(stats.battery, stats.charging);
        }
        // One short line: the watch keeps only the last 10 KB of the log, and
        // these were two fifths of it. A state shows only when it is unusual.
        Log.line("alive: " + _gpsEvents + " gps, accuracy " + _gpsAccuracy + "/" + Position.getInfo().accuracy
            + (gpsRunning ? "" : ", gps off") + (hasFix ? "" : ", no fix") + (fromPhone ? ", phone gps" : "")
            + (recorder.isRecording() ? "" : ", not recording")
            + ", " + _fixes + " fixes " + _fixRedraws + " redrew, " + _frames + " frames "
            + (_frames > 0 ? _frameMs / _frames : 0) + "/" + _frameMaxMs + " ms, "
            + stats.freeMemory / 1024 + " KB, " + stats.battery.format("%.1f") + "%");
        _gpsEvents = 0;
        _fixes = 0;
        _fixRedraws = 0;
        _frames = 0;
        _frameMs = 0;
        _frameMaxMs = 0;
    }

    //! The view has been covered by another page.
    function hidePage() as Void {
        _pendingSecond = -1;
        var d = _diagnostics;
        if (d != null) {
            d.hide(millis());
        }
    }

    //! Measure actual draws, even when the OS combines update requests.
    function pageFrame(page as Number, began as Number) as Void {
        var ms = millis() - began;
        var d = _diagnostics;
        if (d != null) {
            d.frame(page, began, ms);
        }
        noteFrame(ms);
    }

    //! Counts a frame MapView drew in ms milliseconds, for the heartbeat.
    function noteFrame(ms as Number) as Void {
        _drawing = false;
        _frameInfo = null;
        _frames++;
        _frameMs += ms;
        if (ms > _frameMaxMs) {
            _frameMaxMs = ms;
        }
    }

    //! Logs a change of GPS accuracy, and counts the event. Usable and good
    //! (3 and 4) alternate every few seconds in the open, so a change
    //! between them is left to the minute's alive line.
    private function noteGpsEvent(accuracy as Number) as Void {
        if (accuracy != _gpsAccuracy) {
            if (accuracy < Position.QUALITY_USABLE || _gpsAccuracy < Position.QUALITY_USABLE) {
                Log.line("gps: accuracy " + accuracy);
                noteGps("accuracy " + accuracy);
            }
            _gpsAccuracy = accuracy;
        }
        _gpsEvents++;
        _eventsSinceFix++;
        _lastGpsEventMs = millis();
    }

    //! Moves the track from one grid to another. A point the new grid cannot
    //! hold, more than GRID_REACH_METRES from its origin, goes.
    private function moveTrack(from as Geo.Projection, to as Geo.Projection) as Void {
        var xs = [] as Array<Float>;
        var ys = [] as Array<Float>;
        var ts = [] as Array<Number>;
        for (var i = 0; i < track.xs.size(); i++) {
            var degrees = from.toDegrees(track.xs[i], track.ys[i]);
            var point = to.toLocal(degrees[0], degrees[1]);
            if (point[0].abs() <= GRID_REACH_METRES && point[1].abs() <= GRID_REACH_METRES) {
                xs.add(point[0]);
                ys.add(point[1]);
                ts.add(track.ts[i]);
            }
        }
        track.xs = xs;
        track.ys = ys;
        track.ts = ts;
    }

    //! A new route, or none: nothing of the last station stays.
    private function leaveStation() as Void {
        sendFeel(true);
        feel.run(false);
        stationPage = false;
        missed = null;
        _bareWay = null;
        ridePage = false;
        options = [] as Array<Array>;
        _optionsAskedAt = -1;
        _openedRide = -1;
        _otherTrain = -1;
        _wasHeld = false;
        _askedAfter = 0;
        _stopsNoted = 0;
    }

    //! Stop on the phone: navigation ends, and the recording pauses with the
    //! menu that ends it, saves it to Garmin or resumes it, for only the
    //! walker knows which. A second copy of the message changes nothing.
    private function stopByPhone() as Void {
        var active = guidance.route != null || recorder.isRecording();
        if (guidance.route != null) {
            stopNavigation(false);
        }
        setGps(!ended);
        if (ended || !active) {
            return;
        }
        showToast("Stopped on the phone");
        if (!recorder.hasSession()) {
            return;
        }
        if (recorder.isRecording()) {
            pauseRecording();
        }
        Buzz.long();
        Buzz.light();
        // The menu that is open now offers what no longer applies.
        var shown = WatchUi.getCurrentView()[0];
        if (shown instanceof WatchUi.Menu2) {
            WatchUi.popView(WatchUi.SLIDE_IMMEDIATE);
        }
        showWalkMenu(self);
    }

    //! Ends navigation on the watch; onWatch says who ended it, for the log.
    //! The walk's grid goes too, so the waiting page neither grows the track
    //! nor redraws on every fix. The track stays for a walk that replaces
    //! this one on the same grid (applyRouteMessage), and for the summary.
    //! A recording carries on.
    function stopNavigation(onWatch as Boolean) as Void {
        Log.line(onWatch ? "navigation: stopped on the watch" : "navigation: stopped by the phone");
        endAboard();
        guidance.clear();
        leaveStation();
        _deferredMs = -1;
        stopScrolling();
        forgetSurroundings();
        if (_ridePaused) {
            _ridePaused = false;
            if (!onWatch && recorder.hasSession()) {
                recorder.start(riding);
                noteGps("recording");
            }
        }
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
        if (!onWatch && recorder.hasSession()) {
            checkPhoneGps(millis());
        }
        Application.Storage.deleteValue(KEY_ROUTE);
        deleteStoredStreets(0);
    }

    //! Handles one GPS fix.
    function onPosition(info as Position.Info) as Void {
        noteGpsEvent(info.accuracy as Number);
        if (ended) {
            // The summary page follows nothing.
            return;
        }
        var location = info.position;
        if (location == null || info.accuracy < Position.QUALITY_USABLE) {
            _ownStreak = 0;
            var d = _diagnostics;
            if (d != null) {
                var poor = location != null && info.accuracy == Position.QUALITY_POOR;
                d.event(_lastGpsEventMs, poor ? RideDiagnostics.POOR : RideDiagnostics.EMPTY, false);
            }
        }
        if (location == null || info.accuracy < Position.QUALITY_POOR) {
            return;
        }
        var degrees = location.toDegrees();
        var speed = info.speed;
        _fixes++;
        if (watchPosition(degrees[0].toDouble(), degrees[1].toDouble(), info.heading,
                speed == null ? 0.0f : speed, now(), info.accuracy >= Position.QUALITY_USABLE)) {
            _fixRedraws++;
        }
    }

    //! Moves the walker to a position given in degrees; the demo build calls
    //! this too. Returns true when the fix redraws the screen.
    function updatePosition(lat as Double, lon as Double, headingRadians as Float?, speed as Float, time as Number) as Boolean {
        return watchPosition(lat, lon, headingRadians, speed, time, true);
    }

    //! Poor fixes can guide when nothing better is available. While the
    //! phone supplies fresh positions, wait for reliable watch GPS.
    private function watchPosition(lat as Double, lon as Double, headingRadians as Float?, speed as Float,
            time as Number, usable as Boolean) as Boolean {
        _lastWatchPositionMs = millis();
        if (usable) {
            noteOwnFix(_lastWatchPositionMs);
            _catchingUp = false;
        }
        if (isPaused()) {
            // Report the live receiver state without moving the saved point.
            // hasFreshFix stays false until a new position after resume.
            _lastGoodFixMs = _lastWatchPositionMs;
            gpsReady = true;
            return false;
        }
        if (fromPhone && !gpsLost() && _ownStreak < GPS_RECOVERY_FIXES) {
            if (usable) {
                _heldAt = epochNow();
                _heldLat = lat;
                _heldLon = lon;
                _heldHeading = headingRadians;
                _heldSpeed = speed;
            }
            return false;
        }
        // Never allow waiting for the phone to expire an available watch fix.
        if (_catchingUp && !usable && _lastWatchPositionMs - _lastGoodFixMs < GPS_LOST_MS - 2000) {
            return false;
        }
        _catchingUp = false;
        _heldAt = -1;
        return useWatch(lat, lon, headingRadians, speed, time, usable, _lastWatchPositionMs, epochNow());
    }

    //! Phone expiry can fall between watch fixes. Use a held point once,
    //! keeping its real age and leaving the recovery streak unchanged.
    private function useHeldFix(time as Number) as Void {
        if (_heldAt < 0 || !fromPhone || time - _lastGoodFixMs < PHONE_GPS_LOST_MS) {
            return;
        }
        var measured = _heldAt;
        _heldAt = -1;
        if (!ended && !isPaused() && time - _ownFixMs < GPS_LOST_MS && _ownFixMs > _lastGoodFixMs) {
            useWatch(_heldLat, _heldLon, _heldHeading, _heldSpeed, _ownFixMs / 1000, true, _ownFixMs, measured);
        }
    }

    private function useWatch(lat as Double, lon as Double, headingRadians as Float?, speed as Float,
            time as Number, usable as Boolean, fixMs as Number, measured as Number) as Boolean {
        var switched = fromPhone;
        if (switched) {
            fromPhone = false;
            guidance.lagSeconds = 0.0f;
            _ownBackMs = millis();
            noteGps(usable ? "using watch" : "using poor watch fix");
            if (_ownStreak >= GPS_RECOVERY_FIXES) {
                Log.line("phone gps: the watch's own is back");
                showToast("Watch GPS is back");
            }
        }
        measure(lat, lon, false);
        return follow(lat, lon, headingRadians, speed, time, fixMs, measured, switched);
    }

    //! The freshness deadline follows the measurement, including time
    //! spent waiting for the phone link.
    private function follow(lat as Double, lon as Double, headingRadians as Float?, speed as Float,
            time as Number, fixMs as Number, measured as Number, switched as Boolean) as Boolean {
        var regained = _wasLost || gpsLost();
        var refresh = switched || regained || !gpsReady;
        _wasLost = false;
        _lastGoodFixMs = fixMs;
        var d = _diagnostics;
        if (d != null) {
            d.source(millis(), fixMs + (fromPhone ? PHONE_GPS_LOST_MS : GPS_LOST_MS), fromPhone);
        }
        if (regained) {
            Log.line(fromPhone ? "gps: back from phone" : "gps: back from watch");
        }
        if (!gpsReady) {
            // One buzz, as the watch's own activities do, says it can go.
            Log.line("gps: ready");
            Buzz.short();
        }
        var grid = projection;
        if (grid == null && recorder.hasSession() && !ended) {
            // A recording without a route keeps its track on the grid of the
            // walk the phone's Stop ended, or on one centred on its first fix.
            var kept = _endedGrid;
            grid = kept != null ? kept : new Geo.Projection(lat, lon);
            projection = grid;
            _endedGrid = null;
        }
        if (grid == null) {
            // The waiting page only says whether GPS is ready.
            if (!refresh) {
                return false;
            }
            gpsReady = true;
            WatchUi.requestUpdate();
            return true;
        }
        var local = grid.toLocal(lat, lon);
        if (guidance.route == null && (local[0].abs() > FREE_REACH_METRES || local[1].abs() > FREE_REACH_METRES)) {
            // A long free ride: the grid moves to the rider, and the track with it.
            var next = new Geo.Projection(lat, lon);
            moveTrack(grid, next);
            var lastDegrees = grid.toDegrees(x, y);
            var last = next.toLocal(lastDegrees[0], lastDegrees[1]);
            x = last[0];
            y = last[1];
            projection = next;
            grid = next;
            local = [0.0f, 0.0f] as Array<Float>;
            Log.line("grid: moved to the rider after " + (FREE_REACH_METRES / 1000).toNumber() + " km");
            // Where the last "here" went is on the old grid.
            _hereTime = -1;
            freeStreet = "";
        }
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
        // A delayed phone fix can replace a poor watch fix on screen.
        // Keep the recorded track in time order across that switch.
        if (guidance.ridePhase < RidePhase.ABOARD) {
            var n = track.ts.size();
            if (!fromPhone || n == 0 || measured >= track.ts[n - 1]) {
                track.add(x, y, measured);
            }
        }
        if (recorder.hasSession() && !_hasStart) {
            _startLat = lat;
            _startLon = lon;
            _hasStart = true;
        }
        if (guidance.route == null) {
            // A free ride's page redraws every second (tick); its arrows
            // turn with the heading.
            if (headingRadians != null && speed >= MIN_HEADING_SPEED) {
                steerHeading(headingRadians);
            }
            if (isFree()) {
                askHere(time);
                dropStaleStreet();
                passLandmarks();
            }
            if (switched || regained) {
                WatchUi.requestUpdate();
                return true;
            }
            return false;
        }
        guidance.speed = speed;
        var wasOff = guidance.isOffRoute;
        var event = guidance.update(x, y, time);
        if (wasOff && !guidance.isOffRoute) {
            // A turn alert may take priority over BACK_ON_ROUTE.
            rerouting = false;
            reroutesUnanswered = 0;
        }
        if (headingRadians != null && speed >= MIN_HEADING_SPEED) {
            steerHeading(headingRadians);
        }
        handle(event, time);
        var rideEvent = guidance.updateRide(epochNow(), true);
        handleRide(rideEvent);
        if (rideEvent != GuidanceEvent.NONE) {
            if (d != null) {
                d.phase(millis(), diagnosticPhase());
            }
            event = rideEvent;
        }
        var asked = requestRerouteIfDue(time);
        if (!asked && !refresh && event == GuidanceEvent.NONE) {
            if (!changedOnScreen(speed)) {
                return false;
            }
            if ((showData || showsArrival()) && guidanceState() == _drawnState) {
                return requestTimedFrame(epochNow());
            }
        }
        rememberMap();
        WatchUi.requestUpdate();
        return true;
    }

    private function rememberMap() as Void {
        _deferredMs = -1;
        _drawnAt = _lastFixTime;
        _drawnTurn = guidance.distanceToNextTurn();
        _drawnX = x;
        _drawnY = y;
        _drawnHeading = heading;
        _drawnState = guidanceState();
        _drawnScale = scale();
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
        if (guidanceState() != _drawnState) {
            return true;
        }
        if (showData || showsArrival()) {
            return recorder.isRecording() && _shownSecond != epochNow();
        }
        if (toast != null && now() <= _toastUntil) {
            return true;
        }
        if (showsRide() || showsStation() || missed != null) {
            return false;
        }
        if (_deferredMs >= 0) {
            return true;
        }
        var turned = (heading - _drawnHeading).abs();
        if (turned > Math.PI) {
            turned = 2.0f * Math.PI - turned;
        }
        if (turned >= REDRAW_RADIANS) {
            return true;
        }
        // The junction view zooms on every fix near a turn.
        var zoom = scale();
        if ((zoom - _drawnScale).abs() > 0.02f * zoom) {
            return true;
        }
        var moved = Geo.distance(_drawnX, _drawnY, x, y);
        if (speed < MIN_HEADING_SPEED) {
            return moved >= STILL_METRES;
        }
        var turn = guidance.distanceToNextTurn();
        var pixels = !guidance.isOffRoute && turn * zoom > TURN_OFF_MAP_PIXELS ? FAR_REDRAW_PIXELS : REDRAW_PIXELS;
        var shift = moved * zoom;
        if (shift < pixels) {
            return false;
        }
        // On a straight ride defer at most one frame, never a guidance update.
        if (riding && !fromPhone && _phoneGpsSince < 0 && !guidance.isOffRoute && !guidance.missedTurn
                && guidance.offset <= SNAP_METRES && turn > 250.0f && turn > guidance.firstAlertMetres()
                && shift < 6.0f && _lastFixTime - _drawnAt < 2
                && Format.distance(_drawnTurn).equals(Format.distance(turn))) {
            _deferredMs = millis();
            return false;
        }
        return true;
    }

    //! The guidance facts the screens show that a small move does not change.
    private function guidanceState() as Number {
        var g = guidance;
        return g.nextTurn * 16 + (g.missedTurn ? 1 : 0) + (g.isOffRoute ? 2 : 0) + (g.hasArrived ? 4 : 0) + (rerouting ? 8 : 0)
            + (g.rideByClock ? 524288 : 0) + (g.getOffSure ? 262144 : 0) + (g.rideIndex + 1) * 1048576 + g.ridePhase * 8388608 + g.rideStopsPassed * 67108864;
    }

    //! Handles one message from the phone app.
    function onMessage(message as Dictionary) as Void {
        var type = message["t"];
        if (!(type instanceof String)) {
            Log.line("phone: ignored a message without a type");
            return;
        }
        if (type.equals("streets")) {
            // A chunk redraws once it is indexed (indexStreets).
            addStreetChunk(message);
            return;
        }
        if (type.equals("route")) {
            applyRouteMessage(message, true);
        } else if (type.equals("deps")) {
            if (!applyDepartures(message)) {
                return;
            }
        } else if (type.equals("opts")) {
            applyOptions(message);
        } else if (type.equals("miss")) {
            applyWayBack(message);
            return;
        } else if (type.equals("free")) {
            // Free ride on the phone.
            if (recorder.hasSession() || guidance.route != null || ended) {
                Log.line("phone: free ride ignored, the watch records already");
                return;
            }
            var ride = false;
            if (message["ride"] instanceof Number) {
                ride = (message["ride"] as Number) == 1;
            }
            startFree(ride);
            var id = message["fid"];
            if (id instanceof Number) {
                _freeId = id;
            }
            return;
        } else if (type.equals("pos")) {
            applyPhonePosition(message);
            return;
        } else if (type.equals("here")) {
            if (!applyHere(message)) {
                return;
            }
        } else if (type.equals("got")) {
            // History has a walk's summary.
            var end = message["end"];
            if (end instanceof Number || end instanceof Long) {
                summaryDelivered((end as Numeric).toNumber());
            }
            return;
        } else if (type.equals("locate")) {
            // "Reroute now" on the phone.
            if (isPaused()) {
                return;
            }
            useHeldFix(millis());
            showToast(sendReroute(_lastFixTime) ? "Rerouting…" : "No GPS fix yet");
        } else if (type.equals("stop") && message["end"] instanceof Number) {
            var id = message["fid"];
            if (id instanceof Number && (!isFree() || _freeId != id)) {
                Log.line("phone: ignored the stop of another recording");
                return;
            }
            stopByPhone();
        } else if (type.equals("stop")) {
            stopNavigation(false);
            // The waiting page says when GPS is ready for the next walk; the
            // summary page needs none.
            setGps(!ended);
            showToast("Navigation ended");
        } else {
            Log.line("phone: ignored message type " + type);
            return;
        }
        WatchUi.requestUpdate();
    }

    //! Uses a route from the phone; announce is false when restoring at start-up.
    //! A message with a field of the wrong type is dropped rather than crash
    //! the app; the next hello asks for the route again.
    function applyRouteMessage(message as Dictionary, announce as Boolean) as Void {
        if (!isRouteMessage(message)) {
            Log.line("phone: ignored a malformed route");
            return;
        }
        var lat0 = (message["lat0"] as Numeric).toDouble();
        var lon0 = (message["lon0"] as Numeric).toDouble();
        var grid = projection;
        if (grid == null || !grid.hasOrigin(lat0, lon0)) {
            // A new grid: the old streets belong to the old one. While a
            // recording carries on, as when a route joins a free ride, its
            // track moves to the new grid; otherwise it starts afresh
            // (docs/navigation.md).
            var next = new Geo.Projection(lat0, lon0);
            var old = grid != null ? grid : _endedGrid;
            if (old == null || !recorder.hasSession() || ended) {
                track.clear();
            } else if (!old.hasOrigin(lat0, lon0)) {
                moveTrack(old, next);
            }
            projection = next;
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
            nameStations(current, route);
            storeRoute(message);
            Log.line("route: " + route.id + " again, with names");
            return;
        }
        Log.line("route: " + route.id + ", " + route.xs.size() + " points, " + route.turns.size() + " turns"
            + (announce ? "" : ", restored")
            + (rerouting ? ", " + (millis() - _rerouteAskedMs) / 1000 + " s after the reroute request" : ""));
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
            // Ignore the old satellite setting at index 5, including on restored routes.
            // A phone before 0.13 sends six: Auto.
            var chosen = config.size() >= 7 ? config[6] : null;
            colours = chosen instanceof Number && chosen >= COLOURS_AUTO && chosen <= COLOURS_LIGHT ? chosen : COLOURS_AUTO;
            // A phone before 0.24 sends seven: the mode's average. The phone's is in centimetres per second.
            var speed = config.size() >= 8 ? config[7] : null;
            usualSpeed = speed instanceof Number && speed > 0 ? (speed as Number) / 100.0f : (ride ? Format.RIDING_SPEED : Format.WALKING_SPEED);
            var trial = config.size() >= 9 ? config[8] : null;
            feelCounts = false;
            if (trial instanceof Number && trial == 1) {
                feelCounts = true;
            }
        }
        updateColours();
        var wasOff = guidance.isOffRoute || rerouting;
        var extra = guidance.walkedOffRoute + route.length - guidance.remainingWhenLeft;
        endAboard();
        leaveStation();
        guidance.setRoute(route);
        _deferredMs = -1;
        stopScrolling();
        _departuresAskedAt = 0;
        if (_ridePaused) {
            // The new route pauses it again if the walker is still riding.
            _ridePaused = false;
            recorder.start(riding);
        }
        rerouting = false;
        reroutesUnanswered = 0;
        _arrivalDismissed = false;
        setGps(true);
        startRecording();
        noteRoute(route);
        if (!isPaused() && hasFreshFix()) {
            handle(guidance.update(x, y, _lastFixTime), _lastFixTime);
        }
        storeRoute(message);
        if (announce) {
            // The mode, so a walk sent as a ride shows at the start (docs/navigation.md).
            showToast(wasOff ? "New route " + Format.difference(extra) : "Route received: " + activityWord());
            introduceButtons();
            Buzz.short();
        }
    }

    //! The same route with its stations' entrances and the part of each train
    //! to board, which the phone finds after sending it. The walker's place
    //! on a way stays, counted from its end: an entrance comes first.
    private function nameStations(current as Route, named as Route) as Void {
        for (var i = 0; i < current.rides.size() && i < named.rides.size(); i++) {
            current.rides[i].part = named.rides[i].part;
        }
        if (named.ways.size() != current.rides.size() + 1) {
            return;
        }
        for (var i = 0; i < named.ways.size(); i++) {
            var old = i < current.ways.size() ? current.ways[i] : null;
            var way = named.ways[i];
            if (old != null && way != null && old.at > 0) {
                var at = old.at + way.size() - old.size();
                way.at = at < 0 ? 0 : at >= way.size() ? way.size() - 1 : at;
            }
        }
        current.ways = named.ways;
    }

    private function storeRoute(message as Dictionary) as Void {
        // Phone messages hold only storable values (docs/protocol.md).
        try {
            Application.Storage.setValue(KEY_ROUTE, message as Dictionary<Application.Storage.KeyType, Application.Storage.ValueType>);
        } catch (e instanceof Lang.StorageFullException) {
            // The route lasts until the app closes; the hello asks for it again.
            Log.line("route: storage full");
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
            Log.line("phone: ignored a malformed street chunk");
            return;
        }
        if (id == heldStreetsId()) {
            return;
        }
        var set = streets;
        if (set == null || set.id != id || id != _chunkSetId || _chunks.size() != total) {
            // A new set. The old one goes at once, since two full sets do not
            // fit in memory, and the new one draws chunk by chunk: the phone
            // sends the streets nearest the start of the route first.
            _chunkSetId = id;
            _chunks = new Array<String?>[total];
            stopIndexTimer();
            streets = null;
            var points = message["n"];
            var room = total * CHUNK_POINTS;
            if (points instanceof Number && points > 0 && points <= MAX_SET_POINTS) {
                room = points;
            }
            set = new Streets(id, room);
            streets = set;
        }
        if (seq < 0 || seq >= total || _chunks[seq] != null) {
            return;
        }
        Log.line("streets: chunk " + seq + " of " + total + ", set " + id);
        _chunks[seq] = data;
        set.add(Codec.fromBase64(data));
        var complete = [] as Array<String>;
        for (var i = 0; i < total; i++) {
            var chunk = _chunks[i];
            if (chunk == null) {
                break;
            }
            complete.add(chunk);
        }
        if (complete.size() == total) {
            Log.line("streets: set " + id + " complete, " + total + " chunks");
            storeStreets(id, complete, set.xs.size());
            _chunkSetId = -1;
            _chunks = [] as Array<String?>;
            set.complete = true;
        }
        startIndexing(true);
    }

    //! Keeps a complete street set for the next start. The set's key goes
    //! last and only after the old one is gone, so a write cut short never
    //! pairs one set's key with another set's chunks; chunks the old set had
    //! beyond the new count are deleted. When storage is full nothing is
    //! kept, and the set lasts until the app closes.
    private function storeStreets(id as Number, chunks as Array<String>, points as Number) as Void {
        deleteStoredStreets(chunks.size());
        try {
            for (var i = 0; i < chunks.size(); i++) {
                Application.Storage.setValue(KEY_STREET_CHUNK + i, chunks[i]);
            }
            Application.Storage.setValue(KEY_STREETS, [id, chunks.size(), points]);
        } catch (e instanceof Lang.StorageFullException) {
            // The key was not written, so only the new chunks are there.
            Log.line("streets: storage full");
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
        if (meta instanceof Array && meta.size() >= 2 && meta[1] instanceof Number) {
            for (var i = from; i < (meta[1] as Number); i++) {
                Application.Storage.deleteValue(KEY_STREET_CHUNK + i);
            }
        }
    }

    //! Indexes the street set's queued chunks, a step every INDEX_MS; with
    //! indexNow the first step runs at once, so a small chunk shows at once.
    private function startIndexing(indexNow as Boolean) as Void {
        if (indexNow) {
            indexStreets();
        }
        var set = streets;
        if (set != null && set.hasQueued() && _indexTimer == null) {
            var timer = new Timer.Timer();
            timer.start(method(:indexStreets), INDEX_MS, true);
            _indexTimer = timer;
        }
    }

    //! Indexes the next part of the street set. Once the chunks that have
    //! arrived are indexed it redraws, so the streets fill in chunk by chunk.
    //! The index timer calls it, and so do the tests.
    function indexStreets() as Void {
        var set = streets;
        if (set != null && set.hasQueued()) {
            set.index(INDEX_POINTS);
            if (!set.hasQueued()) {
                if (set.complete) {
                    Log.line("streets: set " + set.id + " drawn, " + set.size() + " streets, free "
                        + System.getSystemStats().freeMemory / 1024 + " KB");
                }
                if (guidance.route != null && !showData && !showsArrival() && !showsRide() && !ended) {
                    WatchUi.requestUpdate();
                }
            }
        }
        if (set == null || !set.hasQueued()) {
            stopIndexTimer();
        }
    }

    //! Stops indexing; the callers drop the street set too.
    private function cancelStreets() as Void {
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
        // [id, chunks, points]; an app before 0.17 kept no point count.
        if (!(meta instanceof Array) || meta.size() < 2) {
            return;
        }
        var points = meta.size() >= 3 && meta[2] instanceof Number ? meta[2] as Number : 0;
        var chunks = [] as Array<String>;
        for (var i = 0; i < (meta[1] as Number); i++) {
            var chunk = Application.Storage.getValue(KEY_STREET_CHUNK + i);
            if (!(chunk instanceof String)) {
                return;
            }
            chunks.add(chunk);
        }
        // Start-up has just decoded the route; the timer does all the indexing.
        streets = Streets.fromChunks(meta[0] as Number, chunks, points);
        startIndexing(false);
    }

    //! Logs a turn alert with the turn's number, code and the metres to it
    //! and from the route, so a buzz on a straight road can be traced to its
    //! turn afterwards. No position.
    private function logAlert(what as String) as Void {
        var route = guidance.route;
        var i = guidance.nextTurn;
        if (route == null || i >= route.turns.size()) {
            return;
        }
        Log.line("alert: " + what + ", turn " + i + " code " + route.turns[i].code + ", "
            + guidance.distanceToNextTurn().toNumber() + " m ahead, " + guidance.offset.toNumber() + " m off the route");
    }

    //! Acts on a guidance event. Every alert lights the screen too, so at
    //! night the watch shows the junction as it buzzes.
    private function handle(event as Number, time as Number) as Void {
        if (event != GuidanceEvent.NONE) {
            dropNames();
        }
        if (event == GuidanceEvent.TURN_SOON) {
            logAlert("turn soon");
            Buzz.turnSoon();
            Buzz.light();
        } else if (event == GuidanceEvent.TURN_NOW || event == GuidanceEvent.MISSED_TURN) {
            logAlert(event == GuidanceEvent.TURN_NOW ? "turn now" : "missed turn");
            Buzz.turnNow();
            Buzz.light();
        } else if (event == GuidanceEvent.OFF_ROUTE) {
            Log.line("guidance: off route");
            Buzz.long();
            Buzz.light();
        } else if (event == GuidanceEvent.BACK_ON_ROUTE) {
            Log.line("guidance: back on route");
            Buzz.short();
        } else if (event == GuidanceEvent.ARRIVED) {
            Log.line("guidance: arrived");
            _arrivedAt = epochNow();
            Buzz.long();
            Buzz.light();
            var link = _link;
            var route = guidance.route;
            if (link != null && route != null) {
                link.send({"t" => "arrived", "id" => route.id});
            }
        }
    }

    //! Acts on a ride event (Guidance.updateRide): the get-off alerts, and
    //! the recording paused while riding, so the walk has no stretch at the
    //! vehicle's speed (docs/navigation.md, "Public transport"). The log
    //! names the ride's number, not its line or stops.
    private function handleRide(event as Number) as Void {
        if (event == GuidanceEvent.NONE) {
            return;
        }
        stopScrolling();
        dropNames();
        if (event != GuidanceEvent.RIDE_ENDED) {
            ridePage = true;
        }
        var how = guidance.rideByClock ? "by the timetable" : "by GPS";
        var ride = "ride " + (guidance.rideIndex + 1);
        if (event == GuidanceEvent.AT_STOP) {
            var current = guidance.currentRide() as Ride;
            Log.line(ride + ": at the stop, departs in " + (current.current.departs - epochNow()) + " s, " + how);
        } else if (event == GuidanceEvent.BOARDED) {
            Log.line(ride + ": aboard, " + how);
        } else if (event == GuidanceEvent.NEXT_STOP_OFF) {
            Log.line(ride + ": next stop is the walker's, " + how);
            Buzz.turnSoon();
            Buzz.light();
        } else if (event == GuidanceEvent.GET_OFF) {
            // By the timetable the page says "next", not "arriving now".
            Log.line(ride + ": get off, " + how);
            Buzz.turnNow();
            Buzz.light();
        } else if (event == GuidanceEvent.RIDE_ENDED || event == GuidanceEvent.NOT_ABOARD) {
            if (event == GuidanceEvent.NOT_ABOARD) {
                // The ride did not begin, so neither its time nor the ride counts.
                Log.line("ride: not on board, " + how);
                _aboardSince = -1;
            } else {
                Log.line("ride: ended, " + how);
                feel.mark();
                stationPage = stationWay() != null;
                ridePage = false;
            }
            endAboard();
            if (_ridePaused) {
                _ridePaused = false;
                recorder.start(riding);
                Log.line("recording: on after the ride");
                noteGps("recording");
            }
            return;
        }
        if (guidance.ridePhase >= RidePhase.ABOARD && _aboardSince < 0) {
            var boarded = guidance.currentRide() as Ride;
            _aboardRide = boarded;
            _aboardSince = guidance.boardedByClock ? boarded.current.departs : epochNow();
            _stopsNoted = 0;
            feel.startRide();
        }
        if (guidance.ridePhase >= RidePhase.ABOARD && recorder.isRecording()) {
            recorder.pause();
            _ridePaused = true;
            Log.line("recording: paused for the ride");
            noteGps("aboard");
        }
    }

    //! Returns true when it asked the phone for a new route.
    private function requestRerouteIfDue(time as Number) as Boolean {
        if (!guidance.isOffRoute || guidance.hasArrived || guidance.rideIndex >= 0 || !autoReroute || !isPhoneConnected()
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
        if (isPaused() || route == null || grid == null || link == null || !hasFreshFix()) {
            return false;
        }
        _lastRerouteAt = time;
        reroutesUnanswered++;
        rerouting = true;
        _rerouteAskedMs = millis();
        Log.line("reroute: asked, " + reroutesUnanswered + " unanswered");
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

    //! The hello: the ids the watch holds, its version, the chunks it has
    //! of a street set still arriving, so the phone resends only the rest,
    //! and the oldest summary History does not have yet.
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
        if (_unsent.size() > 0) {
            var unsent = _unsent[0];
            hello["sum"] = unsent["sum"];
            if (unsent.hasKey("trk")) {
                hello["trk"] = unsent["trk"];
            }
            if (unsent.hasKey("trkt")) {
                hello["trkt"] = unsent["trkt"];
            }
            if (unsent.hasKey("gps")) {
                hello["gps"] = unsent["gps"];
            }
        }
        return hello;
    }

    //! The id of the complete street set the watch holds, or -1. A set still
    //! being indexed counts: it has arrived, and the phone need not resend it.
    private function heldStreetsId() as Number {
        var set = streets;
        return set == null || !set.complete ? -1 : set.id;
    }

    //! Seconds since the watch started; only differences matter.
    private function now() as Number {
        return millis() / 1000;
    }

    //! Milliseconds since the app started, which every time in this class
    //! counts in. The watch's own timer rolls over to negative numbers about
    //! 25 days after a restart; against that, "never" as a negative time
    //! meant "just now", and GPS did not switch on until the next restart.
    function millis() as Number {
        return elapsedMs(System.getTimer(), _timerBase) + timerShift;
    }

    //! From one value of the watch's timer to a later one, across a roll-over
    //! too: 32-bit subtraction wraps as the timer does.
    static function elapsedMs(timer as Number, base as Number) as Number {
        return timer - base;
    }
}
