package io.github.jsnjack.wristnav.transit

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.StationAction
import io.github.jsnjack.wristnav.route.StationStep
import io.github.jsnjack.wristnav.route.StationWay
import io.github.jsnjack.wristnav.route.TrainPart
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.Entrance
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The way through metro and train stations, for the watch where GPS does not
 * reach (docs/routing.md, "Inside stations"): the floors, stairs, passages,
 * entrance and platform on the planner's walk, and the part of the train to
 * board for the way out.
 *
 * OpenStreetMap knows some stations inside out and others not at all, so
 * this says only what fits together: where the floors do not add up, only the
 * platform or the exit stays, and the walker follows the signs.
 */
object StationGuide {
    /** More changes of floor than this are the planner lost in a station's map (Amsterdam Centraal gave 12). */
    private const val MAX_FLOORS = 4

    /** Within this of a walk's start in the street, being on another floor is the planner's mistake. */
    private const val STREET_METRES = 5.0

    /** Half a metro platform and a little: stairs farther from the stop are not the first ones. */
    private const val UNTAGGED_METRES = 70.0

    /** Two flights with less than this between them are one. */
    private const val LANDING_METRES = 8.0

    /** A named passage is worth a line from this length. */
    private const val PASSAGE_METRES = 15.0

    /** A passage this long shows the way even where the floors around it do not add up. */
    private const val LONG_PASSAGE_METRES = 40.0

    /** An entrance belongs to stairs that start or end this close to it, and closer by [ENTRANCE_CLEAR_METRES] than any other. */
    private const val ENTRANCE_METRES = 20.0
    private const val ENTRANCE_CLEAR_METRES = 10.0

    /** A platform as long as a metro train: on a longer one its front is not the train's. */
    private val PLATFORM_METRES = 85.0..150.0

    /** How far the planner's stop may lie from its platform. */
    private const val PLATFORM_NEAR_METRES = 60.0

    /** The way through the station on each walk of [trip]: before every ride and after the last. */
    fun ways(trip: Trip, entrances: List<Entrance> = emptyList()): List<StationWay?> {
        val rides = trip.rides
        if (rides.isEmpty()) return emptyList()
        return (0..rides.size).map { i -> way(rides.getOrNull(i - 1), walks(trip, i), rides.getOrNull(i), entrances) }
    }

    /** [route], made of [trip], with the entrances' names and the part of each train to board. */
    fun complete(route: WalkRoute, trip: Trip, entrances: List<Entrance>, platforms: List<Platform> = Platforms.metro): WalkRoute {
        val rides = trip.rides
        if (rides.size != route.rides.size) return route
        val ways = ways(trip, entrances)
        return route.copy(
            ways = ways,
            rides = route.rides.mapIndexed { i, ride ->
                // Where the way out is not known in full, its first stairs may be the wrong ones.
                val known = (ways[i + 1]?.steps?.size ?: 0) > 1
                ride.copy(part = if (known) partToBoard(rides[i], walks(trip, i + 1), platforms) else null)
            },
        )
    }

    /** The stops whose stations have a way through. */
    fun stations(trip: Trip): List<LatLon> =
        trip.rides.filter(::inStation).flatMap { listOf(it.from.position, it.to.position) }

    private fun inStation(ride: RideLeg) = ride.kind == TransitKind.METRO || ride.kind == TransitKind.TRAIN

    /** The walks before ride [index] of [trip], or after its last ride. */
    private fun walks(trip: Trip, index: Int): List<WalkLeg> {
        var ride = 0
        return trip.legs.mapNotNull { leg ->
            if (leg is RideLeg) ride++
            (leg as? WalkLeg)?.takeIf { ride == index }
        }
    }

    private fun way(off: RideLeg?, walks: List<WalkLeg>, on: RideLeg?, entrances: List<Entrance>): StationWay? {
        val from = off?.takeIf(::inStation)
        val to = on?.takeIf(::inStation)
        if (from == null && to == null) return null
        val last = if (to != null) StationAction.PLATFORM to to.from.platform.orEmpty() else StationAction.EXIT to ""
        val steps = walks.flatMap { it.steps }
        val details = inside(steps, from, to, listOfNotNull(from?.to?.name, to?.from?.name), entrances)
        val seconds = walks.sumOf { it.seconds }.toInt()
        val metres = steps.sumOf { it.metres }
        if (details != null) return StationWay(seconds, details)
        val end = StationStep(last.first, last.second, if (to != null && from != null) metres.roundToInt() else 0)
        val passage = longPassage(steps, listOfNotNull(from?.to?.name, to?.from?.name)) ?: return StationWay(seconds, listOf(end))
        return StationWay(seconds, listOf(StationStep(StationAction.THROUGH, passage, 0), end.copy(metres = 0)))
    }

