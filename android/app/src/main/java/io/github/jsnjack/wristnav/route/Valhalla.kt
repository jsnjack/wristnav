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
import java.net.URLEncoder
import java.util.Locale

/**
 * Walking and cycling routes from the public Valhalla server that FOSSGIS runs for
 * openstreetmap.org (docs/routing.md). Free and without a key; its usage
 * policy asks for light use and an identifying User-Agent.
 */
class ValhallaRouter(private val http: Http) : Router {
    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
        val response = try {
            http.get(Valhalla.url(from, to, bearing, mode))
        } catch (e: IOException) {
            throw RouteException(RouteException.Reason.NETWORK, "Valhalla unreachable", e)
        }
        if (response.code in 400..499 && response.code != 429) throw Valhalla.failure(response.body)
        failureFor(response.code, "Valhalla")?.let { throw it }
        return Valhalla.parse(response.body)
    }
}

object Valhalla {
    private const val BASE = "https://valhalla1.openstreetmap.de/route?json="

    /** Only roads within this many degrees of the walker's heading count for the start. */
    private const val HEADING_TOLERANCE = 60

    /** Valhalla's error codes for "too far" and for "no way there" (its docs, "HTTP status codes"). */
    private const val TOO_FAR = 154
    private val NO_ROUTE = setOf(170, 171, 442, 443)

    /** Maneuver types for entering a roundabout (with `roundabout_exit_count`) and leaving it. */
    private const val ROUNDABOUT_ENTER = 26
    private const val ROUNDABOUT_EXIT = 27

    fun url(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode = TravelMode.WALK): String {
        val heading = if (bearing != null) ""","heading":${Math.floorMod(bearing, 360)},"heading_tolerance":$HEADING_TOLERANCE""" else ""
        val costing = when (mode) {
            TravelMode.WALK, TravelMode.TRANSIT -> """"costing":"pedestrian""""
            // A city bike at its rider's speed; Valhalla's "City" type keeps to paved ways.
            TravelMode.CYCLE -> """"costing":"bicycle","costing_options":{"bicycle":{"bicycle_type":"City","cycling_speed":25}}"""
        }
        val json = String.format(
            Locale.ROOT,
            """{"locations":[{"lat":%.6f,"lon":%.6f%s},{"lat":%.6f,"lon":%.6f}],%s,""" +
                """"directions_options":{"units":"kilometers","language":"en-US"}}""",
            from.lat, from.lon, heading, to.lat, to.lon, costing,
        )
        return BASE + URLEncoder.encode(json, "UTF-8")
    }

    /** The failure a 4xx answer describes in its error_code. */
    fun failure(body: String): RouteException {
        val code = try {
            Json.parseToJsonElement(body).jsonObject["error_code"]?.jsonPrimitive?.intOrNull
        } catch (e: IllegalArgumentException) {
            null
        }
        return when (code) {
            TOO_FAR -> RouteException(RouteException.Reason.TOO_FAR, "Valhalla: too far")
            in NO_ROUTE -> RouteException(RouteException.Reason.NO_ROUTE, "Valhalla found no way ($code)")
            else -> RouteException(RouteException.Reason.SERVICE_DOWN, "Valhalla refused the request ($code)")
        }
    }

