package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.GRID
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.track.TrackRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class TrackRouteTest {
    /** Points every [step] metres along the corners given. */
    private fun line(vararg corners: Pair<Double, Double>, step: Double = 5.0): List<Point> {
        val out = ArrayList<Point>()
        for (i in 0 until corners.size - 1) {
            val (ax, ay) = corners[i]
            val (bx, by) = corners[i + 1]
            val n = maxOf(1, (Math.hypot(bx - ax, by - ay) / step).toInt())
            for (k in 0 until n) out.add(Point(ax + (bx - ax) * k / n, ay + (by - ay) * k / n))
        }
        out.add(Point(corners.last().first, corners.last().second))
        return out
    }

    private fun way(vararg corners: Pair<Double, Double>) = corners.map { Point(it.first, it.second) }

    @Test
    fun findsTheTurnAtACornerAndNoneAlongAStraight() {
        val points = line(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0)
        val turns = TrackRoute.bends(points)
        assertEquals(1, turns.size)
        assertEquals(TurnCode.RIGHT, turns[0].code)
        assertEquals(Point(0.0, 200.0), points[turns[0].index])
    }

    @Test
    fun aCurveDrawnWithManyPointsIsOneTurn() {
        // A quarter circle of 15 m radius from north to east, between straights.
        val curve = (0..9).map { k ->
            val a = Math.PI / 2 * k / 9
            (15.0 - 15.0 * cos(a)) to (100.0 + 15.0 * sin(a))
        }
        val points = line(0.0 to 0.0, *curve.toTypedArray(), 215.0 to 115.0, step = 3.0)
        val turns = TrackRoute.bends(points)
        assertEquals(listOf(TurnCode.RIGHT), turns.map { it.code })
    }

    @Test
    fun keepsATurnAtAJunctionAndDropsABendOfOnePath() {
        val points = line(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0, 200.0 to 400.0, step = 5.0)
        val turns = TrackRoute.bends(points)
        assertEquals(2, turns.size)
        // The path the track follows bends at both corners; at the first a street goes on north.
        val ways = listOf(
            way(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0, 200.0 to 400.0),
            way(0.0 to 200.0, 0.0 to 300.0),
        )
        val kept = TrackRoute.atJunctions(points, turns, ways)
        assertEquals(listOf(turns[0]), kept)
    }

    @Test
    fun keepsTheTurnWhereTheTrackLeavesTheMappedPath() {
        // The path bends east, but the track goes on north across a field.
        val points = line(0.0 to 0.0, 0.0 to 200.0, -150.0 to 260.0, step = 5.0)
        val turns = TrackRoute.bends(points)
        val ways = listOf(way(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0))
        assertEquals(turns, TrackRoute.atJunctions(points, turns, ways))
    }

    @Test
    fun keepsEveryTurnWhereNoStreetsAreKnown() {
        val points = line(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0)
        val turns = TrackRoute.bends(points)
        assertEquals(turns, TrackRoute.atJunctions(points, turns, emptyList()))
        assertEquals(turns, TrackRoute.atJunctions(points, turns, listOf(way(5000.0 to 0.0, 5000.0 to 100.0))))
    }

    @Test
    fun joinsALoopAtItsStartRatherThanItsEnd() {
        val loop = line(0.0 to 0.0, 0.0 to 300.0, 300.0 to 300.0, 300.0 to 0.0, 0.0 to 0.0)
        assertEquals(0, TrackRoute.joinIndex(loop, Point(3.0, 2.0), null))
    }

    @Test
    fun joinsAnOutAndBackTrackOnTheLegTheWalkerIsOn() {
        val outAndBack = line(0.0 to 0.0, 0.0 to 400.0, 0.0 to 0.0)
        // 300 m north, walking south: on the way back.
        val index = TrackRoute.joinIndex(outAndBack, Point(8.0, 300.0), 180)
        assertTrue("joined at ${outAndBack[index]}", index > outAndBack.size / 2)
        assertEquals(300.0, outAndBack[index].y, 5.0)
        // Walking north: on the way out.
        assertTrue(TrackRoute.joinIndex(outAndBack, Point(8.0, 300.0), 0) < outAndBack.size / 2)
    }

    @Test
    fun neverJoinsBehindTheLastJoinPoint() {
        val points = line(0.0 to 0.0, 0.0 to 400.0)
        assertEquals(40, TrackRoute.joinIndex(points, Point(0.0, 10.0), null, from = 40))
    }

    @Test
    fun aLeadInMeetsTheTrackWithATurnAndTheTrackTurnsFollow() {
        val track = line(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0).map(GRID::toLatLon)
        val onGrid = track.map(GRID::toPoint)
        val turns = TrackRoute.bends(onGrid)
        // The walker comes from the west along y = 100 and joins the track going north.
        val index = TrackRoute.joinIndex(onGrid, Point(-100.0, 100.0), null)
        val leadIn = WalkRoute(listOf(at(-100.0, 100.0), at(-50.0, 100.0), onGrid[index].let { GRID.toLatLon(it) }),
            listOf(Turn(2, TurnCode.ARRIVE, "")), 100.0, 72.0, Provider.BROUTER)
        val route = TrackRoute.join(track, turns, index, leadIn, TravelMode.WALK.speed, GRID)
        assertEquals(at(-100.0, 100.0), route.points.first())
        assertEquals(track.last(), route.points.last())
        assertEquals(listOf(TurnCode.LEFT, TurnCode.RIGHT, TurnCode.ARRIVE), route.turns.map { it.code })
        assertEquals(400.0, route.distanceMetres, 1.0)
        assertEquals(Provider.BROUTER, route.provider)
        // The track's corner keeps its place in the joined route.
        assertEquals(Point(0.0, 200.0), GRID.toPoint(route.points[route.turns[1].index]).let { Point(Math.round(it.x).toDouble(), Math.round(it.y).toDouble()) })
    }

    @Test
    fun withoutALeadInTheRouteIsTheRestOfTheTrack() {
        val track = line(0.0 to 0.0, 0.0 to 200.0, 200.0 to 200.0).map(GRID::toLatLon)
        val onGrid = track.map(GRID::toPoint)
        val turns = TrackRoute.bends(onGrid)
        val route = TrackRoute.join(track, turns, 10, null, TravelMode.WALK.speed, GRID)
        assertEquals(track[10], route.points.first())
        assertEquals(350.0, route.distanceMetres, 1.0)
        assertEquals(350.0 / TravelMode.WALK.speed, route.durationSeconds, 1.0)
        assertNull(route.provider)
        assertEquals(listOf(TurnCode.RIGHT, TurnCode.ARRIVE), route.turns.map { it.code })
    }
}
