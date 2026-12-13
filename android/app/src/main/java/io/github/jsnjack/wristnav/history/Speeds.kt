package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import java.time.Duration
import java.time.Instant
import kotlin.math.max
import kotlin.math.min

/**
 * A journey's speed over time, for the chart on its page: [kmh] for each
 * slice of [sliceSeconds] from [start] to [end], the first and last points'
 * times, null where the watch recorded nothing (a ride on public transport,
 * or before a restart). The last slice may reach past [end].
 */
data class SpeedProfile(val start: Instant, val end: Instant, val sliceSeconds: Long, val kmh: List<Double?>) {
    /** The fastest slice; 0 when there is none. */
    val most: Double get() = kmh.maxOfOrNull { it ?: 0.0 } ?: 0.0
}

/**
 * Speeds from the way walked and its times (docs/navigation.md, "History").
 * The watch keeps a point only 8 m from the one before, so a speed from one
 * point to the next is noisy; each slice instead takes the metres covered in
 * it, at an even speed from each point to the next, and the line is then
 * smoothed over three slices. A stop adds no point, so it shows as a slice
 * near 0 km/h.
 */
object Speeds {
    /** About this many slices across the chart. */
    const val SLICES = 60

    /** No slice is shorter: GPS points come every few seconds. */
    const val MIN_SLICE_SECONDS = 15L

    /** A shorter journey gets no chart. */
    const val MIN_SECONDS = 120L

    /** The profile of [journey]; null without times or for a short one. */
    fun of(journey: Journey): SpeedProfile? {
        val parts = journey.walked.indices.mapNotNull { index ->
            val times = journey.timesOf(index)
            if (times.size < 2) null else journey.walked[index] to times
        }
        if (parts.isEmpty()) return null
        val start = parts.first().second.first()
        val end = parts.last().second.last()
        val span = Duration.between(start, end).seconds
        if (span < MIN_SECONDS) return null
        val slice = max(MIN_SLICE_SECONDS, (span + SLICES - 1) / SLICES)
        val count = ((span + slice - 1) / slice).toInt()
        val metres = DoubleArray(count)
        val covered = DoubleArray(count)
        for ((points, times) in parts) {
            for (i in 1 until points.size) {
                val from = Duration.between(start, times[i - 1]).toMillis() / 1000.0
                val to = Duration.between(start, times[i]).toMillis() / 1000.0
                if (to <= from) continue
                val length = Geometry.metres(points[i - 1], points[i])
                // Spread the stretch's metres over the slices it spans, by time.
                var k = (from / slice).toInt().coerceIn(0, count - 1)
                while (k < count && k * slice < to) {
                    val overlap = min(to, (k + 1.0) * slice) - max(from, k.toDouble() * slice)
                    if (overlap > 0) {
                        metres[k] += length * overlap / (to - from)
                        covered[k] += overlap
                    }
                    k++
                }
            }
        }
        // A slice the watch saw less than half of, as at a gap between parts, has no speed.
        val raw = (0 until count).map { k -> if (covered[k] >= slice / 2.0) metres[k] / covered[k] * 3.6 else null }
        val smooth = raw.indices.map { k ->
            val own = raw[k] ?: return@map null
            val near = listOfNotNull(raw.getOrNull(k - 1), raw.getOrNull(k + 1))
            (2 * own + near.sum()) / (2 + near.size)
        }
        return SpeedProfile(start, end, slice, smooth)
    }
}
