package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.history.Estimate
import io.github.jsnjack.wristnav.history.FileJourneyStore
import io.github.jsnjack.wristnav.history.HeatLine
import io.github.jsnjack.wristnav.history.Heatmap
import io.github.jsnjack.wristnav.history.HistoryBook
import io.github.jsnjack.wristnav.history.HistoryRecorder
import io.github.jsnjack.wristnav.history.Journey
import io.github.jsnjack.wristnav.history.JourneyEvent
import io.github.jsnjack.wristnav.history.JourneyFilter
import io.github.jsnjack.wristnav.history.JourneyJson
import io.github.jsnjack.wristnav.history.JourneyLine
import io.github.jsnjack.wristnav.history.JourneyRide
import io.github.jsnjack.wristnav.history.JourneyStore
import io.github.jsnjack.wristnav.history.OwnSpeed
import io.github.jsnjack.wristnav.history.OwnSpeeds
import io.github.jsnjack.wristnav.history.Period
import io.github.jsnjack.wristnav.history.Recorded
import io.github.jsnjack.wristnav.history.SpeedProfile
import io.github.jsnjack.wristnav.history.Speeds
import io.github.jsnjack.wristnav.history.Stops
import io.github.jsnjack.wristnav.history.Totals
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.Ride
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.watch.RideTaken
import io.github.jsnjack.wristnav.watch.RideDiagnostics
import io.github.jsnjack.wristnav.watch.WatchSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class HistoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val cafe = Place("Café De Haven", at(200.0, 200.0))
    private val station = Place("Amsterdam Centraal", at(900.0, 600.0), "Stationsplein")
    private val t0 = Instant.parse("2026-12-08T17:30:00Z")

    /** Keeps journeys in memory, counting what was written. */
    private class MemoryStore(initial: List<Journey> = emptyList()) : JourneyStore {
        val files = initial.associateBy { it.id }.toMutableMap()
        var saves = 0

        override fun load() = files.values.toList()

        override fun save(journey: Journey) {
            saves++
            files[journey.id] = journey
        }

        override fun delete(id: Long) {
            files.remove(id)
        }
    }

    private inner class Book(val store: MemoryStore = MemoryStore()) {
        var now: Instant = t0
        val book = HistoryBook(store, { now }, Dispatchers.Unconfined)
        val journeys: List<Journey> get() = book.journeys.value
    }

    private fun summary(
        ids: List<Int>,
        start: Instant = t0.plusSeconds(20),
        minutes: Long = 30,
        metres: Double = 2310.0,
        heartRate: Int? = 112,
        track: List<LatLon> = listOf(at(0.0, 0.0), at(0.0, 100.0), at(200.0, 200.0)),
        trackAt: List<Instant> = emptyList(),
        aboard: Long = 0,
        ride: Boolean = false,
        rides: List<RideTaken> = emptyList(),
        destination: String = "Cafe",
    ) = WatchSummary(
        routeIds = ids,
        destination = destination,
        start = start,
        end = start.plusSeconds(minutes * 60 + aboard),
        distanceMetres = metres,
        timerSeconds = minutes * 60,
        aboardSeconds = aboard,
        averageHeartRate = heartRate,
        maxHeartRate = heartRate?.plus(30),
        ascentMetres = 4,
        arrived = start.plusSeconds(minutes * 60 - 10),
        ride = ride,
        keptOnGarmin = false,
        track = track,
        trackAt = trackAt,
        rides = rides,
    )

    /** A ride on metro 52, [seconds] after [t0]. */
    private fun metro(from: String, to: String, seconds: Long) = RideTaken(
        TransitKind.METRO, "52", "Noord", 0xFF00ADEF.toInt(), "2", from, to, t0.plusSeconds(seconds), t0.plusSeconds(seconds + 120),
    )

    @Test
    fun aTripKeepsTheLinesTheWalkerRode() = runBlocking {
        val b = Book()
        val planned = Ride(0, 1, TransitKind.TRAM, "2", "Centraal", null, null, t0, t0.plusSeconds(300), emptyList())
        b.book.sent(5, station, TravelMode.TRANSIT, Fixtures.lRoute().copy(rides = listOf(planned)), isTrack = false)
        // Before the watch reports, the lines are those planned.
        assertEquals(listOf(JourneyLine(TransitKind.TRAM, "2", null)), b.journeys.single().lines)
        // A reroute took the walker by metro instead, and a restarted watch app sends two recordings.
        b.book.rerouted(5, 6, Fixtures.lRoute(), at(30.0, 100.0))
        val later = metro("Rokin", "Noorderpark", 2400)
        val first = metro("De Pijp", "Rokin", 600)
        b.book.ended(summary(listOf(6), start = t0.plusSeconds(2000), minutes = 10, rides = listOf(later)))
        b.book.ended(summary(listOf(5, 6), rides = listOf(first)))
        val journey = b.journeys.single()
        assertEquals(listOf(first, later), journey.recorded!!.rides)
        assertEquals(List(2) { JourneyLine(TransitKind.METRO, "52", 0xFF00ADEF.toInt()) }, journey.lines)
    }

    @Test
    fun aTripFromAnOlderVersionStillOpens() {
        val journey = Journey(1, t0, TravelMode.TRANSIT, station, rides = listOf(JourneyRide(0, 1, "52", 5, TransitKind.METRO)))
        val text = JourneyJson.encode(journey)
        assertEquals(journey.rides, JourneyJson.decode(text)!!.rides)
        // Before 0.26 a planned ride had no kind.
        val old = JourneyJson.decode(text.replace(",\"kind\":\"METRO\"", ""))!!
        assertEquals(listOf(JourneyRide(0, 1, "52", 5)), old.rides)
        assertEquals(listOf(JourneyLine(null, "52", 5)), old.lines)
    }

    @Test
    fun theWatchSummaryCompletesTheJourneyItsRoutesName() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(provider = Provider.BROUTER), isTrack = false)
        b.now = t0.plusSeconds(300)
        b.book.rerouted(5, 6, Fixtures.lRoute(), at(30.0, 100.0))
        b.now = t0.plusSeconds(1500)
        b.book.arrived(6)
        b.book.arrived(6)
        assertNull(b.journeys.single().recorded)

        val done = b.book.ended(summary(listOf(5, 6)))!!
        assertEquals(listOf(done), b.journeys)
        assertEquals(t0.toEpochMilli(), done.id)
        assertEquals(listOf(5, 6), done.routeIds)
        assertEquals(cafe, done.destination)
        assertEquals(400.0, done.plannedMetres, 0.0)
        assertEquals(
            listOf(JourneyEvent.Kind.SENT, JourneyEvent.Kind.REROUTE, JourneyEvent.Kind.ARRIVED),
            done.events.map { it.kind },
        )
        assertEquals(Provider.BROUTER, done.events.first().provider)
        assertEquals(at(30.0, 100.0), done.events[1].position)
        assertEquals(2310.0, done.recorded!!.distanceMetres, 0.0)
        assertEquals(1800L, done.walkingSeconds)
        assertEquals(0L, done.cyclingSeconds)
        assertEquals(1, done.walked.size)
        assertEquals(3, done.walked.single().size)
        assertEquals(t0.plusSeconds(20), done.began)
        assertEquals(done, b.store.files[done.id])
    }

    @Test
    fun aSummarySentTwiceCountsOnceAndASecondRecordingAddsUp() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        b.book.ended(summary(listOf(5)))
        val saves = b.store.saves
        // The hello carries it again until the phone's copy reached the watch.
        b.book.ended(summary(listOf(5)))
        assertEquals(saves, b.store.saves)
        assertEquals(2310.0, b.journeys.single().recorded!!.distanceMetres, 0.0)

        // The watch app restarted on the way: a second recording of the same route.
        val later = t0.plusSeconds(3000)
        b.book.ended(summary(listOf(5), start = later, minutes = 10, metres = 700.0, heartRate = 132))
        val recorded = b.journeys.single().recorded!!
        assertEquals(3010.0, recorded.distanceMetres, 0.0)
        assertEquals(2400L, recorded.timerSeconds)
        assertEquals(117, recorded.averageHeartRate)
        assertEquals(162, recorded.maxHeartRate)
        assertEquals(8, recorded.ascentMetres)
        assertEquals(t0.plusSeconds(20), recorded.start)
        assertEquals(later.plusSeconds(600), recorded.end)
        assertEquals(2, b.journeys.single().walked.size)
    }

    @Test
    fun aRecordingWithoutPositionsIsLoggedBeforeTheAcknowledgement() {
        val b = Book()
        val order = mutableListOf<String>()
        val recorder = HistoryRecorder(b.book, CoroutineScope(Dispatchers.Unconfined), diagnostics = { order.add("log") })
        recorder.ended(summary(emptyList(), track = emptyList())) { order.add("got") }
        assertEquals(listOf("log", "got"), order)
        assertTrue(b.journeys.isEmpty())
    }

    @Test
    fun historyKeepsOnlyTotalsForEachDistinctRecording() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        val totals = RideDiagnostics.parse("1,3600000,955,927,0,0,2,20000,13000,1,9000,2000,0,0,0", "01234abcde")!!
        val first = summary(listOf(5)).copy(diagnostics = totals)
        val next = summary(listOf(5), start = t0.plusSeconds(4000)).copy(diagnostics = totals.copy(totals = totals.totals.copy(flags = 1)))
        b.book.ended(first)
        b.book.ended(next)
        b.book.ended(first)
        val json = JourneyJson.encode(b.journeys.single())
        assertFalse(json.contains("01234abcde"))
        assertFalse(json.contains("incidents omitted"))
        val back = JourneyJson.decode(json)!!.recorded!!
        assertEquals(mapOf(first.start to totals.totals, next.start to next.diagnostics!!.totals), back.diagnostics)
    }

    @Test
    fun walksOfOneRecordingBecomeOneJourneyToTheLastDestination() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        b.now = t0.plusSeconds(600)
        // A place shared during the walk replaced it; the watch kept recording.
        b.book.stopped(5)
        b.book.sent(7, station, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        assertEquals(2, b.journeys.size)

        val done = b.book.ended(summary(listOf(5, 7)))!!
        assertEquals(listOf(done), b.journeys)
        assertEquals(listOf(done.id), b.store.files.keys.toList())
        assertEquals(t0.toEpochMilli(), done.id)
        assertEquals(t0, done.sent)
        assertEquals(station, done.destination)
        assertEquals(listOf(5, 7), done.routeIds)
        assertEquals(
            listOf(JourneyEvent.Kind.SENT, JourneyEvent.Kind.STOPPED, JourneyEvent.Kind.NEW_DESTINATION),
            done.events.map { it.kind },
        )
        assertEquals("Amsterdam Centraal", done.events.last().name)
    }

    @Test
    fun arrivingAtTheStartOfThePlannedRouteIsNotArriving() = runBlocking {
        // The way to a chosen start, then the route from there; the watch reports its last arrival.
        suspend fun ended(secondSent: (arrived: Instant) -> Instant): Journey {
            val b = Book()
            val summary = summary(listOf(5, 7))
            b.book.sent(5, station, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
            b.now = secondSent(summary.arrived!!)
            b.book.sent(7, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
            return b.book.ended(summary)!!
        }
        val atTheStart = ended { it.plusSeconds(2) }
        assertEquals(cafe, atTheStart.destination)
        assertNull(atTheStart.recorded!!.arrived)
        assertNotNull(ended { it.minusSeconds(900) }.recorded!!.arrived)
    }

    @Test
    fun aRecordingOfNoKnownJourneyMakesItsOwnWhenItHasATrack() = runBlocking {
        val b = Book()
        val own = b.book.ended(summary(listOf(41), ride = true))!!
        assertEquals("Cafe", own.destination.name)
        assertEquals(at(200.0, 200.0), own.destination.position)
        assertEquals(TravelMode.CYCLE, own.mode)
        assertEquals(1800L, own.cyclingSeconds)
        assertEquals(t0.plusSeconds(20), own.sent)

        assertNull(b.book.ended(summary(listOf(42), start = t0.plusSeconds(9000), track = emptyList())))
        assertEquals(1, b.journeys.size)
    }

    @Test
    fun aFreeRideStartedOnTheWatchMakesAJourneyWithoutADestination() = runBlocking {
        val b = Book()
        val ride = b.book.ended(summary(emptyList(), ride = true, destination = ""))!!
        assertEquals(TravelMode.CYCLE, ride.mode)
        assertEquals("", ride.name)
        assertEquals(at(200.0, 200.0), ride.destination.position)
        val walk = b.book.ended(summary(emptyList(), start = t0.plusSeconds(9000), destination = ""))!!
        assertEquals(TravelMode.WALK, walk.mode)
        assertEquals(2, b.journeys.size)
    }

    @Test
    fun aFreeRideSummarySentAgainCountsOnce() = runBlocking {
        val b = Book()
        val free = summary(emptyList(), ride = true, destination = "")
        val ride = b.book.ended(free)!!
        val saves = b.store.saves
        // The hello carries it again until the phone's "got" reached the watch.
        assertEquals(ride, b.book.ended(free))
        assertEquals(ride, b.book.ended(free))
        assertEquals(listOf(ride), b.journeys)
        assertEquals(saves, b.store.saves)
    }

    @Test
    fun copiesOfOneSummaryLeaveWhenTheBookIsRead() = runBlocking {
        // Up to 0.38.1 each resent summary of a free ride made another journey.
        val ride = Book().book.ended(summary(emptyList(), ride = true, destination = ""))!!
        val walk = Book().book.ended(summary(emptyList(), start = t0.plusSeconds(9000), destination = ""))!!
        val b = Book(MemoryStore(listOf(ride.copy(id = ride.id + 2), walk, ride, ride.copy(id = ride.id + 1))))
        b.book.load()
        assertEquals(listOf(walk, ride), b.journeys)
        assertEquals(setOf(walk.id, ride.id), b.store.files.keys)
    }

    @Test
    fun deletingRemovesTheFiles() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        b.now = t0.plusSeconds(60)
        b.book.sent(6, station, TravelMode.CYCLE, Fixtures.lRoute(), isTrack = false)
        assertEquals(listOf(station, cafe), b.journeys.map { it.destination })
        b.book.delete(b.journeys.last().id)
        assertEquals(listOf(station), b.store.files.values.map { it.destination })
        b.book.deleteAll()
        assertTrue(b.journeys.isEmpty())
        assertTrue(b.store.files.isEmpty())
    }

    @Test
    fun aRideChangedToAWalkCountsAsWalkingAndStaysSo() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.CYCLE, Fixtures.lRoute(), isTrack = false)
        b.book.ended(summary(listOf(5), ride = true))
        val id = b.journeys.single().id
        assertEquals(1800L, b.journeys.single().cyclingSeconds)

        b.book.changeMode(id, TravelMode.WALK)
        val walk = b.journeys.single()
        assertEquals(TravelMode.WALK, walk.mode)
        assertEquals(1800L, walk.walkingSeconds)
        assertEquals(2310.0, walk.walkingMetres, 0.0)
        assertEquals(0L, walk.cyclingSeconds)
        assertTrue(JourneyFilter.WALK.matches(walk))
        assertEquals(walk, b.store.files[id])

        // The watch repeats its summary until the phone has it: a repeat changes nothing.
        b.book.ended(summary(listOf(5), ride = true))
        assertEquals(walk, b.journeys.single())

        b.book.changeMode(id, TravelMode.CYCLE)
        assertEquals(1800L, b.journeys.single().cyclingSeconds)
    }

    @Test
    fun aRideAtWalkingSpeedLooksLikeAWalk() = runBlocking {
        // 2310 m in 30 minutes is 4.6 km/h.
        assertTrue(Journey.slowForARide(2310.0, 1800))
        assertFalse(Journey.slowForARide(7500.0, 1800))
        // A test round the block is too short to tell.
        assertFalse(Journey.slowForARide(200.0, 240))

        val b = Book()
        b.book.sent(5, cafe, TravelMode.CYCLE, Fixtures.lRoute(), isTrack = false)
        assertFalse(b.journeys.single().looksLikeAWalk)
        b.book.ended(summary(listOf(5), ride = true))
        assertTrue(b.journeys.single().looksLikeAWalk)

        // Change to walk on the arrival card names the recording, not the journey.
        b.book.changeModeOfRecording(t0.plusSeconds(20), TravelMode.WALK)
        assertEquals(TravelMode.WALK, b.journeys.single().mode)
        assertFalse(b.journeys.single().looksLikeAWalk)
    }

    @Test
    fun aWalkAtARunningPaceLooksLikeARunUntilCalledOne() = runBlocking {
        // 6.0 km in 40 minutes is 9 km/h; a brisk walk of 4 km in 40 minutes is 6.
        assertTrue(Journey.fastForAWalk(6000.0, 2400))
        assertFalse(Journey.fastForAWalk(4000.0, 2400))
        // A sprint for the tram is too short to tell.
        assertFalse(Journey.fastForAWalk(500.0, 200))

        val b = Book()
        b.book.ended(summary(emptyList(), minutes = 40, metres = 6000.0, destination = ""))
        val run = b.journeys.single()
        assertTrue(run.looksLikeARun)

        b.book.changeRun(run.id, true)
        val changed = b.journeys.single()
        assertTrue(changed.run)
        assertFalse(changed.looksLikeARun)
        // A run is time on foot, and stays one in the store.
        assertEquals(2400L, changed.walkingSeconds)
        assertTrue(JourneyFilter.WALK.matches(changed))
        assertTrue(JourneyJson.decode(JourneyJson.encode(changed))!!.run)
        assertFalse(JourneyJson.decode(JourneyJson.encode(run))!!.run)

        // Called a walk again, it offers the run once more.
        b.book.changeRun(run.id, false)
        assertTrue(b.journeys.single().looksLikeARun)
        // A ride is never a run, and a run changed to a ride is no run.
        b.book.changeRun(run.id, true)
        b.book.changeMode(run.id, TravelMode.CYCLE)
        assertFalse(b.journeys.single().run)
        b.book.changeRun(run.id, true)
        assertFalse(b.journeys.single().run)
    }

    @Test
    fun aRunLeavesTheWalkingSpeedAlone() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        b.book.ended(summary(listOf(5), minutes = 10, metres = 1500.0))
        val walk = b.journeys.single()
        assertNotNull(Estimate.sample(walk))
        b.book.changeRun(walk.id, true)
        assertNull(Estimate.sample(b.journeys.single()))
    }

    @Test
    fun aPublicTransportTripKeepsItsMode() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.TRANSIT, Fixtures.lRoute(), isTrack = false)
        b.book.changeMode(b.journeys.single().id, TravelMode.CYCLE)
        assertEquals(TravelMode.TRANSIT, b.journeys.single().mode)
    }

    @Test
    fun theBookReadsTheStoreBeforeItsFirstChange() = runBlocking {
        val old = Journey(1, t0.minusSeconds(86_400), TravelMode.WALK, cafe, routeIds = listOf(2))
        val b = Book(MemoryStore(listOf(old)))
        b.book.sent(5, station, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        assertEquals(listOf(5, 2), b.journeys.flatMap { it.routeIds })
    }

    @Test
    fun aTransitTripKeepsItsRidesAtTheirStops() {
        val points = (0..20).map { at(it * 50.0, it * 7.0 % 3) }
        val route = Fixtures.lRoute().copy(points = points, rides = listOf(Ride(4, 9, TransitKind.TRAM, "Tram 2", "Centraal", 0xFF00AA00.toInt(), null, t0, t0.plusSeconds(300), emptyList())))
        val (planned, rides) = HistoryBook.planned(route)
        val ride = rides.single()
        assertEquals(points[4], planned[ride.board])
        assertEquals(points[9], planned[ride.alight])
        assertEquals("Tram 2", ride.line)
    }

    @Test
    fun theWayWalkedSplitsWhereTheTrackJumps() {
        val walk = listOf(at(0.0, 0.0), at(0.0, 100.0))
        val later = listOf(at(3000.0, 100.0), at(3000.0, 200.0), at(3000.0, 300.0))
        assertEquals(listOf(walk, later), Journey.parts(walk + later))
        // A lone point between two jumps is no line.
        assertEquals(listOf(walk), Journey.parts(walk + at(9000.0, 0.0)))
    }

    @Test
    fun theTrackTimesFollowItsParts() = runBlocking {
        val b = Book()
        b.book.sent(5, cafe, TravelMode.TRANSIT, Fixtures.lRoute(), isTrack = false)
        val walk = listOf(at(0.0, 0.0), at(0.0, 100.0))
        val later = listOf(at(3000.0, 100.0), at(3000.0, 200.0))
        val times = (0..4).map { t0.plusSeconds(60L * it) }
        // A lone point between two jumps is left out, and so is its time.
        val done = b.book.ended(summary(listOf(5), track = walk + at(9000.0, 0.0) + later, trackAt = times))!!
        assertEquals(listOf(walk, later), done.walked)
        assertEquals(listOf(times.subList(0, 2), times.subList(3, 5)), done.walkedTimes)

        // A second recording from a watch app without times adds a part with none.
        val second = b.book.ended(summary(listOf(5), start = t0.plusSeconds(4000), track = walk))!!
        assertEquals(3, second.walked.size)
        assertEquals(listOf(times.subList(0, 2), times.subList(3, 5), emptyList()), second.walkedTimes)
    }

    @Test
    fun aStopIsSlowBetweenMoving() {
        // 20 m between points at 1.25 m/s, as the watch keeps them on a straight street.
        val points = (0..40).map { at(0.0, it * 20.0) }
        val gaps = LongArray(40) { 16L }
        gaps[0] = 300 // waiting for GPS at the start
        gaps[10] = 316 // 5 minutes standing
        gaps[20] = 46 // half a minute at traffic lights
        gaps[39] = 600 // standing at the end before ending the walk
        val times = gaps.runningFold(t0) { at, gap -> at.plusSeconds(gap) }
        val journey = Journey(1, t0, TravelMode.WALK, cafe, walked = listOf(points), walkedAt = listOf(times))
        val stop = Stops.of(journey).single()
        assertEquals(times[10], stop.at)
        assertEquals(points[10], stop.position)
        assertEquals(300L, stop.seconds)

        // GPS wanders while the walker stands: slow stretches in a row are one stop.
        val wander = gaps.copyOf().apply {
            this[10] = 100
            this[11] = 120
            this[12] = 112
        }
        val wandered = Stops.of(journey.copy(walkedAt = listOf(wander.runningFold(t0) { at, gap -> at.plusSeconds(gap) }))).single()
        assertEquals(times[10], wandered.at)
        assertEquals(332L - 48, wandered.seconds)

        // Without times, or times that do not match the points, there are none.
        assertTrue(Stops.of(journey.copy(walkedAt = emptyList())).isEmpty())
        assertTrue(Stops.of(journey.copy(walkedAt = listOf(times.drop(1)))).isEmpty())
    }

    @Test
    fun theTimeMovingLeavesOutEveryWait() = runBlocking {
        // 20 m between points at 5 m/s, as on a bike in town.
        val points = (0..100).map { at(0.0, it * 20.0) }
        val gaps = LongArray(100) { 4L }
        gaps[0] = 40 // at the door
        gaps[30] = 29 // 25 s at traffic lights, too short for a stop in the timeline
        gaps[60] = 304 // 5 minutes standing
        gaps[99] = 64 // a minute at the end before ending the ride
        val start = t0.plusSeconds(20)
        val times = gaps.runningFold(start) { at, gap -> at.plusSeconds(gap) }
        val b = Book()
        b.book.sent(5, cafe, TravelMode.CYCLE, Fixtures.lRoute(), isTrack = false)
        val ride = b.book.ended(summary(listOf(5), start = start, minutes = 15, track = points, trackAt = times, ride = true))!!
        assertEquals(900L, ride.recorded!!.totalSeconds)
        assertEquals(400L, ride.movingSeconds)
        assertEquals(1, Stops.of(ride).size)

        // A slower stretch that is no wait counts in full.
        val uphill = gaps.copyOf().apply { this[45] = 8 }
        assertEquals(404L, ride.copy(walkedAt = listOf(uphill.runningFold(start) { at, gap -> at.plusSeconds(gap) })).movingSeconds)

        // None without times for every part, or for a public transport trip.
        assertNull(ride.copy(walkedAt = emptyList()).movingSeconds)
        assertNull(ride.copy(walked = ride.walked + listOf(points)).movingSeconds)
        assertNull(ride.copy(walked = emptyList(), walkedAt = emptyList()).movingSeconds)
        assertNull(ride.copy(mode = TravelMode.TRANSIT).movingSeconds)
        assertNull(ride.copy(recorded = ride.recorded!!.copy(aboardSeconds = 600)).movingSeconds)
    }

    @Test
    fun aJourneyKeepsThePhonesTimeAndItsOwnName() = runBlocking {
        val b = Book()
        // The L route: 400 m at 5 km/h.
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        val id = b.journeys.single().id
        assertEquals(288.0, b.journeys.single().plannedSeconds, 1e-9)

        b.book.rename(id, "  Coffee with Ana ")
        assertEquals("Coffee with Ana", b.journeys.single().name)
        assertEquals(cafe, b.journeys.single().destination)
        // The destination's own name, or a blank one, gives that name back.
        b.book.rename(id, cafe.name)
        assertNull(b.journeys.single().title)
        b.book.rename(id, "Ana")
        b.book.rename(id, " ")
        assertNull(b.journeys.single().title)
        assertEquals(cafe.name, b.journeys.single().name)

        b.book.rename(id, "Ana")
        val back = JourneyJson.decode(JourneyJson.encode(b.journeys.single()))!!
        assertEquals("Ana", back.title)
        assertEquals(288.0, back.plannedSeconds, 1e-9)
        // A journey from before 0.22 has neither.
        val old = JourneyJson.decode(JourneyJson.encode(Journey(1, t0, TravelMode.WALK, cafe)))!!
        assertNull(old.title)
        assertEquals(0.0, old.plannedSeconds, 0.0)
    }

    @Test
    fun theEstimatedArrivalCountsFromSettingOff() {
        // 20 m between points at 1.25 m/s, after 5 minutes at the door.
        val points = (0..40).map { at(0.0, it * 20.0) }
        val gaps = LongArray(40) { 16L }.apply { this[0] = 300 }
        val times = gaps.runningFold(t0) { at, gap -> at.plusSeconds(gap) }
        val arrived = times.last()
        val recorded = Recorded(t0, arrived.plusSeconds(60), 800.0, 984, 0, null, null, null, arrived, false, false, listOf(t0))
        val walk = Journey(
            1, t0, TravelMode.WALK, cafe, plannedMetres = 800.0, plannedSeconds = 640.0, recorded = recorded,
            walked = listOf(points), walkedAt = listOf(times),
        )
        assertEquals(times[1], Stops.setOff(walk))
        assertEquals(times[1].plusSeconds(640), walk.estimatedArrival)
        // The walker's own speed counts the same: the planned 800 m in the 624 s from setting off.
        assertEquals(Estimate.Sample(false, 800.0, 624), Estimate.sample(walk))

        // 39 stretches of 16 s: 624 s from setting off, 16 s before the estimate.
        val line = Estimate.line(walk)!!
        assertEquals(
            "estimate: mode=walk ride=false track=false provider=- planned=800m estimate=640s walked=800m timer=984s " +
                "setOff=300 arrived=624 late=-16 stops=0s reroutes=0",
            line,
        )
        assertEquals("arrived=- late=-", Regex("arrived=\\S+ late=\\S+").find(Estimate.line(walk.copy(recorded = recorded.copy(arrived = null)))!!)!!.value)

        // A new destination sent on the way counts from when it was sent.
        val later = t0.plusSeconds(500)
        val joined = walk.copy(events = listOf(JourneyEvent(later, JourneyEvent.Kind.NEW_DESTINATION, name = "Station")))
        assertEquals(later.plusSeconds(640), joined.estimatedArrival)

        // None for a trip, whose timetable decides, before 0.22, without an arrival, or without times.
        assertNull(walk.copy(mode = TravelMode.TRANSIT).estimatedArrival)
        assertNull(Estimate.line(walk.copy(mode = TravelMode.TRANSIT)))
        assertNull(walk.copy(plannedSeconds = 0.0).estimatedArrival)
        assertNull(Estimate.line(walk.copy(plannedSeconds = 0.0)))
        assertNull(walk.copy(recorded = recorded.copy(arrived = null)).estimatedArrival)
        assertNull(walk.copy(walkedAt = emptyList()).estimatedArrival)
    }

    @Test
    fun newRoutesAreTimedAtTheWalkersOwnSpeed() {
        // Nothing learned yet: 4.5 km/h on foot and 15 by bike.
        assertEquals(OwnSpeeds(), Estimate.speeds(emptyList()))
        assertEquals(15 / 3.6, OwnSpeeds().of(TravelMode.CYCLE), 1e-9)
        assertEquals(4.5 / 3.6, OwnSpeeds().of(TravelMode.TRANSIT), 1e-9)

        // Five rides across Amsterdam, as recorded in December: 17.4 to 20.1 km/h from start to arrival.
        val rides = listOf(5361.0 to 1103L, 5278.0 to 1064L, 6652.0 to 1193L, 9245.0 to 1717L, 5268.0 to 1091L)
            .mapIndexed { i, (metres, seconds) -> arrived(i + 1L, i, TravelMode.CYCLE, metres, seconds) }
        val learned = Estimate.speeds(rides)
        assertEquals(OwnSpeed(TravelMode.CYCLE, 31804.0 / 6168, 5, 0), learned.ride)
        assertEquals(18.56, learned.ride.kmh, 0.01)
        assertEquals(31804.0 / 6168, learned.of(TravelMode.CYCLE), 1e-9)
        // Walks keep 4.5 km/h: none of these taught them anything.
        assertEquals(OwnSpeed(TravelMode.WALK), learned.walk)
        assertEquals(
            "speeds: walk=4.50km/h walks=0 walkOutliers=0 ride=18.56km/h rides=5 rideOutliers=0",
            Estimate.line(learned),
        )

        // A ride with a 10-minute wait for the ferry is more than a quarter slower than the median: left out.
        val ferry = arrived(6, 5, TravelMode.CYCLE, 5300.0, 1700)
        assertEquals(OwnSpeed(TravelMode.CYCLE, 31804.0 / 6168, 5, 1), Estimate.speeds(rides + ferry).ride)

        // Two walks are too few; a third teaches the walking speed: 5 km/h.
        val walks = (0..2).map { arrived(10L + it, 10 + it, TravelMode.WALK, 1250.0, 900) }
        assertEquals(OwnSpeed(TravelMode.WALK), Estimate.speeds(walks.take(2)).walk)
        assertEquals(5.0, Estimate.speeds(walks).walk.kmh, 1e-9)

        // None of these counts: a trip, no arrival, too short, a new destination on the way, a ride at a walking speed.
        val ignored = listOf(
            arrived(20, 20, TravelMode.TRANSIT, 4000.0, 1800),
            arrived(21, 21, TravelMode.WALK, 1250.0, 900).let { it.copy(recorded = it.recorded!!.copy(arrived = null)) },
            arrived(22, 22, TravelMode.WALK, 300.0, 240),
            arrived(23, 23, TravelMode.WALK, 1250.0, 900).copy(events = listOf(JourneyEvent(t0, JourneyEvent.Kind.NEW_DESTINATION, name = "Station"))),
            arrived(24, 24, TravelMode.CYCLE, 3000.0, 2400),
        )
        ignored.forEach { assertNull(it.toString(), Estimate.sample(it)) }
        assertEquals(OwnSpeeds(), Estimate.speeds(ignored))
        // A walk the watch recorded as a ride, at a riding speed, counts as a ride.
        assertEquals(Estimate.Sample(true, 5000.0, 1000), Estimate.sample(arrived(25, 25, TravelMode.WALK, 5000.0, 1000, ride = true)))

        // Only the latest 20 walks count, so the speed follows the walker.
        val older = (0..9).map { arrived(30L + it, it, TravelMode.WALK, 1000.0, 900) }
        val newer = (0..19).map { arrived(50L + it, 40 + it, TravelMode.WALK, 1250.0, 900) }
        assertEquals(OwnSpeed(TravelMode.WALK, 1250.0 / 900, 20, 0), Estimate.speeds(older + newer).walk)

        // Lifts by car sent as walks stop at twice the walking speed.
        val cars = (0..2).map { arrived(80L + it, 80 + it, TravelMode.WALK, 10000.0, 1200) }
        assertEquals(9.0, Estimate.speeds(cars).walk.kmh, 1e-9)
    }

    /** A journey in [mode] that went [metres] and arrived [seconds] after its recording began, [day] days after t0, without times. */
    private fun arrived(id: Long, day: Int, mode: TravelMode, metres: Double, seconds: Long, ride: Boolean = mode == TravelMode.CYCLE): Journey {
        val start = t0.plusSeconds(day * 86_400L)
        val end = start.plusSeconds(seconds)
        val recorded = Recorded(start, end, metres, seconds, 0, null, null, null, end, ride, false, listOf(start))
        return Journey(id, start, mode, cafe, plannedMetres = metres, recorded = recorded)
    }

    @Test
    fun theSpeedChartFollowsTheWalk() {
        // 20 m every 16 s (4.5 km/h), with 5 minutes standing after point 20.
        val points = (0..60).map { at(0.0, it * 20.0) }
        val gaps = LongArray(60) { 16L }.apply { this[20] = 316 }
        val times = gaps.runningFold(t0) { at, gap -> at.plusSeconds(gap) }
        val walk = Journey(1, t0, TravelMode.WALK, cafe, walked = listOf(points), walkedAt = listOf(times))
        val profile = Speeds.of(walk)!!
        // 1,260 s in 60 slices of 21 s.
        assertEquals(t0, profile.start)
        assertEquals(21L, profile.sliceSeconds)
        assertEquals(60, profile.kmh.size)
        assertEquals(4.5, profile.kmh[2]!!, 0.01)
        assertEquals(4.5, profile.most, 0.01)
        // Standing from 320 s to 636 s.
        assertTrue(profile.kmh[(320 + 150) / 21]!! < 0.5)

        // The watch records no ride on public transport: a gap of 10 minutes.
        val first = (0..10).map { at(0.0, it * 20.0) }
        val second = (0..10).map { at(3000.0, it * 20.0) }
        val trip = walk.copy(
            walked = listOf(first, second),
            walkedAt = listOf(first.indices.map { t0.plusSeconds(16L * it) }, second.indices.map { t0.plusSeconds(760 + 16L * it) }),
        )
        val gapped = Speeds.of(trip)!!
        assertEquals(16L, gapped.sliceSeconds)
        assertEquals(4.5, gapped.kmh[2]!!, 0.01)
        assertNull(gapped.kmh[30])
        assertEquals(4.5, gapped.kmh[50]!!, 0.01)

        // Too short for a chart, or without times.
        assertNull(Speeds.of(walk.copy(walked = listOf(points.take(5)), walkedAt = listOf(times.take(5)))))
        assertNull(Speeds.of(walk.copy(walkedAt = emptyList())))
    }

    @Test
    fun theSpeedChartReadsInRoundNumbers() {
        // Round speeds a little above the fastest, in at most five steps.
        assertEquals(listOf(0.0, 2.0, 4.0, 6.0, 8.0), Speeds.scale(6.6))
        assertEquals(listOf(0.0, 10.0, 20.0, 30.0, 40.0), Speeds.scale(31.0))
        assertEquals(listOf(0.0, 5.0, 10.0, 15.0, 20.0, 25.0), Speeds.scale(22.0))
        assertEquals(listOf(0.0, 1.0, 2.0), Speeds.scale(0.0))

        // A 29-minute ride from 11:33:20 in Amsterdam: every 10 minutes, as the clock shows them.
        val start = Instant.parse("2026-12-13T10:33:20Z")
        val end = start.plusSeconds(29 * 60)
        val amsterdam = Speeds.timeTicks(start, end, ZoneId.of("Europe/Amsterdam"))
        assertEquals(listOf("10:40", "10:50", "11:00").map { Instant.parse("2026-12-13T$it:00Z") }, amsterdam)
        // In Nepal, at 5:45 ahead of UTC, the same ride is 16:18 to 16:47.
        val kathmandu = Speeds.timeTicks(start, end, ZoneId.of("Asia/Kathmandu"))
        assertEquals(listOf("10:35", "10:45", "10:55").map { Instant.parse("2026-12-13T$it:00Z") }, kathmandu)
        // A 14-minute walk: every 5 minutes.
        assertEquals(3, Speeds.timeTicks(start, start.plusSeconds(14 * 60), ZoneId.of("Europe/Amsterdam")).size)

        // A touch finds the slice that holds its moment.
        val profile = SpeedProfile(t0, t0.plusSeconds(600), 20, List(30) { 4.5 })
        assertEquals(0, profile.sliceAt(t0.minusSeconds(5)))
        assertEquals(5, profile.sliceAt(t0.plusSeconds(101)))
        assertEquals(29, profile.sliceAt(t0.plusSeconds(900)))
        assertEquals(t0.plusSeconds(110), profile.middleOf(5))
    }

    @Test
    fun theHeatmapDrawsWhatWasWalkedAndRidden() {
        val points = (0..20).map { at(it * 50.0, 0.0) }
        val walk = Journey(1, t0, TravelMode.WALK, cafe, walked = listOf(listOf(at(0.0, 0.0), at(0.0, 100.0))))
        // Sent as a walk, recorded as a ride.
        val ridden = walk.copy(
            id = 2, sent = t0.plusSeconds(60),
            recorded = Recorded(t0.plusSeconds(60), t0.plusSeconds(120), 100.0, 60, 0, null, null, null, null, true, false, listOf(t0.plusSeconds(60))),
        )
        val trip = Journey(
            3, t0.plusSeconds(120), TravelMode.TRANSIT, station, planned = points, rides = listOf(JourneyRide(4, 9, "Tram 2", null)),
            walked = listOf(points.subList(0, 5), points.subList(9, 21)),
        )
        // Sent, never walked: it draws nothing.
        val unwalked = Journey(4, t0.plusSeconds(180), TravelMode.CYCLE, cafe, planned = points)
        val lines = Heatmap.lines(listOf(unwalked, trip, ridden, walk))
        assertEquals(
            listOf(HeatLine.Kind.WALK, HeatLine.Kind.CYCLE, HeatLine.Kind.TRANSIT, HeatLine.Kind.WALK, HeatLine.Kind.WALK),
            lines.map { it.kind },
        )
        assertEquals(points.subList(4, 10), lines[2].points)

        // The map opens on where most journeys were, not on a holiday 300 km away.
        val far = Journey(5, t0, TravelMode.WALK, cafe, walked = listOf(listOf(at(300_000.0, 0.0), at(300_000.0, 100.0))))
        val focus = Heatmap.focus(Heatmap.lines(listOf(far, trip, ridden, walk)))
        assertEquals(listOf(at(0.0, 0.0).lat, at(0.0, 0.0).lon), listOf(focus[0].lat, focus[0].lon))
        assertEquals(listOf(at(0.0, 100.0).lat, points.last().lon), listOf(focus[1].lat, focus[1].lon))
        assertTrue(Heatmap.focus(emptyList()).isEmpty())
    }

    @Test
    fun aJourneySurvivesTheFileStore() = runBlocking {
        val store = FileJourneyStore(folder.root)
        val first = Book(MemoryStore())
        first.book.sent(5, station, TravelMode.TRANSIT, Fixtures.lRoute(), isTrack = true)
        first.book.rerouted(5, 6, Fixtures.lRoute(), at(30.0, 100.0))
        val times = listOf(t0, t0.plusSeconds(80), t0.plusSeconds(400))
        val journey = first.book.ended(summary(listOf(5, 6), trackAt = times, aboard = 900, rides = listOf(metro("De Pijp", "Rokin", 60), metro("", "", 600).copy(colour = null, platform = null))))!!
        store.save(journey)
        // Another app version's file, or one cut short, is left out.
        folder.newFile("2.json").writeText("{\"id\": 2")
        folder.newFile("3.json").writeText("[]")

        val back = store.load().single()
        assertEquals(journey.id, back.id)
        assertEquals(journey.sent, back.sent)
        assertEquals(journey.mode, back.mode)
        assertEquals(journey.destination.name, back.destination.name)
        assertEquals(journey.destination.address, back.destination.address)
        assertEquals(journey.isTrack, back.isTrack)
        assertEquals(journey.routeIds, back.routeIds)
        assertEquals(journey.recorded, back.recorded)
        assertEquals(journey.events.map { it.kind }, back.events.map { it.kind })
        assertEquals(journey.events.map { it.at }, back.events.map { it.at })
        assertClose(journey.events[1].position!!, back.events[1].position!!)
        assertEquals(journey.planned.size, back.planned.size)
        journey.planned.zip(back.planned).forEach { (a, z) -> assertClose(a, z) }
        journey.walked.flatten().zip(back.walked.flatten()).forEach { (a, z) -> assertClose(a, z) }
        assertEquals(listOf(times), back.walkedTimes)
        assertEquals(900L, back.transitSeconds)

        store.delete(journey.id)
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun brokenJsonIsNoJourney() {
        assertNull(JourneyJson.decode("not json"))
        assertNull(JourneyJson.decode("{\"id\": 1}"))
        assertNotNull(JourneyJson.decode(JourneyJson.encode(Journey(1, t0, TravelMode.WALK, cafe))))
    }

    private fun recorded(id: Long, day: String, mode: TravelMode, minutes: Long, metres: Double, aboard: Long = 0, ride: Boolean = false): Journey {
        val start = Instant.parse("${day}T12:00:00Z")
        return Journey(
            id, start, mode, cafe,
            recorded = Recorded(start, start, metres, minutes * 60, aboard, null, null, null, null, ride, false, listOf(start)),
        )
    }

    @Test
    fun theWeekSplitsTimeIntoWalkingCyclingAndPublicTransport() {
        val zone = ZoneOffset.UTC
        // A Thursday: the week runs from Monday 7 December.
        val today = LocalDate.parse("2026-12-10")
        val journeys = listOf(
            recorded(1, "2026-12-10", TravelMode.WALK, 30, 2000.0),
            recorded(2, "2026-12-09", TravelMode.CYCLE, 20, 6000.0),
            // A trip's walks count as walking, its rides as public transport.
            recorded(3, "2026-12-08", TravelMode.TRANSIT, 10, 800.0, aboard = 900),
            // Planned to walk, ridden on the watch.
            recorded(4, "2026-12-07", TravelMode.WALK, 5, 1500.0, ride = true),
            // Last week: Sunday does not count against Monday to Thursday.
            recorded(5, "2026-12-06", TravelMode.WALK, 60, 5000.0),
            recorded(7, "2026-12-01", TravelMode.WALK, 25, 2000.0),
            // Not recorded.
            Journey(6, Instant.parse("2026-12-10T08:00:00Z"), TravelMode.WALK, cafe),
        )
        val week = Totals.of(journeys, Period.WEEK, today, zone)
        assertEquals(LocalDate.parse("2026-12-07"), week.start)
        assertEquals(LocalDate.parse("2026-12-13"), week.end)
        assertEquals(40 * 60L, week.walkingSeconds)
        assertEquals(25 * 60L, week.cyclingSeconds)
        assertEquals(900L, week.transitSeconds)
        assertEquals(2800.0, week.walkingMetres, 0.0)
        assertEquals(7500.0, week.cyclingMetres, 0.0)
        assertEquals(listOf(300L, 1500, 1200, 1800, 0, 0, 0), week.bars.map { it.seconds })
        assertEquals(25 * 60L, week.previousSeconds)

        // A week that begins on Sunday, as in the United States.
        val sunday = Totals.of(journeys, Period.WEEK, today, zone, DayOfWeek.SUNDAY)
        assertEquals(LocalDate.parse("2026-12-06"), sunday.start)
        assertEquals(125 * 60L + 900, sunday.seconds)

        val month = Totals.of(journeys, Period.MONTH, today, zone)
        assertEquals(31, month.bars.size)
        assertEquals(LocalDate.parse("2026-12-01"), month.start)
        assertEquals((30 + 20 + 10 + 5 + 60 + 25) * 60L + 900, month.seconds)

        val year = Totals.of(journeys + recorded(8, "2026-03-15", TravelMode.CYCLE, 50, 15000.0) + recorded(9, "2025-03-15", TravelMode.CYCLE, 70, 20000.0), Period.YEAR, today, zone)
        assertEquals(12, year.bars.size)
        assertEquals(3000L, year.bars[2].seconds)
        assertEquals(70 * 60L, year.previousSeconds)

        assertEquals(listOf(3L), journeys.filter(JourneyFilter.TRANSIT::matches).map { it.id })
    }

    @Test
    fun earlierPeriodsCompareWithTheWholePeriodBeforeThem() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.parse("2026-12-10")
        val journeys = listOf(
            recorded(1, "2026-12-10", TravelMode.WALK, 30, 2000.0),
            recorded(2, "2026-12-06", TravelMode.WALK, 60, 5000.0),
            recorded(3, "2026-11-30", TravelMode.CYCLE, 25, 7000.0),
            // The Sunday before: a running week would leave it out on a Thursday.
            recorded(4, "2026-11-29", TravelMode.WALK, 40, 3000.0),
            recorded(5, "2025-03-15", TravelMode.CYCLE, 70, 20000.0),
        )
        val before = Totals.of(journeys, Period.WEEK, today, zone, day = LocalDate.parse("2026-12-06"))
        assertEquals(LocalDate.parse("2026-11-30"), before.start)
        assertTrue(LocalDate.parse("2026-12-06") in before)
        assertFalse(today in before)
        assertEquals(2, before.activities)
        assertEquals(12000.0, before.metres, 0.0)
        assertEquals(40 * 60L, before.previousSeconds)
        val november = Totals.of(journeys, Period.MONTH, today, zone, day = LocalDate.parse("2026-11-30"))
        assertEquals(65 * 60L, november.seconds)

        // Everything, a bar a year.
        val all = Totals.of(journeys, Period.ALL, today, zone)
        assertEquals(5, all.activities)
        assertEquals(listOf(70 * 60L, 155 * 60L), all.bars.map { it.seconds })
        assertEquals(0L, all.previousSeconds)
        assertEquals(1, Totals.of(emptyList(), Period.ALL, today, zone).bars.size)
    }

    @Test
    fun aRestoredWalkWithTheSameRouteIdStaysApart() = runBlocking {
        // Restored from backup on a new phone, whose route ids began again.
        val old = Journey(1, t0.minusSeconds(30 * 86_400L), TravelMode.WALK, station, routeIds = listOf(5))
        val b = Book(MemoryStore(listOf(old)))
        b.book.sent(5, cafe, TravelMode.WALK, Fixtures.lRoute(), isTrack = false)
        val done = b.book.ended(summary(listOf(5)))!!
        assertEquals(cafe, done.destination)
        assertEquals(2, b.journeys.size)
        assertNull(b.journeys.single { it.id == 1L }.recorded)
    }

    private fun assertClose(expected: LatLon, actual: LatLon) {
        assertEquals(expected.lat, actual.lat, 1e-6)
        assertEquals(expected.lon, actual.lon, 1e-6)
    }
}
