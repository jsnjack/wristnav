package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.explore.Explorer
import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Simplify
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.Entrance
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetNames
import io.github.jsnjack.wristnav.streets.StreetSource
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.track.Track
import io.github.jsnjack.wristnav.track.TrackRoute
import io.github.jsnjack.wristnav.transit.LineTimes
import io.github.jsnjack.wristnav.transit.LivePlatforms
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.StationGuide
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPlanner
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.transit.TripPage
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.transit.WayBack
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.TooFarException
import io.github.jsnjack.wristnav.watch.WatchConfig
import io.github.jsnjack.wristnav.watch.WatchMessage
import io.github.jsnjack.wristnav.watch.WatchRoute
import io.github.jsnjack.wristnav.watch.WatchSummary
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A destination, or a start the walker chose. */
data class Place(val name: String, val position: LatLon, val address: String? = null)

/** Where the walk is; TRIPS lists the public transport trips to choose from (docs/navigation.md). */
/** FREE: a free ride or walk the phone started on the watch, which records it without a route. */
enum class Phase { IDLE, PLANNING, TRIPS, PREVIEW, NAVIGATING, ARRIVED, FREE }

enum class StreetsStatus { NONE, LOADING, READY, FAILED }

/**
 * The route to follow once the walker reaches its start: they sent it from
 * somewhere else and go to the start first ([NavigationSession.sendFrom]).
 */
data class NextRoute(val place: Place, val route: WalkRoute, val mode: TravelMode, val trip: Trip? = null)

/** What went wrong, for the UI to explain. */
enum class Problem { NO_NETWORK, NO_ROUTE, LIMIT_REACHED, SERVICE_DOWN, TOO_FAR, REROUTE_FAILED }

data class NavState(
    val phase: Phase = Phase.IDLE,
    val place: Place? = null,
    /** The latest route; after a reroute it starts where the walker was. */
    val route: WalkRoute? = null,
    val streets: StreetsStatus = StreetsStatus.NONE,
    val reroutes: Int = 0,
    val problem: Problem? = null,
    /** On foot or by bike, fixed when the route is planned; reroutes keep it. */
    val mode: TravelMode = TravelMode.WALK,
    /** Streets were left out or shortened to fit the watch (StreetEncoder.StreetSet.trimmed). */
    val streetsTrimmed: Boolean = false,
    val delivery: Delivery = Delivery(),
    /** The walk follows a track from a file rather than a route to a place. */
    val isTrack: Boolean = false,
    /** Public transport: the trips found, to choose from, and the chosen one. */
    val trips: TripPage? = null,
    val trip: Trip? = null,
    /** Public transport: earlier or later trips are on their way. */
    val loadingMore: Boolean = false,
    /** ARRIVED: what the watch recorded, once the walker ended the walk there. */
    val ended: WatchSummary? = null,
    /** NAVIGATING to the start of the planned route ([place] is that start): the route that follows there. */
    val next: NextRoute? = null,
    /** Where the walker chose to start; null starts where the phone is. */
    val from: Place? = null,
)

/**
 * What the watch has of the walk, as far as the phone knows: from Connect
 * IQ's answers to each message and from the watch's hello. [route] is true
 * once the current route reached it; [chunks] of the [of] chunks of the
 * current street set have (0 of 0 before the streets are ready).
 */
data class Delivery(val route: Boolean = false, val chunks: Int = 0, val of: Int = 0)

data class SessionConfig(val watch: WatchConfig = WatchConfig(), val streetRadius: Int = 150)

/** Delivers messages to the watch app; delivery is best effort (docs/protocol.md). */
interface WatchChannel {
    /** Sends [message]; [onDelivered] runs if the watch app gets it, [onDropped] if the link gives it up after a few tries. */
    fun send(message: Map<String, Any>, onDropped: () -> Unit = {}, onDelivered: () -> Unit = {})

    /** Asks the watch to open the app; it shows a prompt when the app is closed. */
    fun openApp()
}

/**
 * What the session tells History (history.HistoryBook), by route id: the
 * watch's summary names the routes a walk followed. The defaults record nothing.
 */
interface HistoryLog {
    /** A walk went to the watch as route [routeId]. */
    fun sent(routeId: Int, place: Place, mode: TravelMode, route: WalkRoute, isTrack: Boolean) {}

    /** Route [newId] replaced [routeId]: a reroute from [position], or without one a track's refined turns. */
    fun rerouted(routeId: Int, newId: Int, route: WalkRoute, position: LatLon?) {}

    fun arrived(routeId: Int) {}

    /** Stop on the phone, or a new plan that ends the walk; the watch's summary comes when its recording ends. */
    fun stopped(routeId: Int) {}

    /** The walk ended on the watch, with what it recorded; [saved] runs once History has stored it. */
    fun ended(summary: WatchSummary, saved: () -> Unit) {}

    companion object {
        val NONE = object : HistoryLog {}
    }
}

/**
 * One navigation from planning to arrival (docs/navigation.md). The watch
 * guides on its own; this side plans routes, answers reroute requests and
 * resends whatever the watch reports missing in its hello.
 *
 * Call everything from one thread (the main thread in the app).
 */
