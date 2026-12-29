package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.HttpResponse
import io.github.jsnjack.wristnav.route.RouteException
import io.github.jsnjack.wristnav.transit.RideLeg
import io.github.jsnjack.wristnav.transit.Stop
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.transit.TransitOptions
import io.github.jsnjack.wristnav.transit.TransitPreference
import io.github.jsnjack.wristnav.transit.Transitous
import io.github.jsnjack.wristnav.transit.TransitousPlanner
import io.github.jsnjack.wristnav.transit.Trip
import io.github.jsnjack.wristnav.transit.TripPage
import io.github.jsnjack.wristnav.transit.WalkLeg
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/**
 * Transitous, the public transport planner. The transitous-*.json fixtures
 * are its real answers of 2026-12-10 for trips on 2026-12-11 at 10:00 in
 * Amsterdam, trimmed to the fields the app reads: from the Rijksmuseum to
 * Noorderpark (metro 52, or tram 1 and metro 52, some with bus 36), and from
 * Dam to Centraal, short enough to walk. transitous-departures.json is its
 * answer of 2026-12-17 for trains from Amsterdam Centraal to Utrecht
 * Centraal, with two made-up entries: the first train again as another feed
 * lists it, and a cancelled one.
 */
class TransitousTest {
    private fun resource(name: String) = javaClass.getResource("/routes/$name")!!.readText()

    private val rijksmuseum = LatLon(52.3600, 4.8852)
    private val noorderpark = LatLon(52.3893, 4.9255)

    @Test
    fun aMetroTripHasItsLineStopsPlatformAndColour() {
        val trip = Transitous.parse(resource("transitous-rijks-noorderpark.json")).trips.first()
        assertEquals(Instant.parse("2026-12-11T09:02:00Z"), trip.start)
        assertEquals(Instant.parse("2026-12-11T09:27:00Z"), trip.end)
        assertEquals(0, trip.transfers)
        assertEquals(listOf(WalkLeg::class, RideLeg::class, WalkLeg::class), trip.legs.map { it::class })
        val metro = trip.rides.single()
        assertEquals(TransitKind.METRO, metro.kind)
        assertEquals("52", metro.line)
        assertEquals("Noord", metro.headsign)
        assertEquals("GVB", metro.agency)
        assertEquals(0xFF00ADEF.toInt(), metro.colour)
        assertEquals("Vijzelgracht", metro.from.name)
        assertEquals("2", metro.from.platform)
        assertEquals(-2.0, metro.from.level!!, 0.0)
        assertEquals(listOf("Rokin", "Centraal Station"), metro.stops.map { it.name })
        assertEquals(Instant.parse("2026-12-11T09:14:00Z"), metro.stops[1].arrival)
        assertEquals("Noorderpark", metro.to.name)
        assertEquals(3, metro.stopCount)
        assertFalse(metro.realTime)
        assertTrue(metro.points.size > 10)
        // The walk to the station starts at the walker's own position, which has no name.
        val walk = trip.legs.first() as WalkLeg
        assertEquals("", walk.from.name)
        assertEquals(637.0, walk.metres, 0.0)
        assertEquals(637.0 + 739.0, trip.walkMetres, 0.0)
        assertEquals(walk.points.first(), trip.points.first())
        assertEquals(trip.legs.last().points.last(), trip.points.last())
    }

    @Test
    fun aWalkComesFirstWhenThePlannerOffersOne() {
        val page = Transitous.parse(resource("transitous-dam-centraal.json"))
        assertTrue(page.trips.first().walkOnly)
        assertEquals(905.0, page.trips.first().walkMetres, 0.0)
        assertEquals(listOf("52", "17", "14"), page.trips.drop(1).map { it.rides.single().line })
        assertTrue(page.earlier!!.startsWith("EARLIER|"))
        assertTrue(page.later!!.startsWith("LATER|"))
    }

