package io.github.jsnjack.wristnav.share

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.net.Http
import java.io.IOException
import java.net.URI
import java.net.URLDecoder

/** What a shared text or link says about the destination (docs/sharing.md). */
sealed interface PlaceInput {
    data class Coordinates(val position: LatLon, val name: String?) : PlaceInput

    /** A short link that must be opened to find the place. */
    data class Link(val url: String, val name: String?) : PlaceInput

    /** Text to look up with the geocoder. */
    data class Query(val text: String, val name: String?) : PlaceInput
}

object SharedText {
    private val URL = Regex("""https?://\S+""")
    private val GENERIC_NAMES = setOf("dropped pin", "shared location", "my location", "pinned location")

    /**
     * The text of a share intent. Google Maps sends formatted text (a
     * CharSequence, which getStringExtra drops) and sometimes the place name
     * only as the subject, so both are read and joined.
     */
    fun fromShare(text: CharSequence?, subject: CharSequence?): String? {
        val body = text?.toString()?.takeIf { it.isNotBlank() }
        val title = subject?.toString()?.takeIf { it.isNotBlank() }
        return when {
            body == null -> title
            title == null || body.contains(title) -> body
            else -> "$title\n$body"
        }
    }

    /**
     * Reads what Google Maps (or another app) shared: usually the place name,
     * sometimes an address, and a maps.app.goo.gl link. Also reads geo: URIs.
     */
    fun parse(text: String): PlaceInput? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("geo:", ignoreCase = true)) return Geo.parse(trimmed)
        val url = URL.find(trimmed)?.value?.trimEnd('.', ',', ')')
        val lines = trimmed.replace(URL, "").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val name = lines.firstOrNull()?.takeIf { it.lowercase() !in GENERIC_NAMES }
        if (url == null) {
            MapsUrl.parseCoordinates(trimmed)?.let { return PlaceInput.Coordinates(it, null) }
            return PlaceInput.Query(lines.joinToString(", "), name)
        }
        MapsUrl.coordinates(url)?.let { return PlaceInput.Coordinates(it, name) }
        if (MapsUrl.isShortLink(url)) return PlaceInput.Link(url, name)
        MapsUrl.queryText(url)?.let { return PlaceInput.Query(it, name ?: it) }
        if (lines.isNotEmpty()) return PlaceInput.Query(lines.joinToString(", "), name)
        return PlaceInput.Link(url, null)
    }
}

/** geo:lat,lon, geo:0,0?q=lat,lon(Label) and geo:0,0?q=address. */
object Geo {
    fun parse(uri: String): PlaceInput? {
        val body = uri.substringAfter(':')
        val query = body.substringAfter('?', "").split('&')
            .firstOrNull { it.startsWith("q=") }?.removePrefix("q=")?.let(::decode)
        if (query != null && query.isNotBlank()) {
            val label = Regex("""\(([^)]*)\)\s*$""").find(query)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            val bare = query.replace(Regex("""\([^)]*\)\s*$"""), "").trim()
            MapsUrl.parseCoordinates(bare)?.let { return PlaceInput.Coordinates(it, label) }
            return PlaceInput.Query(bare, label ?: bare)
        }
        val position = MapsUrl.parseCoordinates(body.substringBefore('?').substringBefore(';'))
        return position?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { PlaceInput.Coordinates(it, null) }
    }
}

object MapsUrl {
    private const val NUMBER = """(-?\d{1,3}(?:\.\d+)?)"""
    private val PIN = Regex("""!3d$NUMBER!4d$NUMBER""")
    private val PARAMETER = Regex("""[?&](?:q|query|ll|daddr|destination|sll)=$NUMBER,\s*\+?$NUMBER(?:[&#]|$)""")
    private val PATH = Regex("""/(?:place|search)/$NUMBER,\s*\+?$NUMBER(?:[/?@]|$)""")
    private val CENTRE = Regex("""/@$NUMBER,$NUMBER""")
    private val PAIR = Regex("""^\s*$NUMBER\s*,\s*$NUMBER\s*$""")

    fun isShortLink(url: String): Boolean {
        val host = host(url) ?: return false
        return host == "maps.app.goo.gl" || host == "goo.gl" || host == "g.co"
    }

    /** "52.37, 4.90" as a position. */
    fun parseCoordinates(text: String): LatLon? {
        val match = PAIR.find(text) ?: return null
        return LatLon(match.groupValues[1].toDouble(), match.groupValues[2].toDouble()).takeIf { it.isValid }
    }

