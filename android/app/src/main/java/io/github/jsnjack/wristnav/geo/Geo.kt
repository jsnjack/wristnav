package io.github.jsnjack.wristnav.geo

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** A position in degrees (WGS 84). */
data class LatLon(val lat: Double, val lon: Double) {
    val isValid: Boolean
        get() = lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0
}

/** A point on a [Grid], in metres east (x) and north (y) of its origin. */
data class Point(val x: Double, val y: Double)

/**
 * The flat metre grid shared with the watch (docs/protocol.md). The formula
 * must match Geo.Projection in watch/source/Geo.mc, or the route and streets
 * land in the wrong place on the watch.
 */
class Grid(val origin: LatLon) {
    private val kx = METRES_PER_DEGREE * cos(Math.toRadians(origin.lat))

    fun toPoint(p: LatLon) = Point((p.lon - origin.lon) * kx, (p.lat - origin.lat) * METRES_PER_DEGREE)

    fun toLatLon(p: Point) = LatLon(origin.lat + p.y / METRES_PER_DEGREE, origin.lon + p.x / kx)

    companion object {
        /** Metres per degree of latitude on a sphere of radius 6,371,008.8 m. */
        const val METRES_PER_DEGREE = 111195.08
    }
}

object Geometry {
    private const val EARTH_RADIUS = 6_371_008.8

    fun distance(a: Point, b: Point): Double = hypot(b.x - a.x, b.y - a.y)

    /** Great-circle distance in metres. */
    fun metres(a: LatLon, b: LatLon): Double {
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    fun distanceToSegment(p: Point, a: Point, b: Point): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        val t = if (len2 > 0) (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0.0, 1.0) else 0.0
        return hypot(a.x + t * dx - p.x, a.y + t * dy - p.y)
    }

    fun distanceToLine(p: Point, line: List<Point>): Double {
        if (line.size == 1) return distance(p, line[0])
        var best = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            best = minOf(best, distanceToSegment(p, line[i], line[i + 1]))
        }
        return best
    }

    fun length(line: List<Point>): Double = line.zipWithNext { a, b -> distance(a, b) }.sum()
}

/** Google's encoded polyline format, used by Mapbox (precision 6) and OpenRouteService (5). */
object Polyline {
    fun decode(encoded: String, precision: Int): List<LatLon> {
        val factor = Math.pow(10.0, precision.toDouble())
        val points = ArrayList<LatLon>()
        var index = 0
        var lat = 0L
        var lon = 0L
        fun next(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                require(index < encoded.length) { "polyline ends inside a number" }
                val b = encoded[index++].code - 63
                require(b in 0..63) { "polyline has an invalid character" }
                result = result or ((b and 0x1f).toLong() shl shift)
                shift += 5
                if (b < 0x20) break
            }
            return if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        }
        while (index < encoded.length) {
            lat += next()
            lon += next()
            points.add(LatLon(lat / factor, lon / factor))
        }
        return points
    }

    fun encode(points: List<LatLon>, precision: Int): String {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = StringBuilder()
        var lastLat = 0L
        var lastLon = 0L
        fun put(value: Long) {
            var v = if (value < 0) (value shl 1).inv() else value shl 1
            while (v >= 0x20) {
                out.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
                v = v shr 5
            }
            out.append((v.toInt() + 63).toChar())
        }
        for (p in points) {
            val lat = Math.round(p.lat * factor)
            val lon = Math.round(p.lon * factor)
            put(lat - lastLat)
            put(lon - lastLon)
            lastLat = lat
            lastLon = lon
        }
        return out.toString()
    }
}

/** Douglas–Peucker line simplification. */
object Simplify {
    /**
     * Returns the sorted indices of the points to keep: both ends, every index
     * in [keep], and every point farther than [tolerance] metres from the
     * simplified line.
     */
    fun indices(points: List<Point>, tolerance: Double, keep: Set<Int> = emptySet()): List<Int> {
        if (points.size <= 2) return points.indices.toList()
        val marked = BooleanArray(points.size)
        marked[0] = true
        marked[points.size - 1] = true
        for (i in keep) if (i in points.indices) marked[i] = true
        val anchors = marked.indices.filter { marked[it] }
        val stack = ArrayDeque<Pair<Int, Int>>()
        anchors.zipWithNext().forEach { stack.addLast(it) }
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            var farthest = -1
            var farthestDistance = tolerance
            for (i in start + 1 until end) {
                val d = Geometry.distanceToSegment(points[i], points[start], points[end])
                if (d > farthestDistance) {
                    farthest = i
                    farthestDistance = d
                }
            }
            if (farthest >= 0) {
                marked[farthest] = true
                stack.addLast(start to farthest)
                stack.addLast(farthest to end)
            }
        }
        return marked.indices.filter { marked[it] }
    }
}