    @Test
    fun theOptionsBecomeTheRequest() {
        val now = Transitous.url(rijksmuseum, noorderpark, TransitOptions())
        assertTrue(now, now.startsWith("https://api.transitous.org/api/v6/plan?fromPlace=52.3600,4.8852&toPlace=52.3893,4.9255&"))
        // Rounded to about 10 m: the planner's logs never hold the exact position.
        assertTrue(Transitous.url(LatLon(52.360049, 4.885249), noorderpark, TransitOptions()).contains("fromPlace=52.3600,4.8852&"))
        assertFalse(now, now.contains("time=") || now.contains("transitModes") || now.contains("arriveBy"))
        val chosen = Transitous.url(
            rijksmuseum,
            noorderpark,
            TransitOptions(
                time = Instant.parse("2026-12-11T17:30:00Z"),
                arriveBy = true,
                kinds = setOf(TransitKind.METRO, TransitKind.TRAM),
                preference = TransitPreference.LESS_WALKING,
                wheelchair = true,
            ),
            cursor = "LATER|1796980020",
        )
        assertTrue(chosen, chosen.contains("&time=2026-12-11T17:30:00Z&arriveBy=true"))
        assertTrue(chosen, chosen.contains("&transitModes=SUBWAY,TRAM"))
        assertTrue(chosen, chosen.contains("&pedestrianProfile=WHEELCHAIR"))
        assertTrue(chosen, chosen.contains("&maxPreTransitTime=600&maxPostTransitTime=600"))
        assertTrue(chosen, chosen.endsWith("&pageCursor=LATER%7C1796980020"))
    }

    @Test
    fun thePreferenceOrdersTheTripsButTheWalkStaysFirst() {
        val page = Transitous.parse(resource("transitous-rijks-noorderpark.json"))
        val fewer = Transitous.sorted(page, TransitOptions(preference = TransitPreference.FEWER_TRANSFERS)).trips
        assertEquals(listOf(0, 1, 1, 2), fewer.map { it.transfers })
        val lessWalking = Transitous.sorted(page, TransitOptions(preference = TransitPreference.LESS_WALKING)).trips
        assertEquals(lessWalking.map { it.walkSeconds }.sorted(), lessWalking.map { it.walkSeconds })
        val withWalk = TripPage(Transitous.parse(resource("transitous-dam-centraal.json")).trips)
        assertTrue(Transitous.sorted(withWalk, TransitOptions(preference = TransitPreference.FEWER_TRANSFERS)).trips.first().walkOnly)
    }

    @Test
    fun theRecommendedTripIsShortWithFewChanges() {
        val direct = made(5, 40, 0, 10)
        assertEquals("a change that saves 8 minutes", direct, recommended(made(5, 32, 1, 10), direct))
        val quick = made(5, 25, 1, 10)
        assertEquals("a change that saves 15 minutes", quick, recommended(quick, direct))
        // Leaving a little later for a shorter trip is worth it, a long wait is not.
        val shorter = made(11, 41, 0, 10)
        assertEquals(shorter, recommended(direct, shorter))
        assertEquals(direct, recommended(direct, made(45, 75, 0, 10)))
        assertNull("nothing to choose from", recommended(direct))
    }

    @Test
    fun theRecommendedTripFollowsTheOptions() {
        val direct = made(5, 50, 0, 10)
        val change = made(5, 30, 1, 10)
        assertEquals(change, recommended(direct, change))
        assertEquals(direct, recommended(direct, change, options = TransitOptions(preference = TransitPreference.FEWER_TRANSFERS)))
        val onFootLess = made(5, 38, 1, 2)
        assertEquals(change, recommended(change, onFootLess))
        assertEquals(onFootLess, recommended(change, onFootLess, options = TransitOptions(preference = TransitPreference.LESS_WALKING)))
        // To arrive by a time, the trip that gets there closest to it.
        val late = made(25, 50, 1, 10)
        assertEquals(change, recommended(change, late))
        assertEquals(late, recommended(change, late, options = TransitOptions(time = t(3600), arriveBy = true)))
    }