class NavigationSession(
    private val router: Router,
    private val streetSource: StreetSource,
    private val watch: WatchChannel,
    private val scope: CoroutineScope,
    private val nextId: () -> Int,
    private val config: (TravelMode) -> SessionConfig = { SessionConfig(WatchConfig(mode = it)) },
    private val retryDelay: suspend (attempt: Int) -> Unit = { delay(minOf(15_000L shl minOf(it, 5), 300_000L)) },
    /** Writes one line of the timing log (docs/navigation.md, "Measuring a walk"); never a position. */
    private val log: (String) -> Unit = {},
    /** Gets a line with a position and when it was there (null for now), for the phone's own file only. */
    private val logPosition: (at: Instant?, text: () -> String) -> Unit = { _, _ -> },
    /** A monotonic clock in milliseconds, for the timing log. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Plans public transport (TravelMode.TRANSIT); null where nothing does. */
    private val transit: TransitPlanner? = null,
    /** Keeps every walk sent to the watch (docs/navigation.md, "History"). */
    private val history: HistoryLog = HistoryLog.NONE,
    /** The wait after Send before the phone asks the watch once more to open the app ([send]). */
    private val reopenDelay: suspend () -> Unit = { delay(REOPEN_AFTER_MS) },
    /** Answers the watch's "here" during a free ride; null where nothing does. */
    private val explorer: Explorer? = null,
    /** The seconds between stops, learned from the walker's rides. */
    private val lineTimes: LineTimes = LineTimes(),
    /** The platforms trains really leave from; null where nothing knows them. */
    private val platforms: LivePlatforms? = null,
) {
    private val mutableState = MutableStateFlow(NavState())
    val state: StateFlow<NavState> = mutableState

    private var grid: Grid? = null
    private var watchRoute: WatchRoute? = null
    private var routeId = NONE
    private var streetsId = NONE
    private var streetSet: StreetEncoder.StreetSet? = null
    /** The walked parts of the route the street set was cut for. */
    private var streetsCover: List<List<Point>> = emptyList()
    /** The street names from the last download, for naming turns (StreetNames). */
    private var streetNames: List<StreetNames.Line> = emptyList()
    /** The streets from the last download on the grid, for a track's junctions (TrackRoute.atJunctions). */
    private var streetWays: List<List<Point>> = emptyList()
    /** The track the walk follows, when it came from a file. */
    private var track: TrackWalk? = null
    /** The chunks of the current street set the watch has. */
    private val heldChunks = HashSet<Int>()
    /** How often street chunks were sent again since the watch last got one ([resendStreets]). */
    private var resends = 0
    private var reroutingId = NONE
    private var planCount = 0
    /** The watch may still hold the same GPX route with the original turn list. */
    private var refinedFrom = NONE
    /** Public transport: where the trips start, their options, and the grid of a walk they replace. */
    private var tripStart: LatLon? = null
    private var tripOptions = TransitOptions()
    private var tripOrigin: Grid? = null
    /** The latest departures of each ride of the current route, by its index, for the watch's hello. */
    private val departures = HashMap<Int, List<RideLeg>>()
    /** The trips "Other ways" on the watch chooses from (Protocol.optionsMessage). */
    private var offered: List<Trip> = emptyList()

    /** The rides whose departures are being asked for. */
    private val asking = HashSet<Int>()
    /** For each ride by metro or train, the way back when the walker misses their stop. */
    private val waysBack = HashMap<Int, WayBack>()
    /** The vehicle the walker got on, and when it left. */
    private var boarded: WatchMessage.AtStop? = null
    /** The entrances of the current trip's stations, from the last download. */
    private var entrances: List<Entrance> = emptyList()
    /** The routes of the walk that Stop ended here: a watch that still follows one missed the "stop". */
    private val stoppedIds = HashSet<Int>()
    /** The free ride that Stop ended here while the link had not delivered it. */
    private var stoppedFree = NONE
    /** When the walk started or the watch last asked for a reroute, and which, for the timing log. */
    private var waitingSince = 0L
    private var waitingFor = ""
    /** The recording whose way is in the log already, by its start. */
    private var loggedTrack: Instant? = null

    /** The street download in progress or waiting to retry; tests join it. */
    var streetsJob: Job? = null
        private set

    /** The wait before street chunks the link gave up go again; tests join it. */
    var resendJob: Job? = null
        private set

    /** The first departures of a trip on their way; tests join it. */
    var departuresJob: Job? = null
        private set

    /** The wait after Send for the watch app's hello; tests join it. */
    var reopenJob: Job? = null
        private set

    /** A hello came from the watch app since the last Send. */
    private var helloSinceSend = false

    /** FREE: the watch asked "here", so its free ride runs and needs no "free" again. */
    private var freeRunning = false
    private var freeId = NONE
    private var freeStarted = 0L

    /** Every route id sent to the watch since the walk began, by which a "stop" shows it ends this walk. */
    private val walkIds = HashSet<Int>()

    /** The answer to the watch's "here" in progress; tests join it. */
    var hereJob: Job? = null
        private set

    /** The latest "here" that came while [hereJob] ran, answered next. */
    private var hereNext: WatchMessage.Here? = null

    private val words = TripLog()

    private val phase get() = mutableState.value.phase
    private val mode get() = mutableState.value.mode

    /** The speed that times a route in [mode]: the walker's own from History, through the settings (history.Estimate). */
    private fun speedFor(mode: TravelMode) = config(mode).watch.speed

    /**
     * Finds a route from [start] for [mode] and shows it for the walker to
     * send. A walk in progress ends first, on the watch too: from here on the
     * phone no longer answers its hello or reroute requests.
     *
     * With an [origin] (the grid of a walk this one replaces, from
     * [endForReplacement]), the route uses that grid when it fits, so the
     * watch carries its track on (docs/navigation.md).
     *
     * [from] is the start the walker chose, at [start]; null when [start] is
     * where the phone is.
     */
    suspend fun plan(
        start: LatLon,
        place: Place,
        mode: TravelMode = TravelMode.WALK,
        origin: Grid? = null,
        from: Place? = null,
    ): Boolean {
        if (phase == Phase.NAVIGATING) stopWatch()
        reset()
        val plan = ++planCount
        val began = clock()
        mutableState.value = NavState(Phase.PLANNING, place, mode = mode, from = from)
        val route = try {
            router.route(start, place.position, null, mode).timedFor(mode, speedFor(mode))
        } catch (e: RouteException) {
            log("plan: no route after ${since(began)} s, ${e.reason}")
            if (plan == planCount) mutableState.value = NavState(Phase.IDLE, place, problem = problemFor(e), mode = mode, from = from)
            return false
        }
        log("plan: ${describe(route)} in ${since(began)} s")
        if (plan != planCount) return false
        return preview(place, route, mode, origin, from = from)
    }

    /**
     * Shows [place] as being planned [from] a start the walker chose (null
     * for the phone's position), while that start is still being named or
     * found; [plan], [planTrips] or [noStart] follows. Not during a walk.
     */
    fun preparing(place: Place, from: Place?, mode: TravelMode) {
        if (phase == Phase.NAVIGATING) return
        reset()
        planCount++
        mutableState.value = NavState(Phase.PLANNING, place, mode = mode, from = from)
    }

    /** The phone does not know where it is: [place] stays, for the walker to choose a start. */
    fun noStart(place: Place, mode: TravelMode) {
        if (phase == Phase.NAVIGATING) return
        reset()
        planCount++
        mutableState.value = NavState(Phase.IDLE, place, mode = mode)
    }

    /**
     * Plans public transport from [start] to [place] with [options] and lists
     * the trips (Phase.TRIPS) for the walker to choose one ([chooseTrip]),
     * as Google Maps does. A walk in progress ends first, as in [plan],
     * whose [from] this takes too.
     */
    suspend fun planTrips(start: LatLon, place: Place, options: TransitOptions, origin: Grid? = null, from: Place? = null): Boolean {
        if (phase == Phase.NAVIGATING) stopWatch()
        reset()
        val plan = ++planCount
        val began = clock()
        mutableState.value = NavState(Phase.PLANNING, place, mode = TravelMode.TRANSIT, from = from)
        val planner = transit ?: return noTrips(plan, place, from, RouteException(RouteException.Reason.SERVICE_DOWN, "no planner"))
        val page = try {
            planner.plan(start, place.position, options)
        } catch (e: RouteException) {
            log("plan: no trip after ${since(began)} s, ${e.reason}")
            return noTrips(plan, place, from, e)
        }
        log("plan: ${page.trips.size} trips in ${since(began)} s")
        words.trips(page).forEach { log("plan: $it") }
        if (plan != planCount) return false
        tripStart = start
        tripOptions = options
        tripOrigin = origin
        mutableState.value = NavState(Phase.TRIPS, place, mode = TravelMode.TRANSIT, trips = page, from = from)
        return true
    }

    private fun noTrips(plan: Int, place: Place, from: Place?, e: RouteException): Boolean {
        if (plan == planCount) mutableState.value = NavState(Phase.IDLE, place, problem = problemFor(e), mode = TravelMode.TRANSIT, from = from)
        return false
    }

    /** Adds the trips that leave before the listed ones, or after them with [later]. */
    suspend fun moreTrips(later: Boolean) {
        val state = mutableState.value
        val page = state.trips ?: return
        val cursor = (if (later) page.later else page.earlier) ?: return
        val start = tripStart ?: return
        val place = state.place ?: return
        val planner = transit ?: return
        if (state.loadingMore || (phase != Phase.TRIPS && phase != Phase.PREVIEW)) return
        val plan = planCount
        mutableState.update { it.copy(loadingMore = true) }
        val more = try {
            planner.plan(start, place.position, tripOptions, cursor)
        } catch (e: RouteException) {
            null
        }
        if (plan != planCount) return
        mutableState.update { now ->
            val current = now.trips ?: page
            val known = current.trips.map { it.start to it.end }.toSet()
            val added = more?.trips.orEmpty().filter { !it.walkOnly && (it.start to it.end) !in known }
            val merged = when {
                more == null -> current
                later -> current.copy(trips = current.trips + added, later = more.later)
                else -> {
                    // A walk stays first; earlier trips go between it and the rest.
                    val (walks, rides) = current.trips.partition { it.walkOnly }
                    current.copy(trips = walks + added + rides, earlier = more.earlier)
                }
            }
            now.copy(trips = merged, loadingMore = false)
        }
    }

    /** Shows [trip], one of the listed trips, on the map for the walker to send. */
    fun chooseTrip(trip: Trip): Boolean {
        val state = mutableState.value
        if (phase != Phase.TRIPS) return false
        val place = state.place ?: return false
        val page = state.trips
        reset()
        val route = TripRoute.of(trip)
        log("plan: chose trip ${page?.trips?.indexOf(trip)?.plus(1)}, ${words.trip(trip)}")
        log("plan: trip, ${describe(route)}, ${route.rides.size} rides")
        if (!preview(place, route, TravelMode.TRANSIT, tripOrigin, from = state.from)) return false
        mutableState.update { it.copy(trips = page, trip = trip) }
        return true
    }

    /** Back from a trip's preview to the list of trips. */
    fun backToTrips() {
        val state = mutableState.value
        if (phase != Phase.PREVIEW || state.trips == null) return
        reset()
        mutableState.value = NavState(Phase.TRIPS, state.place, mode = TravelMode.TRANSIT, trips = state.trips, from = state.from)
    }

    /**
     * Shows a walk along a [file]'s track for the walker to send: from the
     * track point nearest to [start], with a lead-in route from a router
     * when [start] is more than [TrackRoute.LEAD_IN_METRES] away, to the
     * track's end (docs/routing.md, "GPX tracks"). A lead-in that no router
     * finds is left out: the watch then points the way to the track.
     */
    suspend fun planTrack(start: LatLon, file: Track, mode: TravelMode = TravelMode.WALK, origin: Grid? = null): Boolean {
        if (phase == Phase.NAVIGATING) stopWatch()
        reset()
        val plan = ++planCount
        val began = clock()
        val points = withContext(Dispatchers.Default) { TrackRoute.prepare(file.points) }
        val place = Place(file.name ?: TRACK_NAME, points.last())
        mutableState.value = NavState(Phase.PLANNING, place, mode = mode, isTrack = true)
        val startGrid = Grid(start)
        val onGrid = points.map(startGrid::toPoint)
        val here = startGrid.toPoint(start)
        val index = TrackRoute.joinIndex(onGrid, here, null)
        if (Geometry.distance(onGrid[index], here) > MAX_LEAD_IN_METRES) {
            mutableState.value = NavState(Phase.IDLE, place, problem = Problem.TOO_FAR, mode = mode, isTrack = true)
            return false
        }
        val leadIn = if (Geometry.distance(onGrid[index], here) > TrackRoute.LEAD_IN_METRES) {
            try {
                router.route(start, points[index], null, mode).timedFor(mode, speedFor(mode))
            } catch (e: RouteException) {
                null
            }
        } else {
            null
        }
        if (plan != planCount) return false
        val turns = withContext(Dispatchers.Default) { TrackRoute.bends(onGrid) }
        val route = TrackRoute.join(points, turns, index, leadIn, speedFor(mode), startGrid)
        log("plan: track, ${describe(route)}, lead-in ${leadIn?.provider ?: "none"}, in ${since(began)} s")
        // Before preview, whose street download needs to know it is for a track.
        track = TrackWalk(points, turns, index, leadIn)
        if (preview(place, route, mode, origin, isTrack = true)) return true
        track = null
        return false
    }

    /** Encodes [route] for the watch and shows it; false when it is too far for the grid. */
    private fun preview(
        place: Place,
        route: WalkRoute,
        mode: TravelMode,
        origin: Grid?,
        isTrack: Boolean = false,
        from: Place? = null,
    ): Boolean {
        val kept = origin?.let { old ->
            try {
                old to Protocol.watchRoute(route, old)
            } catch (e: TooFarException) {
                null
            }
        }
        val newGrid = kept?.first ?: Grid(route.points.first())
        val encoded = kept?.second ?: try {
            Protocol.watchRoute(route, newGrid)
        } catch (e: TooFarException) {
            mutableState.value = NavState(Phase.IDLE, place, problem = Problem.TOO_FAR, mode = mode, isTrack = isTrack, from = from)
            return false
        }
        show(newGrid, encoded, NavState(Phase.PREVIEW, place, route, StreetsStatus.LOADING, mode = mode, isTrack = isTrack, from = from))
        return true
    }

    /** Makes [state]'s route, [encoded] on [grid], the current one, and downloads its streets. */
    private fun show(grid: Grid, encoded: WatchRoute, state: NavState) {
        this.grid = grid
        watchRoute = encoded
        routeId = nextId()
        mutableState.value = state
        loadStreets()
    }

    /**
     * Starts navigating: the route goes to the watch now, the streets when
     * they are ready. The watch asks the walker to open the app; when its
     * hello has not come [REOPEN_AFTER_MS] later, it asks once more, for a
     * walker who missed the first prompt (docs/navigation.md).
     */
    fun send() {
        if (phase != Phase.PREVIEW) return
        begin()
        openWatchApp()
    }

    /**
     * Starts a free ride ([TravelMode.CYCLE]) or walk on the watch, which
     * records it without a route (docs/navigation.md, "Free ride"). The
     * phone stays to answer the watch's "here" with the street, the area
     * and a walk's landmarks. The watch app gets "free" now if it is open, and
     * after each hello until its first "here" shows the ride runs.
     */
    fun startFree(mode: TravelMode) {
        if (phase != Phase.IDLE) return
        reset()
        val ride = mode == TravelMode.CYCLE
        mutableState.value = NavState(Phase.FREE, mode = if (ride) TravelMode.CYCLE else TravelMode.WALK)
        log("free: asked the watch for a free ${if (ride) "ride" else "walk"}")
        freeId = nextId()
        stoppedFree = NONE
        freeStarted = Instant.now().epochSecond
        watch.send(Protocol.free(ride, freeId))
        openWatchApp()
    }

    /**
     * Asks the watch to open the app; when its hello has not come
     * [REOPEN_AFTER_MS] later, asks once more, for a walker who missed the
     * first prompt.
     */
    private fun openWatchApp() {
        watch.openApp()
        helloSinceSend = false
        reopenJob?.cancel()
        reopenJob = scope.launch {
            reopenDelay()
            if ((phase != Phase.NAVIGATING && phase != Phase.FREE) || helloSinceSend) return@launch
            log("watch: no hello since Send, asking again to open the app")
            watch.openApp()
        }
    }

    /**
     * How far [here] is from the start the walker chose, once its route is
     * on the screen; null when the route starts where the phone was, and 0
     * within [AT_START_METRES], where [send] will do.
     */
    fun metresFromStart(here: LatLon): Double? {
        val state = mutableState.value
        val from = state.from ?: return null
        val route = state.route ?: return null
        // The router moves a start to the nearest way, so either counts.
        val metres = minOf(Geometry.metres(here, from.position), Geometry.metres(here, route.points.first()))
        return if (metres <= AT_START_METRES) 0.0 else metres
    }

    /**
     * Sends the route on the screen for a walker who is [here], away from
     * the start they chose: first the way to that start, with the planned
     * route to follow there ([NavState.next]), or without [viaStart] a new
     * route from here straight to the destination. Two routes rather than
     * one, since the watch matches positions by distance alone and would
     * skip the start where both run along the same street.
     *
     * When no way is found the plan stays on the screen with the problem.
     * Straight by public transport needs new trips instead ([planTrips]).
     */
    suspend fun sendFrom(here: LatLon, viaStart: Boolean): Boolean {
        val planned = mutableState.value
        val place = planned.place ?: return false
        val from = planned.from ?: return false
        val start = planned.route?.points?.first() ?: return false
        val planGrid = grid ?: return false
        if (phase != Phase.PREVIEW || (planned.mode == TravelMode.TRANSIT && !viaStart)) return false
        val id = routeId
        val goal = if (viaStart) Place(from.name, start, from.address) else place
        // The way to a trip's start is walked.
        val on = if (planned.mode == TravelMode.TRANSIT) TravelMode.WALK else planned.mode
        val began = clock()
        mutableState.update { it.copy(problem = null) }
        val route = try {
            router.route(here, goal.position, null, on).timedFor(on, speedFor(on))
        } catch (e: RouteException) {
            log("send: no way from here after ${since(began)} s, ${e.reason}")
            return notSent(id, problemFor(e))
        }
        if (id != routeId || phase != Phase.PREVIEW) return false
        val encoded = try {
            // The planned route's grid, so the watch keeps its track from one route to the next.
            Protocol.watchRoute(route, planGrid)
        } catch (e: TooFarException) {
            return notSent(id, Problem.TOO_FAR)
        }
        log("send: from elsewhere, ${if (viaStart) "to the start" else "straight"}, ${describe(route)} in ${since(began)} s")
        // The state now: the streets may have named the planned route's turns meanwhile.
        val now = mutableState.value
        val next = now.route?.takeIf { viaStart }?.let { NextRoute(place, it, planned.mode, now.trip) }
        reset()
        show(planGrid, encoded, NavState(Phase.PREVIEW, goal, route, StreetsStatus.LOADING, mode = on, next = next))
        send()
        return true
    }

    /** The plan [id] stays on the screen, with what went wrong; false for [sendFrom] to return. */
    private fun notSent(id: Int, problem: Problem): Boolean {
        if (id == routeId && phase == Phase.PREVIEW) mutableState.update { it.copy(problem = problem) }
        return false
    }

    /**
     * Sends the planned route after the way to its start: the watch arrived
     * there, or the walker skips the start on the phone.
     */
    fun startNext() {
        val next = mutableState.value.next ?: return
        val current = grid ?: return
        if (phase != Phase.NAVIGATING) return
        val encoded = try {
            Protocol.watchRoute(next.route, current)
        } catch (e: TooFarException) {
            // Not from sendFrom, which takes the planned route's own grid.
            mutableState.update { it.copy(problem = Problem.TOO_FAR) }
            return
        }
        reset()
        show(current, encoded, NavState(Phase.NAVIGATING, next.place, next.route, StreetsStatus.LOADING, mode = next.mode, trip = next.trip))
        begin()
    }

    /** The current route goes to the watch, and into History. */
    private fun begin() {
        mutableState.update { it.copy(phase = Phase.NAVIGATING, problem = null) }
        stoppedIds.clear()
        stoppedFree = NONE
        waitFor("the walk started")
        log("send: walk started")
        val state = mutableState.value
        // Only numbers and switches, which decide when the watch alerts.
        log("send: route $routeId, ${state.mode}, track ${state.isTrack}, chosen start ${state.from != null}, ${config(mode)}")
        val place = state.place
        val route = state.route
        if (place != null && route != null) history.sent(routeId, place, state.mode, route, state.isTrack)
        sendRoute()
        if (streetSet != null) sendStreets()
        loadDepartures()
    }

    /**
     * Handles a message from the watch. A walk's summary goes to History in
     * any phase, and once History has it the watch hears "got": the watch
     * sends it when the walk ends there, and every hello carries it until
     * then, perhaps long after. A "stop" ends the walk here only when its
     * summary follows one of this walk's routes: the watch repeats an
     * earlier walk's "stop" until the phone answers.
     */
    suspend fun onWatchMessage(message: WatchMessage) {
        if (message is WatchMessage.Here) {
            answer(message)
            return
        }
        val summary = when (message) {
            is WatchMessage.Stop -> message.summary
            is WatchMessage.Hello -> message.summary
            else -> null
        }
        if (message is WatchMessage.Hello) helloSinceSend = true
        if (summary != null) {
            log("watch: walk ended, ${summary.routeIds.size} routes, ${summary.track.size} track points")
            val now = mutableState.value
            val known = now.route?.takeIf { routeId in summary.routeIds }
            log("watch: ${words.ended(summary, known, if (known == null) summary.routeIds.size - 1 else now.reroutes)}")
            if (loggedTrack != summary.start) {
                // The watch repeats its summary until it hears "got".
                loggedTrack = summary.start
                summary.track.forEachIndexed { i, point -> logPosition(summary.trackAt.getOrNull(i)) { "walked: ${words.position(point)}" } }
            }
            history.ended(summary) {
                log("watch: told the watch History has the walk")
                watch.send(Protocol.got(summary.end))
            }
            if (phase == Phase.ARRIVED && routeId in summary.routeIds) {
                // A repeat keeps the card as it is, also after Change to walk.
                mutableState.update { if (it.ended?.start == summary.start) it else it.copy(ended = summary) }
            }
        }
        if (phase == Phase.FREE) {
            val ended = when {
                summary == null -> message is WatchMessage.Stop
                summary.freeId != null -> summary.freeId == freeId
                // Older watches have no recording id. Allow for whole-second clocks.
                else -> summary.routeIds.isEmpty() && summary.start.epochSecond >= freeStarted - 2
            }
            if (ended) {
                finish()
            } else if (message is WatchMessage.Hello && !freeRunning) {
                log("watch: hello, asking for the free ${if (mode == TravelMode.CYCLE) "ride" else "walk"}")
                watch.send(Protocol.free(mode == TravelMode.CYCLE, freeId))
            }
            return
        }
        if (phase != Phase.NAVIGATING) {
            if (message is WatchMessage.Hello) repeatStop(message.routeId)
            return
        }
        when (message) {
            is WatchMessage.Hello -> {
                val hasRoute = message.routeId == routeId
                heldChunks.clear()
                when {
                    message.streetsId == streetsId -> heldChunks.addAll(0 until mutableState.value.delivery.of)
                    message.partialStreetsId == streetsId -> heldChunks.addAll(message.heldChunks)
                }
                mutableState.update { it.copy(delivery = it.delivery.copy(route = hasRoute, chunks = heldChunks.size)) }
                log("watch: hello, route ${if (hasRoute) "held" else "missing"}, ${heldChunks.size} of ${mutableState.value.delivery.of} street chunks")
                if (!hasRoute) sendRoute()
                // The watch keeps no departures when it closes.
                departures.keys.sorted().forEach(::sendDepartures)
                waysBack.keys.sorted().forEach(::sendWayBack)
                if (streetSet != null && message.streetsId != streetsId) {
                    // Chunks of this set that reached the watch before its hello need not travel again.
                    sendStreets(heldChunks.toSet())
                }
            }
            is WatchMessage.Reroute -> if (reroutingId == NONE && follows(message.routeId)) reroute(message)
            is WatchMessage.Options -> if (message.routeId == routeId) offerWays(message)
            is WatchMessage.Take -> if (reroutingId == NONE && follows(message.routeId)) takeWay(message)
            is WatchMessage.AtStop -> if (message.routeId == routeId) {
                logStop(message)
                learn(message)
            }
            is WatchMessage.Departures -> if (message.routeId == routeId) {
                askDepartures(message.ride, message.from, if (message.more) Transitous.MORE_DEPARTURES else Transitous.DEPARTURES)
            }
            is WatchMessage.Arrived -> {
                if (!follows(message.routeId)) return
                if (mutableState.value.next != null) {
                    log("watch: at the start")
                    startNext()
                } else {
                    log("watch: arrived, ${since(waitingSince)} s after $waitingFor")
                    streetsJob?.cancel()
                    history.arrived(routeId)
                    mutableState.update { it.copy(phase = Phase.ARRIVED, problem = null) }
                }
            }
            is WatchMessage.Stop -> {
                val ids = message.summary?.routeIds
                if (ids == null || ids.any { it in walkIds }) {
                    finish()
                } else {
                    log("watch: an earlier walk's summary, this walk goes on")
                }
            }
            is WatchMessage.Here, is WatchMessage.PhoneGps, is WatchMessage.Feel, is WatchMessage.Log -> Unit
        }
    }

    /**
     * Answers the watch's "here" in any phase: a free ride also runs after
     * Stop on the phone, or when the watch started it. One answer at a
     * time; of the requests that come meanwhile only the latest counts.
     */
    private fun answer(request: WatchMessage.Here) {
        if (phase == Phase.FREE && (request.freeId == null || request.freeId == freeId)) freeRunning = true
        val explorer = explorer ?: return
        if (hereJob?.isActive == true) {
            hereNext = request
            return
        }
        hereJob = scope.launch {
            var next: WatchMessage.Here? = request
            while (next != null) {
                hereNext = null
                try {
                    val here = explorer.here(next.position, next.heading, next.walking)
                    watch.send(Protocol.hereMessage(here, next.requestId))
                    log("here: answered, $here")
                } catch (e: StreetsException) {
                    // The exception names the tile, which tells where the rider is.
                    log("here: no answer, the map tiles failed")
                }
                next = hereNext
            }
        }
    }

    /** Asks the watch for its position, which comes back as a reroute request. */
    fun rerouteNow() {
        if (phase != Phase.NAVIGATING) return
        log("reroute: asked on the phone")
        watch.send(Protocol.locate())
    }

    /**
     * Ends the walk on the phone and the watch, for a new one to replace it,
     * and returns its grid for [plan] to reuse; null when nothing was navigating.
     */
    fun endForReplacement(): Grid? {
        if (phase != Phase.NAVIGATING) {
            stop()
            return null
        }
        val old = grid
        stopWatch()
        finish()
        return old
    }

    /** The walk that ended on the watch was a walk, not the ride it was sent as: the arrival card shows its pace. */
    fun endedAsWalk() = mutableState.update { it.copy(mode = TravelMode.WALK, ended = it.ended?.copy(ride = false)) }

    /**
     * Stop on the phone: ends the walk or free ride here and on the watch,
     * which pauses its recording and asks whether to end it or save it to
     * Garmin. A watch out of reach hears it again with its next hello
     * ([repeatStop]).
     */
    fun stop() {
        when (phase) {
            Phase.NAVIGATING -> {
                watch.send(Protocol.end())
                history.stopped(routeId)
                stoppedIds.clear()
                stoppedIds.addAll(walkIds)
            }
            Phase.FREE -> {
                val id = freeId
                stoppedFree = id
                watch.send(Protocol.end(id)) { if (stoppedFree == id) stoppedFree = NONE }
            }
            else -> Unit
        }
        finish()
    }

    /** The watch says hello and still follows [routeId], or may still record the free ride, that Stop ended here. */
    private fun repeatStop(routeId: Int) {
        if (routeId in stoppedIds) {
            log("watch: hello with a stopped walk, stopping it again")
            watch.send(Protocol.end())
        } else if (stoppedFree != NONE) {
            log("watch: hello after a stop it may have missed, stopping again")
            watch.send(Protocol.end(stoppedFree))
            stoppedFree = NONE
        }
    }

    /** Ends the walk on the watch for another that follows; the recording carries on with that. */
    private fun stopWatch() {
        watch.send(Protocol.stop())
        history.stopped(routeId)
    }

    private suspend fun reroute(request: WatchMessage.Reroute) {
        val place = mutableState.value.place ?: return
        val currentGrid = grid ?: return
        reroutingId = request.routeId
        waitFor("the reroute request")
        mutableState.value.route?.let { route ->
            val away = Geometry.distanceToLine(currentGrid.toPoint(request.position), route.points.map(currentGrid::toPoint))
            log("reroute: asked by the watch, ${away.roundToInt()} m from the route, ${"%.0f".format(Locale.ROOT, route.distanceMetres)} m long")
        }
        try {
            val walk = track
            var trip: Trip? = null
            val found = if (walk != null) {
                rejoin(walk, request, currentGrid)
            } else if (mode == TravelMode.TRANSIT) {
                trip = replan(request.position, place)
                TripRoute.of(trip)
            } else {
                router.route(request.position, place.position, request.heading, mode).timedFor(mode, speedFor(mode))
            }
            replaceRoute(request.routeId, found, trip, request.position, currentGrid)
        } catch (e: RouteException) {
            log("reroute: no route after ${since(waitingSince)} s, ${e.reason}")
            val problem = if (e.reason == RouteException.Reason.NETWORK) Problem.NO_NETWORK else Problem.REROUTE_FAILED
            if (follows(request.routeId)) mutableState.update { it.copy(problem = problem) }
        } catch (e: TooFarException) {
            log("reroute: the route leaves the walk's grid")
            if (follows(request.routeId)) mutableState.update { it.copy(problem = Problem.TOO_FAR) }
        } finally {
            if (reroutingId == request.routeId) reroutingId = NONE
        }
    }

    /** Sends the watch [found], made of [trip] on public transport, for route [id] it follows; the walker is at [from]. */
    private suspend fun replaceRoute(id: Int, found: WalkRoute, trip: Trip?, from: LatLon, grid: Grid) {
        if (!follows(id)) return
        val route = withContext(Dispatchers.Default) { named(found, grid, trip) }
        log("reroute: ${describe(route)} in ${since(waitingSince)} s")
        logPosition(null) { "reroute: from ${words.position(from)}" }
        if (!follows(id)) return
        watchRoute = Protocol.watchRoute(route, grid)
        val replaced = routeId
        routeId = nextId()
        refinedFrom = NONE
        history.rerouted(replaced, routeId, route, from)
        mutableState.update {
            it.copy(
                route = route,
                reroutes = it.reroutes + 1,
                problem = null,
                delivery = it.delivery.copy(route = false),
                trip = trip ?: it.trip,
            )
        }
        sendRoute()
        loadDepartures()
        if (streetsJob?.isActive != true && !covers(route)) loadStreets()
    }

    /** Answers "Other ways" on the watch with the trips that leave from the walker now, the first to arrive first. */
    private suspend fun offerWays(request: WatchMessage.Options) {
        val state = mutableState.value
        val place = state.place ?: return
        val planner = transit ?: return
        val ride = state.trip?.rides?.getOrNull(request.ride)
        val from = request.position ?: (if (request.off) ride?.to else ride?.from)?.position ?: return
        val began = clock()
        val trips = try {
            planner.plan(from, place.position, tripOptions.copy(time = null, arriveBy = false)).trips
        } catch (e: RouteException) {
            log("other ways: none after ${since(began)} s, ${e.reason}")
            emptyList()
        }
        if (request.routeId != routeId || phase != Phase.NAVIGATING) return
        offered = trips.filter { trip -> trip.rides.none { it.cancelled } }.sortedBy { it.end }.take(Protocol.MAX_OPTIONS)
            .map { platforms?.applied(it) ?: it }
        log("other ways: ${offered.size} in ${since(began)} s")
        words.trips(TripPage(offered)).forEach { log("other ways: $it") }
        watch.send(Protocol.optionsMessage(routeId, offered))
    }

    /** The walker chose one of the [offered] trips on the watch: it replaces the route. */
    private suspend fun takeWay(message: WatchMessage.Take) {
        val trip = offered.getOrNull(message.index) ?: return
        log("other ways: chose ${message.index + 1}, ${words.trip(trip)}")
        val currentGrid = grid ?: return
        reroutingId = message.routeId
        waitFor("the way chosen on the watch")
        try {
            replaceRoute(message.routeId, TripRoute.of(trip), trip, trip.legs.first().points.first(), currentGrid)
            offered = emptyList()
        } catch (e: TooFarException) {
            log("other ways: the route leaves the walk's grid")
            if (follows(message.routeId)) mutableState.update { it.copy(problem = Problem.TOO_FAR) }
        } finally {
            if (reroutingId == message.routeId) reroutingId = NONE
        }
    }

    private fun follows(id: Int) = phase == Phase.NAVIGATING && id != NONE && (id == routeId || id == refinedFrom)

    /**
     * Public transport again from where the walker is, leaving now: the
     * trip that arrives first, which also covers a missed vehicle.
     */
    private suspend fun replan(from: LatLon, place: Place): Trip {
        val planner = transit ?: throw RouteException(RouteException.Reason.SERVICE_DOWN, "no planner")
        val page = planner.plan(from, place.position, tripOptions.copy(time = null, arriveBy = false))
        return page.trips.minByOrNull { it.end } ?: throw RouteException(RouteException.Reason.NO_ROUTE, "no trip")
    }

    /**
     * Gets the departures of every ride of a new trip, so the watch has them
     * before the walker goes underground: from a little before the planned
     * one, for a walker who gets there early.
     */
    private fun loadDepartures() {
        departures.clear()
        offered = emptyList()
        waysBack.clear()
        boarded = null
        departuresJob?.cancel()
        asking.clear()
        val rides = mutableState.value.trip?.rides.orEmpty()
        if (rides.isEmpty()) return
        departuresJob = scope.launch {
            rides.forEachIndexed { index, ride -> askDepartures(index, ride.start.minusSeconds(EARLY_SECONDS), Transitous.MORE_DEPARTURES) }
            rides.forEachIndexed { index, ride -> askWayBack(index, ride) }
        }
    }

    /** Asks where the vehicle of ride [index] goes on to and what comes back, for a walker who misses their stop underground. */
    private suspend fun askWayBack(index: Int, ride: RideLeg) {
        if (ride.kind != TransitKind.METRO && ride.kind != TransitKind.TRAIN) return
        val planner = transit ?: return
        val id = routeId
        val way = try {
            planner.wayBack(ride, tripOptions)
        } catch (e: RouteException) {
            log("way back: none for ride ${index + 1}, ${e.reason}")
            null
        }
        if (way == null || id != routeId || phase != Phase.NAVIGATING) return
        waysBack[index] = way
        sendWayBack(index)
    }

    private fun sendWayBack(index: Int) {
        waysBack[index]?.let { watch.send(Protocol.wayBackMessage(routeId, index, it)) }
    }

    /**
     * Asks the planner for the vehicles that take the walker where ride
     * [index] goes, [count] from [from] on, adds them to those it knows and
     * sends the watch the new ones. A failure is left alone: the watch asks
     * again within a minute.
     */
    private suspend fun askDepartures(index: Int, from: Instant, count: Int) {
        val state = mutableState.value
        val ride = state.trip?.rides?.getOrNull(index) ?: return
        val planner = transit ?: return
        val id = routeId
        if (ride.tripId == null || !asking.add(index)) return
        val began = clock()
        val found = try {
            planner.departures(ride, tripOptions, from, count)
        } catch (e: RouteException) {
            log("departures: none for ride ${index + 1} after ${since(began)} s, ${e.reason}")
            null
        } finally {
            // Not those of a newer route, which starts its own.
            if (id == routeId) asking.remove(index)
        }
        if (found == null || id != routeId || phase != Phase.NAVIGATING) return
        log("departures: ${found.size} for ride ${index + 1}, ${found.count { it.realTime }} live, in ${since(began)} s: ${words.departures(found)}")
        // Those that left long ago make room.
        val known = departures[index].orEmpty().filter { count > Transitous.DEPARTURES || it.start >= from.minusSeconds(EARLY_SECONDS) }
        val rides = platforms?.applied(found) ?: found
        departures[index] = Transitous.merged(known, rides, from)
        sendFound(index, rides, from)
        // On board the platform to leave from no longer matters.
        if (platforms != null && boarded?.ride != index) scope.launch { checkPlatforms(platforms, index, found, rides, from) }
    }

    /** Reads the real platforms when it is time to, and sends the departures [found] again if one differs from those [sent]. */
    private suspend fun checkPlatforms(platforms: LivePlatforms, index: Int, found: List<RideLeg>, sent: List<RideLeg>, from: Instant) {
        val id = routeId
        if (!platforms.refresh(found) || id != routeId || phase != Phase.NAVIGATING) return
        val rides = platforms.applied(found)
        if (rides == sent) return
        log("platforms: ${rides.zip(sent).count { (a, b) -> a != b }} of ride ${index + 1} changed")
        departures[index] = Transitous.merged(departures[index].orEmpty(), rides, from)
        sendFound(index, rides, from)
    }

    /** Sends an answer of the planner to a request from [from] on. */
    private fun sendFound(index: Int, found: List<RideLeg>, from: Instant) {
        if (found.size > Transitous.DEPARTURES) {
            sendDepartures(index, found)
        } else {
            val route = mutableState.value.route ?: return
            route.rides.getOrNull(index)?.let { watch.send(Protocol.departuresMessage(routeId, index, route, it, found.map(lineTimes::timed), from)) }
        }
    }

    /** Notes how long the vehicle took from where the walker got on, for the times of later rides. */
    private fun learn(message: WatchMessage.AtStop) {
        if (message.stop < 0) {
            boarded = message
            return
        }
        val from = boarded?.takeIf { it.ride == message.ride && it.key == message.key } ?: return
        val ride = departures[message.ride]?.firstOrNull { Protocol.key(it.tripId) == message.key } ?: return
        lineTimes.learn(ride, message.stop, (message.at - from.at).toInt())
    }

    private fun sendDepartures(index: Int) = sendDepartures(index, departures[index].orEmpty())

    private fun sendDepartures(index: Int, list: List<RideLeg>) {
        val route = mutableState.value.route ?: return
        val ride = route.rides.getOrNull(index) ?: return
        Protocol.departuresMessages(routeId, index, route, ride, list.map(lineTimes::timed)).forEach { watch.send(it) }
    }

    /**
     * A route back to the track for a walker who left it: to the track point
     * ahead that [TrackRoute.joinIndex] picks from where the current route
     * joined it, then along the rest of the track.
     */
    private suspend fun rejoin(walk: TrackWalk, request: WatchMessage.Reroute, grid: Grid): WalkRoute {
        val onGrid = walk.points.map(grid::toPoint)
        val here = grid.toPoint(request.position)
        val index = TrackRoute.joinIndex(onGrid, here, request.heading, walk.index)
        val leadIn = if (Geometry.distance(onGrid[index], here) > TrackRoute.LEAD_IN_METRES) {
            router.route(request.position, walk.points[index], request.heading, mode).timedFor(mode, speedFor(mode))
        } else {
            null
        }
        if (follows(request.routeId)) {
            walk.index = index
            walk.leadIn = leadIn
        }
        return TrackRoute.join(walk.points, walk.turns, index, leadIn, speedFor(mode), grid)
    }

    /**
     * Downloads the streets around the current route, retrying with growing
     * pauses while the walk lasts, since the phone may be offline for a while.
     */
    private fun loadStreets() {
        streetsJob?.cancel()
        streetsJob = scope.launch {
            var attempt = 0
            while (phase == Phase.PREVIEW || phase == Phase.NAVIGATING) {
                val route = mutableState.value.route ?: return@launch
                val currentGrid = grid ?: return@launch
                mutableState.update { it.copy(streets = StreetsStatus.LOADING) }
                val radius = config(mode).streetRadius
                val forTrack = track != null
                val began = clock()
                val result = try {
                    // A trip's streets are those along its walks, not its rides.
                    val walked = route.ownRanges.map { route.points.slice(it) }
                    val data = if (walked.size == 1) streetSource.fetch(route.points, radius) else streetSource.fetchAll(walked, radius)
                    withContext(Dispatchers.Default) {
                        val onGrid = route.points.map(currentGrid::toPoint)
                        val cover = walked.map { part -> part.map(currentGrid::toPoint) }
                        val turns = route.turns.filter { it.code != TurnCode.ARRIVE }.map { onGrid[it.index] }
                        val set = StreetEncoder.encode(data.ways, currentGrid, onGrid, radius, turns, mode, cover)
                        // Only a track needs the ways themselves, for its junctions.
                        val ways = if (forTrack) data.ways.map { way -> way.points.map(currentGrid::toPoint) } else emptyList()
                        val stations = mutableState.value.trip?.let(StationGuide::stations).orEmpty()
                        Download(cover, set, StreetNames.onGrid(data.names, currentGrid), ways, entrancesAt(stations))
                    }
                } catch (e: StreetsException) {
                    null
                }
                if (phase != Phase.PREVIEW && phase != Phase.NAVIGATING) return@launch
                if (result == null) {
                    log("streets: download failed after ${since(began)} s (attempt ${attempt + 1})")
                    mutableState.update { it.copy(streets = StreetsStatus.FAILED) }
                    retryDelay(attempt++)
                    continue
                }
                streetsCover = result.cover
                streetSet = result.set
                streetNames = result.names
                entrances = result.entrances
                streetWays = result.ways
                streetsId = nextId()
                heldChunks.clear()
                stopResending()
                nameTurns()
                val chunks = Protocol.streetChunks(result.set.records)
                log("streets: set $streetsId, ${kilobytes(chunks.sumOf { it.size })} KB in ${chunks.size} chunks, ready in ${since(began)} s")
                mutableState.update {
                    it.copy(
                        streets = StreetsStatus.READY,
                        streetsTrimmed = result.set.trimmed,
                        delivery = it.delivery.copy(chunks = 0, of = chunks.size),
                    )
                }
                if (phase == Phase.NAVIGATING) sendStreets()
                // A reroute during the download may have left the corridor.
                if (covers(mutableState.value.route ?: route)) return@launch
                attempt = 0
            }
        }
    }

    /** The entrances by name, which a trip can do without. */
    private suspend fun entrancesAt(stations: List<LatLon>): List<Entrance> = try {
        streetSource.entrances(stations)
    } catch (e: StreetsException) {
        emptyList()
    }

    /**
     * Names the current route's unnamed turns from the street names. During a
     * walk the watch gets the named route under the same id, which changes
     * only its names there (docs/protocol.md).
     */
    private suspend fun nameTurns() {
        track?.let { if (!it.refined) refineTrack(it) }
        val route = mutableState.value.route ?: return
        val currentGrid = grid ?: return
        val trip = mutableState.value.trip
        val named = withContext(Dispatchers.Default) { named(route, currentGrid, trip) }
        if (named == route || mutableState.value.route !== route) return
        watchRoute = Protocol.watchRoute(named, currentGrid)
        mutableState.update { it.copy(route = named) }
        if (phase == Phase.NAVIGATING) sendRoute()
    }

    /**
     * Keeps a track's turns only at junctions, now that its streets are in
     * (TrackRoute.atJunctions). During a walk the watch gets the result as a
     * new route, since its turns differ.
     */
    private suspend fun refineTrack(walk: TrackWalk) {
        val currentGrid = grid ?: return
        if (streetWays.isEmpty()) return
        val refined = withContext(Dispatchers.Default) {
            TrackRoute.atJunctions(walk.points.map(currentGrid::toPoint), walk.turns, streetWays)
        }
        if (track !== walk) return
        walk.refined = true
        if (refined == walk.turns) return
        walk.turns = refined
        val route = TrackRoute.join(walk.points, refined, walk.index, walk.leadIn, speedFor(mode), currentGrid)
        watchRoute = Protocol.watchRoute(route, currentGrid)
        if (phase == Phase.NAVIGATING) {
            val replaced = routeId
            routeId = nextId()
            refinedFrom = replaced
            history.rerouted(replaced, routeId, route, null)
            mutableState.update { it.copy(route = route, delivery = it.delivery.copy(route = false)) }
            sendRoute()
        } else {
            mutableState.update { it.copy(route = route) }
        }
    }

    /** [route] with what the last download names: its turns and, on a [trip], its stations. */
    private fun named(route: WalkRoute, grid: Grid, trip: Trip?): WalkRoute {
        val guided = if (trip == null) route else StationGuide.complete(route, trip, entrances)
        if (streetNames.isEmpty()) return guided
        val turns = StreetNames.name(guided.points.map(grid::toPoint), guided.turns, streetNames)
        return if (turns == guided.turns) guided else guided.copy(turns = turns)
    }

    /** True when the street set reaches every part of the route walked or ridden by bike. */
    private fun covers(route: WalkRoute): Boolean {
        val currentGrid = grid ?: return false
        if (streetSet == null || streetsCover.isEmpty()) return false
        val cover = streetsCover.map { part -> Simplify.indices(part, 10.0).map { part[it] } }
        val limit = config(mode).streetRadius - COVER_MARGIN
        return route.ownRanges.flatMap { route.points.slice(it) }.all { p ->
            val q = currentGrid.toPoint(p)
            cover.any { Geometry.distanceToLine(q, it) <= limit }
        }
    }

    private fun sendRoute() {
        val place = mutableState.value.place ?: return
        val currentGrid = grid ?: return
        val route = watchRoute ?: return
        val id = routeId
        if (walkIds.add(id)) mutableState.value.route?.let { words.positions(id, it).forEach { line -> logPosition(null) { line } } }
        watch.send(Protocol.routeMessage(id, streetsId, currentGrid, route, place.name, config(mode).watch)) {
            log("watch: route $id delivered ${since(waitingSince)} s after $waitingFor")
            if (id == routeId) mutableState.update { it.copy(delivery = it.delivery.copy(route = true)) }
        }
    }

    /** Sends the street set, but for the chunk numbers in [held]. */
    private fun sendStreets(held: Set<Int> = emptySet()) {
        val set = streetSet ?: return
        val id = streetsId
        for (chunk in Protocol.streetMessages(id, set).filter { it["seq"] !in held }) {
            watch.send(chunk, onDropped = { resendStreets(id) }) {
                if (id == streetsId && heldChunks.add(chunk["seq"] as Int)) {
                    resends = 0
                    mutableState.update { it.copy(delivery = it.delivery.copy(chunks = heldChunks.size)) }
                    if (heldChunks.size == mutableState.value.delivery.of) {
                        log("watch: street set $id complete ${since(waitingSince)} s after $waitingFor")
                    }
                }
            }
        }
    }

    /**
     * Sends what the watch misses of the street set [id] again, after the
     * link gave up on a chunk: after 15 s, then less and less often while
     * none gets through. A hello would repair it too, but comes only when the
     * watch starts or connects again, and a link can fail for minutes without
     * that (docs/protocol.md, "Delivery").
     */
    private fun resendStreets(id: Int) {
        if (id != streetsId || phase != Phase.NAVIGATING || resendJob?.isActive == true) return
        resendJob = scope.launch {
            retryDelay(resends++)
            if (id != streetsId || phase != Phase.NAVIGATING) return@launch
            log("watch: street set $id again, ${heldChunks.size} of ${mutableState.value.delivery.of} chunks there")
            sendStreets(heldChunks.toSet())
        }
    }

    private fun stopResending() {
        resendJob?.cancel()
        resendJob = null
        resends = 0
    }

    private fun waitFor(what: String) {
        waitingSince = clock()
        waitingFor = what
    }

    /** Seconds since [ms] on [clock], with one decimal. */
    private fun since(ms: Long): String = "%.1f".format(Locale.ROOT, (clock() - ms) / 1000.0)

    private fun kilobytes(bytes: Int): String = "%.1f".format(Locale.ROOT, bytes / 1024.0)

    /** A route for the timing log: who planned it and its size, but no position. */
    private fun describe(route: WalkRoute): String {
        val own = Grid(route.points.first())
        return words.route(route) { a, b -> route.points.slice(a..b).map(own::toPoint).zipWithNext(Geometry::distance).sum() }
    }

    /** How the vehicle kept to what the phone expected, which decides whether the lists can be trusted. */
    private fun logStop(message: WatchMessage.AtStop) {
        val ride = departures[message.ride]?.firstOrNull { Protocol.key(it.tripId) == message.key }
        val expected = when {
            ride == null -> null
            message.stop < 0 -> ride.start
            message.stop < ride.stops.size -> ride.stops[message.stop].let { it.arrival ?: it.departure }
            else -> ride.end
        }
        val what = if (message.stop < 0) "got on" else "stop ${message.stop + 1}"
        val times = if (ride == null) "a vehicle the phone does not know" else if (ride.realTime) "live times" else "timetable"
        log("ride ${message.ride + 1}: $what, ${words.lateness(Instant.ofEpochSecond(message.at), expected)}, $times")
    }

    private fun finish() {
        reset()
        mutableState.value = NavState()
    }

    /** Leaves the current plan or navigation; a later [plan] starts over. */
    fun cancel() {
        if (phase == Phase.NAVIGATING) return
        planCount++
        finish()
    }

    private fun reset() {
        streetsJob?.cancel()
        streetsJob = null
        stopResending()
        grid = null
        watchRoute = null
        routeId = NONE
        streetsId = NONE
        streetSet = null
        streetsCover = emptyList()
        streetNames = emptyList()
        streetWays = emptyList()
        entrances = emptyList()
        track = null
        heldChunks.clear()
        reroutingId = NONE
        refinedFrom = NONE
        freeId = NONE
        departuresJob?.cancel()
        departuresJob = null
        departures.clear()
        offered = emptyList()
        waysBack.clear()
        boarded = null
        asking.clear()
        reopenJob?.cancel()
        reopenJob = null
        freeRunning = false
        walkIds.clear()
    }

    private fun problemFor(e: RouteException): Problem = when (e.reason) {
        RouteException.Reason.NETWORK -> Problem.NO_NETWORK
        RouteException.Reason.NO_ROUTE -> Problem.NO_ROUTE
        RouteException.Reason.TOO_FAR -> Problem.TOO_FAR
        RouteException.Reason.LIMIT_REACHED -> Problem.LIMIT_REACHED
        RouteException.Reason.SERVICE_DOWN -> Problem.SERVICE_DOWN
    }

    /**
     * A walk along a track: its thinned [points], their [turns] (indices into
     * [points]), and where the current route joins it ([index]) after which
     * [leadIn], if any.
     */
    private class TrackWalk(val points: List<LatLon>, var turns: List<Turn>, var index: Int, var leadIn: WalkRoute?) {
        /** The turns were checked against the streets (refineTrack). */
        var refined = false
    }

    /** One street download, ready for the watch and for naming and checking turns. */
    private class Download(
        val cover: List<List<Point>>,
        val set: StreetEncoder.StreetSet,
        val names: List<StreetNames.Line>,
        val ways: List<List<Point>>,
        val entrances: List<Entrance>,
    )

    private companion object {
        const val NONE = -1

        /** How long after Send the phone waits for the watch app's hello before it asks again to open the app. */
        const val REOPEN_AFTER_MS = 60_000L

        /** How long before the planned departure the watch's timetable starts. */
        const val EARLY_SECONDS = 600L

        /** The name of a track whose file has none. */
        const val TRACK_NAME = "Track"

        /** This close to the start the walker chose they are at it: about what the phone's GPS is off by. */
        const val AT_START_METRES = 50.0

        /** A track farther than this from the walker is too far for the watch's grid. */
        const val MAX_LEAD_IN_METRES = 30_000.0

        /** A new route counts as covered while it stays this far inside the street corridor. */
        const val COVER_MARGIN = 40
    }
}
