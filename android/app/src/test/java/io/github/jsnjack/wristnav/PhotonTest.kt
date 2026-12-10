package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.search.PhotonSearch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun aPlaceMatchesWhenEveryTypedWordStartsOneOfItsWords() {
        assertTrue(PhotonSearch.matches("albert hei", "Albert Heijn Nieuwmarkt 18 Amsterdam Nederland"))
        assertTrue(PhotonSearch.matches("cafe de", "Café De Jaren Nieuwe Doelenstraat Amsterdam"))
        assertTrue(PhotonSearch.matches("kalverstraat amst", "Kalverstraat Amsterdam Noord-Holland"))
        assertTrue(!PhotonSearch.matches("rue de rivoli", "Rue de Sèvres Amsterdam"))
        assertTrue(!PhotonSearch.matches("station", "De Ruijterkade Amsterdam"))
    }

    @Test
    fun aSearchLooksNearbyFirstAndWiderOnlyWithoutAMatch() = runBlocking {
        fun feature(name: String, city: String, lon: Double, lat: Double) =
            """{"geometry":{"coordinates":[$lon,$lat]},"properties":{"name":"$name","city":"$city"}}"""
        val loose = """{"features":[${feature("De Ruijterkade", "Amsterdam", 4.90, 52.38)}]}"""
        val paris = """{"features":[${feature("Rue de Rivoli", "Paris", 2.35, 48.86)}]}"""
        val http = FakeHttp(HttpResponse(200, loose), HttpResponse(200, """{"features":[]}"""), HttpResponse(200, paris))
        val places = PhotonSearch(http).searchNearFirst("rue de rivoli", LatLon(52.3731, 4.8926))
        assertEquals(listOf("Rue de Rivoli"), places.map { it.name })
        val (near, region, world) = http.requests
        assertTrue(near, near.contains("&bbox=4.48,52.12,5.30,52.62"))
        assertTrue(region, region.contains("&bbox="))
        assertTrue(world, !world.contains("bbox") && world.contains("&lat=52.37&lon=4.89"))

        val local = FakeHttp(HttpResponse(200, """{"features":[${feature("Kalverstraat", "Amsterdam", 4.89, 52.37)}]}"""))
        assertEquals(listOf("Kalverstraat"), PhotonSearch(local).searchNearFirst("kalverstraat", LatLon(52.3731, 4.8926)).map { it.name })
        assertTrue(local.requests.first().contains("&bbox=4.48,52.12,5.30,52.62"))
    }

    @Test
    fun theRegionIsAskedWhileTheTownsAnswerIsStillOnItsWay() = runBlocking {
        val regionAsked = CompletableDeferred<Unit>()
        val asked = ArrayList<String>()
        val http = object : Http {
            override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse {
                asked.add(url)
                // The town answers only once the region was asked: one after the other, this never ends.
                if (url.contains("&bbox=4.48,52.12,5.30,52.62")) regionAsked.await() else regionAsked.complete(Unit)
                return HttpResponse(200, """{"features":[]}""")
            }

            override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>) = error("not used")

            override suspend fun getBytes(url: String, cache: Boolean) = error("not used")
        }
        withTimeout(5_000) { PhotonSearch(http).searchNearFirst("utrecht centraal", LatLon(52.3731, 4.8926)) }
        assertEquals(3, asked.size)
        assertTrue(asked.last(), !asked.last().contains("bbox"))
    }

    @Test
    fun aTappedPointIsNamedAfterWhatIsThereButStaysWhereItWas() {
        // Amsterdam's own node sits on Dam: a whole city never names a point.
        val dam = LatLon(52.3731, 4.8926)
        val square = PhotonSearch.nameAt(dam, resource("photon-reverse-dam.json"))!!
        assertEquals(Place("Dam", dam, "Amsterdam"), square)

        val leidseplein = LatLon(52.3642, 4.8831)
        assertEquals("Leidseplein", PhotonSearch.nameAt(leidseplein, resource("photon-reverse-leidseplein.json"))!!.name)
        // 300 m north the nearest answer is too far away to describe the point.
        assertNull(PhotonSearch.nameAt(LatLon(52.3669, 4.8831), resource("photon-reverse-leidseplein.json")))
        assertEquals(
            "https://photon.komoot.io/reverse?lat=52.364200&lon=4.883100&limit=5",
            PhotonSearch.reverseUrl(leidseplein),
        )
    }

    @Test(expected = IOException::class)
    fun aFailingServerIsAnError(): Unit = runBlocking {
        PhotonSearch(FakeHttp(HttpResponse(502, "Bad Gateway"))).search("dam", null)
        Unit
    }
}
