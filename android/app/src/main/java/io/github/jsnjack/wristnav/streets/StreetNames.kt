package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Names the turns a router left unnamed, BRouter's all of them, from the
 * street names in the tiles (docs/routing.md). The street a turn leads into
 * is the named line that runs along the route after the turn: within
 * [MAX_OFFSET_METRES] of the route 15 m and 35 m on, and within
 * [MAX_DEGREES] of its direction there. Requiring both keeps the name of a
 * crossing street, or of one beside the route, off the turn.
 */
object StreetNames {
    private const val NEAR_METRES = 15.0
    private const val FAR_METRES = 35.0
    private const val MAX_OFFSET_METRES = 12.0
    private const val MAX_DEGREES = 30.0

    /** A named line on the walk's grid, with its bounding box. */
    class Line(val name: String, val points: List<Point>) {
        val left = points.minOf { it.x }
        val right = points.maxOf { it.x }
        val bottom = points.minOf { it.y }
        val top = points.maxOf { it.y }

        fun mayReach(p: Point, metres: Double) =
            p.x >= left - metres && p.x <= right + metres && p.y >= bottom - metres && p.y <= top + metres
    }

    fun onGrid(lines: List<NamedLine>, grid: Grid): List<Line> =
        lines.filter { it.points.size >= 2 }.map { line -> Line(line.name, line.points.map(grid::toPoint)) }

    /**
     * [turns] with a name for each that had none, and the street after the
     * exit for a roundabout that had only its exit number.
     */
    fun name(route: List<Point>, turns: List<Turn>, lines: List<Line>): List<Turn> = turns.map { turn ->
        val ring = turn.roundabout
        val unnamed = turn.name.isBlank() || (ring != null && turn.name == Turn.roundaboutName(ring.exit, ""))
        if (turn.code == TurnCode.ARRIVE || !unnamed) return@map turn
        val street = streetAfter(route, turn.index, lines) ?: return@map turn
        turn.copy(name = if (ring != null) Turn.roundaboutName(ring.exit, street) else street)
    }

    private fun streetAfter(route: List<Point>, index: Int, lines: List<Line>): String? {
        val near = along(route, index, NEAR_METRES) ?: return null
        val far = along(route, index, FAR_METRES) ?: route.last().takeIf { Geometry.distance(near, it) >= 5.0 } ?: return null
        val heading = degrees(near, far)
        var best: String? = null
        var bestScore = Double.MAX_VALUE
        for (line in lines) {
            if (!line.mayReach(near, MAX_OFFSET_METRES) || !line.mayReach(far, MAX_OFFSET_METRES)) continue
            val (offset, segment) = nearestSegment(near, line.points)
            if (offset > MAX_OFFSET_METRES) continue
            val farOffset = Geometry.distanceToLine(far, line.points)
            if (farOffset > MAX_OFFSET_METRES) continue
            // A line has no direction: it may run either way along the route.
            val turn = abs(((degrees(line.points[segment], line.points[segment + 1]) - heading) % 180.0 + 270.0) % 180.0 - 90.0)
            if (turn > MAX_DEGREES) continue
            if (offset + farOffset < bestScore) {
                bestScore = offset + farOffset
                best = line.name
            }
        }
        return best
    }

    /** The point [metres] along the route after point [index], or null past its end. */
    private fun along(route: List<Point>, index: Int, metres: Double): Point? {
        var left = metres
        for (i in index until route.size - 1) {
            val a = route[i]
            val b = route[i + 1]
            val length = Geometry.distance(a, b)
            if (length >= left && length > 0) return Point(a.x + (b.x - a.x) * left / length, a.y + (b.y - a.y) * left / length)
            left -= length
        }
        return null
    }

    private fun nearestSegment(p: Point, line: List<Point>): Pair<Double, Int> {
        var best = Double.MAX_VALUE
        var at = 0
        for (i in 0 until line.size - 1) {
            val d = Geometry.distanceToSegment(p, line[i], line[i + 1])
            if (d < best) {
                best = d
                at = i
            }
        }
        return best to at
    }

    /** Compass degrees from [a] to [b]. */
    private fun degrees(a: Point, b: Point) = Math.toDegrees(atan2(b.x - a.x, b.y - a.y))
}
