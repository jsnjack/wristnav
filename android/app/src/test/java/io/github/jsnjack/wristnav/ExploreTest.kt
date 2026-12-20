package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.explore.Surroundings
import io.github.jsnjack.wristnav.geo.Grid
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Point
import io.github.jsnjack.wristnav.net.BytesResponse
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.streets.NamedLine
import io.github.jsnjack.wristnav.streets.PlaceKind
import io.github.jsnjack.wristnav.streets.PlaceName
import io.github.jsnjack.wristnav.streets.Poi
import io.github.jsnjack.wristnav.streets.PoiKind
import io.github.jsnjack.wristnav.streets.Tile
import io.github.jsnjack.wristnav.streets.TileFacts
import io.github.jsnjack.wristnav.streets.TileStreets
import io.github.jsnjack.wristnav.streets.Tiles
import io.github.jsnjack.wristnav.streets.VectorTile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a free ride tells the watch (explore.Surroundings). The real tile is
 * OpenFreeMap's around Dam Square (build 20261214), cut down to its place
 * layer and the poi classes a free ride uses; the expected names and
 * counts come from a separate decoder written in Python.
 */
class ExploreTest {
    private val origin = LatLon(52.37, 4.89)
    private val grid = Grid(origin)
    private fun at(x: Double, y: Double) = grid.toLatLon(Point(x, y))
    private fun line(name: String, vararg xy: Pair<Double, Double>) = NamedLine(name, xy.map { (x, y) -> at(x, y) })

    private val dam = Tile(8414, 5384)
    private val damSquare = LatLon(52.3731, 4.8926)
    private val places = javaClass.getResource("/tiles/openfreemap-dam-14-8414-5384-places.pbf")!!.readBytes()
    private val streets = javaClass.getResource("/tiles/openfreemap-dam-14-8414-5384.pbf")!!.readBytes()

    private fun damFacts(): TileFacts {
        val named = VectorTile.facts(streets, dam)
        val points = VectorTile.facts(places, dam)
        return TileFacts(named.names, points.places, points.pois)
    }

    @Test
    fun theDamTileNamesItsPlacesAndPointsOfInterest() {
        val facts = VectorTile.facts(places, dam)
        // 38 places, less the two islands.
        assertEquals(36, facts.places.size)
        assertEquals(16, facts.places.count { it.kind == PlaceKind.QUARTER })
        assertEquals("Amsterdam", facts.places.single { it.kind == PlaceKind.CITY }.name)
        // Water taps and toilets count without a name, landmarks only with one.
        assertEquals(
            mapOf(
                PoiKind.WATER to 43, PoiKind.TOILETS to 44, PoiKind.BIKE_SHOP to 32, PoiKind.CAFE to 268,
                PoiKind.MUSEUM to 49, PoiKind.ATTRACTION to 57, PoiKind.CASTLE to 1, PoiKind.MONUMENT to 1, PoiKind.WORSHIP to 27,
            ),
            facts.pois.groupingBy { it.kind }.eachCount(),
        )
        assertTrue(facts.names.isEmpty())
    }

    @Test
    fun atDamSquareAWalkerHearsOfThePalaceAndTheMonument() {
        val here = Surroundings.answer(listOf(damFacts()), damSquare, null, walking = true)
        assertEquals("Dam", here.street)
        // The nearest quarter, the Jordaan, is 820 m away: Centrum, 770 m.
        assertEquals("Centrum", here.area)
        assertEquals(
            listOf(PoiKind.WATER to "", PoiKind.TOILETS to "", PoiKind.BIKE_SHOP to "Damstraat Rentabike", PoiKind.CAFE to "Dam Good Coffee"),
            here.nearby.map { it.kind to it.name },
        )
        assertEquals(
            listOf("Dam", "Madame Tussauds Amsterdam", "Nationaal Monument", "Koninklijk Paleis", "Ripley's Believe It or Not", "Nieuwe Kerk"),
            here.landmarks.map { it.name },
        )
        // On a bike nobody stops for every landmark.
        assertTrue(Surroundings.answer(listOf(damFacts()), damSquare, null, walking = false).landmarks.isEmpty())
    }

