package io.github.jsnjack.wristnav.search

import io.github.jsnjack.wristnav.geo.LatLon
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * The walker's position as the search services get it: rounded to two
 * decimals, about a kilometre, so the exact position stays on the phone.
 */
internal object Nearby {
    /** Two decimals: about 1 km. */
    fun degrees(value: Double): String = String.format(Locale.ROOT, "%.2f", (value * 100).roundToInt() / 100.0)

    /**
     * minLon,minLat,maxLon,maxLat around the rounded position, about as wide
     * as it is high; [degrees] is half the box's height.
     */
    fun box(near: LatLon, degrees: Double): String {
        val lat = (near.lat * 100).roundToInt() / 100.0
        val lon = (near.lon * 100).roundToInt() / 100.0
        val width = degrees / maxOf(0.2, cos(Math.toRadians(lat)))
        return listOf(
            (lon - width).coerceAtLeast(-180.0),
            (lat - degrees).coerceAtLeast(-90.0),
            (lon + width).coerceAtMost(180.0),
            (lat + degrees).coerceAtMost(90.0),
        ).joinToString(",") { String.format(Locale.ROOT, "%.2f", it) }
    }
}
