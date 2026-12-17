package io.github.jsnjack.wristnav.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * [Http] over HttpURLConnection, on the IO dispatcher. Requests give up after
 * [connectTimeoutMs] to connect and [readTimeoutMs] without data, and at once
 * when the calling coroutine is cancelled (such as when another router
 * answered FallbackRouter first).
 */
class UrlConnectionHttp(
    private val userAgent: String,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
) : Http {
    override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean, cache: Boolean): HttpResponse =
        request(url, "GET", null, null, headers, followRedirects, cache)

    override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse =
        request(url, "POST", body, contentType, headers, true, false)

    override suspend fun getBytes(url: String, cache: Boolean): BytesResponse {
        var bytes = ByteArray(0)
        val response = request(url, "GET", null, null, emptyMap(), true, cache) { stream -> bytes = stream.readBytes() }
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
        // Reads a successful body itself, for binary answers; the text body is then empty.
        readBody: ((InputStream) -> Unit)? = null,
    ): HttpResponse = coroutineScope {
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
            exchange(connection, method, body, contentType, headers, followRedirects, readBody)
        } catch (e: IOException) {
            // The closed connection fails the call; a cancelled caller wants
            // to hear that it was cancelled, not about the socket.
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
