package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.search.PhotonSearch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** photon-albert-heijn.json is Photon's real answer for "albert heijn" near Dam Square (2026-12-06). */
class PhotonTest {
    private fun resource(name: String) = javaClass.getResource("/search/$name")!!.readText()

    @Test
    fun shopsWithOneNameKeepTheirStreetsApart() {
        val places = PhotonSearch.parse(resource("photon-albert-heijn.json"))
        assertEquals(8, places.size)
        assertEquals(Place("Albert Heijn", LatLon(52.365416, 4.8978876), "Utrechtsestraat 17, Amsterdam"), places.first())
        assertEquals(places.size, places.map { it.address }.toSet().size)
    }

    @Test
    fun aStreetWithoutANameIsCalledByItsAddressAndRepeatsCollapse() {
        val body = """{"features":[
            {"geometry":{"coordinates":[4.89,52.37]},"properties":{"street":"Kalverstraat","housenumber":"1","city":"Amsterdam","country":"Nederland"}},
            {"geometry":{"coordinates":[4.89,52.37]},"properties":{"street":"Kalverstraat","housenumber":"1","city":"Amsterdam","country":"Nederland"}},
            {"geometry":{"coordinates":[4.9,52.4]},"properties":{"name":"Amsterdam","city":"Amsterdam","country":"Nederland"}},
            {"geometry":{"coordinates":[200,52]},"properties":{"name":"Nowhere"}}]}"""
        assertEquals(
            listOf(
                Place("Kalverstraat 1", LatLon(52.37, 4.89), "Amsterdam"),
                Place("Amsterdam", LatLon(52.4, 4.9), "Nederland"),
            ),
            PhotonSearch.parse(body),
        )
    }

    @Test
    fun theSearchLeansOnTheWalkersRoundedPosition() = runBlocking {
        val http = FakeHttp(HttpResponse(200, """{"features":[]}"""))
        PhotonSearch(http).search(" café de ", LatLon(52.373149, 4.892611))
        val url = http.requests.single()
        assertTrue(url, url.startsWith("https://photon.komoot.io/api/?q=caf%C3%A9+de&limit=8"))
        // About a kilometre: the exact position stays on the phone.
        assertTrue(url, url.contains("&lat=52.37&lon=4.89&"))
        assertTrue(url, url.contains("location_bias_scale="))
        assertTrue(!PhotonSearch.url("dam", null).contains("lat="))
    }

    @Test(expected = IOException::class)
    fun aFailingServerIsAnError(): Unit = runBlocking {
        PhotonSearch(FakeHttp(HttpResponse(502, "Bad Gateway"))).search("dam", null)
        Unit
    }
}
