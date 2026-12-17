package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.BRouter
import io.github.jsnjack.wristnav.route.BRouterRouter
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.UploadedProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    private val current = UploadedProfile("custom_17", BRouter.rideProfileVersion)
    private var saved: UploadedProfile? = null

    private fun uploads(http: FakeHttp) = http.requests.filter { it.startsWith("https://brouter.de/brouter/profile") }

    /** The profiles of the routes asked for, without the uploads. */
    private fun routed(http: FakeHttp) = http.requests.filter { "lonlats" in it }.map(::profileIn)

    private fun CoroutineScope.router(http: Http) = BRouterRouter(http, this, { saved }, { saved = it })

    @Test
    fun theProfileIsUploadedOnceAndEveryRideUsesIt() = runBlocking {
        val http = FakeHttp(uploaded("custom_17"), route, route)
        router(http).uploadRideProfile()!!.join()
        assertEquals(listOf("https://brouter.de/brouter/profile"), http.requests)
        assertEquals(BRouter.rideProfileText, http.bodies[0])
        assertEquals(current, saved)
        // Also after the app starts again.
        val later = router(http)
        assertNull(later.uploadRideProfile())
        later.route(from, to, null, TravelMode.CYCLE)
        later.route(from, to, 90, TravelMode.CYCLE)
        assertEquals(listOf("custom_17", "custom_17"), routed(http))
        assertEquals(1, uploads(http).size)
    }

    @Test
    fun anotherVersionsProfileIsReplacedInTheSameFile() = runBlocking {
        for (old in listOf(UploadedProfile("custom_17", "another"), UploadedProfile("custom_17", ""))) {
            saved = old
            val http = FakeHttp(uploaded("custom_17"))
            router(http).uploadRideProfile()!!.join()
            assertEquals(listOf("https://brouter.de/brouter/profile/custom_17"), http.requests)
            assertEquals(current, saved)
        }
    }

    @Test
    fun aRideDoesNotWaitForTheUpload() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val http = FakeHttp(route, route)
        val slow = object : Http by http {
            var uploads = 0

            override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse {
                uploads++
                gate.await()
                return uploaded("custom_17")
            }
        }
        val router = router(slow)
        router.route(from, to, null, TravelMode.CYCLE)
        assertEquals(listOf("fastbike-lowtraffic"), routed(http))
        val upload = router.uploadRideProfile()!!
        yield()
        assertEquals(1, slow.uploads)
        gate.complete(Unit)
        upload.join()
        router.route(from, to, null, TravelMode.CYCLE)
        assertEquals("custom_17", routed(http).last())
    }

    @Test
    fun anUploadOutlivesTheRideThatAnotherServerAnsweredFirst() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val slow = object : Http by FakeHttp() {
            override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse = awaitCancellation()

            override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse {
                gate.await()
                return uploaded("custom_17")
            }
        }
        val router = router(slow)
        val other = object : Router {
            override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode) = Fixtures.lRoute()
        }
        FallbackRouter(headStartMs = 20) { listOf(router, other) }.route(from, to, null, TravelMode.CYCLE)
        val upload = router.uploadRideProfile()!!
        gate.complete(Unit)
        upload.join()
        assertEquals(current, saved)
    }

    @Test
    fun aProfileTheServerHasLostIsUploadedAgain() = runBlocking {
        saved = current
        val http = FakeHttp(HttpResponse(500, ""), route, uploaded("custom_18"), route)
        val router = router(http)
        router.route(from, to, null, TravelMode.CYCLE)
        // This ride takes the standard profile at once.
        assertEquals(listOf("custom_17", "fastbike-lowtraffic"), routed(http))
        router.uploadRideProfile()?.join()
        router.route(from, to, null, TravelMode.CYCLE)
        assertEquals("custom_18", routed(http).last())
        assertEquals("custom_18", saved?.id)
    }

    @Test
    fun aRideWhoseUploadFailsTakesTheStandardProfile() = runBlocking {
        for (answer in listOf(HttpResponse(200, """{"profileid": "custom_17", "error": "Profile error: x"}"""), HttpResponse(503, ""))) {
            val http = FakeHttp(answer, route)
            val router = router(http)
            router.uploadRideProfile()!!.join()
            assertNull(saved)
            router.route(from, to, null, TravelMode.CYCLE)
            assertEquals(listOf("fastbike-lowtraffic"), routed(http))
            coroutineContext.cancelChildren()
        }
    }

    @Test
    fun aWalkNeverUploads() = runBlocking {
        val http = FakeHttp(route)
        router(http).route(from, to, null, TravelMode.WALK)
        assertEquals(listOf("hiking-mountain"), http.requests.map(::profileIn))
    }

    @Test
    fun onlyAProfileIdFromTheServerIsKept() {
        assertEquals("custom_1796914400850", BRouter.uploadedId(uploaded("custom_1796914400850")))
        assertEquals(null, BRouter.uploadedId(uploaded("../trekking")))
        assertEquals(null, BRouter.uploadedId(HttpResponse(500, "")))
        assertEquals(null, BRouter.uploadedId(HttpResponse(200, "<html>")))
    }
}
