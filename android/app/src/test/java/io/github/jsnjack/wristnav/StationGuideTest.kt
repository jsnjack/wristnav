package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.StationAction
import io.github.jsnjack.wristnav.route.StationStep
import io.github.jsnjack.wristnav.route.StationWay
import io.github.jsnjack.wristnav.route.TrainPart
import io.github.jsnjack.wristnav.streets.Entrance
import io.github.jsnjack.wristnav.transit.Platform
import io.github.jsnjack.wristnav.transit.Platforms
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.StationGuide
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.transit.TripRoute
import io.github.jsnjack.wristnav.transit.WalkLeg
import io.github.jsnjack.wristnav.transit.WalkStep
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The way through stations, from Transitous's real answers of 2026-12-28
 * (transitous-stations.json): Vijzelgracht from the street and from a tram,
 * Amsterdam Zuid, Amsterdam Centraal and Utrecht Centraal.
 */
class StationGuideTest {
    private val trips = Transitous.parse(javaClass.getResource("/routes/transitous-stations.json")!!.readText()).trips

    /** As the map tiles have them. */
    private val entrances = listOf(
        Entrance("Lijnbaansgracht", LatLon(52.359880, 4.890735)),
        Entrance("Prinsengracht", LatLon(52.361826, 4.891437)),
        Entrance("Weteringcircuit", LatLon(52.359582, 4.891689)),
    )

    private fun StationWay.told() = steps.map { "${it.action} ${it.name}".trim() }

    @Test
    fun theWayDownToTheMetroHasItsEntranceFloorsAndPlatform() {
        val way = StationGuide.ways(trips[0], entrances).first()!!
        assertEquals(listOf("ENTRANCE Lijnbaansgracht", "STAIRS_DOWN floor -1", "STAIRS_DOWN floor -2", "PLATFORM 2"), way.told())
        // From the end of one flight to the next, and to the platform.
        assertEquals(listOf(0, 0, 31, 29), way.steps.map { it.metres })
        assertTrue(way.seconds > 300)
        // The planner's floors run against the walker on the second flight, and are 0 where unknown.
        assertEquals("ENTRANCE Weteringcircuit", StationGuide.ways(trips[1], entrances)[1]!!.told().first())
        // Without the tiles only the name is missing.
        assertEquals(listOf("STAIRS_DOWN floor -1", "STAIRS_DOWN floor -2", "PLATFORM 2"), StationGuide.ways(trips[0]).first()!!.told())
    }

    @Test
    fun aHallIsNamedAndTheWayOutEndsAtTheExit() {
        val utrecht = StationGuide.ways(trips[2])[2]!!
        assertEquals(listOf("STAIRS_UP floor 1", "THROUGH Stationshal", "STAIRS_DOWN street level", "EXIT"), utrecht.told())
        val zuid = StationGuide.ways(trips[2])[1]!!
        // Zuid's stairs have no floors on the map, so they have no direction either.
        assertEquals(listOf("STAIRS", "THROUGH Brittenpassage", "STAIRS", "PLATFORM 2"), zuid.told())
    }

    @Test
    fun aWayWhoseFloorsDoNotAddUpLeavesOnlyThePlatform() {
        // The planner goes up and down twelve times at Amsterdam Centraal.
        val centraal = StationGuide.ways(trips[3])[1]!!
        assertEquals(1, centraal.steps.size)
        assertEquals(StationAction.PLATFORM, centraal.steps.single().action)
        // A platform on another floor than the stairs lead to.
        val leg = trips[0].legs.first() as WalkLeg
        val metro = trips[0].rides.single()
        val wrong = Trip(listOf(leg, metro.copy(from = metro.from.copy(level = -3.0))), trips[0].start, trips[0].end, 0)
        assertEquals(listOf("PLATFORM 2"), StationGuide.ways(wrong, entrances).first()!!.told())
        // Stairs between two floors the walker is on neither of.
        val lost = leg.copy(steps = leg.steps.map { if (it.stairs) it.copy(levelA = it.levelA - 3, levelB = it.levelB - 3) else it })
        assertEquals(1, StationGuide.ways(Trip(listOf(lost, metro), trips[0].start, trips[0].end, 0)).first()!!.steps.size)
    }

    @Test
    fun aLongPassageIsNamedWhereTheFloorsDoNotAddUp() {
        // Amsterdam Centraal from platform 1 to tram 26: stairs without a floor, then two floors at once.
        val trip = Transitous.parse(javaClass.getResource("/routes/transitous-sloterdijk-tram.json")!!.readText()).trips.single()
        assertEquals(listOf("THROUGH Oosttunnel", "EXIT"), StationGuide.ways(trip)[1]!!.told())
    }

