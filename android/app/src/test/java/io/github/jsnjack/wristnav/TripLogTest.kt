package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.TripLog
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.watch.WatchSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** What the log says of plans and journeys: enough to learn from, and no place. */
class TripLogTest {
    private val words = TripLog { ZoneId.of("Europe/Amsterdam") }
    private val page = Transitous.parse(javaClass.getResource("/routes/transitous-rijks-noorderpark.json")!!.readText())

    @Test
    fun everyTripOfferedHasItsLegsAndTimes() {
        val lines = words.trips(page)
        assertEquals(page.trips.size, lines.size)
        assertTrue(lines.first(), Regex("""METRO 10:11:00 (live|timetable) to 10:16:00, \d+ stops""").containsMatchIn(lines.first()))
        assertTrue(lines.first(), lines.first().startsWith("trip 1 of ${page.trips.size}"))
    }

    @Test
    fun noLineHoldsANameOrAPosition() {
        val trip = page.trips.first()
        val route = TripRoute.of(trip)
        val text = (words.trips(page) + words.route(route) { a, b -> (b - a).toDouble() } + words.departures(page.trips.flatMap { it.rides })).joinToString("\n")
        val names = page.trips.flatMap { t -> t.rides.flatMap { r -> listOf(r.from.name, r.to.name, r.headsign) + r.stops.map { it.name } } }
        names.filter { it.isNotEmpty() }.forEach { assertFalse("$it in the log", it in text) }
        assertFalse(text, Regex("""\d{1,2}\.\d{3,}""").containsMatchIn(text))
    }

    @Test
    fun latenessSaysWhichWay() {
        val due = Instant.parse("2026-12-31T17:28:00Z")
        assertEquals("130 s after the expected 18:28:00", words.lateness(due.plusSeconds(130), due))
        assertEquals("20 s before the expected 18:28:00", words.lateness(due.minusSeconds(20), due))
        assertEquals("no expected time", words.lateness(due, null))
    }

    @Test
    fun aJourneyIsComparedWithItsRoute() {
        val start = Instant.parse("2026-12-31T17:27:38Z")
        val summary = WatchSummary(
            routeIds = listOf(414), destination = "Noorderpark", start = start, end = start.plusSeconds(1072), distanceMetres = 500.0,
            timerSeconds = 400, aboardSeconds = 600, averageHeartRate = null, maxHeartRate = null, ascentMetres = null,
            arrived = start.plusSeconds(1000), ride = false, keptOnGarmin = true, track = emptyList(),
        )
        val text = words.ended(summary, TripRoute.of(page.trips.first()), 1)
        assertTrue(text, text.startsWith("walk 18:27:38 to 18:45:30, 0.50 km in 6.7 min, 4.5 km/h, aboard 10.0 min, arrived 18:44:18, 1 reroutes, last route "))
        assertFalse(text, "Noorderpark" in text)
        assertFalse(words.ended(summary, null, 0).contains("last route"))
    }

    @Test
    fun theRoutesPositionsHaveTheTurnNumbersOfTheWatchsAlerts() {
        val route = TripRoute.of(page.trips.first())
        val lines = words.positions(414, route)
        assertEquals((route.points.size + 99) / 100 + route.turns.size, lines.size)
        val third = route.turns[2]
        assertTrue("route 414 turn 2 ${third.code}: ${words.position(route.points[third.index])}" in lines)
        assertEquals(route.points.size, lines.filter { "from point" in it }.sumOf { it.substringAfter(": ").split(" ").size })
    }
}
