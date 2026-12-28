package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.ModePlans
import io.github.jsnjack.wristnav.nav.ModeTime
import io.github.jsnjack.wristnav.nav.ModeTimes
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPlanner
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The way to one place by every mode: who is asked when, and what a switch of mode reuses. */
class ModePlansTest {
    private val start = at(0.0, 0.0)
    private val goal = at(0.0, 1000.0)
    private val now = TransitOptions()
    private val page = Transitous.sorted(
        Transitous.parse(javaClass.getResource("/routes/transitous-rijks-noorderpark.json")!!.readText()),
        now,
    )

    /** Every request in order: "WALK", "TRANSIT", and "quick CYCLE" for a time alone. */
    private val asked = ArrayList<String>()

    /** A request for one of these waits until its gate opens. */
    private val gates = HashMap<String, CompletableDeferred<Unit>>()
    private val failing = HashSet<String>()
    private var routeTo: LatLon? = null
    private var clock = 0L
    private var servers = listOf(Provider.BROUTER)

    private val router = router("", 1500.0)
    private val quick = router("quick ", 1600.0)

    private fun router(name: String, metres: Double) = object : Router {
        override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
            answer(name + mode)
            val points = listOf(from, routeTo ?: to)
            return WalkRoute(points, WalkRoute.withArrival(points, emptyList()), metres, 900.0, Provider.BROUTER)
        }
    }

    private val transit = object : TransitPlanner {
        override suspend fun plan(from: LatLon, to: LatLon, options: TransitOptions, cursor: String?): TripPage {
            answer("TRANSIT")
            return page
        }

        override suspend fun departures(ride: RideLeg, options: TransitOptions, after: Instant, count: Int): List<RideLeg> = emptyList()
    }

    private suspend fun answer(request: String) {
        asked.add(request)
        gates[request]?.await()
        if (request in failing) throw RouteException(RouteException.Reason.SERVICE_DOWN, "down")
    }

    private fun test(block: suspend CoroutineScope.(ModePlans) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            // A rider of 18 km/h: 5 m/s.
            block(ModePlans(router, transit, quick, scope, { if (it == TravelMode.CYCLE) 5.0 else it.speed }, { clock }, servers = { servers }))
        } finally {
            scope.cancel()
        }
    }

    private suspend fun settle() = repeat(20) { yield() }

    private fun ModePlans.time(mode: TravelMode) = times.value.times[mode]

    @Test
    fun everyModeGetsItsTimeAtOnceWithOneRequestEach() = test { plans ->
        gates["WALK"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.WALK, now)
        assertEquals(goal, plans.times.value.to)
        assertEquals(TravelMode.entries.associateWith { ModeTime.Asking }, plans.times.value.times)
        settle()
        // The others do not wait for the mode on the screen; 1.6 km at the rider's own speed.
        assertEquals(ModeTime.Asking, plans.time(TravelMode.WALK))
        assertEquals(ModeTime.Takes(320.0), plans.time(TravelMode.CYCLE))
        assertEquals(ModeTime.Takes(page.recommended!!.seconds.toDouble()), plans.time(TravelMode.TRANSIT))
        gates.getValue("WALK").complete(Unit)
        val shown = plans.route(start, goal, null, TravelMode.WALK)
        // As the route card times it: 1.5 km at 4.5 km/h.
        assertEquals(ModeTime.Takes(shown.timedFor(TravelMode.WALK).durationSeconds), plans.time(TravelMode.WALK))
        assertEquals(ModeTime.Takes(1200.0), plans.time(TravelMode.WALK))
        assertEquals(listOf("TRANSIT", "WALK", "quick CYCLE"), asked.sorted())
    }

    @Test
    fun publicTransportOnTheScreenGetsBothTimesFromTheQuickServers() = test { plans ->
        plans.begin(start, goal, TravelMode.TRANSIT, now)
        settle()
        assertEquals(listOf("TRANSIT", "quick CYCLE", "quick WALK"), asked.sorted())
    }

    @Test
    fun aSwitchAsksForTheRouteAndItsTimeReplacesTheEstimate() = test { plans ->
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        asked.clear()
        gates["CYCLE"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.CYCLE, now)
        settle()
        assertEquals(ModeTime.Takes(320.0), plans.time(TravelMode.CYCLE))
        gates.getValue("CYCLE").complete(Unit)
        plans.route(start, goal, null, TravelMode.CYCLE)
        assertEquals(ModeTime.Takes(300.0), plans.time(TravelMode.CYCLE))
        assertEquals(listOf("CYCLE"), asked)
    }

    @Test
    fun aSwitchBackTakesTheAnswerThatIsThere() = test { plans ->
        plans.begin(start, goal, TravelMode.WALK, now)
        plans.begin(start, goal, TravelMode.CYCLE, now)
        settle()
        asked.clear()
        assertEquals(start, plans.startTo(goal))
        for (mode in listOf(TravelMode.WALK, TravelMode.CYCLE)) {
            plans.begin(start, goal, mode, now)
            plans.route(start, goal, null, mode)
        }
        plans.begin(start, goal, TravelMode.TRANSIT, now)
        assertSame(page, plans.plan(start, goal, now))
        settle()
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun aLateEstimateLeavesTheRoutesTime() = test { plans ->
        gates["quick CYCLE"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        plans.begin(start, goal, TravelMode.CYCLE, now)
        plans.route(start, goal, null, TravelMode.CYCLE)
        gates.getValue("quick CYCLE").complete(Unit)
        settle()
        assertEquals(ModeTime.Takes(300.0), plans.time(TravelMode.CYCLE))
    }

    @Test
    fun anEstimateThatFailsLeavesTheRouteItsTurn() = test { plans ->
        failing.add("quick CYCLE")
        gates["quick CYCLE"] = CompletableDeferred()
        gates["CYCLE"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        plans.begin(start, goal, TravelMode.CYCLE, now)
        gates.getValue("quick CYCLE").complete(Unit)
        settle()
        assertEquals(ModeTime.Asking, plans.time(TravelMode.CYCLE))
        gates.getValue("CYCLE").complete(Unit)
        settle()
        assertEquals(ModeTime.Takes(300.0), plans.time(TravelMode.CYCLE))
    }

    @Test
    fun aSwitchJoinsTheRequestUnderWay() = test { plans ->
        gates["TRANSIT"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        assertEquals(ModeTime.Asking, plans.time(TravelMode.TRANSIT))
        plans.begin(start, goal, TravelMode.TRANSIT, now)
        val trips = async { plans.plan(start, goal, now) }
        settle()
        gates.getValue("TRANSIT").complete(Unit)
        assertSame(page, trips.await())
        assertEquals(1, asked.count { it == "TRANSIT" })
    }

    @Test
    fun forOtherEndsOrServersOrAfterFiveMinutesEverythingIsAskedAgain() = test { plans ->
        val everything = listOf("TRANSIT", "WALK", "quick CYCLE")
        suspend fun asks(from: LatLon = start, to: LatLon = goal): List<String> {
            asked.clear()
            plans.begin(from, to, TravelMode.WALK, now)
            settle()
            return asked.sorted()
        }
        assertEquals(everything, asks())
        assertEquals(emptyList<String>(), asks())
        clock = ModePlans.KEPT_MS + 1
        assertEquals(everything, asks())
        val away = at(ModePlans.SAME_PLACE_METRES + 1, 0.0)
        assertEquals(everything, asks(from = away))
        assertEquals(everything, asks(from = away, to = at(5.0, 1000.0)))
        servers = listOf(Provider.VALHALLA)
        assertEquals(everything, asks(from = away, to = at(5.0, 1000.0)))
    }

    @Test
    fun inTheSamePlaceAfterAMinuteOnlyTripsToShowAreAskedAgain() = test { plans ->
        plans.begin(start, goal, TravelMode.WALK, now)
        plans.begin(start, goal, TravelMode.CYCLE, now)
        settle()
        asked.clear()
        clock = ModePlans.FRESH_MS + 1
        // The walker may be elsewhere by now, so the phone's position is asked for, and is a few metres off.
        assertNull(plans.startTo(goal))
        val here = at(20.0, 0.0)
        for (mode in listOf(TravelMode.WALK, TravelMode.CYCLE)) {
            assertEquals(start, plans.begin(here, goal, mode, now))
            plans.route(start, goal, null, mode)
        }
        settle()
        assertEquals(emptyList<String>(), asked)
        assertEquals(start, plans.startTo(goal))
        // Trips leave. The old ones' time stays until the new ones are there.
        gates["TRANSIT"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.TRANSIT, now)
        settle()
        assertEquals(ModeTime.Takes(page.recommended!!.seconds.toDouble()), plans.time(TravelMode.TRANSIT))
        gates.getValue("TRANSIT").complete(Unit)
        plans.plan(start, goal, now)
        assertEquals(listOf("TRANSIT"), asked)
    }

    @Test
    fun theSameDestinationAgainTakesWhatWasAnswered() = test { plans ->
        gates["quick CYCLE"] = CompletableDeferred()
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        val times = plans.times.value.times
        plans.clear()
        assertEquals(ModeTimes(), plans.times.value)
        asked.clear()
        gates.clear()
        assertEquals(start, plans.begin(at(3.0, 4.0), goal, TravelMode.WALK, now))
        assertEquals(times, plans.times.value.times)
        plans.route(start, goal, null, TravelMode.WALK)
        settle()
        // Only what had no answer yet.
        assertEquals(listOf("quick CYCLE"), asked)
        assertEquals(ModeTime.Takes(320.0), plans.time(TravelMode.CYCLE))
    }

    @Test
    fun aChosenStartIsKeptToTheMetre() = test { plans ->
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        asked.clear()
        // Across the canal from the phone, perhaps.
        val chosen = at(10.0, 0.0)
        assertEquals(chosen, plans.begin(chosen, goal, TravelMode.WALK, now, exact = true))
        settle()
        assertEquals(listOf("TRANSIT", "WALK", "quick CYCLE"), asked.sorted())
    }

    @Test
    fun otherOptionsAskForTripsOnly() = test { plans ->
        plans.begin(start, goal, TravelMode.TRANSIT, now)
        settle()
        asked.clear()
        plans.begin(start, goal, TravelMode.TRANSIT, now.copy(wheelchair = true))
        // The old options' time is not these ones'.
        assertEquals(ModeTime.Asking, plans.time(TravelMode.TRANSIT))
        settle()
        assertEquals(listOf("TRANSIT"), asked)
    }

    @Test
    fun aModeThatFailedHasNoTimeAndIsAskedAgain() = test { plans ->
        failing.add("WALK")
        plans.begin(start, goal, TravelMode.WALK, now)
        val failure = runCatching { plans.route(start, goal, null, TravelMode.WALK) }.exceptionOrNull()
        settle()
        assertEquals(RouteException.Reason.SERVICE_DOWN, (failure as RouteException).reason)
        assertEquals(ModeTime.Unknown, plans.time(TravelMode.WALK))
        // The others still get theirs.
        assertEquals(ModeTime.Takes(320.0), plans.time(TravelMode.CYCLE))
        failing.clear()
        plans.begin(start, goal, TravelMode.WALK, now)
        plans.route(start, goal, null, TravelMode.WALK)
        assertEquals(ModeTime.Takes(1200.0), plans.time(TravelMode.WALK))
    }

    @Test
    fun aWayTooFarForTheWatchHasNoTimeAndOnlyTheChosenOneIsAsked() = test { plans ->
        val utrecht = at(20_000.0, -33_000.0)
        plans.begin(start, utrecht, TravelMode.TRANSIT, now)
        settle()
        assertEquals(listOf("TRANSIT"), asked)
        assertEquals(ModeTime.Unknown, plans.time(TravelMode.WALK))
        assertEquals(ModeTime.Unknown, plans.time(TravelMode.CYCLE))
        // Chosen, it is asked for, so the walker reads why.
        plans.begin(start, utrecht, TravelMode.WALK, now)
        plans.route(start, utrecht, null, TravelMode.WALK)
        assertEquals(ModeTime.Unknown, plans.time(TravelMode.WALK))
        // A near place can have a way that leaves the grid.
        routeTo = utrecht
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        assertEquals(ModeTime.Unknown, plans.time(TravelMode.CYCLE))
    }

    @Test
    fun reroutesAndOtherWaysPassThrough() = test { plans ->
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        asked.clear()
        plans.route(start, goal, 90, TravelMode.WALK)
        plans.route(at(50.0, 0.0), goal, null, TravelMode.WALK)
        plans.plan(start, goal, now, "later")
        assertEquals(listOf("WALK", "WALK", "TRANSIT"), asked)
    }

    @Test
    fun whatWasDroppedSaysNothingAboutTheNextPlan() = test { plans ->
        val gate = CompletableDeferred<Unit>()
        for (request in listOf("WALK", "TRANSIT", "quick CYCLE")) gates[request] = gate
        plans.begin(start, goal, TravelMode.WALK, now)
        settle()
        plans.clear()
        gate.complete(Unit)
        settle()
        assertEquals(ModeTimes(), plans.times.value)
        assertNull(plans.startTo(goal))
    }

    @Test
    fun aTripsTimeIsTheOneThatRides() {
        val walk = page.trips.first { !it.walkOnly }.let { it.copy(legs = it.legs.take(1)) }
        assertTrue(walk.walkOnly)
        assertNull(ModePlans.seconds(TripPage(listOf(walk)), now))
        val ride = page.trips.first { !it.walkOnly }
        assertEquals(ride.seconds.toDouble(), ModePlans.seconds(TripPage(listOf(walk, ride)), now)!!, 0.0)
        val cancelled = ride.copy(legs = ride.legs.map { if (it is RideLeg) it.copy(cancelled = true) else it })
        assertNull(ModePlans.seconds(TripPage(listOf(cancelled)), now))
    }
}
