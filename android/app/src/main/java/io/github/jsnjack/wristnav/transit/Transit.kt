package io.github.jsnjack.wristnav.transit

import io.github.jsnjack.wristnav.geo.LatLon
import java.time.Instant

/** What the walker rides, as the options and the trip chips name it; [code] is its number in the watch's messages. */
enum class TransitKind(val code: Int) { BUS(0), METRO(1), TRAM(2), TRAIN(3), FERRY(4), OTHER(5) }

/** The order of the trips: as the planner found them, or by fewer transfers or less walking. */
enum class TransitPreference { BEST, FEWER_TRANSFERS, LESS_WALKING }

/**
 * What to plan public transport with, as in Google Maps: when ([time], null
 * for now, as a departure or with [arriveBy] an arrival), which [kinds] to
 * ride, the [preference] that orders the trips, and step-free routes for a
 * [wheelchair].
 */
data class TransitOptions(
    val time: Instant? = null,
    val arriveBy: Boolean = false,
    val kinds: Set<TransitKind> = CHOOSABLE,
    val preference: TransitPreference = TransitPreference.BEST,
    val wheelchair: Boolean = false,
) {
    companion object {
        /** The kinds the walker can choose; OTHER (cable cars, funiculars) rides along when all are chosen. */
        val CHOOSABLE: Set<TransitKind> = setOf(TransitKind.BUS, TransitKind.METRO, TransitKind.TRAM, TransitKind.TRAIN, TransitKind.FERRY)
    }
}

/** When public transport is planned for: now when [time] is null, else a departure, or with [arriveBy] an arrival. */
data class TransitWhen(val time: Instant? = null, val arriveBy: Boolean = false)

/**
 * A stop or a trip's end: its [name] without the town ("Vijzelgracht" for
 * "Amsterdam, Vijzelgracht"; empty at the walker's own start and end), where
 * it is, the times there (live where the planner had them), its [platform]
 * and its OpenStreetMap [level] (−2 is two floors underground; null when
 * unknown). [id] is the planner's for the stop or platform.
 */
data class Stop(
    val name: String,
    val position: LatLon,
    val arrival: Instant? = null,
    val departure: Instant? = null,
    val platform: String? = null,
    val level: Double? = null,
    val id: String? = null,
)

/** One part of a trip: a walk or a ride, along [points], from [from] to [to]. */
sealed interface Leg {
    val from: Stop
    val to: Stop
    val points: List<LatLon>
    val start: Instant
    val end: Instant

    val seconds: Long get() = end.epochSecond - start.epochSecond
}

data class WalkLeg(
    override val from: Stop,
    override val to: Stop,
    override val points: List<LatLon>,
    override val start: Instant,
    override val end: Instant,
    val metres: Double,
    /** The planner's walk piece by piece, with floors and stairs where OpenStreetMap has them; for StationGuide. */
    val steps: List<WalkStep> = emptyList(),
) : Leg

/**
 * One piece of a [WalkLeg], from [from] to [to] over [metres]. [stairs] and
 * [lift] say how it goes; [levelA] and [levelB] are the floors of its map
 * way, which may run against the walker, and 0 also stands for "not tagged".
 * [name] is the way's: a street, a passage or a platform's number.
 */
data class WalkStep(
    val metres: Double,
    val levelA: Double,
    val levelB: Double,
    val name: String,
    val from: LatLon,
    val to: LatLon,
    val stairs: Boolean = false,
    val lift: Boolean = false,
)

/**
 * A ride on [line] ("52") towards [headsign] ("Noord"), with the line's own
 * colour (ARGB; null when the planner has none), the [stops] in between and
 * whether its times are live ([realTime]). [tripId] is the planner's for this
 * run of the vehicle, the same in every answer.
 */
data class RideLeg(
    override val from: Stop,
    override val to: Stop,
    override val points: List<LatLon>,
    override val start: Instant,
    override val end: Instant,
    val kind: TransitKind,
    val line: String,
    val headsign: String,
    val agency: String,
    val colour: Int?,
    val stops: List<Stop>,
    val realTime: Boolean,
    val tripId: String? = null,
    val cancelled: Boolean = false,
) : Leg {
    /** The stops the vehicle makes up to the walker's, that one included. */
    val stopCount: Int get() = stops.size + 1
}

/**
 * For a walker who stays aboard past their stop: the vehicle's [next] stop,
 * and the rides [back] from there to the walker's stop, by time.
 */
data class WayBack(val next: String, val back: List<RideLeg>)

/** One way there: its legs in order, when it starts and ends, and how often the walker changes. */
data class Trip(val legs: List<Leg>, val start: Instant, val end: Instant, val transfers: Int) {
    val seconds: Long get() = end.epochSecond - start.epochSecond
    val rides: List<RideLeg> get() = legs.filterIsInstance<RideLeg>()
    val walkSeconds: Long get() = legs.filterIsInstance<WalkLeg>().sumOf { it.seconds }
    val walkMetres: Double get() = legs.filterIsInstance<WalkLeg>().sumOf { it.metres }

    /** All the way on foot: the planner found walking quicker or as quick. */
    val walkOnly: Boolean get() = rides.isEmpty()

    /** Every point of the trip in order, without a point repeated where two legs meet. */
    val points: List<LatLon>
        get() = legs.flatMapIndexed { i, leg -> if (i > 0 && leg.points.firstOrNull() == legs[i - 1].points.lastOrNull()) leg.points.drop(1) else leg.points }
}

/**
 * The trips for one request, and the cursors that ask the planner for
 * [earlier] and [later] ones with the same options; null when there are none.
 * [recommended] is the one of the first answer to take ([Transitous.recommended]).
 */
data class TripPage(
    val trips: List<Trip>,
    val earlier: String? = null,
    val later: String? = null,
    val recommended: Trip? = null,
)
