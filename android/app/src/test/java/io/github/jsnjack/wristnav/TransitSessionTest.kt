package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.NavigationSession
import io.github.jsnjack.wristnav.nav.Phase
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.nav.Problem
import io.github.jsnjack.wristnav.nav.StreetsStatus
import io.github.jsnjack.wristnav.nav.WatchChannel
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.route.Router
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.StreetData
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.StreetSource
import io.github.jsnjack.wristnav.streets.Way
import io.github.jsnjack.wristnav.transit.LivePlatforms
import io.github.jsnjack.wristnav.transit.OpenOv
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPlanner
import io.github.jsnjack.wristnav.transit.TransitPreference
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TripPage
import io.github.jsnjack.wristnav.transit.WayBack
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.WatchMessage
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Public transport in the session: the trips, choosing one, sending it, and rerouting by public transport. */
class TransitSessionTest {
    private val rijksmuseum = LatLon(52.3600, 4.8852)
    private val noorderpark = Place("Noorderpark", LatLon(52.3893, 4.9255))

    private fun page(name: String) = Transitous.parse(javaClass.getResource("/routes/$name")!!.readText())

    /** Answers with the given pages or throws the given RouteExceptions, in order, and records the requests. */
    private class FakePlanner(vararg answers: Any) : TransitPlanner {
        val answers = ArrayDeque(answers.toList())
        val requests = ArrayList<Triple<LatLon, TransitOptions, String?>>()

        /** Each request for departures: the ride's line and from when. */
        val asked = ArrayList<Pair<String, Instant>>()
        var departures: (RideLeg) -> List<RideLeg> = { listOf(it) }

        val counts = ArrayList<Int>()
        var wayBack: WayBack? = null

        override suspend fun departures(ride: RideLeg, options: TransitOptions, after: Instant, count: Int): List<RideLeg> {
            asked.add(ride.line to after)
            counts.add(count)
            return departures(ride)
        }

        override suspend fun wayBack(ride: RideLeg, options: TransitOptions): WayBack? = wayBack

        override suspend fun plan(from: LatLon, to: LatLon, options: TransitOptions, cursor: String?): TripPage {
            requests.add(Triple(from, options, cursor))
            return when (val next = answers.removeFirst()) {
                is RouteException -> throw next
                else -> next as TripPage
            }
        }
    }

    /** Records the lines it was asked for. */
    private class FakeStreets : StreetSource {
        val lines = ArrayList<List<List<LatLon>>>()

        override suspend fun fetch(line: List<LatLon>, radiusMetres: Int): StreetData = fetchAll(listOf(line), radiusMetres)

        override suspend fun fetchAll(lines: List<List<LatLon>>, radiusMetres: Int): StreetData {
            this.lines.add(lines)
            return StreetData(listOf(Way(StreetKind.MINOR, lines.first().take(2))))
        }
    }

    private class Watch : WatchChannel {
        val sent = ArrayList<Map<String, Any>>()

        override fun send(message: Map<String, Any>, onDropped: () -> Unit, onDelivered: () -> Unit) {
            sent.add(message)
        }

        override fun openApp() {}
    }

    private val noRouter = object : Router {
        override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute =
            throw AssertionError("public transport needs no router")
    }

