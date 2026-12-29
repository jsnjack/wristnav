package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.transit.LivePlatforms
import io.github.jsnjack.wristnav.transit.OpenOv
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.Stop
import io.github.jsnjack.wristnav.transit.TransitKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/**
 * Changed platforms, from five trains of OpenOV's real answer of 29 December
 * 2026 (openov-trains.pb). That evening the S43 left Zuid from platform 2 and
 * not 1, and the IC32 Utrecht from 15 and not 19; the planner had the planned ones.
 */
class LivePlatformsTest {
    private val feed = javaClass.getResource("/routes/openov-trains.pb")!!.readBytes()
    private val start = Instant.parse("2026-12-29T17:33:00Z")

    private fun train(trip: String, stop: String, platform: String, kind: TransitKind = TransitKind.TRAIN, leaves: Instant = start) = RideLeg(
        Stop("From", LatLon(52.34, 4.87), id = stop, platform = platform), Stop("To", LatLon(52.37, 5.22)), emptyList(),
        leaves, leaves.plusSeconds(600), kind, "S43", "Lelystad Centrum", "NS", colour = null, stops = emptyList(), realTime = true, tripId = trip,
    )

    private val s43 = train("20261229_17:40_nl-OpenOV_399192190", "nl-OpenOV_2992208", "1")

    @Test
    fun aTrainGetsThePlatformItReallyLeavesFrom() {
        val changes = OpenOv.parse(feed)
        assertEquals("2", changes.applied(s43).from.platform)
        assertEquals("15", changes.applied(train("20261229_17:03_nl-OpenOV_399182784", "nl-OpenOV_2994000", "19")).from.platform)
        // Everything else about it stays.
        assertEquals(s43, changes.applied(s43).let { it.copy(from = it.from.copy(platform = "1")) })
    }

    @Test
    fun aChangeNeverReachesAnotherTrain() {
        val changes = OpenOv.parse(feed)
        for (other in listOf(
            // The same train tomorrow, another planned platform, another station, a train the feed has not, a metro, no trip.
            s43.copy(tripId = "20261230_17:40_nl-OpenOV_399192190"),
            train(s43.tripId!!, "nl-OpenOV_2992208", "3"),
            train(s43.tripId!!, "nl-OpenOV_2994000", "1"),
            train("20261229_17:40_nl-OpenOV_1", "nl-OpenOV_2992208", "1"),
            s43.copy(kind = TransitKind.METRO),
            s43.copy(tripId = null),
            s43.copy(tripId = "20261229_17:40_de-DELFI_399192190"),
        )) assertSame(other, changes.applied(other))
    }

    @Test
    fun somethingElseThanTheFeedIsAFailure() {
        assertThrows(IOException::class.java) { OpenOv.parse("<html>moved</html>".toByteArray()) }
        assertThrows(IOException::class.java) { OpenOv.parse(feed.copyOf(feed.size - 7)) }
        assertThrows(IOException::class.java) { runBlocking { OpenOv(FakeHttp()).read() } }
    }

    @Test
    fun theFeedIsReadOnlyForATrainThatLeavesSoonAndNotTooOften() = runBlocking {
        var time = 0L
        val http = FakeHttp().apply { bytes = { BytesResponse(200, feed) } }
        val platforms = LivePlatforms(OpenOv(http), { time }, { start.minusSeconds(900) })
        assertEquals(listOf(s43), platforms.applied(listOf(s43)))
        // A metro, a German train, one that leaves in 21 minutes and one that left.
        assertFalse(platforms.refresh(listOf(s43.copy(kind = TransitKind.METRO), s43.copy(tripId = "20261229_17:40_de-DELFI_1"))))
        assertFalse(platforms.refresh(listOf(s43.copy(start = start.plusSeconds(360)), s43.copy(start = start.minusSeconds(1000)))))
        assertEquals(0, http.requests.size)

        assertTrue(platforms.refresh(listOf(s43)))
        assertEquals("2", platforms.applied(listOf(s43)).single().from.platform)
        time = 60_000
        assertFalse(platforms.refresh(listOf(s43)))
        time = 120_000
        // Without an answer the last changes stand, and the next try waits too.
        http.bytes = { BytesResponse(503, ByteArray(0)) }
        assertFalse(platforms.refresh(listOf(s43)))
        assertFalse(platforms.refresh(listOf(s43)))
        assertEquals("2", platforms.applied(listOf(s43)).single().from.platform)
        assertEquals(listOf(OpenOv.URL, OpenOv.URL), http.requests)
    }
}
