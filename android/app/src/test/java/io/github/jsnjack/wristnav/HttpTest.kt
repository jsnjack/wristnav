package io.github.jsnjack.wristnav

import io.github.jsnjack.wristnav.net.UrlConnectionHttp
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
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

    @Test
    fun theLogNamesTheServerAndNotTheAddress() {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    server.accept().use {
                        it.getInputStream().read(ByteArray(4096))
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2048\r\nConnection: close\r\n\r\n${"x".repeat(2048)}".toByteArray())
                    }
                }
            }
            val lines = ArrayList<String>()
            val http = UrlConnectionHttp("test", log = lines::add)
            runBlocking { http.getBytes("http://127.0.0.1:${server.localPort}/route?from=52.3731,4.8926") }
            assertEquals(1, lines.size)
            assertTrue(lines[0], Regex("""http: GET 127\.0\.0\.1 answered 200, 2\.0 KB after \d+\.\d s""").matches(lines[0]))
        }
    }

    @Test
    fun aServerThatIsNotThereIsInTheLog() {
        val port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val lines = ArrayList<String>()
        val http = UrlConnectionHttp("test", log = lines::add)
        runBlocking { runCatching { http.get("http://127.0.0.1:$port/route?from=52.3731,4.8926") } }
        assertEquals(1, lines.size)
        assertTrue(lines[0], lines[0].startsWith("http: GET 127.0.0.1 failed, ConnectException, after "))
    }
}
