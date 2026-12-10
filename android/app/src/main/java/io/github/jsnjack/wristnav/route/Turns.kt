package io.github.jsnjack.wristnav.route

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import kotlin.math.abs
import kotlin.math.atan2

/**
 * Tidies a router's turns, so the watch buzzes only where the walker has
 * something to do (docs/routing.md, "Turns the watch announces"). Every
 * router names turns the route itself hardly shows: OSRM and Valhalla give
 * a crossing offset by a few metres as "left, then right 5 m later", and
 * all three give "slight" turns where the route runs straight on.
 */
object Turns {
    /** Turns closer than this are one turn, measured across both. */
    const val MERGE_METRES = 10.0

    /**
     * A turn where the route bends less than this is dropped: the walker
     * goes on straight. Below TurnCode.fromAngle's 25°, because a router
     * also names a fork that bends a little.
     */
    const val STRAIGHT_DEGREES = 15.0

    /** The bend is measured between points this far before and after the turn. */
    private const val WINDOW_METRES = 20.0

    /** Closer than this to the route's ends, a bend cannot be measured and the turn stays. */
    private const val MIN_ARM_METRES = 5.0

    /**
     * The [turns] along [points] that the walker acts on, in order. A
     * roundabout or U-turn always stays, and so does the arrival. Two turns
     * closer than [MERGE_METRES] become one at the first, from the bend
     * across both, named after the street the second leads into; a turn,
     * merged or not, that bends less than [STRAIGHT_DEGREES] goes.
     */
    fun tidy(points: List<LatLon>, turns: List<Turn>): List<Turn> {
        if (points.size < 2 || turns.isEmpty()) return turns
        val grid = Grid(points.first())
        val xy = points.map(grid::toPoint)
        val cum = DoubleArray(xy.size)
        for (i in 1 until xy.size) cum[i] = cum[i - 1] + Geometry.distance(xy[i - 1], xy[i])

        // Each kept turn, with the point where its bend ends (the second of a merged pair).
        val kept = ArrayList<Pair<Turn, Int>>()
        for (turn in turns.sortedBy { it.index }) {
            val last = kept.lastOrNull()
            if (last != null && turn.code != TurnCode.ARRIVE && last.first.code != TurnCode.ARRIVE &&
                cum[turn.index] - cum[last.first.index] < MERGE_METRES
            ) {
                kept.removeAt(kept.size - 1)
                val first = last.first
                val merged = when {
                    // A jog next to a roundabout is still the roundabout.
                    first.roundabout != null -> first
                    turn.roundabout != null -> turn.copy(index = first.index)
                    else -> {
                        val angle = bend(xy, cum, first.index, turn.index)
                        val code = if (angle == null) first.code else codeFor(angle)
                        code?.let { Turn(first.index, it, turn.name.ifEmpty { first.name }) }
                    }
                }
                merged?.let { kept.add(it to turn.index) }
                continue
            }
            kept.add(turn to turn.index)
        }
        return kept.filter { (turn, end) -> !goesStraight(turn, end, xy, cum) }.map { it.first }
    }

    private fun goesStraight(turn: Turn, end: Int, xy: List<Point>, cum: DoubleArray): Boolean {
        if (turn.code == TurnCode.ARRIVE || turn.code == TurnCode.U_TURN || turn.roundabout != null) return false
        val angle = bend(xy, cum, turn.index, end) ?: return false
        return abs(angle) < STRAIGHT_DEGREES
    }

    /** The code for a bend of [angle] degrees that is no longer straight: at least slight. */
    private fun codeFor(angle: Double): TurnCode? = when {
        abs(angle) < STRAIGHT_DEGREES -> null
        else -> TurnCode.fromAngle(angle) ?: if (angle > 0) TurnCode.SLIGHT_RIGHT else TurnCode.SLIGHT_LEFT
    }

    /**
     * How far the route turns from [WINDOW_METRES] before point [from] to
     * [WINDOW_METRES] after point [to], in degrees, positive to the right;
     * null near the route's ends, where an arm is too short to measure.
     */
    private fun bend(xy: List<Point>, cum: DoubleArray, from: Int, to: Int): Double? {
        val before = pointAt(xy, cum, cum[from] - WINDOW_METRES)
        val after = pointAt(xy, cum, cum[to] + WINDOW_METRES)
        if (Geometry.distance(before, xy[from]) < MIN_ARM_METRES || Geometry.distance(xy[to], after) < MIN_ARM_METRES) return null
        val d = bearing(xy[to], after) - bearing(before, xy[from])
        return ((d % 360.0) + 540.0) % 360.0 - 180.0
    }

    private fun bearing(a: Point, b: Point): Double = Math.toDegrees(atan2(b.x - a.x, b.y - a.y))

    /** The point [metres] along the line, held to its ends. */
    private fun pointAt(points: List<Point>, cum: DoubleArray, metres: Double): Point {
        if (metres <= 0.0) return points.first()
        if (metres >= cum.last()) return points.last()
        var lo = 0
        var hi = points.size - 1
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (cum[mid] <= metres) lo = mid else hi = mid
        }
        val length = cum[hi] - cum[lo]
        val t = if (length > 0) (metres - cum[lo]) / length else 0.0
        val a = points[lo]
        val b = points[hi]
        return Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    }
}
