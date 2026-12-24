package io.github.jsnjack.wristnav

import android.os.PowerManager
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.PhoneGps
import io.github.jsnjack.wristnav.nav.WatchChannel
import io.github.jsnjack.wristnav.watch.NoPosition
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
    private var saving = false
    private var now = 100_000L
    private var lease = CompletableDeferred<Unit>()
    private val gps = PhoneGps(
        watch, CoroutineScope(Dispatchers.Unconfined), { allowed }, { fixes },
        lease = { CompletableDeferred<Unit>().also { lease = it }.await() }, powerSaving = { saving }, clock = { now },
    )
    private val fix = PhoneFix(LatLon(52.0, 4.0), 5.5, 90, Instant.ofEpochSecond(1_797_000_000))

    @Test
    fun sendsOnePositionAtATimeWhileTheWatchAsks() {
        gps.asked(true)
        assertTrue(gps.running.value)
        assertEquals(listOf(Protocol.noPosition(NoPosition.SEARCHING)), sent)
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
    fun lateDeliveryAfterTimeoutDoesNotReleaseANewerPosition() {
        gps.asked(true)
        fixes.tryEmit(fix)
        val late = delivered
        now += PhoneGps.STUCK_MS
        fixes.tryEmit(fix)
        late()
        now += PhoneGps.GAP_MS
        fixes.tryEmit(fix)
        assertEquals(3, sent.size)
        delivered()
        fixes.tryEmit(fix)
        assertEquals(4, sent.size)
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
        assertEquals(listOf(Protocol.noPosition(NoPosition.NEEDS_APP)), sent)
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
        assertEquals(Protocol.noPosition(NoPosition.NEEDS_APP), sent.last())
        gps.appShown()
        assertTrue(gps.running.value)
        gps.asked(false)
        gps.refused()
        assertEquals("nothing to refuse once the watch needs it no more", 2, sent.count { it["st"] != null })
    }

    /** Midnight of 24 December 2026: a routine switched power saving on during a ride, and only rough positions came. */
    @Test
    fun tellsTheWatchAtOnceThatPowerSavingStopsTheGps() {
        gps.asked(true)
        fixes.tryEmit(fix)
        delivered()
        saving = true
        gps.powerSavingChanged()
        assertEquals(Protocol.noPosition(NoPosition.POWER_SAVING), sent.last())
        gps.powerSavingChanged()
        assertEquals("told once", 3, sent.size)
        now += 5_000
        fixes.tryEmit(fix)
        assertEquals("a rough position is still sent", Protocol.position(fix), sent.last())
        delivered()
        now += 20_000
        gps.asked(true)
        assertEquals("again while none comes, in case the first got lost", Protocol.noPosition(NoPosition.POWER_SAVING), sent.last())
        saving = false
        gps.powerSavingChanged()
        assertEquals(Protocol.noPosition(NoPosition.SEARCHING), sent.last())
    }

    @Test
    fun saysThatPowerSavingStopsTheGpsWhenTheWatchFirstAsks() {
        saving = true
        gps.powerSavingChanged()
        assertTrue("nobody asked", sent.isEmpty())
        gps.asked(true)
        assertEquals(listOf(Protocol.noPosition(NoPosition.POWER_SAVING)), sent)
        gps.asked(false)
        gps.asked(true)
        assertEquals("a later loss hears it too", 2, sent.size)
        assertEquals(Protocol.noPosition(NoPosition.POWER_SAVING), sent.last())
    }

    @Test
    fun knowsWhichPowerSavingStopsTheGps() {
        assertTrue(PowerSaving.stopsGps(PowerManager.LOCATION_MODE_GPS_DISABLED_WHEN_SCREEN_OFF))
        assertTrue(PowerSaving.stopsGps(PowerManager.LOCATION_MODE_ALL_DISABLED_WHEN_SCREEN_OFF))
        assertFalse("off", PowerSaving.stopsGps(PowerManager.LOCATION_MODE_NO_CHANGE))
        assertFalse("the service is in the foreground", PowerSaving.stopsGps(PowerManager.LOCATION_MODE_FOREGROUND_ONLY))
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
