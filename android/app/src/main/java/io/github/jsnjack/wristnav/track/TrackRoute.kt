package io.github.jsnjack.wristnav.track

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Simplify
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * A track turned into routes to walk (docs/routing.md, "GPX tracks"). A track
 * has no instructions, so its turns come from its bends ([bends]); once the
 * streets around it are in, only the bends at a junction, or where the track
 * leaves or joins the mapped ways, stay turns ([atJunctions]), so a winding
 * path does not buzz at every curve. A walk joins the track at the point
 * [joinIndex] picks, by a lead-in route from a router when it starts away
 * from it ([join]).
 */
object TrackRoute {
    /** The track is thinned to this before anything else: GPS jitter, not shape. */
    const val THIN_METRES = 2.0
    /** Then no two points are farther apart than this, so the walker can join it anywhere. */
    const val STEP_METRES = 10.0
    /** Closer than this to the track, a walk needs no lead-in. */
    const val LEAD_IN_METRES = 25.0

    private const val BEND_SIMPLIFY_METRES = 6.0
    private const val WINDOW_METRES = 20.0
    private const val MERGE_METRES = 25.0
    private const val JUNCTION_METRES = 15.0
    private const val ARM_DEGREES = 30.0
    /** Each metre of track skipped to reach a join point counts as this many metres away. */
    private const val SKIP_WEIGHT = 0.01
    /** A join point where the track runs against the walker's heading counts as this much farther. */
    private const val WRONG_WAY_METRES = 500.0

    /**
     * The track's points thinned to [THIN_METRES], then with points added so
     * none is more than [STEP_METRES] from the next: a walk joins the track
     * at one of its points ([joinIndex]).
     */
    fun prepare(points: List<LatLon>, grid: Grid = Grid(points.first())): List<LatLon> {
        val onGrid = points.map(grid::toPoint)
        val kept = Simplify.indices(onGrid, THIN_METRES)
        val out = ArrayList<LatLon>()
        for ((k, i) in kept.withIndex()) {
            if (k > 0) {
                val a = onGrid[kept[k - 1]]
                val b = onGrid[i]
                val steps = ceil(Geometry.distance(a, b) / STEP_METRES).toInt()
                for (s in 1 until steps) out.add(grid.toLatLon(Point(a.x + (b.x - a.x) * s / steps, a.y + (b.y - a.y) * s / steps)))
            }
            out.add(points[i])
        }
        return out
    }

    /** The turns at the bends of [points], without an arrival; unnamed. */
    fun bends(points: List<Point>): List<Turn> {
        if (points.size < 3) return emptyList()
        val cum = cumulative(points)
        val candidates = ArrayList<Pair<Int, Double>>()
        for (i in Simplify.indices(points, BEND_SIMPLIFY_METRES).drop(1).dropLast(1)) {
            val angle = angleAt(points, cum, i, WINDOW_METRES) ?: continue
            if (TurnCode.fromAngle(angle) != null) candidates.add(i to angle)
        }
        // A curve drawn with several points is one turn: the sharpest of a run.
        val merged = ArrayList<Pair<Int, Double>>()
        for (c in candidates) {
            val last = merged.lastOrNull()
            if (last != null && cum[c.first] - cum[last.first] < MERGE_METRES) {
                if (abs(c.second) > abs(last.second)) merged[merged.size - 1] = c
            } else {
                merged.add(c)
            }
        }
        return merged.map { (i, angle) -> Turn(i, TurnCode.fromAngle(angle)!!, "") }
    }

    /**
     * The [turns] a walker must act on, given the [ways] near the track: at
     * a junction (three or more ways leave a circle of [JUNCTION_METRES]), or
     * where the track comes from or goes off the mapped ways. A bend of one
     * street or path offers no choice and is dropped. Without any ways near
     * a turn, it stays.
     */
    fun atJunctions(points: List<Point>, turns: List<Turn>, ways: List<List<Point>>): List<Turn> {
        if (ways.isEmpty()) return turns
        val cum = cumulative(points)
        val boxes = ways.map(::Box)
        return turns.filter { turn ->
            if (turn.code == TurnCode.ARRIVE || turn.code.isTransit) return@filter true
            val v = points[turn.index]
            val arms = arms(v, ways, boxes)
            if (arms.size >= 3) return@filter true
            val back = pointAt(points, cum, cum[turn.index] - JUNCTION_METRES)
            val ahead = pointAt(points, cum, cum[turn.index] + JUNCTION_METRES)
            val comesAlong = arms.any { near(it, bearing(v, back)) }
            val goesAlong = arms.any { near(it, bearing(v, ahead)) }
            !(comesAlong && goesAlong)
        }
    }

