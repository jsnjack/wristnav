package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.GRID
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.Way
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
        assertEquals(3 * 2 + 602 * 4, bytes.size)
        assertEquals(StreetKind.PATH.code, bytes[0].toInt())
        assertEquals(255, bytes[1].toInt() and 0xFF)
    }

    @Test
    fun drawsPathsFirstAndMainStreetsLast() {
        val ways = listOf(
            Way(StreetKind.MAIN, listOf(at(-50.0, 100.0), at(50.0, 100.0))),
            Way(StreetKind.PATH, listOf(at(-50.0, 200.0), at(50.0, 200.0))),
            Way(StreetKind.MINOR, listOf(at(-50.0, 300.0), at(50.0, 300.0))),
        )
        val kinds = StreetEncoder.records(ways, GRID, route, 150).map { it.kind }
        assertEquals(listOf(StreetKind.PATH, StreetKind.MINOR, StreetKind.MAIN), kinds)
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

    @Test
    fun encodesNegativeMetresAsTwosComplement() {
        val bytes = StreetEncoder.toBytes(listOf(StreetEncoder.Record(StreetKind.MINOR, listOf(-50 to -1, 300 to 0))))
        assertEquals(listOf(1, 2, 0xFF, 0xCE, 0xFF, 0xFF, 0x01, 0x2C, 0, 0), bytes.map { it.toInt() and 0xFF })
    }
}