    /**
     * The place a Google Maps URL points at: the pin of a place page first,
     * then explicit coordinates, and the map centre last.
     */
    fun coordinates(url: String): LatLon? {
        val decoded = decode(url)
        for (pattern in listOf(PIN, PARAMETER)) {
            pattern.findAll(decoded).lastOrNull()?.let { m ->
                LatLon(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()).takeIf { it.isValid }?.let { return it }
            }
        }
        // Directions: the destination is the last stop; the map centre is not the place.
        if (decoded.contains("/maps/dir/")) return dirDestination(decoded)?.let(::parseCoordinates)
        PATH.find(decoded)?.let { m ->
            LatLon(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()).takeIf { it.isValid }?.let { return it }
        }
        if (decoded.contains("/maps/place/")) {
            CENTRE.find(decoded)?.let { m ->
                return LatLon(m.groupValues[1].toDouble(), m.groupValues[2].toDouble()).takeIf { it.isValid }
            }
        }
        return null
    }

    /** The searched text of a maps URL without coordinates (?q=, ?query=, /place/Name). */
    fun queryText(url: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        for (key in listOf("q", "query", "daddr", "destination")) {
            query.split('&').firstOrNull { it.startsWith("$key=") }?.removePrefix("$key=")
                ?.let(::decode)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val decoded = decode(url)
        val place = dirDestination(decoded)
            ?: Regex("""/maps/(?:place|search)/([^/@?]+)""").find(decoded)?.groupValues?.get(1)
        return place?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** The last stop of a /maps/dir/ URL, before the "@centre" and "data=" parts. */
    private fun dirDestination(decoded: String): String? {
        val path = decoded.substringAfter("/maps/dir/", "").substringBefore('?')
        return path.split('/').takeWhile { !it.startsWith("@") && !it.startsWith("data=") }
            .lastOrNull { it.isNotBlank() }
    }

    /** Google's cookie-consent page carries the real destination in "continue". */
    fun consentTarget(url: String): String? {
        if (host(url)?.startsWith("consent.") != true) return null
        return url.substringAfter('?', "").split('&').firstOrNull { it.startsWith("continue=") }
            ?.removePrefix("continue=")?.let(::decode)
    }

    private fun host(url: String): String? = try {
        URI(url).host?.lowercase()
    } catch (e: java.net.URISyntaxException) {
        null
    }
}

/**
 * Opens a short link hop by hop until a URL with coordinates or a searched
 * text turns up (docs/sharing.md).
 */
class LinkResolver(private val http: Http) {
    suspend fun resolve(link: PlaceInput.Link): PlaceInput? {
        var url = link.url
        repeat(MAX_HOPS) {
            MapsUrl.consentTarget(url)?.let { url = it }
            MapsUrl.coordinates(url)?.let { return PlaceInput.Coordinates(it, link.name) }
            val response = try {
                // Google answers an app's or a phone browser's User-Agent with
                // intent:// and Play Store redirects, and a desktop browser's with
                // plain 302s that carry the place (as wahoo-share found).
                http.get(url, mapOf("User-Agent" to BROWSER_USER_AGENT), followRedirects = false)
            } catch (e: IOException) {
                return null
            }
            val next = response.location
            if (response.code in 300..399 && next != null) {
                url = try {
                    URI(url).resolve(next).toString()
                } catch (e: IllegalArgumentException) {
                    next
                } catch (e: java.net.URISyntaxException) {
                    next
                }
            } else {
                MapsUrl.queryText(url)?.let { return PlaceInput.Query(it, link.name ?: it) }
                // Place pages embed their position in the preview image URL.
                STATIC_MAP.find(response.body)?.let { m ->
                    val position = LatLon(m.groupValues[1].toDouble(), m.groupValues[2].toDouble())
                    if (position.isValid) return PlaceInput.Coordinates(position, link.name)
                }
                return link.name?.let { PlaceInput.Query(it, it) }
            }
        }
        return null
    }

    companion object {
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0 Safari/537.36"
        private const val MAX_HOPS = 8
        private val STATIC_MAP = Regex("""center=(-?\d{1,3}\.\d+)(?:%2C|,)(-?\d{1,3}\.\d+)""")
    }
}

/** Decodes %XX escapes and "+" as a space; text that is not valid escaping stays as it is. */
internal fun decode(text: String): String = try {
    URLDecoder.decode(text, "UTF-8")
} catch (e: IllegalArgumentException) {
    text
}
