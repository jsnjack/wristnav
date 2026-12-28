package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.watch.WatchMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * What the watch felt in stations and aboard, one JSON line a minute, for
 * make feel-log (docs/navigation.md, "Inside stations"): air pressure,
 * shaking and steps, with the stops by time and by feel. No position, line
 * or stop name.
 */
class FeelLog(
    private val file: () -> File?,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val maxBytes: Long = MAX_BYTES,
    private val warning: (String) -> Unit = {},
) {
    fun add(message: WatchMessage.Feel) {
        scope.launch(io) {
            try {
                append(line(message))
            } catch (e: IOException) {
                warning("feel log write failed (${e.javaClass.simpleName})")
            }
        }
    }

    private fun append(line: String) {
        val target = file() ?: return
        if (target.length() + line.length > maxBytes) {
            // The older half makes room.
            val lines = target.readLines()
            target.writeText(lines.drop(lines.size / 2 + 1).joinToString("") { "$it\n" })
        }
        target.appendText(line)
    }

    companion object {
        const val NAME = "feel.log"
        const val MAX_BYTES = 2L * 1024 * 1024

        fun line(m: WatchMessage.Feel): String {
            val events = m.events.joinToString(",") { "[${it.joinToString(",")}]" }
            return """{"rs":${m.recording},"ride":${m.ride},"at":${m.at},"p":${m.pressure},"d":"${m.samples}","ev":[$events]}""" + "\n"
        }
    }
}
