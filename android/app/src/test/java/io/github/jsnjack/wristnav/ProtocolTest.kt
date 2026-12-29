package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.GRID
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.explore.Here
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.Roundabout
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.streets.StreetEncoder
import io.github.jsnjack.wristnav.streets.StreetKind
import io.github.jsnjack.wristnav.streets.Poi
import io.github.jsnjack.wristnav.streets.PoiKind
import io.github.jsnjack.wristnav.transit.TransitKind
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.RideTaken
import io.github.jsnjack.wristnav.watch.TooFarException
import io.github.jsnjack.wristnav.watch.WatchColours
import io.github.jsnjack.wristnav.watch.WatchConfig
import io.github.jsnjack.wristnav.watch.WatchMessage
import java.time.Instant
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ProtocolTest {
    /** North 200 m and east 200 m, with a point every metre. */
    private fun denseRoute(): WalkRoute {
        val points = (0..200).map { at(0.0, it.toDouble()) } + (1..200).map { at(it.toDouble(), 200.0) }
        return WalkRoute(points, listOf(Turn(200, TurnCode.RIGHT, "Lindenstraat"), Turn(400, TurnCode.ARRIVE, "")), 400.0, 290.0, Provider.VALHALLA)
    }

    @Test
    fun routeIsSimplifiedAndTurnsFollowTheirPoints() {
        val route = Protocol.watchRoute(denseRoute(), GRID)
        assertEquals(listOf(0 to 0, 0 to 200, 200 to 200), route.points)
        assertEquals(listOf(Turn(1, TurnCode.RIGHT, "Lindenstraat"), Turn(2, TurnCode.ARRIVE, "")), route.turns)
    }

    @Test
    fun aWigglyRouteIsThinnedToWhatTheWatchHandles() {
        val points = (0 until 5000).map { at(if (it % 2 == 0) 0.0 else 4.0, it * 2.0) }
        val route = WalkRoute(points, listOf(Turn(4999, TurnCode.ARRIVE, "")), 10_000.0, 7000.0, Provider.VALHALLA)
        val watchRoute = Protocol.watchRoute(route, GRID)
        assertTrue("${watchRoute.points.size}", watchRoute.points.size <= Protocol.MAX_ROUTE_POINTS)
        assertEquals(watchRoute.points.size - 1, watchRoute.turns.single().index)
    }

    @Test
    fun aRouteBeyondTheWatchGridIsRefused() {
        val route = WalkRoute(listOf(at(0.0, 0.0), at(0.0, 40_000.0)), emptyList(), 40_000.0, 1.0, Provider.VALHALLA)
        assertThrows(TooFarException::class.java) { Protocol.watchRoute(route, GRID) }
    }

    @Test
    fun routeMessageCarriesEverythingTheWatchReads() {
        val route = Protocol.watchRoute(denseRoute(), GRID)
        val message = Protocol.routeMessage(7, 9, GRID, route, "Café De Haven, a very long name that goes on", WatchConfig(30, 10, 50, false))
        assertEquals("route", message["t"])
        assertEquals(7, message["id"])
        assertEquals(9, message["sid"])
        assertEquals(52.3676, message["lat0"])
        assertEquals(4.9041, message["lon0"])
        val bytes = Base64.getDecoder().decode(message["pts"] as String)
        assertArrayEquals(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 200.toByte(), 0, 200.toByte(), 0, 200.toByte()), bytes)
        assertEquals(listOf(listOf(1, 2, "Lindenstraat"), listOf(2, 8, "")), message["turns"])
        assertEquals("Café De Haven, a very long name ", message["dest"])
        assertEquals(listOf(30, 10, 50, 0, 0, 0, 0, 125, 0), message["cfg"])
    }

    /** A roundabout turn adds its exit and 1 when traffic goes round clockwise; others stay three long. */
    @Test
    fun roundaboutTurnsCarryTheirExitAndDirection() {
        val points = listOf(at(0.0, 0.0), at(0.0, 100.0), at(0.0, 200.0), at(100.0, 200.0))
        val turns = listOf(
            Turn(1, TurnCode.STRAIGHT, "Exit 2", Roundabout(2)),
            Turn(2, TurnCode.LEFT, "Exit 1 · Kade", Roundabout(1, clockwise = true)),
            Turn(3, TurnCode.ARRIVE, ""),
        )
        val route = Protocol.watchRoute(WalkRoute(points, turns, 300.0, 200.0, Provider.BROUTER), GRID)
        val message = Protocol.routeMessage(1, 1, GRID, route, "Kade", WatchConfig(30, 10, 50, false))
        assertEquals(listOf(listOf(1, 0, "Exit 2", 2, 0), listOf(2, 6, "Exit 1 · Kade", 1, 1), listOf(3, 8, "")), message["turns"])
    }

    private fun street(points: Int, at: Int = 0) =
        StreetEncoder.Record(StreetKind.MINOR, List(points) { at to it })

    @Test
    fun streetSetsAreSplitIntoChunksOfWholeStreets() {
        // Streets of 255 points 1 m apart take 512 bytes from the origin and
        // 515 after another, whose end is too far for a step: four fit in 2,400.
        val set = StreetEncoder.StreetSet(List(6) { street(255, it) }, trimmed = false)
        val messages = Protocol.streetMessages(4, set)
        assertEquals(listOf(0, 1), messages.map { it["seq"] })
        assertTrue(messages.all { it["of"] == 2 && it["sid"] == 4 && it["n"] == 1530 && it["t"] == "streets" })
        val chunks = messages.map { Base64.getDecoder().decode(it["data"] as String) }
        // Each chunk is whole streets from the origin, so the watch reads it on its own.
        assertEquals(512 + 3 * 515, chunks[0].size)
        assertArrayEquals(StreetEncoder.toBytes(set.records.subList(0, 4)), chunks[0])
        assertArrayEquals(StreetEncoder.toBytes(set.records.subList(4, 6)), chunks[1])
        assertEquals(1, Protocol.streetMessages(5, StreetEncoder.StreetSet(emptyList(), trimmed = false)).size)
    }

    @Test
    fun aFullStreetChunkIsAboutThreeKilobytesOnTheLink() {
        // 512 + 3 × 515 bytes, and 343 for a street of 169 points: exactly 2,400.
        val set = StreetEncoder.StreetSet(List(4) { street(255, it) } + street(169, 4), trimmed = false)
        val chunk = Protocol.streetMessages(4, set).single()
        assertEquals(Protocol.CHUNK_BYTES, Base64.getDecoder().decode(chunk["data"] as String).size)
        // 3,200 base64 characters, and a few bytes for the keys and numbers.
        assertTrue(Protocol.approximateBytes(chunk) in 3200..3300)
        assertEquals(5 + (3 + 1) + (3 + 4), Protocol.approximateBytes(mapOf("t" to "stop")))
    }

    @Test
    fun readsTheWatchMessages() {
        assertEquals(WatchMessage.Hello(3, -1), Protocol.parse(mapOf("t" to "hello", "id" to 3, "sid" to -1)))
        assertEquals(
            WatchMessage.Hello(3, 4, "0.6.0"),
            Protocol.parse(mapOf("t" to "hello", "id" to 3, "sid" to 4, "v" to "0.6.0")),
        )
        assertEquals(
            WatchMessage.Reroute(3, LatLon(52.371197, 4.909933), 90),
            Protocol.parse(hashMapOf<Any, Any>("t" to "reroute", "id" to 3, "lat" to 52.371197, "lon" to 4.909933, "hdg" to 90)),
        )
        assertEquals(WatchMessage.Arrived(5), Protocol.parse(mapOf("t" to "arrived", "id" to 5)))
        assertEquals(
            WatchMessage.Departures(5, 1, Instant.ofEpochSecond(1_797_500_000)),
            Protocol.parse(mapOf("t" to "deps", "id" to 5, "ride" to 1, "from" to 1_797_500_000)),
        )
        assertNull(Protocol.parse(mapOf("t" to "deps", "id" to 5, "ride" to 1)))
        // "Other ways", with a position in the street and without one in a station.
        assertEquals(WatchMessage.Options(5, LatLon(52.5, 4.5), 1, off = false), Protocol.parse(mapOf("t" to "opts", "id" to 5, "ride" to 1, "off" to 0, "lat" to 52.5, "lon" to 4.5)))
        assertEquals(WatchMessage.Options(5, null, 0, off = true), Protocol.parse(mapOf("t" to "opts", "id" to 5, "ride" to 0, "off" to 1)))
        assertFalse(WatchMessage.Options(5, LatLon(52.5, 4.5), 1, off = false).toString().contains("52"))
        assertEquals(WatchMessage.Take(5, 2), Protocol.parse(mapOf("t" to "take", "id" to 5, "n" to 2)))
        assertNull(Protocol.parse(mapOf("t" to "take", "id" to 5)))
        assertEquals(WatchMessage.Stop(), Protocol.parse(mapOf("t" to "stop")))
    }

    @Test
    fun readsTheWalksSummaryFromStopAndHello() {
        // The way walked: (0, 10), (-20, 190) on the walk's grid, as the watch's Codec.points writes it.
        val track = Base64.getEncoder().encodeToString(byteArrayOf(0, 0, 0, 10, -1, -20, 0, -66))
        val sum = mapOf(
            "ids" to listOf(7, 8), "fid" to 12, "dest" to "Cafe", "start" to 1_765_215_000, "end" to 1_765_217_000,
            "dist" to 2310.5, "timer" to 1864, "aboard" to 0, "hr" to 112, "hrmax" to 141, "asc" to 4,
            "arr" to 1_765_216_900, "ride" to 0, "garmin" to 1, "lat0" to Fixtures.ORIGIN.lat, "lon0" to Fixtures.ORIGIN.lon,
        )
        // Reached 0 and 65,535 s (18 h) after the start: uint16 seconds, as the watch's Codec.seconds writes them.
        val times = Base64.getEncoder().encodeToString(byteArrayOf(0, 0, -1, -1))
        val stop = Protocol.parse(mapOf("t" to "stop", "sum" to sum, "trk" to track, "trkt" to times)) as WatchMessage.Stop
        val summary = stop.summary!!
        assertEquals(listOf(7, 8), summary.routeIds)
        assertEquals(12, summary.freeId)
        assertEquals("Cafe", summary.destination)
        assertEquals(1_765_215_000L, summary.start.epochSecond)
        assertEquals(2000L, summary.end.epochSecond - summary.start.epochSecond)
        assertEquals(2310.5, summary.distanceMetres, 0.0)
        assertEquals(1864L, summary.timerSeconds)
        assertEquals(112, summary.averageHeartRate)
        assertEquals(141, summary.maxHeartRate)
        assertEquals(4, summary.ascentMetres)
        assertEquals(1_765_216_900L, summary.arrived!!.epochSecond)
        assertFalse(summary.ride)
        assertTrue(summary.keptOnGarmin)
        assertEquals(2, summary.track.size)
        assertEquals(at(0.0, 10.0).lat, summary.track[0].lat, 1e-9)
        assertEquals(at(-20.0, 190.0).lon, summary.track[1].lon, 1e-9)
        assertEquals(listOf(summary.start, summary.start.plusSeconds(65_535)), summary.trackAt)
        // Positions stay out of the log.
        assertFalse(summary.toString().contains(summary.track[0].lat.toString()))

        val hello = Protocol.parse(mapOf("t" to "hello", "id" to 8, "sid" to -1, "sum" to sum, "trk" to track, "trkt" to times)) as WatchMessage.Hello
        assertEquals(summary, hello.summary)

        // A watch app before 0.20 sends no times; times that do not match the points count as none.
        assertTrue((Protocol.parse(mapOf("t" to "stop", "sum" to sum, "trk" to track)) as WatchMessage.Stop).summary!!.trackAt.isEmpty())
        val one = Base64.getEncoder().encodeToString(byteArrayOf(0, 5))
        assertTrue((Protocol.parse(mapOf("t" to "stop", "sum" to sum, "trk" to track, "trkt" to one)) as WatchMessage.Stop).summary!!.trackAt.isEmpty())

        // A watch with no heart rate, no fix and no track sends zeros and -1.
        val bare = sum + mapOf("hr" to 0, "hrmax" to 0, "asc" to -1, "arr" to 0) - setOf("lat0", "lon0")
        val plain = (Protocol.parse(mapOf("t" to "stop", "sum" to bare)) as WatchMessage.Stop).summary!!
        assertNull(plain.averageHeartRate)
        assertNull(plain.ascentMetres)
        assertNull(plain.arrived)
        assertTrue(plain.track.isEmpty())

        // The rides taken; a malformed one is left out.
        assertTrue(summary.rides.isEmpty())
        val ride = listOf(1, "52", "Zuid", 0x00ADEF, "1", "Vijzelgracht", "De Pijp", 1_765_215_300, 1_765_215_360)
        val plainRide = listOf(0, "36", "", -1, "", "A", "B", 1_765_215_900, 1_765_216_000)
        val trip = sum + mapOf("rides" to listOf(ride, listOf(1, "52"), plainRide))
        val rides = (Protocol.parse(mapOf("t" to "stop", "sum" to trip)) as WatchMessage.Stop).summary!!.rides
        assertEquals(
            RideTaken(
                TransitKind.METRO, "52", "Zuid", 0xFF00ADEF.toInt(), "1", "Vijzelgracht", "De Pijp",
                Instant.ofEpochSecond(1_765_215_300), Instant.ofEpochSecond(1_765_215_360),
            ),
            rides[0],
        )
        assertEquals(2, rides.size)
        assertEquals(TransitKind.BUS, rides[1].kind)
        assertNull(rides[1].colour)
        assertNull(rides[1].platform)

        // An end before the start is no summary; the stop still counts.
        assertNull((Protocol.parse(mapOf("t" to "stop", "sum" to sum + ("end" to 5))) as WatchMessage.Stop).summary)
    }

    @Test
    fun ignoresMessagesItDoesNotKnow() {
        assertEquals(
            WatchMessage.Hello(3, -1, "0.9.1", partialStreetsId = 4, heldChunks = setOf(0, 2)),
            Protocol.parse(mapOf("t" to "hello", "id" to 3, "sid" to -1, "v" to "0.9.1", "psid" to 4, "have" to listOf(0, 2))),
        )
        assertNull(Protocol.parse("hello"))
        assertNull(Protocol.parse(mapOf("t" to "dance")))
        assertNull(Protocol.parse(mapOf("t" to "reroute", "id" to 1, "lat" to 52.0)))
        assertNull(Protocol.parse(mapOf("t" to "reroute", "id" to 1, "lat" to 200.0, "lon" to 4.0)))
    }

    @Test
    fun readsWhatTheWatchFeltAndWhereTheVehicleWas() {
        assertEquals(WatchMessage.AtStop(3, 0, 77, -1, 1_800_000_000), Protocol.parse(mapOf("t" to "at", "id" to 3, "ride" to 0, "key" to 77, "stop" to -1, "at" to 1_800_000_000)))
        val feel = mapOf("t" to "feel", "rs" to 5, "ride" to 1, "at" to 9, "p" to 101325, "d" to "AAEC", "ev" to listOf(listOf(9, 1, 2), listOf("x")))
        assertEquals(WatchMessage.Feel(5, 1, 9, 101325, "AAEC", listOf(listOf(9L, 1L, 2L))), Protocol.parse(feel))
        // Only samples reach the log.
        assertNull(Protocol.parse(feel + ("d" to "\"text\"")))
        assertNull(Protocol.parse(feel - "d"))
        assertEquals(1, SettingsValues(feelTrial = true).session(TravelMode.TRANSIT).watch.toList()[8])
    }

    @Test
    fun aRideGetsItsOwnAlertAndOffRouteTime() {
        val values = SettingsValues()
        assertEquals(listOf(30, 10, 50, 1, 0, 0, 0, 125, 0), values.session(TravelMode.WALK).watch.toList())
        assertEquals(listOf(30, 5, 120, 1, 1, 0, 0, 417, 0), values.session(TravelMode.CYCLE).watch.toList())
        // The walker's own speed from History, in centimetres per second.
        assertEquals(516, values.session(TravelMode.CYCLE, 5.156).watch.toList()[7])
    }

    @Test
    fun legacySatelliteSlotStaysZeroWithoutShiftingColourOrSpeed() {
        val values = SettingsValues(watchColours = WatchColours.LIGHT)
        assertEquals(listOf(1, 0, 2, 516, 0), values.session(TravelMode.CYCLE, 5.156).watch.toList().drop(4))
    }

    @Test
    fun watchColoursReachTheWatchAsTheSeventhValue() {
        assertEquals(2, SettingsValues(watchColours = WatchColours.LIGHT).session(TravelMode.CYCLE).watch.toList()[6])
        assertEquals(1, SettingsValues(watchColours = WatchColours.DARK).session(TravelMode.WALK).watch.toList()[6])
        assertEquals(WatchColours.AUTO, WatchColours.parse(null))
        assertEquals(WatchColours.AUTO, WatchColours.parse("SEPIA"))
    }

    @Test
    fun warnsOnlyWhenTheWatchAppComesFromAnotherRelease() {
        val connected = WatchLink.State(WatchLink.Status.CONNECTED, "Forerunner 255")
        // No hello yet: nothing is known about the watch app.
        assertFalse(connected.appMismatch("0.6.0"))
        assertFalse(connected.copy(app = WatchLink.WatchApp("0.6.0")).appMismatch("0.6.0"))
        assertTrue(connected.copy(app = WatchLink.WatchApp("0.5.6")).appMismatch("0.6.0"))
        // A watch app before 0.6 sends no version.
        assertTrue(connected.copy(app = WatchLink.WatchApp(null)).appMismatch("0.6.0"))
    }

    @Test
    fun theWatchAsksHereWithItsPositionHeadingAndMode() {
        val ride = Protocol.parse(mapOf("t" to "here", "fid" to 3, "qid" to 4, "lat" to 52.3755, "lon" to 4.896, "hdg" to 270, "ride" to 1))
        assertEquals(WatchMessage.Here(LatLon(52.3755, 4.896), 270, walking = false, requestId = 4, freeId = 3), ride)
        val walk = Protocol.parse(mapOf("t" to "here", "lat" to 52.3755, "lon" to 4.896, "ride" to 0)) as WatchMessage.Here
        assertTrue(walk.walking)
        assertNull(walk.heading)
        assertNull(Protocol.parse(mapOf("t" to "here", "lat" to 52.3755)))
        // Its position stays out of logs.
        assertEquals("Here(walking=true)", walk.toString())
    }

    @Test
    fun theAnswerToHereCarriesNamesAndPositions() {
        val palace = Poi("Koninklijk Paleis met een heel lange naam erbij", PoiKind.CASTLE, LatLon(52.3731, 4.8913))
        val here = Here("Damrak", null, listOf(palace))
        assertEquals(4, Protocol.hereMessage(here, 4)["qid"])
        val message = Protocol.hereMessage(here)
        assertEquals(
            mapOf(
                "t" to "here",
                "st" to "Damrak",
                "lm" to listOf(listOf("Koninklijk Paleis met een heel l", 52.3731, 4.8913)),
            ),
            message,
        )
        assertEquals(mapOf("t" to "free", "ride" to 1), Protocol.free(true))
        assertEquals(mapOf("t" to "free", "ride" to 0), Protocol.free(false))
    }

    @Test
    fun gotNamesTheSummaryByItsEndAsAMonkeyCNumber() {
        // An Int, which the watch reads as a Number; a Long would arrive as a Long.
        assertEquals(mapOf("t" to "got", "end" to 1_797_836_625), Protocol.got(Instant.ofEpochSecond(1_797_836_625)))
    }
}
