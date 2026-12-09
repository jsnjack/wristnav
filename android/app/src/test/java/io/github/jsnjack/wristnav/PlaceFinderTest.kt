package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.search.NominatimSearch
import io.github.jsnjack.wristnav.search.PhotonSearch
import io.github.jsnjack.wristnav.search.PlaceFinder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Which service answers when Photon is down (docs/sharing.md). */
class PlaceFinderTest {
    private val near = LatLon(52.3505, 4.8910)
    private val troost = javaClass.getResource("/search/nominatim-troost.json")!!.readText()
    private val geocoded = Place("Geocoded", LatLon(52.35, 4.89))
    private var now = 0L
    private val geocoderAsked = ArrayList<String>()

    private val photonHttp = FakeHttp(
        HttpResponse(200, """{"features":[{"geometry":{"coordinates":[4.891,52.351]},"properties":{"name":"Troost","city":"Amsterdam"}}]}"""),
    ).apply { failWith = IOException("timed out") }

    private fun finder(nominatimHttp: FakeHttp) = PlaceFinder(
        PhotonSearch(photonHttp),
        NominatimSearch(nominatimHttp, pause = {}),
        geocoder = { text, _ -> geocoderAsked.add(text); listOf(geocoded) },
        clock = { now },
    )

    @Test
    fun suggestionsComeFromTheGeocoderWhilePhotonRestsAndNeverFromNominatim() = runBlocking {
        val nominatimHttp = FakeHttp()
        val finder = finder(nominatimHttp)
        assertEquals(listOf(geocoded), finder.suggest("troost", near))
        assertTrue(finder.photonResting)
        // The next letter does not wait for Photon again.
        assertEquals(listOf(geocoded), finder.suggest("troost b", near))
        assertEquals(1, photonHttp.requests.size)
        assertEquals(listOf("troost", "troost b"), geocoderAsked)
        assertTrue(nominatimHttp.requests.isEmpty())

        // After its rest Photon is asked again, and the geocoder's answers were not kept.
        now += PlaceFinder.REST_MS
        photonHttp.failWith = null
        assertEquals(listOf("Troost"), finder.suggest("troost", near).map { it.name })
        assertEquals(2, photonHttp.requests.size)
    }

    @Test
    fun aSearchTheWalkerAsksForComesFromNominatimAndIsKept() = runBlocking {
        val nominatimHttp = FakeHttp(HttpResponse(200, troost))
        val finder = finder(nominatimHttp)
        val places = finder.search("troost", near)
        assertEquals("Cornelis Troostplein 21, Amsterdam", places.first().address)
        // Asking again, or typing the same text, uses the kept answer.
        assertEquals(places, finder.search("troost", near))
        assertEquals(places, finder.suggest("Troost", near))
        assertEquals(1, nominatimHttp.requests.size)
        assertTrue(geocoderAsked.isEmpty())
    }

    @Test
    fun theGeocoderAnswersWhenNominatimFailsToo() = runBlocking {
        val nominatimHttp = FakeHttp().apply { failWith = IOException("503") }
        assertEquals(listOf(geocoded), finder(nominatimHttp).search("troost", near))
        assertEquals(listOf("troost"), geocoderAsked)
    }

    @Test
    fun aShareTriesNominatimWithEachVariantOfItsText() = runBlocking {
        val nominatimHttp = FakeHttp(HttpResponse(200, "[]"), HttpResponse(200, troost))
        val places = finder(nominatimHttp).searchShared("Brouwerij Troost, Cornelis Troostplein 21, Amsterdam", near)
        assertEquals("Brouwerij Troost", places.first().name)
        val (whole, address) = nominatimHttp.requests
        assertTrue(whole, whole.contains("q=Brouwerij+Troost%2C+Cornelis+Troostplein+21%2C+Amsterdam&"))
        assertTrue(address, address.contains("q=Cornelis+Troostplein+21%2C+Amsterdam&"))
        assertEquals(1, photonHttp.requests.size)
    }
}
