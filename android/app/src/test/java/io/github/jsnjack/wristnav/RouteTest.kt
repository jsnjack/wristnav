package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.Fixtures.osrmStep
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.geo.Polyline
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.BRouter
import io.github.jsnjack.wristnav.route.BRouterRouter
import io.github.jsnjack.wristnav.route.FallbackRouter
import io.github.jsnjack.wristnav.route.Osrm
import io.github.jsnjack.wristnav.route.OsrmRouter
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.Roundabout
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.Valhalla
import io.github.jsnjack.wristnav.route.ValhallaRouter
import io.github.jsnjack.wristnav.route.WalkRoute
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder
import kotlin.system.measureTimeMillis

/**
 * The routing services. The *-dam-centraal.json fixtures are real answers
 * for a walk from Dam Square to Amsterdam Centraal (2026-12-06), trimmed to
 * the fields the app reads.
 */
class RouteTest {
    private val from = LatLon(52.3731, 4.8926)
    private val to = LatLon(52.3791, 4.9003)

    private fun resource(name: String) = javaClass.getResource("/routes/$name")!!.readText()

    @Test
    fun brouterHintsBecomeTurnsAndJogsCancelOut() {
        val route = BRouter.parse(resource("brouter-dam-centraal.json"))
        // A left and a right 4 or 6 m apart are a jog, not two turns.
        assertEquals(
            listOf(
                Turn(5, TurnCode.RIGHT, ""),
                Turn(7, TurnCode.LEFT, ""),
                Turn(26, TurnCode.RIGHT, ""),
                // No "keep right" at point 43: the route runs straight on there (Turns.tidy).
                Turn(62, TurnCode.SLIGHT_RIGHT, ""),
                Turn(72, TurnCode.LEFT, ""),
                Turn(74, TurnCode.ARRIVE, ""),
            ),
            route.turns,
        )
        assertEquals(75, route.points.size)
        assertEquals(Provider.BROUTER, route.provider)
        assertEquals(910.0, route.distanceMetres, 0.1)
        assertEquals(652.0, route.durationSeconds, 0.1)
    }

    @Test
    fun brouterAsksForTheWalkingProfileAndPrefersTheHeading() {
        val url = BRouter.url(from, to, -90)
        assertTrue(url, url.startsWith("https://brouter.de/brouter?lonlats=4.892600,52.373100%7C4.900300,52.379100&profile=hiking-mountain&"))
        assertTrue(url, url.endsWith("&direction=270"))
        assertTrue(!BRouter.url(from, to, null).contains("direction"))
    }