    @Test
    fun aWalkIsRecommendedOnlyWhenNothingIsSooner() {
        val ride = made(5, 25, 0, 10)
        val walk = made(0, 24, 0, 24, ride = false)
        assertEquals(walk, recommended(walk, ride))
        assertEquals(ride, recommended(made(0, 26, 0, 26, ride = false), ride))
        assertEquals(ride, recommended(walk, ride, options = TransitOptions(preference = TransitPreference.LESS_WALKING)))
    }

    @Test
    fun aCancelledTripIsNotRecommended() {
        val runs = made(10, 40, 1, 5)
        assertEquals(runs, recommended(made(5, 20, 0, 5, cancelled = true), runs))
    }

    private fun recommended(vararg trips: Trip, options: TransitOptions = TransitOptions()): Trip? =
        Transitous.sorted(TripPage(trips.toList()), options).recommended

    /** A trip that [leaves] and [arrives] at these minutes: a [walk] of so many minutes, then one [ride]. */
    private fun made(leaves: Int, arrives: Int, changes: Int, walk: Int, ride: Boolean = true, cancelled: Boolean = false): Trip {
        val stop = Stop("", LatLon(52.37, 4.89))
        val at = { minute: Int -> t(minute * 60L) }
        val onFoot = WalkLeg(stop, stop, emptyList(), at(leaves), at(leaves + walk), walk * 80.0)
        val metro = RideLeg(
            stop, stop, emptyList(), at(leaves + walk), at(arrives), TransitKind.METRO, "52", "Noord", "GVB",
            colour = null, stops = emptyList(), realTime = true, cancelled = cancelled,
        )
        return Trip(if (ride) listOf(onFoot, metro) else listOf(onFoot), at(leaves), at(arrives), changes)
    }

    @Test
    fun aLaterAnswerReplacesOnlyItsOwnTimes() {
        val ride = made(0, 20, 0, 0).rides.single()
        fun at(minute: Int, id: String = "run $minute") = ride.copy(tripId = id, start = t(minute * 60L), end = t(minute * 60L + 600))
        fun minutes(rides: List<RideLeg>) = rides.map { (it.start.epochSecond - t(0).epochSecond) / 60 }
        val known = listOf(at(0), at(5), at(10), at(15), at(20))
        assertEquals(listOf(0L, 5L, 15L, 20L), minutes(Transitous.merged(known, listOf(at(5), at(15)), t(300))))
        // One that runs late moves, and shows once.
        assertEquals(listOf(0L, 7L, 10L, 15L, 20L), minutes(Transitous.merged(known, listOf(at(7, "run 5"), at(10)), t(300))))
        assertEquals(known, Transitous.merged(known, emptyList(), t(300)))
    }

    @Test
    fun theStopAfterTheWalkersIsWhereTheyTurnBack() {
        fun place(name: String) = "{\"name\":\"$name\",\"stopId\":\"id $name\",\"lat\":52.37,\"lon\":4.89,\"arrival\":\"2026-12-28T20:00:00Z\",\"departure\":\"2026-12-28T20:00:00Z\"}"
        val body = "{\"legs\":[{\"mode\":\"SUBWAY\",\"startTime\":\"2026-12-28T20:00:00Z\",\"endTime\":\"2026-12-28T20:20:00Z\",\"routeShortName\":\"52\"," +
            "\"from\":${place("Zuid")},\"to\":${place("Noord")},\"intermediateStops\":[${place("De Pijp")},${place("Rokin")}],\"legGeometry\":{\"points\":\"\",\"precision\":6}}]}"
        fun after(name: String) = Transitous.stopAfter(body, Stop(name, LatLon(52.37, 4.89), id = "id $name"))?.name
        assertEquals("Rokin", after("De Pijp"))
        assertEquals("Noord", after("Rokin"))
        assertNull(after("Noord"))
        assertNull(after("Elsewhere"))
    }

