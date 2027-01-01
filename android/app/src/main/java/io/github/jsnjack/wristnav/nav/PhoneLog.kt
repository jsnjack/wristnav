package io.github.jsnjack.wristnav.nav

import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Everything the phone app logs, in a file of its own for make phone-log.
 * Android's log is shared by all apps and lost the ride of 31 December 2026
 * within a day. Each line has its time to the millisecond. A full file
 * becomes [OLD_NAME] and a new one starts, so the two hold at most twice
 * [maxBytes]. No line names a place, street, line or stop, and only those
 * of level [POSITION] hold a position, which Android's log never gets. The
 * file is not in the backup and is never sent. The watch's own lines
 * have the level [WATCH] and its time, so they arrive after the trip and
 * make phone-log sorts them in.
 */
class PhoneLog(
    private val file: () -> File?,
    private val maxBytes: Long = MAX_BYTES,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val clock: () -> Instant = Instant::now,
    /** One thread, so the lines keep their order and the screen never waits for the disk. */
    private val writer: ExecutorService = Executors.newSingleThreadExecutor { Thread(it, "phone-log").apply { isDaemon = true } },
) {
    /** Adds a line; [level] is I, W, [WATCH] or [POSITION], and [at] when it happened. */
    fun line(level: Char, text: String, at: Instant = clock()) {
        writer.execute { append(at, level, text) }
    }

    /**
     * Notes what closed the app and waits for the disk, for the process ends
     * next. Only the kinds of exception and where they came from: a message
     * can hold an address with a position.
     */
    fun crash(e: Throwable) {
        val at = clock()
        val text = generateSequence(e) { it.cause }.take(MAX_CAUSES).joinToString(" | caused by ") { cause ->
            cause.javaClass.name + cause.stackTrace.take(MAX_FRAMES).joinToString("") { " < $it" }
        }
        flush { append(at, 'E', "crash: $text") }
    }

    /** Runs [last] after every line so far, and waits up to a second for it. */
    fun flush(last: () -> Unit = {}) {
        try {
            writer.submit(last).get(1, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
        } catch (_: ExecutionException) {
        }
    }

    private fun append(at: Instant, level: Char, text: String) {
        try {
            val target = file() ?: return
            val line = "${FORMAT.format(at.atZone(zone()))} $level ${text.replace('\n', ' ').replace('\r', ' ').take(MAX_LINE)}\n".toByteArray()
            if (target.length() + line.size > maxBytes) {
                // renameTo replaces the older one.
                if (!target.renameTo(File(target.parentFile, OLD_NAME))) target.delete()
            }
            target.appendBytes(line)
        } catch (_: IOException) {
            // A full disk must not stop the navigation.
        }
    }

    companion object {
        const val NAME = "phone.log"
        const val OLD_NAME = "phone.log.1"
        const val MAX_BYTES = 8L * 1024 * 1024
        /** A line of the watch's log. */
        const val WATCH = 'F'
        /** A line with a position. */
        const val POSITION = 'P'
        private const val MAX_LINE = 4000
        private const val MAX_CAUSES = 4
        private const val MAX_FRAMES = 12
        private val FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)
    }
}
