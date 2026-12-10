package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Simplify
import io.github.jsnjack.wristnav.route.TravelMode
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Packs streets for the watch (docs/protocol.md). A record is a header byte
 * of [COMPACT], the kind times 32 and the point count up to [SHORT_COUNT]
 * (with count bits 0, a count byte follows), then each point in metres on the
 * session's grid as a step from the point before: signed bytes dx, dy, or
 * [ESCAPE] and big-endian int16 x, y for a step beyond 127 m. The point
 * before the first of a chunk is the origin, so each chunk reads on its own.
 * Only the parts within the corridor around the route are kept, in the order
 * the walker reaches them along the route.
 */
object StreetEncoder {
    /**
     * The limit of a set, in the 4 bytes a point that the watch keeps once it
     * has read it ([Record.size]): 32,000 bytes, about 8,000 points, leave
     * plenty of its 512 KB. On the link a city's full set takes about
     * 19,000 bytes.
     */
    const val MAX_BYTES = 32_000
    const val MAX_POINTS_PER_RECORD = 255

    /** Set in a record's header: the record is in this format, not 0.16's. */
    const val COMPACT = 0x80

    /** The most points a record's header byte holds. */
    const val SHORT_COUNT = 31

    /** In place of dx: the point follows as int16 x, y in full. */
    const val ESCAPE = 0x80

