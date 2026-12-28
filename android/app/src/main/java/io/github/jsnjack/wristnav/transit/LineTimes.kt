package io.github.jsnjack.wristnav.transit

import java.time.Instant
import kotlin.math.abs

/**
 * The seconds a line really takes between two stops, learned from the
 * walker's own rides (docs/routing.md, "Inside stations"). Timetables have
 * whole minutes and the watch counts underground by them, so half a minute
 * is the difference between "next stop" and "get off".
 *
 * [stored] is what [save] was last given. It holds lines and stops, so it
 * stays in the app's private files and out of the logs.
 */
class LineTimes(stored: String = "", private val save: (String) -> Unit = {}) {
    private val seconds = LinkedHashMap<String, List<Int>>()

    init {
        stored.lineSequence().forEach { line ->
            val (key, values) = line.split('\t').takeIf { it.size == 2 } ?: return@forEach
            values.split(',').mapNotNull(String::toIntOrNull).takeIf { it.isNotEmpty() }?.let { seconds[key] = it }
        }
    }

    /** The vehicle of [ride] came to stop [index] of the ride [taken] seconds after it left the walker's own. */
    fun learn(ride: RideLeg, index: Int, taken: Int) {
        val stop = (ride.stops + ride.to).getOrNull(index) ?: return
        val planned = (arrival(ride, index) ?: return).epochSecond - ride.start.epochSecond
        // Further off it was a delay on the way or a mistaken press, not the line.
        if (taken <= 0 || abs(taken - planned) > MAX_OFF_SECONDS) return
        val key = key(ride, stop)
        // The line used last goes to the end, so the first ones make room.
        val known = seconds.remove(key).orEmpty()
        seconds[key] = (known + taken).takeLast(KEPT)
        while (seconds.size > MAX_PAIRS) seconds.remove(seconds.keys.first())
        save(seconds.entries.joinToString("\n") { (k, v) -> "$k\t${v.joinToString(",")}" })
    }

    /** [ride] with the learned times where there are enough; live times are the operator's and stay. */
    fun timed(ride: RideLeg): RideLeg {
        if (ride.realTime) return ride
        val all = ride.stops + ride.to
        val learned = all.map { stop -> seconds[key(ride, stop)]?.takeIf { it.size >= ENOUGH }?.let(::median) }
        if (learned.all { it == null }) return ride
        val times = learned.mapIndexed { i, taken -> if (taken == null) arrival(ride, i) else ride.start.plusSeconds(taken.toLong()) }
        // Learned and planned times side by side must still run forward.
        val known = times.filterNotNull()
        if (known.zipWithNext().any { (a, b) -> a >= b }) return ride
        return ride.copy(
            stops = ride.stops.mapIndexed { i, stop -> if (learned[i] == null) stop else stop.copy(arrival = times[i]) },
            end = times.last() ?: ride.end,
        )
    }

    private fun arrival(ride: RideLeg, index: Int): Instant? =
        if (index == ride.stops.size) ride.end else ride.stops[index].let { it.arrival ?: it.departure }

    private fun median(values: List<Int>) = values.sorted()[values.size / 2]

    private fun key(ride: RideLeg, stop: Stop) = listOf(ride.line, ride.from.name, stop.name).joinToString("|") { it.replace(Regex("[\t\n|]"), " ") }

    private companion object {
        const val MAX_OFF_SECONDS = 90
        const val ENOUGH = 3
        const val KEPT = 9
        const val MAX_PAIRS = 500
    }
}