    @Test
    fun onDamrakTheHeadingPicksTheStreetFromTheAlley() {
        val damrak = LatLon(52.3755, 4.8960)
        assertEquals("Damrak", Surroundings.answer(listOf(damFacts()), damrak, 0, walking = false).street)
        assertEquals("Mandenmakerssteeg", Surroundings.answer(listOf(damFacts()), damrak, 90, walking = false).street)
    }

    @Test
    fun atAJunctionTheStreetAheadWins() {
        val facts = TileFacts(
            listOf(line("Kinkerstraat", -100.0 to 0.0, 100.0 to 0.0), line("Bilderdijkstraat", 3.0 to -100.0, 3.0 to 100.0)),
            emptyList(), emptyList(),
        )
        // The cross street is nearer, but runs across the way.
        assertEquals("Kinkerstraat", Surroundings.answer(listOf(facts), at(0.0, 1.0), 90, false).street)
        assertEquals("Bilderdijkstraat", Surroundings.answer(listOf(facts), at(0.0, 1.0), 0, false).street)
        // Without a heading the nearest counts.
        assertEquals("Kinkerstraat", Surroundings.answer(listOf(facts), at(0.0, 1.0), null, false).street)
        // No street within 30 m.
        assertNull(Surroundings.answer(listOf(facts), at(50.0, 40.0), 90, false).street)
    }

    @Test
    fun theAreaPrefersANearQuarterThenTheTownAroundIt() {
        fun place(name: String, kind: PlaceKind, x: Double) = PlaceName(name, kind, at(x, 0.0))
        fun area(vararg places: PlaceName) = Surroundings.answer(listOf(TileFacts(emptyList(), places.toList(), emptyList())), origin, null, false).area
        val city = place("Amsterdam", PlaceKind.CITY, 300.0)
        assertEquals("Jordaan", area(place("Jordaan", PlaceKind.QUARTER, 500.0), city))
        assertEquals("Amsterdam", area(place("Jordaan", PlaceKind.QUARTER, 700.0), city))
        assertEquals("Centrum", area(place("Jordaan", PlaceKind.QUARTER, 700.0), place("Centrum", PlaceKind.SUBURB, 1500.0), city))
        assertEquals("Buurt", area(place("Buurt", PlaceKind.NEIGHBOURHOOD, 400.0)))
        assertNull(area(place("Sloten", PlaceKind.VILLAGE, 2500.0)))
    }

    @Test
    fun nearbyHasTheNearestOfEachKindFromAnyTile() {
        val near = Poi("", PoiKind.WATER, at(0.0, 900.0))
        val far = Poi("", PoiKind.WATER, at(0.0, -1200.0))
        val cafe = Poi("Mundi", PoiKind.CAFE, at(400.0, 0.0))
        val tiles = listOf(TileFacts(emptyList(), emptyList(), listOf(far)), TileFacts(emptyList(), emptyList(), listOf(cafe, near)))
        val here = Surroundings.answer(tiles, origin, null, walking = false)
        assertEquals(listOf(near, cafe), here.nearby)
    }

    @Test
    fun theFourTilesAroundAPointHoldHalfATileAround() {
        val tile = Tiles.of(damSquare)
        val around = Tiles.around(damSquare)
        assertEquals(4, around.size)
        assertTrue(tile in around)
        // Dam Square lies in the north-east quarter of its tile.
        assertEquals(setOf(tile.x, tile.x + 1), around.map { it.x }.toSet())
        assertEquals(setOf(tile.y - 1, tile.y), around.map { it.y }.toSet())
    }

    @Test
    fun surroundingsReadEachTileOnce() = runBlocking {
        val http = FakeHttp(HttpResponse(200, """{"tiles":["https://t.example/{z}/{x}/{y}.pbf"]}"""))
        http.bytes = { url -> BytesResponse(200, if (url.endsWith("/14/8414/5384.pbf")) places else ByteArray(0)) }
        val surroundings = Surroundings(TileStreets(http))
        val first = surroundings.here(damSquare, null, walking = false)
        surroundings.here(damSquare, 90, walking = false)
        // The tile list twice, the four tiles once.
        assertEquals(4, http.requests.count { it.endsWith(".pbf") })
        assertEquals("Centrum", first.area)
        assertEquals("Dam Good Coffee", first.nearby.single { it.kind == PoiKind.CAFE }.name)
    }
}
