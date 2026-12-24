package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.GpsLog
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.RideDiagnostics
import io.github.jsnjack.wristnav.watch.WatchMessage
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.ZoneId

class GpsLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, GpsLog.NAME) }
    private val log by lazy {
        GpsLog({ file }, CoroutineScope(Dispatchers.Unconfined), { ZoneId.of("Europe/Amsterdam") }, { Instant.ofEpochSecond(START + 300) }, Dispatchers.Unconfined)
    }

    /** The summary as the watch sends it, in its "stop" or a later hello. */
    private fun summary(type: String, start: Long = START, gps: String? = "0.43.0;23:38:31 on, all systems L1+L5;23:42:54 lost"): WatchSummary? {
        val message = mapOf("t" to type, "id" to -1, "sid" to -1, "sum" to mapOf("start" to start, "end" to start + 1610, "ride" to 1)) +
            (gps?.let { mapOf("gps" to it) } ?: emptyMap())
        return when (val parsed = Protocol.parse(message)) {
            is WatchMessage.Stop -> parsed.summary
            is WatchMessage.Hello -> parsed.summary
            else -> null
        }
    }

    @Test
    fun keepsWhatBothGpsDidInOneFile() = runBlocking {
        log.line("phone gps: on for the watch")
        log.walk(summary("stop")!!)
        assertEquals(
            """
            2026-12-23 23:43:31 phone gps: on for the watch [at=1798065811]
            == ride from 2026-12-23 23:38:31 to 2026-12-24 00:05:21, watch 0.43.0 [start=1798065511 end=1798067121]
               watch 23:38:31 on, all systems L1+L5
               watch 23:42:54 lost
            == end
            """.trimIndent() + "\n",
            file.readText(),
        )
    }

    @Test
    fun writesARideTheWatchSendsAgainOnce() = runBlocking {
        log.walk(summary("stop")!!)
        val once = file.readText()
        log.walk(summary("hello")!!)
        assertEquals(once, file.readText())
        log.walk(summary("stop", START + 7200)!!)
        assertTrue("another ride is added", file.length() > once.length)
    }

    @Test
    fun leavesOutARideOfAnOlderWatchApp() = runBlocking {
        log.walk(summary("stop", gps = null)!!)
        assertFalse(file.exists())
    }

    @Test
    fun dropsTheOldestLinesOnceTheFileIsLarge() = runBlocking {
        log.walk(summary("stop")!!)
        val block = file.readText()
        val large = block.replace("== end", "   watch " + "x".repeat(3000) + "\n== end")
        file.writeText(buildString {
            var n = 0
            while (length <= GpsLog.MAX_BYTES) {
                val at = START - 2_000_000 + n++ * 2000
                appendLine("2026-12-23 23:38:31 link: observed $at [at=${at + 500}]")
                append(large.replace("start=$START end=1798067121", "start=$at end=${at + 1610}"))
            }
        })
        assertTrue(file.length() > GpsLog.MAX_BYTES)
        log.line("phone gps: on for the watch")
        assertTrue(file.length() <= GpsLog.MAX_BYTES)
        val result = file.readText()
        assertTrue(file.length() < GpsLog.MAX_BYTES * 4 / 5)
        val first = result.substringAfter("observed ").substringBefore(" [at=").toLong()
        assertTrue(first > START - 2_000_000)
        assertTrue(result.substringAfter("[start=").startsWith("$first end="))
        assertEquals(result.split("link: observed").size, result.split("== ride").size)
        assertEquals(result.split("== ride").size, result.split("== end").size)
        assertTrue(result.lines().dropLast(1).last().contains("phone gps: on for the watch"))
    }

    @Test
    fun detailSurvivesMidnightAndZoneChangesWithoutMixingRides() = runBlocking {
        var zone = ZoneId.of("Europe/Amsterdam")
        var now = START + 10
        val local = GpsLog({ file }, this, { zone }, { Instant.ofEpochSecond(now) }, Dispatchers.Unconfined)
        val ride = summary("stop")!!
        local.line("link: DISCONNECTED")
        local.line("foreign backup", START - 1000)
        local.walk(ride)
        zone = ZoneId.of("Asia/Tokyo")
        local.walk(ride)
        now += 7200
        local.line("link: CONNECTED")
        local.line("late backup status", START)
        local.walk(summary("hello", START + 7200)!!)
        assertEquals(2, file.readLines().count { it == "== end" })
        val detail = local.detail(ride.start)
        assertTrue(detail.contains("DISCONNECTED"))
        assertFalse(detail.contains("link: CONNECTED"))
        assertFalse(detail.contains("foreign backup"))
        assertTrue(detail.contains("late backup status"))
        assertEquals(1, detail.lines().count { it == "== end" })
        now = START + 1611 + GpsLog.MAX_AGE
        assertTrue(local.detail(ride.start).isEmpty())
        assertFalse(file.readText().contains("DISCONNECTED"))
        assertTrue(file.readText().contains("link: CONNECTED"))
        local.walk(ride)
        assertFalse(file.readText().contains("start=$START "))
    }

    @Test
    fun recordsAnUnlocatedRideAndDropsRawPayloads() = runBlocking {
        val noFix = summary("hello", gps = "secret;23:41:58 -12.34,56.78;23:42:54 stuck;Main Street")!!.copy(
            diagnostics = RideDiagnostics.parse("1,300000,900,896,0,-1,0,0,0,1,0,300000,0,0,300000", "aa001155ff"),
        )
        log.walk(noFix)
        val detail = log.detail(noFix.start)
        assertTrue(detail.contains("First usable watch fix never"))
        assertTrue(detail.contains("aa001155ff"))
        assertTrue(detail.contains("stuck"))
        for (s in listOf("secret", "12.34", "56.78", "Main Street")) assertFalse(detail.contains(s))
    }

    private companion object {
        /** 23 December 2026, 23:38:31 in Amsterdam. */
        const val START = 1_798_065_511L
    }
}
