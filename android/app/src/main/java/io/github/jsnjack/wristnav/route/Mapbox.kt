package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Locale

/**
 * Mapbox Directions, walking profile: 100,000 free requests a month
 * (docs/routing.md). [onRequest] counts requests for the settings screen.
 */
class MapboxRouter(
    private val http: Http,
    private val token: () -> String,
    private val onRequest: () -> Unit = {},
) : Router {
    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?): WalkRoute {
        val key = token().trim()
        if (key.isEmpty()) throw RouteException(RouteException.Reason.NO_KEY, "no Mapbox token")
        onRequest()
        val response = try {
            http.get(MapboxDirections.url(from, to, bearing, key))
        } catch (e: IOException) {
            throw RouteException(RouteException.Reason.NETWORK, "Mapbox unreachable", e)
        }
        failureFor(response.code, "Mapbox")?.let { throw it }
        return MapboxDirections.parse(response.body)
    }
}

object MapboxDirections {
    private const val BASE = "https://api.mapbox.com/directions/v5/mapbox/walking/"

    /** Only bearings within this many degrees of the walker's heading count. */
    private const val BEARING_RANGE = 60

    fun url(from: LatLon, to: LatLon, bearing: Int?, token: String): String {
        val coordinates = "%.6f,%.6f;%.6f,%.6f".format(Locale.ROOT, from.lon, from.lat, to.lon, to.lat)
        val bearings = if (bearing != null) "&bearings=${Math.floorMod(bearing, 360)},$BEARING_RANGE;" else ""
        return BASE + coordinates +
            "?alternatives=false&geometries=polyline6&overview=false&steps=true&language=en" +
            bearings + "&access_token=" + token
    }

    /**
     * Parses a Directions response. The route's points are the steps'
     * geometries joined end to end, so every maneuver falls exactly on a point.
     */
    fun parse(body: String): WalkRoute {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: IllegalArgumentException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "Mapbox sent no JSON", e)
        }
        val code = root["code"]?.jsonPrimitive?.contentOrNull
        if (code != "Ok") {
            val reason = if (code == "NoRoute" || code == "NoSegment" || code == "InvalidInput") {
                RouteException.Reason.NO_ROUTE
            } else {
                RouteException.Reason.SERVICE_DOWN
            }
            throw RouteException(reason, "Mapbox answered $code")
        }
        try {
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
                    turnFor(step)?.let { turns.add(Turn(index, it, step.name())) }
                }
            }
            if (points.size < 2) throw RouteException(RouteException.Reason.NO_ROUTE, "Mapbox route has no line")
            return WalkRoute(
                points = points,
                turns = WalkRoute.withArrival(points, turns),
                distanceMetres = route["distance"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                durationSeconds = route["duration"]!!.jsonPrimitive.doubleOrNull ?: 0.0,
                provider = Provider.MAPBOX,
            )
        } catch (e: RuntimeException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "unexpected Mapbox response", e)
        }
    }

    /**
     * The turn a step starts with, or null when the walker just carries on:
     * the departure, straight on, and bends where the street only changes name.
     */
    private fun turnFor(step: JsonObject): TurnCode? {
        val maneuver = step["maneuver"]?.jsonObject ?: return null
        val type = maneuver["type"]?.jsonPrimitive?.contentOrNull
        val code = TurnCode.fromModifier(maneuver["modifier"]?.jsonPrimitive?.contentOrNull)
        return when {
            type == "arrive" -> TurnCode.ARRIVE
            type == "depart" || type == "notification" -> null
            code == null || code == TurnCode.STRAIGHT -> null
            (type == "continue" || type == "new name") &&
                (code == TurnCode.SLIGHT_LEFT || code == TurnCode.SLIGHT_RIGHT) -> null
            else -> code
        }
    }

    private fun JsonObject.name(): String = this["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
}
