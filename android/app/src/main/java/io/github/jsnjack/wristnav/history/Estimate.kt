package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.route.TravelMode
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/**
 * The speed that times new routes in [mode], in metres per second: the
 * walker's own, learned from History ([Estimate.speed]) over [journeys]
 * after [outliers] more were left out, or the mode's own
 * ([TravelMode.speed]) while there are too few.
 */
data class OwnSpeed(val mode: TravelMode, val metresPerSecond: Double = mode.speed, val journeys: Int = 0, val outliers: Int = 0) {
    /** Learned from History rather than the mode's own. */
    val learned: Boolean get() = journeys > 0

    val kmh: Double get() = metresPerSecond * 3.6
}

/** The speeds that time new walks and rides ([Estimate.speeds]). */
data class OwnSpeeds(val walk: OwnSpeed = OwnSpeed(TravelMode.WALK), val ride: OwnSpeed = OwnSpeed(TravelMode.CYCLE)) {
    /** The speed for [mode] in metres per second; a public transport trip's walks go at the walking speed. */
    fun of(mode: TravelMode): Double = if (mode == TravelMode.CYCLE) ride.metresPerSecond else walk.metresPerSecond
}

/**
 * The phone's time for a route against the walk's, for the log when a walk
 * ends (docs/navigation.md, "History"), and the walker's own speeds that
 * time new walks and rides (docs/routing.md). Lengths and times only, never
 * a position.
 */
object Estimate {
    /** The speeds come from this many of the latest walks, and as many rides. */
    const val RECENT = 20

    /** A journey more than this share slower or faster than the median one is left out. */
    const val OUTLIER = 0.25

    /** With fewer journeys left, the mode's own speed times its routes. */
    const val MIN_JOURNEYS = 3

    /** A shorter journey, from setting off to arriving, is left out: a few seconds more or less would change its speed too much. */
    const val MIN_SECONDS = 300L

    /**
     * What [journey] says about the walker's speed: the planned route's
     * length over the time from setting off ([Stops.setOff], or the
     * recording's start for a journey without times) to the arrival, stops
     * included, as the phone's time for a route counts them. Null for a
     * public transport trip, a journey that did not arrive or got a new
     * destination on the way, a short one, a ride at a walking speed
     * ([Journey.looksLikeAWalk]), which may have been a walk, and a run,
     * which is no walk.
     */
    fun sample(journey: Journey): Sample? {
        if (journey.mode == TravelMode.TRANSIT || journey.plannedMetres <= 0 || journey.looksLikeAWalk || journey.run) return null
        if (journey.events.any { it.kind == JourneyEvent.Kind.NEW_DESTINATION }) return null
        val recorded = journey.recorded ?: return null
        val arrived = recorded.arrived ?: return null
        val seconds = Duration.between(Stops.setOff(journey) ?: recorded.start, arrived).seconds
        if (seconds < MIN_SECONDS) return null
        return Sample(journey.riddenByBike, journey.plannedMetres, seconds)
    }

    /** The walking and the riding speed that [journeys] show. */
    fun speeds(journeys: List<Journey>): OwnSpeeds {
        val samples = journeys.sortedByDescending { it.began }.mapNotNull(::sample)
        return OwnSpeeds(speed(samples, TravelMode.WALK), speed(samples, TravelMode.CYCLE))
    }

    /**
     * The speed for [mode] from [samples], newest first: of the latest
     * [RECENT] walks (or rides, for a ride), those within [OUTLIER] of the
     * median speed, their total length over their total time, so a long
     * journey counts for more. A stop for coffee, a wait for a ferry, or a
     * ride sent as a walk falls outside. Fewer than [MIN_JOURNEYS] left
     * gives the mode's own speed; the result stays between half and twice it.
     */
    fun speed(samples: List<Sample>, mode: TravelMode): OwnSpeed {
        val recent = samples.filter { it.ride == (mode == TravelMode.CYCLE) }.take(RECENT)
        if (recent.size < MIN_JOURNEYS) return OwnSpeed(mode)
        val sorted = recent.map { it.metresPerSecond }.sorted()
        val median = (sorted[(sorted.size - 1) / 2] + sorted[sorted.size / 2]) / 2
        val kept = recent.filter { abs(it.metresPerSecond / median - 1) <= OUTLIER }
        if (kept.size < MIN_JOURNEYS) return OwnSpeed(mode)
        val speed = (kept.sumOf { it.metres } / kept.sumOf { it.seconds }).coerceIn(mode.speed / 2, mode.speed * 2)
        return OwnSpeed(mode, speed, kept.size, recent.size - kept.size)
    }

    /** One line of key=value pairs for the log when the speeds change. */
    fun line(speeds: OwnSpeeds): String = String.format(
        Locale.ROOT,
        "speeds: walk=%.2fkm/h walks=%d walkOutliers=%d ride=%.2fkm/h rides=%d rideOutliers=%d",
        speeds.walk.kmh,
        speeds.walk.journeys,
        speeds.walk.outliers,
        speeds.ride.kmh,
        speeds.ride.journeys,
        speeds.ride.outliers,
    )

    /** A walk or [ride] that went [metres] of the planned route in [seconds]. */
    data class Sample(val ride: Boolean, val metres: Double, val seconds: Long) {
        val metresPerSecond: Double get() = metres / seconds
    }

    /**
     * One line of key=value pairs; null for a public transport trip, whose
     * timetable decides, or a journey without the phone's time (before 0.22).
     * setOff is the seconds from the recording's start to setting off,
     * arrived the seconds from setting off to the arrival, and late the
     * seconds after the estimated arrival (negative when early); "-" where
     * the watch saw no arrival or sent no times.
     */
    fun line(journey: Journey): String? {
        val recorded = journey.recorded ?: return null
        if (journey.mode == TravelMode.TRANSIT || journey.plannedSeconds <= 0) return null
        val setOff = Stops.setOff(journey)
        val arrived = recorded.arrived
        val estimated = journey.estimatedArrival
        fun seconds(from: Instant?, to: Instant?) = if (from == null || to == null) "-" else Duration.between(from, to).seconds.toString()
        return String.format(
            Locale.ROOT,
            "estimate: mode=%s ride=%b track=%b provider=%s planned=%.0fm estimate=%.0fs walked=%.0fm timer=%ds setOff=%s arrived=%s late=%s stops=%ds reroutes=%d",
            journey.mode.name.lowercase(Locale.ROOT),
            recorded.ride,
            journey.isTrack,
            journey.provider?.name?.lowercase(Locale.ROOT) ?: "-",
            journey.plannedMetres,
            journey.plannedSeconds,
            recorded.distanceMetres,
            recorded.timerSeconds,
            seconds(recorded.start, setOff),
            seconds(setOff, arrived),
            seconds(estimated, arrived),
            Stops.of(journey).sumOf { it.seconds },
            journey.events.count { it.kind == JourneyEvent.Kind.REROUTE },
        )
    }
}
