package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.FreeNames
import io.github.jsnjack.wristnav.history.HistoryBook
import io.github.jsnjack.wristnav.history.HistoryRecorder
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.history.JourneyStore
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.Favourite
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces
import io.github.jsnjack.wristnav.search.SavedRoute
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** Names for free rides and walks in History (history.FreeNames). */
class FreeNamesTest {
    // Grid metres: east, then north.
    private val home = at(0.0, 0.0)
    private val work = at(3000.0, 1000.0)
    private val dentist = at(2500.0, 1500.0)
    private val elsewhere = at(4000.0, -2000.0)

    private var places = SavedPlaces(
        favourites = listOf(
            Favourite(FavouriteKind.HOME, Place("Kees Broekmanstraat 12", home)),
            Favourite(FavouriteKind.WORK, Place("Herengracht 1", work)),
        ),
    )

    /** The map's areas: Oud-West west of x = 2000, Centrum east of it, none south of the origin. */
    private val areas = mutableListOf<LatLon>()
    private val names = FreeNames(
        places = { places },
        area = { p ->
            areas.add(p)
            val point = Fixtures.GRID.toPoint(p)
            when {
                point.y < -1000 -> null
                point.x < 2000 -> "Oud-West"
                else -> "Centrum"
            }
        },
        words = FreeNames.Words("Home", "Work", "%1\$s → %2\$s", "To %1\$s", "From %1\$s", "Loop from %1\$s", "In %1\$s"),
    )

    /** From [a] to [b] in 100 m steps, as the watch records a way. */
    private fun line(a: LatLon, b: LatLon): List<LatLon> {
        val steps = 40
        return (0..steps).map { LatLon(a.lat + (b.lat - a.lat) * it / steps, a.lon + (b.lon - a.lon) * it / steps) }
    }

    private fun ride(vararg points: LatLon) =
        Journey(1, Instant.EPOCH, TravelMode.CYCLE, Place("", points.last()), walked = listOf(points.toList()))

    @Test
    fun savedPlacesNameBothEnds() = runBlocking {
        assertEquals("Home → Work", names.of(ride(at(40.0, 60.0), at(1500.0, 500.0), at(3050.0, 980.0))))
        // No area is asked for where a saved place answers.
        assertTrue(areas.isEmpty())
    }

    @Test
    fun aPlaceWithoutASavedNameGivesItsArea() = runBlocking {
        assertEquals("Home → Centrum", names.of(ride(home, dentist)))
        assertEquals("Centrum → Work", names.of(ride(dentist, work)))
        // Both ends in one area.
        assertEquals("In Centrum", names.of(ride(dentist, at(2400.0, 900.0))))
    }

    @Test
    fun aRecentDestinationOrASavedRouteNamesAPlace() = runBlocking {
        places = places.copy(recents = listOf(Place("Florens Tandartsen", dentist)))
        assertEquals("Home → Florens Tandartsen", names.of(ride(home, at(2470.0, 1540.0))))
        places = places.copy(recents = emptyList(), routes = listOf(SavedRoute(null, Place("Tandarts", dentist), TravelMode.CYCLE)))
        assertEquals("Tandarts → Work", names.of(ride(dentist, work)))
    }

    @Test
    fun aRideBackToItsStartIsALoop() = runBlocking {
        assertEquals("Loop from Home", names.of(ride(home, at(2000.0, 2000.0), at(60.0, 80.0))))
        assertEquals("In Centrum", names.of(ride(dentist, at(500.0, 500.0), at(2520.0, 1540.0))))
    }

    @Test
    fun withoutAPlaceOrAnAreaAtOneEndTheOtherNamesIt() = runBlocking {
        assertEquals("To Work", names.of(ride(elsewhere, work)))
        assertEquals("From Home", names.of(ride(home, elsewhere)))
        assertNull(names.of(ride(elsewhere, at(3000.0, -2000.0))))
    }

    @Test
    fun onlyFreeJourneysWithoutANameAreNamed() {
        val free = ride(home, work)
        assertTrue(names.wanted(free))
        assertFalse(names.wanted(free.copy(title = "Dentist")))
        assertFalse(names.wanted(free.copy(destination = Place("Cafe", work))))
        assertFalse(names.wanted(free.copy(mode = TravelMode.TRANSIT)))
        assertFalse(names.wanted(free.copy(walked = emptyList())))
    }

    @Test
    fun aFreeRideIsNamedOnceHistoryHasItAndTheWatchHeardSo() = runBlocking {
        val store = object : JourneyStore {
            override fun load() = emptyList<Journey>()

            override fun save(journey: Journey) {}

            override fun delete(id: Long) {}
        }
        val book = HistoryBook(store, { Instant.EPOCH }, Dispatchers.Unconfined)
        val recorder = HistoryRecorder(book, CoroutineScope(Dispatchers.Unconfined), names)
        val start = Instant.parse("2026-12-21T07:38:00Z")
        val summary = WatchSummary(
            routeIds = emptyList(), destination = "", start = start, end = start.plusSeconds(1500), distanceMetres = 8200.0,
            timerSeconds = 1500, aboardSeconds = 0, averageHeartRate = 130, maxHeartRate = 140, ascentMetres = null,
            arrived = null, ride = true, keptOnGarmin = false, track = line(home, work),
        )
        var told = false
        recorder.ended(summary) { told = true }
        assertTrue(told)
        assertEquals("Home → Work", book.journeys.value.single().name)
        // A name the walker gives later stays.
        book.rename(book.journeys.value.single().id, "Commute")
        book.nameFree(book.journeys.value.single().id, "Home → Work")
        assertEquals("Commute", book.journeys.value.single().name)
    }
}
