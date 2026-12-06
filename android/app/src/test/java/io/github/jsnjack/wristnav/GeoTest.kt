package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.geo.Simplify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GeoTest {
    @Test
    fun gridMatchesTheWatchProjection() {
        // The same numbers as projectionRoundTripsDegrees in watch/source/test/BasicsTest.mc.
        val grid = Grid(LatLon(52.3676, 4.9041))
        val p = grid.toPoint(LatLon(52.3700, 4.9100))
        assertEquals(266.87, p.y, 0.01)
        assertEquals(400.7, p.x, 0.5)
        val back = grid.toLatLon(p)
        assertEquals(52.3700, back.lat, 1e-9)
        assertEquals(4.9100, back.lon, 1e-9)
    }

    @Test
    fun gridAgreesWithGreatCircleDistanceOnAWalk() {
        val a = LatLon(52.3676, 4.9041)
        val b = LatLon(52.3790, 4.8990)
        val grid = Grid(a)
        assertEquals(Geometry.metres(a, b), Geometry.distance(Point(0.0, 0.0), grid.toPoint(b)), 1.0)
    }

    @Test
    fun decodesGooglesPolylineExample() {
        val points = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(listOf(LatLon(38.5, -120.2), LatLon(40.7, -120.95), LatLon(43.252, -126.453)), points)
    }

    @Test
    fun polylineRoundTripsAtPrecisionSix() {
        val points = listOf(LatLon(52.367601, 4.904101), LatLon(52.367012, -4.9), LatLon(-33.9, 151.2))
        assertEquals(points, Polyline.decode(Polyline.encode(points, 6), 6))
    }

    @Test
    fun rejectsATruncatedPolyline() {
        assertThrows(IllegalArgumentException::class.java) { Polyline.decode("_p~iF~ps|", 5) }
    }

    @Test
    fun simplifyDropsStraightPointsAndKeepsCornersAndTurns() {
        val line = listOf(Point(0.0, 0.0), Point(0.0, 10.0), Point(0.0, 20.0), Point(0.3, 30.0), Point(10.0, 30.0), Point(20.0, 30.0))
        assertEquals(listOf(0, 3, 5), Simplify.indices(line, 1.0))
        assertEquals(listOf(0, 1, 3, 5), Simplify.indices(line, 1.0, keep = setOf(1)))
    }

    @Test
    fun distanceToLineUsesTheNearestSegment() {
        val line = listOf(Point(0.0, 0.0), Point(0.0, 100.0), Point(100.0, 100.0))
        assertEquals(10.0, Geometry.distanceToLine(Point(50.0, 110.0), line), 1e-9)
        assertEquals(5.0, Geometry.distanceToLine(Point(-3.0, -4.0), line), 1e-9)
    }
}
