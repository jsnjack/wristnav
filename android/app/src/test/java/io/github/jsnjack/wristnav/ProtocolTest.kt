package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.Fixtures.GRID
import io.github.jsnjack.wristnav.Fixtures.at
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.Provider
import io.github.jsnjack.wristnav.route.Roundabout
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.route.Turn
import io.github.jsnjack.wristnav.route.TurnCode
import io.github.jsnjack.wristnav.route.WalkRoute
import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.TooFarException
import io.github.jsnjack.wristnav.watch.WatchColours
import io.github.jsnjack.wristnav.watch.WatchConfig
import io.github.jsnjack.wristnav.watch.WatchMessage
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
        assertEquals(listOf(30, 10, 50, 0, 0, 0, 0), message["cfg"])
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

    @Test
    fun streetSetsAreSplitIntoNumberedChunks() {
        val bytes = ByteArray(5000) { it.toByte() }
        val messages = Protocol.streetMessages(4, bytes)
        assertEquals(listOf(0, 1, 2), messages.map { it["seq"] })
        assertTrue(messages.all { it["of"] == 3 && it["sid"] == 4 && it["t"] == "streets" })
        val joined = messages.flatMap { Base64.getDecoder().decode(it["data"] as String).toList() }
        assertArrayEquals(bytes, joined.toByteArray())
        assertEquals(1, Protocol.streetMessages(5, ByteArray(0)).size)
    }

    @Test
    fun aFullStreetChunkIsAboutThreeKilobytesOnTheLink() {
        val chunk = Protocol.streetMessages(4, ByteArray(Protocol.CHUNK_BYTES)).single()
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
        assertEquals(WatchMessage.Stop, Protocol.parse(mapOf("t" to "stop")))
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
    fun aRideGetsItsOwnAlertAndOffRouteTime() {
        val values = SettingsValues()
        assertEquals(listOf(30, 10, 50, 1, 0, 0, 0), values.session(TravelMode.WALK).watch.toList())
        assertEquals(listOf(30, 5, 120, 1, 1, 0, 0), values.session(TravelMode.CYCLE).watch.toList())
    }

    @Test
    fun gpsOnlyReachesTheWatchAsTheSixthValue() {
        val values = SettingsValues(gpsOnly = true)
        assertEquals(1, values.session(TravelMode.WALK).watch.toList()[5])
        assertEquals(1, values.session(TravelMode.CYCLE).watch.toList()[5])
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
}
