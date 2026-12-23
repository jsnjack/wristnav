package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.PhoneGps
import io.github.jsnjack.wristnav.nav.WatchChannel
import io.github.jsnjack.wristnav.watch.PhoneFix
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class PhoneGpsTest {
    private val sent = ArrayList<Map<String, Any>>()
    private var delivered: () -> Unit = {}
    private val watch = object : WatchChannel {
        override fun send(message: Map<String, Any>, onDropped: () -> Unit, onDelivered: () -> Unit) {
            sent.add(message)
            delivered = onDelivered
        }

        override fun openApp() {}
    }
    private val fixes = MutableSharedFlow<PhoneFix>(extraBufferCapacity = 8)
    private var allowed = true
    private var now = 100_000L
    private var lease = CompletableDeferred<Unit>()
    private val gps = PhoneGps(
        watch, CoroutineScope(Dispatchers.Unconfined), { allowed }, { fixes },
        lease = { CompletableDeferred<Unit>().also { lease = it }.await() }, clock = { now },
    )
    private val fix = PhoneFix(LatLon(52.0, 4.0), 5.5, 90, Instant.ofEpochSecond(1_797_000_000))

    @Test
    fun sendsOnePositionAtATimeWhileTheWatchAsks() {
        gps.asked(true)
        assertTrue(gps.running.value)
        assertEquals(listOf(Protocol.noPosition(needsApp = false)), sent)
        fixes.tryEmit(fix)
        now += 5_000
        fixes.tryEmit(fix)
        assertEquals("the first is still on its way", 2, sent.size)
        delivered()
        fixes.tryEmit(fix)
        assertEquals(3, sent.size)
        delivered()
        now += 1_000
        fixes.tryEmit(fix)
        assertEquals("street chunks get their turn", 3, sent.size)
        gps.asked(false)
        assertFalse(gps.running.value)
        now += 60_000
        fixes.tryEmit(fix)
        assertEquals(3, sent.size)
    }

    @Test
    fun stopsWhenTheWatchAsksNoMore() {
        gps.asked(true)
        gps.asked(true)
        assertTrue(gps.running.value)
        lease.complete(Unit)
        assertFalse(gps.running.value)
    }

    @Test
    fun asksForTheAppWhenAndroidKeepsThePositionAndStartsOnceItShows() {
        allowed = false
        gps.asked(true)
        assertFalse(gps.running.value)
        assertEquals(listOf(Protocol.noPosition(needsApp = true)), sent)
        allowed = true
        gps.appShown()
        assertTrue(gps.running.value)
    }

    @Test
    fun asksForTheAppWhenAndroidRefusesTheServiceAndStartsOnceItShows() {
        gps.asked(true)
        assertTrue(gps.running.value)
        gps.refused()
        assertFalse(gps.running.value)
        assertEquals(Protocol.noPosition(needsApp = true), sent.last())
        gps.appShown()
        assertTrue(gps.running.value)
        gps.asked(false)
        gps.refused()
        assertEquals("nothing to refuse once the watch needs it no more", 2, sent.count { it["st"] != null })
    }

    @Test
    fun startsNothingWhenTheAppShowsWithoutARequest() {
        gps.appShown()
        assertFalse(gps.running.value)
    }

    @Test
    fun readsTheRequestAndWritesThePosition() {
        assertEquals(WatchMessage.PhoneGps(true), Protocol.parse(mapOf("t" to "pos", "on" to 1)))
        assertEquals(WatchMessage.PhoneGps(false), Protocol.parse(mapOf("t" to "pos", "on" to 0)))
        assertEquals(
            mapOf("t" to "pos", "lat" to 52.0, "lon" to 4.0, "spd" to 5.5, "hdg" to 90, "at" to 1_797_000_000),
            Protocol.position(fix),
        )
        assertFalse("no position in a log line", "$fix".contains("52"))
    }
}
