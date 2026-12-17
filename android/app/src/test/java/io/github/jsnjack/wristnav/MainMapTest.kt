package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.NextRoute
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.ui.MainUi
import io.github.jsnjack.wristnav.ui.mapModel
import io.github.jsnjack.wristnav.watch.WatchSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What the main screen's map draws. */
class MainMapTest {
    private val route = Fixtures.lRoute()
    private val arrived = MainUi(NavState(Phase.ARRIVED, Place("Cafe", route.points.last()), route, reroutes = 1, mode = TravelMode.CYCLE))

    private fun ended(vararg track: Pair<Double, Double>) = WatchSummary(
        listOf(1, 2), "Cafe", Instant.ofEpochSecond(1_765_215_000), Instant.ofEpochSecond(1_765_217_000), 2310.0, 1864, 0,
        112, 141, 4, Instant.ofEpochSecond(1_765_216_900), ride = true, keptOnGarmin = false, track = track.map { at(it.first, it.second) },
    )

    @Test
    fun theArrivalShowsTheWholeWayOnceTheWalkEnds() {
        // Until then the phone knows only the route, here the part after a reroute.
        assertEquals(route.points, arrived.mapModel().route)
        assertTrue(arrived.mapModel().walked.isEmpty())

        val ended = ended(-900.0 to 0.0, -600.0 to 0.0, -300.0 to 0.0, 0.0 to 0.0)
        val map = arrived.copy(nav = arrived.nav.copy(ended = ended)).mapModel()
        assertNull(map.route)
        assertEquals(listOf(ended.track), map.walked)
        assertEquals(ended.track, map.lines)
        assertEquals(route.points.last(), map.destination)
        assertTrue(map.ride)
    }

    @Test
    fun aChosenStartHasItsMarkAndLeavesTheWalkerOutOfTheView() {
        val start = Place("Station", route.points.first())
        val here = at(90_000.0, 0.0)
        val ui = MainUi(NavState(Phase.PREVIEW, Place("Cafe", route.points.last()), route, from = start), here = here)
        assertEquals(start.position, ui.mapModel().start)
        assertFalse(ui.mapModel().fitsHere)
        // From the phone's position there is no mark of its own, and the walker belongs in the view.
        val fromHere = ui.copy(nav = ui.nav.copy(from = null)).mapModel()
        assertNull(fromHere.start)
        assertTrue(fromHere.fitsHere)
    }

    @Test
    fun onTheWayToTheStartTheRouteFromThereShowsToo() {
        val next = NextRoute(Place("Cafe", route.points.last()), route, TravelMode.WALK)
        val toStart = route.copy(points = listOf(at(-500.0, 0.0), route.points.first()))
        val map = MainUi(NavState(Phase.NAVIGATING, Place("Station", route.points.first()), toStart, next = next)).mapModel()
        assertEquals(toStart.points, map.route)
        assertEquals(route.points, map.planned)
    }

    @Test
    fun theArrivalKeepsTheRouteWhenTheWatchHadNoTrack() {
        val map = arrived.copy(nav = arrived.nav.copy(ended = ended())).mapModel()
        assertEquals(route.points, map.route)
        assertTrue(map.walked.isEmpty())
    }
}
