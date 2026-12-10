package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.BRouter
import io.github.jsnjack.wristnav.route.BRouterRouter
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.TravelMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wristnav's BRouter ride profile and its upload to brouter.de
 * (docs/routing.md, "BRouter"). The live routes it gives are checked by
 * `make route-check` (live/RouteQualityTest).
 */
class BRouterProfileTest {
    private val from = LatLon(52.3731, 4.8926)
    private val to = LatLon(52.3791, 4.9003)
    private val route = HttpResponse(200, javaClass.getResource("/routes/brouter-dam-centraal.json")!!.readText())

    private fun uploaded(id: String) = HttpResponse(200, """{"profileid": "$id"}""")

    private fun profileIn(url: String) = url.substringAfter("&profile=").substringBefore("&")

    @Test
    fun theRideProfileIsTrekkingWithFourChanges() {
        val trekking = javaClass.getResource("/brouter/trekking.brf")!!.readText().lines()
        // The header (our notes and BRouter's licence) is comments before trekking's first line.
        val ours = BRouter.rideProfileText.lines().dropWhile { it.startsWith("#") && it != trekking.first() }
        assertEquals(trekking.size, ours.size)
        val changed = trekking.indices.filter { trekking[it] != ours[it] }.map { ours[it] }
        assertEquals(4, changed.size)
        assertTrue(changed.all { it.contains("# Wristnav:") })
        assertTrue(changed[0], changed[0].startsWith("assign   ignore_cycleroutes       = true "))
        assertTrue(changed[1], changed[1].startsWith("assign   consider_traffic         = true "))
        assertTrue(changed[2], changed[2].contains("classifier_ferry ) then 1000 "))
        assertTrue(changed[3], changed[3].contains("( if allow_ferries then 2.5 else 10000 )"))
        assertTrue(BRouter.rideProfileText.contains("Copyright (c) 2019 BRouter contributors"))
    }

    @Test
    fun aRideUploadsTheProfileAndItsReroutesReuseIt() = runBlocking {
        val http = FakeHttp(uploaded("custom_17"), route, route)
        var saved: String? = null
        val router = BRouterRouter(http, { saved }, { saved = it })
        router.prepare(TravelMode.CYCLE)
        router.route(from, to, null, TravelMode.CYCLE)
        router.route(from, to, 90, TravelMode.CYCLE)
        assertEquals("https://brouter.de/brouter/profile", http.requests[0])
        assertEquals(BRouter.rideProfileText, http.bodies[0])
        assertEquals(listOf("custom_17", "custom_17"), http.requests.drop(1).map(::profileIn))
        assertEquals("custom_17", saved)
    }

    @Test
    fun eachPlanUploadsAgainOverTheSameFile() = runBlocking {
        val http = FakeHttp(uploaded("custom_17"), route, uploaded("custom_17"), route)
        val router = BRouterRouter(http, { "custom_17" }, { error("the id has not changed") })
        router.route(from, to, null, TravelMode.CYCLE)
        router.prepare(TravelMode.CYCLE)
        router.route(from, to, null, TravelMode.CYCLE)
        assertEquals("https://brouter.de/brouter/profile/custom_17", http.requests[2])
        // A walk's plan leaves the ride profile alone.
        router.prepare(TravelMode.WALK)
        assertEquals(4, http.requests.size)
    }

    @Test
    fun aProfileTheServerNoLongerHasIsUploadedAgain() = runBlocking {
        val http = FakeHttp(uploaded("custom_17"), HttpResponse(500, ""), uploaded("custom_18"), route)
        var saved: String? = "custom_17"
        val router = BRouterRouter(http, { saved }, { saved = it })
        router.route(from, to, null, TravelMode.CYCLE)
        assertEquals("custom_18", profileIn(http.requests[3]))
        assertEquals("custom_18", saved)
    }

    @Test
    fun aRideWhoseUploadFailsTakesTheStandardProfile() = runBlocking {
        val refused = FakeHttp(HttpResponse(200, """{"profileid": "custom_17", "error": "Profile error: x"}"""), route)
        BRouterRouter(refused).route(from, to, null, TravelMode.CYCLE)
        assertEquals("fastbike-lowtraffic", profileIn(refused.requests[1]))
        val down = FakeHttp(HttpResponse(503, ""), route)
        BRouterRouter(down).route(from, to, null, TravelMode.CYCLE)
        assertEquals("fastbike-lowtraffic", profileIn(down.requests[1]))
    }

    @Test
    fun anUploadThatHangsIsGivenUp() = runBlocking {
        val http = FakeHttp(route)
        val hanging = object : Http by http {
            override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse {
                delay(60_000)
                error("not given up")
            }
        }
        BRouterRouter(hanging, uploadLimitMs = 50).route(from, to, null, TravelMode.CYCLE)
        assertEquals(listOf("fastbike-lowtraffic"), http.requests.map(::profileIn))
    }

    @Test
    fun aWalkNeverUploads() = runBlocking {
        val http = FakeHttp(route)
        val router = BRouterRouter(http)
        router.prepare(TravelMode.WALK)
        router.route(from, to, null, TravelMode.WALK)
        assertEquals(listOf("hiking-mountain"), http.requests.map(::profileIn))
    }

    @Test
    fun theFallbackRouterTellsEveryRouterOfAPlan() = runBlocking {
        val http = FakeHttp(uploaded("custom_17"), route, uploaded("custom_17"), route)
        val router = FallbackRouter(BRouterRouter(http))
        router.route(from, to, null, TravelMode.CYCLE)
        router.prepare(TravelMode.CYCLE)
        router.route(from, to, null, TravelMode.CYCLE)
        assertEquals(2, http.requests.count { it.startsWith("https://brouter.de/brouter/profile") })
    }

    @Test
    fun onlyAProfileIdFromTheServerIsKept() {
        assertEquals("custom_1796914400850", BRouter.uploadedId(uploaded("custom_1796914400850")))
        assertEquals(null, BRouter.uploadedId(uploaded("../trekking")))
        assertEquals(null, BRouter.uploadedId(HttpResponse(500, "")))
        assertEquals(null, BRouter.uploadedId(HttpResponse(200, "<html>")))
    }
}
