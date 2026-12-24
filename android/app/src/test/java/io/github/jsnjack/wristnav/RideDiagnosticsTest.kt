package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.RideTotals
import io.github.jsnjack.wristnav.watch.WatchMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RideDiagnosticsTest {
    private val totals = "1,4500000,940,900,0,500,12,312000,26000,12,240000,96000,60000,0,500"

    private fun summary(data: Any) = (Protocol.parse(
        mapOf("t" to "stop", "sum" to mapOf("start" to 10, "end" to 4510, "diag" to data, "build" to "aabb2199cc")),
    ) as WatchMessage.Stop).summary!!

    @Test
    fun watchMeasurementsKeepTheElapsedTimeIncludingPauses() {
        val t = RideTotals.parse(totals)!!
        assertEquals(totals, t.encode())
        assertEquals(4.0, t.used!!, 0.001)
        assertEquals(3.2, t.perHour!!, 0.001)
        assertNull(t.copy(elapsed = 1_799_999).perHour)
        assertEquals(4.0, t.copy(elapsed = 1_800_000, endTenths = 920).perHour!!, 0.001)
        assertNull(t.copy(endTenths = 921).perHour)
        assertEquals(0.0, t.copy(endTenths = 940).used!!, 0.0)
        assertNull(t.copy(endTenths = 941).used)
        assertNull(t.copy(startTenths = -1).used)
        for (f in 1..7) assertNull(t.copy(flags = f).perHour)
    }

    @Test
    fun unknownOrDamagedMetricsNeverLoseTheSummary() {
        for (bad in listOf(42, "a", totals.replaceFirst("1,", "2,"), totals.replace("940", "1001"),
            totals.replace("96000", "4500000"), "0".repeat(2000))
        ) {
            val s = summary(bad)
            assertEquals(4510L, s.end.epochSecond)
            assertNull(s.diagnostics)
        }
        assertEquals(12, summary("$totals|invalid").diagnostics!!.totals.losses)
    }

    @Test
    fun decodesIndependentTotalsPageCostsAndSelectedIncidents() {
        val diag = summary("$totals|300,0,2,36006,1024,3,2,23|0,0,0,0,120000,120,770,11" +
            ",0,0,0,0".repeat(4) + "|1,14001,1,26000,19003,22003,2,34006,42007|12,674152,2,26000,679153,682154,2,694156,702158").diagnostics!!
        val log = diag.lines.joinToString()
        assertTrue(log.contains("data · 120000 ms visible, 120 frames, 770 ms drawing"))
        assertTrue(log.contains("3 rejected"))
        assertTrue(log.contains("Loss 12 at +674152 ms · poor"))
        assertTrue(log.contains("stable +42007 ms"))
        assertTrue(log.contains("10 other incidents omitted"))
        assertEquals(12, diag.totals.losses)
        assertEquals("aabb2199cc", diag.build)
    }

    @Test
    fun requestsCarryLossEvidenceWithoutChangingTheBackupCommand() {
        assertEquals(WatchMessage.PhoneGps(true, 500L, 3, 2),
            Protocol.parse(mapOf("t" to "pos", "on" to 1, "rs" to 500, "loss" to 3, "why" to 2)))
        assertEquals(WatchMessage.PhoneGps(true), Protocol.parse(mapOf("t" to "pos", "on" to 1)))
    }

    @Test
    fun reportsBackupDelaysOncePerInterval() {
        val timings = BackupTimings()
        timings.sent(3100, 100, true)
        timings.sent(300, 4100, false)
        timings.dropped++
        assertEquals("link: backup 1 delivered, 1 failed, 1 dropped, max queue 3100 ms, send 4100 ms", timings.report())
        assertNull(timings.report())
    }
}
