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
        val stops = ArrayList<RideStop>()
        var from = first
        for (stop in leg.stops) {
            var best = from
            for (i in from..last) {
                if (Geometry.metres(points[i], stop.position) < Geometry.metres(points[best], stop.position)) best = i
            }
            // A stop never shares the point where the walker gets on or off.
            val index = best.coerceIn(first + 1, maxOf(first + 1, last - 1))
            stops.add(RideStop(index, stop.name, stop.arrival ?: stop.departure ?: leg.start))
            from = index
        }
        stops.add(RideStop(last, leg.to.name, leg.end))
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
        )
    }
}
