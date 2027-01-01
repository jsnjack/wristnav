package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.transit.TransitKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant

/** Turn codes shared with the watch (watch/source/Route.mc, docs/protocol.md). */
enum class TurnCode(val code: Int) {
    STRAIGHT(0),
    SLIGHT_RIGHT(1),
    RIGHT(2),
    SHARP_RIGHT(3),
    U_TURN(4),
    SHARP_LEFT(5),
    LEFT(6),
    SLIGHT_LEFT(7),
    ARRIVE(8),

    /** Public transport: get on at this stop; the turn's name is the line and direction, "52 to Noord". */
    BOARD(9),

    /** Public transport: get off at this stop, the turn's name. */
    ALIGHT(10);

    /** Getting on or off public transport, which no bend of the route decides. */
    val isTransit: Boolean get() = this == BOARD || this == ALIGHT

    companion object {
        /** Maps an OSRM maneuver modifier; null when there is none. */
        fun fromModifier(modifier: String?): TurnCode? = when (modifier) {
            "uturn" -> U_TURN
            "sharp right" -> SHARP_RIGHT
            "right" -> RIGHT
            "slight right" -> SLIGHT_RIGHT
            "straight" -> STRAIGHT
            "slight left" -> SLIGHT_LEFT
            "left" -> LEFT
            "sharp left" -> SHARP_LEFT
            else -> null
        }

        /**
         * The turn for a change of heading of [degrees] (positive is to the
         * right); null when the walker goes on straight.
         */
        fun fromAngle(degrees: Double): TurnCode? {
            val d = ((degrees % 360) + 540) % 360 - 180
            val size = kotlin.math.abs(d)
            return when {
                size < 25 -> null
                size < 60 -> if (d > 0) SLIGHT_RIGHT else SLIGHT_LEFT
                size < 135 -> if (d > 0) RIGHT else LEFT
                size < 170 -> if (d > 0) SHARP_RIGHT else SHARP_LEFT
                else -> U_TURN
            }
        }

        /**
         * The turn at a roundabout, from the way in to the way out ([degrees],
         * null when unknown). A roundabout is always a decision point, so a
         * way out in line with the way in is STRAIGHT rather than no turn.
         */
        fun atRoundabout(degrees: Double?): TurnCode = degrees?.let(::fromAngle) ?: STRAIGHT
    }
}

/**
 * A roundabout turn: the [exit] to take, counted from the way in (0 when
 * unknown), and whether traffic goes round [clockwise], as where it keeps left.
 */
data class Roundabout(val exit: Int, val clockwise: Boolean = false)

/**
 * An instruction at route point [index], leading into the street [name];
 * [roundabout] is set for a turn at a roundabout, which the watch draws as one.
 */
data class Turn(val index: Int, val code: TurnCode, val name: String, val roundabout: Roundabout? = null) {
    companion object {
        /**
         * The name a roundabout turn shows on the watch: the exit to take
         * (counted from the way in; 0 when unknown), then the street.
         */
        fun roundaboutName(exit: Int, street: String): String =
            listOfNotNull(if (exit > 0) "Exit $exit" else null, street.ifEmpty { null }).joinToString(" · ")
    }
}

/** The free routing services (docs/routing.md); none needs a key. */
enum class Provider {
    BROUTER,
    VALHALLA,
    OSRM;

    companion object {
        /** BRouter first: the server wahoo-share uses. */
        val DEFAULT_ORDER = listOf(BROUTER, VALHALLA, OSRM)

        /** Reads a stored order; unknown names are dropped and missing services added at the end. */
        fun parseOrder(text: String?): List<Provider> {
            val named = text.orEmpty().split(",").mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }
            return (named + DEFAULT_ORDER).distinct()
        }

        fun formatOrder(order: List<Provider>) = order.joinToString(",") { it.name }

        /** The order with [provider] moved [by] places (negative is earlier), within the ends. */
        fun move(order: List<Provider>, provider: Provider, by: Int): List<Provider> {
            val from = order.indexOf(provider)
            if (from < 0) return order
            val to = (from + by).coerceIn(0, order.size - 1)
            return order.toMutableList().apply { add(to, removeAt(from)) }
        }
    }
}

/**
 * How the route is travelled. Every server has a profile for each mode
 * (docs/routing.md), and the watch tunes its alerts to it (docs/navigation.md).
 */
