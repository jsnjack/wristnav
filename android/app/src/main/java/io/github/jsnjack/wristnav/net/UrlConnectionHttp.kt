package io.github.jsnjack.wristnav.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * [Http] over HttpURLConnection, on the IO dispatcher. Requests give up after
 * [connectTimeoutMs] to connect and [readTimeoutMs] without data, and at once
 * when the calling coroutine is cancelled (such as when another router
 * answered FallbackRouter first).
 * [log] gets a line for each request: the server, the time and the size,
 * never the address, which can hold a position or what the walker typed.
 */
class UrlConnectionHttp(
    private val userAgent: String,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
    private val log: (String) -> Unit = {},
) : Http {
    override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse =
        request(url, "GET", null, null, headers, followRedirects, cache)

    override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse =
        request(url, "POST", body, contentType, headers, true, false)

    override suspend fun getBytes(url: String, cache: Boolean): BytesResponse {
        var bytes = ByteArray(0)
        val response = request(url, "GET", null, null, emptyMap(), true, cache) { stream ->
            bytes = stream.readBytes()
            bytes.size
        }
        return BytesResponse(response.code, bytes)
    }

    private suspend fun request(
        url: String,
        method: String,
        body: String?,
        contentType: String?,
        headers: Map<String, String>,
        followRedirects: Boolean,
        cache: Boolean,
        // Reads a successful body itself and says its size, for binary answers; the text body is then empty.
        readBody: ((InputStream) -> Int)? = null,
    ): HttpResponse = coroutineScope {
        val began = System.nanoTime()
        var bytes = 0
        fun done(how: String) =
            log("http: $method ${URL(url).host} $how after ${"%.1f".format(Locale.ROOT, (System.nanoTime() - began) / 1e9)} s")
        val connection = URL(url).openConnection() as? HttpURLConnection
            ?: throw IOException("not an HTTP URL")
        // The installed HttpResponseCache answers only requests that allow it.
        connection.useCaches = cache
        // HttpURLConnection blocks its thread and does not notice a cancelled
        // coroutine; closing the connection from another thread ends the call.
        val canceller = launch(Dispatchers.IO) {
            try {
                awaitCancellation()
            } finally {
                connection.disconnect()
            }
        }
        try {
            val reader = readBody?.let { read -> { stream: InputStream -> bytes = read(stream) } }
            val response = exchange(connection, method, body, contentType, headers, followRedirects, reader)
            val size = if (bytes > 0) bytes else response.body.length
            done("answered ${response.code}, ${"%.1f".format(Locale.ROOT, size / 1024.0)} KB")
            response
        } catch (e: CancellationException) {
            done("cancelled")
            throw e
        } catch (e: IOException) {
            // The closed connection fails the call; a cancelled caller wants
            // to hear that it was cancelled, not about the socket.
            done(if (isActive) "failed, ${e.javaClass.simpleName}," else "cancelled")
            ensureActive()
            throw e
        } finally {
            canceller.cancel()
        }
    }

    private suspend fun exchange(
        connection: HttpURLConnection,
        method: String,
        body: String?,
        contentType: String?,
        headers: Map<String, String>,
        followRedirects: Boolean,
        readBody: ((InputStream) -> Unit)?,
    ): HttpResponse = withContext(Dispatchers.IO) {
        try {
            connection.requestMethod = method
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = followRedirects
            connection.setRequestProperty("User-Agent", userAgent)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            if (readBody != null && code < 400 && stream != null) {
                stream.use(readBody)
                return@withContext HttpResponse(code, "", connection.getHeaderField("Location"))
            }
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            HttpResponse(code, text, connection.getHeaderField("Location"))
        } finally {
            connection.disconnect()
        }
    }
}
