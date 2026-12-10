package io.github.jsnjack.wristnav.search

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.net.Http
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale

/**
 * Place search as you type with Photon, komoot's public OpenStreetMap search
 * (docs/sharing.md). Free and without a key, for fair use. Nearby places come
 * first: the search is biased to the walker's position, rounded to about a
 * kilometre so the exact position stays on the phone.
 */
class PhotonSearch(private val http: Http) {
    /** How far around the walker a search looks; [degrees] is half the box's height. */
    enum class Scope(val degrees: Double?) {
        /** About 30 km each way: the walker's town and its neighbours. */
        NEAR(0.25),

        /** About 200 km each way: the region, or a small country. */
        REGION(1.8),
        WORLD(null),
    }

    /** Throws [IOException] when Photon cannot be reached or fails. */
    suspend fun search(text: String, near: LatLon?, limit: Int = LIMIT, scope: Scope = Scope.WORLD): List<Place> =
        hits(text, near, limit, scope).map { it.place }

    /**
     * Searches around the walker first and wider only when nothing there
     * matches, so "kalverstraat" stays in the walker's town while "rue de
     * rivoli" still reaches Paris. Inside a box Photon also returns loose
     * matches (De Ruijterkade for "rue de rivoli"), so a nearby place counts
     * only when it [matches] every word typed. Photon can take seconds to
     * answer, so the region is asked at the same time as the town, not
     * after it, and its answer counts only when the town has no match.
     * Throws [IOException] like [search].
     */
    suspend fun searchNearFirst(text: String, near: LatLon?, limit: Int = LIMIT): List<Place> {
        if (near == null) return search(text, null, limit)
        return coroutineScope {
            // A failed region search matters only when the town has no match.
            val region = async { runCatching { hits(text, near, limit, Scope.REGION) } }
            val inTown = hits(text, near, limit, Scope.NEAR).filter { matches(text, it.text) }
            if (inTown.isNotEmpty()) {
                region.cancel()
                return@coroutineScope inTown.map { it.place }
            }
            val inRegion = region.await().getOrThrow().filter { matches(text, it.text) }
            if (inRegion.isNotEmpty()) inRegion.map { it.place } else search(text, near, limit)
        }
    }

    /**
     * A point picked on the map, named after what is there (see [nameAt]).
     * Null when Photon knows nothing close; throws [IOException] like [search].
     */
    suspend fun reverse(point: LatLon): Place? {
        val response = http.get(reverseUrl(point))
        if (response.code !in 200..299) throw IOException("Photon answered ${response.code}")
        return nameAt(point, response.body)
    }

    private suspend fun hits(text: String, near: LatLon?, limit: Int, scope: Scope): List<Hit> {
        val response = http.get(url(text, near, limit, scope))
        if (response.code !in 200..299) throw IOException("Photon answered ${response.code}")
        return parseHits(response.body)
    }

    /** A place, every name and address word Photon gave for it, and Photon's type (house, street, city …). */
    class Hit(val place: Place, val text: String, val type: String? = null)

    companion object {
        private const val BASE = "https://photon.komoot.io/api/"
        private const val REVERSE = "https://photon.komoot.io/reverse"
        const val LIMIT = 8

        /** A picked point takes the name of a place at most this far from it. */
        const val NAME_METRES = 100.0

        /** Photon's types for a whole area, too wide to name a point (a city's node often sits on its main square). */
        private val AREAS = setOf("district", "city", "county", "state", "country")

        /** The picked point is the destination, which the route servers get too, so it is not rounded. */
        fun reverseUrl(point: LatLon): String =
            String.format(Locale.ROOT, "%s?lat=%.6f&lon=%.6f&limit=5", REVERSE, point.lat, point.lon)

        /**
         * The nearest place in a reverse answer that is not a whole area and
         * lies within [NAME_METRES], moved to [point]: the walker picked the
         * spot, the name only describes it.
         */
        fun nameAt(point: LatLon, body: String): Place? = parseHits(body)
            .firstOrNull { it.type !in AREAS && Geometry.metres(point, it.place.position) <= NAME_METRES }
            ?.place?.copy(position = point)

        fun url(text: String, near: LatLon?, limit: Int = LIMIT, scope: Scope = Scope.WORLD): String {
            // Without a stronger bias than Photon's default, a bare word like "haven"
            // finds canals in other towns before the streets around the walker.
            val bias = near?.let { "&lat=${Nearby.degrees(it.lat)}&lon=${Nearby.degrees(it.lon)}&zoom=14&location_bias_scale=0.1" }.orEmpty()
            val box = if (near != null && scope.degrees != null) "&bbox=" + Nearby.box(near, scope.degrees) else ""
            return "$BASE?q=${URLEncoder.encode(text.trim(), "UTF-8")}&limit=$limit$bias$box"
        }

        /**
         * True when every word typed starts a word of the place's name or
         * address, ignoring case and accents. The last word may be half typed.
         */
        fun matches(query: String, text: String): Boolean {
            val words = words(text)
            return words(query).all { typed -> words.any { it.startsWith(typed) } }
        }

        private fun words(text: String): List<String> =
            Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
                .replace(MARKS, "")
                .split(NOT_LETTERS)
                .filter { it.isNotEmpty() }

        private val MARKS = Regex("\\p{M}+")
        private val NOT_LETTERS = Regex("[^\\p{L}\\p{N}]+")

        /** Photon's GeoJSON as places, without repeats (a street is often one feature per segment). */
        fun parse(body: String): List<Place> = parseHits(body).map { it.place }

        fun parseHits(body: String): List<Hit> {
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
                val place = place(properties, position) ?: return@mapNotNull null
                Hit(place, TEXT_KEYS.mapNotNull { properties.text(it) }.joinToString(" "), properties.text("type"))
            }
            return places.distinctBy { it.place.name to it.place.address }
        }

        private val TEXT_KEYS = listOf(
            "name", "street", "housenumber", "postcode", "city", "town", "village", "district", "locality", "county", "state", "country",
        )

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
