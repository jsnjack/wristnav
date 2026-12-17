package io.github.jsnjack.wristnav.search

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import io.github.jsnjack.wristnav.route.TravelMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Home and Work, of which there is one each, or any other place the walker named. */
enum class FavouriteKind { HOME, WORK, OTHER }

/**
 * A place the walker saved for quick navigation. [name] is what the walker
 * typed for an OTHER place; Home and Work show their own words instead.
 */
data class Favourite(val kind: FavouriteKind, val place: Place, val name: String = place.name)

/**
 * A start, a destination and how to travel, kept to plan again later: the
 * way between them is planned afresh each time. Without [from] it starts
 * where the phone is then.
 */
data class SavedRoute(val from: Place?, val to: Place, val mode: TravelMode, val name: String = to.name) {
    /** The same ends and mode, whatever their names. */
    fun isLike(other: SavedRoute): Boolean = mode == other.mode && SavedPlaces.samePlace(to, other.to) && when {
        from == null || other.from == null -> from == other.from
        else -> SavedPlaces.samePlace(from, other.from)
    }
}

/**
 * The walker's favourites, the last [RECENT_LIMIT] destinations and the
 * saved [routes], newest first. Kept only on the phone (SavedPlaceStore);
 * the places answer a search at once, before any server does.
 */
