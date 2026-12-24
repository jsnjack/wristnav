package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.nav.GpsLog
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchMessage
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    fun keepsWhatBothGpsDidInOneFile() {
        log.line("phone gps: on for the watch")
        log.walk(summary("stop")!!)
        assertEquals(
            """
            2026-12-23 23:43:31 phone gps: on for the watch
            == ride from 2026-12-23 23:38:31 to 2026-12-24 00:05:21, watch 0.43.0
               watch 23:38:31 on, all systems L1+L5
               watch 23:42:54 lost
            == end
            """.trimIndent() + "\n",
            file.readText(),
        )
    }

    @Test
    fun writesARideTheWatchSendsAgainOnce() {
        log.walk(summary("stop")!!)
        val once = file.readText()
        log.walk(summary("hello")!!)
        assertEquals(once, file.readText())
        log.walk(summary("stop", START + 7200)!!)
        assertTrue("another ride is added", file.length() > once.length)
    }

    @Test
    fun leavesOutARideOfAnOlderWatchApp() {
        log.walk(summary("stop", gps = null)!!)
        assertFalse(file.exists())
    }

    @Test
    fun dropsTheOldestLinesOnceTheFileIsLarge() {
        file.writeText((0 until 6000).joinToString("") { "line %06d of an earlier ride, long ago\n".format(it) })
        assertTrue(file.length() > GpsLog.MAX_BYTES)
        log.line("phone gps: on for the watch")
        assertTrue(file.length() < GpsLog.MAX_BYTES * 2 / 3)
        val lines = file.readLines()
        assertTrue("it begins with a whole line", lines.first().startsWith("line 003"))
        assertTrue(lines.last().endsWith("phone gps: on for the watch"))
    }

    private companion object {
        /** 23 December 2026, 23:38:31 in Amsterdam. */
        const val START = 1_798_065_511L
    }
}