    /**
     * The one long named passage on the way, such as Amsterdam Centraal's
     * "Oosttunnel": its name is on the signs, so it helps also where the map
     * has the floors wrong. Null with none, or with another beside it, however
     * short: then the planner wandered through the station.
     */
    private fun longPassage(steps: List<WalkStep>, stations: List<String>): String? =
        steps.filter { !it.stairs && (it.levelA != 0.0 || it.levelB != 0.0) && isPassage(it.name, stations) }
            .groupBy { it.name }
            .entries.singleOrNull()
            ?.takeIf { (_, part) -> part.sumOf { it.metres } >= LONG_PASSAGE_METRES }
            ?.key

    /** What the walker meets on the way, [at] metres from its start and past it at [end]. */
    private class Mark(val action: StationAction, val name: String, val at: Double, var end: Double, val from: LatLon, var to: LatLon, val level: Double? = null)

    /** The steps of a walk inside its stations, or null when the map says nothing or the floors do not add up. */
    private fun inside(steps: List<WalkStep>, from: RideLeg?, to: RideLeg?, stations: List<String>, entrances: List<Entrance>): List<StationStep>? {
        // A walk from the street starts on the ground; a platform may have no known floor.
        var level: Double? = if (from != null) from.to.level else 0.0
        val marks = ArrayList<Mark>()
        var along = 0.0
        for (step in steps) {
            val at = along
            along += step.metres
            if (step.stairs || step.lift) {
                val target = other(step, level)
                val up = if (target == null || level == null) null else target > level
                val action = when {
                    up == null -> if (step.lift) null else StationAction.STAIRS
                    step.lift -> if (up) StationAction.LIFT_UP else StationAction.LIFT_DOWN
                    else -> if (up) StationAction.STAIRS_UP else StationAction.STAIRS_DOWN
                }
                // Off a train, stairs without a floor are its platform's own only close by.
                if (action == StationAction.STAIRS && from != null && marks.isEmpty() && at > UNTAGGED_METRES) return null
                if (target != null) level = target else if (step.levelA != step.levelB) return null
                if (action != null) add(marks, Mark(action, "", at, along, step.from, step.to, target))
            } else if (step.levelA != 0.0 && step.levelA == step.levelB && step.levelA != level) {
                // Another floor without stairs on the map; from an unknown floor this only names it.
                val before = level
                level = step.levelA
                if (before != null) {
                    // The planner put the walker's street end inside the station, or lost a floor.
                    if (abs(step.levelA - before) > 1 || (from == null && at < STREET_METRES)) return null
                    val action = if (step.levelA > before) StationAction.UP else StationAction.DOWN
                    add(marks, Mark(action, "", at, at, step.from, step.from, step.levelA))
                }
            }
            if (!step.stairs && isPassage(step.name, stations)) {
                val open = marks.lastOrNull()
                if (open?.action == StationAction.THROUGH && open.name == step.name) {
                    open.end = along
                    open.to = step.to
                } else {
                    marks.add(Mark(StationAction.THROUGH, step.name, at, along, step.from, step.to))
                }
            }
        }
        val floors = marks.filter { it.action != StationAction.THROUGH }
        if (floors.isEmpty() || floors.size > MAX_FLOORS) return null
        // The platform's own floor checks the count.
        val platform = to?.from?.level
        if (platform != null && platform != 0.0 && level != platform) return null
        // Streets on the way to the first stairs, or after the last, are the map's to show.
        var kept: List<Mark> = marks.filter { it.action != StationAction.THROUGH || it.end - it.at >= PASSAGE_METRES }
        if (from == null) kept = kept.dropWhile { it.action == StationAction.THROUGH }
        if (to == null) kept = kept.dropLastWhile { it.action == StationAction.THROUGH }
        val out = ArrayList<StationStep>()
        // On a walk from the street GPS leads to the first stairs, so distances count from there.
        var last = if (from == null) kept.first().at else 0.0
        if (from == null) entrance(kept.first(), entrances)?.let { out.add(StationStep(StationAction.ENTRANCE, it, 0)) }
        for (mark in kept) {
            val name = mark.level?.let(::floorName) ?: mark.name
            out.add(StationStep(mark.action, name, (mark.at - last).coerceAtLeast(0.0).roundToInt()))
            // The next distance counts from the far end of a flight, and from the start of a passage.
            last = if (mark.action == StationAction.THROUGH) mark.at else mark.end
        }
        if (to != null) {
            out.add(StationStep(StationAction.PLATFORM, to.from.platform.orEmpty(), (along - last).coerceAtLeast(0.0).roundToInt()))
        } else {
            out.add(StationStep(StationAction.EXIT, entrance(kept.last(), entrances).orEmpty(), 0))
        }
        return out
    }