    @Test
    fun aFloorWithoutStairsCountsOnlyWhenItCanBeTrue() {
        val at = LatLon(51.918, 4.481)
        fun step(metres: Double, level: Double, stairsTo: Double? = null) = WalkStep(metres, level, stairsTo ?: level, "", at, at, stairs = stairsTo != null)
        fun told(vararg steps: WalkStep): List<String> {
            val leg = trips[0].legs.first() as WalkLeg
            val metro = trips[0].rides.single()
            val trip = Trip(listOf(leg.copy(steps = steps.toList()), metro.copy(from = metro.from.copy(level = -1.0))), trips[0].start, trips[0].end, 0)
            return StationGuide.ways(trip).first()!!.told()
        }
        // Rotterdam Beurs, 28 December 2026: the walk began two floors down, in the station.
        assertEquals(listOf("PLATFORM 2"), told(step(1.0, -2.0), step(10.0, -2.0, stairsTo = -1.0), step(40.0, -1.0)))
        assertEquals(listOf("PLATFORM 2"), told(step(1.0, -1.0), step(40.0, -1.0)))
        assertEquals(listOf("DOWN floor -1", "PLATFORM 2"), told(step(60.0, 0.0), step(40.0, -1.0)))
    }

    @Test
    fun stairsWithoutAFloorFarFromTheTrainAreNotTheFirst() {
        // Vijzelgracht from Noord, 28 December 2026: only the steps in the street were on the planner's way.
        val metro = trips[0].rides.single()
        val at = metro.to.position
        fun told(metres: Double): List<String> {
            val steps = listOf(WalkStep(metres, 0.0, 0.0, "", at, at), WalkStep(10.0, 0.0, 0.0, "", at, at, stairs = true))
            val leg = (trips[0].legs.last() as WalkLeg).copy(steps = steps)
            return StationGuide.ways(Trip(listOf(metro.copy(to = metro.to.copy(level = null)), leg), trips[0].start, trips[0].end, 0)).last()!!.told()
        }
        assertEquals(listOf("EXIT"), told(145.0))
        assertEquals(listOf("STAIRS", "EXIT"), told(20.0))
    }

    @Test
    fun entrancesSideBySideAreNotGuessed() {
        val both = entrances + Entrance("Vijzelstraat", LatLon(52.359900, 4.890740))
        assertTrue(StationGuide.ways(trips[0], both).first()!!.told().none { it.startsWith("ENTRANCE") })
    }

    /** A metro that runs 300 m north to its stop, with a platform of [metres] around it and stairs [stairs] m north of the stop. */
    private fun part(metres: Double, stairs: Double, turned: Boolean = false, platforms: Int = 1): TrainPart? {
        val grid = Grid(LatLon(52.36, 4.89))
        fun at(x: Double, y: Double) = grid.toLatLon(io.github.jsnjack.wristnav.geo.Point(x, y))
        val metro = trips[0].rides.single()
        val ride: RideLeg = metro.copy(points = listOf(at(0.0, -300.0), at(0.0, 0.0)), to = metro.to.copy(position = at(0.0, 0.0)))
        val step = WalkStep(20.0, -2.0, -1.0, "", at(5.0, stairs), at(5.0, stairs + 20), stairs = true)
        val walk = WalkLeg(ride.to, ride.to, listOf(at(0.0, 0.0)), ride.end, ride.end, 100.0, listOf(step))
        val ends = listOf(at(5.0, -metres / 2), at(5.0, metres / 2)).let { if (turned) it.reversed() else it }
        return StationGuide.partToBoard(ride, listOf(walk), List(platforms) { Platform(ends[0], ends[1]) })
    }

    @Test
    fun thePartToBoardIsTheOneAtTheWayOut() {
        assertEquals(TrainPart.FRONT, part(125.0, 60.0))
        assertEquals(TrainPart.FRONT, part(125.0, 60.0, turned = true))
        assertEquals(TrainPart.REAR, part(125.0, -60.0))
        assertEquals(TrainPart.MIDDLE, part(125.0, 0.0))
        assertEquals(TrainPart.FRONT, part(125.0, 60.0, platforms = 2))
        // A platform longer than the train, stairs far off, or no platform known.
        assertNull(part(190.0, 80.0))
        assertNull(part(125.0, 200.0))
        assertNull(part(125.0, 60.0, platforms = 0))
        // The app ships the platforms: Vijzelgracht's is 125 m.
        assertTrue(Platforms.metro.size > 100)
        assertTrue(Platforms.metro.any { io.github.jsnjack.wristnav.geo.Geometry.distanceToSegment(
            io.github.jsnjack.wristnav.geo.Point(0.0, 0.0),
            Grid(LatLon(52.3606, 4.8909)).toPoint(it.a), Grid(LatLon(52.3606, 4.8909)).toPoint(it.b)) < 20 })
    }

    @Test
    fun theWatchGetsTheWaysWithTheRoute() {
        val route = StationGuide.complete(TripRoute.of(trips[0]), trips[0], entrances)
        val grid = Grid(route.points.first())
        val message = Protocol.routeMessage(7, -1, grid, Protocol.watchRoute(route, grid), "Noord", WatchConfig())
        val ways = message["ways"] as List<*>
        assertEquals(2, ways.size)
        val (seconds, steps) = ways[0] as List<*>
        assertEquals(route.ways[0]!!.seconds, seconds)
        assertEquals(listOf(StationAction.ENTRANCE.code, "Lijnbaansgracht", 0), (steps as List<*>).first())
        assertEquals(13, ((message["legs"] as List<*>).single() as List<*>).size)
        assertEquals(StationStep(StationAction.PLATFORM, "2", 29), route.ways[0]!!.steps.last())
    }
}
