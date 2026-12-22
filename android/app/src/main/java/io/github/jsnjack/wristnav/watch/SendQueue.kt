package io.github.jsnjack.wristnav.watch

/**
 * The messages waiting to go to the watch, which takes them one at a time
 * and slowly (docs/protocol.md, "Delivery"). Guidance goes first: a route,
 * "stop" and "locate" pass any street chunks still waiting, so a reroute
 * never waits behind a street set. A newer route or street set replaces the
 * older one still waiting, and newer departures of a ride the older ones;
 * "stop" drops them all, and a street chunk that is already waiting or on its
 * way is not queued twice. Of a free ride's "here" answers and of the
 * phone's positions only the latest waits.
 */
class SendQueue {
    /** A message, how often it was tried, and what to do once the watch has it or the link gave it up. */
    class Item(val message: Map<String, Any>, val onDropped: () -> Unit = {}, val onDelivered: () -> Unit = {}) {
        var attempts = 0

        /** When it was queued and when its last attempt began, in ms of [nowMs], for the link's timing log. */
        val queuedAtMs = nowMs()
        var sentAtMs = queuedAtMs
    }

    private val items = ArrayDeque<Item>()

    val size: Int get() = items.size

    /** The messages in the order they will go; for tests. */
    fun messages(): List<Map<String, Any>> = items.map { it.message }

    /**
     * Queues [message]; [sending] is the message on its way now, if any.
     * [onDelivered] runs when the watch has it, and [onDropped] when the link
     * gave it up; neither for a message that a newer one replaced.
     */
    fun add(
        message: Map<String, Any>,
        sending: Map<String, Any>? = null,
        onDropped: () -> Unit = {},
        onDelivered: () -> Unit = {},
    ) {
        when (message["t"]) {
            "route" -> items.removeAll { it.message["t"] == "route" || (it.message["t"] == "deps" && it.message["id"] != message["id"]) }
            "stop" -> items.removeAll { it.message["t"] == "route" || it.message["t"] == "streets" || it.message["t"] == "deps" }
            "deps" -> items.removeAll { sameRide(message, it.message) }
            "here", "free", "pos" -> items.removeAll { it.message["t"] == message["t"] }
            "streets" -> {
                items.removeAll { it.message["t"] == "streets" && it.message["sid"] != message["sid"] }
                if (sameChunk(message, sending) || items.any { sameChunk(message, it.message) }) return
            }
        }
        insert(Item(message, onDropped, onDelivered))
    }

    /**
     * Puts back a message that failed, ahead of the others of its kind,
     * unless a newer route or street set, or "stop", made it useless.
     */
    fun retry(item: Item) {
        val message = item.message
        val stale = when (message["t"]) {
            "route" -> items.any { it.message["t"] == "route" || it.message["t"] == "stop" }
            "streets" -> items.any {
                it.message["t"] == "stop" || (it.message["t"] == "streets" && it.message["sid"] != message["sid"])
            }
            "deps" -> items.any {
                it.message["t"] == "stop" || it.message["t"] == "route" || sameRide(message, it.message)
            }
            "here", "pos" -> items.any { it.message["t"] == message["t"] }
            else -> false
        }
        if (stale) return
        if (urgent(message)) items.addFirst(item) else items.add(firstChunk(), item)
    }

    /** Takes the message to send next. */
    fun next(): Item? = items.removeFirstOrNull()

    private fun insert(item: Item) {
        if (urgent(item.message)) items.add(firstChunk(), item) else items.addLast(item)
    }

    /** Where the street chunks begin: everything before them is guidance. */
    private fun firstChunk(): Int = items.indexOfFirst { !urgent(it.message) }.let { if (it < 0) items.size else it }

    private fun urgent(message: Map<String, Any>) = message["t"] != "streets"

    private fun sameRide(a: Map<String, Any>, b: Map<String, Any>) = b["t"] == "deps" && a["id"] == b["id"] && a["ride"] == b["ride"]

    private fun sameChunk(a: Map<String, Any>, b: Map<String, Any>?) =
        b != null && b["t"] == "streets" && a["sid"] == b["sid"] && a["seq"] == b["seq"]

    companion object {
        /** A monotonic clock in milliseconds. */
        fun nowMs(): Long = System.nanoTime() / 1_000_000
    }
}
