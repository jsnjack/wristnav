package io.github.jsnjack.wristnav.search

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.Http
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Place search as you type with Photon, komoot's public OpenStreetMap search
 * (docs/sharing.md). Free and without a key, for fair use. Nearby places come
 * first: the search is biased to the walker's position, rounded to about a
 * kilometre so the exact position stays on the phone.
 */
class PhotonSearch(private val http: Http) {
    /** Throws [IOException] when Photon cannot be reached or fails. */
    suspend fun search(text: String, near: LatLon?, limit: Int = LIMIT): List<Place> {
        val response = http.get(url(text, near, limit))
        if (response.code !in 200..299) throw IOException("Photon answered ${response.code}")
        return parse(response.body)
    }

    companion object {
        private const val BASE = "https://photon.komoot.io/api/"
        const val LIMIT = 8

        fun url(text: String, near: LatLon?, limit: Int = LIMIT): String {
            // Without a stronger bias than Photon's default, a bare word like "haven"
            // finds canals in other towns before the streets around the walker.
            val bias = near?.let { "&lat=${rounded(it.lat)}&lon=${rounded(it.lon)}&zoom=14&location_bias_scale=0.1" }.orEmpty()
            return "$BASE?q=${URLEncoder.encode(text.trim(), "UTF-8")}&limit=$limit$bias"
        }

        /** Two decimals: about 1 km. */
        private fun rounded(degrees: Double) = String.format(Locale.ROOT, "%.2f", (degrees * 100).roundToInt() / 100.0)

        /** Photon's GeoJSON as places, without repeats (a street is often one feature per segment). */
        fun parse(body: String): List<Place> {
            val features = try {
                Json.parseToJsonElement(body).jsonObject["features"]?.jsonArray ?: return emptyList()
            } catch (e: IllegalArgumentException) {
                throw IOException("Photon sent no JSON", e)
            }
            val places = features.mapNotNull { element ->
                val feature = element.jsonObject
                val coordinates = feature["geometry"]?.jsonObject?.get("coordinates")?.jsonArray ?: return@mapNotNull null
                val lon = coordinates.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val lat = coordinates.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val position = LatLon(lat, lon).takeIf { it.isValid } ?: return@mapNotNull null
                val properties = feature["properties"]?.jsonObject ?: return@mapNotNull null
                place(properties, position)
            }
            return places.distinctBy { it.name to it.address }
        }

        private fun place(p: JsonObject, position: LatLon): Place? {
            val street = listOfNotNull(p.text("street"), p.text("housenumber")).joinToString(" ").ifEmpty { null }
            val town = p.text("city") ?: p.text("town") ?: p.text("village") ?: p.text("district")
            val name = p.text("name") ?: street ?: town ?: return null
            val address = listOfNotNull(
                street?.takeIf { it != name },
                town?.takeIf { it != name },
                p.text("country")?.takeIf { town == null || town == name },
            ).joinToString(", ").ifEmpty { null }
            return Place(name, position, address)
        }

        private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    }
}