enum class TravelMode(
    /**
     * The average speed for a route's time, stops included, in metres per
     * second, until History has the walker's own (history.Estimate).
     */
    val speed: Double,
) {
    /**
     * On foot, in town or out in nature: about 5 km/h on the move, 4.5 on
     * average with waits at crossings and traffic lights.
     */
    WALK(4.5 / 3.6),

    /**
     * A city bike in town: about 25 km/h on the move, but 15 on average with
     * traffic lights and junctions (10.5 km across Amsterdam takes 40–45 minutes).
     */
    CYCLE(15.0 / 3.6),

    /**
     * Walking and public transport, planned by Transitous (docs/routing.md,
     * "Public transport"); the walking parts are timed as a walk.
     */
    TRANSIT(4.5 / 3.6),
    ;

    companion object {
        fun parse(name: String?): TravelMode = entries.firstOrNull { it.name == name } ?: WALK
    }
}

/** A route to walk or ride: its points, the turns along them, and the provider's totals. */
data class WalkRoute(
    val points: List<LatLon>,
    val turns: List<Turn>,
    val distanceMetres: Double,
    val durationSeconds: Double,
    /** The router that planned it; null for a track from a file that needed no lead-in, or a public transport trip. */
    val provider: Provider?,
    /** The rides on public transport along it, in order; none for a walk or a bike ride. */
    val rides: List<Ride> = emptyList(),
    /** The way through the station on each walk: before every ride and after the last; null where there is none to tell. */
    val ways: List<StationWay?> = emptyList(),
) {
    /** The turns a walker acts on, without the arrival. */
    val turnCount: Int
        get() = turns.count { it.code != TurnCode.ARRIVE }

    /** The point ranges covered on foot or by bike: all of them but the rides on public transport. */
    val ownRanges: List<IntRange>
        get() {
            var start = 0
            val ranges = ArrayList<IntRange>()
            for (ride in rides) {
                ranges.add(start..ride.board)
                start = ride.alight
            }
            ranges.add(start..points.lastIndex)
            return ranges
        }

    /**
     * The route with a time for [mode] at [speed] in metres per second, the
     * walker's own from History or else [TravelMode.speed] (docs/routing.md).
     * The servers time a bike ride at 12–22 km/h, each its own way, so a ride
     * is timed at [speed] whichever answered. They time a walk at 4.5–5 km/h
     * without a wait at any crossing, so a walk takes its time at [speed]
     * too, or the server's where that is longer, as on a climb the server
     * counts.
     */
    fun timedFor(mode: TravelMode, speed: Double = mode.speed): WalkRoute {
        val average = distanceMetres / speed
        return when (mode) {
            TravelMode.CYCLE -> copy(durationSeconds = average)
            TravelMode.WALK -> if (durationSeconds >= average) this else copy(durationSeconds = average)
            // A trip keeps its timetable.
            TravelMode.TRANSIT -> this
        }
    }

    companion object {
        /** Ends the turn list with exactly one arrival at the last point. */
        fun withArrival(points: List<LatLon>, turns: List<Turn>): List<Turn> =
            turns.filter { it.code != TurnCode.ARRIVE } + Turn(points.size - 1, TurnCode.ARRIVE, "")
    }
}

/**
 * A ride on public transport within a route: get on at point [board] at
 * [departs] and off at point [alight] at [arrives], on [line] towards
 * [headsign], with the line's colour (ARGB) where the planner has one. The
 * [stops] are those the vehicle makes after the walker gets on, the last
 * one the walker's own; their [RideStop.index] are route points too.
 * [boardName] is the stop to get on at, and [tripId] the planner's id of this
 * vehicle's run.
 */
data class Ride(
    val board: Int,
    val alight: Int,
    val kind: TransitKind,
    val line: String,
    val headsign: String,
    val colour: Int?,
    val platform: String?,
    val departs: Instant,
    val arrives: Instant,
    val stops: List<RideStop>,
    val boardName: String = "",
    val tripId: String? = null,
    /** The part of the train nearest the way out at the walker's stop, to board; null when unknown. */
    val part: TrainPart? = null,
) {
    /** The ride with its point indices changed by [map], as when the route is simplified. */
    fun reindexed(map: (Int) -> Int): Ride =
        copy(board = map(board), alight = map(alight), stops = stops.map { it.copy(index = map(it.index)) })
}

/** A part of a train, seen the way it goes; [code] is its number for the watch. */
enum class TrainPart(val code: Int) { FRONT(1), MIDDLE(2), REAR(3) }

/** What to do next inside a station; [code] is its number for the watch (docs/protocol.md, "ways"). */
enum class StationAction(val code: Int) {
    /** Along a named passage. */
    THROUGH(0),
    STAIRS_UP(1),
    STAIRS_DOWN(2),

    /** Stairs whose direction the map does not say. */
    STAIRS(3),
    LIFT_UP(4),
    LIFT_DOWN(5),

