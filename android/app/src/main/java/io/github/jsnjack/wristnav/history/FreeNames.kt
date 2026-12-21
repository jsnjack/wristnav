package io.github.jsnjack.wristnav.history

import io.github.jsnjack.wristnav.geo.Geometry
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.route.TravelMode
import io.github.jsnjack.wristnav.search.FavouriteKind
import io.github.jsnjack.wristnav.search.SavedPlaces

/**
 * Names a free ride or walk, which has no destination, by where it went
 * (docs/navigation.md, "History"): the saved places at its ends, else the
 * areas the map names there. "Home → Work", "To Work", "Loop from Home",
 * "Oud-West → Centrum", "In Centrum".
 */
class FreeNames(
    private val places: () -> SavedPlaces,
    private val area: suspend (LatLon) -> String?,
    private val words: Words,
) {
    /** The app's words for the names ("%1$s → %2$s", "To %1$s"), from its strings. */
    class Words(
        val home: String,
        val work: String,
        val between: String,
        val to: String,
        val from: String,
        val loop: String,
        val within: String,
    )

    /** A free walk or ride without a name: neither the walker nor a destination gave it one. */
    fun wanted(journey: Journey): Boolean =
        journey.title == null && journey.destination.name.isBlank() && journey.mode != TravelMode.TRANSIT && journey.walked.isNotEmpty()

    /** The name for [journey]'s way; null when no saved place or area is known at either end. */
    suspend fun of(journey: Journey): String? {
        val start = journey.walked.firstOrNull()?.firstOrNull() ?: return null
        val end = journey.walked.last().lastOrNull() ?: return null
        val first = placeAt(start)
        if (Geometry.metres(start, end) <= NEAR_METRES) {
            return first?.let { words.loop.format(it) } ?: area(start)?.let { words.within.format(it) }
        }
        val last = placeAt(end)
        val from = first ?: area(start)
        val to = last ?: area(end)
        return when {
            from != null && to != null && from != to -> words.between.format(from, to)
            from != null && to != null -> words.within.format(to)
            to != null -> words.to.format(to)
            from != null -> words.from.format(from)
            else -> null
        }
    }

    /**
     * The saved place within [NEAR_METRES] of [p]: the nearest favourite,
     * else the nearest recent destination or end of a saved route.
     */
    fun placeAt(p: LatLon): String? {
        val saved = places()
        val favourite = saved.favourites.filter { Geometry.metres(it.place.position, p) <= NEAR_METRES }
            .minByOrNull { Geometry.metres(it.place.position, p) }
        if (favourite != null) {
            return when (favourite.kind) {
                FavouriteKind.HOME -> words.home
                FavouriteKind.WORK -> words.work
                FavouriteKind.OTHER -> favourite.name
            }
        }
        val others = saved.recents + saved.routes.flatMap { listOfNotNull(it.from, it.to) }
        return others.filter { it.name.isNotBlank() && Geometry.metres(it.position, p) <= NEAR_METRES }
            .minByOrNull { Geometry.metres(it.position, p) }?.name
    }

    companion object {
        /** A ride ends at a saved place when it stops this close, and is a loop when it ends this close to its start. */
        const val NEAR_METRES = 150.0
    }
}