    @Test
    fun departuresAreEveryLineAndPlatformOnceByTime() {
        val planned = Transitous.parse(resource("transitous-departures.json")).trips[2].rides.single()
        assertEquals("IC27", planned.line)
        val departures = Transitous.departures(resource("transitous-departures.json"), planned)
        // The ICE that two feeds list shows once, and the cancelled IC28 not at all.
        assertEquals(listOf("5", "4", "4b", "4b", "4b"), departures.map { it.from.platform })
        assertEquals(listOf("IC27", "IC29", "IC28", "IC27"), departures.drop(1).map { it.line })
        assertEquals(departures.map { it.start }.sorted(), departures.map { it.start })
        assertTrue(departures.all { it.realTime && it.tripId != "cancelled" })
        // Of the two, the one the trip was planned with stays.
        val ice = Transitous.parse(resource("transitous-departures.json")).trips[1].rides.single()
        assertEquals(ice.tripId, Transitous.departures(resource("transitous-departures.json"), ice).first().tripId)
    }

    /** Real answers of 2026-12-29: Sloterdijk's departure board, and a trip by its S48 and tram 26. */
    private val toCentraal get() = Transitous.parse(resource("transitous-sloterdijk-tram.json")).trips.single().rides.first()

    @Test
    fun theBoardHasTheTrainsThatATripSearchLeavesOut() {
        val board = Transitous.board(resource("transitous-board.json"), toCentraal)
        // The search gave IC28, S81, IC27, S48, S74 and IC20 for this time. It
        // left out the IC22, as quick as the S81 beside it, and those overtaken.
        assertEquals(
            listOf("IC28 5", "IC22 8", "S81 12", "IC27 5", "S81 12", "S48 8", "S74 5", "S81 12", "IC20 8", "IC29 6", "S81 12"),
            board.rides.map { "${it.line} ${it.from.platform}" },
        )
        val intercity = board.rides[1]
        assertEquals(Instant.parse("2026-12-29T16:49:00Z"), intercity.start)
        assertEquals(Instant.parse("2026-12-29T16:55:00Z"), intercity.end)
        assertEquals("Amsterdam Centraal", intercity.to.name)
        assertEquals(TransitKind.TRAIN, intercity.kind)
        assertTrue(intercity.realTime)
        // The train the trip was planned with is the same one here.
        assertTrue(board.rides.any { it.tripId == toCentraal.tripId })
        assertTrue(board.until!! >= board.rides.last().start)
    }

    @Test
    fun aBoardIsReadForTheKindOfVehicleOnly() {
        val url = Transitous.boardUrl(toCentraal, TransitOptions(), t(0))!!
        assertTrue(url, url.contains("stopId=nl-OpenOV_2992242&") && url.contains("&n=56&fetchStops=true&mode=HIGHSPEED_RAIL,") && !url.contains("BUS"))
        val tram = Transitous.parse(resource("transitous-sloterdijk-tram.json")).trips.single().rides.last()
        assertTrue(Transitous.boardUrl(tram, TransitOptions(), t(0))!!.endsWith("&mode=BUS,COACH,TRAM"))
        assertEquals(url, Transitous.boardUrl(toCentraal, TransitOptions(), t(0).plusMillis(345)))
        // The board does not say what is step-free, nor what an unknown stop has.
        assertNull(Transitous.boardUrl(tram, TransitOptions(wheelchair = true), t(0)))
        assertNull(Transitous.boardUrl(tram.copy(from = tram.from.copy(id = null)), TransitOptions(), t(0)))
    }

    @Test
    fun cancelledAndPassingTrainsAreNotOffered() {
        val body = resource("transitous-board.json")
        val all = Transitous.board(body, toCentraal).rides.size
        assertEquals(0, Transitous.board(body.replace("\"tripCancelled\": false", "\"tripCancelled\": true"), toCentraal).rides.size)
        assertEquals(0, Transitous.board(body.replace("\"dropoffType\": \"NORMAL\"", "\"dropoffType\": \"NOT_ALLOWED\""), toCentraal).rides.size)
        assertEquals(11, all)
    }

