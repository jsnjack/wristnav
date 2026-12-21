package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.Sketch
import io.github.jsnjack.wristnav.history.SketchFrame
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.Valhalla
import io.github.jsnjack.wristnav.streets.MapShape
import io.github.jsnjack.wristnav.streets.SketchKind
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.streets.VectorTile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * History's map sketches (history.Sketch). The openfreemap-sketch-14-*.pbf
 * fixtures are OpenFreeMap's four tiles under the walk from Dam to
 * Centraal (build 20261122), cut down to the layers a sketch reads and to
 * the features near the walk's square.
 */
class SketchTest {
    private val walk = Valhalla.parse(javaClass.getResource("/routes/valhalla-dam-centraal.json")!!.readText()).points

    /** 56 dp at 420 dpi, with the list's 8 dp margin. */
    private fun frame(points: List<LatLon>) = SketchFrame(points, 147, 21f)

    @Test
    fun aWalkInTownTakesTheZoom14TilesUnderItsSquare() {
        val frame = frame(walk)
        assertEquals(14, Sketch.zoom(frame))
        assertEquals(
            listOf(Tile(8414, 5383, 14), Tile(8415, 5383, 14), Tile(8414, 5384, 14), Tile(8415, 5384, 14)),
            Sketch.tiles(frame),
        )
    }

    @Test
    fun aLongerWayTakesALowerZoomAndNeverMoreThanNineTiles() {
        var last = 14
        for (km in listOf(0.1, 0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 40.0, 100.0)) {
            val frame = frame(eastward(km * 1000))
            val zoom = Sketch.zoom(frame)
            assertTrue("$km km: zoom $zoom after $last", zoom <= last)
            assertTrue("$km km: ${Sketch.tiles(frame).size} tiles", Sketch.tiles(frame).size <= 9)
            assertTrue("$km km spans ${frame.metres / Sketch.tileMetres(zoom, 52.37)} tiles", frame.metres <= 1.5 * Sketch.tileMetres(zoom, 52.37) || zoom == 6)
            last = zoom
        }
        assertEquals(12, Sketch.zoom(frame(eastward(6000.0))))
    }

    @Test
    fun theFrameFitsTheWayNorthUpWithinTheMargin() {
        val frame = frame(walk)
        val xs = walk.map(frame::x)
        val ys = walk.map(frame::y)
        // The walk runs north-east, longer north to south: it touches the top and bottom margins.
        assertEquals(21f, ys.min(), 0.5f)
        assertEquals(147f - 21f, ys.max(), 0.5f)
        assertTrue(xs.min() >= 21f && xs.max() <= 147f - 21f)
        val centraal = walk.last()
        assertTrue("Centraal lies north of Dam", frame.y(centraal) < frame.y(walk.first()))
        val back = frame.at(frame.x(centraal).toDouble(), frame.y(centraal).toDouble())
        assertEquals(centraal.lat, back.lat, 1e-9)
        assertEquals(centraal.lon, back.lon, 1e-9)
    }

    @Test
    fun aFewStepsStillShowTheirStreets() {
        val frame = frame(eastward(10.0))
        assertTrue("${frame.metres} m across", frame.metres >= Sketch.MIN_METRES)
        assertEquals(14, Sketch.zoom(frame))
    }

    @Test
    fun theTilesGiveWaterParksStreetsAndPaths() {
        val shapes = listOf(8414 to 5383, 8415 to 5383, 8414 to 5384, 8415 to 5384).flatMap { (x, y) -> VectorTile.sketch(fixture(x, y), Tile(x, y, 14)) }
        val kinds = shapes.groupingBy { it.kind }.eachCount()
        for (kind in SketchKind.entries) assertTrue("no $kind in $kinds", (kinds[kind] ?: 0) > 0)
        // The IJ behind Centraal is water.
        val ij = LatLon(52.3810, 4.9010)
        assertTrue(shapes.any { it.kind == SketchKind.WATER && contains(it.points, ij) })
    }

    @Test
    fun railwaysAndFerriesAreNoStreets() {
        assertNull(SketchKind.road("rail"))
        assertNull(SketchKind.road("ferry"))
        assertEquals(SketchKind.MAJOR, SketchKind.road("primary"))
        assertEquals(SketchKind.MEDIUM, SketchKind.road("tertiary"))
        assertEquals(SketchKind.MINOR, SketchKind.road("service"))
        assertEquals(SketchKind.PATH, SketchKind.road("path"))
    }

    @Test
    fun layersLeaveOutWhatIsOutsideTheSquareAndThinThePoints() {
        val frame = frame(walk)
        val far = MapShape(SketchKind.MAJOR, listOf(LatLon(52.40, 4.95), LatLon(52.41, 4.96)))
        // A street drawn in 1 cm steps across the square.
        val dense = MapShape(SketchKind.MINOR, (0..10_000).map { LatLon(walk.first().lat, walk.first().lon - 0.0005 + it * 1.5e-7) })
        val layers = Sketch.layers(listOf(far, dense), frame)
        assertNull(layers[SketchKind.MAJOR])
        val line = layers.getValue(SketchKind.MINOR).single()
        // 10,001 points over some 15 pixels become one every 0.75 pixels.
        assertTrue("${line.size / 2} points", line.size / 2 in 15..25)
        // The last point stays, so the line ends where it should.
        assertEquals(frame.x(dense.points.last()), line[line.size - 2], 1e-3f)
    }

    @Test
    fun aSketchFailsWholeWhenATileFails() {
        val http = FakeHttp(HttpResponse(200, """{"tiles":["https://t.example/{z}/{x}/{y}.pbf"]}"""))
        http.bytes = { url -> if (url.endsWith("/8415/5384.pbf")) BytesResponse(500, ByteArray(0)) else BytesResponse(200, ByteArray(0)) }
        assertThrows(StreetsException::class.java) { runBlocking { TileStreets(http).sketch(Sketch.tiles(frame(walk))) } }
    }

    private fun fixture(x: Int, y: Int) = javaClass.getResource("/tiles/openfreemap-sketch-14-$x-$y.pbf")!!.readBytes()

    /** A line [metres] long due east from Dam. */
    private fun eastward(metres: Double): List<LatLon> {
        val dam = LatLon(52.3731, 4.8926)
        return listOf(dam, LatLon(dam.lat, dam.lon + metres / (111_195.08 * cos(Math.toRadians(dam.lat)))))
    }

    /** Whether [p] lies inside the ring [ring] (even-odd rule). */
    private fun contains(ring: List<LatLon>, p: LatLon): Boolean {
        var inside = false
        var j = ring.lastIndex
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[j]
            if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) inside = !inside
            j = i
        }
        return inside
    }
}
