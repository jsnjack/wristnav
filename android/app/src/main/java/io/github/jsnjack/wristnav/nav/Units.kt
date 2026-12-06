package io.github.jsnjack.wristnav.nav

import java.util.Locale
import kotlin.math.roundToInt

/** Distances and durations for the phone screens. */
object Units {
    /** "80 m", "630 m", "1.3 km". */
    fun distance(metres: Double, locale: Locale = Locale.getDefault()): String = when {
        metres < 995 -> "${((metres / 10).roundToInt() * 10).coerceAtLeast(0)} m"
        else -> String.format(locale, "%.1f km", metres / 1000)
    }

    /** "1 min", "16 min", "1 h 05 min". */
    fun duration(seconds: Double): String {
        val minutes = (seconds / 60).roundToInt().coerceAtLeast(1)
        return if (minutes < 60) "$minutes min" else "${minutes / 60} h ${"%02d".format(minutes % 60)} min"
    }
}
