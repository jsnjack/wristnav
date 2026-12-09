package io.github.jsnjack.wristnav.net

import java.io.IOException

/** One HTTP response; [location] is the redirect target of a 3xx answer. */
data class HttpResponse(val code: Int, val body: String, val location: String? = null)

/** A response whose body is binary, such as a map tile. */
class BytesResponse(val code: Int, val body: ByteArray)

/**
 * The HTTP calls the app makes. Implementations throw [IOException] when the
 * network is unavailable or a request times out; tests use fakes. A request
 * may come from the disk cache only when it says [cache]: map tiles do,
 * router and search answers never (docs/streets.md).
 */
interface Http {
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        followRedirects: Boolean = true,
        cache: Boolean = false,
    ): HttpResponse

    suspend fun post(url: String, body: String, contentType: String, headers: Map<String, String> = emptyMap()): HttpResponse

    /** A GET whose answer is binary. */
    suspend fun getBytes(url: String, cache: Boolean = false): BytesResponse
}
