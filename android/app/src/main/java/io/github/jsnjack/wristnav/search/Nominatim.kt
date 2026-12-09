package io.github.jsnjack.wristnav.search

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.Http
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import java.io.IOException
import java.net.URLEncoder

/**
 * Place search with Nominatim, OpenStreetMap's own search, for when Photon
 * fails (docs/sharing.md). Free and without a key, under a usage policy: at
 * most one request a second, answers kept, and no search as you type, so it
 * answers only a search the walker asks for ([PlaceFinder]). It prefers places
 * within about 30 km of the walker's position rounded to about a kilometre,
 * and the places found come nearest first.
 */
class NominatimSearch(
    private val http: Http,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val turn = Mutex()
    private var lastRequestAt: Long? = null

    /** Throws [IOException] when Nominatim cannot be reached or fails. */
    suspend fun search(text: String, near: LatLon?, limit: Int = PhotonSearch.LIMIT): List<Place> {
        val response = turn.withLock {
            lastRequestAt?.let { last -> (last + SPACING_MS - clock()).takeIf { it > 0 }?.let { pause(it) } }
            lastRequestAt = clock()
            http.get(url(text, near, limit))
        }
        if (response.code !in 200..299) throw IOException("Nominatim answered ${response.code}")
        val places = parse(response.body)
        return if (near == null) places else places.sortedBy { Geometry.metres(near, it.position) }
    }

    companion object {
        private const val BASE = "https://nominatim.openstreetmap.org/search"

        /** The usage policy's limit: one request a second. */
        const val SPACING_MS = 1_000L

        fun url(text: String, near: LatLon?, limit: Int = PhotonSearch.LIMIT): String {
            // A viewbox without bounded=1 prefers the places inside it without excluding the rest.
            val box = near?.let { "&viewbox=" + Nearby.box(it, PhotonSearch.Scope.NEAR.degrees!!) }.orEmpty()
            return "$BASE?q=${URLEncoder.encode(text.trim(), "UTF-8")}&format=jsonv2&addressdetails=1&limit=$limit$box"
        }

        /** Nominatim's jsonv2 answer as places, without repeats (a street is often one result per segment). */
        fun parse(body: String): List<Place> {
            val results = try {
                Json.parseToJsonElement(body).jsonArray
            } catch (e: IllegalArgumentException) {
                throw IOException("Nominatim sent no JSON", e)
            }
            return results.mapNotNull { element ->
                val result = element as? JsonObject ?: return@mapNotNull null
                val lat = result.text("lat")?.toDoubleOrNull() ?: return@mapNotNull null
                val lon = result.text("lon")?.toDoubleOrNull() ?: return@mapNotNull null
                val position = LatLon(lat, lon).takeIf { it.isValid } ?: return@mapNotNull null
                place(result.text("name"), result["address"] as? JsonObject ?: JsonObject(emptyMap()), position)
            }.distinctBy { it.name to it.address }
        }

        /** Named and addressed like Photon's places: "Brouwerij Troost", "Pazzanistraat 27, Amsterdam". */
        private fun place(name: String?, address: JsonObject, position: LatLon): Place? {
            val street = listOfNotNull(address.text("road"), address.text("house_number")).joinToString(" ").ifEmpty { null }
            val town = TOWN_KEYS.firstNotNullOfOrNull { address.text(it) }
            val title = name ?: street ?: town ?: return null
            val line = listOfNotNull(
                street?.takeIf { it != title },
                town?.takeIf { it != title },
                address.text("country")?.takeIf { town == null || town == title },
            ).joinToString(", ").ifEmpty { null }
            return Place(title, position, line)
        }

        private val TOWN_KEYS = listOf("city", "town", "village", "municipality", "hamlet")

        private fun JsonObject.text(key: String): String? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
