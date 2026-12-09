package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Locale

/**
 * Walking and cycling routes from the public OSRM foot and bike servers that
 * FOSSGIS runs for openstreetmap.org (docs/routing.md).
 * Free and without a key, for light use with an identifying User-Agent.
 */
class OsrmRouter(private val http: Http) : Router {
    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
        val response = try {
            http.get(Osrm.url(from, to, bearing, mode))
        } catch (e: IOException) {
            throw RouteException(RouteException.Reason.NETWORK, "OSRM unreachable", e)
        }
        failureFor(response.code, "OSRM")?.let { throw it }
        return Osrm.parse(response.body)
    }
}

object Osrm {
    // Each server routes for one profile, whatever profile the path names.
    private const val FOOT = "https://routing.openstreetmap.de/routed-foot/route/v1/foot/"
    private const val BIKE = "https://routing.openstreetmap.de/routed-bike/route/v1/bike/"

    /** Only roads within this many degrees of the walker's heading count for the start. */
    private const val BEARING_RANGE = 60

    /**
     * OSRM moves a start or destination to the nearest path however far away
     * it is, even across the sea; farther than this, there is no route.
     */
    const val MAX_SNAP_METRES = 1_000.0

    fun url(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode = TravelMode.WALK): String {
        val base = if (mode == TravelMode.CYCLE) BIKE else FOOT
        val coordinates = String.format(Locale.ROOT, "%.6f,%.6f;%.6f,%.6f", from.lon, from.lat, to.lon, to.lat)
        val bearings = if (bearing != null) "&bearings=${Math.floorMod(bearing, 360)},$BEARING_RANGE;" else ""
        return "$base$coordinates?alternatives=false&geometries=polyline6&overview=false&steps=true$bearings"
    }

    /**
     * Parses a route response. The route's points are the steps' geometries
     * joined end to end, so every maneuver falls exactly on a point.
     */
    fun parse(body: String): WalkRoute {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: IllegalArgumentException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "OSRM sent no JSON", e)
        }
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        if (code != "Ok") {
            val reason = if (code == "NoRoute" || code == "NoSegment" || code == "InvalidInput") {
                RouteException.Reason.NO_ROUTE
            } else {
                RouteException.Reason.SERVICE_DOWN
            }
            throw RouteException(reason, "OSRM answered $code")
        }
        try {
            val snapped = root["waypoints"]?.jsonArray.orEmpty().mapNotNull { it.jsonObject["distance"]?.jsonPrimitive?.doubleOrNull }
            if (snapped.any { it > MAX_SNAP_METRES }) {
                throw RouteException(RouteException.Reason.NO_ROUTE, "OSRM found no path near a point")
            }
            val route = root["routes"]!!.jsonArray.first().jsonObject
            val points = ArrayList<LatLon>()
            val turns = ArrayList<Turn>()
            for (leg in route["legs"]!!.jsonArray) {
                for (stepElement in leg.jsonObject["steps"]!!.jsonArray) {
                    val step = stepElement.jsonObject
                    val geometry = Polyline.decode(step["geometry"]!!.jsonPrimitive.content, 6)
                    if (geometry.isEmpty()) continue
                    val index = if (points.isEmpty()) 0 else points.size - 1
                    if (points.isEmpty()) points.add(geometry.first())
                    // Each step starts where the last one ended; the arrival repeats one point.
                    for (point in geometry.drop(1)) if (point != points.last()) points.add(point)
                    turnFor(step)?.let { turns.add(Turn(index, it, nameFor(step))) }
                }
            }
            if (points.size < 2) throw RouteException(RouteException.Reason.NO_ROUTE, "OSRM route has no line")
            return WalkRoute(
                points = points,
                turns = WalkRoute.withArrival(points, turns),
                distanceMetres = route["distance"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                durationSeconds = route["duration"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                provider = Provider.OSRM,
            )
        } catch (e: RuntimeException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "unexpected OSRM response", e)
        }
    }

    /**
     * The turn a step starts with, or null when the walker just carries on:
     * the departure, straight on, and bends where the street only changes name.
     * A roundabout is always a turn, STRAIGHT when its modifier says so.
     */
    private fun turnFor(step: JsonObject): TurnCode? {
        val maneuver = step["maneuver"]?.jsonObject ?: return null
        val type = maneuver["type"]?.jsonPrimitive?.contentOrNull
        val code = TurnCode.fromModifier(maneuver["modifier"]?.jsonPrimitive?.contentOrNull)
        return when {
            type == "arrive" -> TurnCode.ARRIVE
            type == "depart" || type == "notification" -> null
            type in ROUNDABOUTS -> code ?: TurnCode.STRAIGHT
            code == null || code == TurnCode.STRAIGHT -> null
            (type == "continue" || type == "new name") &&
                (code == TurnCode.SLIGHT_LEFT || code == TurnCode.SLIGHT_RIGHT) -> null
            else -> code
        }
    }

    /** The street a step leads into; at a roundabout, the exit to take first. */
    private fun nameFor(step: JsonObject): String {
        val maneuver = step["maneuver"]?.jsonObject
        val type = maneuver?.get("type")?.jsonPrimitive?.contentOrNull
        if (type !in ROUNDABOUTS) return step.name()
        return Turn.roundaboutName(maneuver?.get("exit")?.jsonPrimitive?.intOrNull ?: 0, step.name())
    }

    private fun JsonObject.name(): String = this["name"]?.jsonPrimitive?.contentOrNull.orEmpty()

    /** Step types that go round a roundabout; "exit" counts the exits from the way in. */
    private val ROUNDABOUTS = setOf("roundabout", "rotary", "roundabout turn")
}
