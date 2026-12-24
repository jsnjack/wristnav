package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.watch.RideTaken
import io.github.jsnjack.wristnav.watch.RideTotals
import io.github.jsnjack.wristnav.watch.WatchSummary
import java.time.Duration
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
    /** The time the phone gave the route at Send to watch (WalkRoute.timedFor); 0 before 0.22. */
    val plannedSeconds: Double = 0.0,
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
    /** When each point of [walked] was reached, part by part; read it through [timesOf]. */
    val walkedAt: List<List<Instant>> = emptyList(),
    /** The name the walker gave it in History; null for the destination's. */
    val title: String? = null,
    /**
     * A walk that was a run, as the walker said (since 0.38): History shows
     * it as one, and it leaves the walking speed alone. The watch records
     * it as a walk, and so does Garmin Connect until changed there.
     */
    val run: Boolean = false,
) {
    /** What History calls it: the walker's name for it, or the destination's. */
    val name: String get() = title ?: destination.name

    /** The times of [walked]'s part [index]; empty when the watch sent none (before 0.20). */
    fun timesOf(index: Int): List<Instant> = walkedAt.getOrNull(index)?.takeIf { it.size == walked[index].size }.orEmpty()

    /** [walkedAt] with one entry for each part of [walked], empty where it has no times. */
    val walkedTimes: List<List<Instant>> get() = walked.indices.map(::timesOf)

    /** This journey with [track] walked after what it has, split where it jumps, with its times [at] when there is one for each point. */
    fun walkedOn(track: List<LatLon>, at: List<Instant>): Journey {
        val (parts, times) = timedParts(track, at)
        return copy(walked = walked + parts, walkedAt = walkedTimes + times)
    }

    /** The recorded time on foot: all of a walk's, and a trip's walks. */
    val walkingSeconds: Long get() = if (riddenByBike) 0 else recorded?.timerSeconds ?: 0

    val cyclingSeconds: Long get() = if (riddenByBike) recorded?.timerSeconds ?: 0 else 0

    /** The time aboard public transport. */
    val transitSeconds: Long get() = recorded?.aboardSeconds ?: 0

    val walkingMetres: Double get() = if (riddenByBike) 0.0 else recorded?.distanceMetres ?: 0.0

    val cyclingMetres: Double get() = if (riddenByBike) recorded?.distanceMetres ?: 0.0 else 0.0

    /**
     * The lines ridden: those the watch followed, which a missed vehicle or a
     * reroute can change, or before it reported (and before 0.26) those planned.
     */
    val lines: List<JourneyLine>
        get() = recorded?.rides.orEmpty().map { JourneyLine(it.kind, it.line, it.colour) }
            .ifEmpty { rides.map { JourneyLine(it.kind, it.line, it.colour) } }

    /** When it began: the recording's start, or Send to watch before the watch reported. */
    val began: Instant get() = recorded?.start ?: sent

    /** Ridden on a bike: sent as a ride, or recorded as one by the watch. */
    val riddenByBike: Boolean get() = mode == TravelMode.CYCLE || recorded?.ride == true

    /**
     * When the phone's time for the route said the walker would arrive,
     * counted from when they set off ([Stops.setOff]), or from a new
     * destination sent on the way: null for a public transport trip, whose
     * timetable decides, and without a recorded arrival or a time to count.
     */
    val estimatedArrival: Instant?
        get() {
            if (mode == TravelMode.TRANSIT || plannedSeconds <= 0 || recorded?.arrived == null) return null
            val setOff = Stops.setOff(this) ?: return null
            val newDestination = events.lastOrNull { it.kind == JourneyEvent.Kind.NEW_DESTINATION }?.at
            val from = if (newDestination != null && newDestination.isAfter(setOff)) newDestination else setOff
            return from.plusMillis((plannedSeconds * 1000).toLong())
        }

    /**
     * The time moving of a walk or ride ([Stops.movingSeconds]); null for a
     * public transport trip, whose rides the watch does not follow, and
     * without times (before 0.20).
     */
    val movingSeconds: Long?
        get() = if (mode == TravelMode.TRANSIT || transitSeconds > 0) null else Stops.movingSeconds(walked, walkedTimes)

    /** A ride recorded at a walking speed: most likely a walk sent as a ride ([slowForARide]). */
    val looksLikeAWalk: Boolean
        get() = riddenByBike && mode != TravelMode.TRANSIT && recorded?.let { slowForARide(it.distanceMetres, it.timerSeconds) } == true

    /** A walk at a running pace that is not called a run yet ([fastForAWalk]). */
    val looksLikeARun: Boolean
        get() = mode == TravelMode.WALK && !riddenByBike && !run && recorded?.let { fastForAWalk(it.distanceMetres, movingSeconds ?: it.timerSeconds) } == true

    override fun toString() = "Journey($id, $mode, ${routeIds.size} routes, ${if (recorded == null) "not recorded" else "recorded"})"

    companion object {
        /** Consecutive track points farther apart than this belong to different parts of the way walked. */
        const val GAP_METRES = 500.0

        /**
         * A city ride averages 12–20 km/h on the timer, stops at lights
         * included, and a walk 4–6: a ride below this was most likely a walk.
         */
        const val SLOW_RIDE_KMH = 8.0

        /** A shorter ride, as a test round the block, is never called slow. */
        const val SLOW_RIDE_SECONDS = 300L

        /**
         * A brisk walk reaches 6.5 km/h and the slowest jog about 8, so a
         * walk faster than this while moving was most likely a run.
         */
        const val RUN_KMH = 7.5

        /** True when [metres] in [movingSeconds] on foot, over 5 minutes or more, is a running pace. */
        fun fastForAWalk(metres: Double, movingSeconds: Long): Boolean =
            movingSeconds >= SLOW_RIDE_SECONDS && metres * 3.6 / movingSeconds >= RUN_KMH

        /** True when [metres] in [timerSeconds] on a bike is a walking speed. */
        fun slowForARide(metres: Double, timerSeconds: Long): Boolean =
            timerSeconds >= SLOW_RIDE_SECONDS && metres * 3.6 / timerSeconds < SLOW_RIDE_KMH

        /** Splits a track where it jumps, as over a ride on public transport, which the watch leaves out. */
        fun parts(track: List<LatLon>): List<List<LatLon>> = partRanges(track).map { track.slice(it) }

        /** The [parts] of [track], and the times [at] of each part's points: none unless there is one for every point. */
        fun timedParts(track: List<LatLon>, at: List<Instant>): Pair<List<List<LatLon>>, List<List<Instant>>> {
            val ranges = partRanges(track)
            val timed = at.size == track.size
            return ranges.map { track.slice(it) } to ranges.map { if (timed) at.slice(it) else emptyList() }
        }

        /** The indices of each of [parts], leaving out lone points. */
        private fun partRanges(track: List<LatLon>): List<IntRange> {
            val ranges = ArrayList<IntRange>()
            var first = 0
            for (i in 1..track.size) {
                if (i == track.size || Geometry.metres(track[i - 1], track[i]) > GAP_METRES) {
                    if (i - first >= 2) ranges.add(first until i)
                    first = i
                }
            }
            return ranges
        }
    }
}

