package io.github.jsnjack.wristnav.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * [Http] over HttpURLConnection, on the IO dispatcher. Requests give up after
 * [connectTimeoutMs] to connect and [readTimeoutMs] without data.
 */
class UrlConnectionHttp(
    private val userAgent: String,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
) : Http {
    override suspend fun get(url: String, headers: Map<String, String>, followRedirects: Boolean): HttpResponse =
        request(url, "GET", null, null, headers, followRedirects)

    override suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String>): HttpResponse =
        request(url, "POST", body, contentType, headers, true)

    private suspend fun request(
        url: String,
        method: String,
        body: String?,
        contentType: String?,
        headers: Map<String, String>,
        followRedirects: Boolean,
    ): HttpResponse = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as? HttpURLConnection
            ?: throw IOException("not an HTTP URL")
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
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            HttpResponse(code, text, connection.getHeaderField("Location"))
        } finally {
            connection.disconnect()
        }
    }
}
