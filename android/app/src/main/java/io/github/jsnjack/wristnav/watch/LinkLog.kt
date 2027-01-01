package io.github.jsnjack.wristnav.watch

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Messages to and from the watch in words for the log: ids, counts and times, never a position or a name. */
object LinkLog {
    private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

    /** [message] to the watch. */
    fun describe(message: Map<String, Any>, zone: ZoneId = ZoneId.systemDefault()): String = when (val type = message["t"]) {
        "streets" -> "streets ${message["sid"]} chunk ${message["seq"]} of ${message["of"]}"
        "route" -> "route ${message["id"]}"
        "deps" -> "deps of route ${message["id"]} ride ${number(message["ride"])}, ${(message["list"] as? List<*>)?.size ?: 0} " +
            "from ${time(message["from"], zone)} to ${time(message["to"], zone)}"
        "miss" -> "miss of route ${message["id"]} ride ${number(message["ride"])}"
        "opts" -> "opts of route ${message["id"]}"
        else -> type.toString()
    }

    /** [message] from the watch. */
    fun describe(message: WatchMessage, zone: ZoneId = ZoneId.systemDefault()): String = when (message) {
        is WatchMessage.Hello -> "hello, app ${message.version ?: "before 0.6"}, route ${message.routeId}, streets ${message.streetsId}, " +
            "collecting ${message.partialStreetsId} with ${message.heldChunks.size} chunks, summary ${message.summary != null}"
        is WatchMessage.Reroute -> "reroute of route ${message.routeId}, heading ${message.heading != null}"
        is WatchMessage.Arrived -> "arrived on route ${message.routeId}"
        is WatchMessage.Departures -> "departures of route ${message.routeId} ride ${message.ride + 1} from ${time(message.from, zone)}" +
            if (message.more) ", more" else ""
        is WatchMessage.Options -> "other ways of route ${message.routeId} ride ${message.ride + 1}, off ${message.off}, position ${message.position != null}"
        is WatchMessage.Take -> "take way ${message.index + 1} of route ${message.routeId}"
        is WatchMessage.AtStop -> "at stop ${message.stop} of ride ${message.ride + 1}, route ${message.routeId}, " +
            "at ${time(Instant.ofEpochSecond(message.at), zone)}"
        is WatchMessage.Feel -> "feel of ride ${message.ride + 1}"
        is WatchMessage.Log -> "log, ${message.lines.size} lines"
        is WatchMessage.Stop -> "stop, summary ${message.summary != null}"
        is WatchMessage.PhoneGps -> "phone gps wanted ${message.wanted}"
        is WatchMessage.Here -> "here, walking ${message.walking}"
    }

    /** Rides count from 1 in the log. */
    private fun number(index: Any?): String = (index as? Int)?.let { "${it + 1}" } ?: "?"

    private fun time(seconds: Any?, zone: ZoneId): String = (seconds as? Int)?.let { time(Instant.ofEpochSecond(it.toLong()), zone) } ?: "?"

    private fun time(at: Instant, zone: ZoneId): String = TIME.format(at.atZone(zone))
}