    private fun test(block: suspend CoroutineScope.(CoroutineScope) -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            block(scope)
        } finally {
            scope.cancel()
        }
    }

    private fun session(
        scope: CoroutineScope,
        planner: FakePlanner,
        streets: FakeStreets = FakeStreets(),
        watch: Watch = Watch(),
        router: Router = noRouter,
        platforms: LivePlatforms? = null,
        log: (String) -> Unit = {},
    ): NavigationSession {
        var id = 100
        return NavigationSession(router, streets, watch, scope, { id++ }, log = log, transit = planner, platforms = platforms)
    }

    @Test
    fun theTripsAreListedThenOneIsShownAndSent() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val streets = FakeStreets()
        val watch = Watch()
        val session = session(scope, FakePlanner(metro), streets, watch)
        val options = TransitOptions(preference = TransitPreference.FEWER_TRANSFERS)
        assertTrue(session.planTrips(rijksmuseum, noorderpark, options))
        assertEquals(Phase.TRIPS, session.state.value.phase)
        assertEquals(TravelMode.TRANSIT, session.state.value.mode)
        assertEquals(4, session.state.value.trips!!.trips.size)
        assertNull(session.state.value.route)

        val trip = metro.trips.first()
        assertTrue(session.chooseTrip(trip))
        session.streetsJob?.join()
        val state = session.state.value
        assertEquals(Phase.PREVIEW, state.phase)
        assertEquals(trip, state.trip)
        assertEquals(1, state.route!!.rides.size)
        assertEquals(StreetsStatus.READY, state.streets)
        // Streets along the two walks only, not along the metro.
        assertEquals(2, streets.lines.single().size)

        session.send()
        val route = watch.sent.first { it["t"] == "route" }
        assertEquals(1, (route["legs"] as List<*>).size)
        assertTrue((route["turns"] as List<*>).any { (it as List<*>)[1] == TurnCode.BOARD.code })
        // The watch guides the walking parts as a walk.
        assertEquals(0, (route["cfg"] as List<*>)[4])
    }

    @Test
    fun theWatchGetsTheDeparturesWithTheTripAndWhenItAsks() = test { scope ->
        // The fixture is from before the app read trip ids.
        val answer = page("transitous-rijks-noorderpark.json")
        val metro = answer.copy(trips = answer.trips.map { trip ->
            trip.copy(legs = trip.legs.map { if (it is RideLeg) it.copy(tripId = "${it.line} ${it.start}") else it })
        })
        val planner = FakePlanner(metro)
        val watch = Watch()
        val session = session(scope, planner, watch = watch)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions())
        // Two rides: tram 1, then metro 52.
        val trip = metro.trips.first { it.rides.size == 2 }
        session.chooseTrip(trip)
        // Nothing to ask before the trip goes to the watch.
        assertTrue(planner.asked.isEmpty())
        session.send()
        session.departuresJob!!.join()
        assertEquals(trip.rides.map { it.line to it.start.minusSeconds(600) }, planner.asked)
        fun sent() = watch.sent.filter { it["t"] == "deps" }
        val id = watch.sent.first { it["t"] == "route" }["id"] as Int
        assertEquals(listOf(id to 0, id to 1), sent().map { it["id"] to it["ride"] })

        // At the stop the watch asks again; a failure sends nothing and the next request works.
        val from = trip.start.plusSeconds(60)
        planner.departures = { throw RouteException(RouteException.Reason.NETWORK, "offline") }
        session.onWatchMessage(WatchMessage.Departures(id, 1, from))
        assertEquals(2, sent().size)
        planner.departures = { listOf(it, it.copy(tripId = "next", start = it.start.plusSeconds(300), end = it.end.plusSeconds(300))) }
        session.onWatchMessage(WatchMessage.Departures(id, 1, from))
        assertEquals(trip.rides[1].line to from, planner.asked.last())
        assertEquals(2, (sent().last()["list"] as List<*>).size)
        assertEquals(listOf(20, 20, 8, 8), planner.counts)

        // A request for another route or a ride that is not there is ignored.
        val count = planner.asked.size
        session.onWatchMessage(WatchMessage.Departures(id + 1, 0, from))
        session.onWatchMessage(WatchMessage.Departures(id, 2, from))
        assertEquals(count, planner.asked.size)

        // The hello of a watch app that started again gets what the phone has.
        val before = sent().size
        session.onWatchMessage(WatchMessage.Hello(id, -1))
        assertEquals(listOf(0, 1), sent().drop(before).map { it["ride"] })
        assertEquals(count, planner.asked.size)
    }

    /** A metro every five minutes with the planner's own trip id each. */
    private fun every5(ride: RideLeg, minutes: IntRange) = minutes.step(5).map {
        ride.copy(tripId = "metro $it", start = ride.start.plusSeconds(it * 60L), end = ride.end.plusSeconds(it * 60L))
    }

    @Test
    fun theWatchGetsTheTrainsBeforeTheWalkersAndEveryLaterOne() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val trip = metro.trips.first().let { trip -> trip.copy(legs = trip.legs.map { if (it is RideLeg) it.copy(tripId = "metro 0") else it }) }
        val planner = FakePlanner(TripPage(listOf(trip)))
        planner.departures = { every5(it, -10..85) }
        planner.wayBack = WayBack("Noord", every5(trip.rides.single(), 10..20))
        val watch = Watch()
        val session = session(scope, planner, watch = watch)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions())
        session.chooseTrip(trip)
        session.send()
        session.departuresJob!!.join()
        val leaves = trip.rides.single().start.epochSecond.toInt()
        fun minutes(message: Map<String, Any>) = (message["list"] as List<*>).map { ((it as List<*>)[6] as Int - leaves) / 60 }
        val sent = watch.sent.filter { it["t"] == "deps" }
        // Twenty in messages of eight, the next ones first, each saying which times it covers.
        assertEquals(listOf(8, 8, 4), sent.map { minutes(it).size })
        assertEquals((-10..85 step 5).toList(), sent.flatMap(::minutes))
        assertEquals(listOf(leaves - 600, leaves + 25 * 60), listOf(sent.first()["from"], sent.first()["to"]))

        // For a walker who misses the stop: where to get off, and what goes back.
        val miss = watch.sent.single { it["t"] == "miss" }
        assertEquals(listOf(0, "Noord"), listOf(miss["ride"], miss["stop"]))
        assertEquals(3, (miss["list"] as List<*>).size)

        // The metro in 10 minutes is cancelled: the update covers its time, so it goes; the later ones stay.
        val id = watch.sent.first { it["t"] == "route" }["id"] as Int
        val from = trip.rides.single().start
        planner.departures = { every5(it, 0..35).filter { ride -> ride.tripId != "metro 10" } }
        session.onWatchMessage(WatchMessage.Departures(id, 0, from))
        val update = watch.sent.last()
        assertEquals(listOf(0, 5, 15, 20, 25, 30, 35), minutes(update))
        assertEquals(listOf(leaves, leaves + 35 * 60), listOf(update["from"], update["to"]))
        val before = watch.sent.size
        session.onWatchMessage(WatchMessage.Hello(id, -1))
        val held = watch.sent.drop(before).filter { it["t"] == "deps" }.flatMap(::minutes)
        assertEquals((-10..85 step 5).filter { it != 10 }, held)

        // The end of the list on the watch asks for more.
        planner.departures = { every5(it, 90..100) }
        session.onWatchMessage(WatchMessage.Departures(id, 0, from.plusSeconds(86 * 60), more = true))
        assertEquals(20, planner.counts.last())
        assertEquals(listOf(90, 95, 100), minutes(watch.sent.last()))
    }

    @Test
    fun theLogTellsWhatWasOfferedAndHowLateTheVehicleWas() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val trip = metro.trips.first().let { trip -> trip.copy(legs = trip.legs.map { if (it is RideLeg) it.copy(tripId = "metro 0", realTime = false) else it }) }
        val planner = FakePlanner(TripPage(listOf(trip)))
        planner.departures = { every5(it, 0..35) }
        val watch = Watch()
        val lines = ArrayList<String>()
        val session = session(scope, planner, watch = watch, log = lines::add)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions())
        session.chooseTrip(trip)
        session.send()
        session.departuresJob!!.join()
        val id = watch.sent.first { it["t"] == "route" }["id"] as Int
        val leaves = trip.rides.single().start.epochSecond
        session.onWatchMessage(WatchMessage.AtStop(id, 0, Protocol.key("metro 0"), -1, leaves + 130))
        session.onWatchMessage(WatchMessage.AtStop(id, 0, 12345, -1, leaves))
        val log = lines.joinToString("\n")
        assertTrue(log, "plan: trip 1 of 1: " in log && "plan: chose trip 1, " in log)
        assertTrue(log, Regex("departures: 8 for ride 1, 0 live, in .* s: \\d\\d:\\d\\d:00 timetable, ").containsMatchIn(log))
        assertTrue(log, Regex("ride 1: got on, 130 s after the expected [0-9:]+, timetable").containsMatchIn(log))
        assertTrue(log, "ride 1: got on, no expected time, a vehicle the phone does not know" in log)
        assertFalse(log, "Noord" in log)
    }

    @Test
    fun trainsOfOneMinuteGoToTheWatchInOneMessage() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val trip = metro.trips.first().let { trip -> trip.copy(legs = trip.legs.map { if (it is RideLeg) it.copy(tripId = "metro 0") else it }) }
        val planner = FakePlanner(TripPage(listOf(trip)))
        // The eighth and the ninth leave together.
        planner.departures = { every5(it, 0..35) + every5(it, 35..50).map { ride -> ride.copy(tripId = "other ${ride.tripId}", line = "50") } }
        val watch = Watch()
        val session = session(scope, planner, watch = watch)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions())
        session.chooseTrip(trip)
        session.send()
        session.departuresJob!!.join()
        val sent = watch.sent.filter { it["t"] == "deps" }
        assertEquals(listOf(7, 5), sent.map { (it["list"] as List<*>).size })
        assertTrue((sent[0]["to"] as Int) < (sent[1]["from"] as Int))
    }

    @Test
    fun otherWaysOnTheWatchListTheTripsFromThereAndTheChosenOneReplacesTheRoute() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val planner = FakePlanner(metro, metro, RouteException(RouteException.Reason.NETWORK, "offline"))
        val watch = Watch()
        val session = session(scope, planner, watch = watch)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions(time = Instant.EPOCH))
        val trip = metro.trips.first()
        session.chooseTrip(trip)
        session.send()
        fun routes() = watch.sent.filter { it["t"] == "route" }
        val id = routes().single()["id"] as Int

        // Underground the watch has no position: the trips start at the ride's stop, now.
        session.onWatchMessage(WatchMessage.Options(id, null, 0, off = false))
        assertEquals(trip.rides[0].from.position to null, planner.requests.last().let { it.first to it.second.time })
        val offer = watch.sent.last()
        assertEquals(listOf("opts", id), listOf(offer["t"], offer["id"]))
        val list = offer["list"] as List<*>
        assertEquals(4, list.size)
        val arrivals = list.map { (it as List<*>)[1] as Int }
        assertEquals(arrivals.sorted(), arrivals)
        assertTrue(list.any { (it as List<*>)[2] == "1 > 52" })

        // One that is not there, or for another route, changes nothing.
        session.onWatchMessage(WatchMessage.Take(id, 4))
        session.onWatchMessage(WatchMessage.Take(id + 50, 0))
        assertEquals(1, routes().size)
        session.onWatchMessage(WatchMessage.Take(id, 1))
        assertEquals(2, routes().size)
        assertTrue(routes().last()["id"] != id)
        assertEquals(arrivals[1], session.state.value.trip!!.end.epochSecond.toInt())
        assertEquals(1, session.state.value.reroutes)

        // Without the planner the watch hears that there is nothing.
        val here = LatLon(52.37, 4.9)
        session.onWatchMessage(WatchMessage.Options(routes().last()["id"] as Int, here, 0, off = true))
        assertEquals(here, planner.requests.last().first)
        assertEquals(emptyList<Any>(), watch.sent.last()["list"])
    }

    @Test
    fun aChangedPlatformGoesToTheWatchAsSoonAsItIsKnown() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val trip = metro.trips.first().let { trip -> trip.copy(legs = trip.legs.map { if (it is RideLeg) it.copy(tripId = "planned") else it }) }
        val planner = FakePlanner(TripPage(listOf(trip)))
        // The planner keeps to the planned platform; the feed has another (LivePlatformsTest).
        planner.departures = { listOf(it.copy(kind = TransitKind.TRAIN, tripId = "20261229_17:40_nl-OpenOV_399192190", from = it.from.copy(id = "nl-OpenOV_2992208", platform = "1"))) }
        val watch = Watch()
        val feed = OpenOv.parse(javaClass.getResource("/routes/openov-trains.pb")!!.readBytes())
        var reads = 0
        val platforms = LivePlatforms({ reads++; feed }, { 0 }, { trip.rides.first().start.minusSeconds(600) })
        val session = session(scope, planner, watch = watch, platforms = platforms)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions())
        session.chooseTrip(trip)
        session.send()
        session.departuresJob!!.join()
        yield()
        fun told() = watch.sent.filter { it["t"] == "deps" && it["ride"] == 0 }.map { ((it["list"] as List<*>).single() as List<*>)[5] }
        assertEquals(listOf("1", "2"), told())
        // The next answer of the planner does not take it back.
        val id = watch.sent.last { it["t"] == "route" }["id"] as Int
        session.onWatchMessage(WatchMessage.Departures(id, 0, trip.rides.first().start.minusSeconds(60)))
        yield()
        assertEquals(listOf("1", "2", "2"), told())
        assertEquals(1, reads)
    }

    @Test
    fun backFromATripShowsTheTripsAgain() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val session = session(scope, FakePlanner(metro))
        session.planTrips(rijksmuseum, noorderpark, TransitOptions())
        session.chooseTrip(metro.trips[1])
        session.backToTrips()
        assertEquals(Phase.TRIPS, session.state.value.phase)
        assertEquals(metro, session.state.value.trips)
        assertNull(session.state.value.trip)
        assertTrue(session.chooseTrip(metro.trips[2]))
        assertEquals(metro.trips[2], session.state.value.trip)
    }

    @Test
    fun laterTripsComeAfterTheListedOnesWithTheSameOptions() = test { scope ->
        val found = page("transitous-rijks-noorderpark.json")
        val metro = found.copy(recommended = found.trips[1])
        val walk = page("transitous-dam-centraal.json")
        val later = TripPage(metro.trips.take(1) + walk.trips, later = "LATER|2", recommended = walk.trips[1])
        val planner = FakePlanner(metro, later)
        val session = session(scope, planner)
        val options = TransitOptions(wheelchair = true)
        session.planTrips(rijksmuseum, noorderpark, options)
        session.moreTrips(later = true)
        val trips = session.state.value.trips!!
        // The trip listed already and the walk are left out.
        assertEquals(metro.trips + walk.trips.drop(1), trips.trips)
        assertEquals("LATER|2", trips.later)
        // More trips do not move the recommendation.
        assertEquals(metro.trips[1], trips.recommended)
        assertEquals(options, planner.requests[1].second)
        assertEquals(metro.later, planner.requests[1].third)
        assertFalse(session.state.value.loadingMore)
    }

    @Test
    fun noTripIsAProblemToShow() = test { scope ->
        val session = session(scope, FakePlanner(RouteException(RouteException.Reason.NETWORK, "offline")))
        assertFalse(session.planTrips(rijksmuseum, noorderpark, TransitOptions()))
        assertEquals(Phase.IDLE, session.state.value.phase)
        assertEquals(Problem.NO_NETWORK, session.state.value.problem)
    }

    @Test
    fun aRerouteTakesTheTripThatArrivesFirstFromWhereTheWalkerIs() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val again = page("transitous-rijks-noorderpark.json")
        val planner = FakePlanner(metro, again)
        val watch = Watch()
        val session = session(scope, planner, watch = watch)
        val leaveAt = TransitOptions(time = metro.trips[0].start, arriveBy = true)
        session.planTrips(rijksmuseum, noorderpark, leaveAt)
        session.chooseTrip(metro.trips[3])
        session.send()
        val first = watch.sent.last { it["t"] == "route" }["id"] as Int
        val here = LatLon(52.3610, 4.8860)
        session.onWatchMessage(WatchMessage.Reroute(first, here, 90))
        val earliest = again.trips.minBy { it.end }
        assertEquals(earliest, session.state.value.trip)
        assertEquals(1, session.state.value.reroutes)
        // From the walker, leaving now.
        assertEquals(here, planner.requests[1].first)
        assertNull(planner.requests[1].second.time)
        assertFalse(planner.requests[1].second.arriveBy)
        assertTrue(watch.sent.last { it["t"] == "route" }["id"] != first)
    }

    @Test
    fun awayFromATripsStartTheWatchWalksThereAndThenGetsTheTrip() = test { scope ->
        val metro = page("transitous-rijks-noorderpark.json")
        val watch = Watch()
        val modes = ArrayList<TravelMode>()
        val walks = object : Router {
            override suspend fun route(from: LatLon, to: LatLon, bearing: Int?, mode: TravelMode): WalkRoute {
                modes.add(mode)
                return WalkRoute(listOf(from, to), WalkRoute.withArrival(listOf(from, to), emptyList()), 700.0, 560.0, null)
            }
        }
        val session = session(scope, FakePlanner(metro), watch = watch, router = walks)
        val museum = Place("Rijksmuseum", rijksmuseum)
        val here = LatLon(52.3540, 4.8852)
        session.planTrips(rijksmuseum, noorderpark, TransitOptions(), from = museum)
        assertEquals(museum, session.state.value.from)
        val trip = metro.trips.first()
        session.chooseTrip(trip)
        session.backToTrips()
        session.chooseTrip(trip)
        assertEquals(museum, session.state.value.from)

        // Straight there takes other trips, from here.
        assertFalse(session.sendFrom(here, viaStart = false))
        assertTrue(session.sendFrom(here, viaStart = true))
        assertEquals(listOf(TravelMode.WALK), modes)
        assertEquals(TravelMode.WALK, session.state.value.mode)
        assertNull(session.state.value.trip)
        session.onWatchMessage(WatchMessage.Arrived(watch.sent.last { it["t"] == "route" }["id"] as Int))
        val state = session.state.value
        assertEquals(TravelMode.TRANSIT, state.mode)
        assertEquals(trip, state.trip)
        assertEquals(noorderpark, state.place)
        assertEquals(1, (watch.sent.last { it["t"] == "route" }["legs"] as List<*>).size)
    }
}
