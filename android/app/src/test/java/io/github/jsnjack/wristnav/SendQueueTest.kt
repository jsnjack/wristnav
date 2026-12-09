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
}
