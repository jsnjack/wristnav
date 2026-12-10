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

    /** A timer, as the watch shows it: "3:36" or "1:02:05". */
    fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        return if (s >= 3600) {
            "%d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
        } else {
            "%d:%02d".format(Locale.ROOT, s / 60, s % 60)
        }
    }

    /** Minutes per kilometre, "13:28", or null when too slow to mean anything. */
    fun pace(metres: Double, seconds: Long): String? {
        if (metres < 1 || seconds <= 0) return null
        val perKm = (seconds * 1000 / metres).roundToInt()
        return if (perKm >= 3600) null else "%d:%02d".format(Locale.ROOT, perKm / 60, perKm % 60)
    }

    /** Kilometres per hour, "14.9", or null without a time. */
    fun speed(metres: Double, seconds: Long, locale: Locale = Locale.getDefault()): String? =
        if (seconds <= 0) null else String.format(locale, "%.1f", metres / seconds * 3.6)
}