    /**
     * Parses a route. Its maneuvers point into the leg's shape by index, so
     * every turn falls exactly on a route point.
     */
    fun parse(body: String): WalkRoute {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: IllegalArgumentException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "Valhalla sent no JSON", e)
        }
        try {
            val trip = root["trip"]!!.jsonObject
            val points = ArrayList<LatLon>()
            val turns = ArrayList<Turn>()
            for (legElement in trip["legs"]!!.jsonArray) {
                val leg = legElement.jsonObject
                val shape = Polyline.decode(leg["shape"]!!.jsonPrimitive.content, 6)
                // Shape index -> route index, without repeated points.
                val index = IntArray(shape.size)
                for ((i, point) in shape.withIndex()) {
                    if (points.isEmpty() || points.last() != point) points.add(point)
                    index[i] = points.size - 1
                }
                val maneuvers = leg["maneuvers"]!!.jsonArray.map { it.jsonObject }
                for ((i, maneuver) in maneuvers.withIndex()) {
                    val next = maneuvers.getOrNull(i + 1)
                    val code = turnFor(maneuver, next) ?: continue
                    val at = maneuver.int("begin_shape_index").coerceIn(0, shape.size - 1)
                    if (maneuver.int("type") == ROUNDABOUT_ENTER) {
                        // The way out names the street; the way in names the roundabout.
                        val out = next?.takeIf { it.int("type") == ROUNDABOUT_EXIT }?.streetName().orEmpty()
                        val ring = Roundabout(maxOf(0, maneuver.int("roundabout_exit_count")), clockwise(maneuver))
                        turns.add(Turn(index[at], code, Turn.roundaboutName(ring.exit, out), ring))
                    } else {
                        turns.add(Turn(index[at], code, maneuver.streetName()))
                    }
                }
            }
            if (points.size < 2) throw RouteException(RouteException.Reason.NO_ROUTE, "Valhalla route has no line")
            val summary = trip["summary"]!!.jsonObject
            return WalkRoute(
                points = points,
                turns = WalkRoute.withArrival(points, Turns.tidy(points, turns)),
                distanceMetres = (summary["length"]!!.jsonPrimitive.doubleOrNull ?: 0.0) * 1000.0,
                durationSeconds = summary["time"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                provider = Provider.VALHALLA,
            )
        } catch (e: RuntimeException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "unexpected Valhalla response", e)
        }
    }

    /**
     * The turn a maneuver asks for, or null when the walker carries on: the
     * start, "continue", "keep straight", lifts and stairs. A roundabout is one
     * turn, from the heading into it to the heading out of its exit, and
     * STRAIGHT when the two are in line.
     */
    private fun turnFor(maneuver: JsonObject, next: JsonObject?): TurnCode? = when (maneuver.int("type")) {
        4, 5, 6 -> TurnCode.ARRIVE
        9 -> TurnCode.SLIGHT_RIGHT
        10 -> TurnCode.RIGHT
        11 -> TurnCode.SHARP_RIGHT
        12, 13 -> TurnCode.U_TURN
        14 -> TurnCode.SHARP_LEFT
        15 -> TurnCode.LEFT
        16 -> TurnCode.SLIGHT_LEFT
        18, 20, 23, 37 -> TurnCode.SLIGHT_RIGHT
        19, 21, 24, 38 -> TurnCode.SLIGHT_LEFT
        ROUNDABOUT_ENTER -> {
            val into = maneuver.double("bearing_before")
            val out = next?.takeIf { it.int("type") == ROUNDABOUT_EXIT }?.double("bearing_after")
            TurnCode.atRoundabout(if (into != null && out != null) out - into else null)
        }
        else -> null
    }

    /**
     * Valhalla does not say which way traffic goes round, but the turn onto
     * the ring does: right where traffic keeps right (+52° and +68° on the
     * Münster fixtures), left where it keeps left.
     */
    private fun clockwise(enter: JsonObject): Boolean {
        val into = enter.double("bearing_before") ?: return false
        val onto = enter.double("bearing_after") ?: return false
        return ((onto - into) % 360 + 540) % 360 - 180 < -CLOCKWISE_DEGREES
    }

    /** A turn onto a ring farther left than this means traffic goes round clockwise. */
    private const val CLOCKWISE_DEGREES = 20.0

    private fun JsonObject.int(key: String): Int = this[key]?.jsonPrimitive?.intOrNull ?: -1

    private fun JsonObject.double(key: String): Double? = this[key]?.jsonPrimitive?.doubleOrNull

    private fun JsonObject.streetName(): String =
        this["street_names"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
}
