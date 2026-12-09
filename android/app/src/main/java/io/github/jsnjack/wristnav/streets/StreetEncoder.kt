package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Simplify
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * Packs streets for the watch (docs/protocol.md): records of
 * [kind][count][count × (x, y)], with x and y big-endian int16 metres on the
 * session's grid. Only the parts within the corridor around the route are kept.
 */
object StreetEncoder {
    /** The watch keeps the whole set in memory; 32 KB leaves plenty of its 512 KB. */
    const val MAX_BYTES = 32_000
    const val MAX_POINTS_PER_RECORD = 255

    /** Simplification steps tried in turn until the set fits in [MAX_BYTES]. */
    private val TOLERANCES = listOf(2.0, 4.0, 8.0)

    /** Street points this far beyond the corridor still count, so streets reach its edge. */
    private const val MARGIN = 40.0

    /**
     * Long segments get extra points this far apart before clipping, so a
     * street that crosses the corridor with no node inside it still shows.
     */
    private const val DENSIFY_METRES = 25.0

    data class Record(val kind: StreetKind, val points: List<Pair<Int, Int>>) {
        val size: Int get() = 2 + 4 * points.size
    }

    fun encode(ways: List<Way>, grid: Grid, route: List<Point>, radius: Int): ByteArray =
        toBytes(records(ways, grid, route, radius))

    fun records(ways: List<Way>, grid: Grid, route: List<Point>, radius: Int): List<Record> {
        val corridor = Simplify.indices(route, 10.0).map { route[it] }
        val pieces = ways.flatMap { way -> clip(way.kind, densify(way.points.map(grid::toPoint)), corridor, radius + MARGIN) }
        for (tolerance in TOLERANCES) {
            val records = pieces.flatMap { (kind, points) -> pack(kind, points, tolerance) }
            if (records.sumOf { it.size } <= MAX_BYTES) return drawOrder(records)
        }
        // Still too big for the watch: main streets first, then minor streets,
        // then paths, each nearest the route first, until the set is full. A
        // record that does not fit is skipped, so smaller ones still fill the
        // rest; a long ride keeps the cycleways along its route.
        val ranked = pieces.map { (kind, points) -> Ranked(kind, points, points.minOf { Geometry.distanceToLine(it, corridor) }) }
            .sortedWith(compareBy({ it.kind.code }, { it.distance }))
        val kept = ArrayList<Record>()
        var total = 0
        for (piece in ranked) {
            for (record in pack(piece.kind, piece.points, TOLERANCES.last())) {
                if (total + record.size > MAX_BYTES) continue
                kept.add(record)
                total += record.size
            }
        }
        return drawOrder(kept)
    }

    /** A piece of street and how close it comes to the route, in metres. */
    private class Ranked(val kind: StreetKind, val points: List<Point>, val distance: Double)

    /** Paths first and main streets last, so the watch draws main streets on top. */
    private fun drawOrder(records: List<Record>) = records.sortedByDescending { it.kind.code }

    /** The runs of a way that lie within [limit] of the corridor, each with one point beyond at both ends. */
    private fun clip(kind: StreetKind, points: List<Point>, corridor: List<Point>, limit: Double): List<Pair<StreetKind, List<Point>>> {
        val inside = points.map { Geometry.distanceToLine(it, corridor) <= limit }
        val pieces = ArrayList<Pair<StreetKind, List<Point>>>()
        var i = 0
        while (i < points.size) {
            if (!inside[i]) {
                i++
                continue
            }
            val start = i
            while (i < points.size && inside[i]) i++
            val from = maxOf(0, start - 1)
            val to = minOf(points.size - 1, i)
            if (to > from) pieces.add(kind to points.subList(from, to + 1))
        }
        return pieces
    }

    private fun densify(points: List<Point>): List<Point> {
        val out = ArrayList<Point>(points.size)
        points.forEachIndexed { i, b ->
            if (i > 0) {
                val a = points[i - 1]
                val length = Geometry.distance(a, b)
                var along = DENSIFY_METRES
                while (along < length) {
                    val t = along / length
                    out.add(Point(a.x + t * (b.x - a.x), a.y + t * (b.y - a.y)))
                    along += DENSIFY_METRES
                }
            }
            out.add(b)
        }
        return out
    }

    private fun pack(kind: StreetKind, points: List<Point>, tolerance: Double): List<Record> {
        val kept = Simplify.indices(points, tolerance).map { points[it] }
        val whole = ArrayList<Pair<Int, Int>>()
        for (p in kept) {
            val q = clamp(p.x) to clamp(p.y)
            if (whole.lastOrNull() != q) whole.add(q)
        }
        if (whole.size < 2) return emptyList()
        // Long streets split into records that share their end points.
        val records = ArrayList<Record>()
        var start = 0
        while (start < whole.size - 1) {
            val end = minOf(whole.size, start + MAX_POINTS_PER_RECORD)
            records.add(Record(kind, whole.subList(start, end).toList()))
            start = end - 1
        }
        return records
    }

    private fun clamp(v: Double): Int = v.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

    fun toBytes(records: List<Record>): ByteArray {
        val out = ByteArrayOutputStream(records.sumOf { it.size })
        for (record in records) {
            out.write(record.kind.code)
            out.write(record.points.size)
            for ((x, y) in record.points) {
                writeInt16(out, x)
                writeInt16(out, y)
            }
        }
        return out.toByteArray()
    }

    internal fun writeInt16(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
