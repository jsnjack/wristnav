package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.streets.Tiles
import io.github.jsnjack.wristnav.streets.VectorTile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

/**
 * openfreemap-dam-14-8414-5384.pbf is OpenFreeMap's real tile around Dam
 * Square (build 20261122), cut down to its transportation and
 * transportation_name layers. The expected numbers come from a separate
 * decoder written in Python.
 */
class TileStreetsTest {
    private val dam = Tile(8414, 5384)
    private val tile = javaClass.getResource("/tiles/openfreemap-dam-14-8414-5384.pbf")!!.readBytes()

    @Test
    fun theDamTileGivesItsStreetsAndPaths() {
        val ways = VectorTile.streets(tile, dam)
        assertEquals(
            mapOf(StreetKind.MAIN to 83, StreetKind.MINOR to 732, StreetKind.PATH to 458),
            ways.groupingBy { it.kind }.eachCount(),
        )
        assertEquals(4032, ways.sumOf { it.points.size })
        val main = ways.first { it.kind == StreetKind.MAIN }.points.first()
        assertEquals(52.3748492, main.lat, 1e-6)
        assertEquals(4.8915499, main.lon, 1e-6)
        // Lines reach a little past the tile's edges, never far.
        val northWest = dam.toLatLon(-200.0, -200.0, 4096)
        val southEast = dam.toLatLon(4296.0, 4296.0, 4096)
        assertTrue(ways.all { way -> way.points.all { it.lat in southEast.lat..northWest.lat && it.lon in northWest.lon..southEast.lon } })
    }

    @Test
    fun aGzippedTileReadsTheSame() {
        val gzipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(tile) } }.toByteArray()
        assertEquals(VectorTile.streets(tile, dam), VectorTile.streets(gzipped, dam))
    }

    @Test
    fun aTileCutShortIsAnError() {
        assertThrows(StreetsException::class.java) { VectorTile.streets(tile.copyOf(1000), dam) }
    }

    @Test
    fun onlyPlacesToWalkCount() {
        assertEquals(StreetKind.MAIN, VectorTile.kindOf("primary", null, null))
        assertEquals(StreetKind.MINOR, VectorTile.kindOf("minor", null, null))
        assertEquals(StreetKind.MINOR, VectorTile.kindOf("path", "pedestrian", null))
        assertEquals(StreetKind.PATH, VectorTile.kindOf("path", "steps", null))
        assertEquals(StreetKind.PATH, VectorTile.kindOf("track", null, null))
        assertEquals(StreetKind.MINOR, VectorTile.kindOf("service", null, "alley"))
        assertNull(VectorTile.kindOf("service", null, "driveway"))
        assertNull(VectorTile.kindOf("path", "platform", null))
        assertNull(VectorTile.kindOf("motorway", null, null))
        assertNull(VectorTile.kindOf("busway", null, null))
        assertNull(VectorTile.kindOf("transit", "tram", null))
    }

    @Test
    fun tilesCoverTheCorridorWithoutGaps() {
        assertEquals(dam, Tiles.of(LatLon(52.3731, 4.8926)))
        assertEquals(dam, Tiles.along(listOf(LatLon(52.3731, 4.8926), LatLon(52.3791, 4.9003)), 200).first())
        // A straight 10 km line given by its ends still covers every tile in between.
        val tiles = Tiles.along(listOf(LatLon(52.37, 4.80), LatLon(52.37, 4.95)), 50)
        val xs = tiles.map { it.x }.toSet()
        assertEquals((xs.min()..xs.max()).toSet(), xs)
        assertTrue("${xs.size} columns", xs.size >= 6)
    }

    @Test
    fun fetchReadsTheTileListThenTheTilesAroundTheRoute() = runBlocking {
        val http = FakeHttp(HttpResponse(200, """{"tiles":["https://t.example/planet/1/{z}/{x}/{y}.pbf"]}"""))
        http.bytes = { url -> BytesResponse(200, if (url.endsWith("/14/8414/5384.pbf")) tile else ByteArray(0)) }
        val ways = TileStreets(http, "https://t.example/planet").fetch(listOf(LatLon(52.3731, 4.8926), LatLon(52.3791, 4.9003)), 150).ways
        assertEquals("https://t.example/planet", http.requests.first())
        assertTrue(http.requests.toString(), "https://t.example/planet/1/14/8414/5384.pbf" in http.requests)
        assertEquals(1273, ways.size)
        // The tile list and the tiles may come from the disk cache.
        assertEquals(http.requests, http.cached)
    }

    @Test
    fun aFailingServerFailsTheDownload() {
        val list = HttpResponse(200, """{"tiles":["https://t.example/{z}/{x}/{y}.pbf"]}""")
        val busy = FakeHttp(list).apply { bytes = { BytesResponse(503, ByteArray(0)) } }
        assertThrows(StreetsException::class.java) { runBlocking { TileStreets(busy).fetch(listOf(LatLon(52.37, 4.89)), 150) } }
        val offline = FakeHttp().apply { failWith = IOException("offline") }
        assertThrows(StreetsException::class.java) { runBlocking { TileStreets(offline).fetch(listOf(LatLon(52.37, 4.89)), 150) } }
        val noList = FakeHttp(HttpResponse(200, "<html>maintenance</html>"))
        assertThrows(StreetsException::class.java) { runBlocking { TileStreets(noList).fetch(listOf(LatLon(52.37, 4.89)), 150) } }
    }
}
