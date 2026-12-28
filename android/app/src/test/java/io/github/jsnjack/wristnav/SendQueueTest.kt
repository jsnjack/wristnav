package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.watch.Protocol
import io.github.jsnjack.wristnav.watch.SendQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SendQueueTest {
    private fun route(id: Int): Map<String, Any> = mapOf("t" to "route", "id" to id)

    private fun chunk(sid: Int, seq: Int): Map<String, Any> = mapOf("t" to "streets", "sid" to sid, "seq" to seq, "of" to 3)

    private fun SendQueue.labels() = messages().map { m ->
        when (m["t"]) {
            "route" -> "route ${m["id"]}"
            "streets" -> "streets ${m["sid"]}/${m["seq"]}"
            else -> m["t"].toString()
        }
    }

    private fun SendQueue.addAll(vararg messages: Map<String, Any>) = messages.forEach { add(it) }

    @Test
    fun aRerouteGoesAheadOfTheStreetChunks() {
        val q = SendQueue()
        q.addAll(route(1), chunk(7, 0), chunk(7, 1), chunk(7, 2))
        q.next()
        q.add(route(2))
        q.add(Protocol.locate())
        assertEquals(listOf("route 2", "locate", "streets 7/0", "streets 7/1", "streets 7/2"), q.labels())
    }

    @Test
    fun aNewerRouteOrStreetSetReplacesTheWaitingOne() {
        val q = SendQueue()
        q.addAll(route(1), chunk(7, 0), chunk(7, 1), route(2), chunk(8, 0))
        assertEquals(listOf("route 2", "streets 8/0"), q.labels())
    }

    @Test
    fun aHelloDuringTheTransferQueuesNoChunkTwice() {
        val q = SendQueue()
        q.addAll(chunk(7, 0), chunk(7, 1), chunk(7, 2))
        val sending = q.next()!!.message
        // The watch's hello asks for the whole set again while 7/0 is on its way.
        for (seq in 0..2) q.add(chunk(7, seq), sending)
        assertEquals(listOf("streets 7/1", "streets 7/2"), q.labels())
    }

    @Test
    fun stopDropsTheWalksRouteAndStreets() {
        val q = SendQueue()
        q.addAll(route(1), chunk(7, 0), chunk(7, 1))
        q.add(Protocol.stop())
        assertEquals(listOf("stop"), q.labels())
    }

    private fun departures(route: Int, ride: Int, at: Int) = mapOf("t" to "deps", "id" to route, "ride" to ride, "at" to at)

    @Test
    fun newerDeparturesReplaceThoseOfTheSameRide() {
        val q = SendQueue()
        q.addAll(route(1), chunk(7, 0), departures(1, 0, at = 1), departures(1, 1, at = 1), departures(1, 0, at = 2))
        // Ahead of the streets, and after the route they belong to.
        assertEquals(listOf("route", "deps", "deps", "streets"), q.messages().map { it["t"] })
        assertEquals(listOf(1 to 1, 0 to 2), q.messages().filter { it["t"] == "deps" }.map { it["ride"] to it["at"] })

        // A failed one gives way to a newer one, and all go with their route.
        q.next()
        val failed = q.next()!!
        q.add(departures(1, 1, at = 2))
        q.retry(failed)
        assertEquals(listOf(0 to 2, 1 to 2), q.messages().filter { it["t"] == "deps" }.map { it["ride"] to it["at"] })
        q.add(route(2))
        assertEquals(listOf("route", "streets"), q.messages().map { it["t"] })
        q.add(departures(2, 0, at = 3))
        q.add(Protocol.stop())
        assertEquals(listOf("stop"), q.messages().map { it["t"] })
    }

    @Test
    fun aFailedMessageGoesBackAheadOfItsKind() {
        val q = SendQueue()
        q.addAll(chunk(7, 0), chunk(7, 1))
        val failed = q.next()!!
        q.add(Protocol.locate())
        q.retry(failed)
        assertEquals(listOf("locate", "streets 7/0", "streets 7/1"), q.labels())
        val locate = q.next()!!
        q.retry(locate)
        assertEquals("locate", q.next()!!.message["t"])
    }

    @Test
    fun aFailedMessageThatANewerOneReplacedIsDropped() {
        val q = SendQueue()
        q.add(route(1))
        val oldRoute = q.next()!!
        q.add(route(2))
        q.retry(oldRoute)
        assertEquals(listOf("route 2"), q.labels())

        q.next()
        q.add(chunk(7, 0))
        val oldChunk = q.next()!!
        q.add(chunk(8, 0))
        q.retry(oldChunk)
        assertEquals(listOf("streets 8/0"), q.labels())

        q.next()
        q.add(route(3))
        val beforeStop = q.next()!!
        q.add(Protocol.stop())
        q.retry(beforeStop)
        assertEquals(listOf("stop"), q.labels())
        q.next()
        assertNull(q.next())
    }

    @Test
    fun aPowerWarningAndAFixBothWaitBehindABusyLink() {
        val queue = SendQueue()
        val first = mapOf("t" to "pos", "at" to 123)
        val latest = first + ("at" to 125)
        val warning = mapOf("t" to "pos", "st" to 3)
        val searching = warning + ("st" to 1)
        var dropped = 0
        queue.add(first, onDropped = { dropped++ })
        queue.add(warning)
        assertEquals(listOf(first, warning), queue.messages())
        queue.add(latest)
        assertEquals(1, dropped)
        assertEquals(listOf(warning, latest), queue.messages())
        queue.add(searching)
        assertEquals(listOf(latest, searching), queue.messages())
    }

    @Test
    fun aFailedFixRetriesPastAStatusButYieldsToANewerFix() {
        val queue = SendQueue()
        val fix = mapOf("t" to "pos", "at" to 123)
        val warning = mapOf("t" to "pos", "st" to 3)
        var dropped = 0
        queue.add(fix, onDropped = { dropped++ })
        val sending = queue.next()!!
        queue.add(warning)
        queue.retry(sending)
        assertEquals(listOf(fix, warning), queue.messages())
        assertEquals(0, dropped)
        val retry = queue.next()!!
        val next = fix + ("at" to 133)
        queue.add(next)
        queue.retry(retry)
        assertEquals(1, dropped)
        assertEquals(listOf(warning, next), queue.messages())
    }

    @Test
    fun onlyTheLatestHereAnswerWaitsAheadOfTheChunks() {
        val q = SendQueue()
        q.add(chunk(7, 0))
        q.add(mapOf("t" to "here", "st" to "Overtoom"))
        q.add(mapOf("t" to "here", "st" to "Kinkerstraat"))
        assertEquals(listOf("here", "streets 7/0"), q.labels())
        assertEquals("Kinkerstraat", q.messages().first()["st"])
        // A failed answer that a newer one replaced does not go again.
        val old = q.next()!!
        q.add(mapOf("t" to "here", "st" to "Bilderdijkstraat"))
        q.retry(old)
        assertEquals(listOf("here", "streets 7/0"), q.labels())
        assertEquals("Bilderdijkstraat", q.messages().first()["st"])
    }

    @Test
    fun aLateCallbackCannotCompleteARetry() {
        val queue = SendQueue()
        queue.add(route(1))
        val first = queue.begin()!!
        assertNull(queue.begin())
        queue.retry(queue.retire()!!)
        val retry = queue.begin()!!
        assertNull(queue.retire(first))
        assertEquals(route(1), queue.sending)
        assertEquals(2, queue.retire(retry)!!.attempts)
        assertNull(queue.retire(retry))
        assertNull(queue.sending)
    }

    @Test
    fun aNewFreeRideSupersedesAnInterruptedRequest() {
        val queue = SendQueue()
        queue.add(Protocol.free(true, 1))
        queue.begin()
        queue.add(Protocol.free(false, 2))
        queue.retry(queue.retire()!!)
        assertEquals(listOf(Protocol.free(false, 2)), queue.messages())
    }

    @Test
    fun aLongListOfDeparturesGoesInParts() {
        fun deps(from: Int, to: Int, ride: Int = 0) = mapOf("t" to "deps", "id" to 1, "ride" to ride, "from" to from, "to" to to)
        val queue = SendQueue()
        val parts = listOf(deps(1600, 2000), deps(800, 1500), deps(0, 700))
        parts.forEach { queue.add(it) }
        assertEquals(parts, queue.messages())
        // The minute's update replaces the part up to its time, not the later ones or another ride's.
        queue.add(deps(0, 700, ride = 1))
        queue.add(deps(60, 760))
        assertEquals(listOf(deps(1600, 2000), deps(800, 1500), deps(0, 700, ride = 1), deps(60, 760)), queue.messages())
        // One that failed goes again before the newer that overlaps it, and not at all when that covers it.
        queue.retry(SendQueue.Item(deps(500, 1200)))
        assertEquals(deps(500, 1200), queue.messages().first())
        val size = queue.size
        queue.retry(SendQueue.Item(deps(100, 700)))
        assertEquals(size, queue.size)
        queue.add(mapOf("t" to "miss", "id" to 1, "ride" to 0))
        queue.add(mapOf("t" to "miss", "id" to 1, "ride" to 0))
        assertEquals(1, queue.messages().count { it["t"] == "miss" })
        queue.add(mapOf("t" to "stop"))
        assertEquals(listOf("stop"), queue.messages().map { it["t"] })
    }
}
