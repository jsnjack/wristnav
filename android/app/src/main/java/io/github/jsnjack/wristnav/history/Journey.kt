package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.watch.WatchSummary
import java.time.Instant

/**
 * One walk, bike ride or public transport trip in History (docs/navigation.md,
 * "History"): what the phone planned and sent to the watch, what happened on
 * the way, and what the watch recorded once the walk ended there. Kept only
 * on the phone; it holds positions, so it is never logged.
 */
data class Journey(
    /** Unique: when it was sent, in milliseconds since 1970. */
    val id: Long,
    val sent: Instant,
    val mode: TravelMode,
    val destination: Place,
    /** The route as planned at Send to watch, and its rides on public transport. */
    val planned: List<LatLon> = emptyList(),
    val plannedMetres: Double = 0.0,
    val rides: List<JourneyRide> = emptyList(),
    val provider: Provider? = null,
    /** Walked along a GPX track rather than to a place. */
    val isTrack: Boolean = false,
    /** The routes sent to the watch for it, which the watch's summary names. */
    val routeIds: List<Int> = emptyList(),
    val events: List<JourneyEvent> = emptyList(),
    /** The watch's numbers, once the walk ended there. */
    val recorded: Recorded? = null,
    /** The way walked, in parts: a ride on public transport or a restart leaves a gap. */
    val walked: List<List<LatLon>> = emptyList(),
) {
    /** The recorded time on foot: all of a walk's, and a trip's walks. */
    val walkingSeconds: Long get() = if (riddenByBike) 0 else recorded?.timerSeconds ?: 0

    val cyclingSeconds: Long get() = if (riddenByBike) recorded?.timerSeconds ?: 0 else 0

    /** The time aboard public transport. */
    val transitSeconds: Long get() = recorded?.aboardSeconds ?: 0

    val walkingMetres: Double get() = if (riddenByBike) 0.0 else recorded?.distanceMetres ?: 0.0

    val cyclingMetres: Double get() = if (riddenByBike) recorded?.distanceMetres ?: 0.0 else 0.0

    /** When it began: the recording's start, or Send to watch before the watch reported. */
    val began: Instant get() = recorded?.start ?: sent

    private val riddenByBike: Boolean get() = mode == TravelMode.CYCLE || recorded?.ride == true

    override fun toString() = "Journey($id, $mode, ${routeIds.size} routes, ${if (recorded == null) "not recorded" else "recorded"})"

    companion object {
        /** Consecutive track points farther apart than this belong to different parts of the way walked. */
        const val GAP_METRES = 500.0

        /** Splits a track where it jumps, as over a ride on public transport, which the watch leaves out. */
        fun parts(track: List<LatLon>): List<List<LatLon>> {
            val parts = ArrayList<List<LatLon>>()
            var current = ArrayList<LatLon>()
            for (point in track) {
                if (current.isNotEmpty() && Geometry.metres(current.last(), point) > GAP_METRES) {
                    parts.add(current)
                    current = ArrayList()
                }
                current.add(point)
            }
            if (current.isNotEmpty()) parts.add(current)
            return parts.filter { it.size >= 2 }
        }
    }
}

/** A ride on public transport along [Journey.planned], from point [board] to point [alight]. */
data class JourneyRide(val board: Int, val alight: Int, val line: String, val colour: Int?)

/** Something that happened on the way, at [at]. */
data class JourneyEvent(
    val at: Instant,
    val kind: Kind,
    /** REROUTE: the new route's length. */
    val metres: Double? = null,
    /** REROUTE: where the walker left the route. */
    val position: LatLon? = null,
    /** NEW_DESTINATION: where to. */
    val name: String? = null,
    /** SENT and NEW_DESTINATION: who planned the route. */
    val provider: Provider? = null,
) {
    enum class Kind {
        /** Send to watch. */
        SENT,

        /** A new walk the watch's recording carried on into, as from a place shared during a walk. */
        NEW_DESTINATION,

        /** The watch asked for a new route and got one. */
        REROUTE,
        ARRIVED,

        /** Stop on the phone; the watch's recording carries on until the walker ends it. */
        STOPPED,
    }
}

/**
 * What the watch recorded ([WatchSummary]), added up over every recording of
 * the journey: one, unless the watch app restarted on the way.
 */
data class Recorded(
    val start: Instant,
    val end: Instant,
    val distanceMetres: Double,
    val timerSeconds: Long,
    val aboardSeconds: Long,
    val averageHeartRate: Int?,
    val maxHeartRate: Int?,
    val ascentMetres: Int?,
    val arrived: Instant?,
    val ride: Boolean,
    val keptOnGarmin: Boolean,
    /** The start of each recording added up, so a summary sent twice counts once. */
    val recordings: List<Instant>,
) {
    /** These numbers and [summary]'s, unless they are in already. */
    operator fun plus(summary: WatchSummary): Recorded {
        if (summary.start in recordings) return this
        val timer = timerSeconds + summary.timerSeconds
        return Recorded(
            start = minOf(start, summary.start),
            end = maxOf(end, summary.end),
            distanceMetres = distanceMetres + summary.distanceMetres,
            timerSeconds = timer,
            aboardSeconds = aboardSeconds + summary.aboardSeconds,
            averageHeartRate = averageOf(averageHeartRate, timerSeconds, summary.averageHeartRate, summary.timerSeconds),
            maxHeartRate = listOfNotNull(maxHeartRate, summary.maxHeartRate).maxOrNull(),
            ascentMetres = if (ascentMetres == null && summary.ascentMetres == null) null else (ascentMetres ?: 0) + (summary.ascentMetres ?: 0),
            arrived = listOfNotNull(arrived, summary.arrived).maxOrNull(),
            ride = ride || summary.ride,
            keptOnGarmin = keptOnGarmin || summary.keptOnGarmin,
            recordings = recordings + summary.start,
        )
    }

    companion object {
        fun of(summary: WatchSummary) = Recorded(
            summary.start, summary.end, summary.distanceMetres, summary.timerSeconds, summary.aboardSeconds,
            summary.averageHeartRate, summary.maxHeartRate, summary.ascentMetres, summary.arrived,
            summary.ride, summary.keptOnGarmin, listOf(summary.start),
        )

        /** Two averages weighted by their times; one alone when the other is missing. */
        private fun averageOf(a: Int?, aSeconds: Long, b: Int?, bSeconds: Long): Int? = when {
            a == null -> b
            b == null -> a
            aSeconds + bSeconds <= 0 -> (a + b) / 2
            else -> ((a.toLong() * aSeconds + b.toLong() * bSeconds) / (aSeconds + bSeconds)).toInt()
        }
    }
}
