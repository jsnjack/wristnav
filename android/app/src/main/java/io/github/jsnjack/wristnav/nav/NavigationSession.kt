package io.github.jsnjack.wristnav.nav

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
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetNames
import io.github.jsnjack.wristnav.streets.StreetSource
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.track.Track
import io.github.jsnjack.wristnav.track.TrackRoute
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.TooFarException
import io.github.jsnjack.wristnav.watch.WatchConfig
import io.github.jsnjack.wristnav.watch.WatchMessage
import io.github.jsnjack.wristnav.watch.WatchRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** A destination. */
data class Place(val name: String, val position: LatLon, val address: String? = null)

enum class Phase { IDLE, PLANNING, PREVIEW, NAVIGATING, ARRIVED }

enum class StreetsStatus { NONE, LOADING, READY, FAILED }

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
    /** Sends [message]; [onDelivered] runs if the watch app gets it. */
    fun send(message: Map<String, Any>, onDelivered: () -> Unit = {})

    /** Asks the watch to open the app; it shows a prompt when the app is closed. */
    fun openApp()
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
    /** A monotonic clock in milliseconds, for the timing log. */
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val mutableState = MutableStateFlow(NavState())
    val state: StateFlow<NavState> = mutableState

    private var grid: Grid? = null
    private var watchRoute: WatchRoute? = null
    private var routeId = NONE
    private var streetsId = NONE
    private var streetsBytes: ByteArray? = null
    private var streetsCover: List<Point> = emptyList()
    /** The street names from the last download, for naming turns (StreetNames). */
    private var streetNames: List<StreetNames.Line> = emptyList()
    /** The streets from the last download on the grid, for a track's junctions (TrackRoute.atJunctions). */
    private var streetWays: List<List<Point>> = emptyList()
    /** The track the walk follows, when it came from a file. */
    private var track: TrackWalk? = null
    /** The chunks of the current street set the watch has. */
    private val heldChunks = HashSet<Int>()
    private var rerouting = false
    private var planCount = 0
    /** When the walk started or the watch last asked for a reroute, and which, for the timing log. */
    private var waitingSince = 0L
    private var waitingFor = ""

    /** The street download in progress or waiting to retry; tests join it. */
    var streetsJob: Job? = null
        private set

    private val phase get() = mutableState.value.phase
    private val mode get() = mutableState.value.mode

    /**
     * Finds a route from [start] for [mode] and shows it for the walker to
     * send. A walk in progress ends first, on the watch too: from here on the
     * phone no longer answers its hello or reroute requests.
     *
     * With an [origin] (the grid of a walk this one replaces, from
     * [endForReplacement]), the route uses that grid when it fits, so the
     * watch carries its track on (docs/navigation.md).
     */
    suspend fun plan(start: LatLon, place: Place, mode: TravelMode = TravelMode.WALK, origin: Grid? = null): Boolean {
        if (phase == Phase.NAVIGATING) watch.send(Protocol.stop())
        reset()
        val plan = ++planCount
        val began = clock()
        mutableState.value = NavState(Phase.PLANNING, place, mode = mode)
        val route = try {
            router.route(start, place.position, null, mode).timedFor(mode)
        } catch (e: RouteException) {
            log("plan: no route after ${since(began)} s, ${e.reason}")
            if (plan == planCount) mutableState.value = NavState(Phase.IDLE, place, problem = problemFor(e), mode = mode)
            return false
        }
        log("plan: ${describe(route)} in ${since(began)} s")
        if (plan != planCount) return false
        return preview(place, route, mode, origin)
    }

    /**
     * Shows a walk along a [file]'s track for the walker to send: from the
     * track point nearest to [start], with a lead-in route from a router
     * when [start] is more than [TrackRoute.LEAD_IN_METRES] away, to the
     * track's end (docs/routing.md, "GPX tracks"). A lead-in that no router
     * finds is left out: the watch then points the way to the track.
     */
    suspend fun planTrack(start: LatLon, file: Track, mode: TravelMode = TravelMode.WALK, origin: Grid? = null): Boolean {
        if (phase == Phase.NAVIGATING) watch.send(Protocol.stop())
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
                router.route(start, points[index], null, mode).timedFor(mode)
            } catch (e: RouteException) {
                null
            }
        } else {
            null
        }
        if (plan != planCount) return false
        val turns = withContext(Dispatchers.Default) { TrackRoute.bends(onGrid) }
        val route = TrackRoute.join(points, turns, index, leadIn, mode, startGrid)
        log("plan: track, ${describe(route)}, lead-in ${leadIn?.provider ?: "none"}, in ${since(began)} s")
        // Before preview, whose street download needs to know it is for a track.
        track = TrackWalk(points, turns, index, leadIn)
        if (preview(place, route, mode, origin, isTrack = true)) return true
        track = null
        return false
    }

    /** Encodes [route] for the watch and shows it; false when it is too far for the grid. */
    private fun preview(place: Place, route: WalkRoute, mode: TravelMode, origin: Grid?, isTrack: Boolean = false): Boolean {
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
            mutableState.value = NavState(Phase.IDLE, place, problem = Problem.TOO_FAR, mode = mode, isTrack = isTrack)
            return false
        }
        grid = newGrid
        watchRoute = encoded
        routeId = nextId()
        mutableState.value = NavState(Phase.PREVIEW, place, route, StreetsStatus.LOADING, mode = mode, isTrack = isTrack)
        loadStreets()
        return true
    }

    /** Starts navigating: the route goes to the watch now, the streets when they are ready. */
    fun send() {
        if (phase != Phase.PREVIEW) return
        mutableState.update { it.copy(phase = Phase.NAVIGATING, problem = null) }
        waitFor("the walk started")
        log("send: walk started")
        sendRoute()
        if (streetsBytes != null) sendStreets()
        watch.openApp()
    }

    suspend fun onWatchMessage(message: WatchMessage) {
        if (phase != Phase.NAVIGATING) return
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
                if (streetsBytes != null && message.streetsId != streetsId) {
                    // Chunks of this set that reached the watch before its hello need not travel again.
                    sendStreets(heldChunks.toSet())
                }
            }
            is WatchMessage.Reroute -> if (!rerouting) reroute(message)
            is WatchMessage.Arrived -> {
                streetsJob?.cancel()
                mutableState.update { it.copy(phase = Phase.ARRIVED, problem = null) }
            }
            WatchMessage.Stop -> finish()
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
        val old = if (phase == Phase.NAVIGATING) grid else null
        stop()
        return old
    }

    /** Ends navigation on the phone, and on the watch when it was navigating. */
    fun stop() {
        if (phase == Phase.NAVIGATING) watch.send(Protocol.stop())
        finish()
    }

    private suspend fun reroute(request: WatchMessage.Reroute) {
        val place = mutableState.value.place ?: return
        val currentGrid = grid ?: return
        rerouting = true
        waitFor("the reroute request")
        log("reroute: asked by the watch")
        try {
            val walk = track
            val found = if (walk != null) {
                rejoin(walk, request, currentGrid)
            } else {
                router.route(request.position, place.position, request.heading, mode).timedFor(mode)
            }
            val route = withContext(Dispatchers.Default) { named(found, currentGrid) }
            log("reroute: ${describe(route)} in ${since(waitingSince)} s")
            if (phase != Phase.NAVIGATING) return
            watchRoute = Protocol.watchRoute(route, currentGrid)
            routeId = nextId()
            mutableState.update {
                it.copy(route = route, reroutes = it.reroutes + 1, problem = null, delivery = it.delivery.copy(route = false))
            }
            sendRoute()
            if (streetsJob?.isActive != true && !covers(route)) loadStreets()
        } catch (e: RouteException) {
            log("reroute: no route after ${since(waitingSince)} s, ${e.reason}")
            val problem = if (e.reason == RouteException.Reason.NETWORK) Problem.NO_NETWORK else Problem.REROUTE_FAILED
            mutableState.update { it.copy(problem = problem) }
        } catch (e: TooFarException) {
            log("reroute: the route leaves the walk's grid")
            mutableState.update { it.copy(problem = Problem.TOO_FAR) }
        } finally {
            rerouting = false
        }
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
            router.route(request.position, walk.points[index], request.heading, mode).timedFor(mode)
        } else {
            null
        }
        walk.index = index
        walk.leadIn = leadIn
        return TrackRoute.join(walk.points, walk.turns, index, leadIn, mode, grid)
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
                    val data = streetSource.fetch(route.points, radius)
                    withContext(Dispatchers.Default) {
                        val cover = route.points.map(currentGrid::toPoint)
                        val turns = route.turns.filter { it.code != TurnCode.ARRIVE }.map { cover[it.index] }
                        val set = StreetEncoder.encode(data.ways, currentGrid, cover, radius, turns, mode)
                        // Only a track needs the ways themselves, for its junctions.
                        val ways = if (forTrack) data.ways.map { way -> way.points.map(currentGrid::toPoint) } else emptyList()
                        Download(cover, set, StreetNames.onGrid(data.names, currentGrid), ways)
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
                val bytes = result.set.toBytes()
                streetsCover = result.cover
                streetsBytes = bytes
                streetNames = result.names
                streetWays = result.ways
                streetsId = nextId()
                heldChunks.clear()
                nameTurns()
                val chunks = Protocol.streetMessages(streetsId, bytes).size
                log("streets: set $streetsId, ${kilobytes(bytes.size)} KB in $chunks chunks, ready in ${since(began)} s")
                mutableState.update {
                    it.copy(
                        streets = StreetsStatus.READY,
                        streetsTrimmed = result.set.trimmed,
                        delivery = it.delivery.copy(chunks = 0, of = chunks),
                    )
                }
                if (phase == Phase.NAVIGATING) sendStreets()
                // A reroute during the download may have left the corridor.
                if (covers(mutableState.value.route ?: route)) return@launch
                attempt = 0
            }
        }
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
        val named = withContext(Dispatchers.Default) { named(route, currentGrid) }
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
        walk.refined = true
        if (refined == walk.turns) return
        walk.turns = refined
        val route = TrackRoute.join(walk.points, refined, walk.index, walk.leadIn, mode, currentGrid)
        watchRoute = Protocol.watchRoute(route, currentGrid)
        if (phase == Phase.NAVIGATING) {
            routeId = nextId()
            mutableState.update { it.copy(route = route, delivery = it.delivery.copy(route = false)) }
            sendRoute()
        } else {
            mutableState.update { it.copy(route = route) }
        }
    }

    private fun named(route: WalkRoute, grid: Grid): WalkRoute {
        if (streetNames.isEmpty()) return route
        val turns = StreetNames.name(route.points.map(grid::toPoint), route.turns, streetNames)
        return if (turns == route.turns) route else route.copy(turns = turns)
    }

    /** True when the street set reaches every part of the route. */
    private fun covers(route: WalkRoute): Boolean {
        val currentGrid = grid ?: return false
        if (streetsBytes == null || streetsCover.isEmpty()) return false
        val cover = Simplify.indices(streetsCover, 10.0).map { streetsCover[it] }
        val limit = config(mode).streetRadius - COVER_MARGIN
        return route.points.all { Geometry.distanceToLine(currentGrid.toPoint(it), cover) <= limit }
    }

    private fun sendRoute() {
        val place = mutableState.value.place ?: return
        val currentGrid = grid ?: return
        val route = watchRoute ?: return
        val id = routeId
        watch.send(Protocol.routeMessage(id, streetsId, currentGrid, route, place.name, config(mode).watch)) {
            log("watch: route $id delivered ${since(waitingSince)} s after $waitingFor")
            if (id == routeId) mutableState.update { it.copy(delivery = it.delivery.copy(route = true)) }
        }
    }

    /** Sends the street set, but for the chunk numbers in [held]. */
    private fun sendStreets(held: Set<Int> = emptySet()) {
        val bytes = streetsBytes ?: return
        val id = streetsId
        for (chunk in Protocol.streetMessages(id, bytes).filter { it["seq"] !in held }) {
            watch.send(chunk) {
                if (id == streetsId && heldChunks.add(chunk["seq"] as Int)) {
                    mutableState.update { it.copy(delivery = it.delivery.copy(chunks = heldChunks.size)) }
                    if (heldChunks.size == mutableState.value.delivery.of) {
                        log("watch: street set $id complete ${since(waitingSince)} s after $waitingFor")
                    }
                }
            }
        }
    }

    private fun waitFor(what: String) {
        waitingSince = clock()
        waitingFor = what
    }

    /** Seconds since [ms] on [clock], with one decimal. */
    private fun since(ms: Long): String = "%.1f".format(Locale.ROOT, (clock() - ms) / 1000.0)

    private fun kilobytes(bytes: Int): String = "%.1f".format(Locale.ROOT, bytes / 1024.0)

    /** A route for the timing log: who planned it and its size, but no position. */
    private fun describe(route: WalkRoute): String =
        "${route.provider ?: "no router"}, ${"%.1f".format(Locale.ROOT, route.distanceMetres / 1000)} km, " +
            "${route.points.size} points, ${route.turnCount} turns"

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
        grid = null
        watchRoute = null
        routeId = NONE
        streetsId = NONE
        streetsBytes = null
        streetsCover = emptyList()
        streetNames = emptyList()
        streetWays = emptyList()
        track = null
        heldChunks.clear()
        rerouting = false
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
        val cover: List<Point>,
        val set: StreetEncoder.StreetSet,
        val names: List<StreetNames.Line>,
        val ways: List<List<Point>>,
    )

    private companion object {
        const val NONE = -1

        /** The name of a track whose file has none. */
        const val TRACK_NAME = "Track"

        /** A track farther than this from the walker is too far for the watch's grid. */
        const val MAX_LEAD_IN_METRES = 30_000.0

        /** A new route counts as covered while it stays this far inside the street corridor. */
        const val COVER_MARGIN = 40
    }
}