    /** The longest step, in metres east or north, that a signed byte carries. */
    private const val MAX_STEP = 127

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
        /** Bytes the watch keeps once it has read the record, 4 a point: the measure of [MAX_BYTES]. */
        val size: Int get() = 2 + 4 * points.size
    }

    /** The records for the watch, and whether streets were left out or shortened to fit. */
    data class StreetSet(val records: List<Record>, val trimmed: Boolean) {
        fun toBytes(): ByteArray = toBytes(records)

        /** Points in all records: the room the watch sets aside for the set. */
        val points: Int get() = records.sumOf { it.points.size }
    }

    /**
     * Within the corridor, how much farther from the route a street of each
     * kind may be and still rank with a main street, when not everything
     * fits. By bike, paths rank with minor streets, since cycleways are paths.
     */
    private const val MINOR_METRES = 20.0
    private const val PATH_METRES = 40.0
    private const val RIDE_PATH_METRES = 20.0

    /** Streets this close to a turn rank as if on the route: they show the junction. */
    private const val TURN_METRES = 50.0

    fun encode(
        ways: List<Way>,
        grid: Grid,
        route: List<Point>,
        radius: Int,
        turns: List<Point> = emptyList(),
        mode: TravelMode = TravelMode.WALK,
        /** The parts of the route walked, for public transport: no streets along a ride. */
        walked: List<List<Point>> = listOf(route),
    ): StreetSet = pack(ways, grid, route, walked, radius, turns, mode)

    fun records(ways: List<Way>, grid: Grid, route: List<Point>, radius: Int, turns: List<Point> = emptyList()): List<Record> =
        pack(ways, grid, route, listOf(route), radius, turns, TravelMode.WALK).records

    private fun pack(
        ways: List<Way>,
        grid: Grid,
        route: List<Point>,
        lines: List<List<Point>>,
        radius: Int,
        turns: List<Point>,
        mode: TravelMode,
    ): StreetSet {
        val corridors = lines.map { line -> Simplify.indices(line, 10.0).map { line[it] } }
        val measured = ways.map { way ->
            val points = densify(way.points.map(grid::toPoint))
            Measured(way.kind, points, points.map { p -> corridors.minOf { Geometry.distanceToLine(p, it) } })
        }
        val limit = radius + MARGIN
        val pieces = measured.flatMap { it.clip(Double.NEGATIVE_INFINITY, limit) }
        for (tolerance in TOLERANCES) {
            val records = pieces.flatMap { pack(it.kind, it.points, tolerance) }
            if (records.sumOf { it.size } <= MAX_BYTES) return StreetSet(routeOrder(records, route), trimmed = false)
        }
        // Still too big for the watch. Each street splits into the part near
        // the route (half the radius) and the rest, and the parts that matter
        // most go first until the set is full: nearest the route, main streets
        // before minor ones before paths, and everything at a turn. So cross
        // streets get shorter before whole streets go, and a long ride keeps
        // its cycleways and every junction. A record that does not fit is
        // skipped, so smaller ones still fill the rest.
        val inner = radius / 2.0 + MARGIN
        val parts = measured.flatMap { it.clip(Double.NEGATIVE_INFINITY, inner) + it.clip(inner, limit) }
        val pathMetres = if (mode == TravelMode.CYCLE) RIDE_PATH_METRES else PATH_METRES
        val ranked = parts.map { part ->
            val atTurn = turns.any { turn -> part.points.any { Geometry.distance(it, turn) <= TURN_METRES } }
            val near = if (atTurn) 0.0 else part.distance
            part to near + when (part.kind) {
                StreetKind.MAIN -> 0.0
                StreetKind.MINOR -> MINOR_METRES
                StreetKind.PATH -> pathMetres
            }
        }.sortedBy { it.second }
        val kept = ArrayList<Record>()
        var total = 0
        for ((part, _) in ranked) {
            for (record in pack(part.kind, part.points, TOLERANCES.last())) {
                if (total + record.size > MAX_BYTES) continue
                kept.add(record)
                total += record.size
            }
        }
        return StreetSet(routeOrder(kept, route), trimmed = true)
    }

    /** A street's points, each with its distance from the route. */
    private class Measured(val kind: StreetKind, val points: List<Point>, val distances: List<Double>) {
        /**
         * The runs of points whose distance is above [from] and at most [to],
         * each with one point beyond at both ends so it meets its neighbours.
         */
        fun clip(from: Double, to: Double): List<Piece> {
            val pieces = ArrayList<Piece>()
            var i = 0
            while (i < points.size) {
                if (distances[i] <= from || distances[i] > to) {
                    i++
                    continue
                }
                val start = i
                while (i < points.size && distances[i] > from && distances[i] <= to) i++
                val first = maxOf(0, start - 1)
                val last = minOf(points.size - 1, i)
                if (last > first) pieces.add(Piece(kind, points.subList(first, last + 1), distances.subList(start, i).min()))
            }
            return pieces
        }
    }

    /** A run of a street within the corridor, and how close it comes to the route. */
    private class Piece(val kind: StreetKind, val points: List<Point>, val distance: Double)

    /**
     * The records by where along the route each comes closest to it, so the
     * first chunks hold the streets around the start and the watch draws
     * them while the rest are on their way. The watch draws by kind
     * whatever the order, main streets on top.
     */
    private fun routeOrder(records: List<Record>, route: List<Point>): List<Record> {
        if (route.size < 2) return records
        val line = Simplify.indices(route, 10.0).map { route[it] }
        val along = DoubleArray(line.size)
        for (i in 1 until line.size) along[i] = along[i - 1] + Geometry.distance(line[i - 1], line[i])
        return records.sortedBy { record -> alongRoute(record, line, along) }
    }

    /** Metres along [line] to where [record] comes closest to it. */
    private fun alongRoute(record: Record, line: List<Point>, along: DoubleArray): Double {
        var nearest = Double.MAX_VALUE
        var at = 0.0
        for ((x, y) in record.points) {
            for (i in 0 until line.size - 1) {
                val a = line[i]
                val b = line[i + 1]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val length2 = dx * dx + dy * dy
                val t = if (length2 == 0.0) 0.0 else (((x - a.x) * dx + (y - a.y) * dy) / length2).coerceIn(0.0, 1.0)
                val d = hypot(a.x + t * dx - x, a.y + t * dy - y)
                if (d < nearest) {
                    nearest = d
                    at = along[i] + t * (along[i + 1] - along[i])
                }
            }
        }
        return at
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

    /** The records as one chunk. */
    fun toBytes(records: List<Record>): ByteArray = chunks(records, Int.MAX_VALUE).single()

    /**
     * The records in chunks of whole records up to [limit] bytes, each
     * starting from the origin; an empty set is one empty chunk.
     */
    fun chunks(records: List<Record>, limit: Int): List<ByteArray> {
        val chunks = ArrayList<ByteArray>()
        val chunk = ByteArrayOutputStream()
        var before = 0 to 0
        for (record in records) {
            var bytes = encode(record, before)
            if (chunk.size() + bytes.size > limit && chunk.size() > 0) {
                chunks.add(chunk.toByteArray())
                chunk.reset()
                bytes = encode(record, 0 to 0)
            }
            chunk.write(bytes)
            before = record.points.lastOrNull() ?: before
        }
        chunks.add(chunk.toByteArray())
        return chunks
    }

    /** One record, its first point a step from [from]. */
    private fun encode(record: Record, from: Pair<Int, Int>): ByteArray {
        val out = ByteArrayOutputStream(2 + 5 * record.points.size)
        val header = COMPACT or (record.kind.code shl 5)
        val count = record.points.size
        if (count in 1..SHORT_COUNT) {
            out.write(header or count)
        } else {
            out.write(header)
            out.write(count)
        }
        var before = from
        for (point in record.points) {
            val (dx, dy) = point.first - before.first to point.second - before.second
            if (abs(dx) <= MAX_STEP && abs(dy) <= MAX_STEP) {
                out.write(dx and 0xFF)
                out.write(dy and 0xFF)
            } else {
                out.write(ESCAPE)
                writeInt16(out, point.first)
                writeInt16(out, point.second)
            }
            before = point
        }
        return out.toByteArray()
    }

    internal fun writeInt16(out: ByteArrayOutputStream, value: Int) {
        out.write((value shr 8) and 0xFF)
        out.write(value and 0xFF)
    }
}
