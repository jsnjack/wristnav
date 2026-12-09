package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.route.BRouter
import io.github.jsnjack.wristnav.route.Roundabout
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.streets.StreetNames
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.VectorTile
import org.junit.Assert.assertEquals
import org.junit.Test

class StreetNamesTest {
    /** North 100 m, then right and east 100 m. */
    private val route = (0..10).map { Point(0.0, it * 10.0) } + (1..10).map { Point(it * 10.0, 100.0) }
    private val right = Turn(10, TurnCode.RIGHT, "")

    private fun line(name: String, vararg points: Pair<Double, Double>) =
        StreetNames.Line(name, points.map { (x, y) -> Point(x, y) })

    /**
     * The street the walker turns into, not the one left behind, nor one
     * that crosses the new street near the turn: that one lies close to the
     * route but runs across it.
     */
    @Test
    fun namesTheStreetTheTurnLeadsInto() {
        val lines = listOf(
            line("Noord", 0.0 to -50.0, 0.0 to 200.0),
            line("Kruis", 25.0 to 0.0, 25.0 to 200.0),
            line("Oost", -50.0 to 100.0, 200.0 to 100.0),
        )
        assertEquals("Oost", StreetNames.name(route, listOf(right), lines).single().name)
        assertEquals("", StreetNames.name(route, listOf(right), lines.take(2)).single().name)
    }

    @Test
    fun prefersTheNearestOfTwoAlongTheRoute() {
        val lines = listOf(line("Ventweg", 0.0 to 110.0, 200.0 to 110.0), line("Oost", 200.0 to 101.0, 0.0 to 101.0))
        assertEquals("Oost", StreetNames.name(route, listOf(right), lines).single().name)
    }

    @Test
    fun keepsNamesAndAddsTheStreetToABareExit() {
        val lines = listOf(line("Oost", -50.0 to 100.0, 200.0 to 100.0))
        val turns = listOf(
            Turn(10, TurnCode.RIGHT, "Lindenstraat"),
            Turn(10, TurnCode.RIGHT, "Exit 2", Roundabout(2)),
            Turn(10, TurnCode.RIGHT, "Exit 2 · Overtoom", Roundabout(2)),
            Turn(20, TurnCode.ARRIVE, ""),
        )
        assertEquals(
            listOf("Lindenstraat", "Exit 2 · Oost", "Exit 2 · Overtoom", ""),
            StreetNames.name(route, turns, lines).map { it.name },
        )
    }

    /**
     * BRouter's real walk from Dam to Centraal, with OpenFreeMap's real names
     * around it: the two turns at Dam lead onto Damrak. The others, at the
     * station, are on paths that have no name, and OSRM and Valhalla give
     * them none either (the dam-centraal route fixtures).
     */
    @Test
    fun brouterTurnsGetTheirNamesFromTheTile() {
        val data = VectorTile.read(javaClass.getResource("/tiles/openfreemap-dam-14-8414-5384.pbf")!!.readBytes(), Tile(8414, 5384))
        assertEquals(685, data.names.size)
        assertEquals(389, data.names.map { it.name }.distinct().size)
        val route = BRouter.parse(javaClass.getResource("/routes/brouter-dam-centraal.json")!!.readText())
        val grid = Grid(route.points.first())
        val named = StreetNames.name(route.points.map(grid::toPoint), route.turns, StreetNames.onGrid(data.names, grid))
        assertEquals(listOf("Damrak", "Damrak", "", "", "", "", ""), named.map { it.name })
    }
}
