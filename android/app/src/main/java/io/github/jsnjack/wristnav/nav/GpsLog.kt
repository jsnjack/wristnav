package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.BuildConfig
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TreeMap

/** Position-free phone events and whole watch summaries for History and make gps-log. */
class GpsLog(
    private val file: () -> File?,
    private val scope: CoroutineScope,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Instant = Instant::now,
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val warning: (String) -> Unit = {},
) {
    private var nextSweep = 0L

    /** Only app-generated status messages, never a payload, location or exception. */
    fun line(text: String, recording: Long? = null) {
        val now = clock()
        val message = text.take(400).replace('\n', ' ').replace('\r', ' ')
        val tag = recording?.let { " rs=$it" }.orEmpty()
        scope.launch(io) { append("${time(now)} $message [at=${now.epochSecond}$tag]\n") }
    }

    /** The watch resends until acknowledged, including after a time zone change. */
    suspend fun walk(summary: WatchSummary) {
        if (summary.gps.isEmpty() && summary.diagnostics == null) return
        withContext(io) {
            val start = summary.start.epochSecond
            val end = summary.end.epochSecond
            if (end < clock().epochSecond - MAX_AGE) return@withContext
            val entries = summary.gps.take(4000).split(';')
            val version = entries.first().takeIf { VERSION.matches(it) } ?: "unknown"
            val kind = if (summary.ride) "ride" else "walk"
            val title = "== $kind from ${time(summary.start)} to ${time(summary.end)}, watch "
            val block = buildString {
                appendLine("$title$version [start=$start end=$end]")
                summary.diagnostics?.let { d ->
                    val t = d.totals
                    appendLine("   watch build ${d.build} · phone at receipt $PHONE_BUILD")
                    appendLine("   Elapsed ${t.elapsed} ms · battery ${gauge(t.startTenths)} → ${gauge(t.endTenths)}" +
                        " · charging ${t.charged}, rising ${t.rose}, incomplete ${t.missing}")
                    val first = when (t.firstFix) {
                        -1 -> "never"
                        0 -> "ready at start"
                        else -> "+${t.firstFix} ms"
                    }
                    appendLine("   First usable watch fix $first · active acquisition ${t.acquiring} ms")
                    appendLine("   Paused ${t.paused} ms · transit ${t.transit} ms")
                    appendLine("   Watch losses ${t.losses} · ${t.lost} ms total, longest ${t.longest} ms · ${t.restarts} restarts")
                    appendLine("   Phone guidance ${t.phone} ms · no fresh position ${t.stale} ms")
                    d.lines.forEach { appendLine("   $it") }
                }
                entries.drop(1).filter { it == "…" || EVENT.matches(it) }.forEach { appendLine("   watch $it") }
                appendLine("== end")
            }
            append(block, start, title)
        }
    }

    /** Read a single recording only when expanded. Archived diagnostics stay outside backups. */
    suspend fun detail(start: Instant): String = withContext(io) {
        val target = file() ?: return@withContext ""
        try {
            val records = retained(target, 0)
            val watch = records.firstOrNull { it.start == start.epochSecond } ?: return@withContext ""
            val phone = records.filter {
                it.start == null && (it.recording?.let { id -> id == watch.start } ?: (it.end in start.epochSecond..watch.end))
            }
            watch.body + phone.joinToString("") { it.body.substringBefore(" [at=").trimEnd() + "\n" }
        } catch (e: IOException) {
            warning("GPS log read failed (${e.javaClass.simpleName})")
            ""
        }
    }

    private fun time(at: Instant) = FORMAT.format(at.atZone(zone()))

    private fun gauge(value: Int) = if (value < 0) "—" else "${value / 10}.${value % 10}%"

    private data class Record(val start: Long?, val end: Long, val body: String, val recording: Long? = null)

    // Read legacy local timestamps only when a line lacks the UTC marker.
    private fun legacy(text: String) = runCatching {
        LocalDateTime.parse(text.take(19), FORMAT).atZone(zone()).toEpochSecond()
    }.getOrNull()

    private fun records(text: String): Sequence<Record> = sequence {
        val lines = text.lineSequence().iterator()
        while (lines.hasNext()) {
            val line = lines.next()
            if (line.startsWith("== ride from ") || line.startsWith("== walk from ")) {
                val block = StringBuilder().appendLine(line)
                while (lines.hasNext()) {
                    val next = lines.next()
                    block.appendLine(next)
                    if (next == "== end") break
                }
                if (!block.endsWith("== end\n")) continue
                val start = line.substringAfter("[start=", "").substringBefore(' ').toLongOrNull() ?: legacy(line.substringAfter(" from "))
                val end = line.substringAfter(" end=", "").substringBefore(']').toLongOrNull() ?: legacy(line.substringAfter(" to "))
                if (start != null && end != null) yield(Record(start, end, block.toString()))
            } else if (line.isNotEmpty()) {
                val marker = line.substringAfterLast(" [at=", "").substringBefore(']')
                val at = marker.substringBefore(' ').toLongOrNull() ?: legacy(line)
                val recording = marker.substringAfter(" rs=", "").toLongOrNull()
                if (at != null) yield(Record(null, at, "$line\n", recording))
            }
        }
    }

    /** Sweep on first use, daily, on History reads and before adding a summary or crossing the size limit. */
    private fun retained(target: File, reserve: Int): List<Record> {
        val now = clock().epochSecond
        val old = if (target.exists()) target.readText() else ""
        val recent = records(old).filter { it.end >= now - MAX_AGE }.toList()
        val keep = if (target.length() + reserve > MAX_BYTES) rotate(recent, reserve) else recent
        val fresh = keep.joinToString("") { it.body }
        if (fresh != old) {
            val temp = File(target.parentFile, "$NAME.tmp")
            temp.writeText(fresh)
            if (!temp.renameTo(target)) throw IOException("GPS log rotation failed")
        }
        nextSweep = now + 86_400L
        return keep
    }

    // A summary can arrive days late. Group events by recording before
    // freeing a quarter of the log, retaining the original order in the file.
    private fun rotate(records: List<Record>, reserve: Int): List<Record> {
        val ends = TreeMap<Long, Long>()
        records.forEach { record -> record.start?.let { ends[it] = record.end } }
        fun group(record: Record): Long {
            val start = record.start ?: record.recording
            if (start != null) return ends[start] ?: start
            val rideEnd = ends.floorEntry(record.end)?.value
            return if (rideEnd != null && record.end <= rideEnd) rideEnd else record.end
        }
        val sizes = TreeMap<Long, Long>()
        for (record in records) {
            val key = group(record)
            sizes[key] = (sizes[key] ?: 0L) + record.body.toByteArray().size
        }
        var available = MAX_BYTES * 3 / 4 - reserve
        for ((key, size) in sizes.descendingMap()) {
            if (size > available) return records.filter { group(it) > key }
            available -= size
        }
        return records
    }

    private fun append(text: String, start: Long? = null, title: String = "") {
        val target = file() ?: return
        try {
            val bytes = text.toByteArray().size
            if (start != null) {
                val current = retained(target, 0)
                if (current.any { it.start == start || (it.body.startsWith(title) && "[start=" !in it.body) }) return
            }
            if (clock().epochSecond >= nextSweep || target.length() + bytes > MAX_BYTES) retained(target, bytes)
            if (bytes <= MAX_BYTES) target.appendText(text)
        } catch (e: IOException) {
            warning("GPS log write failed (${e.javaClass.simpleName})")
        }
    }

    companion object {
        const val NAME = "gps.log"
        const val MAX_BYTES = 2L * 1024 * 1024
        const val MAX_AGE = 90L * 86_400
        /** Release and source fingerprint, including locally rebuilt versions. */
        val PHONE_BUILD = "${BuildConfig.VERSION_NAME}/${BuildConfig.SOURCE_ID}"
        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        private val VERSION = Regex("""\d{1,5}\.\d{1,5}\.\d{1,5}""")
        private val EVENT = Regex(
            """\d\d:\d\d:\d\d (?:on(?:, (?:all systems L1(?:\+L5)?|system default)| since the last recording)?|off|""" +
                """retry \d+s (?:silent|no position), quality \d|accuracy \d|stuck|lost(?: (?:phone|watch) \d+s(?:, \d+ events, quality \d)?)?|""" +
                """phone (?:off|asked|needs its app|searching|saves (?:no )?power|(?:in use|back), age \d+s)|""" +
                """fix(?: watch)?|paused|recording|aboard|using (?:poor watch fix|watch))""",
        )
    }
}