/** A ride on public transport along [Journey.planned], from point [board] to point [alight]; no [kind] before 0.26. */
data class JourneyRide(val board: Int, val alight: Int, val line: String, val colour: Int?, val kind: TransitKind? = null)

/** A line the walker rode, for its badge. */
data class JourneyLine(val kind: TransitKind?, val line: String, val colour: Int?)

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
    /** The rides on public transport taken, in order; empty before 0.26. */
    val rides: List<RideTaken> = emptyList(),
    /** Per recording, so a restart or an old summary never invents a battery reading. */
    val diagnostics: Map<Instant, RideTotals> = emptyMap(),
) {
    /** From the start to the end on the watch, stops and pauses included. */
    val totalSeconds: Long get() = Duration.between(start, end).seconds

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
            diagnostics = diagnostics + measurements(summary),
            rides = (rides + summary.rides).sortedBy { it.boarded },
        )
    }

    companion object {
        private fun measurements(summary: WatchSummary) =
            summary.diagnostics?.let { mapOf(summary.start to it.totals) }.orEmpty()

        fun of(summary: WatchSummary) = Recorded(
            summary.start, summary.end, summary.distanceMetres, summary.timerSeconds, summary.aboardSeconds,
            summary.averageHeartRate, summary.maxHeartRate, summary.ascentMetres, summary.arrived,
            summary.ride, summary.keptOnGarmin, listOf(summary.start), summary.rides, measurements(summary),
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
