package io.github.jsnjack.wristnav.nav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.transit.Leg
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.transit.TripPage
import io.github.jsnjack.wristnav.transit.WalkLeg
import io.github.jsnjack.wristnav.watch.WatchSummary
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What was offered, chosen and how it turned out, in words for the log
 * ([PhoneLog]), to find what to improve: lengths, times, counts and kinds,
 * never the name of a place, street, line or stop. Only [position] and
 * [positions] hold positions, for the phone's own file.
 */
class TripLog(private val zone: () -> ZoneId = ZoneId::systemDefault) {
    /** "FOSSGIS, 1.2 km, 15 min, 80 points, 6 turns (3 LEFT, 3 RIGHT), 4 named, closest 12 m apart". */
    fun route(route: WalkRoute, metresBetween: (Int, Int) -> Double): String {
        val turns = route.turns.filter { it.code != TurnCode.ARRIVE }
        val kinds = turns.groupingBy { it.code }.eachCount().entries.sortedBy { it.key }.joinToString(", ") { "${it.value} ${it.key}" }
        val closest = turns.zipWithNext { a, b -> metresBetween(a.index, b.index) }.minOrNull()
        return "${route.provider ?: "no router"}, ${kilometres(route.distanceMetres)}, ${minutes(route.durationSeconds.toLong())}, " +
            "${route.points.size} points, ${turns.size} turns" + (if (kinds.isEmpty()) "" else " ($kinds)") +
            ", ${turns.count { it.name.isNotEmpty() }} named" + (closest?.let { ", closest ${it.roundToInt()} m apart" }.orEmpty())
    }

    /** One line for each trip the planner offered, the recommended one marked. */
    fun trips(page: TripPage): List<String> =
        page.trips.mapIndexed { i, trip -> "trip ${i + 1} of ${page.trips.size}${if (trip == page.recommended) ", recommended" else ""}: ${trip(trip)}" }

    /** "18:20 to 18:45, 25 min, 0 changes, 600 m on foot: walk 400 m 6 min > TRAM 18:28 to 18:40 timetable 4 stops > …". */
    fun trip(trip: Trip): String =
        "${clock(trip.start)} to ${clock(trip.end)}, ${minutes(trip.seconds)}, ${trip.transfers} changes, " +
            "${trip.walkMetres.roundToInt()} m on foot: " + trip.legs.joinToString(" > ", transform = ::leg)

    private fun leg(leg: Leg): String = when (leg) {
        is WalkLeg -> "walk ${leg.metres.roundToInt()} m ${minutes(leg.seconds)}"
        is RideLeg -> "${leg.kind} ${departure(leg)} to ${clock(leg.end)}, ${leg.stopCount} stops"
    }

    /** When each of [rides] leaves: "18:28 timetable, 18:31 live". */
    fun departures(rides: List<RideLeg>): String = rides.joinToString(", ", transform = ::departure)

    private fun departure(ride: RideLeg) =
        "${clock(ride.start)} ${if (ride.realTime) "live" else "timetable"}" + if (ride.cancelled) " cancelled" else ""

    /** How far the vehicle was from its expected time at a stop; [expected] is null when the stop has none. */
    fun lateness(at: Instant, expected: Instant?): String {
        val seconds = Duration.between(expected ?: return "no expected time", at).seconds
        return "${abs(seconds)} s ${if (seconds < 0) "before" else "after"} the expected ${clock(expected)}"
    }

    /** The recording against the [route] planned last; null when the phone no longer has one. */
    fun ended(summary: WatchSummary, route: WalkRoute?, reroutes: Int): String {
        val own = summary.timerSeconds
        val planned = route?.let { ", last route ${kilometres(it.distanceMetres)} ${minutes(it.durationSeconds.toLong())}" }.orEmpty()
        val speed = if (own > 0) ", %.1f km/h".format(Locale.ROOT, summary.distanceMetres / own * 3.6) else ""
        val arrived = summary.arrived?.let { "arrived ${clock(it)}" } ?: "not arrived"
        val rides = summary.rides.joinToString("") { ", ${it.kind} ${clock(it.boarded)} to ${clock(it.left)}" }
        return "${if (summary.ride) "ride" else "walk"} ${clock(summary.start)} to ${clock(summary.end)}, " +
            "${kilometres(summary.distanceMetres)} in ${minutes(own)}$speed, aboard ${minutes(summary.aboardSeconds)}, $arrived, " +
            "$reroutes reroutes$planned$rides"
    }

    /** A position to about 1 m. */
    fun position(at: LatLon): String = "%.5f,%.5f".format(Locale.ROOT, at.lat, at.lon)

    /** Route [id] with its points, [POINTS_A_LINE] a line, and its turns by the numbers the watch's alerts use. */
    fun positions(id: Int, route: WalkRoute): List<String> =
        route.points.chunked(POINTS_A_LINE).mapIndexed { i, points ->
            "route $id from point ${i * POINTS_A_LINE}: ${points.joinToString(" ", transform = ::position)}"
        } + route.turns.mapIndexed { i, turn -> "route $id turn $i ${turn.code}: ${position(route.points[turn.index])}" }

    private fun kilometres(metres: Double) = "%.2f km".format(Locale.ROOT, metres / 1000)

    private fun minutes(seconds: Long) = "%.1f min".format(Locale.ROOT, seconds / 60.0)

    private fun clock(at: Instant): String = FORMAT.format(at.atZone(zone()))

    private companion object {
        const val POINTS_A_LINE = 100
        val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)
    }
}
