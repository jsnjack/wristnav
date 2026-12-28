package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.FeelLog
import io.github.jsnjack.wristnav.transit.LineTimes
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.Stop
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.watch.WatchMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

/** What the phone learns from rides: the seconds between stops, and the log of what the watch felt. */
class LineTimesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val start = Instant.parse("2026-12-28T20:00:00Z")

    /** Zuid, De Pijp after 2 minutes, Rokin after 5. */
    private fun ride(leaves: Instant = start, live: Boolean = false) = RideLeg(
        stop("Zuid"), stop("Rokin"), emptyList(), leaves, leaves.plusSeconds(300), TransitKind.METRO, "52", "Noord", "GVB",
        colour = null, stops = listOf(stop("De Pijp").copy(arrival = leaves.plusSeconds(120))), realTime = live,
    )

    private fun stop(name: String) = Stop(name, LatLon(52.37, 4.89))

    private fun RideLeg.seconds() = (stops.map { it.arrival!! } + end).map { it.epochSecond - start.epochSecond }

    @Test
    fun threeRidesCorrectTheTimetable() {
        var stored = ""
        val times = LineTimes { stored = it }
        times.learn(ride(), 0, 95)
        times.learn(ride(), 0, 150)
        assertEquals(listOf(120L, 300L), times.timed(ride()).seconds())
        times.learn(ride(), 0, 101)
        // The middle one of three: one wrong press does not count.
        assertEquals(listOf(101L, 300L), times.timed(ride()).seconds())
        assertEquals(listOf(101L, 300L), LineTimes(stored).timed(ride()).seconds())
        // The operator's live times are better.
        val live = ride(live = true)
        assertSame(live, times.timed(live))
    }

    @Test
    fun aDelayIsNotTheLinesTime() {
        val times = LineTimes()
        repeat(3) { times.learn(ride(), 0, 400) }
        repeat(3) { times.learn(ride(), 1, 0) }
        assertEquals(listOf(120L, 300L), times.timed(ride()).seconds())
        // Learned times that would run backwards change nothing.
        repeat(3) { times.learn(ride(), 0, 205) }
        repeat(3) { times.learn(ride(), 1, 215) }
        repeat(3) { times.learn(ride().copy(end = start.plusSeconds(200)), 1, 200) }
        val timed = times.timed(ride()).seconds()
        assertTrue(timed == listOf(120L, 300L) || timed[0] < timed[1])
    }

    @Test
    fun theFeelLogKeepsTheLatestAndNoNames() {
        val file = File(folder.root, FeelLog.NAME)
        val log = FeelLog({ file }, CoroutineScope(Dispatchers.Unconfined), Dispatchers.Unconfined, maxBytes = 600)
        repeat(20) { log.add(WatchMessage.Feel(5, 0, 1000L + it, 101325, "AAEC", listOf(listOf(1000L, 1L, 2L)))) }
        assertTrue(file.length() <= 600)
        assertEquals("""{"rs":5,"ride":0,"at":1019,"p":101325,"d":"AAEC","ev":[[1000,1,2]]}""", file.readLines().last())
    }
}
