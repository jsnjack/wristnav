package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.util.Locale

/**
 * OpenRouteService foot-walking, the automatic fallback: 2,000 free requests
 * a day (docs/routing.md). It ignores the walker's heading.
 */
class OpenRouteServiceRouter(private val http: Http, private val key: () -> String) : Router {
    override suspend fun route(from: LatLon, to: LatLon, bearing: Int?): WalkRoute {
        val apiKey = key().trim()
        if (apiKey.isEmpty()) throw RouteException(RouteException.Reason.NO_KEY, "no OpenRouteService key")
        val response = try {
            http.post(
                OpenRouteService.URL,
                OpenRouteService.body(from, to),
                "application/json",
                mapOf("Authorization" to apiKey, "Accept" to "application/json"),
            )
        } catch (e: IOException) {
            throw RouteException(RouteException.Reason.NETWORK, "OpenRouteService unreachable", e)
        }
        failureFor(response.code, "OpenRouteService")?.let { throw it }
        if (response.code !in 200..299) {
            throw RouteException(RouteException.Reason.NO_ROUTE, "OpenRouteService answered ${response.code}")
        }
        return OpenRouteService.parse(response.body)
    }
}

object OpenRouteService {
    const val URL = "https://api.openrouteservice.org/v2/directions/foot-walking"

    fun body(from: LatLon, to: LatLon): String =
        """{"coordinates":[[%.6f,%.6f],[%.6f,%.6f]],"instructions":true,"language":"en","units":"m"}"""
            .format(Locale.ROOT, from.lon, from.lat, to.lon, to.lat)

    /** Step types: docs at giscience.github.io/openrouteservice, "Instruction Types". */
    private fun codeFor(type: Int): TurnCode? = when (type) {
        0 -> TurnCode.LEFT
        1 -> TurnCode.RIGHT
        2 -> TurnCode.SHARP_LEFT
        3 -> TurnCode.SHARP_RIGHT
        4, 12 -> TurnCode.SLIGHT_LEFT
        5, 13 -> TurnCode.SLIGHT_RIGHT
        9 -> TurnCode.U_TURN
        10 -> TurnCode.ARRIVE
        else -> null
    }

    fun parse(body: String): WalkRoute {
        try {
            val route = Json.parseToJsonElement(body).jsonObject["routes"]!!.jsonArray.first().jsonObject
            val points = Polyline.decode(route["geometry"]!!.jsonPrimitive.content, 5)
            if (points.size < 2) throw RouteException(RouteException.Reason.NO_ROUTE, "OpenRouteService route has no line")
            val turns = ArrayList<Turn>()
            for (segment in route["segments"]!!.jsonArray) {
                for (stepElement in segment.jsonObject["steps"]!!.jsonArray) {
                    val step = stepElement.jsonObject
                    val code = codeFor(step["type"]?.jsonPrimitive?.intOrNull ?: -1) ?: continue
                    val index = step["way_points"]!!.jsonArray.first().jsonPrimitive.intOrNull ?: continue
                    val name = step["name"]?.jsonPrimitive?.contentOrNull.orEmpty().takeIf { it != "-" }.orEmpty()
                    turns.add(Turn(index.coerceIn(0, points.size - 1), code, name))
                }
            }
            val summary = route["summary"]?.jsonObject
            return WalkRoute(
                points = points,
                turns = WalkRoute.withArrival(points, turns),
                distanceMetres = summary?.get("distance")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                durationSeconds = summary?.get("duration")?.jsonPrimitive?.doubleOrNull ?: 0.0,
                provider = Provider.OPENROUTESERVICE,
            )
        } catch (e: RuntimeException) {
            throw RouteException(RouteException.Reason.SERVICE_DOWN, "unexpected OpenRouteService response", e)
        }
    }
}
