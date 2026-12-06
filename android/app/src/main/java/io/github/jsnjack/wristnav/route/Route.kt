package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.LatLon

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
    ARRIVE(8);

    companion object {
        /** Maps an OSRM/Mapbox maneuver modifier; null when there is none. */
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
    }
}

/** An instruction at route point [index], leading into the street [name]. */
data class Turn(val index: Int, val code: TurnCode, val name: String)

enum class Provider { MAPBOX, OPENROUTESERVICE }

/** A walking route: its points, the turns along them, and the provider's totals. */
data class WalkRoute(
    val points: List<LatLon>,
    val turns: List<Turn>,
    val distanceMetres: Double,
    val durationSeconds: Double,
    val provider: Provider,
) {
    /** The turns a walker acts on, without the arrival. */
    val turnCount: Int
        get() = turns.count { it.code != TurnCode.ARRIVE }

    companion object {
        /** Ends the turn list with exactly one arrival at the last point. */
        fun withArrival(points: List<LatLon>, turns: List<Turn>): List<Turn> =
            turns.filter { it.code != TurnCode.ARRIVE } + Turn(points.size - 1, TurnCode.ARRIVE, "")
    }
}

/** Why a route could not be found. */
class RouteException(val reason: Reason, message: String, cause: Throwable? = null) : Exception(message, cause) {
    enum class Reason {
        /** The provider has no key or token in the settings. */
        NO_KEY,
        NETWORK,
        NO_ROUTE,
        /** The provider refused the key or token. */
        KEY_REJECTED,
        LIMIT_REACHED,
        SERVICE_DOWN,
    }
}

/** Finds a walking route; [bearing] is the walker's heading in degrees, when known. */
fun interface Router {
    suspend fun route(from: LatLon, to: LatLon, bearing: Int?): WalkRoute
}

/**
 * Tries [primary] and uses [fallback] when it fails for any reason, so a
 * Mapbox outage, an exhausted allowance or a missing token still gives a route.
 * When both fail, the error that says more to the user wins.
 */
class FallbackRouter(private val primary: Router, private val fallback: Router) : Router {
    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?): WalkRoute {
        val first = try {
            return primary.route(from, to, bearing)
        } catch (e: RouteException) {
            e
        }
        try {
            return fallback.route(from, to, bearing)
        } catch (second: RouteException) {
            throw when {
                first.reason == RouteException.Reason.NO_KEY -> second
                second.reason == RouteException.Reason.NO_KEY -> first
                first.reason == RouteException.Reason.NO_ROUTE -> first
                else -> second
            }
        }
    }
}

/** Maps an HTTP status from a routing service to a failure, or null for 2xx. */
internal fun failureFor(code: Int, service: String): RouteException? = when {
    code in 200..299 -> null
    code == 401 || code == 403 -> RouteException(RouteException.Reason.KEY_REJECTED, "$service refused the key ($code)")
    code == 429 -> RouteException(RouteException.Reason.LIMIT_REACHED, "$service rate limit ($code)")
    code >= 500 -> RouteException(RouteException.Reason.SERVICE_DOWN, "$service failed ($code)")
    else -> null
}
