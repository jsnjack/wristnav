package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.PhoneLog
import io.github.jsnjack.wristnav.watch.LinkLog
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.ZoneId

class PhoneLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val zone = ZoneId.of("Europe/Amsterdam")
    private val file by lazy { File(folder.root, PhoneLog.NAME) }
    private val old by lazy { File(folder.root, PhoneLog.OLD_NAME) }

    private fun log(maxBytes: Long = PhoneLog.MAX_BYTES) =
        PhoneLog({ file }, maxBytes, { zone }, { Instant.ofEpochMilli(1_798_738_111_042) })

    @Test
    fun eachLineHasItsTimeAndTheyKeepTheirOrder() {
        val log = log()
        log.line('I', "link: queued\nroute 414")
        log.line('W', "link: failed")
        log.flush()
        assertEquals("2026-12-31 18:28:31.042 I link: queued route 414\n2026-12-31 18:28:31.042 W link: failed\n", file.readText())
    }

    @Test
    fun aFullFileIsKeptOnceAndTheNewestLinesStay() {
        val log = log(maxBytes = 1000)
        repeat(100) { log.line('I', "line $it") }
        log.flush()
        assertTrue(file.length() in 1..1000)
        assertTrue(old.length() in 1..1000)
        val lines = (old.readLines() + file.readLines()).map { it.substringAfter("line ").toInt() }
        assertEquals("nothing is missing up to the last line", (lines.first()..99).toList(), lines)
    }

    @Test
    fun aLogThatCannotBeWrittenStopsNothing() {
        val log = PhoneLog({ File(folder.root, "missing/phone.log") })
        log.line('I', "lost")
        log.flush()
        assertFalse(File(folder.root, "missing").exists())
    }

    @Test
    fun aCrashIsOnTheDiskAtOnceWithoutItsMessage() {
        log().crash(IllegalStateException("at 52.3731,4.8926", RuntimeException("Damrak 1")))
        val text = file.readText()
        assertTrue(text, "E crash: java.lang.IllegalStateException < " in text && "caused by java.lang.RuntimeException" in text)
        assertTrue(text, "PhoneLogTest" in text)
        assertFalse(text, "52.37" in text || "Damrak" in text)
    }

    @Test
    fun departuresAreDescribedByTheirTimesAndNoName() {
        val message = mapOf(
            "t" to "deps", "id" to 414, "ride" to 0, "from" to 1_798_738_080, "to" to 1_798_738_680,
            "stops" to listOf(listOf(listOf("Damrak", 1000))), "list" to listOf(listOf("Noorderpark"), listOf("Noorderpark")),
        )
        assertEquals("deps of route 414 ride 1, 2 from 18:28:00 to 18:38:00", LinkLog.describe(message, zone))
        assertEquals("route 414", LinkLog.describe(mapOf("t" to "route", "id" to 414, "dest" to "Noorderpark"), zone))
    }

    @Test
    fun whatTheWatchSaysIsDescribedWithoutItsPosition() {
        val here = LatLon(52.3731, 4.8926)
        val said = listOf(
            WatchMessage.Reroute(414, here, 90),
            WatchMessage.Here(here, 90, walking = true),
            WatchMessage.Options(414, here, 0, off = false),
        ).map { LinkLog.describe(it, zone) }
        assertEquals(
            listOf("reroute of route 414, heading true", "here, walking true", "other ways of route 414 ride 1, off false, position true"),
            said,
        )
        assertEquals(
            "departures of route 414 ride 1 from 18:28:00, more",
            LinkLog.describe(WatchMessage.Departures(414, 0, Instant.ofEpochSecond(1_798_738_080), more = true), zone),
        )
    }

    @Test
    fun theWatchsLinesKeepTheWatchsTime() {
        val message = Protocol.parse(mapOf("t" to "log", "d" to "1798738080 alert: now, turn 3 code 2\nno time\n1798738081 button: start")) as WatchMessage.Log
        assertEquals(listOf("alert: now, turn 3 code 2", "button: start"), message.lines.map { it.second })
        assertEquals("log, 2 lines", LinkLog.describe(message, zone))
        val log = log()
        message.lines.forEach { (at, text) -> log.line(PhoneLog.WATCH, text, at) }
        log.flush()
        assertEquals("2026-12-31 18:28:00.000 F alert: now, turn 3 code 2", file.readLines().first())
    }

    @Test
    fun aLogThatIsNotTheWatchsIsIgnored() {
        assertNull(Protocol.parse(mapOf("t" to "log")))
        assertEquals(0, (Protocol.parse(mapOf("t" to "log", "d" to "99999999999999 x\n-5 y\n")) as WatchMessage.Log).lines.size)
    }
}
