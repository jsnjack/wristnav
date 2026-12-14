package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.ceil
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

    /** The slice that holds [at], clamped to the first and the last. */
    fun sliceAt(at: Instant): Int = (Duration.between(start, at).seconds / sliceSeconds).toInt().coerceIn(0, kmh.size - 1)

    /** When slice [index] is in the middle. */
    fun middleOf(index: Int): Instant = start.plusMillis(sliceSeconds * 1000 * index + sliceSeconds * 500)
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

    /** Steps for the speed scale's lines, in km/h. */
    private val SPEED_STEPS = listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0)

    /** Steps for the time axis, in minutes. */
    private val TIME_STEPS = listOf(1L, 2L, 5L, 10L, 15L, 30L, 60L, 120L, 240L)

    /**
     * The speed scale's lines from 0 up, in km/h: round numbers, at most
     * five steps, the top a little above [most] (0, 2, 4, 6, 8 for a walk
     * at 6.6 km/h; 0, 10, 20, 30, 40 for a ride at 31).
     */
    fun scale(most: Double): List<Double> {
        val want = max(most * 1.05, 1.0)
        val step = SPEED_STEPS.firstOrNull { ceil(want / it) <= 5 } ?: SPEED_STEPS.last()
        val steps = max(2, ceil(want / step).toInt())
        return (0..steps).map { it * step }
    }

    /**
     * Round clock times between [start] and [end] in [zone] for the time
     * axis: every 1, 2, 5, 10, 15 or 30 minutes or hours, the smallest step
     * that gives at most [most] of them.
     */
    fun timeTicks(start: Instant, end: Instant, zone: ZoneId, most: Int = 5): List<Instant> {
        if (!end.isAfter(start)) return emptyList()
        for (minutes in TIME_STEPS) {
            val step = minutes * 60
            // Round to the step in local time, as the clock shows it.
            val offset = zone.rules.getOffset(start).totalSeconds
            var tick = Math.floorDiv(start.epochSecond + offset, step) * step + step - offset
            val ticks = ArrayList<Instant>()
            while (tick < end.epochSecond) {
                ticks.add(Instant.ofEpochSecond(tick))
                tick += step
            }
            if (ticks.size <= most) return ticks
        }
        return emptyList()
    }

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