    /** Another floor, without the map saying how. */
    UP(6),
    DOWN(7),
    ENTRANCE(8),
    EXIT(9),
    PLATFORM(10),
}

/** One instruction inside a station: [name] is the floor, passage, entrance, exit or platform, [metres] the way to it from the last one. */
data class StationStep(val action: StationAction, val name: String, val metres: Int)

/** The way through a station on one walk of a trip, which takes [seconds] in all, streets included. */
data class StationWay(val seconds: Int, val steps: List<StationStep>)

/** A stop on a ride, at route point [index], reached at [arrives]. */
data class RideStop(val index: Int, val name: String, val arrives: Instant)

/** Why a route could not be found. */
class RouteException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason {
        NETWORK,
        NO_ROUTE,
        /** Farther than the service routes. */
        TOO_FAR,
        /** The service asks to slow down (HTTP 429). */
        LIMIT_REACHED,
        SERVICE_DOWN,
    }
}

/** Finds a route; [bearing] is the walker's or rider's heading in degrees, when known. */
interface Router {
    suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode = TravelMode.WALK): WalkRoute
}

/**
 * Asks the [routers] in order, read for each route so a new order in
 * Settings counts at once, and returns the first route found. The next one
 * is asked when one fails, and also when none has answered within
 * [headStartMs]: a busy or hanging server then costs a second instead of
 * many, and may still answer first. "Too far" stops at once, since no server
 * makes the walk shorter. When all fail, the first "no route" wins, because
 * it is about the walk, not the service; otherwise the last error.
 */
class FallbackRouter(
    private val headStartMs: Long = HEAD_START_MS,
    /** Gets how each asked router did, for the log; never a position. */
    private val log: (String) -> Unit = {},
    private val routers: () -> List<Router>,
) : Router {
    constructor(vararg routers: Router) : this(HEAD_START_MS, routers = { routers.toList() })

    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
        // Not children of the caller: closing a slower request can take as long as
        // its connection, and the route must not wait for that.
        val race = CoroutineScope(currentCoroutineContext() + SupervisorJob())
        val waiting = ArrayDeque(routers())
        val asked = ArrayList<Deferred<Result<WalkRoute>>>()
        val errors = ArrayList<RouteException>()
        try {
            while (waiting.isNotEmpty() || asked.isNotEmpty()) {
                waiting.removeFirstOrNull()?.let { router -> asked.add(race.async { answer(mode) { router.route(from, to, bearing, mode) } }) }
                val limit = if (waiting.isEmpty()) Long.MAX_VALUE else headStartMs
                val (request, answer) = withTimeoutOrNull(limit) { firstOf(asked) } ?: continue
                asked.remove(request)
                val error = answer.exceptionOrNull() ?: return answer.getOrThrow()
                if (error !is RouteException || error.reason == RouteException.Reason.TOO_FAR) throw error
                errors.add(error)
            }
        } finally {
            race.cancel()
        }
        throw errors.firstOrNull { it.reason == RouteException.Reason.NO_ROUTE }
            ?: errors.lastOrNull()
            ?: RouteException(RouteException.Reason.SERVICE_DOWN, "no routing service")
    }

    /** The first of [asked] to answer; the one asked first when several have. */
    private suspend fun firstOf(asked: List<Deferred<Result<WalkRoute>>>): Pair<Deferred<Result<WalkRoute>>, Result<WalkRoute>> =
        select { asked.forEach { request -> request.onAwait { request to it } } }

    private suspend fun answer(mode: TravelMode, route: suspend () -> WalkRoute): Result<WalkRoute> {
        val began = System.nanoTime()
        fun after() = "after ${(System.nanoTime() - began) / 1_000_000} ms"
        return try {
            val found = route()
            log("router: ${found.provider}, $mode, ${found.distanceMetres.toInt()} m, ${found.durationSeconds.toInt()} s by its own time, ${after()}")
            Result.success(found)
        } catch (e: RouteException) {
            log("router: failed, $mode, ${e.reason}, ${after()}")
            Result.failure(e)
        }
    }

    companion object {
        /** How long the servers asked so far have before the next one is asked too. */
        const val HEAD_START_MS = 1_000L
    }
}

/** Maps an HTTP status from a routing service to a failure, or null for 2xx. */
internal fun failureFor(code: Int, service: String): RouteException? = when {
    code in 200..299 -> null
    code == 401 || code == 403 -> RouteException(RouteException.Reason.SERVICE_DOWN, "$service refused the request ($code)")
    code == 429 -> RouteException(RouteException.Reason.LIMIT_REACHED, "$service rate limit ($code)")
    code >= 500 -> RouteException(RouteException.Reason.SERVICE_DOWN, "$service failed ($code)")
    else -> null
}
