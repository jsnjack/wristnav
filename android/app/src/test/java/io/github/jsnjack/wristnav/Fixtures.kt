package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute

object Fixtures {
    val ORIGIN = LatLon(52.3676, 4.9041)
    val GRID = Grid(ORIGIN)

    /** Grid metres to degrees around [ORIGIN]. */
    fun at(x: Double, y: Double): LatLon = GRID.toLatLon(Point(x, y))

    /** North [north] m, then east [east] m, with a right turn at the corner. */
    fun lRoute(north: Double = 200.0, east: Double = 200.0, provider: Provider = Provider.VALHALLA): WalkRoute {
        val points = listOf(at(0.0, 0.0), at(0.0, north), at(east, north))
        return WalkRoute(
            points,
            listOf(Turn(1, TurnCode.RIGHT, "Lindenstraat"), Turn(2, TurnCode.ARRIVE, "")),
            north + east,
            (north + east) / (5 / 3.6),
            provider,
        )
    }

    fun osrmStep(type: String, modifier: String?, name: String, points: List<LatLon>, exit: Int? = null): String {
        val mod = if (modifier != null) ""","modifier":"$modifier"""" else ""
        val exitNumber = if (exit != null) ""","exit":$exit""" else ""
        val geometry = Polyline.encode(points, 6).replace("\\", "\\\\")
        return """{"geometry":"$geometry","name":"$name","maneuver":{"type":"$type"$mod$exitNumber}}"""
    }

    fun osrmResponse(steps: List<String>, distance: Double = 500.0, duration: Double = 360.0): String =
        """{"code":"Ok","routes":[{"distance":$distance,"duration":$duration,"legs":[{"steps":[${steps.joinToString(",")}]}]}]}"""
}

/** Answers requests from a list of canned responses and records them. */
class FakeHttp(vararg responses: HttpResponse) : Http {
    private val queue = ArrayDeque(responses.toList())
    val requests = ArrayList<String>()
    val bodies = ArrayList<String>()
    val headers = ArrayList<Map<String, String>>()
    var failWith: java.io.IOException? = null

    /** The URLs asked for with the disk cache allowed. */
    val cached = ArrayList<String>()

    override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse {
        requests.add(url)
        if (cache) cached.add(url)
        this.headers.add(headers)
        failWith?.let { throw it }
        return queue.removeFirst()
    }

    override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse {
        requests.add(url)
        bodies.add(body)
        this.headers.add(headers)
        failWith?.let { throw it }
        return queue.removeFirst()
    }

    /** Answers binary requests, such as map tiles, by URL. */
    var bytes: (String) -> BytesResponse = { BytesResponse(404, ByteArray(0)) }

    override suspend fun getBytes(url: String, cache: Boolean): BytesResponse {
        requests.add(url)
        if (cache) cached.add(url)
        failWith?.let { throw it }
        return bytes(url)
    }
}
