package io.github.jsnjack.wristnav.transit

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.Ride
import io.github.jsnjack.wristnav.route.RideStop
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.track.TrackRoute
import java.time.Instant
import kotlin.math.roundToInt

/**
 * A public transport [Trip] as one route for the watch (docs/routing.md,
 * "Public transport"): every leg's line end to end, with turns at the bends
 * of the walking legs, as on a GPX track, a BOARD turn where each ride
 * starts ("52 to Noord") and an ALIGHT turn at the stop to get off at, and
 * the rides with their stops on the route's points.
 */
object TripRoute {
    /** The longest line and direction a BOARD turn names; the watch shows about 20 characters. */
    private const val MAX_NAME = 32

    fun of(trip: Trip): WalkRoute {
        val points = ArrayList<LatLon>()
        val turns = ArrayList<Turn>()
        val rides = ArrayList<Ride>()
        val grid = Grid(trip.legs.first().points.first())
        for (leg in trip.legs) {
            val first = if (points.isNotEmpty() && points.last() == leg.points.first()) points.size - 1 else points.size
            val added = if (first < points.size) leg.points.drop(1) else leg.points
            points.addAll(added)
            val last = points.size - 1
            when (leg) {
                is WalkLeg -> if (last - first >= 2) {
                    val bends = TrackRoute.bends(points.subList(first, last + 1).map(grid::toPoint))
                    turns.addAll(bends.map { it.copy(index = it.index + first) })
                }
                is RideLeg -> {
                    turns.add(Turn(first, TurnCode.BOARD, boardName(leg)))
                    turns.add(Turn(last, TurnCode.ALIGHT, leg.to.name))
                    rides.add(ride(leg, points, first, last))
                }
            }
        }
        val length = points.zipWithNext { a, b -> Geometry.metres(a, b) }.sum()
        return WalkRoute(
            points = points,
            turns = WalkRoute.withArrival(points, turns),
            distanceMetres = length,
            durationSeconds = trip.seconds.toDouble(),
            provider = null,
            rides = rides,
            ways = StationGuide.ways(trip),
        )
    }

    /** "52 to Noord", or the line alone without a direction; the watch's fonts have no arrow. */
    fun boardName(leg: RideLeg): String =
        (if (leg.headsign.isEmpty()) leg.line else "${leg.line} to ${leg.headsign}").take(MAX_NAME)

    /**
     * The ride from point [first] to [last]: each stop at the nearest point
     * after the one before, so a line that passes near a stop twice still
     * keeps them in order; the walker's own stop is the last point.
     */
    private fun ride(leg: RideLeg, points: List<LatLon>, first: Int, last: Int): Ride {
        val indices = stopPoints(leg.stops, points, first, last)
        val stops = leg.stops.mapIndexed { i, stop -> RideStop(indices[i], stop.name, arrival(stop, leg)) } +
            RideStop(last, leg.to.name, leg.end)
        return Ride(
            board = first,
            alight = last,
            kind = leg.kind,
            line = leg.line,
            headsign = leg.headsign,
            colour = leg.colour,
            platform = leg.from.platform,
            departs = leg.start,
            arrives = leg.end,
            stops = stops,
            boardName = leg.from.name,
            tripId = leg.tripId,
        )
    }

    /** When the vehicle of [leg] reaches [stop]. */
    fun arrival(stop: Stop, leg: RideLeg): Instant = stop.arrival ?: stop.departure ?: leg.start

    /** The point of each of [stops] on a ride from point [first] to [last]. */
    private fun stopPoints(stops: List<Stop>, points: List<LatLon>, first: Int, last: Int): List<Int> {
        var from = first
        return stops.map { stop ->
            var best = from
            for (i in from..last) {
                if (Geometry.metres(points[i], stop.position) < Geometry.metres(points[best], stop.position)) best = i
            }
            // A stop never shares the point where the walker gets on or off.
            from = best.coerceIn(first + 1, maxOf(first + 1, last - 1))
            from
        }
    }

    /**
     * How far along [ride] of [route] the stops of [leg] are, another vehicle
     * between the same two stops, in thousandths of the ride's length; the
     * last, the walker's own, is 1000. The watch counts stops by them.
     */
    fun stopParts(leg: RideLeg, route: WalkRoute, ride: Ride): List<Int> {
        val points = route.points.subList(ride.board, ride.alight + 1)
        val along = points.zipWithNext { a, b -> Geometry.metres(a, b) }.runningFold(0.0, Double::plus)
        val length = along.last()
        return stopPoints(leg.stops, points, 0, points.size - 1)
            .map { if (length > 0) (along[it.coerceAtMost(points.size - 1)] * 1000 / length).roundToInt() else 1000 } + 1000
    }
}