    /**
     * The track point a walker at [p] joins: the nearest from [from] on, but
     * each metre of track it skips counts a little, so a loop that passes the
     * start again is joined at its start, and with a [heading] a point where
     * the track runs the other way counts as far, so an out-and-back track
     * is joined on the leg the walker is on. Never the last point.
     */
    fun joinIndex(points: List<Point>, p: Point, heading: Int?, from: Int = 0): Int {
        val last = points.size - 2
        val start = from.coerceIn(0, maxOf(0, last))
        val cum = cumulative(points)
        var best = start
        var bestScore = Double.MAX_VALUE
        for (i in start..maxOf(start, last)) {
            var score = Geometry.distance(points[i], p) + SKIP_WEIGHT * (cum[i] - cum[start])
            if (heading != null) {
                val ahead = pointAt(points, cum, cum[i] + JUNCTION_METRES)
                if (Geometry.distance(points[i], ahead) > 1.0 && difference(bearing(points[i], ahead), heading.toDouble()) > 90.0) {
                    score += WRONG_WAY_METRES
                }
            }
            if (score < bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    /**
     * The walk: [leadIn] (null when the walker is on the track already), then
     * the [track] from point [index] to its end, with its [turns] (indices
     * into the track) from there on, a turn where the lead-in meets the
     * track, and the arrival. A ride or walk on the track is timed at
     * [speed] in metres per second.
     */
    fun join(track: List<LatLon>, turns: List<Turn>, index: Int, leadIn: WalkRoute?, speed: Double, grid: Grid): WalkRoute {
        val rest = track.subList(index, track.size)
        val head = leadIn?.points.orEmpty().let { lead ->
            if (lead.isNotEmpty() && Geometry.metres(lead.last(), rest.first()) < 2.0) lead.dropLast(1) else lead
        }
        val offset = head.size
        val points = head + rest
        val onGrid = points.map(grid::toPoint)
        val joinTurn = if (offset > 0) {
            angleAt(onGrid, cumulative(onGrid), offset, WINDOW_METRES)?.let(TurnCode::fromAngle)?.let { Turn(offset, it, "") }
        } else {
            null
        }
        val leadTurns = leadIn?.turns.orEmpty().filter { it.code != TurnCode.ARRIVE && it.index < offset }
        val trackTurns = turns.filter { it.code != TurnCode.ARRIVE && it.index > index }.map { it.copy(index = offset + it.index - index) }
        val all = leadTurns + listOfNotNull(joinTurn) + trackTurns
        val trackMetres = Geometry.length(rest.map(grid::toPoint))
        return WalkRoute(
            points = points,
            turns = WalkRoute.withArrival(points, all),
            distanceMetres = (leadIn?.distanceMetres ?: 0.0) + trackMetres,
            durationSeconds = (leadIn?.durationSeconds ?: 0.0) + trackMetres / speed,
            provider = leadIn?.provider,
        )
    }

    /** The bend at point [i], measured [window] metres before and after it; positive is to the right. */
    private fun angleAt(points: List<Point>, cum: DoubleArray, i: Int, window: Double): Double? {
        val before = pointAt(points, cum, cum[i] - window)
        val after = pointAt(points, cum, cum[i] + window)
        if (Geometry.distance(before, points[i]) < 5.0 || Geometry.distance(points[i], after) < 5.0) return null
        val d = bearing(points[i], after) - bearing(before, points[i])
        return ((d % 360.0) + 540.0) % 360.0 - 180.0
    }

    /** The directions, in compass degrees from [v], in which ways leave the circle around it. */
    private fun arms(v: Point, ways: List<List<Point>>, boxes: List<Box>): List<Double> {
        val r = JUNCTION_METRES
        val found = ArrayList<Double>()
        for ((w, way) in ways.withIndex()) {
            if (!boxes[w].reaches(v, r)) continue
            for (s in 0 until way.size - 1) {
                val a = way[s]
                val b = way[s + 1]
                // Where |a + t (b - a) - v| = r, for t in [0, 1].
                val dx = b.x - a.x
                val dy = b.y - a.y
                val fx = a.x - v.x
                val fy = a.y - v.y
                val qa = dx * dx + dy * dy
                if (qa == 0.0) continue
                val qb = 2 * (fx * dx + fy * dy)
                val qc = fx * fx + fy * fy - r * r
                val disc = qb * qb - 4 * qa * qc
                if (disc < 0) continue
                val root = sqrt(disc)
                for (t in doubleArrayOf((-qb - root) / (2 * qa), (-qb + root) / (2 * qa))) {
                    if (t in 0.0..1.0) found.add(bearing(v, Point(a.x + t * dx, a.y + t * dy)))
                }
            }
        }
        if (found.isEmpty()) return found
        // Exits within ARM_DEGREES of each other are one arm, such as a pavement beside a street.
        found.sort()
        val arms = ArrayList<Double>()
        for (d in found) if (arms.isEmpty() || d - arms.last() > ARM_DEGREES) arms.add(d)
        if (arms.size > 1 && arms.first() + 360.0 - arms.last() <= ARM_DEGREES) arms.removeAt(arms.size - 1)
        return arms
    }

    private fun near(a: Double, b: Double) = difference(a, b) <= ARM_DEGREES

    /** The angle between two compass directions, 0 to 180. */
    private fun difference(a: Double, b: Double): Double {
        val d = abs(((a - b) % 360.0 + 360.0) % 360.0)
        return if (d > 180.0) 360.0 - d else d
    }

    /** Compass degrees, 0 to 360, from [a] to [b]. */
    private fun bearing(a: Point, b: Point): Double = (Math.toDegrees(atan2(b.x - a.x, b.y - a.y)) + 360.0) % 360.0

    private fun cumulative(points: List<Point>): DoubleArray {
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) cum[i] = cum[i - 1] + Geometry.distance(points[i - 1], points[i])
        return cum
    }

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

    private class Box(line: List<Point>) {
        val left = line.minOf { it.x }
        val right = line.maxOf { it.x }
        val bottom = line.minOf { it.y }
        val top = line.maxOf { it.y }

        fun reaches(p: Point, metres: Double) =
            p.x >= left - metres && p.x <= right + metres && p.y >= bottom - metres && p.y <= top + metres
    }
}
