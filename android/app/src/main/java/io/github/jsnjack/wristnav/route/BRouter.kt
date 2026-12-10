package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
 * Walking and cycling routes from the public BRouter server (brouter.de),
 * run by BRouter's author and used by wahoo-share (docs/routing.md). Free
 * and without a key.
 */
class BRouterRouter(private val http: Http) : Router {
    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
        // BRouter has no limit of its own and takes seconds for a long route.
        if (Geometry.metres(from, to) > BRouter.MAX_METRES) {
            throw RouteException(RouteException.Reason.TOO_FAR, "BRouter: more than 100 km away")
        }
        val response = try {
            http.get(BRouter.url(from, to, bearing, mode))
        } catch (e: IOException) {
            throw RouteException(RouteException.Reason.NETWORK, "BRouter unreachable", e)
        }
        if (response.code in 400..499 && response.code != 429) throw BRouter.failure(response.body)
        failureFor(response.code, "BRouter")?.let { throw it }
        return BRouter.parse(response.body)
    }
}

object BRouter {
    private const val BASE = "https://brouter.de/brouter"

    /** BRouter's walking profile; "hiking-beta" gives no turn instructions. */
    const val PROFILE = "hiking-mountain"

    /** Its touring-bike profile: cycleways and quiet streets, paved or good tracks; right for a city bike. */
    const val BIKE_PROFILE = "trekking"

    /** The same limit as Valhalla's: farther places fail without a request. */
    const val MAX_METRES = 100_000.0

    /** Turns closer together than this become one, or none when they cancel out (a jog across a square). */
    const val MERGE_METRES = 10.0

    /** Its answers to a place with no path near it, or no path between the two. */
    private val NO_ROUTE = listOf("not mapped", "no track found", "island", "datafile")

    fun url(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode = TravelMode.WALK): String {
        // %7C is "|", which BRouter puts between positions.
        val positions = String.format(Locale.ROOT, "%.6f,%.6f%%7C%.6f,%.6f", from.lon, from.lat, to.lon, to.lat)
        // "direction" is a preference for the start; "heading" would force it.
        val direction = if (bearing != null) "&direction=${Math.floorMod(bearing, 360)}" else ""
        val profile = if (mode == TravelMode.CYCLE) BIKE_PROFILE else PROFILE
        return "$BASE?lonlats=$positions&profile=$profile&alternativeidx=0&format=geojson&timode=2$direction"
    }

    /** The failure a 4xx answer describes in its plain-text message. */
    fun failure(body: String): RouteException {
        val text = body.trim().take(120)
        return if (NO_ROUTE.any { text.contains(it, ignoreCase = true) }) {
            RouteException(RouteException.Reason.NO_ROUTE, "BRouter found no way: $text")
        } else {
            RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter refused the request: $text")
        }
    }

