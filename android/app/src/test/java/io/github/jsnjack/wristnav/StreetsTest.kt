package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.GRID
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.VectorTile
import io.github.jsnjack.wristnav.streets.Way
import io.github.jsnjack.wristnav.watch.Protocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreetsTest {
    private val route = (0..50).map { Point(0.0, it * 10.0) }

    @Test
    fun keepsOnlyTheStretchOfAStreetNearTheRoute() {
        // An east-west street 4 km long, with nodes only at its ends, crossing the route.
        val crossing = Way(StreetKind.MAIN, listOf(at(-2000.0, 250.0), at(2000.0, 250.0)))
        val far = Way(StreetKind.MINOR, listOf(at(1000.0, 0.0), at(1000.0, 500.0)))
        val records = StreetEncoder.records(listOf(crossing, far), GRID, route, 150)
        assertEquals(1, records.size)
        val (start, end) = records[0].points.first() to records[0].points.last()
        assertTrue("$start", start.first in -215..-190 && start.second == 250)
        assertTrue("$end", end.first in 190..215 && end.second == 250)
    }

    @Test
    fun splitsLongStreetsIntoRecordsThatShareEnds() {
        // Steep enough that simplification keeps every point.
        val zigzag = (0 until 600).map { at(if (it % 2 == 0) 0.0 else 10.0, it * 5.0) }
        val longRoute = (0..400).map { Point(0.0, it * 10.0) }
        val records = StreetEncoder.records(listOf(Way(StreetKind.PATH, zigzag)), GRID, longRoute, 150)
        assertEquals(listOf(255, 255, 92), records.map { it.points.size })
        assertEquals(records[0].points.last(), records[1].points.first())
        val bytes = StreetEncoder.toBytes(records)
        // Each record a header and a count byte, then 2 bytes a point.
        assertEquals(3 * 2 + 602 * 2, bytes.size)
        assertEquals(StreetEncoder.COMPACT + (StreetKind.PATH.code shl 5), bytes[0].toInt() and 0xFF)
        assertEquals(255, bytes[1].toInt() and 0xFF)
    }

    @Test
    fun sendsTheStreetsNearestTheStartFirst() {
        // Cross streets 300, 100 and 200 m along the route, in that order.
        val ways = listOf(
            Way(StreetKind.MINOR, listOf(at(-50.0, 300.0), at(50.0, 300.0))),
            Way(StreetKind.MAIN, listOf(at(-50.0, 100.0), at(50.0, 100.0))),
            Way(StreetKind.PATH, listOf(at(-50.0, 200.0), at(50.0, 200.0))),
        )
        val kinds = StreetEncoder.records(ways, GRID, route, 150).map { it.kind }
        assertEquals(listOf(StreetKind.MAIN, StreetKind.PATH, StreetKind.MINOR), kinds)
    }

    @Test
    fun aCrowdedAreaStillFitsTheWatch() {
        fun zigzag(x: Double) = (0 until 100).map { at(x + if (it % 2 == 0) 0.0 else 10.0, it * 5.0) }
        val ways = (0 until 300).map { Way(StreetKind.MINOR, zigzag(it % 20 - 10.0)) } +
            (0 until 100).map { Way(StreetKind.PATH, zigzag(5.0)) }
        val records = StreetEncoder.records(ways, GRID, route, 150)
        assertTrue(records.sumOf { it.size } <= StreetEncoder.MAX_BYTES)
        assertTrue(records.none { it.kind == StreetKind.PATH })
        assertTrue(records.isNotEmpty())
    }

    /**
     * Over budget, the set keeps every street and then fills the rest with
     * the paths nearest the route, rather than dropping all paths (and with
     * them a ride's cycleways) and stopping at the first record that does
     * not fit.
     */
    @Test
    fun aFullSetKeepsThePathsNearestTheRoute() {
        // North-south zigzags at 30 m and 120 m east of the route, 250 m long.
        fun zigzag(x: Double) = (0 until 50).map { at(x + if (it % 2 == 0) 0.0 else 10.0, it * 5.0) }
        val streets = listOf(Way(StreetKind.MAIN, listOf(at(-100.0, 250.0), at(100.0, 250.0))))
        val near = (0 until 100).map { Way(StreetKind.PATH, zigzag(30.0)) }
        val far = (0 until 100).map { Way(StreetKind.PATH, zigzag(120.0)) }
        val records = StreetEncoder.records(far + streets + near, GRID, route, 150)
        val total = records.sumOf { it.size }
        assertTrue("$total", total <= StreetEncoder.MAX_BYTES && total > StreetEncoder.MAX_BYTES - 500)
        assertEquals(1, records.count { it.kind == StreetKind.MAIN })
        val paths = records.filter { it.kind == StreetKind.PATH }.map { record -> record.points.minOf { it.first } }
        assertEquals(near.size, paths.count { it < 60 })
        assertTrue(paths.count { it > 60 } in 1 until far.size)
    }

    /**
     * Nine copies of the real streets around Dam Square, side by side, make a
     * dense city 4.6 km wide; a 13 km ride snakes through it in four legs.
     * Far over budget at any radius, the set still keeps paths (cycleways
     * among them) and the streets at each turn and along the whole route.
     * Before streets were ranked, a 250 m radius dropped every path and kept
     * fewer streets at the turns than a 100 m one.
     */
    @Test
    fun aDenseCityKeepsPathsAndJunctionsAtAnyRadius() {
        val dam = VectorTile.streets(javaClass.getResource("/tiles/openfreemap-dam-14-8414-5384.pbf")!!.readBytes(), Tile(8414, 5384))
        val points = dam.flatMap { way -> way.points.map(GRID::toPoint) }
        val (left, bottom) = points.minOf { it.x } to points.minOf { it.y }
        val (width, height) = points.maxOf { it.x } - left to points.maxOf { it.y } - bottom
        val city = (0 until 9).flatMap { copy ->
            dam.map { way ->
                Way(way.kind, way.points.map { GRID.toPoint(it) }.map { GRID.toLatLon(Point(it.x + copy % 3 * width, it.y + copy / 3 * height)) })
            }
        }
        val corners = (0 until 4).flatMap { leg ->
            val y = bottom + 300 + leg * 1000.0
            val ends = listOf(left + 200, left + 3 * width - 200)
            (if (leg % 2 == 0) ends else ends.reversed()).map { Point(it, y) }
        }
        val ride = corners.zipWithNext().flatMap { (a, b) ->
            val n = (Geometry.distance(a, b) / 20).toInt()
            (0 until n).map { Point(a.x + (b.x - a.x) * it / n, a.y + (b.y - a.y) * it / n) }
        } + corners.last()
        val turns = corners.subList(1, corners.size - 1)

        fun near(record: StreetEncoder.Record, p: Point, metres: Double) =
            Geometry.distanceToLine(p, record.points.map { Point(it.first.toDouble(), it.second.toDouble()) }) < metres
        fun encode(radius: Int, mode: TravelMode) = StreetEncoder.encode(city, GRID, ride, radius, turns, mode)
        fun StreetEncoder.StreetSet.pathBytes() = records.filter { it.kind == StreetKind.PATH }.sumOf { it.size }
        fun StreetEncoder.StreetSet.atTurns() = turns.map { turn -> records.count { near(it, turn, 30.0) } }
        fun StreetEncoder.StreetSet.bare() = ride.filterIndexed { i, _ -> i % 10 == 0 }.count { p -> records.none { near(it, p, 20.0) } }

        val narrow = encode(100, TravelMode.CYCLE)
        val wide = encode(250, TravelMode.CYCLE)
        for (set in listOf(narrow, wide)) {
            assertTrue(set.trimmed)
            assertTrue(set.records.sumOf { it.size } in StreetEncoder.MAX_BYTES - 500..StreetEncoder.MAX_BYTES)
            // About 19,000 bytes on the link; 0.16 sent all 32,000.
            val sent = Protocol.streetChunks(set.records).sumOf { it.size }
            assertTrue("$sent", sent < StreetEncoder.MAX_BYTES * 2 / 3)
            assertTrue("${set.pathBytes()}", set.pathBytes() > StreetEncoder.MAX_BYTES / 4)
        }
        assertTrue("${wide.atTurns()} ${narrow.atTurns()}", wide.atTurns().zip(narrow.atTurns()).all { (w, n) -> w >= n })
        assertTrue("${wide.bare()} ${narrow.bare()}", wide.bare() <= narrow.bare())
        // By bike paths rank with minor streets, so more of them stay.
        assertTrue(wide.pathBytes() > encode(250, TravelMode.WALK).pathBytes())
    }

    @Test
    fun aSetThatFitsIsNotTrimmed() {
        val ways = listOf(Way(StreetKind.MINOR, listOf(at(-50.0, 100.0), at(50.0, 100.0))))
        assertTrue(!StreetEncoder.encode(ways, GRID, route, 150).trimmed)
    }

    /** The same bytes as the watch's streetsReadStepsFromThePointBefore. */
    @Test
    fun encodesEachPointAsAStepFromTheOneBefore() {
        val minor = StreetEncoder.Record(StreetKind.MINOR, listOf(-50 to -1, 300 to 0, 290 to 5, 163 to -122))
        val path = StreetEncoder.Record(StreetKind.PATH, List(40) { 163 to -122 + it })
        val bytes = StreetEncoder.toBytes(listOf(minor, path)).map { it.toInt() and 0xFF }
        val expected = listOf(
            0xA4, // a minor street (1 × 32) of 4 points
            0xCE, 0xFF, // -50, -1 from the origin
            0x80, 0x01, 0x2C, 0, 0, // 350 m east: 300, 0 in full
            0xF6, 0x05, // -10, +5
            0x81, 0x81, // -127, -127
            0xC0, 40, // a path (2 × 32) of more than 31 points: the count follows
            0, 0, // where the street before ends
        ) + List(39) { listOf(0, 1) }.flatten()
        assertEquals(expected, bytes)
    }
}