    /** Adds [mark], or lengthens the last flight when it goes on after a landing. */
    private fun add(marks: MutableList<Mark>, mark: Mark) {
        val last = marks.lastOrNull()
        val stairs = mark.action == StationAction.STAIRS_UP || mark.action == StationAction.STAIRS_DOWN || mark.action == StationAction.STAIRS
        if (stairs && last?.action == mark.action && mark.at - last.end < LANDING_METRES) {
            marks[marks.size - 1] = Mark(mark.action, "", last.at, mark.end, last.from, mark.to, mark.level)
        } else {
            marks.add(mark)
        }
    }

    /**
     * The floor at the far end of stairs or a lift for a walker on [level]:
     * the map's way may be drawn against them. Null when the map gives one
     * floor for both ends, or neither is the walker's.
     */
    private fun other(step: WalkStep, level: Double?): Double? = when {
        step.levelA == step.levelB -> null
        level == step.levelA -> step.levelB
        level == step.levelB -> step.levelA
        else -> null
    }

    /** "Stationshal" or "Oosttunnel", but not a platform's "11a" or the station's own name on its platform. */
    private fun isPassage(name: String, stations: List<String>) =
        name.count(Char::isLetter) >= 4 && name.none(Char::isDigit) && stations.none { it.equals(name, ignoreCase = true) }

    /** "street level" for 0, else "floor -1"; half floors are not told apart. */
    private fun floorName(level: Double): String = when {
        abs(level) < 0.5 -> "street level"
        else -> "floor ${level.roundToInt()}"
    }

    /** The one entrance at either end of [mark]; null when none is near, or two are. */
    private fun entrance(mark: Mark, entrances: List<Entrance>): String? {
        val byDistance = entrances
            .map { it.name to minOf(Geometry.metres(it.at, mark.from), Geometry.metres(it.at, mark.to)) }
            .sortedBy { it.second }
        val (name, metres) = byDistance.firstOrNull() ?: return null
        val next = byDistance.firstOrNull { it.first != name }
        return name.takeIf { metres <= ENTRANCE_METRES && (next == null || next.second - metres >= ENTRANCE_CLEAR_METRES) }
    }

    /**
     * The part of the metro train that stops nearest the first stairs of the
     * way on from [ride]'s last stop. Only with a platform about as long as
     * the train, along the way the train runs; null otherwise, and for
     * trains, whose length the planner does not know.
     */
    fun partToBoard(ride: RideLeg, walks: List<WalkLeg>, platforms: List<Platform>): TrainPart? {
        if (ride.kind != TransitKind.METRO) return null
        // The planner's lift is seldom the way the walker takes.
        val stairs = walks.flatMap { it.steps }.firstOrNull { it.stairs || it.lift }?.takeIf { it.stairs } ?: return null
        val grid = Grid(ride.to.position)
        val stop = grid.toPoint(ride.to.position)
        // The way the train runs in: over the last 100 m or so of its line.
        val line = ride.points.map(grid::toPoint)
        val tail = line.lastOrNull { Geometry.distance(it, line.last()) >= 100 } ?: return null
        val length = Geometry.distance(tail, line.last())
        val dx = (line.last().x - tail.x) / length
        val dy = (line.last().y - tail.y) / length
        val parts = platforms.mapNotNull { platform ->
            val a = grid.toPoint(platform.a)
            val b = grid.toPoint(platform.b)
            val size = Geometry.distance(a, b)
            if (size !in PLATFORM_METRES || Geometry.distanceToSegment(stop, a, b) > PLATFORM_NEAR_METRES) return@mapNotNull null
            val along = ((b.x - a.x) * dx + (b.y - a.y) * dy) / size
            if (abs(along) < 0.9) return@mapNotNull null
            val (rear, front) = if (along > 0) a to b else b to a
            val at = grid.toPoint(stairs.from)
            val share = ((at.x - rear.x) * (front.x - rear.x) + (at.y - rear.y) * (front.y - rear.y)) / (size * size)
            // Stairs far beyond the platform belong to something else.
            if (share < -0.5 || share > 1.5) return@mapNotNull null
            if (share < 1.0 / 3) TrainPart.REAR else if (share > 2.0 / 3) TrainPart.FRONT else TrainPart.MIDDLE
        }
        // Both sides of the station must agree.
        return parts.distinct().singleOrNull()
    }
}

/** The two ends of a platform. */
data class Platform(val a: LatLon, val b: LatLon)

/** The Dutch metro platforms the app ships, from OpenStreetMap (scripts/metro-platforms.py). */
object Platforms {
    val metro: List<Platform> by lazy {
        Platforms::class.java.getResourceAsStream("/stations/metro-platforms.txt")?.bufferedReader()?.use { read(it.readText()) }.orEmpty()
    }

    fun read(text: String): List<Platform> = text.lineSequence().mapNotNull { line ->
        val n = line.trim().split(' ').map { it.toDoubleOrNull() ?: return@mapNotNull null }
        if (n.size == 4) Platform(LatLon(n[0], n[1]), LatLon(n[2], n[3])) else null
    }.toList()
}
