package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.route.TravelMode
import java.time.Duration
import java.time.Instant
import java.util.Locale

/**
 * The phone's time for a route against the walk's, for the log when a walk
 * ends (docs/navigation.md, "History"), to tune the speeds that time a walk
 * and a ride (docs/routing.md). Lengths and times only, never a position.
 */
object Estimate {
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