data class SavedPlaces(
    val favourites: List<Favourite> = emptyList(),
    val recents: List<Place> = emptyList(),
    val routes: List<SavedRoute> = emptyList(),
) {
    val home: Favourite? get() = favourites.firstOrNull { it.kind == FavouriteKind.HOME }
    val work: Favourite? get() = favourites.firstOrNull { it.kind == FavouriteKind.WORK }

    /** The favourite at [place]'s spot, if the walker saved it. */
    fun favouriteAt(place: Place): Favourite? = favourites.firstOrNull { samePlace(it.place, place) }

    /**
     * Saves [favourite]: a new Home or Work replaces the old one, a place
     * already saved takes the new kind and name, and an OTHER place replaces
     * one of the same name.
     */
    fun save(favourite: Favourite): SavedPlaces {
        val kept = favourites.filterNot { old ->
            samePlace(old.place, favourite.place) ||
                (favourite.kind != FavouriteKind.OTHER && old.kind == favourite.kind) ||
                (favourite.kind == FavouriteKind.OTHER && old.kind == FavouriteKind.OTHER && old.name.equals(favourite.name, ignoreCase = true))
        }
        return copy(favourites = (kept + favourite).sortedBy { it.kind.ordinal })
    }

    fun remove(favourite: Favourite): SavedPlaces = copy(favourites = favourites.filterNot { it == favourite })

    /** The saved route with the ends and mode of [route], if there is one. */
    fun savedRoute(route: SavedRoute): SavedRoute? = routes.firstOrNull { it.isLike(route) }

    /** Saves [route] first; one with the same ends and mode gives way. */
    fun saveRoute(route: SavedRoute): SavedPlaces = copy(routes = listOf(route) + routes.filterNot { it.isLike(route) })

    fun removeRoute(route: SavedRoute): SavedPlaces = copy(routes = routes.filterNot { it.isLike(route) })

    /** Gives [route] a name of its own; blank gives it the destination's back. */
    fun renameRoute(route: SavedRoute, name: String): SavedPlaces =
        copy(routes = routes.map { if (it.isLike(route)) it.copy(name = name.trim().ifEmpty { it.to.name }) else it })

    /** Puts [place] first among the recents, once, and forgets the oldest beyond [RECENT_LIMIT]. */
    fun visited(place: Place): SavedPlaces =
        copy(recents = (listOf(place) + recents.filterNot { samePlace(it, place) }).take(RECENT_LIMIT))

    /**
     * What the walker saved that fits [query]: favourites whose label, name
     * or address [PhotonSearch.matches] it, then recents by name or address.
     * [label] gives Home's and Work's words in the phone's language. With an
     * empty query, everything: favourites, then recents not already among them.
     */
    fun matching(query: String, label: (Favourite) -> String): List<SavedHit> {
        val text = query.trim()
        val hits = favourites
            .filter { text.isEmpty() || PhotonSearch.matches(text, label(it) + " " + it.place.name + " " + it.place.address.orEmpty()) }
            .map { SavedHit(it.place, it) } +
            recents.filter { text.isEmpty() || PhotonSearch.matches(text, it.name + " " + it.address.orEmpty()) }
                .map { SavedHit(it, null) }
        return hits.fold(emptyList()) { kept, hit -> if (kept.any { samePlace(it.place, hit.place) }) kept else kept + hit }
    }

    fun toJson(): String = buildJsonObject {
        put("favourites", buildJsonArray { favourites.forEach { add(favouriteJson(it)) } })
        put("recents", buildJsonArray { recents.forEach { add(placeJson(it)) } })
        put("routes", buildJsonArray { routes.forEach { add(routeJson(it)) } })
    }.toString()

    companion object {
        const val RECENT_LIMIT = 10

        /** Two places this close are one: the same stop or entrance found twice. */
        const val SAME_METRES = 30.0

        fun samePlace(a: Place, b: Place) = Geometry.metres(a.position, b.position) <= SAME_METRES

        /** What [toJson] wrote; anything unreadable is left out rather than failing the rest. */
        fun fromJson(text: String?): SavedPlaces {
            if (text.isNullOrBlank()) return SavedPlaces()
            val root = try {
                Json.parseToJsonElement(text).jsonObject
            } catch (e: IllegalArgumentException) {
                return SavedPlaces()
            }
            val favourites = (root["favourites"] as? JsonArray).orEmpty().mapNotNull { element ->
                val o = element as? JsonObject ?: return@mapNotNull null
                val kind = FavouriteKind.entries.firstOrNull { it.name == o.string("kind") } ?: return@mapNotNull null
                val place = place(o["place"] as? JsonObject) ?: return@mapNotNull null
                Favourite(kind, place, o.string("name") ?: place.name)
            }
            val recents = (root["recents"] as? JsonArray).orEmpty().mapNotNull { place(it as? JsonObject) }
            val routes = (root["routes"] as? JsonArray).orEmpty().mapNotNull { route(it as? JsonObject) }
            return SavedPlaces(favourites, recents.take(RECENT_LIMIT), routes)
        }

        private fun favouriteJson(f: Favourite) = buildJsonObject {
            put("kind", JsonPrimitive(f.kind.name))
            put("name", JsonPrimitive(f.name))
            put("place", placeJson(f.place))
        }

        private fun routeJson(r: SavedRoute) = buildJsonObject {
            put("name", JsonPrimitive(r.name))
            put("mode", JsonPrimitive(r.mode.name))
            r.from?.let { put("from", placeJson(it)) }
            put("to", placeJson(r.to))
        }

        private fun route(o: JsonObject?): SavedRoute? {
            o ?: return null
            val mode = TravelMode.entries.firstOrNull { it.name == o.string("mode") } ?: return null
            val to = place(o["to"] as? JsonObject) ?: return null
            // A start that cannot be read is not the phone's position.
            val from = o["from"]?.let { place(it as? JsonObject) ?: return null }
            return SavedRoute(from, to, mode, o.string("name") ?: to.name)
        }

        private fun placeJson(p: Place) = buildJsonObject {
            put("name", JsonPrimitive(p.name))
            put("lat", JsonPrimitive(p.position.lat))
            put("lon", JsonPrimitive(p.position.lon))
            p.address?.let { put("address", JsonPrimitive(it)) }
        }

        private fun place(o: JsonObject?): Place? {
            o ?: return null
            val lat = o["lat"]?.jsonPrimitive?.doubleOrNull ?: return null
            val lon = o["lon"]?.jsonPrimitive?.doubleOrNull ?: return null
            return Place(o.string("name") ?: return null, LatLon(lat, lon), o.string("address"))
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}

/** A saved place in the suggestions: a [favourite], or a recent destination when that is null. */
data class SavedHit(val place: Place, val favourite: Favourite?)
