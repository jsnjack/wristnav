package io.github.jsnjack.wristnav.explore

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.streets.PlaceKind
import io.github.jsnjack.wristnav.streets.Poi
import io.github.jsnjack.wristnav.streets.PoiKind
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.TileFacts
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.streets.Tiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.atan2

/**
 * What the watch shows during a free ride (docs/navigation.md, "Free ride"):
 * the [street] the rider is on, the neighbourhood or town ([area]), the
 * nearest drinking water, toilets, bike shop and café ([nearby], one of
 * each kind at most), and on a walk the [landmarks] near enough to pass.
 * It tells where the rider is, so [toString] gives only counts.
 */
data class Here(
    val street: String?,
    val area: String?,
    val nearby: List<Poi>,
    val landmarks: List<Poi>,
) {
    override fun toString() =
        "${if (street != null) "a street" else "no street"}, ${if (area != null) "an area" else "no area"}, " +
            "${nearby.size} nearby, ${landmarks.size} landmarks"
}

/** Answers the watch's "here" during a free ride. */
fun interface Explorer {
    /** What is around [at] for a rider heading [heading] degrees (null when unknown), on foot when [walking]. */
    suspend fun here(at: LatLon, heading: Int?, walking: Boolean): Here
}

/**
 * Answers from the map tiles the routes' streets come from, through the
 * same disk cache: the four zoom-14 tiles around the rider, the last
 * [CACHED_TILES] of them also read and kept in memory, as a rider asks
 * every 100 m. Nothing goes to any other service.
 */
class Surroundings(private val tiles: TileStreets) : Explorer {
    private val lock = Mutex()
    private val cache = object : LinkedHashMap<Tile, TileFacts>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Tile, TileFacts>) = size > CACHED_TILES
    }

    override suspend fun here(at: LatLon, heading: Int?, walking: Boolean): Here {
        val wanted = Tiles.around(at)
        val missing = lock.withLock { wanted.filter { it !in cache } }
        if (missing.isNotEmpty()) {
            val read = tiles.facts(missing)
            lock.withLock { missing.zip(read).forEach { (tile, facts) -> cache[tile] = facts } }
        }
        val facts = lock.withLock { wanted.mapNotNull { cache[it] } }
        return withContext(Dispatchers.Default) { answer(facts, at, heading, walking) }
    }

    companion object {
        const val CACHED_TILES = 12

        /** A street is the rider's within this distance. */
        const val STREET_METRES = 30.0

        /**
         * Added to the distance of a street that crosses the rider's way,
         * so that at a junction the street ahead wins over the cross street.
         */
        const val CROSSING_METRES = 15.0

        /** Landmarks go to the watch from this far, which announces them within 40 m. */
        const val LANDMARK_METRES = 300.0
        const val MAX_LANDMARKS = 6

        /**
         * The area, from the names the map writes at one point each: the
         * nearest quarter (De Pijp, Jordaan) within 600 m, else the nearest
         * suburb, village or town within 2 km, else the city within 5 km,
         * else the nearest neighbourhood or hamlet within 600 m. A point
         * says little about where an area ends, so a far quarter gives way
         * to the larger area around it: at Dam Square the nearest quarter
         * is the Jordaan, 820 m away, and the answer Centrum.
         */
        private val AREA_TIERS = listOf(
            setOf(PlaceKind.QUARTER) to 600.0,
            setOf(PlaceKind.SUBURB, PlaceKind.VILLAGE, PlaceKind.TOWN) to 2000.0,
            setOf(PlaceKind.CITY) to 5000.0,
            setOf(PlaceKind.NEIGHBOURHOOD, PlaceKind.HAMLET) to 600.0,
        )

        /** The answer for a rider at [at] from the tiles around them. */
        fun answer(facts: List<TileFacts>, at: LatLon, heading: Int?, walking: Boolean): Here {
            val grid = Grid(at)
            val here = Point(0.0, 0.0)
            fun metres(p: LatLon) = Geometry.distance(here, grid.toPoint(p))
            val pois = facts.flatMap { it.pois }
            val nearby = PoiKind.entries.filter { it.nearby }.mapNotNull { kind ->
                pois.filter { it.kind == kind }.minByOrNull { metres(it.at) }
            }
            val landmarks = if (!walking) emptyList() else pois.asSequence()
                .filter { it.kind.landmark }
                .map { it to metres(it.at) }
                .filter { it.second <= LANDMARK_METRES }
                .sortedBy { it.second }
                .map { it.first }
                .distinctBy { it.name }
                .take(MAX_LANDMARKS)
                .toList()
            return Here(street(facts, grid, heading), area(facts, ::metres), nearby, landmarks)
        }

        private fun street(facts: List<TileFacts>, grid: Grid, heading: Int?): String? {
            val here = Point(0.0, 0.0)
            var best: String? = null
            var bestScore = Double.MAX_VALUE
            for (line in facts.asSequence().flatMap { it.names }) {
                val points = line.points.map(grid::toPoint)
                for (i in 0 until points.size - 1) {
                    val a = points[i]
                    val b = points[i + 1]
                    val metres = Geometry.distanceToSegment(here, a, b)
                    if (metres > STREET_METRES) continue
                    var score = metres
                    if (heading != null) {
                        val along = Math.toDegrees(atan2(b.x - a.x, b.y - a.y))
                        val apart = ((along - heading) % 180.0 + 180.0) % 180.0
                        if (minOf(apart, 180.0 - apart) > 45.0) score += CROSSING_METRES
                    }
                    if (score < bestScore) {
                        bestScore = score
                        best = line.name
                    }
                }
            }
            return best
        }

        private fun area(facts: List<TileFacts>, metres: (LatLon) -> Double): String? {
            val places = facts.flatMap { it.places }
            for ((kinds, reach) in AREA_TIERS) {
                places.asSequence()
                    .filter { it.kind in kinds }
                    .map { it to metres(it.at) }
                    .filter { it.second <= reach }
                    .minByOrNull { it.second }
                    ?.let { return it.first.name }
            }
            return null
        }
    }
}
