package io.github.jsnjack.wristnav.watch

/**
 * The messages waiting to go to the watch, which takes them one at a time
 * and slowly (docs/protocol.md, "Delivery"). Guidance goes first: a route,
 * "stop" and "locate" pass any street chunks still waiting, so a reroute
 * never waits behind a street set. A newer route or street set replaces the
 * older one still waiting, and newer departures of a ride the older ones of
 * the same times, for a long list goes in parts;
 * "stop" drops them all, and a street chunk that is already waiting or on its
 * way is not queued twice. Only the latest "here" answer, position and GPS
 * status wait. A GPS status and a fix can both be useful on the same ride.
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

    /** Retries reuse their item. Only the current attempt may finish it. */
    class Attempt(val item: Item)
    private var active: Attempt? = null
    val sending: Map<String, Any>? get() = active?.item?.message

    /** Starts one send when the link is idle. */
    fun begin(): Attempt? {
        if (active != null) return null
        val item = next() ?: return null
        item.attempts++
        item.sentAtMs = nowMs()
        return Attempt(item).also { active = it }
    }

    /** Retires the current send on a disconnect or timeout, or a specific send on callback. */
    fun retire(attempt: Attempt? = active): Item? {
        if (attempt !== active) return null
        active = null
        return attempt?.item
    }

    val size: Int get() = items.size

    /** The messages in the order they will go; for tests. */
    fun messages(): List<Map<String, Any>> = items.map { it.message }

    /**
     * Queues [message]; [sending] is the message on its way now, if any.
     * [onDelivered] runs when the watch has it, and [onDropped] when the link
     * gave it up. Replacing a queued position also releases its sender.
     */
    fun add(
        message: Map<String, Any>,
        sending: Map<String, Any>? = null,
        onDropped: () -> Unit = {},
        onDelivered: () -> Unit = {},
    ) {
        when (message["t"]) {
            "route" -> items.removeAll { it.message["t"] == "route" || (ofARide(it.message) && it.message["id"] != message["id"]) }
            "stop" -> items.removeAll { it.message["t"] == "route" || it.message["t"] == "streets" || ofARide(it.message) }
            "deps", "miss" -> items.removeAll { replaces(message, it.message) }
            "here", "free", "opts" -> items.removeAll { it.message["t"] == message["t"] }
            "pos" -> {
                val old = items.indexOfFirst { samePositionKind(message, it.message) }
                if (old >= 0) items.removeAt(old).onDropped()
            }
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
            "deps", "miss" -> items.any {
                it.message["t"] == "stop" || it.message["t"] == "route" || replaces(it.message, message, whole = true)
            }
            "here", "free", "opts" -> items.any { it.message["t"] == message["t"] }
            "pos" -> items.any { samePositionKind(message, it.message) }
            else -> false
        }
        if (stale) {
            if (message["t"] == "pos") item.onDropped()
            return
        }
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

    private fun samePositionKind(a: Map<String, Any>, b: Map<String, Any>) =
        b["t"] == "pos" && ("st" in a) == ("st" in b)

    /** Departures and the way back: they mean something only with their route. */
    private fun ofARide(message: Map<String, Any>) = message["t"] == "deps" || message["t"] == "miss"

    /**
     * [new] makes [old] useless: the same ride's, and for departures up to the
     * same time or later without a gap between, for the first ones have left
     * by then; with [whole] only when it has every time of [old].
     */
    private fun replaces(new: Map<String, Any>, old: Map<String, Any>, whole: Boolean = false): Boolean {
        if (new["t"] != old["t"] || !ofARide(new) || new["id"] != old["id"] || new["ride"] != old["ride"]) return false
        val from = new["from"] as? Int ?: return true
        val to = new["to"] as? Int ?: return true
        val oldTo = old["to"] as? Int ?: return true
        return to >= oldTo && from <= if (whole) old["from"] as? Int ?: oldTo else oldTo
    }

    private fun sameChunk(a: Map<String, Any>, b: Map<String, Any>?) =
        b != null && b["t"] == "streets" && a["sid"] == b["sid"] && a["seq"] == b["seq"]

    companion object {
        /** A monotonic clock in milliseconds. */
        fun nowMs(): Long = System.nanoTime() / 1_000_000
    }
}
