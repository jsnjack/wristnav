package io.github.jsnjack.wristnav.watch

/** Waits that double from [firstMs] up to [maxMs]; [reset] starts again from [firstMs]. */
class Backoff(private val firstMs: Long, private val maxMs: Long) {
    private var nextMs = firstMs

    /** The wait before the next attempt. */
    fun next(): Long {
        val wait = nextMs
        nextMs = minOf(nextMs * 2, maxMs)
        return wait
    }

    fun reset() {
        nextMs = firstMs
    }
}
