package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.search.NominatimSearch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** nominatim-troost.json is Nominatim's real answer for "troost" with a viewbox around Amsterdam (2026-12-09). */
class NominatimTest {
    private val troost = javaClass.getResource("/search/nominatim-troost.json")!!.readText()

    @Test
    fun placesAreNamedAndAddressedLikePhotonsAndRepeatsCollapse() {
        val places = NominatimSearch.parse(troost)
        assertEquals(Place("Troost", LatLon(52.3636162, 4.8669475), "Nicolaas Beetsstraat, Amsterdam"), places.first())
        assertTrue(Place("Brouwerij Troost", LatLon(52.3860888, 4.8728161), "Pazzanistraat 27, Amsterdam") in places)
        assertTrue(places.any { it.address == "Maerelaan, Heemskerk" })
        // Eight results, but each of the two streets is there twice.
        assertEquals(6, places.size)
    }

    @Test
    fun theSearchPrefersTheWalkersRoundedAreaAndListsNearestFirst() = runBlocking {
        val http = FakeHttp(HttpResponse(200, troost))
        val places = NominatimSearch(http).search(" café de ", LatLon(52.373149, 4.892611))
        assertEquals(
            "https://nominatim.openstreetmap.org/search?q=caf%C3%A9+de&format=jsonv2&addressdetails=1&limit=8&viewbox=4.48,52.12,5.30,52.62",
            http.requests.single(),
        )
        assertTrue(!NominatimSearch.url("dam", null).contains("viewbox"))

        val pijp = FakeHttp(HttpResponse(200, troost))
        val near = NominatimSearch(pijp).search("troost", LatLon(52.3505, 4.8910))
        assertEquals("Cornelis Troostplein 21, Amsterdam", near.first().address)
        assertEquals("Maerelaan, Heemskerk", near.last().address)
        assertEquals(places.toSet(), near.toSet())
    }

    @Test
    fun requestsStayASecondApartAsTheUsagePolicyAsks() = runBlocking {
        var now = 10_000L
        val pauses = ArrayList<Long>()
        val http = FakeHttp(*Array(3) { HttpResponse(200, "[]") })
        val nominatim = NominatimSearch(http, clock = { now }, pause = { pauses.add(it); now += it })
        nominatim.search("dam", null)
        now += 300
        nominatim.search("dam", null)
        now += 5_000
        nominatim.search("dam", null)
        assertEquals(listOf(700L), pauses)
        assertEquals(3, http.requests.size)
    }

    @Test(expected = IOException::class)
    fun aFailingServerIsAnError(): Unit = runBlocking {
        NominatimSearch(FakeHttp(HttpResponse(503, "Service Unavailable"))).search("dam", null)
        Unit
    }
}
