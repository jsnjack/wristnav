package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * What GPS did over the last hundred or so walks and rides, on the watch and
 * on the phone, in one text file ([file]) that `make gps-log` reads over USB.
 * The watch's own log holds only 17 minutes of a ride, and Android's a few
 * hours, so a GPS lost earlier left no trace (docs/navigation.md, "GPS").
 * It never holds a position.
 */
class GpsLog(
    private val file: () -> File?,
    private val scope: CoroutineScope,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Instant = Instant::now,
    /** One at a time, so the lines keep their order. */
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) {
    /** Something the phone's GPS did, now. */
    fun line(text: String) {
        val now = clock()
        scope.launch(io) { append("${time(now)} $text") }
    }

    /**
     * What the watch's GPS did during a recording, one line for each thing.
     * The watch sends a summary until the phone answers, so one that is in the
     * file already is left out.
     */
    fun walk(summary: WatchSummary) {
        if (summary.gps.isEmpty()) return
        val entries = summary.gps.take(MAX_TIMELINE).lines().joinToString(" ").split(';')
        val title = "${if (summary.ride) "ride" else "walk"} from ${time(summary.start)} to ${time(summary.end)}"
        val lines = listOf("== $title, watch ${entries.first()}") + entries.drop(1).map { "   watch $it" } + "== end"
        scope.launch(io) {
            if (read()?.contains("== $title,") != true) append(lines.joinToString("\n"))
        }
    }

    private fun time(at: Instant) = FORMAT.format(at.atZone(zone()))

    private fun read(): String? = try {
        file()?.takeIf { it.exists() }?.readText()
    } catch (e: IOException) {
        null
    }

    private fun append(text: String) {
        val file = file() ?: return
        try {
            if (file.length() > MAX_BYTES) {
                // The newer half stays, from a whole line on.
                val all = file.readText()
                file.writeText(all.substring(all.length / 2).substringAfter('\n'))
            }
            file.appendText(text + "\n")
        } catch (e: IOException) {
            // The log is a help, not worth a failed walk.
        }
    }

    companion object {
        const val NAME = "gps.log"
        const val MAX_BYTES = 200_000L
        private const val MAX_TIMELINE = 4_000
        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