    @Test
    fun aRideAsksEveryServerForItsBikeProfile() {
        val valhalla = URLDecoder.decode(Valhalla.url(from, to, null, TravelMode.CYCLE).substringAfter("json="), "UTF-8")
        assertTrue(valhalla, valhalla.contains(""""costing":"bicycle","costing_options":{"bicycle":{"bicycle_type":"City","cycling_speed":25}}"""))
        assertTrue(URLDecoder.decode(Valhalla.url(from, to, null), "UTF-8").contains(""""costing":"pedestrian""""))
        val osrm = Osrm.url(from, to, null, TravelMode.CYCLE)
        assertTrue(osrm, osrm.startsWith("https://routing.openstreetmap.de/routed-bike/route/v1/bike/4.892600,52.373100;"))
        assertTrue(Osrm.url(from, to, null).startsWith("https://routing.openstreetmap.de/routed-foot/"))
    }

    @Test
    fun ridesAndWalksAreTimedAtTheirAverageSpeedWithStops() {
        // The fixture's server walks 400 m at 5 km/h, without waiting at a crossing.
        val route = Fixtures.lRoute()
        assertEquals(route.distanceMetres / (4.5 / 3.6), route.timedFor(TravelMode.WALK).durationSeconds, 1e-9)
        assertEquals(route.distanceMetres / (15 / 3.6), route.timedFor(TravelMode.CYCLE).durationSeconds, 1e-9)
        // A server that counts a climb takes longer, and keeps its time for a walk.
        val climb = route.copy(durationSeconds = 600.0)
        assertEquals(climb, climb.timedFor(TravelMode.WALK))
        // At the walker's own speed from History: 18 km/h by bike; on foot 4 km/h takes longer than the server's 5.
        assertEquals(route.distanceMetres / (18 / 3.6), route.timedFor(TravelMode.CYCLE, 18 / 3.6).durationSeconds, 1e-9)
        assertEquals(route.distanceMetres / (4 / 3.6), route.timedFor(TravelMode.WALK, 4 / 3.6).durationSeconds, 1e-9)
        assertEquals(route, route.timedFor(TravelMode.WALK, 5.5 / 3.6))
    }

    @Test
    fun fallbackRouterPassesTheModeOn() = runBlocking {
        val modes = ArrayList<TravelMode>()
        val router = FallbackRouter(failing(RouteException.Reason.SERVICE_DOWN), answering { modes.add(it); Fixtures.lRoute() })
        router.route(from, to, null, TravelMode.CYCLE)
        router.route(from, to, null)
        assertEquals(listOf(TravelMode.CYCLE, TravelMode.WALK), modes)
    }

    @Test
    fun brouterFailuresMapToReasons() {
        fun brouter(code: Int, body: String) = BRouterRouter(FakeHttp(HttpResponse(code, body)))
        assertReason(RouteException.Reason.NO_ROUTE) {
            brouter(400, "to-position not mapped in existing datafile\n").route(from, to, null)
        }
        assertReason(RouteException.Reason.SERVICE_DOWN) {
            brouter(400, "operation killed by thread-priority-watchdog after 120 seconds").route(from, to, null)
        }
        assertReason(RouteException.Reason.LIMIT_REACHED) { brouter(429, "").route(from, to, null) }
        assertReason(RouteException.Reason.SERVICE_DOWN) { brouter(500, "").route(from, to, null) }
        assertReason(RouteException.Reason.SERVICE_DOWN) { brouter(200, "<html>busy</html>").route(from, to, null) }
        // BRouter routes any distance, slowly; a place 500 km away fails without asking.
        val http = FakeHttp()
        assertReason(RouteException.Reason.TOO_FAR) { BRouterRouter(http).route(from, LatLon(48.8566, 2.3522), null) }
        assertTrue(http.requests.isEmpty())
        val offline = FakeHttp().apply { failWith = IOException("offline") }
        assertReason(RouteException.Reason.NETWORK) { BRouterRouter(offline).route(from, to, null) }
    }

    @Test
    fun valhallaManeuversBecomeTurnsOnTheShape() {
        val route = Valhalla.parse(resource("valhalla-dam-centraal.json"))
        assertEquals(
            listOf(
                TurnCode.SHARP_LEFT to "Dam",
                // A left and a right 9 m apart, where the route runs straight on, are no turn (Turns.tidy).
                // "Keep left" at a fork.
                TurnCode.SLIGHT_LEFT to "",
                TurnCode.LEFT to "",
                TurnCode.RIGHT to "IJ-passage",
                // "Keep straight" and the lift are not turns.
                TurnCode.RIGHT to "",
                TurnCode.ARRIVE to "",
            ),
            route.turns.map { it.code to it.name },
        )
        assertEquals(route.turns.map { it.index }.sorted(), route.turns.map { it.index })
        assertEquals(route.points.size - 1, route.turns.last().index)
        assertEquals(Provider.VALHALLA, route.provider)
        assertEquals(969.0, route.distanceMetres, 0.5)
        assertEquals(696.6, route.durationSeconds, 0.1)
    }

    @Test
    fun valhallaAsksForAWalkAndTheHeadingAtTheStart() {
        val json = URLDecoder.decode(Valhalla.url(from, to, -90).substringAfter("json="), "UTF-8")
        assertTrue(json, json.contains(""""costing":"pedestrian""""))
        assertTrue(json, json.contains("""{"lat":52.373100,"lon":4.892600,"heading":270,"heading_tolerance":60}"""))
        assertTrue(json, json.contains("""{"lat":52.379100,"lon":4.900300}]"""))
        assertTrue(!Valhalla.url(from, to, null).contains("heading"))
    }

    @Test
    fun valhallaFailuresMapToReasons() {
        fun valhalla(code: Int, body: String) = ValhallaRouter(FakeHttp(HttpResponse(code, body)))
        assertReason(RouteException.Reason.TOO_FAR) {
            valhalla(400, """{"error_code":154,"error":"Path distance exceeds the max distance limit: 100000 meters"}""").route(from, to, null)
        }
        assertReason(RouteException.Reason.NO_ROUTE) {
            valhalla(400, """{"error_code":442,"error":"No path could be found for input"}""").route(from, to, null)
        }
        assertReason(RouteException.Reason.LIMIT_REACHED) { valhalla(429, "").route(from, to, null) }
        assertReason(RouteException.Reason.SERVICE_DOWN) { valhalla(503, "").route(from, to, null) }
        assertReason(RouteException.Reason.SERVICE_DOWN) { valhalla(200, "<html>busy</html>").route(from, to, null) }
        val offline = FakeHttp().apply { failWith = IOException("offline") }
        assertReason(RouteException.Reason.NETWORK) { ValhallaRouter(offline).route(from, to, null) }
    }

    @Test
    fun osrmStepsJoinIntoOneLineWithTurnsOnItsPoints() = runBlocking {
        val http = FakeHttp(HttpResponse(200, resource("osrm-dam-centraal.json")))
        val route = OsrmRouter(http).route(from, to, 45)
        assertEquals(
            listOf(
                TurnCode.RIGHT to "",
                // No "slight right" where the route bends 2° (Turns.tidy).
                TurnCode.SLIGHT_LEFT to "",
                TurnCode.LEFT to "",
                TurnCode.RIGHT to "IJ-passage",
                TurnCode.RIGHT to "",
                TurnCode.ARRIVE to "",
            ),
            route.turns.map { it.code to it.name },
        )
        assertEquals(route.points.size - 1, route.turns.last().index)
        assertEquals(Provider.OSRM, route.provider)
        assertEquals(906.6, route.distanceMetres, 0.1)
        val url = http.requests.single()
        assertTrue(url, url.startsWith("https://routing.openstreetmap.de/routed-foot/route/v1/foot/4.892600,52.373100;4.900300,52.379100?"))
        assertTrue(url, url.endsWith("&bearings=45,60;"))
    }

    @Test
    fun osrmIgnoresBendsWhereOnlyTheNameChanges() {
        val body = Fixtures.osrmResponse(
            listOf(
                osrmStep("depart", null, "Kade", listOf(at(0.0, 0.0), at(0.0, 50.0), at(0.0, 100.0))),
                osrmStep("new name", "slight left", "Brug", listOf(at(0.0, 100.0), at(-5.0, 150.0))),
                osrmStep("turn", "right", "Lindenstraat", listOf(at(-5.0, 150.0), at(100.0, 150.0))),
                osrmStep("continue", "straight", "Lindenstraat", listOf(at(100.0, 150.0), at(200.0, 150.0))),
                osrmStep("arrive", null, "", listOf(at(200.0, 150.0), at(200.0, 150.0))),
            ),
        )
        val route = Osrm.parse(body)
        assertEquals(listOf(Turn(3, TurnCode.RIGHT, "Lindenstraat"), Turn(5, TurnCode.ARRIVE, "")), route.turns)
    }

    @Test
    fun osrmWithoutAPathNearThePlaceHasNoRoute() {
        // OSRM moves an unreachable destination to the nearest path, here
        // 1,353 km away in Ireland, and answers 200 with a route to it.
        val faraway = resource("osrm-dam-centraal.json").replace("\"distance\": 0.52", "\"distance\": 1353308.54")
        assertReason(RouteException.Reason.NO_ROUTE) { OsrmRouter(FakeHttp(HttpResponse(200, faraway))).route(from, to, null) }
        assertReason(RouteException.Reason.NO_ROUTE) {
            OsrmRouter(FakeHttp(HttpResponse(200, """{"code":"NoRoute","routes":[]}"""))).route(from, to, null)
        }
        assertReason(RouteException.Reason.LIMIT_REACHED) { OsrmRouter(FakeHttp(HttpResponse(429, ""))).route(from, to, null) }
    }

    /**
     * A roundabout taken straight through is a decision point all the same,
     * so every server's roundabout becomes a turn with its exit number. The
     * answers follow each server's documented format; the fixtures from
     * Amsterdam have no roundabout.
     */
    @Test
    fun brouterRoundaboutsAlwaysAlertWithTheExit() {
        val line = (0..6).joinToString(",") { "[4.9041,${52.3676 + it * 0.0005}]" }
        fun parse(vararg hints: String) = BRouter.parse(
            """{"features":[{"geometry":{"coordinates":[$line]},"properties":{"voicehints":[${hints.joinToString(",")}]}}]}""",
        ).turns.dropLast(1)
        assertEquals(listOf(Turn(2, TurnCode.STRAIGHT, "Exit 2", Roundabout(2))), parse("[2,13,2,100.0,8]"))
        assertEquals(listOf(Turn(2, TurnCode.RIGHT, "Exit 1", Roundabout(1))), parse("[2,13,1,100.0,85]"))
        // Where traffic keeps left (RNLB), and with no exit number.
        assertEquals(listOf(Turn(3, TurnCode.SLIGHT_LEFT, "", Roundabout(0, clockwise = true))), parse("[3,14,0,100.0,-40]"))
        // A jog right next to it stays part of the roundabout, even when the two cancel out.
        assertEquals(listOf(Turn(2, TurnCode.STRAIGHT, "Exit 3", Roundabout(3))), parse("[2,5,0,1.0,30]", "[2,13,3,100.0,-30]"))
    }

    @Test
    fun valhallaRoundaboutsAlwaysAlertWithTheExitAndTheStreet() {
        val shape = Polyline.encode((0..6).map { at(0.0, it * 50.0) }, 6).replace("\\", "\\\\")
        fun parse(enter: String, exit: String) = Valhalla.parse(
            """{"trip":{"summary":{"length":0.3,"time":200},"legs":[{"shape":"$shape","maneuvers":[
              {"type":1,"begin_shape_index":0},
              {"type":26,"begin_shape_index":2,"street_names":["Hoofddorpplein"],$enter},
              {"type":27,"begin_shape_index":3,"street_names":["Haarlemmermeerstraat"],$exit},
              {"type":4,"begin_shape_index":6}]}]}}""",
        ).turns
        assertEquals(
            listOf(Turn(2, TurnCode.STRAIGHT, "Exit 2 · Haarlemmermeerstraat", Roundabout(2)), Turn(6, TurnCode.ARRIVE, "")),
            parse(""""roundabout_exit_count":2,"bearing_before":0""", """"bearing_after":5"""),
        )
        // Turning left onto the ring: traffic keeps left and goes round clockwise.
        assertEquals(
            Roundabout(1, clockwise = true),
            parse(""""roundabout_exit_count":1,"bearing_before":0,"bearing_after":300""", """"bearing_after":270""").first().roundabout,
        )
        assertEquals(
            TurnCode.LEFT to "Exit 3 · Haarlemmermeerstraat",
            parse(""""roundabout_exit_count":3,"bearing_before":0""", """"bearing_after":270""").first().let { it.code to it.name },
        )
    }

    @Test
    fun osrmRoundaboutsAlwaysAlertWithTheExit() {
        val body = Fixtures.osrmResponse(
            listOf(
                osrmStep("depart", null, "Kade", listOf(at(0.0, 0.0), at(0.0, 100.0))),
                osrmStep("roundabout", "straight", "Lindenstraat", listOf(at(0.0, 100.0), at(0.0, 200.0)), exit = 2),
                osrmStep("rotary", "right", "", listOf(at(0.0, 200.0), at(100.0, 200.0)), exit = 4),
                osrmStep("arrive", null, "", listOf(at(100.0, 200.0), at(100.0, 200.0))),
            ),
        )
        assertEquals(
            listOf(
                Turn(1, TurnCode.STRAIGHT, "Exit 2 · Lindenstraat", Roundabout(2)),
                Turn(2, TurnCode.RIGHT, "Exit 4", Roundabout(4)),
                Turn(3, TurnCode.ARRIVE, ""),
            ),
            Osrm.parse(body).turns,
        )
    }

    /**
     * A real OSRM bike route through a roundabout in Münster, recorded
     * 2026-12-09: in at 46°, out at 35°. OSRM's modifier says "right", the
     * turn onto the ring, and a separate "exit roundabout" step says "slight
     * right". The rider goes straight across, with one alert.
     */
    @Test
    fun osrmRoundaboutsPointAtTheExitNotTheWayOntoTheRing() {
        val turns = Osrm.parse(resource("osrm-muenster-roundabout.json")).turns
        assertEquals(
            listOf(TurnCode.STRAIGHT to "Exit 6", TurnCode.LEFT to "", TurnCode.ARRIVE to ""),
            turns.map { it.code to it.name },
        )
        assertEquals(Roundabout(6), turns.first().roundabout)
    }

    /** Real bike routes through Münster roundabouts from BRouter and Valhalla, recorded 2026-12-09. */
    @Test
    fun routeAnswersNeverComeFromTheCache() = runBlocking {
        val brouter = FakeHttp(HttpResponse(200, resource("brouter-muenster-roundabout.json")))
        val valhalla = FakeHttp(HttpResponse(200, resource("valhalla-muenster-roundabout.json")))
        val osrm = FakeHttp(HttpResponse(200, resource("osrm-muenster-roundabout.json")))
        val start = LatLon(51.976395, 7.594596)
        val end = LatLon(51.97754, 7.596274)
        BRouterRouter(brouter).route(start, end, null)
        ValhallaRouter(valhalla).route(start, end, null)
        OsrmRouter(osrm).route(start, end, null)
        assertEquals(listOf(1, 1, 1), listOf(brouter, valhalla, osrm).map { it.requests.size })
        assertTrue(listOf(brouter, valhalla, osrm).all { it.cached.isEmpty() })
    }

    @Test
    fun brouterAndValhallaRoundaboutsFromRealAnswers() {
        val brouter = BRouter.parse(resource("brouter-muenster-roundabout.json")).turns.first()
        assertEquals(Turn(brouter.index, TurnCode.LEFT, "Exit 3", Roundabout(3)), brouter)
        // In at 42°, out at 306°: a left at the third exit, traffic going round anticlockwise.
        val valhalla = Valhalla.parse(resource("valhalla-muenster-roundabout.json")).turns.first()
        assertEquals(Turn(valhalla.index, TurnCode.LEFT, "Exit 3 · Horstmarer Landweg", Roundabout(3)), valhalla)
    }

    @Test
    fun turnsFromAChangeOfHeading() {
        assertNull(TurnCode.fromAngle(10.0))
        assertNull(TurnCode.fromAngle(350.0))
        assertEquals(TurnCode.SLIGHT_RIGHT, TurnCode.fromAngle(45.0))
        assertEquals(TurnCode.RIGHT, TurnCode.fromAngle(90.0))
        assertEquals(TurnCode.LEFT, TurnCode.fromAngle(270.0))
        assertEquals(TurnCode.LEFT, TurnCode.fromAngle(-90.0))
        assertEquals(TurnCode.SHARP_RIGHT, TurnCode.fromAngle(150.0))
        assertEquals(TurnCode.U_TURN, TurnCode.fromAngle(180.0))
    }

    @Test
    fun fallbackRouterUsesTheNextServiceWhenOneFails() = runBlocking {
        val good = Fixtures.lRoute(provider = Provider.OSRM)
        val router = FallbackRouter(
            failing(RouteException.Reason.SERVICE_DOWN),
            failing(RouteException.Reason.NO_ROUTE),
            answering { good },
        )
        assertEquals(good, router.route(from, to, null))
    }

    @Test
    fun fallbackRouterAsksTheNextServerTooWhenOneIsSlow() = runBlocking {
        val first = Fixtures.lRoute(provider = Provider.BROUTER)
        val second = Fixtures.lRoute(provider = Provider.OSRM)
        val hanging = answering { awaitCancellation() }
        assertEquals(second, FallbackRouter(headStartMs = 20) { listOf(hanging, answering { second }) }.route(from, to, null))
        // The slow one is still waited for, and may answer first.
        val slow = answering { delay(60); first }
        assertEquals(first, FallbackRouter(headStartMs = 20) { listOf(slow, hanging) }.route(from, to, null))
        assertEquals(first, FallbackRouter(headStartMs = 20) { listOf(slow, failing(RouteException.Reason.NETWORK)) }.route(from, to, null))
        assertEquals(first, FallbackRouter(headStartMs = 20) { listOf(slow) }.route(from, to, null))
    }

    @Test
    fun fallbackRouterLeavesTheNextServerAloneWhenTheFirstIsQuick() = runBlocking {
        var askedNext = false
        val router = FallbackRouter(answering { delay(5); Fixtures.lRoute() }, answering { askedNext = true; Fixtures.lRoute() })
        router.route(from, to, null)
        assertTrue(!askedNext)
    }

    @Test
    fun fallbackRouterDropsTheSlowerRequestWithoutWaitingForIt() = runBlocking {
        val good = Fixtures.lRoute(provider = Provider.OSRM)
        var dropped = false
        // Closing a connection that is still being made can take seconds.
        val stubborn = answering {
            try {
                awaitCancellation()
            } finally {
                dropped = true
                withContext(NonCancellable) { delay(2_000) }
            }
        }
        val took = measureTimeMillis {
            assertEquals(good, FallbackRouter(headStartMs = 20) { listOf(stubborn, answering { good }) }.route(from, to, null))
        }
        yield()
        assertTrue("$took ms", took < 1_000)
        assertTrue(dropped)
    }

    @Test
    fun fallbackRouterReadsTheOrderForEveryRoute() = runBlocking {
        val asked = ArrayList<String>()
        fun named(name: String) = answering { asked.add(name); Fixtures.lRoute() }
        var order = listOf(named("a"), named("b"))
        val router = FallbackRouter { order }
        router.route(from, to, null)
        order = order.reversed()
        router.route(from, to, null)
        assertEquals(listOf("a", "b"), asked)
    }

    @Test
    fun theOrderSurvivesStorageAndMoves() {
        assertEquals(listOf(Provider.BROUTER, Provider.VALHALLA, Provider.OSRM), Provider.parseOrder(null))
        assertEquals(listOf(Provider.OSRM, Provider.BROUTER, Provider.VALHALLA), Provider.parseOrder("OSRM,BROUTER"))
        assertEquals(listOf(Provider.OSRM, Provider.BROUTER, Provider.VALHALLA), Provider.parseOrder("MAPBOX,OSRM,OSRM"))
        val order = Provider.parseOrder("VALHALLA,OSRM,BROUTER")
        assertEquals(order, Provider.parseOrder(Provider.formatOrder(order)))
        assertEquals(listOf(Provider.BROUTER, Provider.OSRM, Provider.VALHALLA), Provider.move(Provider.DEFAULT_ORDER, Provider.OSRM, -1))
        assertEquals(Provider.DEFAULT_ORDER, Provider.move(Provider.DEFAULT_ORDER, Provider.BROUTER, -1))
    }

    @Test
    fun fallbackRouterReportsTheWalkBeforeTheService() {
        assertReason(RouteException.Reason.NO_ROUTE) {
            FallbackRouter(failing(RouteException.Reason.NO_ROUTE), failing(RouteException.Reason.SERVICE_DOWN)).route(from, to, null)
        }
        assertReason(RouteException.Reason.NO_ROUTE) {
            FallbackRouter(failing(RouteException.Reason.SERVICE_DOWN), failing(RouteException.Reason.NO_ROUTE)).route(from, to, null)
        }
        assertReason(RouteException.Reason.NETWORK) {
            FallbackRouter(failing(RouteException.Reason.SERVICE_DOWN), failing(RouteException.Reason.NETWORK)).route(from, to, null)
        }
        // No server makes a walk shorter, so "too far" asks no other.
        var askedNext = false
        assertReason(RouteException.Reason.TOO_FAR) {
            FallbackRouter(failing(RouteException.Reason.TOO_FAR), answering { askedNext = true; Fixtures.lRoute() }).route(from, to, null)
        }
        assertTrue(!askedNext)
    }

    private fun failing(reason: RouteException.Reason) = answering { throw RouteException(reason, reason.name) }

    private fun answering(answer: suspend (TravelMode) -> WalkRoute) = object : Router {
        override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode) = answer(mode)
    }

    private fun assertReason(reason: RouteException.Reason, block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("expected $reason")
        } catch (e: RouteException) {
            assertEquals(e.message, reason, e.reason)
        }
    }
}
