package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.net.UrlConnectionHttp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class HttpTest {
    @Test
    fun aCancelledRequestStopsWaitingForAServerThatNeverAnswers() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            // Accepts the connection and never answers, like a hanging router.
            thread(isDaemon = true) { runCatching { server.accept().use { Thread.sleep(60_000) } } }
            val http = UrlConnectionHttp("test", readTimeoutMs = 30_000)
            val started = System.nanoTime()
            val answer = runBlocking {
                withTimeoutOrNull(300) { http.get("http://127.0.0.1:${server.localPort}/route") }
            }
            assertNull(answer)
            val ms = (System.nanoTime() - started) / 1_000_000
            assertTrue("took $ms ms", ms < 5_000)
        }
    }
}