    /**
     * Parses a GeoJSON route. Each voice hint names the index of its route
     * point, so every turn falls exactly on a route point. BRouter has no
     * street names.
     */
    fun parse(body: String): WalkRoute {
        val feature = try {
            Json.parseToJsonElement(body).jsonObject["features"]?.jsonArray?.firstOrNull()?.jsonObject
        } catch (e: IllegalArgumentException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter sent no JSON", e)
        } ?: throw RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter sent no route")
        val coordinates = (feature["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray
            ?: throw RouteException(RouteException.Reason.SERVICE_DOWN, "BRouter sent no line")
        val properties = feature["properties"] as? JsonObject ?: JsonObject(emptyMap())

        // Repeated points are dropped; [index] maps BRouter's point numbers to ours.
        val points = ArrayList<LatLon>()
        val index = IntArray(coordinates.size)
        coordinates.forEachIndexed { i, element ->
            val pair = element as? JsonArray
            val lon = pair?.getOrNull(0)?.jsonPrimitive?.doubleOrNull
            val lat = pair?.getOrNull(1)?.jsonPrimitive?.doubleOrNull
            if (lon != null && lat != null && LatLon(lat, lon) != points.lastOrNull()) points.add(LatLon(lat, lon))
            index[i] = maxOf(0, points.size - 1)
        }
        if (points.size < 2) throw RouteException(RouteException.Reason.NO_ROUTE, "BRouter route has no line")

        val along = DoubleArray(points.size)
        for (i in 1 until points.size) along[i] = along[i - 1] + Geometry.metres(points[i - 1], points[i])

        val kept = ArrayList<Hint>()
        for (raw in (properties["voicehints"] as? JsonArray).orEmpty()) {
            val hint = raw as? JsonArray ?: continue
            val at = hint.getOrNull(0)?.jsonPrimitive?.intOrNull?.takeIf { it in index.indices } ?: continue
            val command = hint.getOrNull(1)?.jsonPrimitive?.intOrNull ?: continue
            val angle = hint.getOrNull(4)?.jsonPrimitive?.doubleOrNull ?: 0.0
            val code = turnFor(command, angle) ?: continue
            val exit = hint.getOrNull(2)?.jsonPrimitive?.intOrNull ?: 0
            val ring = when (command) {
                ROUNDABOUT -> Roundabout(exit)
                ROUNDABOUT_LEFT -> Roundabout(exit, clockwise = true)
                else -> null
            }
            val next = Hint(index[at], code, angle, ring)
            val last = kept.lastOrNull()
            if (last != null && along[next.index] - along[last.index] < MERGE_METRES) {
                kept.removeAt(kept.size - 1)
                val sum = last.angle + next.angle
                // A jog next to a roundabout is still the roundabout.
                val ring = last.ring ?: next.ring
                val merged = if (ring != null) TurnCode.atRoundabout(sum) else TurnCode.fromAngle(sum)
                merged?.let { kept.add(Hint(last.index, it, sum, ring)) }
            } else {
                kept.add(next)
            }
        }
        val turns = kept.filter { it.index in 1 until points.size - 1 }.map { hint ->
            Turn(hint.index, hint.code, hint.ring?.let { Turn.roundaboutName(it.exit, "") }.orEmpty(), hint.ring)
        }
        return WalkRoute(
            points = points,
            turns = WalkRoute.withArrival(points, Turns.tidy(points, turns)),
            distanceMetres = number(properties["track-length"]) ?: along.last(),
            durationSeconds = number(properties["total-time"]) ?: (along.last() / WALKING_SPEED),
            provider = Provider.BROUTER,
        )
    }

    /** BRouter's command numbers (btools.router.VoiceHint) as watch turns; null for no turn. */
    fun turnFor(command: Int, angle: Double): TurnCode? = when (command) {
        2 -> TurnCode.LEFT
        3 -> TurnCode.SLIGHT_LEFT
        4 -> TurnCode.SHARP_LEFT
        5 -> TurnCode.RIGHT
        6 -> TurnCode.SLIGHT_RIGHT
        7 -> TurnCode.SHARP_RIGHT
        // Keep left or right at a fork, and exits.
        8, 17 -> TurnCode.SLIGHT_LEFT
        9, 18 -> TurnCode.SLIGHT_RIGHT
        10, 11, 15 -> TurnCode.U_TURN
        // Roundabouts: the angle from the way in to the way out.
        ROUNDABOUT, ROUNDABOUT_LEFT -> TurnCode.atRoundabout(angle)
        // Continue, off route, beeline.
        else -> null
    }

    /** BRouter writes its totals as strings. */
    private fun number(element: kotlinx.serialization.json.JsonElement?): Double? =
        element?.jsonPrimitive?.contentOrNull?.toDoubleOrNull()

    /** [ring] is set for a roundabout turn, null for any other. */
    private class Hint(val index: Int, val code: TurnCode, val angle: Double, val ring: Roundabout?)

    /** BRouter's roundabout commands: RNDB, and RNLB where traffic keeps left. */
    private const val ROUNDABOUT = 13
    private const val ROUNDABOUT_LEFT = 14

    /** 5 km/h, for an answer without a total time. */
    private const val WALKING_SPEED = 5.0 / 3.6
}
