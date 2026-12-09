package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Simplify
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetNames
import io.github.jsnjack.wristnav.streets.StreetSource
import io.github.jsnjack.wristnav.streets.StreetsException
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
    /** The chunks of the current street set the watch has. */
    private val heldChunks = HashSet<Int>()
    private var rerouting = false
    private var planCount = 0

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
        mutableState.value = NavState(Phase.PLANNING, place, mode = mode)
        val route = try {
            router.route(start, place.position, null, mode).timedFor(mode)
        } catch (e: RouteException) {
            if (plan == planCount) mutableState.value = NavState(Phase.IDLE, place, problem = problemFor(e), mode = mode)
            return false
        }
        if (plan != planCount) return false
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
            mutableState.value = NavState(Phase.IDLE, place, problem = Problem.TOO_FAR, mode = mode)
            return false
        }
        grid = newGrid
        watchRoute = encoded
        routeId = nextId()
        mutableState.value = NavState(Phase.PREVIEW, place, route, StreetsStatus.LOADING, mode = mode)
        loadStreets()
        return true
    }

    /** Starts navigating: the route goes to the watch now, the streets when they are ready. */
    fun send() {
        if (phase != Phase.PREVIEW) return
        mutableState.update { it.copy(phase = Phase.NAVIGATING, problem = null) }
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
        if (phase == Phase.NAVIGATING) watch.send(Protocol.locate())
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
        try {
            val found = router.route(request.position, place.position, request.heading, mode).timedFor(mode)
            val route = withContext(Dispatchers.Default) { named(found, currentGrid) }
            if (phase != Phase.NAVIGATING) return
            watchRoute = Protocol.watchRoute(route, currentGrid)
            routeId = nextId()
            mutableState.update {
                it.copy(route = route, reroutes = it.reroutes + 1, problem = null, delivery = it.delivery.copy(route = false))
            }
            sendRoute()
            if (streetsJob?.isActive != true && !covers(route)) loadStreets()
        } catch (e: RouteException) {
            val problem = if (e.reason == RouteException.Reason.NETWORK) Problem.NO_NETWORK else Problem.REROUTE_FAILED
            mutableState.update { it.copy(problem = problem) }
        } catch (e: TooFarException) {
            mutableState.update { it.copy(problem = Problem.TOO_FAR) }
        } finally {
            rerouting = false
        }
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
                val result = try {
                    val data = streetSource.fetch(route.points, radius)
                    withContext(Dispatchers.Default) {
                        val cover = route.points.map(currentGrid::toPoint)
                        val turns = route.turns.filter { it.code != TurnCode.ARRIVE }.map { cover[it.index] }
                        val set = StreetEncoder.encode(data.ways, currentGrid, cover, radius, turns, mode)
                        Triple(cover, set, StreetNames.onGrid(data.names, currentGrid))
                    }
                } catch (e: StreetsException) {
                    null
                }
                if (phase != Phase.PREVIEW && phase != Phase.NAVIGATING) return@launch
                if (result == null) {
                    mutableState.update { it.copy(streets = StreetsStatus.FAILED) }
                    retryDelay(attempt++)
                    continue
                }
                val bytes = result.second.toBytes()
                streetsCover = result.first
                streetsBytes = bytes
                streetNames = result.third
                streetsId = nextId()
                heldChunks.clear()
                nameTurns()
                val chunks = Protocol.streetMessages(streetsId, bytes).size
                mutableState.update {
                    it.copy(
                        streets = StreetsStatus.READY,
                        streetsTrimmed = result.second.trimmed,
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
        val route = mutableState.value.route ?: return
        val currentGrid = grid ?: return
        val named = withContext(Dispatchers.Default) { named(route, currentGrid) }
        if (named == route || mutableState.value.route !== route) return
        watchRoute = Protocol.watchRoute(named, currentGrid)
        mutableState.update { it.copy(route = named) }
        if (phase == Phase.NAVIGATING) sendRoute()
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
                }
            }
        }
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
        grid = null
        watchRoute = null
        routeId = NONE
        streetsId = NONE
        streetsBytes = null
        streetsCover = emptyList()
        streetNames = emptyList()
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

    private companion object {
        const val NONE = -1

        /** A new route counts as covered while it stays this far inside the street corridor. */
        const val COVER_MARGIN = 40
    }
}