    @Test
    fun aListNeverEndsHalfwayAMinute() {
        val rides = Transitous.board(resource("transitous-board.json"), toCentraal).rides
        // The second and third leave at 16:49.
        assertEquals(1, Transitous.wholeMinutes(rides, 2).size)
        assertEquals(3, Transitous.wholeMinutes(rides, 3).size)
        assertEquals(1, Transitous.wholeMinutes(rides.subList(1, 3), 1).size)
        assertEquals(rides, Transitous.wholeMinutes(rides, 20))
    }

    @Test
    fun aSearchFillsInAfterTheBoardAndAnswersWhenItIsEmpty() = runBlocking {
        val search = resource("transitous-departures.json")
        val asked = ArrayList<String>()
        fun http(board: String) = object : io.github.jsnjack.wristnav.net.Http by FakeHttp(HttpResponse(200, search)) {
            override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse {
                asked.add(url.substringAfter("/v6/").substringBefore("?"))
                return HttpResponse(200, if ("stoptimes" in url) board else search)
            }
        }
        val full = http(resource("transitous-board.json"))
        assertEquals(8, TransitousPlanner(full).departures(toCentraal, TransitOptions(), t(0), 8).size)
        assertEquals(listOf("stoptimes"), asked)
        asked.clear()
        TransitousPlanner(full).departures(toCentraal, TransitOptions(), t(0), 20)
        assertEquals(listOf("stoptimes", "plan"), asked)
        assertEquals(5, TransitousPlanner(http("{}")).departures(toCentraal, TransitOptions(), t(0), 8).size)
    }

    @Test
    fun departuresAreAskedFromStopToStopWithoutAPosition() {
        val ride = Transitous.parse(resource("transitous-departures.json")).trips[2].rides.single()
        val after = Instant.parse("2026-12-17T09:24:00Z")
        val url = Transitous.departuresUrl(ride, TransitOptions(kinds = setOf(TransitKind.TRAIN), wheelchair = true, time = t(1), arriveBy = true), after)
        assertTrue(url, url.contains("?fromPlace=nl-OpenOV_2992187&toPlace=nl-OpenOV_2993997&time=2026-12-17T09:24:00Z&maxTransfers=0&"))
        // What the walker can ride counts; when they first planned to leave does not.
        assertTrue(url, url.contains("&transitModes=HIGHSPEED_RAIL,") && url.contains("&pedestrianProfile=WHEELCHAIR"))
        assertFalse(url, url.contains("arriveBy") || url.contains(t(1).toString()))
    }

    private fun t(seconds: Long): Instant = Instant.ofEpochSecond(1_797_000_000 + seconds)

    @Test
    fun stopNamesLoseTheirTown() {
        assertEquals("Centraal Station", Transitous.shortName("Amsterdam, Centraal Station"))
        assertEquals("Utrecht Centraal", Transitous.shortName("Utrecht Centraal"))
        assertNull(Transitous.parse("""{"itineraries":[]}""").earlier)
    }

    @Test
    fun failuresBecomeRouteProblems() = runBlocking {
        suspend fun reason(http: FakeHttp) = try {
            TransitousPlanner(http).plan(rijksmuseum, noorderpark, TransitOptions())
            null
        } catch (e: RouteException) {
            e.reason
        }
        assertEquals(RouteException.Reason.NO_ROUTE, reason(FakeHttp(HttpResponse(200, """{"itineraries":[],"direct":[]}"""))))
        assertEquals(RouteException.Reason.LIMIT_REACHED, reason(FakeHttp(HttpResponse(429, ""))))
        assertEquals(RouteException.Reason.SERVICE_DOWN, reason(FakeHttp(HttpResponse(503, ""))))
        assertEquals(RouteException.Reason.NO_ROUTE, reason(FakeHttp(HttpResponse(400, "missing parameter: fromPlace"))))
        assertEquals(RouteException.Reason.NETWORK, reason(FakeHttp().apply { failWith = IOException("offline") }))
        assertThrows(RouteException::class.java) { Transitous.parse("not json") }
        Unit
    }
}
