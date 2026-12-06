package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.Fixtures.mapboxStep
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.MapboxDirections
import io.github.jsnjack.wristnav.route.MapboxRouter
import io.github.jsnjack.wristnav.route.OpenRouteService
import io.github.jsnjack.wristnav.route.OpenRouteServiceRouter
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class RouteTest {
    private val from = LatLon(52.3676, 4.9041)
    private val to = LatLon(52.37, 4.91)

    private fun mapboxRoute() = Fixtures.mapboxResponse(
        listOf(
            mapboxStep("depart", null, "Kade", listOf(at(0.0, 0.0), at(0.0, 50.0), at(0.0, 100.0))),
            // A bend where the street changes name is not a turn to announce.
            mapboxStep("new name", "slight left", "Brug", listOf(at(0.0, 100.0), at(-5.0, 150.0))),
            mapboxStep("turn", "right", "Lindenstraat", listOf(at(-5.0, 150.0), at(100.0, 150.0))),
            mapboxStep("continue", "straight", "Lindenstraat", listOf(at(100.0, 150.0), at(200.0, 150.0))),
            mapboxStep("fork", "slight left", "Molenpad", listOf(at(200.0, 150.0), at(250.0, 200.0))),
            mapboxStep("arrive", null, "", listOf(at(250.0, 200.0), at(250.0, 200.0))),
        ),
    )

    @Test
    fun mapboxStepsJoinIntoOneLineWithTurnsOnItsPoints() {
        val route = MapboxDirections.parse(mapboxRoute())
        assertEquals(7, route.points.size)
        assertEquals(
            listOf(
                Turn(3, TurnCode.RIGHT, "Lindenstraat"),
                Turn(5, TurnCode.SLIGHT_LEFT, "Molenpad"),
                Turn(6, TurnCode.ARRIVE, ""),
            ),
            route.turns,
        )
        assertEquals(2, route.turnCount)
        assertEquals(Provider.MAPBOX, route.provider)
        assertEquals(500.0, route.distanceMetres, 0.0)
    }

    @Test
    fun mapboxUrlSendsTheHeadingForTheStartOnly() {
        val url = MapboxDirections.url(from, to, -90, "pk.test")
        assertTrue(url, url.startsWith("https://api.mapbox.com/directions/v5/mapbox/walking/4.904100,52.367600;4.910000,52.370000?"))
        assertTrue(url, url.contains("&bearings=270,60;&"))
        assertTrue(url, url.endsWith("&access_token=pk.test"))
        assertTrue(!MapboxDirections.url(from, to, null, "t").contains("bearings"))
    }

    @Test
    fun mapboxFailuresMapToReasons() {
        assertReason(RouteException.Reason.NO_KEY) { MapboxRouter(FakeHttp(), { " " }).route(from, to, null) }
        assertReason(RouteException.Reason.KEY_REJECTED) {
            MapboxRouter(FakeHttp(HttpResponse(401, """{"message":"Not Authorized"}""")), { "t" }).route(from, to, null)
        }
        assertReason(RouteException.Reason.LIMIT_REACHED) {
            MapboxRouter(FakeHttp(HttpResponse(429, "")), { "t" }).route(from, to, null)
        }
        assertReason(RouteException.Reason.NO_ROUTE) {
            MapboxRouter(FakeHttp(HttpResponse(200, """{"code":"NoRoute","routes":[]}""")), { "t" }).route(from, to, null)
        }
        assertReason(RouteException.Reason.SERVICE_DOWN) {
            MapboxRouter(FakeHttp(HttpResponse(200, "<html>busy</html>")), { "t" }).route(from, to, null)
        }
        val offline = FakeHttp().apply { failWith = IOException("offline") }
        assertReason(RouteException.Reason.NETWORK) { MapboxRouter(offline, { "t" }).route(from, to, null) }
    }

    @Test
    fun mapboxCountsEachRequest() = runBlocking {
        var count = 0
        MapboxRouter(FakeHttp(HttpResponse(200, mapboxRoute())), { "t" }) { count++ }.route(from, to, 10)
        assertEquals(1, count)
    }

    @Test
    fun openRouteServiceStepsBecomeTurns() = runBlocking {
        val points = listOf(at(0.0, 0.0), at(0.0, 100.0), at(80.0, 100.0), at(80.0, 180.0))
        val body = """{"routes":[{"summary":{"distance":260.0,"duration":187.2},"geometry":"${Polyline.encode(points, 5).replace("\\", "\\\\")}",
            "segments":[{"steps":[
              {"type":11,"name":"Kade","way_points":[0,1]},
              {"type":1,"name":"Lindenstraat","way_points":[1,2]},
              {"type":12,"name":"-","way_points":[2,3]},
              {"type":10,"name":"-","way_points":[3,3]}]}]}]}"""
        val http = FakeHttp(HttpResponse(200, body))
        val route = OpenRouteServiceRouter(http) { "key" }.route(from, to, 45)
        assertEquals(
            listOf(Turn(1, TurnCode.RIGHT, "Lindenstraat"), Turn(2, TurnCode.SLIGHT_LEFT, ""), Turn(3, TurnCode.ARRIVE, "")),
            route.turns,
        )
        assertEquals(Provider.OPENROUTESERVICE, route.provider)
        assertEquals(OpenRouteService.URL, http.requests.single())
        assertEquals("key", http.headers.single()["Authorization"])
        assertTrue(http.bodies.single().contains("[[4.904100,52.367600],[4.910000,52.370000]]"))
    }

    @Test
    fun openRouteServiceWithoutARouteSaysSo() {
        assertReason(RouteException.Reason.NO_ROUTE) {
            OpenRouteServiceRouter(FakeHttp(HttpResponse(404, """{"error":{"code":2010}}"""))) { "key" }.route(from, to, null)
        }
    }

    @Test
    fun fallbackRouterUsesTheSecondServiceWhenTheFirstFails() = runBlocking {
        val good = Fixtures.lRoute(provider = Provider.OPENROUTESERVICE)
        val router = FallbackRouter(failing(RouteException.Reason.SERVICE_DOWN), Router { _, _, _ -> good })
        assertEquals(good, router.route(from, to, null))
    }

    @Test
    fun fallbackRouterReportsTheMoreUsefulError() {
        assertReason(RouteException.Reason.KEY_REJECTED) {
            FallbackRouter(failing(RouteException.Reason.KEY_REJECTED), failing(RouteException.Reason.NO_KEY)).route(from, to, null)
        }
        assertReason(RouteException.Reason.NETWORK) {
            FallbackRouter(failing(RouteException.Reason.NO_KEY), failing(RouteException.Reason.NETWORK)).route(from, to, null)
        }
        assertReason(RouteException.Reason.NO_ROUTE) {
            FallbackRouter(failing(RouteException.Reason.NO_ROUTE), failing(RouteException.Reason.SERVICE_DOWN)).route(from, to, null)
        }
        assertReason(RouteException.Reason.NO_KEY) {
            FallbackRouter(failing(RouteException.Reason.NO_KEY), failing(RouteException.Reason.NO_KEY)).route(from, to, null)
        }
    }

    private fun failing(reason: RouteException.Reason) = Router { _, _, _ -> throw RouteException(reason, reason.name) }

    private fun assertReason(reason: RouteException.Reason, block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("expected $reason")
        } catch (e: RouteException) {
            assertEquals(e.message, reason, e.reason)
        }
    }
}
