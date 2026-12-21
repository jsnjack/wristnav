package io.github.jsnjack.wristnav.streets

import io.github.jsnjack.wristnav.geo.LatLon

/** Street kinds shared with the watch (watch/source/Streets.mc). */
enum class StreetKind(val code: Int) { MAIN(0), MINOR(1), PATH(2) }

/** One street or path. */
data class Way(val kind: StreetKind, val points: List<LatLon>)

/** A street's name and the line it labels, which may join several ways. */
data class NamedLine(val name: String, val points: List<LatLon>)

/** A town's or a neighbourhood's name, at the point the map writes it. */
data class PlaceName(val name: String, val kind: PlaceKind, val at: LatLon) {
    override fun toString() = "PlaceName($name, $kind)"
}

/**
 * The places the tiles' place layer names (OpenMapTiles' place classes),
 * from the finest a walker sees to the largest.
 */
enum class PlaceKind(val tileClass: String) {
    NEIGHBOURHOOD("neighbourhood"),
    HAMLET("hamlet"),
    QUARTER("quarter"),
    SUBURB("suburb"),
    VILLAGE("village"),
    TOWN("town"),
    CITY("city"),
    ;

    companion object {
        fun of(tileClass: String?): PlaceKind? = entries.firstOrNull { it.tileClass == tileClass }
    }
}

/** A point of interest a free ride shows: unnamed ones (most water taps) have "". */
data class Poi(val name: String, val kind: PoiKind, val at: LatLon) {
    override fun toString() = "Poi($name, $kind)"
}

/**
 * The points of interest a free ride uses, by the tiles' poi class: the
 * nearest of each [nearby] kind for the Nearby page, and the [landmark]s a
 * walk passes (docs/navigation.md, "Free ride"). [code] is the watch's.
 */
enum class PoiKind(val tileClass: String, val code: Int, val nearby: Boolean) {
    WATER("drinking_water", 0, true),
    TOILETS("toilets", 1, true),
    BIKE_SHOP("bicycle", 2, true),
    CAFE("cafe", 3, true),
    MUSEUM("museum", -1, false),
    ATTRACTION("attraction", -1, false),
    CASTLE("castle", -1, false),
    MONUMENT("monument", -1, false),
    WORSHIP("place_of_worship", -1, false),
    ;

    val landmark get() = !nearby

    companion object {
        fun of(tileClass: String?): PoiKind? = entries.firstOrNull { it.tileClass == tileClass }
    }
}

/** What one tile holds for a free ride: its named streets, places and points of interest. */
data class TileFacts(val names: List<NamedLine>, val places: List<PlaceName>, val pois: List<Poi>)

/**
 * What History's map sketch draws (history.Sketch), from the bottom up:
 * [area]s are filled, the rest are lines.
 */
enum class SketchKind(val area: Boolean) {
    PARK(true),
    WATER(true),
    WATERWAY(false),
    PATH(false),
    MINOR(false),
    MEDIUM(false),
    MAJOR(false),
    ;

    companion object {
        /** The kind of an OpenMapTiles transportation class, or null for one a sketch leaves out (railways, ferries). */
        fun road(tileClass: String?): SketchKind? = when (tileClass) {
            "motorway", "trunk", "primary", "secondary" -> MAJOR
            "tertiary" -> MEDIUM
            "minor", "service", "raceway", "busway" -> MINOR
            "track", "path" -> PATH
            else -> null
        }
    }
}

/** One area's ring or one line of History's map sketch. */
class MapShape(val kind: SketchKind, val points: List<LatLon>)

/** The streets near a route, and the names of those that have one. */
data class StreetData(val ways: List<Way>, val names: List<NamedLine> = emptyList())

class StreetsException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Downloads the streets near a route. */
fun interface StreetSource {
    suspend fun fetch(line: List<LatLon>, radiusMetres: Int): StreetData

    /** The streets near several lines: the walking parts of a public transport trip. */
    suspend fun fetchAll(lines: List<List<LatLon>>, radiusMetres: Int): StreetData {
        val each = lines.map { fetch(it, radiusMetres) }
        return StreetData(each.flatMap { it.ways }, each.flatMap { it.names })
    }
}
