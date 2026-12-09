package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.watch.Backoff
import org.junit.Assert.assertEquals
import org.junit.Test

class BackoffTest {
    @Test
    fun waitsDoubleUpToTheLimitAndStartAgainAfterAReset() {
        val wait = Backoff(5_000, 120_000)
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 80_000L, 120_000L, 120_000L), List(7) { wait.next() })
        wait.reset()
        assertEquals(5_000L, wait.next())
    }
}
