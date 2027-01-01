package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.explore.Explorer
import io.github.jsnjack.wristnav.explore.Here
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Delivery
import io.github.jsnjack.wristnav.nav.HistoryLog
import io.github.jsnjack.wristnav.nav.NavState
import io.github.jsnjack.wristnav.nav.NavigationSession
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.SessionConfig
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.nav.WatchChannel
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.NamedLine
import io.github.jsnjack.wristnav.streets.Poi
import io.github.jsnjack.wristnav.streets.PoiKind
import io.github.jsnjack.wristnav.streets.StreetData
import io.github.jsnjack.wristnav.streets.StreetSource
import io.github.jsnjack.wristnav.streets.StreetsException
import io.github.jsnjack.wristnav.streets.Way
import io.github.jsnjack.wristnav.track.Track
import io.github.jsnjack.wristnav.watch.WatchConfig
import io.github.jsnjack.wristnav.watch.WatchMessage
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NavigationSessionTest {
    private val start = at(0.0, 0.0)
    private val place = Place("Café De Haven", at(200.0, 200.0))

    private class RecordingWatch : WatchChannel {
        val sent = ArrayList<Map<String, Any>>()
        var opened = 0
        private val waiting = ArrayList<Triple<Map<String, Any>, () -> Unit, () -> Unit>>()

        override fun send(message: Map<String, Any>, onDropped: () -> Unit, onDelivered: () -> Unit) {
            sent.add(message)
            waiting.add(Triple(message, onDropped, onDelivered))
        }

        /** The watch gets every message sent so far, but for those the link gives up, the [lost] ones. */
        fun deliver(lost: (Map<String, Any>) -> Boolean = { false }) {
            val now = waiting.toList()
            waiting.clear()
            for ((message, onDropped, onDelivered) in now) if (lost(message)) onDropped() else onDelivered()
        }

        override fun openApp() {
            opened++
        }

        fun types() = sent.map { it["t"] }
    }

    /** Writes down what History hears, one line a call. */
    private class RecordingHistory : HistoryLog {
        val calls = ArrayList<String>()

        override fun sent(routeId: Int, place: Place, mode: TravelMode, route: WalkRoute, isTrack: Boolean) {
            calls.add("sent $routeId ${place.name}")
        }

        override fun rerouted(routeId: Int, newId: Int, route: WalkRoute, position: LatLon?) {
            calls.add("rerouted $routeId $newId ${if (position == null) "refined" else "off route"}")
        }

        override fun arrived(routeId: Int) {
            calls.add("arrived $routeId")
        }

        override fun stopped(routeId: Int) {
            calls.add("stopped $routeId")
        }

        /** While true, History holds on to each walk that ended, as if still saving it, until [saveHeld]. */
        var slow = false
        private val held = ArrayList<() -> Unit>()

        override fun ended(summary: WatchSummary, saved: () -> Unit) {
            calls.add("ended ${summary.routeIds}")
            if (slow) held.add(saved) else saved()
        }

        fun saveHeld() {
            held.forEach { it() }
            held.clear()
        }
    }

    private fun summary(ids: List<Int>) = WatchSummary(
        ids, "Cafe", Instant.ofEpochSecond(1_765_215_000), Instant.ofEpochSecond(1_765_217_000), 2310.0, 1864, 0,
        112, 141, 4, Instant.ofEpochSecond(1_765_216_900), ride = false, keptOnGarmin = false, track = emptyList(),
    )

    /** Answers with the given routes or throws the given RouteExceptions, in order. */
    private class FakeRouter(vararg answers: Any) : Router {
        val results = ArrayDeque<Any>(answers.toList())
        val calls = ArrayList<Triple<LatLon, LatLon, Int?>>()
        val modes = ArrayList<TravelMode>()
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
            calls.add(Triple(from, to, bearing))
            modes.add(mode)
            gate?.await()
            return when (val next = results.removeFirst()) {
                is RouteException -> throw next
                else -> next as WalkRoute
            }
        }
    }

    private class FakeStreets(
        var failures: Int = 0,
        val ways: List<Way> = listOf(Way(StreetKind.MINOR, listOf(at(-50.0, 100.0), at(50.0, 100.0)))),
        val names: List<NamedLine> = emptyList(),
    ) : StreetSource {
        var calls = 0

        override suspend fun fetch(line: List<LatLon>, radiusMetres: Int): StreetData {
            calls++
            if (failures-- > 0) throw StreetsException("busy")
            return StreetData(ways, names)
        }
    }

    private inner class Harness(
        val router: FakeRouter,
        val streets: FakeStreets = FakeStreets(),
        scope: CoroutineScope,
        config: (TravelMode) -> SessionConfig = { SessionConfig(WatchConfig(mode = it)) },
        explorer: Explorer? = null,
    ) {
        val watch = RecordingWatch()
        val history = RecordingHistory()
        val delays = ArrayList<Int>()
        val logged = ArrayList<String>()
        /** The lines with positions, which go only to the phone's own file. */
        val positions = ArrayList<String>()
        var clock = 0L
        /** Completing it ends the wait after Send for the watch app's hello. */
        val reopen = CompletableDeferred<Unit>()
        private var id = 100
        val session = NavigationSession(
            router, streets, watch, scope, { id++ }, config,
            retryDelay = { delays.add(it) }, log = { logged.add(it) }, logPosition = { _, text -> positions.add(text()) }, clock = { clock },
            history = history, reopenDelay = { reopen.await() }, explorer = explorer,
        )
        val state: NavState get() = session.state.value

        suspend fun planned(): Harness {
            assertTrue(session.plan(start, place))
            session.streetsJob?.join()
            return this
        }

        fun lastRouteId() = watch.sent.last { it["t"] == "route" }["id"]
    }

    private fun test(block: suspend CoroutineScope.(CoroutineScope) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            block(scope)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun planShowsThePreviewWithoutTouchingTheWatch() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        assertEquals(Phase.PREVIEW, h.state.phase)
        assertEquals(StreetsStatus.READY, h.state.streets)
        assertEquals(400.0, h.state.route!!.distanceMetres, 0.0)
        assertEquals(listOf(Triple(start, place.position, null)), h.router.calls)
        assertTrue(h.watch.sent.isEmpty())
    }

    @Test
    fun sendDeliversTheRouteThenTheStreetsAndOpensTheApp() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals(listOf("route", "streets"), h.watch.types())
        assertEquals(1, h.watch.opened)
        assertEquals(h.watch.sent[1]["sid"], h.watch.sent[0]["sid"])
    }

    @Test
    fun sendAsksOnceMoreToOpenTheAppWhenNoHelloComes() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        assertEquals(1, h.watch.opened)
        h.reopen.complete(Unit)
        h.session.reopenJob?.join()
        assertEquals(2, h.watch.opened)
        assertTrue(h.logged.any { it.startsWith("watch: no hello since Send") })
    }

    @Test
    fun aHelloAfterSendMeansTheAppIsOpen() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.session.onWatchMessage(WatchMessage.Hello(h.lastRouteId() as Int, -1))
        h.reopen.complete(Unit)
        h.session.reopenJob?.join()
        assertEquals(1, h.watch.opened)
    }

    @Test
    fun stopBeforeTheWaitEndsAsksNothingMore() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.session.stop()
        h.reopen.complete(Unit)
        assertEquals(1, h.watch.opened)
    }

    @Test
    fun theTimingLogTimesEachStepButNamesNoPosition() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(provider = Provider.BROUTER), Fixtures.lRoute()), scope = scope).planned()
        h.clock = 10_000
        h.session.send()
        h.clock = 12_500
        h.watch.deliver()
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(30.0, 100.0), 85))
        h.clock = 16_000
        h.watch.deliver()
        val log = h.logged.joinToString("\n")
        assertTrue(log, log.contains("plan: BROUTER, 0.40 km"))
        assertTrue(log, log.contains("send: walk started"))
        assertTrue(log, log.contains("delivered 2.5 s after the walk started"))
        assertTrue(log, log.contains("street set 101 complete 2.5 s after the walk started"))
        assertTrue(log, log.contains("reroute: asked by the watch, 30 m from the route"))
        assertTrue(log, log.contains("delivered 3.5 s after the reroute request"))
        // Those go their own way: both routes once, with their turns, and where the reroute began.
        val routes = h.watch.sent.filter { it["t"] == "route" }.map { it["id"] }.distinct()
        assertEquals(2, routes.size)
        routes.forEach { id -> assertEquals(1, h.positions.count { it.startsWith("route $id from point 0: ") }) }
        assertEquals(1, h.positions.count { it.startsWith("reroute: from ") })
        // Neither the origin's degrees nor any other coordinates.
        assertTrue(log, Regex("""\d+\.\d{3,}""").find(log) == null)
        assertTrue(log, !log.contains(Fixtures.ORIGIN.lat.toString().take(5)))
    }

    @Test
    fun streetsThatArriveLaterFollowTheRoute() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), FakeStreets(failures = 2), scope)
        assertTrue(h.session.plan(start, place))
        h.session.send()
        assertEquals(listOf("route"), h.watch.types())
        h.session.streetsJob?.join()
        assertEquals(listOf("route", "streets"), h.watch.types())
        assertEquals(listOf(0, 1), h.delays)
        assertEquals(StreetsStatus.READY, h.state.streets)
    }

    /** BRouter's turns come without names; the tiles have them. */
    private val unnamed = Fixtures.lRoute(provider = Provider.BROUTER).let { route ->
        route.copy(turns = route.turns.map { it.copy(name = "") })
    }
    private val lindenstraat = listOf(NamedLine("Lindenstraat", listOf(at(-50.0, 200.0), at(300.0, 200.0))))

    private fun firstTurnName(message: Map<String, Any>) = ((message["turns"] as List<*>)[0] as List<*>)[2]

    @Test
    fun namesFromTheStreetsReachThePreviewBeforeSend() = test { scope ->
        val h = Harness(FakeRouter(unnamed), FakeStreets(names = lindenstraat), scope).planned()
        assertEquals("Lindenstraat", h.state.route!!.turns[0].name)
        h.session.send()
        assertEquals(listOf("route", "streets"), h.watch.types())
        assertEquals("Lindenstraat", firstTurnName(h.watch.sent[0]))
    }

    /**
     * Streets that arrive after Send name the turns; the watch gets the route
     * again under the same id, which changes only its names there. A reroute
     * is named at once from the streets already downloaded.
     */
    @Test
    fun namesThatComeAfterSendResendTheRouteUnderItsId() = test { scope ->
        val h = Harness(FakeRouter(unnamed, unnamed), FakeStreets(names = lindenstraat), scope)
        assertTrue(h.session.plan(start, place))
        h.session.send()
        h.session.streetsJob?.join()
        assertEquals(listOf("route", "route", "streets"), h.watch.types())
        assertEquals(h.watch.sent[0]["id"], h.watch.sent[1]["id"])
        assertEquals(listOf("", "Lindenstraat"), h.watch.sent.take(2).map(::firstTurnName))
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(0.0, 0.0), 0))
        assertNotEquals(h.watch.sent[0]["id"], h.lastRouteId())
        assertEquals("Lindenstraat", firstTurnName(h.watch.sent.last { it["t"] == "route" }))
    }

    /** The phone shows what reached the watch: "route ✓ · streets 7/11". */
    @Test
    fun deliveryCountsWhatReachedTheWatch() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute()), scope = scope).planned()
        val chunks = h.state.delivery.of
        assertTrue(chunks > 0)
        h.session.send()
        assertEquals(Delivery(route = false, chunks = 0, of = chunks), h.state.delivery)
        h.watch.deliver()
        assertEquals(Delivery(route = true, chunks = chunks, of = chunks), h.state.delivery)
        // A new route is not on the watch until it gets there.
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(30.0, 100.0), 85))
        assertEquals(Delivery(route = false, chunks = chunks, of = chunks), h.state.delivery)
        h.watch.deliver()
        assertTrue(h.state.delivery.route)
    }

    /** A hello says what the watch holds, also after the phone app lost track. */
    @Test
    fun helloTellsWhatTheWatchHolds() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), FakeStreets(ways = crowded), scope).planned()
        assertTrue(h.state.streetsTrimmed)
        h.session.send()
        val routeId = h.watch.sent[0]["id"] as Int
        val streetsId = h.watch.sent[1]["sid"] as Int
        val chunks = h.state.delivery.of
        h.session.onWatchMessage(WatchMessage.Hello(routeId, streetsId))
        assertEquals(Delivery(route = true, chunks = chunks, of = chunks), h.state.delivery)
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1, partialStreetsId = streetsId, heldChunks = setOf(0, 2)))
        assertEquals(Delivery(route = false, chunks = 2, of = chunks), h.state.delivery)
    }

    /** More streets than fit the watch around the L-shaped route. */
    private val crowded = (0 until 400).map { i ->
        Way(StreetKind.MINOR, (0 until 100).map { at(i % 40 - 20.0 + if (it % 2 == 0) 0.0 else 10.0, it * 2.0) })
    }

    @Test
    fun helloGetsWhateverTheWatchIsMissing() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        val routeId = h.watch.sent[0]["id"] as Int
        val streetsId = h.watch.sent[1]["sid"] as Int
        h.watch.sent.clear()
        h.session.onWatchMessage(WatchMessage.Hello(routeId, streetsId))
        assertTrue(h.watch.sent.isEmpty())
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        assertEquals(listOf("route", "streets"), h.watch.types())
        h.watch.sent.clear()
        h.session.onWatchMessage(WatchMessage.Hello(routeId, -1))
        assertEquals(listOf("streets"), h.watch.types())
    }

    /** Chunks that reached the watch before its hello (listed in "have") do not travel again. */
    @Test
    fun helloResendsOnlyTheChunksTheWatchLacks() = test { scope ->
        // 1,600 short streets across the route, 5 bytes each: a set of several chunks.
        val ways = (0 until 1600).map { Way(StreetKind.MINOR, listOf(at(-20.0, it * 0.125), at(20.0, it * 0.125))) }
        val h = Harness(FakeRouter(Fixtures.lRoute()), FakeStreets(ways = ways), scope).planned()
        h.session.send()
        val routeId = h.watch.sent[0]["id"] as Int
        val chunks = h.watch.sent.filter { it["t"] == "streets" }
        assertTrue("${chunks.size}", chunks.size >= 3)
        val streetsId = chunks[0]["sid"] as Int
        h.watch.sent.clear()
        h.session.onWatchMessage(WatchMessage.Hello(routeId, -1, partialStreetsId = streetsId, heldChunks = setOf(0, 2)))
        assertEquals((0 until chunks.size).filter { it != 0 && it != 2 }, h.watch.sent.map { it["seq"] })
        // Chunks of an older set say nothing about this one.
        h.watch.sent.clear()
        h.session.onWatchMessage(WatchMessage.Hello(routeId, -1, partialStreetsId = streetsId - 1, heldChunks = setOf(0, 2)))
        assertEquals((0 until chunks.size).toList(), h.watch.sent.map { it["seq"] })
    }

    /** The ride of 17 December 2026: the nearest streets never came, since the watch stayed connected and said no hello. */
    @Test
    fun aStreetChunkTheLinkGaveUpIsSentAgain() = test { scope ->
        val ways = (0 until 1600).map { Way(StreetKind.MINOR, listOf(at(-20.0, it * 0.125), at(20.0, it * 0.125))) }
        val h = Harness(FakeRouter(Fixtures.lRoute()), FakeStreets(ways = ways), scope).planned()
        h.session.send()
        val chunks = h.state.delivery.of
        assertTrue("$chunks", chunks >= 3)
        h.watch.sent.clear()
        h.watch.deliver(lost = { it["seq"] == 0 || it["seq"] == 2 })
        assertEquals(chunks - 2, h.state.delivery.chunks)
        h.session.resendJob?.join()
        assertEquals(listOf<Any?>(0, 2), h.watch.sent.map { it["seq"] })
        // A link that stays bad is tried less and less often, one that mends soon again.
        h.watch.deliver(lost = { true })
        h.session.resendJob?.join()
        h.watch.deliver(lost = { it["seq"] == 2 })
        h.session.resendJob?.join()
        assertEquals(listOf(0, 1, 0), h.delays)
        h.watch.sent.clear()
        h.watch.deliver()
        assertEquals(Delivery(route = true, chunks = chunks, of = chunks), h.state.delivery)
        assertTrue(h.watch.sent.isEmpty())
    }

    @Test
    fun streetsOfAWalkThatEndedAreNotSentAgain() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.session.stop()
        h.watch.sent.clear()
        h.watch.deliver(lost = { it["t"] == "streets" })
        assertNull(h.session.resendJob)
        assertTrue(h.watch.sent.isEmpty())
    }

    @Test
    fun aRideKeepsItsModeForReroutesAndTellsTheWatch() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute(north = 180.0, east = 190.0)), scope = scope)
        assertTrue(h.session.plan(start, place, TravelMode.CYCLE))
        h.session.streetsJob?.join()
        assertEquals(TravelMode.CYCLE, h.state.mode)
        val route = h.state.route!!
        assertEquals(route.distanceMetres / (15 / 3.6), route.durationSeconds, 1e-9)
        h.session.send()
        assertEquals(listOf(30, 10, 50, 1, 1, 0, 0, 417, 0), h.watch.sent.first { it["t"] == "route" }["cfg"])
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(30.0, 100.0), 85))
        assertEquals(listOf(TravelMode.CYCLE, TravelMode.CYCLE), h.router.modes)
        assertEquals(TravelMode.CYCLE, h.state.mode)
    }

    @Test
    fun routesAreTimedAtTheRidersOwnSpeed() = test { scope ->
        // History says this rider averages 18 km/h: the route, its reroute and the watch's time left use it.
        val own = 18 / 3.6
        val h = Harness(
            FakeRouter(Fixtures.lRoute(), Fixtures.lRoute(north = 180.0, east = 190.0)),
            scope = scope,
            config = { SessionConfig(WatchConfig(mode = it, speed = if (it == TravelMode.CYCLE) own else it.speed)) },
        )
        assertTrue(h.session.plan(start, place, TravelMode.CYCLE))
        h.session.streetsJob?.join()
        assertEquals(h.state.route!!.distanceMetres / own, h.state.route!!.durationSeconds, 1e-9)
        h.session.send()
        assertEquals(500, (h.watch.sent.first { it["t"] == "route" }["cfg"] as List<*>)[7])
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(30.0, 100.0), 85))
        assertEquals(h.state.route!!.distanceMetres / own, h.state.route!!.durationSeconds, 1e-9)
    }

    @Test
    fun rerouteSendsANewRouteFromTheWatchsPosition() = test { scope ->
        // The detour stays inside the street corridor, so the streets stay.
        val detour = Fixtures.lRoute(north = 180.0, east = 190.0)
        val h = Harness(FakeRouter(Fixtures.lRoute(), detour), scope = scope).planned()
        h.session.send()
        val firstId = h.lastRouteId()
        h.watch.sent.clear()
        val here = at(30.0, 100.0)
        h.session.onWatchMessage(WatchMessage.Reroute(firstId as Int, here, 85))
        assertEquals(Triple(here, place.position, 85), h.router.calls.last())
        assertEquals(listOf("route"), h.watch.types())
        assertNotEquals(firstId, h.lastRouteId())
        assertEquals(1, h.state.reroutes)
        assertEquals(detour.timedFor(TravelMode.WALK), h.state.route)
        assertEquals(1, h.streets.calls)
    }

    @Test
    fun aRerouteOutsideTheCorridorFetchesNewStreets() = test { scope ->
        val elsewhere = WalkRoute(listOf(at(600.0, 0.0), at(600.0, 600.0)), emptyList(), 600.0, 400.0, Fixtures.lRoute().provider)
        val h = Harness(FakeRouter(Fixtures.lRoute(), elsewhere), scope = scope).planned()
        h.session.send()
        val oldStreets = h.watch.sent[1]["sid"]
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(600.0, 0.0), null))
        h.session.streetsJob?.join()
        assertEquals(2, h.streets.calls)
        assertEquals(listOf("route", "streets", "route", "streets"), h.watch.types())
        assertNotEquals(oldStreets, h.watch.sent.last()["sid"])
    }

    @Test
    fun aFailedRerouteIsReportedAndTheNextOneWorks() = test { scope ->
        val h = Harness(
            FakeRouter(Fixtures.lRoute(), RouteException(RouteException.Reason.SERVICE_DOWN, "down"), Fixtures.lRoute(north = 190.0)),
            scope = scope,
        ).planned()
        h.session.send()
        val id = h.lastRouteId() as Int
        h.watch.sent.clear()
        h.session.onWatchMessage(WatchMessage.Reroute(id, at(30.0, 100.0), 0))
        assertEquals(Problem.REROUTE_FAILED, h.state.problem)
        assertTrue(h.watch.sent.isEmpty())
        h.session.onWatchMessage(WatchMessage.Reroute(id, at(30.0, 100.0), 0))
        assertEquals(null, h.state.problem)
        assertEquals(listOf("route"), h.watch.types())
    }

    @Test
    fun aSecondRequestWaitsForTheRerouteInProgress() = test { scope ->
        val router = FakeRouter(Fixtures.lRoute(), Fixtures.lRoute(north = 190.0))
        val h = Harness(router, scope = scope).planned()
        h.session.send()
        val gate = CompletableDeferred<Unit>()
        router.gate = gate
        val first = async { h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(30.0, 100.0), 0)) }
        yield()
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(31.0, 100.0), 0))
        gate.complete(Unit)
        first.await()
        assertEquals(2, router.calls.size)
        assertEquals(1, h.state.reroutes)
    }

    @Test
    fun arrivalAndStopEndTheWalk() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.session.onWatchMessage(WatchMessage.Arrived(h.lastRouteId() as Int))
        assertEquals(Phase.ARRIVED, h.state.phase)
        h.session.cancel()
        assertEquals(Phase.IDLE, h.state.phase)

        h.planned()
        h.session.send()
        h.session.onWatchMessage(WatchMessage.Stop())
        assertEquals(NavState(), h.state)
        // The watch ended it, so nothing goes back.
        assertTrue(h.watch.sent.none { it["t"] == "stop" })
    }

    @Test
    fun stoppingOnThePhoneTellsTheWatch() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.session.stop()
        assertEquals("stop", h.watch.sent.last()["t"])
        assertEquals(Phase.IDLE, h.state.phase)
        assertEquals("stopped ${h.lastRouteId()}", h.history.calls.last())
        // The watch pauses its recording too, and asks what to do with it.
        assertEquals(1, h.watch.sent.last()["end"])
    }

    @Test
    fun aWatchThatMissedTheStopHearsItWithItsNextHello() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        val id = h.lastRouteId() as Int
        h.session.stop()
        val before = h.watch.sent.size
        // It heard the stop: nothing more to say.
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        assertEquals(before, h.watch.sent.size)
        h.session.onWatchMessage(WatchMessage.Hello(id, -1))
        assertEquals(mapOf("t" to "stop", "end" to 1), h.watch.sent.last())
        assertEquals(before + 1, h.watch.sent.size)
        // A route this phone never stopped is left alone, as after the phone app restarted.
        h.session.onWatchMessage(WatchMessage.Hello(id + 50, -1))
        assertEquals(before + 1, h.watch.sent.size)
        // A new walk replaces the old one instead.
        h.planned()
        h.session.send()
        val again = h.watch.sent.size
        h.session.onWatchMessage(WatchMessage.Hello(id, -1))
        val answers = h.watch.types().drop(again)
        assertTrue("route" in answers && "stop" !in answers)
    }

    @Test
    fun historyHearsOfEachRouteAndOfTheWalksEnd() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute(north = 180.0, east = 190.0)), scope = scope).planned()
        h.session.send()
        val first = h.lastRouteId() as Int
        h.session.onWatchMessage(WatchMessage.Reroute(first, at(30.0, 100.0), 85))
        val second = h.lastRouteId() as Int
        h.session.onWatchMessage(WatchMessage.Arrived(second))
        assertEquals(null, h.state.ended)

        // The walker ends the walk on the watch while the phone shows the arrival.
        val summary = summary(listOf(first, second))
        h.session.onWatchMessage(WatchMessage.Stop(summary))
        assertEquals(Phase.ARRIVED, h.state.phase)
        assertEquals(summary, h.state.ended)
        assertEquals(
            listOf("sent $first Café De Haven", "rerouted $first $second off route", "arrived $second", "ended [$first, $second]"),
            h.history.calls,
        )
        h.session.cancel()
        assertEquals(NavState(), h.state)
    }

    @Test
    fun changeToWalkOnTheArrivalCardOutlastsARepeatedSummary() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.session.onWatchMessage(WatchMessage.Arrived(h.lastRouteId() as Int))
        val ride = summary(listOf(h.lastRouteId() as Int)).copy(ride = true)
        h.session.onWatchMessage(WatchMessage.Stop(ride))
        h.session.endedAsWalk()
        assertEquals(false, h.state.ended?.ride)
        // The watch repeats the summary with its next hello.
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1, "0.19.0", summary = ride))
        assertEquals(false, h.state.ended?.ride)
    }

    @Test
    fun aSummaryGoesToHistoryWhateverThePhoneShows() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope)
        // A walk that ended while the phone was away rides along with the hello.
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1, "0.19.0", summary = summary(listOf(3))))
        assertEquals(NavState(), h.state)
        assertEquals(listOf(mapOf("t" to "got", "end" to 1_765_217_000)), h.watch.sent)

        // An older walk's summary does not replace the arrival's numbers.
        h.planned()
        h.session.send()
        h.session.onWatchMessage(WatchMessage.Arrived(h.lastRouteId() as Int))
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1, "0.19.0", summary = summary(listOf(4))))
        assertEquals(Phase.ARRIVED, h.state.phase)
        assertEquals(null, h.state.ended)
        assertEquals(listOf("ended [3]", "sent ${h.lastRouteId()} Café De Haven", "arrived ${h.lastRouteId()}", "ended [4]"), h.history.calls)
    }

    /**
     * Connect IQ reports a message delivered once Garmin Connect has it, even
     * when this app is not running (two free rides lost on 21 December
     * 2026), so the watch keeps a summary until the phone says History has it.
     */
    @Test
    fun theWatchHearsGotOnlyOnceHistoryHasTheWalk() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.history.slow = true
        h.session.onWatchMessage(WatchMessage.Stop(summary(emptyList())))
        assertTrue(h.watch.sent.none { it["t"] == "got" })

        h.history.saveHeld()
        assertEquals(listOf(mapOf("t" to "got", "end" to 1_765_217_000)), h.watch.sent)
    }

    @Test
    fun anEarlierWalksStopLeavesThisWalkRunning() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        val id = h.lastRouteId() as Int
        // The watch repeats the "stop" of a free ride that ended before this walk began.
        h.session.onWatchMessage(WatchMessage.Stop(summary(emptyList())))
        h.session.onWatchMessage(WatchMessage.Stop(summary(listOf(id - 1))))
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals(listOf("sent $id Café De Haven", "ended []", "ended [${id - 1}]"), h.history.calls)
        assertEquals(2, h.watch.sent.count { it["t"] == "got" })

        h.session.onWatchMessage(WatchMessage.Stop(summary(listOf(id))))
        assertEquals(NavState(), h.state)
    }

    /**
     * A shared place that replaces the walk ends it on the watch, and the new
     * route keeps the old grid when it fits, so the watch carries its track
     * on; a route beyond the old grid gets its own.
     */
    @Test
    fun aReplacementWalkKeepsTheOldGridWhenItFits() = test { scope ->
        fun line(x: Double, y: Double) = WalkRoute(
            listOf(at(x, y), at(x, y + 300.0)), listOf(Turn(1, TurnCode.ARRIVE, "")), 300.0, 200.0, Provider.VALHALLA,
        )
        val h = Harness(FakeRouter(Fixtures.lRoute(), line(500.0, 500.0), line(50_000.0, 0.0)), scope = scope).planned()
        h.session.send()
        val first = h.watch.sent.first { it["t"] == "route" }
        val origin = h.session.endForReplacement()
        assertEquals("stop", h.watch.sent.last()["t"])
        assertEquals(Phase.IDLE, h.state.phase)

        assertTrue(h.session.plan(at(500.0, 500.0), place, origin = origin))
        h.session.send()
        val second = h.watch.sent.last { it["t"] == "route" }
        assertEquals(first["lat0"] to first["lon0"], second["lat0"] to second["lon0"])

        val origin2 = h.session.endForReplacement()
        assertTrue(h.session.plan(at(50_000.0, 0.0), place, origin = origin2))
        h.session.send()
        val third = h.watch.sent.last { it["t"] == "route" }
        assertNotEquals(first["lon0"], third["lon0"])
        // Nothing navigating, nothing to replace.
        h.session.stop()
        assertEquals(null, h.session.endForReplacement())
    }

    /**
     * A new plan during a walk ends it on the watch too; otherwise the watch
     * would guide on alone while the phone ignores its reroute requests.
     */
    @Test
    fun planningDuringAWalkStopsItOnTheWatch() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute(north = 300.0), Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        h.watch.sent.clear()
        h.planned()
        assertEquals(listOf("stop"), h.watch.types())
        assertEquals(Phase.PREVIEW, h.state.phase)
        // A plan from the preview has no walk to stop.
        h.planned()
        assertEquals(listOf("stop"), h.watch.types())
    }

    @Test
    fun rerouteNowAsksTheWatchWhereItIs() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.rerouteNow()
        assertTrue(h.watch.sent.isEmpty())
        h.session.send()
        h.session.rerouteNow()
        assertEquals("locate", h.watch.sent.last()["t"])
    }

    @Test
    fun watchMessagesBeforeSendingAreIgnored() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        h.session.onWatchMessage(WatchMessage.Reroute(1, at(0.0, 0.0), 0))
        assertTrue(h.watch.sent.isEmpty())
        assertEquals(1, h.router.calls.size)
        assertEquals(Phase.PREVIEW, h.state.phase)
    }

    @Test
    fun aPlaceTooFarToWalkSaysSo() = test { scope ->
        val h = Harness(FakeRouter(RouteException(RouteException.Reason.TOO_FAR, "too far")), scope = scope)
        assertTrue(!h.session.plan(start, place))
        assertEquals(Phase.IDLE, h.state.phase)
        assertEquals(Problem.TOO_FAR, h.state.problem)
    }

    @Test
    fun cancellingWhilePlanningDropsTheLateRoute() = test { scope ->
        val router = FakeRouter(Fixtures.lRoute())
        val h = Harness(router, scope = scope)
        val gate = CompletableDeferred<Unit>()
        router.gate = gate
        val plan = async { h.session.plan(start, place) }
        yield()
        assertEquals(Phase.PLANNING, h.state.phase)
        h.session.cancel()
        gate.complete(Unit)
        assertTrue(!plan.await())
        assertEquals(NavState(), h.state)
    }

    /** North 200 m from the origin, then east 200 m: a track with one corner. */
    private val lTrack = Track("Canal walk", listOf(at(0.0, 0.0), at(0.0, 200.0), at(200.0, 200.0)))

    /** A lead-in from [from] to the track's point at [to]. */
    private fun leadIn(from: Pair<Double, Double>, to: Pair<Double, Double>) = WalkRoute(
        listOf(at(from.first, from.second), at(to.first, to.second)),
        listOf(Turn(1, TurnCode.ARRIVE, "")), 100.0, 72.0, Provider.BROUTER,
    )

    private fun near(a: LatLon, b: LatLon) = Fixtures.GRID.toPoint(a).let { p ->
        Fixtures.GRID.toPoint(b).let { q -> Math.hypot(p.x - q.x, p.y - q.y) < 1.0 }
    }

    @Test
    fun aTrackStartsWithALeadInToItsNearestPoint() = test { scope ->
        val h = Harness(FakeRouter(leadIn(-100.0 to 100.0, 0.0 to 100.0)), FakeStreets(ways = emptyList()), scope)
        assertTrue(h.session.planTrack(at(-100.0, 100.0), lTrack))
        h.session.streetsJob?.join()
        assertEquals(Phase.PREVIEW, h.state.phase)
        assertTrue(h.state.isTrack)
        assertEquals("Canal walk", h.state.place!!.name)
        val (_, to, _) = h.router.calls.single()
        assertTrue("lead-in to $to", near(to, at(0.0, 100.0)))
        val route = h.state.route!!
        assertTrue(near(route.points.last(), at(200.0, 200.0)))
        // Left onto the track, right at its corner.
        assertEquals(listOf(TurnCode.LEFT, TurnCode.RIGHT, TurnCode.ARRIVE), route.turns.map { it.code })
        assertEquals(400.0, route.distanceMetres, 2.0)
    }

    @Test
    fun aWalkerOnTheTrackNeedsNoLeadIn() = test { scope ->
        val h = Harness(FakeRouter(), FakeStreets(ways = emptyList()), scope)
        assertTrue(h.session.planTrack(at(3.0, 50.0), lTrack))
        assertTrue(h.router.calls.isEmpty())
        assertTrue(near(h.state.route!!.points.first(), at(0.0, 50.0)))
        assertEquals(null, h.state.route!!.provider)
    }

    @Test
    fun aTrackWhoseLeadInFailsStartsAtTheTrack() = test { scope ->
        val failed = RouteException(RouteException.Reason.NO_ROUTE, "island")
        val h = Harness(FakeRouter(failed), FakeStreets(ways = emptyList()), scope)
        assertTrue(h.session.planTrack(at(-100.0, 100.0), lTrack))
        assertTrue(near(h.state.route!!.points.first(), at(0.0, 100.0)))
    }

    @Test
    fun aBendWithoutAJunctionStopsBeingATurnOnceTheStreetsArrive() = test { scope ->
        // One path along the whole track: its corner offers no choice.
        val path = Way(StreetKind.PATH, listOf(at(0.0, -50.0), at(0.0, 200.0), at(250.0, 200.0)))
        val h = Harness(FakeRouter(), FakeStreets(ways = listOf(path)), scope)
        assertTrue(h.session.planTrack(at(0.0, 0.0), lTrack))
        assertEquals(listOf(TurnCode.RIGHT, TurnCode.ARRIVE), h.state.route!!.turns.map { it.code })
        h.session.streetsJob?.join()
        assertEquals(listOf(TurnCode.ARRIVE), h.state.route!!.turns.map { it.code })
    }

    @Test
    fun acceptsArrivalFromTheTrackBeforeItsTurnsWereRefined() = test { scope ->
        val path = Way(StreetKind.PATH, listOf(at(0.0, -50.0), at(0.0, 200.0), at(250.0, 200.0)))
        val h = Harness(FakeRouter(), FakeStreets(ways = listOf(path)), scope)
        assertTrue(h.session.planTrack(at(0.0, 0.0), lTrack))
        h.session.send()
        val initial = h.lastRouteId() as Int
        h.session.streetsJob?.join()
        assertNotEquals(initial, h.lastRouteId())
        h.session.onWatchMessage(WatchMessage.Arrived(initial))
        assertEquals(Phase.ARRIVED, h.state.phase)
    }

    @Test
    fun aRerouteOnATrackRejoinsItAhead() = test { scope ->
        val h = Harness(FakeRouter(leadIn(40.0 to 100.0, 0.0 to 100.0)), FakeStreets(ways = emptyList()), scope)
        assertTrue(h.session.planTrack(at(0.0, 0.0), lTrack))
        h.session.streetsJob?.join()
        h.session.send()
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(40.0, 100.0), 0))
        val (from, to, heading) = h.router.calls.single()
        assertEquals(at(40.0, 100.0), from)
        assertTrue("rejoined at $to", near(to, at(0.0, 100.0)))
        assertEquals(0, heading)
        val route = h.state.route!!
        assertEquals(1, h.state.reroutes)
        assertTrue(near(route.points.last(), at(200.0, 200.0)))
        assertEquals(listOf(TurnCode.RIGHT, TurnCode.ARRIVE), route.turns.drop(1).map { it.code })
    }

    // A start the walker chose: 1 km east of them, with the way there and the planned route from it.
    private val station = Place("Station", at(1000.0, 10.0), "Stationsplein")

    private fun line(vararg points: Pair<Double, Double>): WalkRoute {
        val line = points.map { at(it.first, it.second) }
        return WalkRoute(line, listOf(Turn(line.size - 1, TurnCode.ARRIVE, "")), 500.0, 400.0, Provider.VALHALLA)
    }

    private val fromStation = line(1000.0 to 0.0, 1000.0 to 200.0, 200.0 to 200.0)
    private val toStation = line(0.0 to 0.0, 1000.0 to 0.0)

    private suspend fun Harness.plannedFromStation(): Harness {
        assertTrue(session.plan(station.position, place, from = station))
        session.streetsJob?.join()
        return this
    }

    private fun routesSent(h: Harness) = h.watch.sent.filter { it["t"] == "route" }

    @Test
    fun aChosenStartIsPlannedFromAndStaysWhenThePlanFails() = test { scope ->
        val failed = RouteException(RouteException.Reason.NO_ROUTE, "island")
        val h = Harness(FakeRouter(fromStation, failed), scope = scope).plannedFromStation()
        assertEquals(Triple(station.position, place.position, null), h.router.calls.single())
        assertEquals(station, h.state.from)
        assertFalse(h.session.plan(station.position, place, TravelMode.CYCLE, from = station))
        assertEquals(Phase.IDLE, h.state.phase)
        assertEquals(station, h.state.from)
        assertEquals(place, h.state.place)
    }

    @Test
    fun theWalkerIsAtTheStartWithin50MetresOfItOrOfItsRoute() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), fromStation), scope = scope).planned()
        // From the phone's position there is no start to be away from.
        assertEquals(null, h.session.metresFromStart(at(500.0, 0.0)))
        h.plannedFromStation()
        assertEquals(0.0, h.session.metresFromStart(at(1000.0, 55.0))!!, 0.0)
        assertEquals(0.0, h.session.metresFromStart(at(1000.0, -45.0))!!, 0.0)
        assertEquals(1000.0, h.session.metresFromStart(at(0.0, 0.0))!!, 1.0)
        // Home is the destination too: being there is not being at the start.
        assertTrue(h.session.metresFromStart(place.position)!! > 800)
    }

    @Test
    fun awayFromTheStartTheWatchGoesThereFirstAndThenGetsThePlannedRoute() = test { scope ->
        val h = Harness(FakeRouter(fromStation, toStation), scope = scope).plannedFromStation()
        assertTrue(h.session.sendFrom(start, viaStart = true))
        h.session.streetsJob?.join()
        assertEquals(Triple(start, fromStation.points.first(), null), h.router.calls.last())
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals("Station", h.state.place?.name)
        assertEquals(toStation, h.state.route)
        assertEquals(place, h.state.next?.place)
        assertEquals("Station", routesSent(h).single()["dest"])

        h.session.onWatchMessage(WatchMessage.Arrived(h.lastRouteId() as Int))
        h.session.streetsJob?.join()
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals(place, h.state.place)
        assertEquals(fromStation, h.state.route)
        assertEquals(null, h.state.next)
        assertEquals(StreetsStatus.READY, h.state.streets)
        val (first, second) = routesSent(h)
        assertEquals("Café De Haven", second["dest"])
        // One grid, so the watch keeps the way walked so far.
        assertEquals(first["lat0"] to first["lon0"], second["lat0"] to second["lon0"])
        assertEquals(1, h.watch.opened)

        h.session.onWatchMessage(WatchMessage.Arrived(second["id"] as Int))
        assertEquals(Phase.ARRIVED, h.state.phase)
        // The start is no arrival of its own in History.
        assertEquals(
            listOf("sent ${first["id"]} Station", "sent ${second["id"]} Café De Haven", "arrived ${second["id"]}"),
            h.history.calls,
        )
    }

    @Test
    fun aSecondArrivalAtTheStartIsNotTheDestinations() = test { scope ->
        val h = Harness(FakeRouter(fromStation, toStation), scope = scope).plannedFromStation()
        h.session.sendFrom(start, viaStart = true)
        val toStart = h.lastRouteId() as Int
        h.session.onWatchMessage(WatchMessage.Arrived(toStart))
        h.session.onWatchMessage(WatchMessage.Arrived(toStart))
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals(place, h.state.place)
    }

    @Test
    fun aRerouteOnTheWayLeadsToTheStartAndALateAnswerLeavesThePlannedRoute() = test { scope ->
        val again = line(300.0 to 80.0, 1000.0 to 0.0)
        val h = Harness(FakeRouter(fromStation, toStation, again, again), scope = scope).plannedFromStation()
        h.session.sendFrom(start, viaStart = true)
        h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(300.0, 80.0), 90))
        assertEquals(fromStation.points.first(), h.router.calls.last().second)
        assertEquals(again, h.state.route)
        assertEquals(place, h.state.next?.place)

        // The walker reaches the start while the server still looks for another way to it.
        val gate = CompletableDeferred<Unit>()
        h.router.gate = gate
        val late = async { h.session.onWatchMessage(WatchMessage.Reroute(h.lastRouteId() as Int, at(900.0, 80.0), 90)) }
        yield()
        h.session.startNext()
        gate.complete(Unit)
        late.await()
        assertEquals(fromStation, h.state.route)
        assertEquals(place, h.state.place)
        assertEquals("Café De Haven", routesSent(h).last()["dest"])
    }

    @Test
    fun awayFromTheStartTheWalkerMayGoStraightToTheDestination() = test { scope ->
        val h = Harness(FakeRouter(fromStation, Fixtures.lRoute()), scope = scope).plannedFromStation()
        assertTrue(h.session.sendFrom(start, viaStart = false))
        assertEquals(Triple(start, place.position, null), h.router.calls.last())
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals(place, h.state.place)
        assertEquals(null, h.state.next)
        assertEquals("Café De Haven", routesSent(h).single()["dest"])
    }

    @Test
    fun thePlanStaysWhenThereIsNoWayFromHere() = test { scope ->
        val failed = RouteException(RouteException.Reason.NETWORK, "offline")
        val far = line(60_000.0 to 0.0, 1000.0 to 0.0)
        val h = Harness(FakeRouter(fromStation, failed, far), scope = scope).plannedFromStation()
        assertFalse(h.session.sendFrom(start, viaStart = true))
        assertEquals(Phase.PREVIEW, h.state.phase)
        assertEquals(Problem.NO_NETWORK, h.state.problem)
        assertEquals(fromStation, h.state.route)
        assertFalse(h.session.sendFrom(at(60_000.0, 0.0), viaStart = true))
        assertEquals(Problem.TOO_FAR, h.state.problem)
        assertTrue(h.watch.sent.isEmpty())
        // The walker got there meanwhile: the plan can still go.
        h.session.send()
        assertEquals(fromStation, h.state.route)
        assertEquals(null, h.state.problem)
    }

    @Test
    fun aPlanChangedWhileTheWayFromHereIsSoughtIsNotSent() = test { scope ->
        val h = Harness(FakeRouter(fromStation, toStation), scope = scope).plannedFromStation()
        val gate = CompletableDeferred<Unit>()
        h.router.gate = gate
        val sending = async { h.session.sendFrom(start, viaStart = true) }
        yield()
        h.session.cancel()
        gate.complete(Unit)
        assertFalse(sending.await())
        assertEquals(NavState(), h.state)
        assertTrue(h.watch.sent.isEmpty())
    }

    @Test
    fun withoutAPositionTheDestinationStaysForAStart() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.preparing(place, null, TravelMode.CYCLE)
        assertEquals(Phase.PLANNING, h.state.phase)
        h.session.noStart(place, TravelMode.CYCLE)
        assertEquals(NavState(Phase.IDLE, place, mode = TravelMode.CYCLE), h.state)
    }

    @Test
    fun aFreeRideFromThePhoneAsksTheWatchAndOpensTheApp() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.startFree(TravelMode.CYCLE)
        assertEquals(Phase.FREE, h.state.phase)
        assertEquals(TravelMode.CYCLE, h.state.mode)
        assertEquals(listOf(mapOf("t" to "free", "ride" to 1, "fid" to 100)), h.watch.sent)
        assertEquals(1, h.watch.opened)
        // No hello within the wait: the watch asks once more.
        h.reopen.complete(Unit)
        h.session.reopenJob?.join()
        assertEquals(2, h.watch.opened)
    }

    @Test
    fun aFreeWalkOutsideCycleModeIsAWalk() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.startFree(TravelMode.TRANSIT)
        assertEquals(TravelMode.WALK, h.state.mode)
        assertEquals(mapOf("t" to "free", "ride" to 0, "fid" to 100), h.watch.sent.single())
    }

    @Test
    fun eachHelloAsksForTheFreeRideUntilTheWatchAsksHere() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.startFree(TravelMode.CYCLE)
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        assertEquals(listOf("free", "free"), h.watch.types())
        h.session.onWatchMessage(WatchMessage.Here(start, 90, walking = false))
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        assertEquals(listOf("free", "free"), h.watch.types())
    }

    @Test
    fun aFreeRideEndsOnThePhoneWhenItEndsOnTheWatch() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.startFree(TravelMode.CYCLE)
        h.session.onWatchMessage(WatchMessage.Stop())
        assertEquals(Phase.IDLE, h.state.phase)
    }

    @Test
    fun stopOnThePhoneStopsAFreeRideOnTheWatch() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.startFree(TravelMode.WALK)
        val id = h.watch.sent.single()["fid"]
        h.session.stop()
        assertEquals(Phase.IDLE, h.state.phase)
        assertEquals(mapOf("t" to "stop", "end" to 1, "fid" to id), h.watch.sent.last())
        // Not delivered yet: once more with the next hello, and only once.
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1))
        assertEquals(listOf("free", "stop", "stop"), h.watch.types())
    }

    @Test
    fun theWatchAsksHereAndGetsTheStreetAndTheLandmarks() = test { scope ->
        val museum = Poi("Museum", PoiKind.MUSEUM, at(40.0, 0.0))
        val asked = ArrayList<Triple<LatLon, Int?, Boolean>>()
        val explorer = Explorer { position, heading, walking ->
            asked.add(Triple(position, heading, walking))
            Here("Overtoom", "De Baarsjes", listOf(museum))
        }
        // In any phase: a free ride may have started on the watch alone.
        val h = Harness(FakeRouter(), scope = scope, explorer = explorer)
        h.session.onWatchMessage(WatchMessage.Here(start, 270, walking = false))
        h.session.hereJob?.join()
        assertEquals(listOf(Triple(start, 270, false)), asked)
        val answer = h.watch.sent.single()
        assertEquals("here", answer["t"])
        assertEquals("Overtoom", answer["st"])
        assertEquals("De Baarsjes", answer["ar"])
        assertEquals(listOf(listOf("Museum", museum.at.lat, museum.at.lon)), answer["lm"])
        // The log tells what was answered, never where.
        assertTrue(h.logged.contains("here: answered, a street, an area, 1 landmarks"))
    }

    @Test
    fun onlyTheLatestHereWaitsWhileOneIsAnswered() = test { scope ->
        val gate = CompletableDeferred<Unit>()
        val asked = ArrayList<Int?>()
        val explorer = Explorer { _, heading, _ ->
            asked.add(heading)
            gate.await()
            Here(null, null, emptyList())
        }
        val h = Harness(FakeRouter(), scope = scope, explorer = explorer)
        h.session.onWatchMessage(WatchMessage.Here(start, 1, walking = true))
        yield()
        h.session.onWatchMessage(WatchMessage.Here(start, 2, walking = true))
        h.session.onWatchMessage(WatchMessage.Here(start, 3, walking = true))
        gate.complete(Unit)
        h.session.hereJob?.join()
        assertEquals(listOf(1, 3), asked)
        assertEquals(listOf("here", "here"), h.watch.types())
    }

    @Test
    fun failedTilesAnswerNothingAndLogNoTile() = test { scope ->
        val explorer = Explorer { _, _, _ -> throw StreetsException("tile 14/8413/5384 failed") }
        val h = Harness(FakeRouter(), scope = scope, explorer = explorer)
        h.session.onWatchMessage(WatchMessage.Here(start, null, walking = true))
        h.session.hereJob?.join()
        assertTrue(h.watch.sent.isEmpty())
        assertEquals(listOf("here: no answer, the map tiles failed"), h.logged)
    }
    @Test
    fun ignoresArrivalFromAnotherTrip() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute()), scope = scope).planned()
        h.session.send()
        val id = h.lastRouteId() as Int
        h.session.onWatchMessage(WatchMessage.Arrived(id - 1))
        assertEquals(Phase.NAVIGATING, h.state.phase)
        assertEquals(id, h.lastRouteId())
    }

    @Test
    fun ignoresRerouteFromAnotherTrip() = test { scope ->
        val h = Harness(FakeRouter(Fixtures.lRoute(), Fixtures.lRoute(north = 180.0, east = 190.0)), scope = scope).planned()
        h.session.send()
        val id = h.lastRouteId() as Int
        h.session.onWatchMessage(WatchMessage.Reroute(id - 1, at(30.0, 100.0), 85))
        assertEquals(id, h.lastRouteId())
        assertEquals(0, h.state.reroutes)
    }

    @Test
    fun savesAnOldSummaryWithoutEndingTheCurrentFreeRide() = test { scope ->
        val h = Harness(FakeRouter(), scope = scope)
        h.session.startFree(TravelMode.CYCLE)
        h.session.onWatchMessage(WatchMessage.Stop(summary(listOf(99))))
        assertEquals(Phase.FREE, h.state.phase)
        assertEquals(listOf("free", "got"), h.watch.types())
        val old = summary(emptyList()).copy(freeId = 99)
        h.session.onWatchMessage(WatchMessage.Stop(old))
        assertEquals(Phase.FREE, h.state.phase)
        val current = summary(listOf(101)).copy(freeId = 100)
        h.session.onWatchMessage(WatchMessage.Hello(-1, -1, summary = current))
        assertEquals(Phase.IDLE, h.state.phase)
        assertEquals(listOf("free", "got", "got", "got"), h.watch.types())
    }

    @Test
    fun aLateRerouteCannotReplaceANewTripToTheSamePlace() = test { scope ->
        val router = FakeRouter(
            Fixtures.lRoute(),
            Fixtures.lRoute(north = 180.0, east = 190.0),
            Fixtures.lRoute(north = 80.0, east = 290.0),
        )
        val h = Harness(router, scope = scope).planned()
        h.session.send()
        val id = h.lastRouteId() as Int
        val gate = CompletableDeferred<Unit>()
        h.router.gate = gate
        val first = async { h.session.onWatchMessage(WatchMessage.Reroute(id, at(30.0, 100.0), 85)) }
        yield()
        h.session.stop()
        h.router.gate = null
        h.planned()
        h.session.send()
        val newId = h.lastRouteId()
        gate.complete(Unit)
        first.await()
        assertEquals(newId, h.lastRouteId())
        assertEquals(0, h.state.reroutes)
    }
}
