package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** A public transport trip as one route for the watch, from Transitous's real answers (TransitousTest). */
class TripRouteTest {
    private fun page(name: String) = Transitous.parse(javaClass.getResource("/routes/$name")!!.readText())

    private val metro = page("transitous-rijks-noorderpark.json").trips.first()

    @Test
    fun aRideBecomesABoardAndAGetOffTurnWithItsStopsBetween() {
        val route = TripRoute.of(metro)
        val board = route.turns.single { it.code == TurnCode.BOARD }
        val alight = route.turns.single { it.code == TurnCode.ALIGHT }
        assertEquals("52 to Noord", board.name)
        assertEquals("Noorderpark", alight.name)
        assertEquals(TurnCode.ARRIVE, route.turns.last().code)
        assertEquals(route.points.size - 1, route.turns.last().index)
        assertEquals(route.turns.map { it.index }.sorted(), route.turns.map { it.index })

        val ride = route.rides.single()
        assertEquals(board.index, ride.board)
        assertEquals(alight.index, ride.alight)
        assertEquals("52", ride.line)
        assertEquals("2", ride.platform)
        assertEquals(0xFF00ADEF.toInt(), ride.colour)
        assertEquals(Instant.parse("2026-12-11T09:11:00Z"), ride.departs)
        assertEquals(Instant.parse("2026-12-11T09:16:00Z"), ride.arrives)
        assertEquals(listOf("Rokin", "Centraal Station", "Noorderpark"), ride.stops.map { it.name })
        val indices = listOf(ride.board) + ride.stops.map { it.index }
        assertEquals(indices.sorted().distinct(), indices)
        assertEquals(ride.alight, ride.stops.last().index)
        // The walking legs keep their bends as turns, on either side of the ride.
        assertTrue(route.turns.any { !it.code.isTransit && it.code != TurnCode.ARRIVE && it.index < ride.board })
        assertTrue(route.turns.any { !it.code.isTransit && it.code != TurnCode.ARRIVE && it.index > ride.alight })
        assertEquals(25.0 * 60, route.durationSeconds, 0.0)
    }

    @Test
    fun theWatchGetsTheDeparturesWithTheirStopsOnTheRide() {
        val route = TripRoute.of(metro)
        val ride = route.rides.single()
        val planned = metro.rides.single().copy(tripId = "planned")
        // The next metro, live and on the other platform, and an express that skips the stops between.
        val next = planned.copy(
            tripId = "next", start = planned.start.plusSeconds(360), end = planned.end.plusSeconds(420), realTime = true,
            from = planned.from.copy(platform = "1"),
        )
        val express = planned.copy(tripId = "express", line = "Express 12", stops = emptyList(), colour = null, headsign = "")
        val message = Protocol.departuresMessage(7, 0, route, ride, listOf(planned, next, express))
        assertEquals(listOf("deps", 7, 0), listOf(message["t"], message["id"], message["ride"]))

        val patterns = message["stops"] as List<*>
        // The first two share their stops, which travel once.
        assertEquals(2, patterns.size)
        val stops = (patterns[0] as List<*>).map { it as List<*> }
        assertEquals(listOf("Rokin", "Centraal Station", "Noorderpark"), stops.map { it[0] })
        val parts = stops.map { it[1] as Int }
        assertEquals(parts.sorted().distinct(), parts)
        assertEquals(1000, parts.last())
        assertTrue(parts.first() in 50..400)
        assertEquals(listOf(listOf("Noorderpark", 1000)), patterns[1])

        val list = (message["list"] as List<*>).map { it as List<*> }
        assertEquals(
            listOf(Protocol.key("next"), TransitKind.METRO.code, "52", "Noord", 0x00ADEF, "1", next.start.epochSecond.toInt(), 1, 0),
            list[1].take(9),
        )
        assertEquals(next.end.epochSecond.toInt(), (list[1][9] as List<*>).last())
        assertEquals(3, (list[1][9] as List<*>).size)
        assertEquals(listOf("Express ", "", -1), listOf(list[2][2], list[2][3], list[2][4]))
        assertEquals(1, list[2][8])
        assertEquals(-1, Protocol.key(null))
    }

    @Test
    fun aWalkOnlyTripHasNoRides() {
        val walk = page("transitous-dam-centraal.json").trips.first()
        val route = TripRoute.of(walk)
        assertTrue(route.rides.isEmpty())
        assertFalse(route.turns.any { it.code.isTransit })
    }

    @Test
    fun theWatchGetsTheRidesOnTheSimplifiedRoute() {
        val route = TripRoute.of(metro)
        val grid = Grid(route.points.first())
        val watchRoute = Protocol.watchRoute(route, grid)
        assertTrue(watchRoute.points.size < route.points.size)
        val ride = watchRoute.rides.single()
        val original = route.rides.single()
        // The same places, at their new indices.
        val at = { i: Int -> watchRoute.points[i] }
        val was = { i: Int -> grid.toPoint(route.points[i]).let { Math.round(it.x).toInt() to Math.round(it.y).toInt() } }
        assertEquals(was(original.board), at(ride.board))
        assertEquals(was(original.alight), at(ride.alight))
        assertEquals(original.stops.map { was(it.index) }, ride.stops.map { at(it.index) })

        val message = Protocol.routeMessage(7, -1, grid, watchRoute, "Noorderpark", WatchConfig())
        val legs = message["legs"] as List<*>
        val entry = legs.single() as List<*>
        assertEquals(listOf(ride.board, ride.alight, "52", "Noord", 0x00ADEF, "2"), entry.take(6))
        assertEquals(Instant.parse("2026-12-11T09:11:00Z").epochSecond.toInt(), entry[6])
        assertEquals(Instant.parse("2026-12-11T09:16:00Z").epochSecond.toInt(), entry[7])
        assertEquals(listOf(ride.stops[0].index, "Rokin", Instant.parse("2026-12-11T09:12:00Z").epochSecond.toInt()), (entry[8] as List<*>)[0])
        assertEquals(listOf(Protocol.key(metro.rides.single().tripId), "Vijzelgracht", TransitKind.METRO.code, 0), entry.drop(9))
        // A board and a get-off turn travel with the codes 9 and 10.
        val codes = (message["turns"] as List<*>).map { (it as List<*>)[1] }
        assertTrue(codes.containsAll(listOf(9, 10)))

        val walk = TripRoute.of(page("transitous-dam-centraal.json").trips.first())
        assertFalse(Protocol.routeMessage(8, -1, grid, Protocol.watchRoute(walk, grid), "Centraal", WatchConfig()).containsKey("legs"))
    }
}
