package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon

/** One line of History's heatmap: part of a way walked, a ride by bike, or a ride on public transport. */
data class HeatLine(val points: List<LatLon>, val kind: Kind) {
    enum class Kind { WALK, CYCLE, TRANSIT }
}

/**
 * History's heatmap (docs/navigation.md, "History"): every way walked or
 * ridden on one map, each a faint line in its mode's colour, so a street
 * taken often turns solid. Only what the watch recorded counts, never a
 * plan: a journey sent but never walked would draw a street not taken. A
 * public transport trip adds its rides from the plan, which the watch does
 * not record.
 */
object Heatmap {
    /** The camera fits the journeys whose middle is within this of the usual middle. */
    const val FOCUS_METRES = 25_000.0

    /** The lines of [journeys], oldest first so the newest draw on top. */
    fun lines(journeys: List<Journey>): List<HeatLine> = journeys.sortedBy { it.began }.flatMap { journey ->
        if (journey.walked.isEmpty()) return@flatMap emptyList()
        val own = if (journey.riddenByBike) HeatLine.Kind.CYCLE else HeatLine.Kind.WALK
        val walked = journey.walked.filter { it.size >= 2 }.map { HeatLine(it, own) }
        val rides = journey.rides.filter { it.board < it.alight && it.alight < journey.planned.size }
            .map { HeatLine(journey.planned.subList(it.board, it.alight + 1), HeatLine.Kind.TRANSIT) }
        rides + walked
    }

    /**
     * Two corners of the area the map opens on: where most journeys were,
     * so that one far away, as on holiday, does not zoom the map out to half
     * a continent. Empty without lines.
     */
    fun focus(lines: List<HeatLine>): List<LatLon> {
        val middles = lines.map { middle(it.points) }
        if (middles.isEmpty()) return emptyList()
        val usual = LatLon(middles.map { it.lat }.sorted()[middles.size / 2], middles.map { it.lon }.sorted()[middles.size / 2])
        val near = lines.filterIndexed { i, _ -> Geometry.metres(middles[i], usual) <= FOCUS_METRES }.flatMap { it.points }
        if (near.isEmpty()) return emptyList()
        return listOf(LatLon(near.minOf { it.lat }, near.minOf { it.lon }), LatLon(near.maxOf { it.lat }, near.maxOf { it.lon }))
    }

    private fun middle(points: List<LatLon>) = LatLon((points.minOf { it.lat } + points.maxOf { it.lat }) / 2, (points.minOf { it.lon } + points.maxOf { it.lon }) / 2)
}
