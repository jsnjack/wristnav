package io.github.jsnjack.wristnav

import android.content.Context
import android.location.Address
import android.location.Geocoder
import io.github.jsnjack.wristnav.geo.LatLon
import io.github.jsnjack.wristnav.nav.Place
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Finds places by name with Android's geocoder, nearby places first. */
class PlaceSearch(context: Context) {
    private val geocoder = Geocoder(context)

    /** Throws [IOException] when the phone has no geocoder or it fails. */
    suspend fun search(text: String, near: LatLon?): List<Place> {
        if (!Geocoder.isPresent()) throw IOException("this phone has no geocoder")
        val nearby = if (near != null) find(text, near) else emptyList()
        return nearby.ifEmpty { find(text, null) }
    }

    private suspend fun find(text: String, near: LatLon?): List<Place> = suspendCancellableCoroutine { continuation ->
        val listener = object : Geocoder.GeocodeListener {
            override fun onGeocode(addresses: MutableList<Address>) {
                if (continuation.isActive) continuation.resume(addresses.mapNotNull(::toPlace))
            }

            override fun onError(message: String?) {
                if (continuation.isActive) continuation.resumeWithException(IOException(message ?: "geocoder failed"))
            }
        }
        if (near == null) {
            geocoder.getFromLocationName(text, MAX_RESULTS, listener)
        } else {
            geocoder.getFromLocationName(
                text,
                MAX_RESULTS,
                (near.lat - NEARBY_DEGREES).coerceAtLeast(-90.0),
                (near.lon - NEARBY_DEGREES).coerceAtLeast(-180.0),
                (near.lat + NEARBY_DEGREES).coerceAtMost(90.0),
                (near.lon + NEARBY_DEGREES).coerceAtMost(180.0),
                listener,
            )
        }
    }

    private fun toPlace(address: Address): Place? {
        if (!address.hasLatitude() || !address.hasLongitude()) return null
        val line = (0..address.maxAddressLineIndex).mapNotNull { address.getAddressLine(it) }.joinToString(", ")
        val feature = address.featureName?.takeIf { it.isNotBlank() && !it.all(Char::isDigit) }
        val name = feature ?: line.substringBefore(',').ifBlank { line }
        return Place(name, LatLon(address.latitude, address.longitude), line.ifBlank { null })
    }

    private companion object {
        const val MAX_RESULTS = 6

        /** About 30 km around the phone. */
        const val NEARBY_DEGREES = 0.3
    }
}
