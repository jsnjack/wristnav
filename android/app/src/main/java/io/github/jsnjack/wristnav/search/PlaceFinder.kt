package io.github.jsnjack.wristnav.search

import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import java.io.IOException
import java.util.Locale

/**
 * Chooses who answers a search (docs/sharing.md). Photon answers first. When
 * it fails, it rests for [REST_MS], so the searches after it do not wait for
 * it again: suggestions then come from the phone's [geocoder], and a search the
 * walker asks for (the Search key, a share) from Nominatim, whose rules forbid
 * search as you type. The geocoder also answers when Nominatim fails.
 */
class PlaceFinder(
    private val photon: PhotonSearch,
    private val nominatim: NominatimSearch,
    private val geocoder: suspend (String, LatLon?) -> List<Place>,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var photonBackAt: Long? = null

    /** Recent answers by text and rounded position, newest last; a few dozen are plenty for one session. */
    private val kept = object : LinkedHashMap<String, List<Place>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Place>>?) = size > KEPT
    }

    /** True while Photon rests after a failure; searches then skip it. */
    val photonResting: Boolean
        get() = photonBackAt?.let { clock() < it } ?: false

    /**
     * Places for the text typed so far: Photon's near-first search, else the
     * geocoder. Throws [IOException] when both fail.
     */
    suspend fun suggest(text: String, near: LatLon?): List<Place> = typed(text, near, askNominatim = false)

    /**
     * Places for typed text the walker searched for: as [suggest], with
     * Nominatim between Photon and the geocoder.
     */
    suspend fun search(text: String, near: LatLon?): List<Place> = typed(text, near, askNominatim = true)

    /**
     * Places for a shared name or address. A share names its town, so one
     * search biased to the walker is enough, without the near-first steps.
     * Google's place name may be spelled differently in OpenStreetMap, so it
     * tries the whole text, then without its first line (usually the address
     * alone), then the first line alone. Throws [IOException] when every
     * service fails.
     */
    suspend fun searchShared(text: String, near: LatLon?): List<Place> {
        val parts = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val variants = if (parts.size > 1) listOf(text, parts.drop(1).joinToString(", "), parts.first()) else listOf(text)
        return fromPhoton { variants.firstNotNullOfOrNull { photon.search(it, near).ifEmpty { null } }.orEmpty() }
            ?: orNull { variants.firstNotNullOfOrNull { nominatim.search(it, near).ifEmpty { null } }.orEmpty() }
            ?: geocoder(text, near)
    }

    private suspend fun typed(text: String, near: LatLon?, askNominatim: Boolean): List<Place> {
        val key = text.lowercase(Locale.ROOT) + "|" + near?.let { Nearby.degrees(it.lat) + "," + Nearby.degrees(it.lon) }
        kept[key]?.let { return it }
        // Photon answers 503 to a burst of requests. The geocoder's answers are
        // not kept, so the same text asks Photon again once it is back.
        val places = fromPhoton { photon.searchNearFirst(text, near) }
            ?: (if (askNominatim) orNull { nominatim.search(text, near) } else null)
            ?: return geocoder(text, near)
        kept[key] = places
        return places
    }

    /** Photon's answer, or null while it rests or when it fails, which starts a rest. */
    private suspend fun fromPhoton(search: suspend () -> List<Place>): List<Place>? {
        if (photonResting) return null
        return try {
            search()
        } catch (e: IOException) {
            photonBackAt = clock() + REST_MS
            null
        }
    }

    private suspend fun orNull(search: suspend () -> List<Place>): List<Place>? = try {
        search()
    } catch (e: IOException) {
        null
    }

    companion object {
        /** How long Photon rests after a failure. */
        const val REST_MS = 120_000L
        private const val KEPT = 40
    }
}
