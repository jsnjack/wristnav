package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.GRID
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.streets.Overpass
import io.github.jsnjack.wristnav.streets.OverpassStreets
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.streets.Way
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class StreetsTest {
    private val route = (0..50).map { Point(0.0, it * 10.0) }

    @Test
    fun queryAsksForWalkableWaysAlongTheRoute() {
        val query = Overpass.query(listOf(LatLon(52.3676, 4.9041), LatLon(52.37, 4.91)), 150)
        assertTrue(query, query.contains("(around:150,52.36760,4.90410,52.37000,4.91000);out geom qt;"))
        assertTrue(query, query.contains("""["footway"!~"^(sidewalk|crossing)$"]"""))
        assertTrue(query, query.contains("""["service"!~"^(driveway|parking_aisle|drive-through)$"]"""))
    }

    @Test
    fun queryKeepsLongRoutesShort() {
        val line = (0 until 1000).map { LatLon(52.0 + it * 0.0001, 4.9) }
        val around = Overpass.query(line, 150).substringAfter("(around:150,").substringBefore(")")
        val points = around.split(",").size / 2
        assertTrue("$points points", points <= Overpass.MAX_QUERY_POINTS + 1)
        assertTrue(around.endsWith("52.09990,4.90000"))
    }

    @Test
    fun parsesWaysAndSortsThemIntoKinds() {
        val body = """{"elements":[
            {"type":"way","id":1,"tags":{"highway":"residential","name":"Kade"},"geometry":[{"lat":52.1,"lon":4.1},{"lat":52.2,"lon":4.2}]},
            {"type":"way","id":2,"tags":{"highway":"primary_link"},"geometry":[{"lat":52.1,"lon":4.1},{"lat":52.2,"lon":4.2}]},
            {"type":"way","id":3,"tags":{"highway":"steps"},"geometry":[{"lat":52.1,"lon":4.1},{"lat":52.2,"lon":4.2}]},
            {"type":"way","id":4,"tags":{"highway":"bus_stop"},"geometry":[{"lat":52.1,"lon":4.1},{"lat":52.2,"lon":4.2}]},
            {"type":"way","id":5,"tags":{"highway":"footway"},"geometry":[{"lat":52.1,"lon":4.1}]}
        ]}"""
        assertEquals(listOf(StreetKind.MINOR, StreetKind.MAIN, StreetKind.PATH), Overpass.parse(body).map { it.kind })
    }

    @Test
    fun busyServerAnswersAreErrors() {
        assertThrows(StreetsException::class.java) { Overpass.parse("<html><p>Error: runtime error: open64</p></html>") }
        assertThrows(StreetsException::class.java) {
            Overpass.parse("""{"elements":[],"remark":"runtime error: Query timed out in \"query\" at line 1"}""")
        }
    }

    @Test
    fun triesTheNextServerWhenOneFails() = runBlocking {
        val ok = """{"elements":[{"type":"way","tags":{"highway":"path"},"geometry":[{"lat":1.0,"lon":1.0},{"lat":1.1,"lon":1.0}]}]}"""
        val http = FakeHttp(HttpResponse(504, "busy"), HttpResponse(200, ok))
        val ways = OverpassStreets(http, listOf("https://a/api", "https://b/api")).fetch(listOf(LatLon(1.0, 1.0)), 100)
        assertEquals(1, ways.size)
        assertEquals(listOf("https://a/api", "https://b/api"), http.requests)
        assertTrue(http.bodies.first().startsWith("data=%5Bout%3Ajson%5D"))
    }

    @Test
    fun failsWhenNoServerAnswers() {
        val http = FakeHttp().apply { failWith = IOException("offline") }
        assertThrows(StreetsException::class.java) {
            runBlocking { OverpassStreets(http, listOf("https://a/api", "https://b/api")).fetch(listOf(LatLon(1.0, 1.0)), 100) }
        }
    }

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

    @Test
    fun encodesNegativeMetresAsTwosComplement() {
        val bytes = StreetEncoder.toBytes(listOf(StreetEncoder.Record(StreetKind.MINOR, listOf(-50 to -1, 300 to 0))))
        assertEquals(listOf(1, 2, 0xFF, 0xCE, 0xFF, 0xFF, 0x01, 0x2C, 0, 0), bytes.map { it.toInt() and 0xFF })
    }
}
