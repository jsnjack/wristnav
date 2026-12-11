package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToLong

/** The walker stopped at [position] from [at], for [seconds]. */
data class JourneyStop(val at: Instant, val seconds: Long, val position: LatLon)

/**
 * The stops on a journey's way walked (docs/navigation.md, "History"). The
 * watch keeps a point only 8 m from the one before, so a stop, paused or
 * standing, adds no point: the stretch from one point to the next takes
 * long. A stretch is slow below [SLOW] of the walk's usual speed, the median
 * over its stretches, and slow stretches in a row make one stop. It counts
 * when it took [MIN_SECONDS] longer than its distance takes at the usual
 * speed, and only with moving on both sides: waiting for GPS at the start
 * or standing at the end before ending the walk is no stop.
 */
object Stops {
    /** A stretch slower than this share of the usual speed is part of a stop. */
    const val SLOW = 0.4

    /** A shorter stop, as at traffic lights, does not count. */
    const val MIN_SECONDS = 60L

    /** The stops in the order walked; none for a journey without times. */
    fun of(journey: Journey): List<JourneyStop> {
        val parts = journey.walked.indices.map { index ->
            val points = journey.walked[index]
            val times = journey.timesOf(index)
            if (times.isEmpty()) {
                emptyList()
            } else {
                (0 until points.size - 1).map { i ->
                    Stretch(points[i], times[i], Geometry.metres(points[i], points[i + 1]), Duration.between(times[i], times[i + 1]).seconds)
                }
            }
        }
        val speeds = parts.flatten().filter { it.seconds > 0 }.map { it.metres / it.seconds }.sorted()
        if (speeds.isEmpty()) return emptyList()
        val usual = speeds[speeds.size / 2]
        if (usual <= 0) return emptyList()
        val stops = ArrayList<JourneyStop>()
        for (part in parts) {
            var moved = false
            val run = ArrayList<Stretch>()
            for (stretch in part) {
                when {
                    // Within one second, as on a bike or for points from before the recording: no speed to tell.
                    stretch.seconds <= 0 -> Unit
                    stretch.metres / stretch.seconds < SLOW * usual -> if (moved) run.add(stretch)
                    else -> {
                        if (run.isNotEmpty()) {
                            val seconds = run.sumOf { it.seconds } - (run.sumOf { it.metres } / usual).roundToLong()
                            if (seconds >= MIN_SECONDS) stops.add(JourneyStop(run.first().at, seconds, run.first().from))
                            run.clear()
                        }
                        moved = true
                    }
                }
            }
        }
        return stops
    }

    /** From one point of the way walked to the next. */
    private class Stretch(val from: LatLon, val at: Instant, val metres: Double, val seconds: Long)
}
